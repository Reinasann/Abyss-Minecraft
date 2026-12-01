package com.abyss.lod;

import com.abyss.AbyssMod;
import com.abyss.Config;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Shared network packet IDs and compact Zlib-compressed section + lighting codec
 * for streaming distant Abyss chunks from the Server directly into Voxy on the Client.
 */
public final class AbyssLodPackets {
    private AbyssLodPackets() {}

    /** C2S: Client notifies server that Voxy is active and requests LOD streaming up to preferred radius. */
    public static final ResourceLocation LOD_HELLO_C2S = AbyssMod.id("lod_hello");

    /** S2C: Server streams a compressed column of chunk sections + lighting for Voxy LOD ingestion. */
    public static final ResourceLocation LOD_CHUNK_S2C = AbyssMod.id("lod_chunk");

    /** S2C: Server broadcasts live portal/LOD config updates to connected clients. */
    public static final ResourceLocation PORTAL_CONFIG_S2C = AbyssMod.id("portal_config_sync");

    /** C2S: Singleplayer host or server op pushes updated portal/LOD config from the in-game GUI. */
    public static final ResourceLocation PORTAL_CONFIG_C2S = AbyssMod.id("portal_config_apply");

    public static final int FLAG_HAS_BLOCKS = 1;
    public static final int FLAG_HAS_BLOCK_LIGHT = 2;
    public static final int FLAG_HAS_SKY_LIGHT = 4;

    /**
     * Captures all non-empty / lit sections of {@code chunk} on the Server Thread into a raw byte array
     * suitable for off-thread Zlib compression. Returns {@code null} if the entire column is unlit air.
     */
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
            rawBuf.writeInt(0); // placeholder for written section count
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

    public static FriendlyByteBuf createPortalConfigBuf() {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(Config.PORTAL_CHUNK_LOAD_RADIUS);
        buf.writeVarInt(Config.PORTAL_VIEW_RADIUS_CHUNKS);
        buf.writeDouble(Config.PORTAL_RENDER_RANGE_BLOCKS);
        buf.writeVarInt(Config.PORTAL_MAX_LAYERS);
        buf.writeBoolean(Config.LOD_SERVER_STREAMING_ENABLED);
        buf.writeVarInt(Config.LOD_SYNC_RADIUS_CHUNKS);
        buf.writeVarInt(Config.LOD_CHUNKS_PER_TICK);
        buf.writeBoolean(Config.LOD_AUTO_GENERATE);
        buf.writeVarInt(Config.LOD_MAX_LAYERS_AHEAD);
        return buf;
    }

    public static void readIntoPortalConfig(FriendlyByteBuf buf) {
        Config.PORTAL_CHUNK_LOAD_RADIUS = Math.max(2, Math.min(64, buf.readVarInt()));
        Config.PORTAL_VIEW_RADIUS_CHUNKS = Math.max(16, Math.min(1024, buf.readVarInt()));
        Config.PORTAL_RENDER_RANGE_BLOCKS = Math.max(256.0, Math.min(32768.0, buf.readDouble()));
        Config.PORTAL_MAX_LAYERS = Math.max(1, Math.min(8, buf.readVarInt()));
        Config.LOD_SERVER_STREAMING_ENABLED = buf.readBoolean();
        Config.LOD_SYNC_RADIUS_CHUNKS = Math.max(8, Math.min(128, buf.readVarInt()));
        Config.LOD_CHUNKS_PER_TICK = Math.max(1, Math.min(32, buf.readVarInt()));
        Config.LOD_AUTO_GENERATE = buf.readBoolean();
        Config.LOD_MAX_LAYERS_AHEAD = Math.max(1, Math.min(7, buf.readVarInt()));
    }
}
