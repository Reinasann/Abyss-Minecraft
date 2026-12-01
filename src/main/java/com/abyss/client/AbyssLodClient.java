package com.abyss.client;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.lod.AbyssLodPackets;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Client-side receiver for Abyss Server -> Voxy LOD streaming and live portal configuration sync.
 */
public final class AbyssLodClient {
    private AbyssLodClient() {}

    private static volatile boolean pendingHello = false;
    private static int helloDelayTicks = 0;
    private static ExecutorService decoderExecutor;
    private static final AtomicLong RECEIVED_COLUMNS = new AtomicLong();

    public static void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (VoxyClientBridge.isAvailable()) {
                pendingHello = true;
                helloDelayTicks = 20; // Wait 1s so VoxyClientInstance & dimension registries finish initializing
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            pendingHello = false;
            if (decoderExecutor != null) {
                decoderExecutor.shutdownNow();
                decoderExecutor = null;
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (pendingHello && client.level != null && client.getConnection() != null) {
                if (helloDelayTicks > 0) {
                    helloDelayTicks--;
                    return;
                }
                pendingHello = false;
                sendHello();
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(AbyssLodPackets.PORTAL_CONFIG_S2C, (client, handler, buf, responseSender) -> {
            FriendlyByteBuf copy = PacketByteBufs.copy(buf);
            client.execute(() -> {
                try {
                    AbyssLodPackets.readIntoPortalConfig(copy);
                    AbyssClient.applyClientPortalConfig();
                } finally {
                    copy.release();
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(AbyssLodPackets.LOD_CHUNK_S2C, (client, handler, buf, responseSender) -> {
            ResourceLocation dimId = buf.readResourceLocation();
            ResourceLocation dimTypeId = buf.readResourceLocation();
            long biomeZoomSeed = buf.readLong();
            int cx = buf.readInt();
            int cz = buf.readInt();
            int rawLength = buf.readVarInt();
            byte[] compressed = buf.readByteArray();

            if (!VoxyClientBridge.isAvailable()) {
                return;
            }

            ensureDecoderExecutor().submit(() -> decodeAndIngestColumn(
                    client, dimId, dimTypeId, biomeZoomSeed, cx, cz, rawLength, compressed
            ));
        });
    }

    public static void sendHello() {
        if (!VoxyClientBridge.isAvailable() || !ClientPlayNetworking.canSend(AbyssLodPackets.LOD_HELLO_C2S)) {
            return;
        }
        FriendlyByteBuf buf = PacketByteBufs.create();
        int radius = VoxyClientBridge.getPreferredSyncRadiusChunks(Config.LOD_SYNC_RADIUS_CHUNKS);
        buf.writeVarInt(radius);
        ClientPlayNetworking.send(AbyssLodPackets.LOD_HELLO_C2S, buf);
    }

    public static void pushConfigToServerIfConnected() {
        if (ClientPlayNetworking.canSend(AbyssLodPackets.PORTAL_CONFIG_C2S)) {
            ClientPlayNetworking.send(AbyssLodPackets.PORTAL_CONFIG_C2S, AbyssLodPackets.createPortalConfigBuf());
            sendHello();
        }
    }

    public static long getReceivedColumnsCount() {
        return RECEIVED_COLUMNS.get();
    }

    private static synchronized ExecutorService ensureDecoderExecutor() {
        if (decoderExecutor == null || decoderExecutor.isShutdown()) {
            decoderExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Abyss-LOD-Decoder");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            });
        }
        return decoderExecutor;
    }

    private static void decodeAndIngestColumn(
            Minecraft client,
            ResourceLocation dimId,
            ResourceLocation dimTypeId,
            long biomeZoomSeed,
            int cx,
            int cz,
            int rawLength,
            byte[] compressed) {
        ClientLevel refLevel = client.level;
        if (refLevel == null) {
            return;
        }
        Object worldIdentifier = VoxyClientBridge.resolveWorldIdentifier(dimId, dimTypeId, biomeZoomSeed);
        if (worldIdentifier == null) {
            return;
        }

        Registry<Biome> biomeRegistry;
        try {
            biomeRegistry = refLevel.registryAccess().registryOrThrow(Registries.BIOME);
        } catch (Exception e) {
            return;
        }

        try {
            byte[] raw = AbyssLodPackets.decompressZlib(compressed, rawLength);
            FriendlyByteBuf in = new FriendlyByteBuf(Unpooled.wrappedBuffer(raw));
            try {
                int sectionCount = in.readInt();
                for (int i = 0; i < sectionCount; i++) {
                    int sy = in.readShort();
                    int flags = in.readUnsignedByte();

                    LevelChunkSection section = new LevelChunkSection(biomeRegistry);
                    if ((flags & AbyssLodPackets.FLAG_HAS_BLOCKS) != 0) {
                        section.read(in);
                    }

                    DataLayer blockLight = null;
                    if ((flags & AbyssLodPackets.FLAG_HAS_BLOCK_LIGHT) != 0) {
                        byte[] blBytes = new byte[2048];
                        in.readBytes(blBytes);
                        blockLight = new DataLayer(blBytes);
                    }

                    DataLayer skyLight = null;
                    if ((flags & AbyssLodPackets.FLAG_HAS_SKY_LIGHT) != 0) {
                        byte[] slBytes = new byte[2048];
                        in.readBytes(slBytes);
                        skyLight = new DataLayer(slBytes);
                    }

                    VoxyClientBridge.ingestSection(worldIdentifier, section, cx, sy, cz, blockLight, skyLight);
                }
                RECEIVED_COLUMNS.incrementAndGet();
            } finally {
                in.release();
            }
        } catch (Exception e) {
            AbyssMod.LOGGER.warn("[Abyss LOD] Failed decoding streamed chunk ({}, {}) for {}", cx, cz, dimId, e);
        }
    }
}
