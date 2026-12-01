package com.abyss.world;

import com.abyss.AbyssMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;

/**
 * Controls how waterfalls behave inside the Abyss:
 * <ul>
 *   <li>When fluid in an upper layer hits the bottom portal plane ({@code y = minBuildHeight}),
 *       it bridges across the portal into the top of the next layer for {@code 4..9} blocks
 *       (staggered per column so the waterfall tapers naturally) and then stops placing solid blocks
 *       so the client can dissolve it into dispersing, fading waterfall mist.</li>
 *   <li>When fluid pours off a ledge into free air (no adjacent solid cliff wall), it falls
 *       {@code 14..20} blocks before dissolving into mist instead of forming a 1000-block pillar.</li>
 * </ul>
 */
public final class AbyssFluidPhysics {
    private AbyssFluidPhysics() {}

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static int serverTickCounter = 0;

    /**
     * Returns true if a downward fluid spread into {@code targetPos} inside the Abyss should stop
     * and atomize into waterfall mist.
     */
    public static boolean shouldStopDownwardSpread(LevelAccessor levelAccessor, BlockPos targetPos) {
        if (!(levelAccessor instanceof Level level)) {
            return false;
        }
        int x = targetPos.getX();
        int z = targetPos.getZ();
        int y = targetPos.getY();

        // Fast reject outside the widest possible Abyss radius.
        double maxR = AbyssShape.maxOverallShellRadius();
        if ((double) x * x + (double) z * z > maxR * maxR) {
            return false;
        }

        int maxY = level.getMaxBuildHeight();
        int depth = AbyssShape.depthOf(level.dimension(), y, maxY);
        if (depth == Integer.MIN_VALUE || !AbyssShape.isOpen(x, z, depth)) {
            return false;
        }

        int jitter = AbyssShape.columnJitter(x, z, 6); // 0..5 blocks organic variation per column

        // 1. Cross-layer waterfall tail at the top of Layer 1 / Layer 2:
        //    Fluid bridging from the upper layer's floor portal (y = maxY) flows 4..9 blocks
        //    into the top of the lower layer, then dissolves into mist.
        if (level.dimension() != Level.OVERWORLD) {
            int maxTopTail = 4 + jitter; // 4..9 blocks below maxY
            if (y >= maxY - maxTopTail - 4 && y <= maxY - maxTopTail) {
                return true;
            }
        }

        // 2. Free-falling waterfalls in open air (away from any supporting rock wall):
        //    After 14..19 blocks of unsupported vertical fall, dissolve into mist.
        if (!hasSolidHorizontalNeighbor(level, targetPos)) {
            int freeFallLimit = 14 + jitter;
            BlockPos midCheck = targetPos.above(freeFallLimit >> 1);
            BlockPos topCheck = targetPos.above(freeFallLimit);
            if (topCheck.getY() < maxY
                    && !level.getFluidState(midCheck).isEmpty()
                    && !level.getFluidState(topCheck).isEmpty()
                    && !hasSolidHorizontalNeighbor(level, midCheck)) {
                return true;
            }
        }

        return false;
    }

