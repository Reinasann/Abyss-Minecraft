package com.abyss.world;

import com.abyss.AbyssMod;
import com.abyss.Config;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;

/**
 * The single, global shape of the Abyss.
 * <p>
 * Every dimension (Overworld + each layer) asks this class "is this block part of the hole?"
 * using a continuous <b>depth</b> value instead of its local Y. Because the function is the same
 * everywhere and depth is continuous across dimension borders, the hole walls line up perfectly
 * at every Immersive Portals vertical connection - that is what makes the descent seamless.
 *
 * <pre>
 * Overworld : depth = -y                    (y = -64 is depth 64)
 * Layer N   : depth = depthOffset + (topY - y)  (topY = the portal plane at the top of the layer)
 * </pre>
 */
public final class AbyssShape {
    private AbyssShape() {}

    // Configurable constants live in Config (config/abyss.properties) for easy tweaking.
    /** Average radius of the hole near the surface (blocks). */
    public static final double BASE_RADIUS = Config.BASE_RADIUS;

    /** Thickness of the solid rock cliff shell generated around the Abyss in layer dimensions. */
    public static final double WALL_SHELL_THICKNESS = Config.WALL_SHELL_THICKNESS;

    /** Height of every layer dimension (must match dimension_type/abyss_layer.json). */
    public static final int LAYER_HEIGHT = 1024;

    /** Depth at the very top of each layer. Overworld bottom (y=-64) is depth 64. */
    public static final int LAYER_1_TOP_DEPTH = 64;
    public static final int LAYER_2_TOP_DEPTH = LAYER_1_TOP_DEPTH + LAYER_HEIGHT;
    public static final int LAYER_3_TOP_DEPTH = LAYER_2_TOP_DEPTH + LAYER_HEIGHT;
    public static final int LAYER_4_TOP_DEPTH = LAYER_3_TOP_DEPTH + LAYER_HEIGHT;
    public static final int LAYER_5_TOP_DEPTH = LAYER_4_TOP_DEPTH + LAYER_HEIGHT;
    public static final int LAYER_6_TOP_DEPTH = LAYER_5_TOP_DEPTH + LAYER_HEIGHT;
    public static final int LAYER_7_TOP_DEPTH = LAYER_6_TOP_DEPTH + LAYER_HEIGHT;
    public static final int ABYSS_BOTTOM_DEPTH = LAYER_7_TOP_DEPTH + LAYER_HEIGHT;

