package com.abyss.lod;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.world.AbyssPortals;
import com.abyss.world.AbyssShape;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Server-side Abyss LOD streamer.
 * <p>
 * Streams distant & unloaded cross-portal chunks across Overworld and {@code abyss:layer_1..layer_7}
 * to connected clients running Voxy so looking through portals beyond {@link Config#PORTAL_CHUNK_LOAD_RADIUS}
 * still displays the full Abyss chasm and distant terrain seamlessly.
 */
public final class AbyssLodServer {
    private AbyssLodServer() {}

    private static final TicketType<ChunkPos> ABYSS_LOD_TICKET =
            TicketType.create("abyss_lod", Comparator.comparingLong(ChunkPos::toLong), 40);

    private static final int MAX_IN_FLIGHT_TICKETS = 10;
    private static final int MAX_SPIRAL_RADIUS = 128;
    private static final int[] SPIRAL_DX;
    private static final int[] SPIRAL_DZ;
    private static final int[] SPIRAL_DIST_SQ;

    static {
        int side = MAX_SPIRAL_RADIUS * 2 + 1;
        long[] packed = new long[side * side];
        int idx = 0;
        for (int dx = -MAX_SPIRAL_RADIUS; dx <= MAX_SPIRAL_RADIUS; dx++) {
            for (int dz = -MAX_SPIRAL_RADIUS; dz <= MAX_SPIRAL_RADIUS; dz++) {
                long distSq = (long) dx * dx + (long) dz * dz;
                if (distSq <= (long) MAX_SPIRAL_RADIUS * MAX_SPIRAL_RADIUS) {
                    int ux = dx + MAX_SPIRAL_RADIUS;
                    int uz = dz + MAX_SPIRAL_RADIUS;
                    packed[idx++] = (distSq << 32) | ((long) (ux & 0xFFFF) << 16) | (uz & 0xFFFF);
                }
            }
        }
        Arrays.sort(packed, 0, idx);
        SPIRAL_DX = new int[idx];
        SPIRAL_DZ = new int[idx];
        SPIRAL_DIST_SQ = new int[idx];
        for (int i = 0; i < idx; i++) {
            long val = packed[i];
            SPIRAL_DIST_SQ[i] = (int) (val >>> 32);
            SPIRAL_DX[i] = ((int) ((val >>> 16) & 0xFFFF)) - MAX_SPIRAL_RADIUS;
            SPIRAL_DZ[i] = ((int) (val & 0xFFFF)) - MAX_SPIRAL_RADIUS;
        }
    }

    private static final Map<UUID, PlayerLodSession> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicLong TOTAL_CHUNKS_STREAMED = new AtomicLong();

    private static ExecutorService encoderExecutor;

    private record InFlightChunk(
            ResourceKey<Level> dimension,
            int chunkX,
            int chunkZ,
            long readyDeadlineTick
    ) {}

    private static final class RegionExistenceCache {
        private final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<byte[]>> headersByDim = new HashMap<>();
        private long lastClearTick = 0;

        boolean chunkExistsOnDisk(MinecraftServer server, ServerLevel level, int cx, int cz, long tick) {
            if (tick - this.lastClearTick > 200) {
                this.headersByDim.clear();
                this.lastClearTick = tick;
            }
            int rx = cx >> 5;
            int rz = cz >> 5;
            long regionKey = ChunkPos.asLong(rx, rz);
            Long2ObjectOpenHashMap<byte[]> dimMap = this.headersByDim.computeIfAbsent(level.dimension(), k -> new Long2ObjectOpenHashMap<>());
            byte[] header = dimMap.get(regionKey);
            if (header == null) {
                Path regionFile = DimensionType.getStorageFolder(level.dimension(), server.getWorldPath(LevelResource.ROOT))
                        .resolve("region")
                        .resolve("r." + rx + "." + rz + ".mca");
                if (!Files.isRegularFile(regionFile)) {
                    header = new byte[0];
                } else {
                    header = new byte[4096];
                    try (RandomAccessFile raf = new RandomAccessFile(regionFile.toFile(), "r")) {
                        if (raf.length() >= 4096) {
                            raf.readFully(header);
                        } else {
                            header = new byte[0];
                        }
                    } catch (Exception e) {
                        header = new byte[0];
                    }
                }
                dimMap.put(regionKey, header);
            }
            if (header.length < 4096) {
                return false;
            }
            int offset = ((cx & 31) + (cz & 31) * 32) * 4;
            return (header[offset] | header[offset + 1] | header[offset + 2] | header[offset + 3]) != 0;
        }
    }

    public static final class PlayerLodSession {
        final UUID playerId;
        volatile int clientRequestedRadius;
        final Map<ResourceKey<Level>, LongOpenHashSet> completedChunks = new HashMap<>();
        final List<InFlightChunk> inFlight = new ArrayList<>();
        int scanCursor = 0;
        int layerCycleIndex = 0;
        ChunkPos lastAnchorChunk = new ChunkPos(0, 0);
        ResourceKey<Level> lastPlayerDim = Level.OVERWORLD;
        long streamedCount = 0;

        PlayerLodSession(UUID playerId, int requestedRadius) {
            this.playerId = playerId;
            this.clientRequestedRadius = Mth.clamp(requestedRadius, 8, MAX_SPIRAL_RADIUS);
        }

        LongOpenHashSet setFor(ResourceKey<Level> dim) {
            return this.completedChunks.computeIfAbsent(dim, k -> new LongOpenHashSet());
        }

        boolean isInFlight(ResourceKey<Level> dim, int cx, int cz) {
            for (InFlightChunk item : this.inFlight) {
                if (item.chunkX == cx && item.chunkZ == cz && item.dimension.equals(dim)) {
                    return true;
                }
            }
            return false;
        }

        void releaseAllTickets(MinecraftServer server) {
            for (InFlightChunk item : this.inFlight) {
                ServerLevel level = server.getLevel(item.dimension);
                if (level != null) {
                    ChunkPos pos = new ChunkPos(item.chunkX, item.chunkZ);
                    level.getChunkSource().removeRegionTicket(ABYSS_LOD_TICKET, pos, 1, pos);
                }
            }
            this.inFlight.clear();
        }

        public void resetProgress(MinecraftServer server) {
            releaseAllTickets(server);
            this.completedChunks.clear();
            this.scanCursor = 0;
            this.layerCycleIndex = 0;
        }
    }

    private static final RegionExistenceCache REGION_CACHE = new RegionExistenceCache();

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(AbyssLodPackets.LOD_HELLO_C2S, (server, player, handler, buf, responseSender) -> {
            int requestedRadius = buf.readVarInt();
            server.execute(() -> {
                PlayerLodSession session = SESSIONS.computeIfAbsent(player.getUUID(), id -> new PlayerLodSession(id, requestedRadius));
                session.clientRequestedRadius = Mth.clamp(requestedRadius, 8, MAX_SPIRAL_RADIUS);
                session.scanCursor = 0;
                AbyssMod.LOGGER.info("[Abyss LOD] Registered Voxy client {} (requested radius={} chunks)",
                        player.getGameProfile().getName(), session.clientRequestedRadius);
                ServerPlayNetworking.send(player, AbyssLodPackets.PORTAL_CONFIG_S2C, AbyssLodPackets.createPortalConfigBuf());
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(AbyssLodPackets.PORTAL_CONFIG_C2S, (server, player, handler, buf, responseSender) -> {
            FriendlyByteBuf copy = PacketByteBufs.copy(buf);
            server.execute(() -> {
                try {
                    if (server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2)) {
                        AbyssLodPackets.readIntoPortalConfig(copy);
                        Config.saveConfig();
                        AbyssPortals.applyServerPortalConfig();
                        broadcastPortalConfig(server);
                        AbyssMod.LOGGER.info("[Abyss] Updated portal/LOD config from {}: portalLoad={} portalView={} lodStream={}",
                                player.getGameProfile().getName(),
                                Config.PORTAL_CHUNK_LOAD_RADIUS,
                                Config.PORTAL_VIEW_RADIUS_CHUNKS,
                                Config.LOD_SERVER_STREAMING_ENABLED);
                    }
                } finally {
                    copy.release();
                }
            });
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            sender.sendPacket(AbyssLodPackets.PORTAL_CONFIG_S2C, AbyssLodPackets.createPortalConfigBuf());
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            PlayerLodSession removed = SESSIONS.remove(handler.player.getUUID());
            if (removed != null) {
                removed.releaseAllTickets(server);
            }
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ensureExecutor();
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (PlayerLodSession session : SESSIONS.values()) {
                session.releaseAllTickets(server);
            }
            SESSIONS.clear();
            if (encoderExecutor != null) {
                encoderExecutor.shutdownNow();
                encoderExecutor = null;
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(AbyssLodServer::tickServer);
    }

    private static synchronized void ensureExecutor() {
        if (encoderExecutor == null || encoderExecutor.isShutdown()) {
            encoderExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Abyss-LOD-Encoder");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            });
        }
    }

    public static void broadcastPortalConfig(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(player, AbyssLodPackets.PORTAL_CONFIG_S2C, AbyssLodPackets.createPortalConfigBuf());
        }
    }

    public static void resyncPlayer(MinecraftServer server, ServerPlayer player) {
        PlayerLodSession session = SESSIONS.get(player.getUUID());
        if (session != null) {
            session.resetProgress(server);
        }
    }

    public static void resyncAll(MinecraftServer server) {
        for (PlayerLodSession session : SESSIONS.values()) {
            session.resetProgress(server);
        }
    }

    public static String getStatusSummary(ServerPlayer player) {
        PlayerLodSession s = player == null ? null : SESSIONS.get(player.getUUID());
        if (s == null) {
            return "No active Voxy client session (total streamed=" + TOTAL_CHUNKS_STREAMED.get() + ")";
        }
        int tracked = s.completedChunks.values().stream().mapToInt(LongOpenHashSet::size).sum();
        return String.format("enabled=%s, streamed=%d, tracked=%d, inFlight=%d, syncRadius=%d chunks, portalLoadRadius=%d chunks",
                Config.LOD_SERVER_STREAMING_ENABLED,
                s.streamedCount,
                tracked,
                s.inFlight.size(),
                Math.min(Config.LOD_SYNC_RADIUS_CHUNKS, s.clientRequestedRadius),
                Config.PORTAL_CHUNK_LOAD_RADIUS);
    }

    private static void tickServer(MinecraftServer server) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        if (!Config.LOD_SERVER_STREAMING_ENABLED) {
            for (PlayerLodSession session : SESSIONS.values()) {
                if (!session.inFlight.isEmpty()) {
                    session.releaseAllTickets(server);
                }
            }
            return;
        }

        ensureExecutor();
        long tick = server.getTickCount();
        boolean serverHealthyForWorldgen = server.getAverageTickTime() < 34.0f;

        for (PlayerLodSession session : SESSIONS.values()) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.playerId);
            if (player == null || player.isRemoved()) {
                continue;
            }
            tickPlayerSession(server, player, session, tick, serverHealthyForWorldgen);
        }
    }

    private static void tickPlayerSession(
            MinecraftServer server,
            ServerPlayer player,
            PlayerLodSession session,
            long tick,
            boolean serverHealthyForWorldgen) {

        ChunkPos playerChunk = player.chunkPosition();
        ResourceKey<Level> playerDim = player.level().dimension();
        if (!playerDim.equals(session.lastPlayerDim)
                || playerChunk.getChessboardDistance(session.lastAnchorChunk) >= 6) {
            session.lastPlayerDim = playerDim;
            session.lastAnchorChunk = playerChunk;
            session.scanCursor = 0;
        }

        int budget = Mth.clamp(Config.LOD_CHUNKS_PER_TICK, 1, 32);
        int sentThisTick = 0;

        // 1. Harvest ready in-flight async tickets
        Iterator<InFlightChunk> it = session.inFlight.iterator();
        while (it.hasNext() && sentThisTick < budget) {
            InFlightChunk item = it.next();
            ServerLevel level = server.getLevel(item.dimension);
            if (level == null) {
                it.remove();
                continue;
            }
            ChunkPos pos = new ChunkPos(item.chunkX, item.chunkZ);
            LevelChunk chunk = level.getChunkSource().getChunkNow(item.chunkX, item.chunkZ);
            if (chunk != null && (chunk.isLightCorrect() || tick >= item.readyDeadlineTick)) {
                it.remove();
                level.getChunkSource().removeRegionTicket(ABYSS_LOD_TICKET, pos, 1, pos);
                session.setFor(item.dimension).add(pos.toLong());
                if (dispatchChunkLod(server, player, session, level, chunk)) {
                    sentThisTick++;
                }
            } else if (tick >= item.readyDeadlineTick + 80) {
                // Timed out waiting for chunk generation
                it.remove();
                level.getChunkSource().removeRegionTicket(ABYSS_LOD_TICKET, pos, 1, pos);
            }
        }

        if (sentThisTick >= budget && session.inFlight.size() >= MAX_IN_FLIGHT_TICKETS) {
            return;
        }

        // 2. Build ordered list of target layers around player's current layer
        List<ResourceKey<Level>> targetDims = buildTargetDimensions(playerDim);
        if (targetDims.isEmpty()) {
            return;
        }

        int effectiveRadius = Mth.clamp(Math.min(Config.LOD_SYNC_RADIUS_CHUNKS, session.clientRequestedRadius), 8, MAX_SPIRAL_RADIUS);
        int maxDistSq = effectiveRadius * effectiveRadius;
        double maxAbyssShellBlocks = AbyssShape.maxOverallShellRadius() + 32.0;

        // Center spiral at (0, 0) when the player is near the Abyss so the entire chasm ring streams symmetrically;
        // otherwise center on the player's current chunk.
        double distFromOriginSq = player.getX() * player.getX() + player.getZ() * player.getZ();
        double abyssOuterR = maxAbyssShellBlocks + Config.outerRimWidth() + 256.0;
        int centerX = distFromOriginSq <= abyssOuterR * abyssOuterR ? 0 : playerChunk.x;
        int centerZ = distFromOriginSq <= abyssOuterR * abyssOuterR ? 0 : playerChunk.z;

        int vanillaSkipRadius = Math.max(4, server.getPlayerList().getViewDistance() - 2);
        int portalSkipRadius = Math.max(0, Config.PORTAL_CHUNK_LOAD_RADIUS - 2);

        int stepsChecked = 0;
        int maxStepsThisTick = 320;

        while (stepsChecked < maxStepsThisTick
                && (sentThisTick < budget || session.inFlight.size() < MAX_IN_FLIGHT_TICKETS)) {
            if (session.scanCursor >= SPIRAL_DX.length || SPIRAL_DIST_SQ[session.scanCursor] > maxDistSq) {
                // Reached outer radius for current pass; wrap slowly on a 4-second cadence
                if (tick % 80 == 0) {
                    session.scanCursor = 0;
                }
                break;
            }

            ResourceKey<Level> dim = targetDims.get(session.layerCycleIndex % targetDims.size());
            int cx = centerX + SPIRAL_DX[session.scanCursor];
            int cz = centerZ + SPIRAL_DZ[session.scanCursor];

            session.layerCycleIndex++;
            if (session.layerCycleIndex >= targetDims.size()) {
                session.layerCycleIndex = 0;
                session.scanCursor++;
            }
            stepsChecked++;

            ServerLevel level = server.getLevel(dim);
            if (level == null) {
                continue;
            }

            // Skip solid out-of-bounds chunks in Abyss layer dimensions
            if (!dim.equals(Level.OVERWORLD)) {
                double minBlockX = Math.max(0.0, Math.abs(cx * 16.0 + 8.0) - 12.0);
                double minBlockZ = Math.max(0.0, Math.abs(cz * 16.0 + 8.0) - 12.0);
                if (minBlockX * minBlockX + minBlockZ * minBlockZ > maxAbyssShellBlocks * maxAbyssShellBlocks) {
                    continue;
                }
            }

            // Skip chunks already inside the player's normal vanilla chunk load window on their current dimension
            int pdx = cx - playerChunk.x;
            int pdz = cz - playerChunk.z;
            if (dim.equals(playerDim)) {
                if (Math.max(Math.abs(pdx), Math.abs(pdz)) <= vanillaSkipRadius) {
                    continue;
                }
            } else if (Math.abs(AbyssPortals.indexOfLayer(dim) - AbyssPortals.indexOfLayer(playerDim)) == 1) {
                // Adjacent portal layer chunks right next to the portal loader center are already sent by Immersive Portals
                int loaderCx = (Config.PORTAL_CHUNK_LOAD_RADIUS * 16.0 >= AbyssShape.maxOverallShellRadius() + 24.0) ? 0 : playerChunk.x;
                int loaderCz = (Config.PORTAL_CHUNK_LOAD_RADIUS * 16.0 >= AbyssShape.maxOverallShellRadius() + 24.0) ? 0 : playerChunk.z;
                if (Math.max(Math.abs(cx - loaderCx), Math.abs(cz - loaderCz)) <= portalSkipRadius) {
                    continue;
                }
            }

            long chunkKey = ChunkPos.asLong(cx, cz);
            LongOpenHashSet done = session.setFor(dim);
            if (done.contains(chunkKey) || session.isInFlight(dim, cx, cz)) {
                continue;
            }

            // Fast path: chunk is already loaded in memory with valid lighting
            LevelChunk loaded = level.getChunkSource().getChunkNow(cx, cz);
            if (loaded != null && loaded.isLightCorrect()) {
                if (sentThisTick < budget) {
                    done.add(chunkKey);
                    if (dispatchChunkLod(server, player, session, level, loaded)) {
                        sentThisTick++;
                    }
                }
                continue;
            }

            // Async ticket path: load existing chunk from region file, or auto-generate if enabled & server MSPT is healthy
            if (session.inFlight.size() < MAX_IN_FLIGHT_TICKETS) {
                boolean existsOnDisk = REGION_CACHE.chunkExistsOnDisk(server, level, cx, cz, tick);
                if (existsOnDisk || (Config.LOD_AUTO_GENERATE && serverHealthyForWorldgen)) {
                    ChunkPos pos = new ChunkPos(cx, cz);
                    level.getChunkSource().addRegionTicket(ABYSS_LOD_TICKET, pos, 1, pos);
                    session.inFlight.add(new InFlightChunk(dim, cx, cz, tick + 60));
                }
            }
        }
    }

    private static List<ResourceKey<Level>> buildTargetDimensions(ResourceKey<Level> currentDim) {
        ResourceKey<Level>[] stack = AbyssPortals.stack();
        int curIdx = AbyssPortals.indexOfLayer(currentDim);
        List<ResourceKey<Level>> result = new ArrayList<>(stack.length);
        if (curIdx < 0) {
            result.add(currentDim);
            return result;
        }
        int maxDelta = Mth.clamp(Config.LOD_MAX_LAYERS_AHEAD, 1, stack.length - 1);
        result.add(stack[curIdx]);
        for (int d = 1; d <= maxDelta; d++) {
            if (curIdx + d < stack.length) {
                result.add(stack[curIdx + d]);
            }
            if (curIdx - d >= 0) {
                result.add(stack[curIdx - d]);
            }
        }
        return result;
    }

    private static boolean dispatchChunkLod(
            MinecraftServer server,
            ServerPlayer player,
            PlayerLodSession session,
            ServerLevel level,
            LevelChunk chunk) {
        byte[] rawBytes = AbyssLodPackets.extractRawColumnBytes(level, chunk);
        if (rawBytes == null) {
            return false;
        }

        UUID playerId = player.getUUID();
        ResourceLocation dimId = level.dimension().location();
        ResourceLocation dimTypeId = level.dimensionTypeRegistration().unwrapKey()
                .map(ResourceKey::location)
                .orElseGet(() -> new ResourceLocation("minecraft", "overworld"));
        long biomeZoomSeed = BiomeManager.obfuscateSeed(level.getSeed());
        int cx = chunk.getPos().x;
        int cz = chunk.getPos().z;

        session.streamedCount++;
        TOTAL_CHUNKS_STREAMED.incrementAndGet();

        ExecutorService exec = encoderExecutor;
        if (exec == null || exec.isShutdown()) {
            return false;
        }

        exec.submit(() -> {
            try {
                byte[] compressed = AbyssLodPackets.compressZlib(rawBytes);
                server.execute(() -> {
                    ServerPlayer target = server.getPlayerList().getPlayer(playerId);
                    if (target == null || target.isRemoved()) {
                        return;
                    }
                    FriendlyByteBuf out = PacketByteBufs.create();
                    out.writeResourceLocation(dimId);
                    out.writeResourceLocation(dimTypeId);
                    out.writeLong(biomeZoomSeed);
                    out.writeInt(cx);
                    out.writeInt(cz);
                    out.writeVarInt(rawBytes.length);
                    out.writeByteArray(compressed);
                    ServerPlayNetworking.send(target, AbyssLodPackets.LOD_CHUNK_S2C, out);
                });
            } catch (Exception e) {
                AbyssMod.LOGGER.warn("[Abyss LOD] Failed encoding chunk ({}, {}) in {}", cx, cz, dimId, e);
            }
        });
        return true;
    }
}
