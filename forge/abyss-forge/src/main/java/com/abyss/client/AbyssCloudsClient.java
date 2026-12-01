package com.abyss.client;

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
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Hybrid multi-layer cloud system inside the Abyss pit (client-side visual renderer).
 * <p>
 * Combines two complementary layers that work cleanly with Embeddium, Oculus/Iris shaders,
 * Voxy far-LOD depth, and Immersive Portals 8-layer vertical stacking:
 * <ol>
 *   <li><b>Soft swirling mist / cloud-sea veils</b>: multi-ring translucent horizontal cloud
 *       decks hugging the pit interior with an open "Eye of the Abyss" shaft, soft radial cliff
 *       fade, and smooth camera fly-through fade.</li>
 *   <li><b>3D Voxel cloud clusters</b>: multi-puff Minecraft-style 3D cloud formations drifting
 *       slowly around the pit at multiple depths with built-in directional face shading and
 *       back-to-front sorting.</li>
 * </ol>
 * Uses standard alpha blending ({@code SRC_ALPHA, ONE_MINUS_SRC_ALPHA}) with {@code depthMask(false)}
 * and {@code enableDepthTest()} so clouds are properly occluded by cliff walls &amp; Voxy terrain
 * without blowing out shader bloom or breaking water/sky shaders.
 */
public final class AbyssCloudsClient {
    private AbyssCloudsClient() {}

    /** Maximum vertical distance from camera (blocks) to draw cloud strata. */
    private static final double VERTICAL_VIEW_RANGE = 2400.0;
    /** Soft mist veil angular resolution around the circle. */
    private static final int VEIL_SEGMENTS = 48;
    /** Number of radial rings in each soft cloud-sea veil (center -> rim). */
    private static final int VEIL_RINGS = 5;

    private static final double[] RING_FRACS = {0.0, 0.20, 0.48, 0.76, 0.92, 0.995};
    private static final float[] RING_WEIGHTS = {0.22f, 0.45f, 0.85f, 1.00f, 0.72f, 0.0f};

    // Depth color stops across the 7 Made in Abyss layers (depth, r, g, b)
    private static final double[] TINT_DEPTHS = {
            -120.0,
            AbyssShape.LAYER_1_TOP_DEPTH + 320.0,
            AbyssShape.LAYER_2_TOP_DEPTH + 350.0,
            AbyssShape.LAYER_3_TOP_DEPTH + 350.0,
            AbyssShape.LAYER_4_TOP_DEPTH + 350.0,
            AbyssShape.LAYER_5_TOP_DEPTH + 350.0,
            AbyssShape.LAYER_6_TOP_DEPTH + 350.0,
            AbyssShape.LAYER_7_TOP_DEPTH + 400.0
    };
    private static final float[][] TINT_RGB = {
            {1.00f, 0.99f, 0.96f}, // Overworld mouth: crisp sunlight white
            {0.97f, 0.98f, 1.00f}, // Layer 1 (Edge of the Abyss): airy cloud white
            {0.84f, 0.95f, 0.92f}, // Layer 2 (Forest of Temptation): sunlit turquoise mist
            {0.94f, 0.85f, 0.75f}, // Layer 3 (Great Fault): warm amber canyon haze
            {0.73f, 0.92f, 0.85f}, // Layer 4 (Goblet of Giants): emerald vapor
            {0.78f, 0.90f, 1.00f}, // Layer 5 (Sea of Corpses): glacial frost blue
            {0.86f, 0.75f, 0.94f}, // Layer 6 (Capital of the Unreturned): twilight violet-gold
            {0.68f, 0.58f, 0.88f}  // Layer 7 (Final Maelstrom): deep indigo vortex mist
    };

    private static final class DeckEntry {
        int deckIndex;
        double depth;
        double localY;
        double camDistY;
    }

    private static final class PuffEntry {
        double cx;
        double cz;
        double baseY;
        double halfW;
        double halfD;
        double height;
        double distSq;
        long seed;
    }

