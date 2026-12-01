package com.abyss.client;

import com.abyss.AbyssMod;
import com.abyss.world.AbyssShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.ducks.IEParticleManager;

/**
 * Renders the cascading waterfall dispersion & fading mist effect whenever a fluid stream
 * inside the Abyss reaches a layer boundary or atomizes in mid-air.
 */
public final class AbyssWaterfallMistClient {
    private AbyssWaterfallMistClient() {}

    /** Maximum waterfall emitter tips processed per client tick to keep FPS high and steady. */
    private static final int MAX_EMITTERS_PER_TICK = 48;

    private static int clientTick = 0;

    public static void tick(Minecraft client) {
        if (client.isPaused() || client.level == null || client.player == null) {
            return;
        }
        clientTick++;

        Vec3 camPos = client.gameRenderer.getMainCamera().getPosition();
        double maxR = AbyssShape.maxOverallShellRadius() + 40.0;
        if (camPos.x * camPos.x + camPos.z * camPos.z > maxR * maxR) {
            return;
        }

        ClientLevel currentLevel = client.level;
        RandomSource random = currentLevel.random;
        int emitted = 0;

        // 1. Scan chunks in the player's current dimension for mid-air waterfall tips and floor boundary hits.
        emitted += scanCurrentDimensionTips(client, currentLevel, camPos, random, MAX_EMITTERS_PER_TICK);

        // 2. If the player is near the top of Layer 1 or Layer 2, also check the floor of the upper dimension
        //    so waterfalls hitting the boundary above continue dispersing into the player's layer.
        if (emitted < MAX_EMITTERS_PER_TICK && ClientWorldLoader.getIsInitialized()) {
            ResourceKey<Level> upperDim = getUpperDimension(currentLevel.dimension());
            if (upperDim != null && camPos.y > currentLevel.getMaxBuildHeight() - 180) {
                ClientLevel upperLevel = ClientWorldLoader.getWorld(upperDim);
                if (upperLevel != null) {
                    scanUpperBoundaryIntoLower(client, upperLevel, currentLevel, camPos, random,
                            MAX_EMITTERS_PER_TICK - emitted);
                }
            }
        }
    }

