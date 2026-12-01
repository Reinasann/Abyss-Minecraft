package com.abyss.world;

import com.abyss.AbyssMod;
import com.abyss.Config;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

/**
 * Stacks the dimensions with Immersive Portals "vertical connecting portals":
 * the floor of each dimension is a world-wide portal into the ceiling of the next one.
 * You can see through it and fall/fly through it without any loading screen.
 * <p>
 * Outside the hole the Overworld floor is bedrock and the layer ceilings are solid rock,
 * so the connection is only reachable through the Abyss itself.
 */
public final class AbyssPortals {
    private AbyssPortals() {}

    /** Top to bottom. Add LAYER_3 ... here as more layers are created. */
    private static final ResourceKey<Level>[] STACK = createStack();

    @SuppressWarnings("unchecked")
    private static ResourceKey<Level>[] createStack() {
        return new ResourceKey[]{
                Level.OVERWORLD,
                AbyssMod.LAYER_1,
                AbyssMod.LAYER_2,
                AbyssMod.LAYER_3,
                AbyssMod.LAYER_4,
                AbyssMod.LAYER_5,
                AbyssMod.LAYER_6,
                AbyssMod.LAYER_7
        };
    }

    public static ResourceKey<Level>[] stack() {
        return STACK;
    }

    public static int indexOfLayer(ResourceKey<Level> dim) {
        for (int i = 0; i < STACK.length; i++) {
            if (STACK[i].equals(dim)) {
                return i;
            }
        }
        return -1;
    }

    public static void applyServerPortalConfig() {
        IPGlobal.enableServerPerformanceAdjustment = false;
        IPGlobal.indirectLoadingRadiusCap = Mth.clamp(Config.PORTAL_CHUNK_LOAD_RADIUS, 2, 64);
    }

    public static void connectLayers(MinecraftServer server) {
        applyServerPortalConfig();

        for (int i = 0; i + 1 < STACK.length; i++) {
            ResourceKey<Level> up = STACK[i];
            ResourceKey<Level> down = STACK[i + 1];
            if (server.getLevel(up) == null || server.getLevel(down) == null) {
                AbyssMod.LOGGER.error("Missing dimension, cannot connect {} -> {}", up.location(), down.location());
                continue;
            }
            // connect() replaces any existing connector, so doing this on every start is safe.
            VerticalConnectingPortal.connectMutually(up, down, false);
            AbyssMod.LOGGER.info("Abyss connected: {} <-> {}", up.location(), down.location());
        }
    }
}
