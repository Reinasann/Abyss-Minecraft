package com.abyss.lod;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.world.AbyssPortals;
import com.abyss.world.AbyssShape;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.network.PacketDistributor;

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
 * Server-side Abyss LOD streamer for Forge 1.20.1.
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

    public static void onClientHello(ServerPlayer player, int requestedRadius) {
        PlayerLodSession session = SESSIONS.computeIfAbsent(player.getUUID(), id -> new PlayerLodSession(id, requestedRadius));
        session.clientRequestedRadius = Mth.clamp(requestedRadius, 8, MAX_SPIRAL_RADIUS);
        session.scanCursor = 0;
        AbyssMod.LOGGER.info("[Abyss LOD] Registered Voxy client {} (requested radius={} chunks)",
                player.getGameProfile().getName(), session.clientRequestedRadius);
        AbyssLodPackets.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                AbyssLodPackets.PortalConfigSyncS2C.fromCurrentConfig()
        );
    }

    public static void onClientConfigApply(ServerPlayer player, AbyssLodPackets.PortalConfigSyncS2C payload) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        if (server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2)) {
            payload.applyToConfig();
            Config.saveConfig();
            AbyssPortals.applyServerPortalConfig();
            broadcastPortalConfig(server);
            AbyssMod.LOGGER.info("[Abyss] Updated portal/LOD config from {}: portalLoad={} portalView={} lodStream={}",
                    player.getGameProfile().getName(),
                    Config.PORTAL_CHUNK_LOAD_RADIUS,
                    Config.PORTAL_VIEW_RADIUS_CHUNKS,
                    Config.LOD_SERVER_STREAMING_ENABLED);
        }
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                AbyssLodPackets.CHANNEL.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        AbyssLodPackets.PortalConfigSyncS2C.fromCurrentConfig()
                );
            }
        });

        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                PlayerLodSession removed = SESSIONS.remove(player.getUUID());
                if (removed != null && player.getServer() != null) {
                    removed.releaseAllTickets(player.getServer());
                }
            }
        });

        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> ensureExecutor());

        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> {
            MinecraftServer server = event.getServer();
            for (PlayerLodSession session : SESSIONS.values()) {
                session.releaseAllTickets(server);
            }
            SESSIONS.clear();
            if (encoderExecutor != null) {
                encoderExecutor.shutdownNow();
                encoderExecutor = null;
            }
        });

        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END && event.getServer() != null) {
                tickServer(event.getServer());
            }
        });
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
        AbyssLodPackets.PortalConfigSyncS2C pkt = AbyssLodPackets.PortalConfigSyncS2C.fromCurrentConfig();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            AbyssLodPackets.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), pkt);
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
                it.remove();
                level.getChunkSource().removeRegionTicket(ABYSS_LOD_TICKET, pos, 1, pos);
            }
        }

        if (sentThisTick >= budget && session.inFlight.size() >= MAX_IN_FLIGHT_TICKETS) {
            return;
        }

        List<ResourceKey<Level>> targetDims = buildTargetDimensions(playerDim);
        if (targetDims.isEmpty()) {
            return;
        }

        int effectiveRadius = Mth.clamp(Math.min(Config.LOD_SYNC_RADIUS_CHUNKS, session.clientRequestedRadius), 8, MAX_SPIRAL_RADIUS);
        int maxDistSq = effectiveRadius * effectiveRadius;
        double maxAbyssShellBlocks = AbyssShape.maxOverallShellRadius() + 32.0;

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

            if (!dim.equals(Level.OVERWORLD)) {
                double minBlockX = Math.max(0.0, Math.abs(cx * 16.0 + 8.0) - 12.0);
                double minBlockZ = Math.max(0.0, Math.abs(cz * 16.0 + 8.0) - 12.0);
                if (minBlockX * minBlockX + minBlockZ * minBlockZ > maxAbyssShellBlocks * maxAbyssShellBlocks) {
                    continue;
                }
            }

            int pdx = cx - playerChunk.x;
            int pdz = cz - playerChunk.z;
            if (dim.equals(playerDim)) {
                if (Math.max(Math.abs(pdx), Math.abs(pdz)) <= vanillaSkipRadius) {
                    continue;
                }
            } else if (Math.abs(AbyssPortals.indexOfLayer(dim) - AbyssPortals.indexOfLayer(playerDim)) == 1) {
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
                    AbyssLodPackets.CHANNEL.send(
                            PacketDistributor.PLAYER.with(() -> target),
                            new AbyssLodPackets.LodChunkS2C(dimId, dimTypeId, biomeZoomSeed, cx, cz, rawBytes.length, compressed)
                    );
                });
            } catch (Exception e) {
                AbyssMod.LOGGER.warn("[Abyss LOD] Failed encoding chunk ({}, {}) in {}", cx, cz, dimId, e);
            }
        });
        return true;
    }
}