    private static int scanCurrentDimensionTips(Minecraft client, ClientLevel level, Vec3 camPos,
                                                RandomSource random, int budget) {
        int emitted = 0;
        int camChunkX = Mth.floor(camPos.x) >> 4;
        int camChunkZ = Mth.floor(camPos.z) >> 4;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        int minSecY = Math.max(0, (Mth.floor(camPos.y - 96) - minY) >> 4);
        int maxSecY = Math.min(level.getSectionsCount() - 1, (Mth.floor(camPos.y + 96) - minY) >> 4);

        ResourceKey<Level> lowerDim = getLowerDimension(level.dimension());
        ClientLevel lowerLevel = (lowerDim != null && ClientWorldLoader.getIsInitialized())
                ? ClientWorldLoader.getWorld(lowerDim) : null;

        BlockPos.MutableBlockPos belowPos = new BlockPos.MutableBlockPos();

        for (int r = 0; r <= 7 && emitted < budget; r++) {
            for (int dx = -r; dx <= r && emitted < budget; dx++) {
                for (int dz = -r; dz <= r && emitted < budget; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int cx = camChunkX + dx;
                    int cz = camChunkZ + dz;
                    // Stagger distant chunks across alternate ticks.
                    if (r >= 4 && ((cx + cz + clientTick) & 1) != 0) {
                        continue;
                    }
                    if (!level.getChunkSource().hasChunk(cx, cz)) {
                        continue;
                    }
                    LevelChunk chunk = level.getChunk(cx, cz);
                    LevelChunkSection[] sections = chunk.getSections();

                    for (int secIdx = minSecY; secIdx <= maxSecY && emitted < budget; secIdx++) {
                        LevelChunkSection sec = sections[secIdx];
                        if (sec == null || sec.hasOnlyAir()) {
                            continue;
                        }
                        int secBaseY = minY + (secIdx << 4);
                        // Sample 8 random columns per non-empty section per tick for organic, lag-free coverage.
                        for (int sample = 0; sample < 8 && emitted < budget; sample++) {
                            int lx = random.nextInt(16);
                            int lz = random.nextInt(16);
                            int x = (cx << 4) + lx;
                            int z = (cz << 4) + lz;

                            for (int ly = 0; ly < 16; ly++) {
                                FluidState fs = sec.getFluidState(lx, ly, lz);
                                if (fs.isEmpty()) {
                                    continue;
                                }
                                int y = secBaseY + ly;
                                int depth = AbyssShape.depthOf(level.dimension(), y, maxY);
                                if (depth == Integer.MIN_VALUE || !AbyssShape.isOpen(x, z, depth)) {
                                    continue;
                                }

                                boolean isLava = fs.is(FluidTags.LAVA);
                                if (y == minY) {
                                    // Fluid hit the bottom boundary of this dimension!
                                    spawnBoundaryFoam(client, level, x + 0.5, y + 0.2, z + 0.5, isLava, random);
                                    if (lowerLevel != null) {
                                        spawnWaterfallCascade(client, lowerLevel,
                                                x + 0.5, lowerLevel.getMaxBuildHeight() - 0.1, z + 0.5,
                                                isLava, random);
                                    }
                                    emitted++;
                                    break;
                                }

                                belowPos.set(x, y - 1, z);
                                if (chunk.getBlockState(belowPos).isAir()) {
                                    // Mid-air waterfall tip! Dissolve into cascading spray & fading mist.
                                    spawnWaterfallCascade(client, level, x + 0.5, y + 0.05, z + 0.5, isLava, random);
                                    emitted++;
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }
        return emitted;
    }

    private static void scanUpperBoundaryIntoLower(Minecraft client, ClientLevel upperLevel, ClientLevel lowerLevel,
                                                   Vec3 camPos, RandomSource random, int budget) {
        int emitted = 0;
        int camChunkX = Mth.floor(camPos.x) >> 4;
        int camChunkZ = Mth.floor(camPos.z) >> 4;
        double lowerTopY = lowerLevel.getMaxBuildHeight() - 0.1;

        for (int dx = -6; dx <= 6 && emitted < budget; dx++) {
            for (int dz = -6; dz <= 6 && emitted < budget; dz++) {
                int cx = camChunkX + dx;
                int cz = camChunkZ + dz;
                if (!upperLevel.getChunkSource().hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk upperChunk = upperLevel.getChunk(cx, cz);
                LevelChunkSection bottomSec = upperChunk.getSection(0);
                if (bottomSec == null || bottomSec.hasOnlyAir()) {
                    continue;
                }
                for (int sample = 0; sample < 6 && emitted < budget; sample++) {
                    int lx = random.nextInt(16);
                    int lz = random.nextInt(16);
                    FluidState fs = bottomSec.getFluidState(lx, 0, lz);
                    if (fs.isEmpty()) {
                        continue;
                    }
                    int x = (cx << 4) + lx;
                    int z = (cz << 4) + lz;
                    boolean isLava = fs.is(FluidTags.LAVA);
                    spawnWaterfallCascade(client, lowerLevel, x + 0.5, lowerTopY, z + 0.5, isLava, random);
                    emitted++;
                }
            }
        }
    }

    /**
     * Spawns a 3-stage waterfall dispersion below a fluid tip:
     * <ol>
     *   <li><b>Tapered Liquid Core (0..5m):</b> Deep water-blue stream blending out of the fluid block.</li>
     *   <li><b>Foaming Whitewater Spray (2..15m):</b> Cyan-white foam and droplets fanning radially outward.</li>
     *   <li><b>Fading Mist Curtain (6..32m):</b> Soft translucent mist that widens and fades to alpha = 0.</li>
     * </ol>
     */
    private static void spawnWaterfallCascade(Minecraft client, ClientLevel targetWorld,
                                              double x, double y, double z,
                                              boolean isLava, RandomSource random) {
        ClientLevel prevLevel = client.level;
        ((IEParticleManager) client.particleEngine).ip_setWorld(targetWorld);
        client.level = targetWorld;
        try {
            if (isLava) {
                spawnLavaCascade(client, x, y, z, random);
                return;
            }

            // Stage 1: Tapered water-blue liquid core directly under the waterfall tip.
            double coreAngle = random.nextDouble() * (Math.PI * 2.0);
            double coreRadius = random.nextDouble() * 0.28;
            double cx = x + Math.cos(coreAngle) * coreRadius;
            double cz = z + Math.sin(coreAngle) * coreRadius;
            double cy = y - random.nextDouble() * 1.4;
            Particle core = client.particleEngine.createParticle(
                    ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    cx, cy, cz,
                    Math.cos(coreAngle) * 0.012,
                    -0.38 - random.nextDouble() * 0.14,
                    Math.sin(coreAngle) * 0.012
            );
            if (core != null) {
                core.setColor(0.26f, 0.54f, 0.95f);
                core.scale(0.32f + random.nextFloat() * 0.18f);
                core.setLifetime(42 + random.nextInt(12));
            }

            // Stage 2: Foaming cyan-white spray fanning outward as it falls.
            double sprayAngle = random.nextDouble() * (Math.PI * 2.0);
            double sprayDist = 0.15 + random.nextDouble() * 0.55;
            double sx = x + Math.cos(sprayAngle) * sprayDist;
            double sz = z + Math.sin(sprayAngle) * sprayDist;
            double sy = y - 1.5 - random.nextDouble() * 4.5;
            double outSpeed = 0.025 + random.nextDouble() * 0.055;
            Particle spray = client.particleEngine.createParticle(
                    ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    sx, sy, sz,
                    Math.cos(sprayAngle) * outSpeed,
                    -0.32 - random.nextDouble() * 0.12,
                    Math.sin(sprayAngle) * outSpeed
            );
            if (spray != null) {
                spray.setColor(0.66f, 0.86f, 0.99f);
                spray.scale(0.55f + random.nextFloat() * 0.30f);
                spray.setLifetime(50 + random.nextInt(14));
            }

            // Stage 3: Billowing translucent waterfall mist that spreads wide and gradually fades out.
            double mistAngle = random.nextDouble() * (Math.PI * 2.0);
            double mistDist = 0.35 + random.nextDouble() * 1.25;
            double mx = x + Math.cos(mistAngle) * mistDist;
            double mz = z + Math.sin(mistAngle) * mistDist;
            double my = y - 5.0 - random.nextDouble() * 9.0;
            double mistOut = 0.04 + random.nextDouble() * 0.07;
            Particle mist = client.particleEngine.createParticle(
                    ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    mx, my, mz,
                    Math.cos(mistAngle) * mistOut,
                    -0.22 - random.nextDouble() * 0.10,
                    Math.sin(mistAngle) * mistOut
            );
            if (mist != null) {
                mist.setColor(0.90f, 0.96f, 1.00f);
                mist.scale(0.85f + random.nextFloat() * 0.45f);
                mist.setLifetime(54 + random.nextInt(14));
            }

            // Fine water droplets & splash sparkles around the cascade.
            ParticleOptions droplet = random.nextBoolean() ? ParticleTypes.FALLING_WATER : ParticleTypes.SPLASH;
            targetWorld.addAlwaysVisibleParticle(
                    droplet, true,
                    x + (random.nextDouble() - 0.5) * 1.2,
                    y - random.nextDouble() * 6.0,
                    z + (random.nextDouble() - 0.5) * 1.2,
                    (random.nextDouble() - 0.5) * 0.08,
                    -0.25,
                    (random.nextDouble() - 0.5) * 0.08
            );
        } finally {
            client.level = prevLevel;
            ((IEParticleManager) client.particleEngine).ip_setWorld(prevLevel);
        }
    }

    private static void spawnLavaCascade(Minecraft client, double x, double y, double z, RandomSource random) {
        double angle = random.nextDouble() * (Math.PI * 2.0);
        double out = 0.02 + random.nextDouble() * 0.05;
        Particle ember = client.particleEngine.createParticle(
                ParticleTypes.CAMPFIRE_COSY_SMOKE,
                x + (random.nextDouble() - 0.5) * 0.6,
                y - random.nextDouble() * 3.0,
                z + (random.nextDouble() - 0.5) * 0.6,
                Math.cos(angle) * out,
                -0.28 - random.nextDouble() * 0.10,
                Math.sin(angle) * out
        );
        if (ember != null) {
            ember.setColor(1.0f, 0.42f + random.nextFloat() * 0.25f, 0.08f);
            ember.scale(0.45f + random.nextFloat() * 0.30f);
            ember.setLifetime(45 + random.nextInt(15));
        }
        if (random.nextInt(3) == 0) {
            client.particleEngine.createParticle(ParticleTypes.LAVA, x, y - 0.5, z, 0, -0.1, 0);
        }
    }

    private static void spawnBoundaryFoam(Minecraft client, ClientLevel level,
                                          double x, double y, double z,
                                          boolean isLava, RandomSource random) {
        ClientLevel prevLevel = client.level;
        ((IEParticleManager) client.particleEngine).ip_setWorld(level);
        client.level = level;
        try {
            Particle foam = client.particleEngine.createParticle(
                    ParticleTypes.CLOUD,
                    x + (random.nextDouble() - 0.5) * 0.7,
                    y,
                    z + (random.nextDouble() - 0.5) * 0.7,
                    (random.nextDouble() - 0.5) * 0.03,
                    -0.12,
                    (random.nextDouble() - 0.5) * 0.03
            );
            if (foam != null) {
                if (isLava) {
                    foam.setColor(1.0f, 0.5f, 0.12f);
                } else {
                    foam.setColor(0.72f, 0.88f, 1.0f);
                }
                foam.scale(1.2f);
                foam.setLifetime(18 + random.nextInt(8));
            }
        } finally {
            client.level = prevLevel;
            ((IEParticleManager) client.particleEngine).ip_setWorld(prevLevel);
        }
    }

    private static ResourceKey<Level> getLowerDimension(ResourceKey<Level> current) {
        if (current == Level.OVERWORLD) return AbyssMod.LAYER_1;
        if (current == AbyssMod.LAYER_1) return AbyssMod.LAYER_2;
        if (current == AbyssMod.LAYER_2) return AbyssMod.LAYER_3;
        if (current == AbyssMod.LAYER_3) return AbyssMod.LAYER_4;
        if (current == AbyssMod.LAYER_4) return AbyssMod.LAYER_5;
        if (current == AbyssMod.LAYER_5) return AbyssMod.LAYER_6;
        if (current == AbyssMod.LAYER_6) return AbyssMod.LAYER_7;
        return null;
    }

    private static ResourceKey<Level> getUpperDimension(ResourceKey<Level> current) {
        if (current == AbyssMod.LAYER_1) return Level.OVERWORLD;
        if (current == AbyssMod.LAYER_2) return AbyssMod.LAYER_1;
        if (current == AbyssMod.LAYER_3) return AbyssMod.LAYER_2;
        if (current == AbyssMod.LAYER_4) return AbyssMod.LAYER_3;
        if (current == AbyssMod.LAYER_5) return AbyssMod.LAYER_4;
        if (current == AbyssMod.LAYER_6) return AbyssMod.LAYER_5;
        if (current == AbyssMod.LAYER_7) return AbyssMod.LAYER_6;
        return null;
    }
}