    // Reused render-thread scratch lists to avoid per-frame GC churn
    private static final List<DeckEntry> VISIBLE_DECKS = new ArrayList<>(32);
    private static final List<PuffEntry> DECK_PUFFS = new ArrayList<>(64);
    private static final float[] TMP_COLOR = new float[3];

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
            }
        });
    }

    private static void render(PoseStack matrixStack, Camera camera, float partialTick) {
        if (!Config.CLOUDS_ENABLED || Config.CLOUDS_OPACITY <= 0.005) {
            return;
        }
        if (!Config.CLOUDS_SOFT_VEIL && !Config.CLOUDS_3D_ENABLED) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }

        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        int topDepth = AbyssShape.depthOf(level.dimension(), maxY, maxY);
        if (topDepth == Integer.MIN_VALUE) {
            return;
        }

        Vec3 cam = camera.getPosition();
        int camDepth = AbyssShape.depthOf(level.dimension(), Mth.floor(cam.y), maxY);
        double refRadius = AbyssShape.baseRadius(Math.max(0.0, camDepth));
        double camHorizSq = cam.x * cam.x + cam.z * cam.z;
        double maxRenderHoriz = refRadius * 2.8 + 384.0;
        if (camHorizSq > maxRenderHoriz * maxRenderHoriz) {
            return;
        }

        // Determine valid depth bounds for clouds owned by this dimension (half-open [minY, maxY))
        double dimMinDepth = topDepth; // corresponds to localY = maxY
        double dimMaxDepth = topDepth + (maxY - minY); // corresponds to localY = minY
        if (level.dimension() == Level.OVERWORLD) {
            // Keep Overworld pit clouds inside & just around the raised crater mouth
            // so we never interfere with high-altitude Vanilla / Shader Pack volumetric sky clouds.
            double maxCloudLocalY = 96.0 + Config.RIM_HEIGHT + (Config.MOUNTAIN_RING_ENABLED ? Config.MOUNTAIN_HEIGHT * 0.45 : 0.0);
            dimMinDepth = Math.max(dimMinDepth, -maxCloudLocalY);
        }

        // Clamp to vertical camera view range
        double camMinY = Math.max(minY, cam.y - VERTICAL_VIEW_RANGE);
        double camMaxY = Math.min(maxY, cam.y + VERTICAL_VIEW_RANGE);
        double visibleMinDepth = Math.max(dimMinDepth, topDepth + (maxY - camMaxY));
        double visibleMaxDepth = Math.min(dimMaxDepth, topDepth + (maxY - camMinY));
        if (visibleMaxDepth <= visibleMinDepth) {
            return;
        }

        int spacing = Mth.clamp(Config.CLOUDS_LAYER_SPACING, 60, 512);
        // Anchor deck 0 near depth = -36 (just inside the Overworld mouth rim)
        double anchorDepth = -36.0;
        int firstIdx = (int) Math.floor((visibleMinDepth - anchorDepth) / spacing);
        int lastIdx = (int) Math.ceil((visibleMaxDepth - anchorDepth) / spacing);

        VISIBLE_DECKS.clear();
        for (int idx = firstIdx; idx <= lastIdx; idx++) {
            // Add subtle deterministic vertical jitter per deck so layers feel natural
            double jitter = ((hashFloat(idx * 9187L + 17L) - 0.5) * 0.24) * spacing;
            double depth = anchorDepth + idx * (double) spacing + jitter;
            if (depth < dimMinDepth || depth > AbyssShape.ABYSS_BOTTOM_DEPTH - 64.0) {
                continue;
            }
            double localY = maxY - (depth - topDepth);
            // Ownership rule: strictly [minY, maxY) so portal boundaries never double-draw a deck
            if (localY < minY || localY >= maxY) {
                continue;
            }
            double dy = Math.abs(localY - cam.y);
            if (dy > VERTICAL_VIEW_RANGE) {
                continue;
            }
            DeckEntry entry = new DeckEntry();
            entry.deckIndex = idx;
            entry.depth = depth;
            entry.localY = localY;
            entry.camDistY = dy;
            VISIBLE_DECKS.add(entry);
        }

        if (VISIBLE_DECKS.isEmpty()) {
            return;
        }

        // Painter's order: draw farthest decks first, closest decks last
        VISIBLE_DECKS.sort(Comparator.comparingDouble((DeckEntry d) -> d.camDistY).reversed());

        // Time-of-day lighting (shader-safe, softly tracks dawn/day/dusk/night)
        float time = (float) ((level.getGameTime() % 240000L) + partialTick);
        float skyDarken = Mth.clamp((level.getSkyDarken(partialTick) - 0.2f) / 0.8f, 0.0f, 1.0f);
        float sunAngle = level.getTimeOfDay(partialTick); // 0 = noon, 0.25 = sunset, 0.5 = midnight, 0.75 = sunrise
        float twilight = Math.max(0.0f, 1.0f - Math.abs(sunAngle - 0.25f) * 9.0f)
                + Math.max(0.0f, 1.0f - Math.abs(sunAngle - 0.75f) * 9.0f);
        twilight = Mth.clamp(twilight, 0.0f, 1.0f);

        float dayR = Mth.lerp(skyDarken, 0.24f, 0.96f) + twilight * 0.14f;
        float dayG = Mth.lerp(skyDarken, 0.28f, 0.96f) + twilight * 0.04f;
        float dayB = Mth.lerp(skyDarken, 0.40f, 0.99f) - twilight * 0.06f;

        float brightness = (float) Mth.clamp(Config.CLOUDS_BRIGHTNESS, 0.25, 1.6);
        float opacity = (float) Mth.clamp(Config.CLOUDS_OPACITY, 0.0, 1.0);
        float speed = (float) Mth.clamp(Config.CLOUDS_SPEED, 0.0, 4.0);

        Matrix4f pose = matrixStack.last().pose();

        // Standard alpha blending (shader bloom safe) + depth test ON, depth write OFF
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
        );
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder bb = Tesselator.getInstance().getBuilder();

        // ------------------------------------------------------------------
        // Pass 1: Soft Volumetric-Style Cloud Sea Veils (double-sided)
        // ------------------------------------------------------------------
        if (Config.CLOUDS_SOFT_VEIL) {
            RenderSystem.disableCull();
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (DeckEntry deck : VISIBLE_DECKS) {
                drawSoftCloudVeil(bb, pose, cam, deck, dayR, dayG, dayB, brightness, opacity, speed, time);
            }
            BufferUploader.drawWithShader(bb.end());
        }

        // ------------------------------------------------------------------
        // Pass 2: 3D Voxel Cloud Clusters (backface-culled, clean solid look)
        // ------------------------------------------------------------------
        if (Config.CLOUDS_3D_ENABLED) {
            RenderSystem.enableCull();
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (DeckEntry deck : VISIBLE_DECKS) {
                draw3DVoxelClouds(bb, pose, cam, deck, dayR, dayG, dayB, brightness, opacity, speed, time);
            }
            BufferUploader.drawWithShader(bb.end());
        }

        // Restore clean GL state
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
    }

    /**
     * Draws a gently undulating two-slice translucent cloud sea / mist veil across the Abyss pit.
     */
    private static void drawSoftCloudVeil(BufferBuilder bb, Matrix4f pose, Vec3 cam, DeckEntry deck,
                                          float dayR, float dayG, float dayB,
                                          float brightness, float opacity, float speed, float time) {
        double radius = AbyssShape.baseRadius(Math.max(0.0, deck.depth));
        // Fade softly when camera flies through the cloud plane, and fade gently at far vertical range
        float nearFade = Mth.clamp((float) ((deck.camDistY - 4.0) / 22.0), 0.10f, 1.0f);
        float farFade = Mth.clamp((float) (1.0 - (deck.camDistY / VERTICAL_VIEW_RANGE)), 0.0f, 1.0f);
        farFade = farFade * farFade * (3.0f - 2.0f * farFade);
        float deckAlpha = opacity * 0.34f * nearFade * farFade;
        if (deckAlpha < 0.004f) {
            return;
        }

        computeDeckColor(deck.depth, dayR, dayG, dayB, brightness, TMP_COLOR);
        float r = TMP_COLOR[0];
        float g = TMP_COLOR[1];
        float b = TMP_COLOR[2];

        double dir = ((deck.deckIndex & 1) == 0) ? 1.0 : -1.0;
        double spin = dir * time * 0.00028 * speed + deck.deckIndex * 1.17;

        // Two subtly offset horizontal slices give volumetric thickness without harsh flatness
        for (int slice = 0; slice < 2; slice++) {
            double sliceOffset = (slice == 0) ? -3.2 : 3.2;
            float sliceShade = (slice == 0) ? 0.86f : 1.00f;
            float sliceAlpha = deckAlpha * (slice == 0 ? 0.72f : 0.90f);
            double slicePhase = spin + slice * 0.55;

            for (int ri = 0; ri < VEIL_RINGS; ri++) {
                double r0 = radius * RING_FRACS[ri];
                double r1 = radius * RING_FRACS[ri + 1];
                float w0 = RING_WEIGHTS[ri];
                float w1 = RING_WEIGHTS[ri + 1];

                for (int s = 0; s < VEIL_SEGMENTS; s++) {
                    double a0 = (s / (double) VEIL_SEGMENTS) * (Math.PI * 2.0);
                    double a1 = ((s + 1) / (double) VEIL_SEGMENTS) * (Math.PI * 2.0);

                    double c0 = Math.cos(a0);
                    double s0 = Math.sin(a0);
                    double c1 = Math.cos(a1);
                    double s1 = Math.sin(a1);

                    // Organic swirling cloud density & height undulation
                    float d00 = veilDensity(a0 + slicePhase, ri, deck.deckIndex);
                    float d01 = veilDensity(a0 + slicePhase, ri + 1, deck.deckIndex);
                    float d11 = veilDensity(a1 + slicePhase, ri + 1, deck.deckIndex);
                    float d10 = veilDensity(a1 + slicePhase, ri, deck.deckIndex);

                    float alpha00 = Mth.clamp(sliceAlpha * w0 * d00, 0.0f, 0.85f);
                    float alpha01 = Mth.clamp(sliceAlpha * w1 * d01, 0.0f, 0.85f);
                    float alpha11 = Mth.clamp(sliceAlpha * w1 * d11, 0.0f, 0.85f);
                    float alpha10 = Mth.clamp(sliceAlpha * w0 * d10, 0.0f, 0.85f);

                    if (alpha00 + alpha01 + alpha11 + alpha10 < 0.01f) {
                        continue;
                    }

                    double y00 = deck.localY + sliceOffset + veilWaveY(a0 + slicePhase, ri, deck.deckIndex);
                    double y01 = deck.localY + sliceOffset + veilWaveY(a0 + slicePhase, ri + 1, deck.deckIndex);
                    double y11 = deck.localY + sliceOffset + veilWaveY(a1 + slicePhase, ri + 1, deck.deckIndex);
                    double y10 = deck.localY + sliceOffset + veilWaveY(a1 + slicePhase, ri, deck.deckIndex);

                    float sr = r * sliceShade;
                    float sg = g * sliceShade;
                    float sb = b * sliceShade;

                    bb.vertex(pose, (float) (c0 * r0 - cam.x), (float) (y00 - cam.y), (float) (s0 * r0 - cam.z))
                            .color(sr, sg, sb, alpha00).endVertex();
                    bb.vertex(pose, (float) (c0 * r1 - cam.x), (float) (y01 - cam.y), (float) (s0 * r1 - cam.z))
                            .color(sr, sg, sb, alpha01).endVertex();
                    bb.vertex(pose, (float) (c1 * r1 - cam.x), (float) (y11 - cam.y), (float) (s1 * r1 - cam.z))
                            .color(sr, sg, sb, alpha11).endVertex();
                    bb.vertex(pose, (float) (c1 * r0 - cam.x), (float) (y10 - cam.y), (float) (s1 * r0 - cam.z))
                            .color(sr, sg, sb, alpha10).endVertex();
                }
            }
        }
    }

    private static float veilDensity(double angle, int ringIdx, int deckIdx) {
        double n1 = Math.sin(angle * 3.0 + deckIdx * 1.3 + ringIdx * 0.7);
        double n2 = Math.cos(angle * 5.0 - deckIdx * 2.1 + ringIdx * 1.1);
        double n3 = Math.sin(angle * 8.0 + deckIdx * 0.9);
        double combined = 0.62 + 0.24 * n1 + 0.14 * n2 + 0.08 * n3;
        return (float) Mth.clamp(combined, 0.12, 1.15);
    }

    private static double veilWaveY(double angle, int ringIdx, int deckIdx) {
        return Math.sin(angle * 3.0 + deckIdx * 1.7 + ringIdx * 0.8) * 3.5
                + Math.cos(angle * 5.0 - ringIdx * 1.3) * 1.8;
    }

    /**
     * Draws multi-puff Minecraft-style 3D voxel cloud clusters drifting slowly inside the Abyss pit.
     */
    private static void draw3DVoxelClouds(BufferBuilder bb, Matrix4f pose, Vec3 cam, DeckEntry deck,
                                          float dayR, float dayG, float dayB,
                                          float brightness, float opacity, float speed, float time) {
        double radius = AbyssShape.baseRadius(Math.max(0.0, deck.depth));
        float farFade = Mth.clamp((float) (1.0 - (deck.camDistY / VERTICAL_VIEW_RANGE)), 0.0f, 1.0f);
        farFade = farFade * farFade * (3.0f - 2.0f * farFade);
        float baseAlpha = Mth.clamp(opacity * 0.78f * farFade, 0.0f, 0.92f);
        if (baseAlpha < 0.01f) {
            return;
        }

        computeDeckColor(deck.depth, dayR, dayG, dayB, brightness, TMP_COLOR);
        float r = TMP_COLOR[0];
        float g = TMP_COLOR[1];
        float b = TMP_COLOR[2];

        // Scale cloud count and size smoothly with the Abyss radius (Compact 144 vs Colossal 1500)
        double radiusScale = Mth.clamp(radius / 450.0, 0.45, 3.2);
        int clusterCount = Mth.clamp((int) Math.round(14 + radiusScale * 14), 14, 48);

        double dir = ((deck.deckIndex & 1) == 0) ? 1.0 : -1.0;
        double angularDrift = dir * time * 0.00022 * speed;

        DECK_PUFFS.clear();
        for (int i = 0; i < clusterCount; i++) {
            long seed = mix64(deck.deckIndex * 0x9E3779B97F4A7C15L ^ (i * 0xBF58476D1CE4E5B9L));
            // Golden-angle distribution + jitter keeps clouds naturally spaced with zero clumping
            double baseAngle = i * 2.399963229728653 + hashFloat(seed) * 0.65;
            double radialFrac = 0.16 + 0.72 * Math.sqrt(hashFloat(seed ^ 0x1111L));
            // Inner clouds drift slightly faster than outer cliff-hugging clouds
            double angle = baseAngle + angularDrift * (1.25 - radialFrac * 0.55);

            double halfW = (18.0 + hashFloat(seed ^ 0x2222L) * 34.0) * Math.pow(radiusScale, 0.65);
            double halfD = (15.0 + hashFloat(seed ^ 0x3333L) * 28.0) * Math.pow(radiusScale, 0.65);
            double height = (6.0 + hashFloat(seed ^ 0x4444L) * 8.0) * Math.pow(radiusScale, 0.35);

            // Clamp radial position so 3D clouds stay cleanly inside the pit cliff walls
            double maxSafeDist = Math.max(8.0, radius * 0.93 - Math.max(halfW, halfD) * 0.75);
            double dist = Math.min(radius * radialFrac, maxSafeDist);
            double cx = Math.cos(angle) * dist;
            double cz = Math.sin(angle) * dist;

            double bob = Math.sin(time * 0.006 * speed + i * 1.9 + deck.deckIndex) * 2.2;
            double yOff = (hashFloat(seed ^ 0x5555L) - 0.5) * 14.0 + bob;

            PuffEntry puff = new PuffEntry();
            puff.cx = cx;
            puff.cz = cz;
            puff.baseY = deck.localY + yOff;
            puff.halfW = halfW;
            puff.halfD = halfD;
            puff.height = height;
            double dx = cx - cam.x;
            double dz = cz - cam.z;
            puff.distSq = dx * dx + dz * dz;
            puff.seed = seed;
            DECK_PUFFS.add(puff);
        }

        // Sort clusters back-to-front within the deck for crisp alpha blending
        DECK_PUFFS.sort(Comparator.comparingDouble((PuffEntry p) -> p.distSq).reversed());

        for (PuffEntry p : DECK_PUFFS) {
            // Smooth proximity fade when player flies directly inside a 3D cloud puff
            double dy = Math.abs((p.baseY + p.height * 0.5) - cam.y);
            double approxDist = Math.sqrt(p.distSq + dy * dy);
            double puffRadius = Math.max(p.halfW, p.halfD);
            float nearFade = Mth.clamp((float) ((approxDist - puffRadius * 0.45) / (puffRadius * 0.55 + 14.0)), 0.14f, 1.0f);
            float alpha = baseAlpha * nearFade;
            if (alpha < 0.01f) {
                continue;
            }

            // Main base cloud slab
            emitShadedBox(bb, pose, cam,
                    p.cx - p.halfW, p.baseY, p.cz - p.halfD,
                    p.cx + p.halfW, p.baseY + p.height, p.cz + p.halfD,
                    r, g, b, alpha);

            // Stepped upper crown puff (classic sculpted cumulus silhouette)
            double crownOx = (hashFloat(p.seed ^ 0x6666L) - 0.5) * p.halfW * 0.55;
            double crownOz = (hashFloat(p.seed ^ 0x7777L) - 0.5) * p.halfD * 0.55;
            double crownW = p.halfW * 0.62;
            double crownD = p.halfD * 0.62;
            double crownH = p.height * 0.62;
            emitShadedBox(bb, pose, cam,
                    p.cx + crownOx - crownW, p.baseY + p.height, p.cz + crownOz - crownD,
                    p.cx + crownOx + crownW, p.baseY + p.height + crownH, p.cz + crownOz + crownD,
                    r, g, b, alpha * 0.94f);

            // Optional trailing lower side-puff on ~60% of clusters
            if ((p.seed & 7L) < 5L) {
                double wingOx = (hashFloat(p.seed ^ 0x8888L) > 0.5 ? 1.0 : -1.0) * p.halfW * 0.72;
                double wingOz = (hashFloat(p.seed ^ 0x9999L) - 0.5) * p.halfD * 0.80;
                double wingW = p.halfW * 0.52;
                double wingD = p.halfD * 0.50;
                double wingH = p.height * 0.58;
                double wingY = p.baseY + p.height * 0.12;
                emitShadedBox(bb, pose, cam,
                        p.cx + wingOx - wingW, wingY, p.cz + wingOz - wingD,
                        p.cx + wingOx + wingW, wingY + wingH, p.cz + wingOz + wingD,
                        r, g, b, alpha * 0.86f);
            }
        }
    }

    /**
     * Emits a 6-face axis-aligned 3D cloud box with CCW outward normals and directional shading.
     */
    private static void emitShadedBox(BufferBuilder bb, Matrix4f pose, Vec3 cam,
                                      double minX, double minY, double minZ,
                                      double maxX, double maxY, double maxZ,
                                      float r, float g, float b, float a) {
        float x0 = (float) (minX - cam.x);
        float y0 = (float) (minY - cam.y);
        float z0 = (float) (minZ - cam.z);
        float x1 = (float) (maxX - cam.x);
        float y1 = (float) (maxY - cam.y);
        float z1 = (float) (maxZ - cam.z);

        // Top (+Y): brightest, catching the Abyss shaft sunlight
        float tr = Math.min(1.0f, r * 1.02f);
        float tg = Math.min(1.0f, g * 1.02f);
        float tb = Math.min(1.0f, b * 1.02f);
        bb.vertex(pose, x0, y1, z0).color(tr, tg, tb, a).endVertex();
        bb.vertex(pose, x0, y1, z1).color(tr, tg, tb, a).endVertex();
        bb.vertex(pose, x1, y1, z1).color(tr, tg, tb, a).endVertex();
        bb.vertex(pose, x1, y1, z0).color(tr, tg, tb, a).endVertex();

        // Bottom (-Y): soft cool underside shadow
        float br = r * 0.70f;
        float bg = g * 0.72f;
        float bbC = Math.min(1.0f, b * 0.78f);
        bb.vertex(pose, x0, y0, z0).color(br, bg, bbC, a).endVertex();
        bb.vertex(pose, x1, y0, z0).color(br, bg, bbC, a).endVertex();
        bb.vertex(pose, x1, y0, z1).color(br, bg, bbC, a).endVertex();
        bb.vertex(pose, x0, y0, z1).color(br, bg, bbC, a).endVertex();

        // South (+Z) & North (-Z): medium side shade
        float zr = r * 0.85f;
        float zg = g * 0.86f;
        float zb = b * 0.88f;
        bb.vertex(pose, x0, y0, z1).color(zr, zg, zb, a).endVertex();
        bb.vertex(pose, x1, y0, z1).color(zr, zg, zb, a).endVertex();
        bb.vertex(pose, x1, y1, z1).color(zr, zg, zb, a).endVertex();
        bb.vertex(pose, x0, y1, z1).color(zr, zg, zb, a).endVertex();

        bb.vertex(pose, x1, y0, z0).color(zr, zg, zb, a).endVertex();
        bb.vertex(pose, x0, y0, z0).color(zr, zg, zb, a).endVertex();
        bb.vertex(pose, x0, y1, z0).color(zr, zg, zb, a).endVertex();
        bb.vertex(pose, x1, y1, z0).color(zr, zg, zb, a).endVertex();

        // East (+X) & West (-X): slightly warmer side shade for crisp 3D contrast
        float xr = r * 0.91f;
        float xg = g * 0.91f;
        float xb = b * 0.93f;
        bb.vertex(pose, x1, y0, z1).color(xr, xg, xb, a).endVertex();
        bb.vertex(pose, x1, y0, z0).color(xr, xg, xb, a).endVertex();
        bb.vertex(pose, x1, y1, z0).color(xr, xg, xb, a).endVertex();
        bb.vertex(pose, x1, y1, z1).color(xr, xg, xb, a).endVertex();

        bb.vertex(pose, x0, y0, z0).color(xr, xg, xb, a).endVertex();
        bb.vertex(pose, x0, y0, z1).color(xr, xg, xb, a).endVertex();
        bb.vertex(pose, x0, y1, z1).color(xr, xg, xb, a).endVertex();
        bb.vertex(pose, x0, y1, z0).color(xr, xg, xb, a).endVertex();
    }

    private static void computeDeckColor(double depth, float dayR, float dayG, float dayB,
                                         float brightness, float[] outRgb) {
        float tintR = 1.0f;
        float tintG = 1.0f;
        float tintB = 1.0f;

        if (Config.CLOUDS_DEPTH_TINT) {
            if (depth <= TINT_DEPTHS[0]) {
                tintR = TINT_RGB[0][0];
                tintG = TINT_RGB[0][1];
                tintB = TINT_RGB[0][2];
            } else if (depth >= TINT_DEPTHS[TINT_DEPTHS.length - 1]) {
                int last = TINT_RGB.length - 1;
                tintR = TINT_RGB[last][0];
                tintG = TINT_RGB[last][1];
                tintB = TINT_RGB[last][2];
            } else {
                for (int i = 0; i < TINT_DEPTHS.length - 1; i++) {
                    if (depth >= TINT_DEPTHS[i] && depth <= TINT_DEPTHS[i + 1]) {
                        float t = (float) ((depth - TINT_DEPTHS[i]) / (TINT_DEPTHS[i + 1] - TINT_DEPTHS[i]));
                        t = t * t * (3.0f - 2.0f * t);
                        tintR = Mth.lerp(t, TINT_RGB[i][0], TINT_RGB[i + 1][0]);
                        tintG = Mth.lerp(t, TINT_RGB[i][1], TINT_RGB[i + 1][1]);
                        tintB = Mth.lerp(t, TINT_RGB[i][2], TINT_RGB[i + 1][2]);
                        break;
                    }
                }
            }
        }

        // Deeper layers retain a subtle ambient bioluminescent glow even at night
        float depthAmbient = Mth.clamp((float) (depth / 3200.0), 0.0f, 0.45f);
        float effR = Mth.lerp(depthAmbient, dayR, Math.max(dayR, 0.58f));
        float effG = Mth.lerp(depthAmbient, dayG, Math.max(dayG, 0.62f));
        float effB = Mth.lerp(depthAmbient, dayB, Math.max(dayB, 0.72f));

        outRgb[0] = Mth.clamp(tintR * effR * brightness, 0.0f, 1.0f);
        outRgb[1] = Mth.clamp(tintG * effG * brightness, 0.0f, 1.0f);
        outRgb[2] = Mth.clamp(tintB * effB * brightness, 0.0f, 1.0f);
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static float hashFloat(long seed) {
        return (mix64(seed) >>> 40) / (float) (1 << 24);
    }
}