    private static boolean hasSolidHorizontalNeighbor(Level level, BlockPos pos) {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockState s = level.getBlockState(pos.relative(dir));
            if (!s.isAir() && s.getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bridges waterfalls across layer boundaries (Overworld -> Layer 1 -> Layer 2) and trims
     * any pre-existing overly long free-fall fluid pillars in already-generated worlds.
     */
    public static void tickServer(MinecraftServer server) {
        serverTickCounter++;
        if ((serverTickCounter & 7) != 0) {
            return;
        }

        ResourceKey<Level>[] stack = AbyssPortals.stack();
        for (int i = 0; i + 1 < stack.length; i++) {
            bridgeLayerBoundary(server, stack[i], stack[i + 1]);
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() instanceof ServerLevel level) {
                trimLegacyPillarsAroundPlayer(level, player);
            }
        }
    }

    private static void bridgeLayerBoundary(MinecraftServer server, ResourceKey<Level> upperKey, ResourceKey<Level> lowerKey) {
        ServerLevel upper = server.getLevel(upperKey);
        ServerLevel lower = server.getLevel(lowerKey);
        if (upper == null || lower == null) {
            return;
        }

        boolean playerNearby = false;
        double maxR = AbyssShape.maxOverallShellRadius() + 48.0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ResourceKey<Level> dim = p.level().dimension();
            if ((dim == upperKey || dim == lowerKey) && p.getX() * p.getX() + p.getZ() * p.getZ() < maxR * maxR) {
                playerNearby = true;
                break;
            }
        }
        if (!playerNearby) {
            return;
        }

        int upperMinY = upper.getMinBuildHeight();
        int lowerTopY = lower.getMaxBuildHeight() - 1;
        BlockPos.MutableBlockPos upperPos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos lowerPos = new BlockPos.MutableBlockPos();

        // Scan loaded chunks around each nearby player in a staggered slice so waterfalls bridge
        // seamlessly even on colossal hole radii (e.g. base_radius = 1500).
        int slice = (serverTickCounter >> 3) & 3;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ResourceKey<Level> dim = p.level().dimension();
            if (dim != upperKey && dim != lowerKey) {
                continue;
            }
            int pcx = p.chunkPosition().x;
            int pcz = p.chunkPosition().z;
            for (int cx = pcx - 9; cx <= pcx + 9; cx++) {
                for (int cz = pcz - 9; cz <= pcz + 9; cz++) {
                    if (((cx + cz) & 3) != slice) {
                        continue;
                    }
                    if (!upper.hasChunk(cx, cz) || !lower.hasChunk(cx, cz)) {
                        continue;
                    }
                    LevelChunk upperChunk = upper.getChunk(cx, cz);
                    LevelChunkSection bottomSec = upperChunk.getSection(0);
                    if (bottomSec == null || bottomSec.hasOnlyAir()) {
                        continue;
                    }

                    int minX = cx << 4;
                    int minZ = cz << 4;
                    for (int lx = 0; lx < 16; lx++) {
                        for (int lz = 0; lz < 16; lz++) {
                            FluidState fs = bottomSec.getFluidState(lx, 0, lz);
                            int x = minX + lx;
                            int z = minZ + lz;
                            lowerPos.set(x, lowerTopY, z);

                            if (!fs.isEmpty() && fs.getType() instanceof FlowingFluid flowing) {
                                BlockState lowerState = lower.getBlockState(lowerPos);
                                if (lowerState.isAir()) {
                                    FluidState fallingState = flowing.getFlowing(8, true);
                                    BlockState liquidBlock = fallingState.createLegacyBlock();
                                    lower.setBlock(lowerPos, liquidBlock, 2);
                                    lower.scheduleTick(lowerPos, flowing, flowing.getTickDelay(lower));
                                }
                            } else {
                                upperPos.set(x, upperMinY, z);
                                if (upper.getFluidState(upperPos).isEmpty() && !lower.getFluidState(lowerPos).isEmpty()) {
                                    lower.setBlock(lowerPos, AIR, 3);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Cleans up any legacy water columns in already-created saves that extend past their mist cutoff.
     */
    private static void trimLegacyPillarsAroundPlayer(ServerLevel level, ServerPlayer player) {
        double maxR = AbyssShape.maxOverallShellRadius() + 48.0;
        if (player.getX() * player.getX() + player.getZ() * player.getZ() > maxR * maxR) {
            return;
        }
        int pcx = player.chunkPosition().x;
        int pcz = player.chunkPosition().z;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        int phase = (serverTickCounter >> 3) % 9;
        int dcx = (phase % 3) - 1;
        int dcz = (phase / 3) - 1;

        for (int cx = pcx - 4 + dcx; cx <= pcx + 4; cx += 3) {
            for (int cz = pcz - 4 + dcz; cz <= pcz + 4; cz += 3) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                for (int secIdx = 0; secIdx < sections.length; secIdx++) {
                    LevelChunkSection sec = sections[secIdx];
                    if (sec == null || sec.hasOnlyAir()) {
                        continue;
                    }
                    int secMinY = minY + (secIdx << 4);
                    for (int lx = 0; lx < 16; lx++) {
                        int x = (cx << 4) + lx;
                        for (int lz = 0; lz < 16; lz++) {
                            int z = (cz << 4) + lz;
                            for (int ly = 0; ly < 16; ly++) {
                                FluidState fs = sec.getFluidState(lx, ly, lz);
                                if (fs.isEmpty()) {
                                    continue;
                                }
                                int y = secMinY + ly;
                                if (y >= maxY - 1) {
                                    continue;
                                }
                                pos.set(x, y, z);
                                if (shouldStopDownwardSpread(level, pos)) {
                                    BlockState state = chunk.getBlockState(pos);
                                    if (state.getBlock() instanceof LiquidBlock) {
                                        level.setBlock(pos, AIR, 2);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