    /** Fixed seeds so the shape is identical in every dimension and every world. */
    private static final ImprovedNoise WALL_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1550L));
    private static final ImprovedNoise LEDGE_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1551L));
    private static final ImprovedNoise FLOOR_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1552L));
    // Noise for procedural side caves inside the abyss shell.
    private static final ImprovedNoise CAVE_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1553L));
    private static final ImprovedNoise CAVE_NOISE_2 = new ImprovedNoise(new XoroshiroRandomSource(0xAB1554L));
    private static final ImprovedNoise CAVERN_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1555L));
    private static final long SHAFT_SALT = 0x5AF7L;

    /**
     * End depth of Zone 1 ("หน้าผา เพียวๆ ไม่มีอะไรเลย" - pure sheer vertical cliff below the mouth).
     * From the Overworld mouth lip down to this depth, no platforms or cave mouths jut out of the cliff.
     */
    public static final int SHEER_CLIFF_END_DEPTH = LAYER_1_TOP_DEPTH + 144;

    /** Start depth of Zone 3 ("ABYSS AREA" - large perimeter terrace patches & nail-pillar ruins). */
    public static final int ZONE_3_START_DEPTH = LAYER_1_TOP_DEPTH + 620;

    /** Caves stay below the sheer cliff zone so they open onto Zone 2+ platforms. */
    private static final int CAVE_MIN_DEPTH = SHEER_CLIFF_END_DEPTH;

    /**
     * Side caves carved into the cliff shell.
     * <ul>
     *   <li><b>Tunnels</b> ("spaghetti"): where two independent noise fields are both near zero.
     *   The intersection of two zero-surfaces is a continuous line, so tunnels are long and
     *   naturally connect to each other and to the main shaft wall.</li>
     *   <li><b>Caverns</b> ("cheese"): large open rooms where a low-frequency noise is high.</li>
     * </ul>
     * Following Sketch 3 ("ถ้ำจะแคบและจะกว้างขึ้นไปเรื่อยๆ ตามลำดับความลึก"), caves start narrow near
     * the upper platforms and widen progressively with depth.
     */
    public static boolean isCave(int x, int z, int depth) {
        if (!Config.CAVES_ENABLED || depth < CAVE_MIN_DEPTH) {
            return false;
        }
        double depthGrow = smooth((depth - CAVE_MIN_DEPTH) / 1600.0);
        double sxz = Config.CAVE_SCALE_XZ;
        double sy = Config.CAVE_SCALE_Y;
        double a = CAVE_NOISE.noise(x * sxz, depth * sy, z * sxz);
        double b = CAVE_NOISE_2.noise(x * sxz, depth * sy, z * sxz);
        double w = Config.CAVE_TUNNEL_WIDTH * Mth.lerp(depthGrow, 0.58, 1.45);
        if (a * a + b * b < w * w) {
            return true;
        }
        double cs = Config.CAVE_CAVERN_SCALE;
        // Caverns are squashed vertically (x2 frequency on depth) so they are wide rooms, not towers.
        double c = CAVERN_NOISE.noise(x * cs, depth * cs * 2.0, z * cs);
        double cavernThresh = Config.CAVE_CAVERN_THRESHOLD + Mth.lerp(depthGrow, 0.16, -0.08);
        return c > cavernThresh;
    }

    /**
     * Arched cave entrances ("ปากถ้ำ") carved directly into the cliff wall at the back of Zone 2+
     * mushroom-shelf platforms (Sketch 3: "ระหว่างบน Platform จะมีปากถ้ำขึ้นเป็นครั้งคราว").
     */
    public static boolean isPlatformCaveMouth(int x, int z, int depth, double dist, double wall) {
        if (!Config.CAVES_ENABLED || depth < SHEER_CLIFF_END_DEPTH + 16) {
            return false;
        }
        if (dist < wall - 5.0 || dist > wall + 14.0) {
            return false;
        }
        int stepSize = ledgeStep();
        int platformStep = Math.floorDiv(depth, stepSize) + 1;
        int platformTopDepth = platformStep * stepSize;
        int heightAbovePlatform = platformTopDepth - depth; // 1..6 blocks above the platform floor
        if (heightAbovePlatform < 1 || heightAbovePlatform > 6) {
            return false;
        }
        // Only open a cave doorway where a walkable platform shelf actually exists below.
        if (ledgeReach(x, z, platformTopDepth) < 9.0) {
            return false;
        }
        double archSignal = CAVE_NOISE.noise(x / 20.0, platformStep * 1.9, z / 20.0);
        // Rounded arch profile: wider at the floor (height 1..3), narrower at the arch crown (height 5..6).
        double archCrown = 0.24 + 0.035 * Math.max(0, heightAbovePlatform - 2) * Math.max(0, heightAbovePlatform - 2);
        return archSignal > archCrown;
    }

    /**
     * Vertical shaft result for a block: 0 = not in a shaft, 1 = open air in a shaft,
     * 2 = solid part of the spiral ramp / centre pillar inside a shaft.
     * <p>
     * Shafts are placed on a jittered grid that depends only on (x, z), so a shaft continues
     * across Layer 1 -> Layer 2 at exactly the same position: a walkable link between layers.
     */
    public static int shaftState(int x, int z, int depth) {
        if (!Config.SHAFTS_ENABLED || depth < CAVE_MIN_DEPTH) {
            return 0;
        }
        int spacing = Config.SHAFT_SPACING;
        int cellX = Math.floorDiv(x, spacing);
        int cellZ = Math.floorDiv(z, spacing);
        long h = hash(cellX, cellZ);
        if ((h & 0xFFFF) / 65536.0 >= Config.SHAFT_CHANCE) {
            return 0;
        }
        double r = Config.SHAFT_RADIUS;
        int margin = (int) Math.ceil(r) + 1;
        int range = Math.max(1, spacing - 2 * margin);
        int cx = cellX * spacing + margin + (int) Math.floorMod(h >>> 16, range);
        int cz = cellZ * spacing + margin + (int) Math.floorMod(h >>> 36, range);
        double dx = x + 0.5 - cx;
        double dz = z + 0.5 - cz;
        double d2 = dx * dx + dz * dz;
        if (d2 >= r * r) {
            return 0;
        }
        if (!Config.SHAFT_SPIRAL_RAMP) {
            return 1;
        }
        double d = Math.sqrt(d2);
        if (d < 1.2) {
            return 2; // centre pillar
        }
        double turn = (Math.atan2(dz, dx) / (2.0 * Math.PI)) + 0.5;      // 0..1 around the shaft
        double phase = turn - depth / Config.SHAFT_SPIRAL_PERIOD;
        phase -= Math.floor(phase);
        // A wedge ~3 blocks thick that rotates one notch per block of depth = a walkable spiral ramp.
        return phase < 3.0 / Config.SHAFT_SPIRAL_PERIOD ? 2 : 1;
    }

    private static final ImprovedNoise BLEND_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1556L));

    /**
     * Seam blending between two layers whose border lies at {@code borderDepth}.
     * <p>
     * The chance of using the lower layer's material rises smoothly from 0 to 1 across
     * {@code borderDepth +- SEAM_BLEND_HALF_HEIGHT}. A 3-D noise field (stretched horizontally so it
     * forms natural rock strata / veins) plus a tiny per-block dither decides each block. Because the
     * result depends only on global coordinates, the upper and lower layer agree exactly at the border.
     */
    public static boolean useLowerMaterial(int x, int z, int depth, int borderDepth) {
        double half = Math.max(1, Config.SEAM_BLEND_HALF_HEIGHT);
        double p = smooth((depth - borderDepth + half) / (2.0 * half));
        if (p <= 0.0) {
            return false;
        }
        if (p >= 1.0) {
            return true;
        }
        double n = BLEND_NOISE.noise(x / 18.0, depth / 6.0, z / 18.0) * 0.75
                 + BLEND_NOISE.noise(x / 5.0 + 50.0, depth / 3.0, z / 5.0) * 0.25;
        double dither = (columnJitter(x * 31 + depth, z * 17 - depth, 1000) / 1000.0 - 0.5) * 0.25;
        double v = Mth.clamp(0.5 + n * 0.9 + dither, 0.0, 1.0);
        return v < p;
    }

    private static long hash(int a, int b) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ SHAFT_SALT;
        h ^= (h >>> 33);
        h *= 0xFF51AFD7ED558CCDL;
        h ^= (h >>> 33);
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= (h >>> 33);
        return h;
    }

    /**
     * Vertical size of one "shelf" step; ledges have flat tops every LEDGE_STEP blocks.
     * Legacy value: 10 (now configurable via Config.LEDGE_STEP, default 16 for taller outpost/ruin headroom).
     */
    private static final int LEGACY_LEDGE_STEP = 10;

    private static int ledgeStep() {
        return Math.max(6, Config.LEDGE_STEP);
    }

    /** Smooth 0..1 transition. */
    private static double smooth(double t) {
        t = Mth.clamp(t, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    /**
     * Average radius at a given depth across all 7 layers of the Abyss (matching the official Abyss map):
     * <ul>
     *   <li>Layer 1 (Edge of the Abyss): 1.00x base radius</li>
     *   <li>Upper Layer 2 (Forest of Temptation gorge): widens gently to 1.15x</li>
     *   <li>Lower Layer 2 (Upside-Down Forest vaulted dome): flares wide under a massive overhanging
     *       rock cave ceiling up to {@code 1.15 + 1.45 * LAYER_2_WIDEN} (~1.80x), then funnels inward at
     *       the bottom of Layer 2 into the narrow vertical shaft of Layer 3</li>
     *   <li>Layer 3 (Great Fault): sheer vertical cliff cylinder (0.95x)</li>
     *   <li>Layer 4 (Goblet of Giants): opens wide for giant goblet terraces (1.45x)</li>
     *   <li>Layer 5 (Sea of Corpses): wide frozen/crystalline basin (1.50x)</li>
     *   <li>Layer 6 (Capital of the Unreturned): vast ancient city cavern (1.60x)</li>
     *   <li>Layer 7 (Final Maelstrom): funnels inward toward the bottom vortex (1.20x)</li>
     * </ul>
     */
    public static double baseRadius(double depth) {
        // Upper Layer 2 gentle widening (y = 1024..612 in Layer 2)
        double l2Upper = 0.15 * smooth((depth - LAYER_2_TOP_DEPTH) / 200.0);
        // Sudden outward bell flare at y ~ 605..520 in Layer 2 creating the massive cave ceiling overhang
        double bellWiden = Config.LAYER_2_WIDEN * 1.45;
        double l2BellIn = bellWiden * smooth((depth - (LAYER_2_TOP_DEPTH + 412)) / 85.0);
        // Bottom of Layer 2 (y ~ 135..8) funnels back inward into Layer 3's narrow Great Fault shaft (0.95x)
        double l2BellOut = -(0.20 + bellWiden) * smooth((depth - (LAYER_3_TOP_DEPTH - 135)) / 125.0);

        double l4 = 0.50 * smooth((depth - LAYER_4_TOP_DEPTH) / 220.0);
        double l5 = 0.05 * smooth((depth - LAYER_5_TOP_DEPTH) / 220.0);
        double l6 = 0.10 * smooth((depth - LAYER_6_TOP_DEPTH) / 220.0);
        double l7 = -0.40 * smooth((depth - LAYER_7_TOP_DEPTH) / 320.0);
        double mult = Math.max(0.92, 1.0 + l2Upper + l2BellIn + l2BellOut + l4 + l5 + l6 + l7);
        return Config.BASE_RADIUS * mult;
    }

    /**
     * Max reach of ledges/platforms sticking out of the wall at a given depth.
     * <ul>
     *   <li><b>Zone 1 ({@code depth < SHEER_CLIFF_END_DEPTH})</b>: {@code 0.0} — pure sheer cliff
     *       ("หน้าผา เพียวๆ ไม่มีอะไรเลย").</li>
     *   <li><b>Zone 2 ({@code depth >= SHEER_CLIFF_END_DEPTH})</b>: mushroom-shelf platforms ("สันเห็ด")
     *       start small ({@code 5.0} blocks) and widen progressively with depth up to {@code 36.0} blocks.</li>
     * </ul>
     */
    private static double maxLedgeReach(double depth) {
        if (depth < SHEER_CLIFF_END_DEPTH) {
            return 0.0;
        }
        double zone2Grow = smooth((depth - SHEER_CLIFF_END_DEPTH) / 720.0);
        double reach = Mth.lerp(zone2Grow, 5.0, 34.0);
        reach += 8.0 * smooth((depth - LAYER_2_TOP_DEPTH) / 128.0);  // Layer 2: up to 42
        reach -= 22.0 * smooth((depth - LAYER_3_TOP_DEPTH) / 128.0); // Layer 3 (Great Fault): 20 (sheer cliffs)
        reach += 20.0 * smooth((depth - LAYER_4_TOP_DEPTH) / 128.0); // Layer 4 (Goblet of Giants): 40 (wide goblets)
        reach -= 6.0 * smooth((depth - LAYER_5_TOP_DEPTH) / 128.0);  // Layer 5 (Sea of Corpses): 34
        reach += 4.0 * smooth((depth - LAYER_6_TOP_DEPTH) / 128.0);  // Layer 6 (Capital of the Unreturned): 38
        reach -= 8.0 * smooth((depth - LAYER_7_TOP_DEPTH) / 128.0);  // Layer 7 (Final Maelstrom): 30
        return reach;
    }

    /**
     * Extra elevation (blocks) of the raised crater rim around the mouth of the Abyss at (x, z).
     */
    public static double rimElevation(int x, int z) {
        if (Config.RIM_HEIGHT <= 0.0) {
            return 0.0;
        }
        double angle = Math.atan2(z, x);
        double cx = Math.cos(angle);
        double cz = Math.sin(angle);
        double ridge = WALL_NOISE.noise(cx * 4.0 + 15.0, 0.5, cz * 4.0 + 15.0) * 0.22
                     + WALL_NOISE.noise(x / 36.0, 1.5, z / 36.0) * 0.12;
        double factor = Mth.clamp(1.0 + ridge, 0.65, 1.35);
        // Dip lower in waterfall channels so rivers/aquifers can still pour over the rim.
        if (isRimWaterfallChannel(x, z)) {
            factor *= 0.35;
        }
        return Config.RIM_HEIGHT * factor;
    }

    /** Upper bound of the hole radius at a depth - lets callers skip far-away columns quickly. */
    public static double maxRadius(double depth) {
        return baseRadius(depth) * 1.2;
    }

    private static final ImprovedNoise MOUNTAIN_NOISE = new ImprovedNoise(new XoroshiroRandomSource(0xAB1557L));

    /**
     * 0..1 factor of a walkable mountain pass at this angle: 1 = a valley path leading from the
     * ocean up to the mouth lip (no peak), 0 = full mountain.
     */
    public static double mountainPassFactor(double x, double z) {
        double angle = Math.atan2(z, x);
        double n = MOUNTAIN_NOISE.noise(Math.cos(angle) * 4.0 + 70.0, 2.5, Math.sin(angle) * 4.0 + 70.0);
        return smooth((n - 0.22) / 0.16);
    }

    /**
     * Surface Y of the Overworld island around the mouth of the Abyss (sketch "ปากหลุม"):
     * a flat walkable lip at the cliff edge, then a jagged ring of mountains, then a long slope
     * down to the Deep Ocean floor. Mountain passes cut valley paths from the sea up to the lip.
     *
     * @param u       distance outward from the cliff edge (blocks, &gt;= 0)
     * @param lipY    Y of the mouth lip
     * @param floorY  original ocean-floor Y of this column
     */
    public static double mountainRingSurface(double x, double z, double u, double lipY, double floorY) {
        double lipW = Config.MOUTH_LIP_WIDTH;
        if (u <= lipW) {
            return lipY;
        }
        double t = Mth.clamp((u - lipW) / Math.max(1.0, Config.MOUNTAIN_WIDTH), 0.0, 1.0);
        // Keep the above-water island shelf & mountain peaks at full elevation across the inner 68% of the ring,
        // then plunge steeply down the submarine slope to floorY (even when floorY = -61 near the void).
        double shelfFloorY = Math.max(floorY, 28.0);
        double base;
        if (t <= 0.68) {
            base = Mth.lerp(smooth(t / 0.68), lipY, shelfFloorY);
        } else {
            base = Mth.lerp(smooth((t - 0.68) / 0.32), shelfFloorY, floorY);
        }
        // Bell: steep inner face, long outer slope; peak at t ~ 0.37, tapering to 0 at t = 1.0.
        double bell = Math.sin(Math.PI * Math.pow(t, 0.7));
        double ridge = 1.0 - Math.abs(MOUNTAIN_NOISE.noise(x / 90.0, 0.5, z / 90.0));       // sharp ridges
        double peaks = 0.45 + 0.75 * ridge * ridge
                     + 0.25 * MOUNTAIN_NOISE.noise(x / 34.0, 8.5, z / 34.0);               // individual peaks
        double rough = MOUNTAIN_NOISE.noise(x / 11.0, 13.5, z / 11.0) * 5.0;               // jagged surface
        double pass = mountainPassFactor(x, z);
        double height = Config.MOUNTAIN_HEIGHT * Mth.clamp(peaks, 0.2, 1.35) * (1.0 - 0.95 * pass);
        return base + bell * (height + rough);
    }

    /** Upper bound of the outer rock shell radius in a layer dimension. */
    public static double maxShellRadius(double depth) {
        return maxRadius(depth) + Config.WALL_SHELL_THICKNESS;
    }

    /** Upper bound of the outer rock shell radius across a depth span {@code [minDepth, maxDepth]}. */
    public static double maxShellRadiusInSpan(int minDepth, int maxDepth) {
        double max = Math.max(maxShellRadius(minDepth), maxShellRadius(maxDepth));
        for (int d = minDepth; d <= maxDepth; d += 64) {
            max = Math.max(max, maxShellRadius(d));
        }
        return max;
    }

    /** Global upper bound of the outer rock shell radius across all layers of the Abyss. */
    public static double maxOverallShellRadius() {
        double max = maxShellRadius(0);
        for (int d = LAYER_1_TOP_DEPTH; d <= ABYSS_BOTTOM_DEPTH; d += 128) {
            max = Math.max(max, maxShellRadius(d));
        }
        return max;
    }

    /**
     * Fast chunk-level check: true if the entire 16x16 chunk is outside {@code maxRadius} from (0, 0).
     */
    public static boolean isChunkOutsideRadius(int chunkX, int chunkZ, double radius) {
        int minX = chunkX << 4;
        int maxX = minX + 15;
        int minZ = chunkZ << 4;
        int maxZ = minZ + 15;
        double nx = Math.max(Math.max(minX, -maxX), 0);
        double nz = Math.max(Math.max(minZ, -maxZ), 0);
        return nx * nx + nz * nz > radius * radius;
    }

    /** Distance from the hole center (0, 0) at which the wall stands, for this angle and depth. */
    public static double wallRadius(double x, double z, double depth) {
        double angle = Math.atan2(z, x);
        double cx = Math.cos(angle);
        double cz = Math.sin(angle);
        // Sampled on a circle -> continuous all the way around, no seam at angle = PI.
        double n = WALL_NOISE.noise(cx * 3.0, depth / 64.0, cz * 3.0) * 0.6
                 + WALL_NOISE.noise(cx * 9.0 + 100.0, depth / 20.0, cz * 9.0) * 0.25;
        return baseRadius(depth) * (1.0 + 0.18 * n);
    }

    /**
     * How far a mushroom-shelf platform ("สันเห็ด"), Zone 3 large terrace patch ("พื้นที่ขนาดใหญ่เป็นหย่อมๆ"),
     * or Layer 2's massive vaulted cave ceiling sticks out of the wall here.
     */
    public static double ledgeReach(double x, double z, int depth) {
        if (depth < SHEER_CLIFF_END_DEPTH) {
            return 0.0;
        }
        int stepSize = ledgeStep();
        int step = Math.floorDiv(depth, stepSize);
        double frac = Math.floorMod(depth, stepSize) / (double) stepSize; // 0 = flat walkable top of shelf
        double n = LEDGE_NOISE.noise(x / 46.0, step * 0.41, z / 46.0);

        // Density grows with depth: sparse near the top of Zone 2, plentiful deeper down.
        double densityProgress = smooth((depth - SHEER_CLIFF_END_DEPTH) / 680.0);
        double threshold = Mth.lerp(densityProgress, 0.30, -0.04);
        double standardReach = 0.0;
        if (n > threshold) {
            double norm = Mth.clamp((n - threshold) / (0.65 - threshold), 0.0, 1.0);
            // Mushroom-cap ("สันเห็ด") underside curve: flat top, rounded ribs tapering back to the cliff.
            double mushroomCap = Math.pow(1.0 - frac, 0.62);
            standardReach = norm * maxLedgeReach(depth) * mushroomCap;
        }

        // Zone 3 (Sketch 4 "(1) พื้นที่ขนาดใหญ่เป็นหย่อมๆ"): wide perimeter terrace patches in deeper Abyss.
        double patchReach = zone3LargeTerraceReach(x, z, depth);
        double ceilingReach = layer2CaveCeilingReach(x, z, depth);
        return Math.max(Math.max(standardReach, patchReach), ceilingReach);
    }

    /**
     * Zone 3 "(1) พื้นที่ขนาดใหญ่เป็นหย่อมๆ": wide natural terrace patches jutting inward from the
     * Abyss cliff wall at intervals once depth reaches {@link #ZONE_3_START_DEPTH}.
     */
    public static double zone3LargeTerraceReach(double x, double z, int depth) {
        if (depth < ZONE_3_START_DEPTH) {
            return 0.0;
        }
        int bandSize = Math.max(32, ledgeStep() * 3);
        int band = Math.floorDiv(depth, bandSize);
        double frac = Math.floorMod(depth, bandSize) / (double) bandSize;
        if (frac > 0.45) {
            return 0.0;
        }
        double patch = LEDGE_NOISE.noise(x / 110.0 + 35.0, band * 0.73, z / 110.0 - 35.0);
        if (patch <= 0.22) {
            return 0.0;
        }
        double strength = Mth.clamp((patch - 0.22) / 0.42, 0.0, 1.0);
        double profile = Math.pow(1.0 - (frac / 0.45), 0.58);
        double fadeIn = smooth((depth - ZONE_3_START_DEPTH) / 180.0);
        return fadeIn * strength * 58.0 * profile;
    }

    /**
     * Zone 3 "(2) เสาตะปู / เสาหิน และซากทางยาวเล็กๆ เชื่อมไปมาระหว่างเสาหินคล้ายตะปู" (Sketch 4):
     * rows of tall nail-shaped stone pillars (slender column + wider flat nail-head top cap)
     * with narrow broken stone ruin walkways spanning between neighboring pillars.
     *
     * @return {@code 0} = air, {@code 1} = nail pillar stone, {@code 2} = broken stone walkway
     */
    public static int nailPillarAndWalkwayState(int x, int z, int depth, double dist, double wall) {
        if (depth < ZONE_3_START_DEPTH + 40) {
            return 0;
        }
        // Place nail-pillar rows in the inner Abyss terrace ring inside the cliff wall.
        if (dist < wall - 66.0 || dist > wall - 8.0) {
            return 0;
        }
        // Avoid Layer 2's solid cave ceiling band.
        if (depth >= LAYER_2_TOP_DEPTH + 390 && depth <= LAYER_2_TOP_DEPTH + 585) {
            return 0;
        }
        final int grid = 28;
        int cellX = Math.floorDiv(x, grid);
        int cellZ = Math.floorDiv(z, grid);
        int bandSize = 96;
        int band = Math.floorDiv(depth, bandSize);

        // Check if (x, z, depth) is inside the nail pillar of (cellX, cellZ).
        int[] p = nailPillarInCell(cellX, cellZ, band, grid, bandSize);
        if (p != null) {
            int px = p[0];
            int pz = p[1];
            int topDepth = p[2];
            int bottomDepth = p[3];
            if (depth >= topDepth && depth <= bottomDepth) {
                double dx = x + 0.5 - px;
                double dz = z + 0.5 - pz;
                double d2 = dx * dx + dz * dz;
                int capDepth = depth - topDepth;
                // Nail head ("หัวตะปู"): wide flat disc at the top 4 blocks, slender shaft below.
                double r = (capDepth <= 2) ? 6.8 : (capDepth == 3 ? 5.2 : 3.6);
                if (d2 <= r * r) {
                    return 1;
                }
            }
        }

        // Check broken narrow walkways ("ซากทางยาวเล็กๆ ที่ไม่สมบูรณ์") connecting adjacent nail pillars in the row.
        if (p != null) {
            int[][] neighbors = {
                    nailPillarInCell(cellX + 1, cellZ, band, grid, bandSize),
                    nailPillarInCell(cellX - 1, cellZ, band, grid, bandSize),
                    nailPillarInCell(cellX, cellZ + 1, band, grid, bandSize),
                    nailPillarInCell(cellX, cellZ - 1, band, grid, bandSize)
            };
            for (int[] nb : neighbors) {
                if (nb != null && isOnBrokenWalkway(x, z, depth, p, nb)) {
                    return 2;
                }
            }
        }
        return 0;
    }

    private static int[] nailPillarInCell(int cellX, int cellZ, int band, int grid, int bandSize) {
        long h = hash(cellX * 31 + band * 7, cellZ * 17 - band * 13);
        // Cluster into regional sectors so Zone 3 has distinct "เสาตะปู" fields alongside open terrace bays.
        double sector = WALL_NOISE.noise(cellX * 0.18, band * 0.5, cellZ * 0.18);
        if (sector < -0.05 || (h & 0xFFFF) / 65536.0 > 0.62) {
            return null;
        }
        int margin = 7;
        int span = Math.max(1, grid - 2 * margin);
        int px = cellX * grid + margin + (int) Math.floorMod(h >>> 16, span);
        int pz = cellZ * grid + margin + (int) Math.floorMod(h >>> 32, span);
        int topDepth = band * bandSize + 10 + (int) Math.floorMod(h >>> 44, 18);
        int bottomDepth = topDepth + 64 + (int) Math.floorMod(h >>> 52, 28);
        return new int[]{px, pz, topDepth, bottomDepth};
    }

    private static boolean isOnBrokenWalkway(int x, int z, int depth, int[] a, int[] b) {
        double ax = a[0];
        double az = a[1];
        double bx = b[0];
        double bz = b[1];
        double vx = bx - ax;
        double vz = bz - az;
        double lenSq = vx * vx + vz * vz;
        if (lenSq < 1.0) {
            return false;
        }
        double t = Mth.clamp(((x + 0.5 - ax) * vx + (z + 0.5 - az) * vz) / lenSq, 0.0, 1.0);
        double projX = ax + t * vx;
        double projZ = az + t * vz;
        double distSq = (x + 0.5 - projX) * (x + 0.5 - projX) + (z + 0.5 - projZ) * (z + 0.5 - projZ);
        if (distSq > 1.8 * 1.8) {
            return false; // narrow 2-3 block wide walkway
        }
        int walkDepth = (int) Math.round(Mth.lerp(t, a[2] + 1, b[2] + 1));
        if (depth < walkDepth || depth > walkDepth + 1) {
            return false;
        }
        // Incomplete/broken gaps along the span ("ซากทางยาวเล็กๆ ที่ไม่สมบูรณ์สร้างไว้เป็นครั้งคราว").
        double intact = BLEND_NOISE.noise(x / 5.5, walkDepth * 0.13, z / 5.5);
        return intact > -0.18;
    }

    /**
     * Inward reach of the colossal overhanging rock cave ceiling in Layer 2 (matching the official
     * Made in Abyss map where Layer 2 flares wide over the Upside-Down Forest & Seeker Camp).
     * <p>
     * Between global depth ~1500 and ~1650 (Layer 2 local {@code y = 612..462}), a solid vaulted stone
     * ceiling spans from the outer bell wall ({@code r ~ 180}) inward to a central throat opening
     * ({@code r ~ 56..64}), with jagged stone stalactites hanging from its underside.
     */
    public static double layer2CaveCeilingReach(double x, double z, int depth) {
        if (!Config.UPSIDE_DOWN_FOREST_ENABLED) {
            return 0.0;
        }
        int minCeilingDepth = LAYER_2_TOP_DEPTH + 400; // y = 624 in Layer 2
        int maxCeilingDepth = LAYER_2_TOP_DEPTH + 575; // y = 449 in Layer 2
        if (depth < minCeilingDepth || depth > maxCeilingDepth) {
            return 0.0;
        }
        double dist = Math.sqrt(x * x + z * z);
        double throatR = layer2CaveThroatRadius(x, z);
        if (dist < throatR) {
            return 0.0;
        }
        double u = Mth.clamp((dist - throatR) / Math.max(1.0, Config.BASE_RADIUS * 1.18), 0.0, 1.0);
        double topNoise = LEDGE_NOISE.noise(x / 42.0, 7.5, z / 42.0) * 6.0;
        int topDepth = (int) Math.round(LAYER_2_TOP_DEPTH + 462.0 - 52.0 * Math.pow(u, 0.85) + topNoise);
        int bottomDepth = layer2CaveCeilingUndersideDepth(x, z);
        if (depth < topDepth || depth > bottomDepth) {
            return 0.0;
        }
        double wall = wallRadius(x, z, depth);
        return Math.max(0.0, wall - throatR);
    }

    /** Radius of the central open sky-throat passing through the middle of Layer 2's cave ceiling. */
    public static double layer2CaveThroatRadius(double x, double z) {
        double angle = Math.atan2(z, x);
        double cx = Math.cos(angle);
        double cz = Math.sin(angle);
        double n = WALL_NOISE.noise(cx * 3.5 + 40.0, 9.2, cz * 3.5 + 40.0) * 0.10
                 + WALL_NOISE.noise(cx * 8.0 - 25.0, 14.5, cz * 8.0 - 25.0) * 0.05;
        return Config.BASE_RADIUS * (0.56 + n);
    }

    /** Global depth of the jagged stalactite underside of Layer 2's massive cave ceiling at (x, z). */
    public static int layer2CaveCeilingUndersideDepth(double x, double z) {
        double dist = Math.sqrt(x * x + z * z);
        double throatR = layer2CaveThroatRadius(x, z);
        double u = Mth.clamp((dist - throatR) / Math.max(1.0, Config.BASE_RADIUS * 1.18), 0.0, 1.0);
        double archDome = 38.0 * Math.pow(u, 0.55);
        double stalactite = Math.max(0.0, WALL_NOISE.noise(x / 11.0, 21.0, z / 11.0)) * (8.0 + 14.0 * u)
                          + Math.max(0.0, LEDGE_NOISE.noise(x / 5.0, 33.0, z / 5.0)) * (4.0 + 7.0 * u);
        return (int) Math.round(LAYER_2_TOP_DEPTH + 478.0 + archDome + stalactite);
    }

    /** Local Layer 2 Y coordinate of the massive cave ceiling's underside at (x, z). */
    public static int layer2CaveCeilingUndersideY(double x, double z) {
        return LAYER_HEIGHT - (layer2CaveCeilingUndersideDepth(x, z) - LAYER_2_TOP_DEPTH);
    }

    /**
     * @return true if the block at (x, depth, z) is open air belonging to the Abyss.
     */
    public static boolean isOpen(int x, int z, int depth) {
        double distSq = (double) x * x + (double) z * z;
        double max = maxRadius(depth);
        if (distSq >= max * max) {
            return false;
        }
        double dist = Math.sqrt(distSq);
        double wall = wallRadius(x, z, depth);
        if (dist >= wall) {
            return false;
        }
        return dist < wall - ledgeReach(x, z, depth);
    }

    /**
     * Returns the top global depth ({@code depthOffset}) of an Abyss layer dimension,
     * or {@code -1} if the dimension is not an Abyss layer.
     */
    public static int layerTopDepth(ResourceKey<Level> dimension) {
        if (dimension == AbyssMod.LAYER_1) return LAYER_1_TOP_DEPTH;
        if (dimension == AbyssMod.LAYER_2) return LAYER_2_TOP_DEPTH;
        if (dimension == AbyssMod.LAYER_3) return LAYER_3_TOP_DEPTH;
        if (dimension == AbyssMod.LAYER_4) return LAYER_4_TOP_DEPTH;
        if (dimension == AbyssMod.LAYER_5) return LAYER_5_TOP_DEPTH;
        if (dimension == AbyssMod.LAYER_6) return LAYER_6_TOP_DEPTH;
        if (dimension == AbyssMod.LAYER_7) return LAYER_7_TOP_DEPTH;
        return -1;
    }

    /**
     * Converts a local Y coordinate in a dimension into its global Abyss depth,
     * or returns {@link Integer#MIN_VALUE} if the dimension is not part of the Abyss stack.
     */
    public static int depthOf(ResourceKey<Level> dimension, int y, int maxBuildHeight) {
        if (dimension == Level.OVERWORLD) {
            return -y;
        }
        int topDepth = layerTopDepth(dimension);
        if (topDepth >= 0) {
            return topDepth + (maxBuildHeight - y);
        }
        return Integer.MIN_VALUE;
    }

    /**
     * Deterministic 0..range-1 organic offset per (x, z) column so waterfalls and ledges
     * don't terminate along a flat line.
     */
    public static int columnJitter(int x, int z, int range) {
        int h = x * 73428767 ^ z * 912931;
        h ^= (h >>> 16);
        h *= 0x85ebca6b;
        h ^= (h >>> 13);
        return Math.floorMod(h, range);
    }

    /**
     * Returns true if an Overworld rim column at (x, z) lies inside one of the scenic waterfall channels.
     */
    public static boolean isRimWaterfallChannel(int x, int z) {
        double angle = Math.atan2(z, x);
        double n = WALL_NOISE.noise(Math.cos(angle) * 5.0 + 30.0, 0.25, Math.sin(angle) * 5.0 + 30.0);
        return n > 0.32;
    }

    /** Local Y of the rolling floor used when a layer has no layer below it yet. */
    public static int floorHeight(int x, int z, int minY) {
        double n = FLOOR_NOISE.noise(x / 64.0, 0.0, z / 64.0) * 0.7
                 + FLOOR_NOISE.noise(x / 16.0, 10.0, z / 16.0) * 0.3;
        return minY + 48 + (int) Math.round(n * 16.0);
    }

    /**
     * Returns true if a vertical sky ray at (x, z) was occluded by the Abyss wall/ledges or lies
     * within the cliff shadow zone at {@code borderDepth}. This keeps sky light from resetting to
     * full daylight (15) at the top of each layer.
     */
    public static boolean isSkyBlockedAbove(int x, int z, int borderDepth) {
        double distSq = (double) x * x + (double) z * z;
        double safeInner = Config.BASE_RADIUS * 0.45;
        if (distSq < safeInner * safeInner) {
            return false;
        }
        double dist = Math.sqrt(distSq);
        double innerOpen = Math.min(
                wallRadius(x, z, borderDepth) - maxLedgeReach(borderDepth) - 18.0,
                Config.BASE_RADIUS * 0.68
        );
        if (dist >= innerOpen) {
            return true;
        }
        if (!isOpen(x, z, borderDepth) || !isOpen(x, z, borderDepth - 1)) {
            return true;
        }
        int stepSize = ledgeStep();
        int minCheckDepth = -(int) Math.ceil(64.0 + Config.RIM_HEIGHT);
        int startStep = Math.floorDiv(borderDepth, stepSize) * stepSize;
        for (int d = startStep; d >= minCheckDepth; d -= stepSize) {
            if (!isOpen(x, z, d)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Continuous global sky-light cap across the Overworld and all Abyss layers.
     * <p>
     * In the open central shaft, sky light remains a full 15. Near the ledges and cliff walls,
     * sky light fades smoothly from 15 at {@code depth = 0} (Overworld {@code y = 0}) down to 0 by
     * {@code depth = 48} ({@code y = -48}), and remains 0 on all cliff walls and ledges across
     * {@code depth = 64} (Overworld &lt;-&gt; Layer 1) and {@code depth = 1088} (Layer 1 &lt;-&gt; Layer 2),
     * so both sides of every portal seam share the exact same sky light.
     */
    public static int skyLightCap(int x, int z, int depth) {
        if (depth <= 0) {
            return 15;
        }
        double distSq = (double) x * x + (double) z * z;
        double safeInner = Config.BASE_RADIUS * 0.45;
        if (distSq < safeInner * safeInner) {
            return 15;
        }
        if (depth <= LAYER_1_TOP_DEPTH) {
            double maxShell = maxShellRadius(depth);
            if (distSq >= maxShell * maxShell) {
                return 15;
            }
        }
        int verticalCap = depth >= 48 ? 0 : Mth.clamp((int) Math.round(15.0 * (1.0 - depth / 48.0)), 0, 15);
        double maxWall = maxRadius(depth) + 8.0;
        if (distSq >= maxWall * maxWall) {
            return verticalCap;
        }
        double dist = Math.sqrt(distSq);
        double innerOpen = Math.min(
                wallRadius(x, z, depth) - maxLedgeReach(depth) - 4.0,
                Config.BASE_RADIUS * 0.68
        );
        int radialCap;
        if (dist <= innerOpen - 15.0) {
            radialCap = 15;
        } else if (dist >= innerOpen) {
            radialCap = 0;
        } else {
            radialCap = Mth.clamp((int) Math.round(innerOpen - dist), 0, 15);
        }
        return Math.max(radialCap, verticalCap);
    }

    /**
     * Deterministic shared predicate for placing matching {@code Blocks.LIGHT} blocks immediately
     * above ({@code y = minY + 1}) and below ({@code y = topY - 1}) a dimension seam at
     * {@code borderDepth}, ensuring identical BlockLight on both sides of the portal.
     */
    public static boolean isSeamLight(int x, int z, int borderDepth) {
        if (!Config.WALL_LIGHT_ENABLED) {
            return false;
        }
        if (!isOpen(x, z, borderDepth - 1) || !isOpen(x, z, borderDepth + 1)) {
            return false;
        }
        int spacing = Math.max(3, Config.WALL_LIGHT_SPACING);
        double dist = Math.sqrt((double) x * x + (double) z * z);
        double cliff = wallRadius(x, z, borderDepth) - ledgeReach(x, z, borderDepth);
        if (Math.floorMod(x + z * 3, spacing) == 0 && dist >= cliff - 2.5 && dist <= cliff - 0.5) {
            return true;
        }
        if (Math.floorMod(x, spacing) == 0 && Math.floorMod(z, spacing) == 0) {
            double wall = wallRadius(x, z, borderDepth);
            if (dist < wall && (!isOpen(x, z, borderDepth + 2)
                    || !isOpen(x, z, borderDepth + 5)
                    || !isOpen(x, z, borderDepth + 8))) {
                return true;
            }
        }
        return false;
    }
}
