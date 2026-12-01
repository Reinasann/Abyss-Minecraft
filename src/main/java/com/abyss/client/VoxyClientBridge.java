package com.abyss.client;

import com.abyss.AbyssMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.dimension.DimensionType;
import qouteall.imm_ptl.core.ClientWorldLoader;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/**
 * Runtime MethodHandle bridge from Abyss Client to Voxy's {@code VoxelIngestService} and {@code WorldIdentifier}.
 * <p>
 * Keeps Voxy strictly optional so Abyss runs cleanly whether Voxy is installed or not.
 */
public final class VoxyClientBridge {
    private VoxyClientBridge() {}

    private static final boolean VOXY_LOADED = FabricLoader.getInstance().isModLoaded("voxy");
    private static volatile boolean initialized = false;
    private static volatile boolean available = false;

    private static MethodHandle worldIdOfLevel;
    private static MethodHandle worldIdCtor;
    private static MethodHandle rawIngestById;
    private static Field sectionDistField;

    private static synchronized void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        if (!VOXY_LOADED) {
            return;
        }
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> worldIdClass = Class.forName("me.cortex.voxy.commonImpl.WorldIdentifier");
            Class<?> ingestClass = Class.forName("me.cortex.voxy.common.world.service.VoxelIngestService");

            worldIdOfLevel = lookup.findStatic(
                    worldIdClass,
                    "of",
                    MethodType.methodType(worldIdClass, Level.class)
            );
            worldIdCtor = lookup.findConstructor(
                    worldIdClass,
                    MethodType.methodType(void.class, ResourceKey.class, long.class, ResourceKey.class)
            );
            rawIngestById = lookup.findStatic(
                    ingestClass,
                    "rawIngest",
                    MethodType.methodType(
                            boolean.class,
                            worldIdClass,
                            LevelChunkSection.class,
                            int.class,
                            int.class,
                            int.class,
                            DataLayer.class,
                            DataLayer.class
                    )
            );

            try {
                Class<?> configClass = Class.forName("me.cortex.voxy.client.config.VoxyConfig");
                Field configInstanceField = configClass.getField("CONFIG");
                Object cfg = configInstanceField.get(null);
                if (cfg != null) {
                    sectionDistField = configClass.getField("sectionRenderDistance");
                }
            } catch (Throwable ignored) {
            }

            available = true;
            AbyssMod.LOGGER.info("[Abyss LOD] Connected client bridge to Voxy VoxelIngestService");
        } catch (Throwable t) {
            available = false;
            AbyssMod.LOGGER.warn("[Abyss LOD] Voxy detected but bridge binding failed", t);
        }
    }

    public static boolean isAvailable() {
        if (!VOXY_LOADED) {
            return false;
        }
        ensureInitialized();
        return available;
    }

    public static int getPreferredSyncRadiusChunks(int fallbackChunks) {
        if (!isAvailable()) {
            return fallbackChunks;
        }
        try {
            if (sectionDistField != null) {
                Class<?> configClass = Class.forName("me.cortex.voxy.client.config.VoxyConfig");
                Object cfg = configClass.getField("CONFIG").get(null);
                int voxyChunks = sectionDistField.getInt(cfg) * 32;
                return Math.min(128, Math.max(16, Math.min(fallbackChunks, voxyChunks)));
            }
        } catch (Throwable ignored) {
        }
        return fallbackChunks;
    }

    public static Object resolveWorldIdentifier(
            ResourceLocation dimId,
            ResourceLocation dimTypeId,
            long biomeZoomSeed) {
        if (!isAvailable()) {
            return null;
        }
        try {
            ResourceKey<Level> levelKey = ResourceKey.create(Registries.DIMENSION, dimId);
            Minecraft mc = Minecraft.getInstance();
            ClientLevel mainLevel = mc.level;
            if (mainLevel != null && mainLevel.dimension().equals(levelKey)) {
                Object id = worldIdOfLevel.invoke(mainLevel);
                if (id != null) {
                    return id;
                }
            }
            if (ClientWorldLoader.getIsInitialized()) {
                for (ClientLevel ipLevel : ClientWorldLoader.getClientWorlds()) {
                    if (ipLevel != null && ipLevel.dimension().equals(levelKey)) {
                        Object id = worldIdOfLevel.invoke(ipLevel);
                        if (id != null) {
                            return id;
                        }
                    }
                }
            }
            ResourceKey<DimensionType> typeKey = dimTypeId == null
                    ? null
                    : ResourceKey.create(Registries.DIMENSION_TYPE, dimTypeId);
            return worldIdCtor.invoke(levelKey, biomeZoomSeed, typeKey);
        } catch (Throwable t) {
            AbyssMod.LOGGER.warn("[Abyss LOD] Failed resolving Voxy WorldIdentifier for {}", dimId, t);
            return null;
        }
    }

    public static boolean ingestSection(
            Object worldIdentifier,
            LevelChunkSection section,
            int cx,
            int sy,
            int cz,
            DataLayer blockLight,
            DataLayer skyLight) {
        if (!isAvailable() || worldIdentifier == null) {
            return false;
        }
        try {
            return (boolean) rawIngestById.invoke(worldIdentifier, section, cx, sy, cz, blockLight, skyLight);
        } catch (Throwable t) {
            return false;
        }
    }
}
