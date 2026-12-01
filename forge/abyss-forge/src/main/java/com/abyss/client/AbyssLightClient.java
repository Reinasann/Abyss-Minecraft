package com.abyss.client;

import com.abyss.AbyssMod;
import com.abyss.Config;
import com.abyss.world.AbyssShape;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.joml.Matrix4f;

/**
 * "Made in Abyss" style light inside the hole (visual only, client side):
 * <ul>
 *   <li>a soft glowing pillar of light down the centre of the Abyss,</li>
 *   <li>several thinner sun shafts that gently sway and shimmer,</li>
 *   <li>floating glowing motes around the player while inside the hole.</li>
 * </ul>
 * Everything is a function of the global Abyss depth, so the light continues seamlessly through
 * the Immersive Portals borders between the Overworld, Layer 1 and Layer 2.
 */
public final class AbyssLightClient {
    private AbyssLightClient() {}

    /** Height of one beam segment (blocks). */
    private static final double SEGMENT = 16.0;
    /** Beams are drawn this far above / below the camera, then fade out. */
    private static final double VIEW_RANGE = 384.0;

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                tickMotes(Minecraft.getInstance());
            }
        });
    }

    // ------------------------------------------------------------------ beams

    private static void render(PoseStack matrixStack, Camera camera, float tickDelta) {
        if (!Config.LIGHT_ENABLED || Config.LIGHT_INTENSITY <= 0.0) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        int top = level.getMaxBuildHeight();
        Vec3 cam = camera.getPosition();
        int camDepth = AbyssShape.depthOf(level.dimension(), Mth.floor(cam.y), top);
        if (camDepth == Integer.MIN_VALUE) {
            return;
        }
        double radius = AbyssShape.baseRadius(Math.max(0, camDepth));
        if (cam.x * cam.x + cam.z * cam.z > radius * radius * 9.0) {
            return; // far away from the Abyss
        }

        // Vertical span of the light in this dimension.
        double yMin = level.getMinBuildHeight();
        double yMax = top;
        if (level.dimension() == Level.OVERWORLD) {
            yMax = 72.0 + Config.RIM_HEIGHT; // light starts inside the raised mouth of the hole
        }
        yMin = Math.max(yMin, cam.y - VIEW_RANGE);
        yMax = Math.min(yMax, cam.y + VIEW_RANGE);
        if (yMax <= yMin) {
            return;
        }

        float time = (level.getGameTime() % 24000L) + tickDelta;
        // 0.2 (night) .. 1.0 (day)
        float daylight = Mth.clamp((level.getSkyDarken(tickDelta) - 0.2f) / 0.8f, 0f, 1f);
        float r = Mth.lerp(daylight, 0.55f, 1.00f);
        float g = Mth.lerp(daylight, 0.70f, 0.95f);
        float b = Mth.lerp(daylight, 1.00f, 0.80f);
        float baseAlpha = (float) (Mth.lerp(daylight, 0.45f, 1.0f) * Config.LIGHT_INTENSITY);

        Matrix4f pose = matrixStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE); // additive glow
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        // Central pillar: wide and soft.
        drawBeam(bb, pose, cam, level, top, yMin, yMax, 0.0, 0.0, 0.0, radius * 0.22,
                0.075f * baseAlpha, r, g, b, -1, time);

        // Sun shafts: deterministic positions, thinner, swaying and shimmering.
        RandomSource rand = RandomSource.create(0xAB1557L);
        for (int i = 0; i < Config.LIGHT_SHAFT_COUNT; i++) {
            double angle = i * 2.399963 + rand.nextDouble() * 0.5; // golden angle spread
            double dist = radius * (0.18 + 0.5 * rand.nextDouble());
            double width = 3.0 + 9.0 * rand.nextDouble();
            float shimmer = 0.7f + 0.3f * Mth.sin(time * 0.015f + i * 1.7f);
            drawBeam(bb, pose, cam, level, top, yMin, yMax,
                    Math.cos(angle) * dist, Math.sin(angle) * dist, 7.0, width,
                    0.06f * baseAlpha * shimmer, r, g, b, i, time);
        }

        // Wall rim curtains: soft volumetric glow hugging the cliff walls all the way around.
        if (Config.LIGHT_WALL_RIM_GLOW) {
            drawWallRimCurtains(bb, pose, cam, level, top, yMin, yMax, 0.026f * baseAlpha, r, g, b, time);
        }

        BufferUploader.drawWithShader(bb.end());

        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
    }

    /**
     * Draws one camera-facing vertical ribbon with soft edges (alpha 0 at the sides, peak in the middle).
     */
    private static void drawBeam(BufferBuilder bb, Matrix4f pose, Vec3 cam, ClientLevel level, int top,
                                 double yMin, double yMax, double bx, double bz, double sway, double halfWidth,
                                 float alpha, float r, float g, float b, int index, float time) {
        double startY = Math.floor(yMin / SEGMENT) * SEGMENT;
        double[] prev = null;
        float prevA = 0f;
        for (double y = startY; y <= yMax + SEGMENT; y += SEGMENT) {
            double cy = Mth.clamp(y, yMin, yMax);
            int depth = AbyssShape.depthOf(level.dimension(), Mth.floor(cy), top);
            double cx = bx;
            double cz = bz;
            if (index >= 0) {
                // Sway follows the global depth so it stays continuous across layer borders.
                cx += sway * Math.sin(depth / 150.0 + index * 1.3);
                cz += sway * Math.cos(depth / 170.0 + index * 0.7);
            }
            double dx = cam.x - cx;
            double dz = cam.z - cz;
            double hd = Math.sqrt(dx * dx + dz * dz);
            double px;
            double pz;
            if (hd < 1.0E-3) {
                px = 1.0;
                pz = 0.0;
            } else {
                px = -dz / hd;
                pz = dx / hd;
            }

            float a = alpha;
            // Slightly dimmer the deeper we go across all 7 layers.
            a *= (float) (1.0 - 0.50 * smooth(depth / (double) AbyssShape.ABYSS_BOTTOM_DEPTH));
            // Fade far above / below the camera so there is no hard end.
            a *= (float) (1.0 - smooth((Math.abs(cy - cam.y) - VIEW_RANGE * 0.5) / (VIEW_RANGE * 0.5)));
            // Smoothly taper at dimension portal boundaries so main pass + portal pass never form a seam line.
            a *= boundaryFade(level, cy);
            // Fade when the camera is inside the beam so it doesn't become a flat screen tint.
            a *= (float) Mth.lerp(smooth(hd / (halfWidth * 1.5)), 0.25, 1.0);

            double[] row = {cx - px * halfWidth, cz - pz * halfWidth, cx, cz,
                    cx + px * halfWidth, cz + pz * halfWidth, cy};
            if (prev != null && cy > prev[6]) {
                // left half
                quad(bb, pose, cam, prev, row, 0, 2, prevA, a, r, g, b, true);
                // right half
                quad(bb, pose, cam, prev, row, 2, 4, prevA, a, r, g, b, false);
            }
            prev = row;
            prevA = a;
            if (cy >= yMax) {
                break;
            }
        }
    }

    /**
     * Draws a ring of soft vertical light curtains that follow the actual cliff wall contour
     * ({@link AbyssShape#wallRadius}) around the Abyss, illuminating the side walls with an anime-style mist glow.
     */
    private static void drawWallRimCurtains(BufferBuilder bb, Matrix4f pose, Vec3 cam, ClientLevel level, int top,
                                            double yMin, double yMax, float alpha, float r, float g, float b, float time) {
        final int curtainCount = 16;
        final double halfWidth = 18.0;
        double startY = Math.floor(yMin / SEGMENT) * SEGMENT;

        for (int i = 0; i < curtainCount; i++) {
            double angle = (i * 2.0 * Math.PI) / curtainCount;
            double ux = Math.cos(angle);
            double uz = Math.sin(angle);
            float shimmer = 0.75f + 0.25f * Mth.sin(time * 0.012f + i * 0.9f);
            double[] prev = null;
            float prevA = 0f;

            for (double y = startY; y <= yMax + SEGMENT; y += SEGMENT) {
                double cy = Mth.clamp(y, yMin, yMax);
                int depth = AbyssShape.depthOf(level.dimension(), Mth.floor(cy), top);
                double wallR = AbyssShape.wallRadius(ux * 100.0, uz * 100.0, Math.max(0, depth));
                double rimR = Math.max(16.0, wallR - 10.0);
                double cx = ux * rimR;
                double cz = uz * rimR;

                // Orient the curtain tangent to the cliff wall so it hugs the circumference.
                double px = -uz;
                double pz = ux;
                double dx = cam.x - cx;
                double dz = cam.z - cz;
                double hd = Math.sqrt(dx * dx + dz * dz);

                float a = alpha * shimmer;
                a *= (float) (1.0 - 0.40 * smooth(depth / (double) AbyssShape.ABYSS_BOTTOM_DEPTH));
                a *= (float) (1.0 - smooth((Math.abs(cy - cam.y) - VIEW_RANGE * 0.5) / (VIEW_RANGE * 0.5)));
                a *= boundaryFade(level, cy);
                a *= (float) Mth.lerp(smooth(hd / (halfWidth * 1.2)), 0.3, 1.0);

                double[] row = {cx - px * halfWidth, cz - pz * halfWidth, cx, cz,
                        cx + px * halfWidth, cz + pz * halfWidth, cy};
                if (prev != null && cy > prev[6]) {
                    quad(bb, pose, cam, prev, row, 0, 2, prevA, a, r, g, b, true);
                    quad(bb, pose, cam, prev, row, 2, 4, prevA, a, r, g, b, false);
                }
                prev = row;
                prevA = a;
                if (cy >= yMax) {
                    break;
                }
            }
        }
    }

    private static void quad(BufferBuilder bb, Matrix4f pose, Vec3 cam, double[] lo, double[] hi,
                             int i0, int i1, float aLo, float aHi, float r, float g, float b, boolean leftHalf) {
        // Outer edge has alpha 0, centre line has the full alpha -> soft glow.
        float aLoOuter = 0f;
        float aHiOuter = 0f;
        float aLo0 = leftHalf ? aLoOuter : aLo;
        float aLo1 = leftHalf ? aLo : aLoOuter;
        float aHi0 = leftHalf ? aHiOuter : aHi;
        float aHi1 = leftHalf ? aHi : aHiOuter;
        vertex(bb, pose, cam, lo[i0], lo[6], lo[i0 + 1], r, g, b, aLo0);
        vertex(bb, pose, cam, lo[i1], lo[6], lo[i1 + 1], r, g, b, aLo1);
        vertex(bb, pose, cam, hi[i1], hi[6], hi[i1 + 1], r, g, b, aHi1);
        vertex(bb, pose, cam, hi[i0], hi[6], hi[i0 + 1], r, g, b, aHi0);
    }

    private static void vertex(BufferBuilder bb, Matrix4f pose, Vec3 cam, double x, double y, double z,
                               float r, float g, float b, float a) {
        bb.vertex(pose, (float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z))
                .color(r, g, b, Mth.clamp(a, 0f, 1f)).endVertex();
    }

    private static double smooth(double t) {
        t = Mth.clamp(t, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    /**
     * Tapers beam alpha near the dimension portal planes so the current-world render pass and
     * the Immersive Portals render pass blend smoothly without a hard horizontal cutoff line.
     */
    private static float boundaryFade(ClientLevel level, double y) {
        double min = level.getMinBuildHeight();
        double max = level.getMaxBuildHeight();
        double fadeBottom = smooth((y - min) / 24.0);
        double fadeTop = level.dimension() == Level.OVERWORLD ? 1.0 : smooth((max - y) / 24.0);
        return (float) (fadeBottom * fadeTop);
    }

    // ------------------------------------------------------------------ motes

    private static void tickMotes(Minecraft client) {
        if (!Config.LIGHT_ENABLED || !Config.LIGHT_MOTES || client.isPaused()
                || client.level == null || client.player == null) {
            return;
        }
        ClientLevel level = client.level;
        Vec3 cam = client.gameRenderer.getMainCamera().getPosition();
        int top = level.getMaxBuildHeight();
        int depth = AbyssShape.depthOf(level.dimension(), Mth.floor(cam.y), top);
        if (depth == Integer.MIN_VALUE || depth < -(int) (64 + Config.RIM_HEIGHT)) {
            return; // only inside the hole (below the raised Overworld rim crest)
        }
        double dist = Math.sqrt(cam.x * cam.x + cam.z * cam.z);
        if (dist > AbyssShape.wallRadius(cam.x, cam.z, depth) + 20.0) {
            return;
        }
        RandomSource random = level.random;
        var dim = level.dimension();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 6; i++) {
            double x = cam.x + (random.nextDouble() - 0.5) * 56.0;
            double y = cam.y + (random.nextDouble() - 0.5) * 36.0;
            double z = cam.z + (random.nextDouble() - 0.5) * 56.0;
            pos.set(x, y, z);
            if (!level.getBlockState(pos).isAir()) {
                continue;
            }
            ParticleOptions type;
            if (random.nextInt(4) == 0) {
                type = ParticleTypes.GLOW;
            } else if ((dim == AbyssMod.LAYER_2 || dim == AbyssMod.LAYER_4) && random.nextInt(3) != 0) {
                type = ParticleTypes.SPORE_BLOSSOM_AIR;
            } else if (dim == AbyssMod.LAYER_5 && random.nextInt(3) != 0) {
                type = ParticleTypes.SNOWFLAKE;
            } else if (dim == AbyssMod.LAYER_6 && random.nextInt(3) != 0) {
                type = ParticleTypes.WHITE_ASH;
            } else if (dim == AbyssMod.LAYER_7 && random.nextInt(3) != 0) {
                type = ParticleTypes.CRIMSON_SPORE;
            } else {
                type = ParticleTypes.END_ROD;
            }
            level.addParticle(type, x, y, z,
                    (random.nextDouble() - 0.5) * 0.01, 0.004 + random.nextDouble() * 0.01,
                    (random.nextDouble() - 0.5) * 0.01);
        }
    }
}
