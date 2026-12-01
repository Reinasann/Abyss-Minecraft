package com.abyss.client;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.lod.AbyssLodPackets;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Forge 1.20.1 client-side receiver for Abyss Server -> Voxy LOD streaming and portal config sync.
 */
public final class AbyssLodClient {
    private AbyssLodClient() {}

    private static volatile boolean pendingHello = false;
    private static int helloDelayTicks = 0;
    private static ExecutorService decoderExecutor;
    private static final AtomicLong RECEIVED_COLUMNS = new AtomicLong();

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> {
            if (VoxyClientBridge.isAvailable()) {
                pendingHello = true;
                helloDelayTicks = 20;
            }
        });

        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            pendingHello = false;
            if (decoderExecutor != null) {
                decoderExecutor.shutdownNow();
                decoderExecutor = null;
            }
        });

        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft client = Minecraft.getInstance();
            if (pendingHello && client.level != null && client.getConnection() != null) {
                if (helloDelayTicks > 0) {
                    helloDelayTicks--;
                    return;
                }
                pendingHello = false;
                sendHello();
            }
        });
    }

    public static void handleConfigSync(AbyssLodPackets.PortalConfigSyncS2C msg) {
        msg.applyToConfig();
        AbyssClient.applyClientPortalConfig();
    }

    public static void handleChunkPacket(AbyssLodPackets.LodChunkS2C msg) {
        if (!VoxyClientBridge.isAvailable()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        ensureDecoderExecutor().submit(() -> decodeAndIngestColumn(
                client,
                msg.dimId(),
                msg.dimTypeId(),
                msg.biomeZoomSeed(),
                msg.cx(),
                msg.cz(),
                msg.rawLength(),
                msg.compressed()
        ));
    }

    public static void sendHello() {
        if (!VoxyClientBridge.isAvailable() || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        int radius = VoxyClientBridge.getPreferredSyncRadiusChunks(Config.LOD_SYNC_RADIUS_CHUNKS);
        AbyssLodPackets.CHANNEL.sendToServer(new AbyssLodPackets.LodHelloC2S(radius));
    }

    public static void pushConfigToServerIfConnected() {
        if (Minecraft.getInstance().getConnection() != null) {
            AbyssLodPackets.CHANNEL.sendToServer(
                    new AbyssLodPackets.PortalConfigApplyC2S(AbyssLodPackets.PortalConfigSyncS2C.fromCurrentConfig())
            );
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
