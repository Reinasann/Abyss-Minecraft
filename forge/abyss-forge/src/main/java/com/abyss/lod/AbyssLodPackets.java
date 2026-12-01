package com.abyss.lod;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.client.AbyssLodClient;
import io.netty.buffer.Unpooled;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Forge {@link SimpleChannel} and compact Zlib-compressed section + lighting codec
 * for streaming distant Abyss chunks from the Forge Server directly into Voxy on the Client.
 */
public final class AbyssLodPackets {
    private AbyssLodPackets() {}

    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            AbyssMod.id("lod_channel"),
            () -> PROTOCOL_VERSION,
            NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION),
            NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION)
    );

    public static final int FLAG_HAS_BLOCKS = 1;
    public static final int FLAG_HAS_BLOCK_LIGHT = 2;
    public static final int FLAG_HAS_SKY_LIGHT = 4;

    public record LodHelloC2S(int requestedRadius) {
        public static void encode(LodHelloC2S msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.requestedRadius);
        }

        public static LodHelloC2S decode(FriendlyByteBuf buf) {
            return new LodHelloC2S(buf.readVarInt());
        }

        public static void handle(LodHelloC2S msg, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender();
                if (sender != null) {
                    AbyssLodServer.onClientHello(sender, msg.requestedRadius);
                }
            });
            ctx.setPacketHandled(true);
        }
    }

    public record LodChunkS2C(
            ResourceLocation dimId,
            ResourceLocation dimTypeId,
            long biomeZoomSeed,
            int cx,
            int cz,
            int rawLength,
            byte[] compressed
    ) {
        public static void encode(LodChunkS2C msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.dimId);
            buf.writeResourceLocation(msg.dimTypeId);
            buf.writeLong(msg.biomeZoomSeed);
            buf.writeInt(msg.cx);
            buf.writeInt(msg.cz);
            buf.writeVarInt(msg.rawLength);
            buf.writeByteArray(msg.compressed);
        }

        public static LodChunkS2C decode(FriendlyByteBuf buf) {
            return new LodChunkS2C(
                    buf.readResourceLocation(),
                    buf.readResourceLocation(),
                    buf.readLong(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readVarInt(),
                    buf.readByteArray()
            );
        }

        public static void handle(LodChunkS2C msg, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> AbyssLodClient.handleChunkPacket(msg));
            ctx.setPacketHandled(true);
        }
    }

    public record PortalConfigSyncS2C(
            int portalLoadRadius,
            int portalViewRadius,
            double portalRenderRange,
            int portalMaxLayers,
            boolean lodEnabled,
            int lodRadius,
            int lodChunksPerTick,
            boolean lodAutoGen,
            int lodLayerDepth
    ) {
        public static PortalConfigSyncS2C fromCurrentConfig() {
            return new PortalConfigSyncS2C(
                    Config.PORTAL_CHUNK_LOAD_RADIUS,
                    Config.PORTAL_VIEW_RADIUS_CHUNKS,
                    Config.PORTAL_RENDER_RANGE_BLOCKS,
                    Config.PORTAL_MAX_LAYERS,
                    Config.LOD_SERVER_STREAMING_ENABLED,
                    Config.LOD_SYNC_RADIUS_CHUNKS,
                    Config.LOD_CHUNKS_PER_TICK,
                    Config.LOD_AUTO_GENERATE,
                    Config.LOD_MAX_LAYERS_AHEAD
            );
        }

        public void applyToConfig() {
            Config.PORTAL_CHUNK_LOAD_RADIUS = Math.max(2, Math.min(64, portalLoadRadius));
            Config.PORTAL_VIEW_RADIUS_CHUNKS = Math.max(16, Math.min(1024, portalViewRadius));
            Config.PORTAL_RENDER_RANGE_BLOCKS = Math.max(256.0, Math.min(32768.0, portalRenderRange));
            Config.PORTAL_MAX_LAYERS = Math.max(1, Math.min(8, portalMaxLayers));
            Config.LOD_SERVER_STREAMING_ENABLED = lodEnabled;
            Config.LOD_SYNC_RADIUS_CHUNKS = Math.max(8, Math.min(128, lodRadius));
            Config.LOD_CHUNKS_PER_TICK = Math.max(1, Math.min(32, lodChunksPerTick));
            Config.LOD_AUTO_GENERATE = lodAutoGen;
            Config.LOD_MAX_LAYERS_AHEAD = Math.max(1, Math.min(7, lodLayerDepth));
        }

        public static void encode(PortalConfigSyncS2C msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.portalLoadRadius);
            buf.writeVarInt(msg.portalViewRadius);
            buf.writeDouble(msg.portalRenderRange);
            buf.writeVarInt(msg.portalMaxLayers);
            buf.writeBoolean(msg.lodEnabled);
            buf.writeVarInt(msg.lodRadius);
            buf.writeVarInt(msg.lodChunksPerTick);
            buf.writeBoolean(msg.lodAutoGen);
            buf.writeVarInt(msg.lodLayerDepth);
        }

        public static PortalConfigSyncS2C decode(FriendlyByteBuf buf) {
            return new PortalConfigSyncS2C(
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readDouble(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt()
            );
        }

        public static void handle(PortalConfigSyncS2C msg, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> AbyssLodClient.handleConfigSync(msg)));
            ctx.setPacketHandled(true);
        }
    }

    public record PortalConfigApplyC2S(PortalConfigSyncS2C payload) {
        public static void encode(PortalConfigApplyC2S msg, FriendlyByteBuf buf) {
            PortalConfigSyncS2C.encode(msg.payload, buf);
        }

        public static PortalConfigApplyC2S decode(FriendlyByteBuf buf) {
            return new PortalConfigApplyC2S(PortalConfigSyncS2C.decode(buf));
        }

        public static void handle(PortalConfigApplyC2S msg, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender();
                if (sender != null) {
                    AbyssLodServer.onClientConfigApply(sender, msg.payload);
                }
            });
            ctx.setPacketHandled(true);
        }
    }

    public static void registerChannel() {
        int id = 0;
        CHANNEL.registerMessage(id++, LodHelloC2S.class, LodHelloC2S::encode, LodHelloC2S::decode, LodHelloC2S::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, LodChunkS2C.class, LodChunkS2C::encode, LodChunkS2C::decode, LodChunkS2C::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PortalConfigSyncS2C.class, PortalConfigSyncS2C::encode, PortalConfigSyncS2C::decode, PortalConfigSyncS2C::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PortalConfigApplyC2S.class, PortalConfigApplyC2S::encode, PortalConfigApplyC2S::decode, PortalConfigApplyC2S::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    public static byte[] extractRawColumnBytes(ServerLevel level, LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        LevelLightEngine lightEngine = level.getLightEngine();
        var blockListener = lightEngine.getLayerListener(LightLayer.BLOCK);
        var skyListener = lightEngine.getLayerListener(LightLayer.SKY);

        int cx = chunk.getPos().x;
        int cz = chunk.getPos().z;
        int minSectionY = chunk.getMinSection();

        FriendlyByteBuf rawBuf = new FriendlyByteBuf(Unpooled.buffer(4096));
        try {
            int countWriterIndex = rawBuf.writerIndex();
            rawBuf.writeInt(0);
            int writtenSections = 0;

            for (int i = 0; i < sections.length; i++) {
                LevelChunkSection section = sections[i];
                if (section == null) {
                    continue;
                }
                int sy = minSectionY + i;
                boolean hasBlocks = !section.hasOnlyAir();

                SectionPos spos = SectionPos.of(cx, sy, cz);
                DataLayer bl = blockListener.getDataLayerData(spos);
                DataLayer sl = skyListener.getDataLayerData(spos);
                boolean hasBl = bl != null && !bl.isEmpty();
                boolean hasSl = sl != null && !sl.isEmpty();

                if (!hasBlocks && !hasBl && !hasSl) {
                    continue;
                }

                int flags = (hasBlocks ? FLAG_HAS_BLOCKS : 0)
                        | (hasBl ? FLAG_HAS_BLOCK_LIGHT : 0)
                        | (hasSl ? FLAG_HAS_SKY_LIGHT : 0);

                rawBuf.writeShort(sy);
                rawBuf.writeByte(flags);
                if (hasBlocks) {
                    section.write(rawBuf);
                }
                if (hasBl) {
                    byte[] data = bl.copy().getData();
                    rawBuf.writeBytes(data, 0, 2048);
                }
                if (hasSl) {
                    byte[] data = sl.copy().getData();
                    rawBuf.writeBytes(data, 0, 2048);
                }
                writtenSections++;
            }

            if (writtenSections == 0) {
                return null;
            }

            rawBuf.setInt(countWriterIndex, writtenSections);
            byte[] out = new byte[rawBuf.readableBytes()];
            rawBuf.readBytes(out);
            return out;
        } finally {
            rawBuf.release();
        }
    }

    public static byte[] compressZlib(byte[] raw) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.min(raw.length, 4096));
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DeflaterOutputStream dos = new DeflaterOutputStream(baos, deflater)) {
            dos.write(raw);
        } finally {
            deflater.end();
        }
        return baos.toByteArray();
    }

    public static byte[] decompressZlib(byte[] compressed, int expectedLength) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(expectedLength, 1024));
        try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            byte[] tmp = new byte[4096];
            int n;
            while ((n = iis.read(tmp)) != -1) {
                baos.write(tmp, 0, n);
            }
        }
        return baos.toByteArray();
    }
}
