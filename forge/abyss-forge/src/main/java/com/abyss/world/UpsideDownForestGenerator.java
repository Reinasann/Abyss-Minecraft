package com.abyss.world;

import com.abyss.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Procedural generator for Layer 2's iconic <b>Upside-Down Forest (Inverted Forest / Sakasamori)</b>
 * and the <b>Seeker Camp</b> observation platform.
 * <p>
 * Visual & gameplay features modeled after the reference artwork:
 * <ul>
 *   <li><b>Ceiling Rock Overhangs & Colossal Mega-Branches:</b> Gnarled wooden limbs and mossy
 *       stalactite shelves arch out from the Layer 2 cliff walls across the upper sky of the forest,
 *       anchoring every hanging tree so none float in mid-air.</li>
 *   <li><b>Inverted Cup-Canopy Trees:</b> Winding, bark-covered trunks hang 40..92 blocks downward,
 *       terminating in upward-opening chalice/bowl leaf canopies with tapered conical undersides,
 *       pointed drip-tips, scalloped outer leaf petals, and hollow walkable moss-lined inner bowls.</li>
 *   <li><b>Zig-Zagging Wooden Bridges & Tension Cables:</b> Walkable plank-and-slab stair bridges
 *       wrap around the canopy rims and zig-zag between trees at angled elbow joints suspended by
 *       taut vertical/diagonal cable lines, linking the cliff walls down to the Seeker Camp.</li>
 *   <li><b>Seeker Camp Observation Lodge:</b> A multi-level wooden platform and gabled hall built
 *       onto the largest lower-forest inverted tree, complete with triple-log corner buttresses,
 *       a roof-ridge stair landing, campfire, lanterns, and lookout balconies.</li>
 * </ul>
 * All primitives are precomputed deterministically with 3D bounding boxes and sliced per-chunk
 * during {@code AbyssLayerChunkGenerator.buildSurface()}, ensuring zero cross-chunk writes, zero
 * chunk-border seams, and full vanilla lighting integration.
 */
public final class UpsideDownForestGenerator {
    private UpsideDownForestGenerator() {}

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState DARK_OAK_WOOD = Blocks.DARK_OAK_WOOD.defaultBlockState();
    private static final BlockState SPRUCE_WOOD = Blocks.SPRUCE_WOOD.defaultBlockState();
    private static final BlockState STRIPPED_DARK_OAK = Blocks.STRIPPED_DARK_OAK_WOOD.defaultBlockState();
    private static final BlockState SPRUCE_PLANKS = Blocks.SPRUCE_PLANKS.defaultBlockState();
    private static final BlockState DARK_OAK_PLANKS = Blocks.DARK_OAK_PLANKS.defaultBlockState();
    private static final BlockState SPRUCE_SLAB_BOTTOM = Blocks.SPRUCE_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState SPRUCE_SLAB_TOP = Blocks.SPRUCE_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.TOP);
    private static final BlockState DARK_OAK_SLAB_BOTTOM = Blocks.DARK_OAK_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState DARK_OAK_FENCE = Blocks.DARK_OAK_FENCE.defaultBlockState();
    private static final BlockState SPRUCE_FENCE = Blocks.SPRUCE_FENCE.defaultBlockState();
    private static final BlockState CHAIN_Y = Blocks.CHAIN.defaultBlockState();
    private static final BlockState MOSS_BLOCK = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState ROOTED_DIRT = Blocks.ROOTED_DIRT.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState HANGING_ROOTS = Blocks.HANGING_ROOTS.defaultBlockState();
    private static final BlockState SPORE_BLOSSOM = Blocks.SPORE_BLOSSOM.defaultBlockState();
    private static final BlockState SHROOMLIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState LANTERN_HANGING = Blocks.LANTERN.defaultBlockState()
            .setValue(LanternBlock.HANGING, true);
    private static final BlockState LANTERN_STANDING = Blocks.LANTERN.defaultBlockState()
            .setValue(LanternBlock.HANGING, false);
    private static final BlockState CAMPFIRE_LIT = Blocks.CAMPFIRE.defaultBlockState()
            .setValue(CampfireBlock.LIT, true);
    private static final BlockState CRAFTING_TABLE = Blocks.CRAFTING_TABLE.defaultBlockState();
    private static final BlockState CARTOGRAPHY_TABLE = Blocks.CARTOGRAPHY_TABLE.defaultBlockState();
    private static final BlockState BARREL = Blocks.BARREL.defaultBlockState();
    private static final BlockState SOFT_LIGHT = Blocks.LIGHT.defaultBlockState()
            .setValue(LightBlock.LEVEL, 10);
    private static final BlockState DIM_CANOPY_LIGHT = Blocks.LIGHT.defaultBlockState()
            .setValue(LightBlock.LEVEL, 8);

    // Persistent leaves so canopies never decay even at the outer petal tips.
    private static final BlockState OAK_LEAVES = Blocks.OAK_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState DARK_OAK_LEAVES = Blocks.DARK_OAK_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState AZALEA_LEAVES = Blocks.AZALEA_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState FLOWERING_AZALEA_LEAVES = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState MANGROVE_LEAVES = Blocks.MANGROVE_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.PERSISTENT, true);

    private static final ImprovedNoise FOLIAGE_NOISE =
            new ImprovedNoise(new XoroshiroRandomSource(0xAB155F01L));
    private static final ImprovedNoise BARK_NOISE =
            new ImprovedNoise(new XoroshiroRandomSource(0xAB155F02L));

    private static volatile ForestLayout cachedLayout;

    /**
     * Generates the Upside-Down Forest slice for {@code chunk} in Layer 2.
     */
    public static void generateForChunk(ChunkAccess chunk, int depthOffset) {
        if (!Config.UPSIDE_DOWN_FOREST_ENABLED || depthOffset != AbyssShape.LAYER_2_TOP_DEPTH) {
            return;
        }
        ForestLayout layout = getLayout();
        ChunkPos cp = chunk.getPos();
        int cMinX = cp.getMinBlockX();
        int cMaxX = cp.getMaxBlockX();
        int cMinZ = cp.getMinBlockZ();
        int cMaxZ = cp.getMaxBlockZ();

        // Gather only the elements whose 2D AABB overlaps this chunk.
        List<CeilingArch> arches = new ArrayList<>();
        for (CeilingArch a : layout.arches) {
            if (a.intersectsXZ(cMinX, cMaxX, cMinZ, cMaxZ)) {
                arches.add(a);
            }
        }
        List<InvertedTree> trees = new ArrayList<>();
        for (InvertedTree t : layout.trees) {
            if (t.intersectsXZ(cMinX, cMaxX, cMinZ, cMaxZ)) {
                trees.add(t);
            }
        }
        List<BridgeSegment> bridges = new ArrayList<>();
        List<TensionCable> cables = new ArrayList<>();
        boolean hasCamp = false;
        if (Config.UPSIDE_DOWN_FOREST_BRIDGES) {
            for (BridgeSegment b : layout.bridges) {
                if (b.intersectsXZ(cMinX, cMaxX, cMinZ, cMaxZ)) {
                    bridges.add(b);
                }
            }
            for (TensionCable c : layout.cables) {
                if (c.intersectsXZ(cMinX, cMaxX, cMinZ, cMaxZ)) {
                    cables.add(c);
                }
            }
            hasCamp = layout.seekerCamp != null
                    && layout.seekerCamp.intersectsXZ(cMinX, cMaxX, cMinZ, cMaxZ);
        }

        if (arches.isEmpty() && trees.isEmpty() && bridges.isEmpty() && cables.isEmpty() && !hasCamp) {
            return;
        }

        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        // 1. Ceiling rock overhangs & colossal overarching mega-branches.
        for (CeilingArch arch : arches) {
            arch.renderInChunk(chunk, cMinX, cMaxX, cMinZ, cMaxZ, oceanFloor, worldSurface);
        }

        // 2. Inverted trees (winding hanging trunks + hollow cup leaf canopies + rim walkways).
        for (InvertedTree tree : trees) {
            tree.renderInChunk(chunk, cMinX, cMaxX, cMinZ, cMaxZ, oceanFloor, worldSurface);
        }

        // 3. Seeker Camp observation platform & lodge built on the primary lower-forest anchor tree.
        if (hasCamp) {
            layout.seekerCamp.renderInChunk(chunk, cMinX, cMaxX, cMinZ, cMaxZ, oceanFloor, worldSurface);
        }

        // 4. Zig-zagging wooden plank & slab bridges (rendered before cables so walkway headroom is clear).
        for (BridgeSegment bridge : bridges) {
            bridge.renderInChunk(chunk, cMinX, cMaxX, cMinZ, cMaxZ, oceanFloor, worldSurface);
        }

        // 5. Strictly vertical tension chains: rendered last so each chain verifies a solid bottom
        //    anchor (bridge post / canopy rim) and scans straight up to a solid ceiling branch/tree.
        for (TensionCable cable : cables) {
            cable.renderInChunk(chunk, cMinX, cMaxX, cMinZ, cMaxZ, oceanFloor, worldSurface);
        }
    }

    private static ForestLayout getLayout() {
        double r = Config.BASE_RADIUS;
        double w = Config.LAYER_2_WIDEN;
        int count = Config.UPSIDE_DOWN_FOREST_TREE_COUNT;
        boolean bridges = Config.UPSIDE_DOWN_FOREST_BRIDGES;
        ForestLayout cur = cachedLayout;
        if (cur != null && cur.matches(r, w, count, bridges)) {
            return cur;
        }
        synchronized (UpsideDownForestGenerator.class) {
            cur = cachedLayout;
            if (cur != null && cur.matches(r, w, count, bridges)) {
                return cur;
            }
            cur = buildLayout(r, w, count, bridges);
            cachedLayout = cur;
            return cur;
        }
    }

    private static void setBlockInChunk(ChunkAccess chunk, int x, int y, int z, BlockState state,
                                        Heightmap oceanFloor, Heightmap worldSurface) {
        if (y <= chunk.getMinBuildHeight() + 1 || y >= chunk.getMaxBuildHeight() - 1) {
            return;
        }
        int lx = x & 15;
        int lz = z & 15;
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        section.setBlockState(lx, y & 15, lz, state, false);
        if (!state.isAir()) {
            oceanFloor.update(lx, y, lz, state);
            worldSurface.update(lx, y, lz, state);
        }
    }

    private static BlockState getBlockInChunk(ChunkAccess chunk, int x, int y, int z) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
            return AIR;
        }
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        return section.getBlockState(x & 15, y & 15, z & 15);
    }

    private static BlockState pickLeafState(int x, int y, int z, boolean nearRim) {
        double n = FOLIAGE_NOISE.noise(x * 0.14, y * 0.14, z * 0.14);
        int h = AbyssShape.columnJitter(x * 13 + y, z * 29 - y, 100);
        if (nearRim && h < 14) {
            return FLOWERING_AZALEA_LEAVES;
        }
        if (n > 0.25) {
            return AZALEA_LEAVES;
        }
        if (n < -0.22) {
            return DARK_OAK_LEAVES;
        }
        return (h < 30) ? MANGROVE_LEAVES : OAK_LEAVES;
    }

    private static BlockState pickBarkState(int x, int y, int z) {
        double n = BARK_NOISE.noise(x * 0.22, y * 0.08, z * 0.22);
        return n > 0.28 ? SPRUCE_WOOD : DARK_OAK_WOOD;
    }

    // ========================================================================
    // Layout Construction
    // ========================================================================

    private static ForestLayout buildLayout(double baseRadius, double layer2Widen, int requestedTrees, boolean withBridges) {
        Random rand = new Random(0xAB1552026L);
        int topY = AbyssShape.LAYER_HEIGHT;

        List<CeilingArch> arches = new ArrayList<>();
        List<InvertedTree> trees = new ArrayList<>();
        List<BridgeSegment> bridges = new ArrayList<>();
        List<TensionCable> cables = new ArrayList<>();

        // Scale arch count, tree count, canopy size, and bridge reach proportionally with baseRadius
        // with safe caps so colossal radii (e.g. base_radius = 1500) generate fast and keep walkable proportions.
        double radiusScale = Math.max(0.75, baseRadius / 100.0);
        double canopyScale = Mth.clamp(Mth.lerp(0.35, 1.0, radiusScale), 0.85, 2.15);
        int mainTreeCount = Mth.clamp((int) Math.round(requestedTrees * Math.pow(radiusScale, 1.05)), 12, 520);

        // ------------------------------------------------------------------
        // 1. Build Colossal Ceiling Mega-Branches hugging the Great Cave Ceiling
        // ------------------------------------------------------------------
        int mainArchCount = Mth.clamp((int) Math.round(14 * radiusScale), 10, 96);
        double archAngleScale = 1.0 / Math.max(1.0, Math.sqrt(radiusScale));
        List<CeilingArch> mainArches = new ArrayList<>();
        for (int i = 0; i < mainArchCount; i++) {
            double a1 = (i * 2.0 * Math.PI / mainArchCount) + (rand.nextDouble() - 0.5) * 0.18 * archAngleScale;
            double baseSpan = (i % 3 == 0) ? (1.25 + rand.nextDouble() * 0.40) : (0.75 + rand.nextDouble() * 0.35);
            double a2 = a1 + baseSpan * archAngleScale;

            int refDepth = AbyssShape.LAYER_2_TOP_DEPTH + 530;
            double w1 = AbyssShape.wallRadius(Math.cos(a1) * 100, Math.sin(a1) * 100, refDepth);
            double w2 = AbyssShape.wallRadius(Math.cos(a2) * 100, Math.sin(a2) * 100, refDepth);
            double r1 = w1 - 6.0;
            double r2 = w2 - 6.0;
            double x1 = Math.cos(a1) * r1;
            double z1 = Math.sin(a1) * r1;
            double x2 = Math.cos(a2) * r2;
            double z2 = Math.sin(a2) * r2;
            int y1 = AbyssShape.layer2CaveCeilingUndersideY(x1, z1) + 2;
            int y2 = AbyssShape.layer2CaveCeilingUndersideY(x2, z2) + 2;

            double midAngle = (a1 + a2) * 0.5;
            double throatR = AbyssShape.layer2CaveThroatRadius(Math.cos(midAngle) * 100, Math.sin(midAngle) * 100);
            double midR = throatR + (w1 - throatR) * (0.15 + 0.55 * rand.nextDouble());
            double xm = Math.cos(midAngle) * midR;
            double zm = Math.sin(midAngle) * midR;
            int ym = AbyssShape.layer2CaveCeilingUndersideY(xm, zm) - 2;

            CeilingArch arch = new CeilingArch(
                    x1, y1, z1,
                    xm, ym, zm,
                    x2, y2, z2,
                    5.6 * canopyScale, 3.4 * canopyScale, (i % 2 == 0)
            );
            arches.add(arch);
            mainArches.add(arch);
        }

        // ------------------------------------------------------------------
        // 2. Place Inverted Trees directly into the Great Cave Ceiling + Root Arches
        // ------------------------------------------------------------------
        List<InvertedTree> mainTrees = placeTreesUnderCaveCeiling(
                mainArches, mainTreeCount - 1, baseRadius, topY,
                42, 235, 8.0 * canopyScale, 13.0 * canopyScale, withBridges, rand, 500
        );

        // Dedicated Giant Anchor Tree for the Seeker Camp Observation Lodge (lower forest, y ~ 238,
        // overlooking the lower basin floor and the central entrance into Layer 3 The Great Fault)
        double campAngle = 0.65;
        double campThroatR = AbyssShape.layer2CaveThroatRadius(Math.cos(campAngle) * 100, Math.sin(campAngle) * 100);
        double campR = campThroatR + 22.0 * radiusScale;
        double campTopX = Math.cos(campAngle) * campR;
        double campTopZ = Math.sin(campAngle) * campR;
        int campTopY = AbyssShape.layer2CaveCeilingUndersideY(campTopX, campTopZ) + 5;
        int campCupY = 238;
        double campCupX = campTopX * 0.94;
        double campCupZ = campTopZ * 0.94;
        InvertedTree campTree = new InvertedTree(
                999,
                campTopX, campTopY, campTopZ,
                campCupX, campCupY, campCupZ,
                3.2 * canopyScale, 14.5 * canopyScale, 10.5 * canopyScale, 10,
                1.8, -1.5, -1.2, 1.4,
                true, true
        );
        mainTrees.add(campTree);
        trees.addAll(mainTrees);

        SeekerCampPlatform seekerCamp = new SeekerCampPlatform(campTree, baseRadius);

        // ------------------------------------------------------------------
        // 3. Build Walkable Zig-Zag Bridge Network & Tension Cables (Image 1)
        // ------------------------------------------------------------------
        if (withBridges) {
            buildBridgeNetwork(mainTrees, seekerCamp, baseRadius, topY, bridges, cables, rand);
        }

        return new ForestLayout(baseRadius, layer2Widen, requestedTrees, withBridges,
                arches, trees, bridges, cables, seekerCamp);
    }

    private static List<InvertedTree> placeTreesUnderCaveCeiling(
            List<CeilingArch> tierArches, int count, double baseRadius, int topY,
            int minLen, int maxLen, double minCupR, double maxCupR,
            boolean withRimWalkways, Random rand, int idBase) {
        List<InvertedTree> placed = new ArrayList<>();
        int attempts = 0;
        while (placed.size() < count && attempts < count * 24) {
            attempts++;
            double topX;
            double topZ;
            CeilingArch hostArch = null;
            double[] archPt = null;

            if (attempts % 3 == 0 && !tierArches.isEmpty()) {
                // 1/3 of trees grow directly from the colossal ceiling root-arches
                hostArch = tierArches.get(attempts % tierArches.size());
                double t = 0.14 + 0.72 * rand.nextDouble();
                archPt = hostArch.pointAt(t);
                topX = archPt[0] + (rand.nextDouble() - 0.5) * 6.0;
                topZ = archPt[2] + (rand.nextDouble() - 0.5) * 6.0;
            } else {
                // 2/3 of trees grow directly downward out of the 120-block-wide solid stone cave ceiling!
                double angle = rand.nextDouble() * Math.PI * 2.0;
                double ux = Math.cos(angle);
                double uz = Math.sin(angle);
                double throatR = AbyssShape.layer2CaveThroatRadius(ux * 100, uz * 100);
                double outerWallR = AbyssShape.wallRadius(ux * 100, uz * 100, AbyssShape.LAYER_2_TOP_DEPTH + 540);
                double minR = throatR + 6.0;
                double maxR = outerWallR - 18.0;
                if (maxR <= minR + 8.0) {
                    continue;
                }
                double r = minR + rand.nextDouble() * (maxR - minR);
                topX = ux * r;
                topZ = uz * r;
            }

            // Embed the tree root top 4 blocks inside the solid stone cave ceiling (or root arch)
            int ceilingY = AbyssShape.layer2CaveCeilingUndersideY(topX, topZ);
            int treeTopY = ceilingY + 4;
            if (archPt != null) {
                treeTopY = Math.max(treeTopY, (int) Math.round(archPt[1]) + 2);
            }

            double cupX = topX + (rand.nextDouble() - 0.5) * 6.0;
            double cupZ = topZ + (rand.nextDouble() - 0.5) * 6.0;
            double rCup = Math.sqrt(cupX * cupX + cupZ * cupZ);

            // Distribute tree trunk lengths across staggered tiers from y ~ 455 down to y ~ 230
            double tierFrac = (placed.size() / (double) Math.max(1, count));
            int targetLen = (int) Math.round(Mth.lerp(tierFrac, minLen + 10, maxLen - 15))
                    + rand.nextInt(32) - 16;
            int estLength = Mth.clamp(targetLen, minLen, maxLen);
            int cupY = Mth.clamp(treeTopY - estLength, 220, ceilingY - 36);

            int cupDepthGlobal = AbyssShape.LAYER_2_TOP_DEPTH + (topY - cupY);
            double wallR = AbyssShape.wallRadius(cupX, cupZ, cupDepthGlobal)
                    - AbyssShape.ledgeReach(cupX, cupZ, cupDepthGlobal);
            double throatR = AbyssShape.layer2CaveThroatRadius(cupX, cupZ);

            double cupR = minCupR + rand.nextDouble() * (maxCupR - minCupR);
            // Keep trees under the solid cave ceiling roof (r >= throatR + 3) and inside the outer cliff walls
            if (rCup < throatR + 3.0 || rCup > wallR - cupR - 4.0) {
                continue;
            }

            // Avoid overlapping another tree's canopy cup or trunk
            boolean overlaps = false;
            for (InvertedTree other : placed) {
                double dx = cupX - other.cupX;
                double dz = cupZ - other.cupZ;
                double minDist = cupR + other.cupR + 3.0;
                if (dx * dx + dz * dz < minDist * minDist && Math.abs(cupY - other.cupY) < 22) {
                    overlaps = true;
                    break;
                }
                if (dx * dx + dz * dz < 11.5 * 11.5) {
                    overlaps = true;
                    break;
                }
            }
            if (overlaps) {
                continue;
            }

            double trunkR = 1.50 + (cupR - minCupR) / Math.max(1.0, maxCupR - minCupR) * 1.15;
            double cupDepth = cupR * (0.72 + 0.14 * rand.nextDouble());
            int petals = 8 + rand.nextInt(5);
            double swayAx = (rand.nextDouble() - 0.5) * 4.5;
            double swayAz = (rand.nextDouble() - 0.5) * 4.5;
            double swayBx = (rand.nextDouble() - 0.5) * 2.4;
            double swayBz = (rand.nextDouble() - 0.5) * 2.4;

            InvertedTree tree = new InvertedTree(
                    idBase + placed.size(),
                    topX, treeTopY, topZ,
                    cupX, cupY, cupZ,
                    trunkR, cupR, cupDepth, petals,
                    swayAx, swayAz, swayBx, swayBz,
                    withRimWalkways, false
            );
            placed.add(tree);

            if (hostArch != null && archPt != null) {
                hostArch.addSpur(archPt[0], archPt[1], archPt[2], topX, treeTopY, topZ, trunkR * 1.35);
            }
        }
        return placed;
    }

    /**
     * Connects trees in a tier with walkable descending zig-zag wooden plank bridges, cliffside entry
     * landings, and diagonal tension cables modeled after Image 1.
     */
    private static void buildBridgeNetwork(
            List<InvertedTree> tierTrees, SeekerCampPlatform camp, double baseRadius, int topY,
            List<BridgeSegment> bridges, List<TensionCable> cables, Random rand) {
        if (tierTrees.size() < 2) {
            return;
        }
        double radiusScale = Math.max(0.85, baseRadius / 100.0);
        double reachMult = Math.min(3.2, radiusScale);
        double maxBridgeSpan = 78.0 * reachMult;
        double secondBridgeLimit = 54.0 * reachMult;
        double maxCliffSpan = 58.0 * reachMult;

        List<InvertedTree> sorted = new ArrayList<>(tierTrees);
        sorted.sort(Comparator.comparingInt((InvertedTree t) -> t.cupY).reversed());

        // Connect each tree to 1..2 nearby lower trees whose slope is walkable
        for (int i = 0; i < sorted.size(); i++) {
            InvertedTree a = sorted.get(i);
            InvertedTree best1 = null;
            InvertedTree best2 = null;
            double score1 = Double.MAX_VALUE;
            double score2 = Double.MAX_VALUE;

            for (int j = i + 1; j < sorted.size(); j++) {
                InvertedTree b = sorted.get(j);
                int dy = a.cupY - b.cupY;
                if (dy < 2 || dy > 40) {
                    continue;
                }
                double dx = b.cupX - a.cupX;
                double dz = b.cupZ - a.cupZ;
                double centerDist = Math.sqrt(dx * dx + dz * dz);
                double gapDist = Math.max(6.0, centerDist - a.cupR * 0.78 - b.cupR * 0.78);
                if (centerDist > maxBridgeSpan || dy / (gapDist + 8.0) > 0.46) {
                    continue;
                }
                double score = centerDist + Math.abs(dy - 14) * 1.4;
                if (score < score1) {
                    score2 = score1;
                    best2 = best1;
                    score1 = score;
                    best1 = b;
                } else if (score < score2 && j % 3 == 0) {
                    score2 = score;
                    best2 = b;
                }
            }

            if (best1 != null) {
                addZigZagBridgeBetweenTrees(a, best1, camp, bridges, cables, rand);
            }
            if (best2 != null && score2 < secondBridgeLimit) {
                addZigZagBridgeBetweenTrees(a, best2, camp, bridges, cables, rand);
            }

            // Add up to 2 vertical suspension chains from the canopy rim (only placed if a solid
            // branch, arch, or upper canopy exists directly above that exact (x, z) column).
            for (int k = 0; k < 2; k++) {
                double ang = a.id * 1.7 + k * Math.PI + 0.4;
                int rx = (int) Math.round(a.cupX + Math.cos(ang) * (a.cupR * 0.84));
                int rz = (int) Math.round(a.cupZ + Math.sin(ang) * (a.cupR * 0.84));
                cables.add(new TensionCable(rx, a.cupY + 2, rz));
            }
        }

        // Connect up to 4 outer trees directly to the Layer 2 cliff wall ledges
        int cliffLinks = 0;
        for (int idx = 0; idx < sorted.size() && cliffLinks < 4; idx += Math.max(1, sorted.size() / 4)) {
            InvertedTree tree = sorted.get(idx);
            double ang = Math.atan2(tree.cupZ, tree.cupX);
            int y = tree.cupY + 1;
            int depth = AbyssShape.LAYER_2_TOP_DEPTH + (topY - y);
            double wx = Math.cos(ang) * 100.0;
            double wz = Math.sin(ang) * 100.0;
            double cliffR = AbyssShape.wallRadius(wx, wz, depth) - AbyssShape.ledgeReach(wx, wz, depth);
            double treeR = Math.sqrt(tree.cupX * tree.cupX + tree.cupZ * tree.cupZ);
            double span = cliffR - (treeR + tree.cupR * 0.80);
            if (span > 8.0 && span < maxCliffSpan) {
                double sx = tree.cupX + Math.cos(ang) * (tree.cupR * 0.80);
                double sz = tree.cupZ + Math.sin(ang) * (tree.cupR * 0.80);
                double ex = Math.cos(ang) * (cliffR + 3.0);
                double ez = Math.sin(ang) * (cliffR + 3.0);
                int ey = y + Math.min(12, (int) Math.round(span * 0.22));
                addZigZagBridgePoints(sx, y, sz, ex, ey, ez, tree.topY, true, bridges, cables, rand);
                cliffLinks++;
            }
        }
    }

    private static void addZigZagBridgeBetweenTrees(
            InvertedTree upper, InvertedTree lower, SeekerCampPlatform camp,
            List<BridgeSegment> bridges, List<TensionCable> cables, Random rand) {
        double dx = lower.cupX - upper.cupX;
        double dz = lower.cupZ - upper.cupZ;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 1.0) {
            return;
        }
        double ux = dx / dist;
        double uz = dz / dist;

        double startR = upper.cupR * 0.80;
        double endR = lower.isCampTree ? (lower.cupR * 0.72) : (lower.cupR * 0.80);
        double sx = upper.cupX + ux * startR;
        double sz = upper.cupZ + uz * startR;
        int sy = upper.cupY + 1;

        double ex = lower.cupX - ux * endR;
        double ez = lower.cupZ - uz * endR;
        // If connecting to the Seeker Camp tree, land directly on the roof/upper deck level (like Image 1!)
        int ey = (lower.isCampTree && camp != null) ? camp.roofLandingY() : (lower.cupY + 1);

        addZigZagBridgePoints(sx, sy, sz, ex, ey, ez, Math.max(upper.topY, lower.topY),
                false, bridges, cables, rand);
    }

    private static void addZigZagBridgePoints(
            double sx, int sy, double sz, double ex, int ey, double ez,
            int ceilingY, boolean carveCliffLanding,
            List<BridgeSegment> bridges, List<TensionCable> cables, Random rand) {
        double dx = ex - sx;
        double dz = ez - sz;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 6.0) {
            bridges.add(new BridgeSegment(sx, sy, sz, ex, ey, ez, carveCliffLanding));
            return;
        }
        // Perpendicular unit vector for the iconic zig-zag elbow bend seen in Image 1
        double px = -dz / len;
        double pz = dx / len;
        double side = rand.nextBoolean() ? 1.0 : -1.0;
        double offset = Math.min(11.0, Math.max(4.0, len * 0.24)) * side;

        double mx = (sx + ex) * 0.5 + px * offset;
        double mz = (sz + ez) * 0.5 + pz * offset;
        int my = (int) Math.round((sy + ey) * 0.5);

        bridges.add(new BridgeSegment(sx, sy, sz, mx, my, mz, false));
        bridges.add(new BridgeSegment(mx, my, mz, ex, ey, ez, carveCliffLanding));

        // Vertical suspension chains at the elbow curb (only placed if a solid block exists directly overhead)
        int c1x = (int) Math.round(mx + px * 2.0);
        int c1z = (int) Math.round(mz + pz * 2.0);
        int c2x = (int) Math.round(mx - px * 2.0);
        int c2z = (int) Math.round(mz - pz * 2.0);
        cables.add(new TensionCable(c1x, my + 2, c1z));
        cables.add(new TensionCable(c2x, my + 2, c2z));
    }

    // ========================================================================
    // Scene Graph Container
    // ========================================================================

    private static final class ForestLayout {
        final double baseRadius;
        final double layer2Widen;
        final int treeCount;
        final boolean withBridges;
        final List<CeilingArch> arches;
        final List<InvertedTree> trees;
        final List<BridgeSegment> bridges;
        final List<TensionCable> cables;
        final SeekerCampPlatform seekerCamp;

        ForestLayout(double baseRadius, double layer2Widen, int treeCount, boolean withBridges,
                     List<CeilingArch> arches, List<InvertedTree> trees,
                     List<BridgeSegment> bridges, List<TensionCable> cables,
                     SeekerCampPlatform seekerCamp) {
            this.baseRadius = baseRadius;
            this.layer2Widen = layer2Widen;
            this.treeCount = treeCount;
            this.withBridges = withBridges;
            this.arches = arches;
            this.trees = trees;
            this.bridges = bridges;
            this.cables = cables;
            this.seekerCamp = seekerCamp;
        }

        boolean matches(double r, double w, int count, boolean b) {
            return Double.compare(baseRadius, r) == 0
                    && Double.compare(layer2Widen, w) == 0
                    && treeCount == count
                    && withBridges == b;
        }
    }

    // ========================================================================
    // 1. Ceiling Mega-Branch & Rock Overhang Buttress (Image 1 top & Image 2)
    // ========================================================================

    private static final class CeilingArch {
        private static final int STEPS = 18;
        final double x0, y0, z0;
        final double xm, ym, zm;
        final double x1, y1, z1;
        final double endRadius;
        final double midRadius;
        final boolean withRockShelf;
        final List<double[]> capsules = new ArrayList<>();
        int minX, maxX, minY, maxY, minZ, maxZ;

        CeilingArch(double x0, double y0, double z0,
                    double xm, double ym, double zm,
                    double x1, double y1, double z1,
                    double endRadius, double midRadius, boolean withRockShelf) {
            this.x0 = x0;
            this.y0 = y0;
            this.z0 = z0;
            this.xm = xm;
            this.ym = ym;
            this.zm = zm;
            this.x1 = x1;
            this.y1 = y1;
            this.z1 = z1;
            this.endRadius = endRadius;
            this.midRadius = midRadius;
            this.withRockShelf = withRockShelf;

            this.minX = Integer.MAX_VALUE;
            this.maxX = Integer.MIN_VALUE;
            this.minY = Integer.MAX_VALUE;
            this.maxY = Integer.MIN_VALUE;
            this.minZ = Integer.MAX_VALUE;
            this.maxZ = Integer.MIN_VALUE;

            double[] prev = pointAt(0.0);
            double prevR = radiusAt(0.0);
            for (int i = 1; i <= STEPS; i++) {
                double t = i / (double) STEPS;
                double[] cur = pointAt(t);
                double curR = radiusAt(t);
                addCapsule(prev[0], prev[1], prev[2], prevR, cur[0], cur[1], cur[2], curR);
                prev = cur;
                prevR = curR;
            }
        }

        void addSpur(double ax, double ay, double az, double bx, double by, double bz, double r) {
            addCapsule(ax, ay, az, r, bx, by, bz, r * 0.9);
        }

        private void addCapsule(double ax, double ay, double az, double ra,
                                double bx, double by, double bz, double rb) {
            capsules.add(new double[]{ax, ay, az, ra, bx, by, bz, rb});
            int pad = (int) Math.ceil(Math.max(ra, rb)) + 4;
            minX = Math.min(minX, (int) Math.floor(Math.min(ax, bx)) - pad);
            maxX = Math.max(maxX, (int) Math.ceil(Math.max(ax, bx)) + pad);
            minY = Math.min(minY, (int) Math.floor(Math.min(ay, by)) - pad - 6);
            maxY = Math.max(maxY, (int) Math.ceil(Math.max(ay, by)) + pad + 4);
            minZ = Math.min(minZ, (int) Math.floor(Math.min(az, bz)) - pad);
            maxZ = Math.max(maxZ, (int) Math.ceil(Math.max(az, bz)) + pad);
        }

        double[] pointAt(double t) {
            double u = 1.0 - t;
            // Quadratic Bezier curve across the chasm
            double x = u * u * x0 + 2.0 * u * t * xm + t * t * x1;
            double y = u * u * y0 + 2.0 * u * t * ym + t * t * y1 + Math.sin(t * Math.PI * 3.0) * 2.2;
            double z = u * u * z0 + 2.0 * u * t * zm + t * t * z1;
            return new double[]{x, y, z};
        }

        private double radiusAt(double t) {
            double edgeFactor = Math.abs(2.0 * t - 1.0); // 1 at cliff walls, 0 at center of arch
            return Mth.lerp(edgeFactor * edgeFactor, midRadius, endRadius);
        }

        boolean intersectsXZ(int cMinX, int cMaxX, int cMinZ, int cMaxZ) {
            return cMaxX >= minX && cMinX <= maxX && cMaxZ >= minZ && cMinZ <= maxZ;
        }

        void renderInChunk(ChunkAccess chunk, int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                           Heightmap oceanFloor, Heightmap worldSurface) {
            int xStart = Math.max(cMinX, minX);
            int xEnd = Math.min(cMaxX, maxX);
            int zStart = Math.max(cMinZ, minZ);
            int zEnd = Math.min(cMaxZ, maxZ);

            for (int x = xStart; x <= xEnd; x++) {
                for (int z = zStart; z <= zEnd; z++) {
                    // Find closest capsule segment in XZ first
                    for (int idx = 0; idx < capsules.size(); idx++) {
                        double[] cap = capsules.get(idx);
                        double maxR = Math.max(cap[3], cap[7]) + 2.0;
                        if (x < Math.min(cap[0], cap[4]) - maxR || x > Math.max(cap[0], cap[4]) + maxR
                                || z < Math.min(cap[2], cap[6]) - maxR || z > Math.max(cap[2], cap[6]) + maxR) {
                            continue;
                        }
                        int yLo = Math.max(chunk.getMinBuildHeight() + 2,
                                (int) Math.floor(Math.min(cap[1], cap[5]) - maxR - 4));
                        int yHi = Math.min(chunk.getMaxBuildHeight() - 2,
                                (int) Math.ceil(Math.max(cap[1], cap[5]) + maxR + 2));

                        for (int y = yLo; y <= yHi; y++) {
                            double[] proj = projectPointToSegment(x, y, z,
                                    cap[0], cap[1], cap[2], cap[4], cap[5], cap[6]);
                            double distSq = proj[0];
                            double s = proj[1];
                            double r = Mth.lerp(s, cap[3], cap[7]);
                            double bark = BARK_NOISE.noise(x * 0.16, y * 0.16, z * 0.16) * 0.65;
                            double effR = r + bark;
                            if (distSq <= effR * effR) {
                                boolean nearCliffRoot = (idx <= 2 || idx >= STEPS - 2) && withRockShelf;
                                double cy = Mth.lerp(s, cap[1], cap[5]);
                                BlockState block;
                                if (y >= cy + effR - 1.1) {
                                    block = MOSS_BLOCK;
                                } else if (nearCliffRoot && distSq < (effR * 0.72) * (effR * 0.72)) {
                                    block = DEEPSLATE;
                                } else {
                                    block = pickBarkState(x, y, z);
                                }
                                setBlockInChunk(chunk, x, y, z, block, oceanFloor, worldSurface);

                                // Occasional hanging stalactite / root clusters beneath the arch (Image 1 top)
                                if (y <= cy - effR + 1.1 && AbyssShape.columnJitter(x, z, 7) == 0) {
                                    int hangLen = 2 + AbyssShape.columnJitter(x * 3, z * 5, 5);
                                    for (int hy = 1; hy <= hangLen; hy++) {
                                        if (getBlockInChunk(chunk, x, y - hy, z).isAir()) {
                                            BlockState hState = (hy == hangLen)
                                                    ? HANGING_ROOTS
                                                    : (nearCliffRoot ? DEEPSLATE : DARK_OAK_WOOD);
                                            setBlockInChunk(chunk, x, y - hy, z, hState, oceanFloor, worldSurface);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ========================================================================
    // 2. Inverted Tree with Chalice/Bowl Leaf Canopy (Image 1 & Image 2)
    // ========================================================================

    private static final class InvertedTree {
        final int id;
        final double topX;
        final int topY;
        final double topZ;
        final double cupX;
        final int cupY;
        final double cupZ;
        final double trunkR;
        final double cupR;
        final double cupDepth;
        final int petals;
        final double swayAx, swayAz, swayBx, swayBz;
        final boolean hasRimWalkway;
        final boolean isCampTree;
        final int minX, maxX, minY, maxY, minZ, maxZ;

        InvertedTree(int id, double topX, int topY, double topZ,
                     double cupX, int cupY, double cupZ,
                     double trunkR, double cupR, double cupDepth, int petals,
                     double swayAx, double swayAz, double swayBx, double swayBz,
                     boolean hasRimWalkway, boolean isCampTree) {
            this.id = id;
            this.topX = topX;
            this.topY = topY;
            this.topZ = topZ;
            this.cupX = cupX;
            this.cupY = cupY;
            this.cupZ = cupZ;
            this.trunkR = trunkR;
            this.cupR = cupR;
            this.cupDepth = cupDepth;
            this.petals = petals;
            this.swayAx = swayAx;
            this.swayAz = swayAz;
            this.swayBx = swayBx;
            this.swayBz = swayBz;
            this.hasRimWalkway = hasRimWalkway;
            this.isCampTree = isCampTree;

            int pad = (int) Math.ceil(cupR) + 7;
            this.minX = (int) Math.floor(Math.min(topX, cupX)) - pad;
            this.maxX = (int) Math.ceil(Math.max(topX, cupX)) + pad;
            this.minZ = (int) Math.floor(Math.min(topZ, cupZ)) - pad;
            this.maxZ = (int) Math.ceil(Math.max(topZ, cupZ)) + pad;
            this.minY = cupY - (int) Math.ceil(cupDepth) - 6;
            this.maxY = topY + 6;
        }

        boolean intersectsXZ(int cMinX, int cMaxX, int cMinZ, int cMaxZ) {
            return cMaxX >= minX && cMinX <= maxX && cMaxZ >= minZ && cMinZ <= maxZ;
        }

        /** Horizontal trunk center (x, z) at height {@code y}. */
        double[] trunkCenterAt(int y) {
            double span = Math.max(1.0, topY - cupY);
            double t = Mth.clamp((topY - y) / span, 0.0, 1.0);
            double cx = Mth.lerp(t, topX, cupX)
                    + swayAx * Math.sin(Math.PI * t)
                    + swayBx * Math.sin(2.0 * Math.PI * t);
            double cz = Mth.lerp(t, topZ, cupZ)
                    + swayAz * Math.sin(Math.PI * t)
                    + swayBz * Math.sin(2.0 * Math.PI * t);
            return new double[]{cx, cz};
        }

        void renderInChunk(ChunkAccess chunk, int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                           Heightmap oceanFloor, Heightmap worldSurface) {
            int xStart = Math.max(cMinX, minX);
            int xEnd = Math.min(cMaxX, maxX);
            int zStart = Math.max(cMinZ, minZ);
            int zEnd = Math.min(cMaxZ, maxZ);

            // --------------------------------------------------------------
            // Pass A: Gnarled Hanging Trunk (from topY + 3 down to cupY - 4)
            // --------------------------------------------------------------
            int trunkTop = Math.min(chunk.getMaxBuildHeight() - 2, topY + 3);
            int trunkBot = Math.max(chunk.getMinBuildHeight() + 2, cupY - 4);
            double span = Math.max(1.0, topY - cupY);

            for (int y = trunkTop; y >= trunkBot; y--) {
                double t = Mth.clamp((topY - y) / span, 0.0, 1.0);
                double[] tc = trunkCenterAt(y);
                double tcx = tc[0];
                double tcz = tc[1];

                // Flare at the top ceiling root grip (t < 0.16) and at the bottom canopy bowl entry (t > 0.86)
                double flare = 1.0;
                if (t < 0.16) {
                    double u = (0.16 - t) / 0.16;
                    flare += 1.25 * u * u;
                } else if (t > 0.86) {
                    double u = (t - 0.86) / 0.14;
                    flare += 0.65 * u * u;
                }
                double baseRAtY = trunkR * flare;
                int bound = (int) Math.ceil(baseRAtY + 2.5);

                int bx0 = Math.max(xStart, (int) Math.floor(tcx) - bound);
                int bx1 = Math.min(xEnd, (int) Math.ceil(tcx) + bound);
                int bz0 = Math.max(zStart, (int) Math.floor(tcz) - bound);
                int bz1 = Math.min(zEnd, (int) Math.ceil(tcz) + bound);

                for (int x = bx0; x <= bx1; x++) {
                    for (int z = bz0; z <= bz1; z++) {
                        double dx = x + 0.5 - tcx;
                        double dz = z + 0.5 - tcz;
                        double dist = Math.sqrt(dx * dx + dz * dz);
                        double angle = Math.atan2(dz, dx);
                        // Vertical bark flutes & root ribs
                        double flute = 0.28 * Math.cos(angle * 5.0 + id + y * 0.06)
                                + 0.22 * BARK_NOISE.noise(x * 0.25, y * 0.10, z * 0.25);
                        if (t < 0.16) {
                            flute += 0.55 * Math.max(0.0, Math.cos(angle * 4.0 + id));
                        }
                        if (dist <= baseRAtY + flute) {
                            setBlockInChunk(chunk, x, y, z, pickBarkState(x, y, z), oceanFloor, worldSurface);
                        }
                    }
                }
            }

            // --------------------------------------------------------------
            // Pass B: Inverted Cup / Bowl Leaf Canopy + Walkable Nest Interior
            // --------------------------------------------------------------
            int cupMinY = Math.max(chunk.getMinBuildHeight() + 2, cupY - (int) Math.ceil(cupDepth) - 5);
            int cupMaxY = Math.min(chunk.getMaxBuildHeight() - 2, cupY + 7);

            for (int x = xStart; x <= xEnd; x++) {
                for (int z = zStart; z <= zEnd; z++) {
                    double dx = x + 0.5 - cupX;
                    double dz = z + 0.5 - cupZ;
                    double r = Math.sqrt(dx * dx + dz * dz);
                    if (r > cupR * 1.16) {
                        continue;
                    }
                    double angle = Math.atan2(dz, dx);
                    double petalWave = Math.cos(angle * petals + id * 1.1);
                    double noise = FOLIAGE_NOISE.noise(x * 0.15, cupY * 0.15, z * 0.15);

                    // Outer boundary of the chalice cup (fluted vertical lobes around the rim)
                    double maxRAtAngle = cupR * (0.94 + 0.08 * petalWave + 0.05 * noise);
                    if (r > maxRAtAngle) {
                        continue;
                    }

                    double u = r / maxRAtAngle; // 0 at trunk center .. 1 at outer petal rim

                    // 1. Conical/bowl underside yBottom(r, angle) with central & secondary pointed drip-tips (Image 1 & 2)
                    double bowlProfile = Math.pow(u, 1.55);
                    double yBotD = cupY - cupDepth * (1.0 - bowlProfile) + 0.8 * noise;
                    // Central pointed tip at the very bottom of the inverted canopy
                    if (u < 0.16) {
                        yBotD -= (1.0 - u / 0.16) * 2.8;
                    }
                    // 3..4 secondary small drip-tips around u ~ 0.42 (visible on the undersides in Image 2)
                    double tipRing = Math.max(0.0, 1.0 - Math.abs(u - 0.44) / 0.13);
                    double tipAngle = Math.max(0.0, Math.cos(angle * 4.0 + id * 2.3));
                    yBotD -= 2.2 * tipRing * Math.pow(tipAngle, 3.0);

                    int yBottom = (int) Math.floor(yBotD);

                    // 2. Concave hollow interior & scalloped outer petal rim yTop(r, angle)
                    double yTopD;
                    if (u < 0.72) {
                        // Walkable concave bowl floor inside the canopy cup
                        double v = u / 0.72;
                        yTopD = (cupY - 2.2) + 2.4 * (v * v);
                    } else {
                        // Scalloped vertical leaf petals rising around the outer rim of the cup
                        double rimT = (u - 0.72) / 0.28;
                        double petalCrest = Math.sin(rimT * Math.PI) * (2.6 + 1.5 * Math.max(-0.3, petalWave));
                        yTopD = cupY + 0.2 + petalCrest;
                    }
                    int yTop = (int) Math.round(yTopD);

                    // Radial wooden root ribs inside the cup and rising up the inner petal wall (Image 1 bottom-left)
                    boolean isWoodenRib = Math.cos(angle * petals + id * 1.1) > 0.72;

                    for (int y = Math.max(cupMinY, yBottom); y <= Math.min(cupMaxY, yTop); y++) {
                        // Don't overwrite the solid central trunk
                        if (r <= trunkR * 1.05 && y >= cupY - 2) {
                            continue;
                        }
                        BlockState state;
                        if (y == yTop && u < 0.72) {
                            // Walkable floor inside the hollow leaf cup
                            state = isWoodenRib ? DARK_OAK_WOOD : MOSS_BLOCK;
                        } else if (y == yTop - 1 && u < 0.70) {
                            state = isWoodenRib ? DARK_OAK_WOOD : ROOTED_DIRT;
                        } else if (u >= 0.68 && u <= 0.88 && y >= cupY - 1 && isWoodenRib) {
                            // Dark wooden ribs curving up the inner rim of the open cup (Image 1)
                            state = DARK_OAK_WOOD;
                        } else if (y <= yBottom + 1 || y >= yTop - 1 || u > 0.82) {
                            state = pickLeafState(x, y, z, u > 0.78);
                        } else {
                            // Dense inner core of the leaf bowl
                            state = (AbyssShape.columnJitter(x + y, z - y, 5) == 0)
                                    ? MOSS_BLOCK
                                    : pickLeafState(x, y, z, false);
                        }
                        setBlockInChunk(chunk, x, y, z, state, oceanFloor, worldSurface);
                    }

                    // Soft ambient light & spore blossoms inside the walkable bowl and under the cup
                    if (u > 0.28 && u < 0.65 && Math.floorMod(x, 4) == 0 && Math.floorMod(z, 4) == 0) {
                        if (getBlockInChunk(chunk, x, yTop + 2, z).isAir()) {
                            setBlockInChunk(chunk, x, yTop + 2, z, DIM_CANOPY_LIGHT, oceanFloor, worldSurface);
                        }
                    }
                    if (yBottom - 1 > chunk.getMinBuildHeight() + 2 && AbyssShape.columnJitter(x * 7, z * 11, 18) == 0) {
                        if (getBlockInChunk(chunk, x, yBottom - 1, z).isAir()) {
                            BlockState underDeco = (AbyssShape.columnJitter(x, z, 4) == 0)
                                    ? SPORE_BLOSSOM : HANGING_ROOTS;
                            setBlockInChunk(chunk, x, yBottom - 1, z, underDeco, oceanFloor, worldSurface);
                        }
                    }

                    // 3. Perimeter Wooden Rim Walkway wrapping around connected cups (Image 1)
                    if (hasRimWalkway && !isCampTree) {
                        double walkInner = cupR * 0.68;
                        double walkOuter = cupR * 0.88;
                        int walkY = cupY + 1;
                        if (r >= walkInner && r <= walkOuter) {
                            setBlockInChunk(chunk, x, walkY - 1, z, DARK_OAK_WOOD, oceanFloor, worldSurface);
                            setBlockInChunk(chunk, x, walkY, z, SPRUCE_PLANKS, oceanFloor, worldSurface);
                            // Clear 4 blocks of headroom above the circular rim walkway
                            for (int cy = walkY + 1; cy <= walkY + 4; cy++) {
                                BlockState above = getBlockInChunk(chunk, x, cy, z);
                                if (!above.isAir() && !above.is(Blocks.DARK_OAK_WOOD)) {
                                    setBlockInChunk(chunk, x, cy, z, AIR, oceanFloor, worldSurface);
                                }
                            }
                            // Outer guardrail fence around the rim walkway (at most 1 single lantern per tree cup)
                            if (r >= walkOuter - 0.85) {
                                setBlockInChunk(chunk, x, walkY + 1, z, DARK_OAK_FENCE, oceanFloor, worldSurface);
                                int singleLampX = (int) Math.round(cupX + (walkOuter - 0.4));
                                int singleLampZ = (int) Math.round(cupZ);
                                if (id % 2 == 0 && x == singleLampX && z == singleLampZ) {
                                    setBlockInChunk(chunk, x, walkY + 2, z, LANTERN_STANDING, oceanFloor, worldSurface);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ========================================================================
    // 3. Seeker Camp Observation Platform & Gabled Hall (Image 1 bottom-right)
    // ========================================================================

    private static final class SeekerCampPlatform {
        final double cx;
        final int baseY;
        final double cz;
        final double deckRadius;
        final int hallHalfLen = 8;
        final int hallHalfWid = 5;
        final int roofHeight = 6;
        final int minX, maxX, minY, maxY, minZ, maxZ;

        SeekerCampPlatform(InvertedTree anchorTree, double abyssBaseRadius) {
            this.cx = anchorTree.cupX;
            this.baseY = anchorTree.cupY + 1;
            this.cz = anchorTree.cupZ;
            this.deckRadius = anchorTree.cupR * 0.92;

            int pad = (int) Math.ceil(deckRadius) + 6;
            this.minX = (int) Math.floor(cx) - pad;
            this.maxX = (int) Math.ceil(cx) + pad;
            this.minZ = (int) Math.floor(cz) - pad;
            this.maxZ = (int) Math.ceil(cz) + pad;
            this.minY = baseY - 6;
            this.maxY = baseY + roofHeight + 8;
        }

        int roofLandingY() {
            return baseY + roofHeight + 1;
        }

        boolean intersectsXZ(int cMinX, int cMaxX, int cMinZ, int cMaxZ) {
            return cMaxX >= minX && cMinX <= maxX && cMaxZ >= minZ && cMinZ <= maxZ;
        }

        void renderInChunk(ChunkAccess chunk, int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                           Heightmap oceanFloor, Heightmap worldSurface) {
            int xStart = Math.max(cMinX, minX);
            int xEnd = Math.min(cMaxX, maxX);
            int zStart = Math.max(cMinZ, minZ);
            int zEnd = Math.min(cMaxZ, maxZ);

            int icx = (int) Math.round(cx);
            int icz = (int) Math.round(cz);

            for (int x = xStart; x <= xEnd; x++) {
                for (int z = zStart; z <= zEnd; z++) {
                    double dx = x - icx;
                    double dz = z - icz;
                    double r = Math.sqrt(dx * dx + dz * dz);

                    // 1. Main circular/octagonal observation deck atop the giant inverted tree cup
                    if (r <= deckRadius) {
                        boolean rim = r >= deckRadius - 1.2;
                        setBlockInChunk(chunk, x, baseY - 1, z, DARK_OAK_WOOD, oceanFloor, worldSurface);
                        setBlockInChunk(chunk, x, baseY, z, rim ? DARK_OAK_PLANKS : SPRUCE_PLANKS, oceanFloor, worldSurface);

                        // Clear foliage above the main deck
                        for (int y = baseY + 1; y <= baseY + roofHeight + 5; y++) {
                            BlockState cur = getBlockInChunk(chunk, x, y, z);
                            if (cur.is(Blocks.OAK_LEAVES) || cur.is(Blocks.DARK_OAK_LEAVES)
                                    || cur.is(Blocks.AZALEA_LEAVES) || cur.is(Blocks.FLOWERING_AZALEA_LEAVES)
                                    || cur.is(Blocks.MANGROVE_LEAVES)) {
                                setBlockInChunk(chunk, x, y, z, AIR, oceanFloor, worldSurface);
                            }
                        }

                        // Outer deck railing (only 4 cardinal lanterns on the entire perimeter)
                        if (rim) {
                            setBlockInChunk(chunk, x, baseY + 1, z, DARK_OAK_FENCE, oceanFloor, worldSurface);
                            boolean isCardinalPost = (x == icx && Math.abs(Math.abs(z - icz) - Math.round(deckRadius - 0.5)) == 0)
                                    || (z == icz && Math.abs(Math.abs(x - icx) - Math.round(deckRadius - 0.5)) == 0);
                            if (isCardinalPost) {
                                setBlockInChunk(chunk, x, baseY + 1, z, DARK_OAK_WOOD, oceanFloor, worldSurface);
                                setBlockInChunk(chunk, x, baseY + 2, z, LANTERN_STANDING, oceanFloor, worldSurface);
                            }
                        }
                    }

                    // 2. Gabled Wooden Observation Hall & Roof Landing (Image 1 bottom-right!)
                    int lx = x - icx;
                    int lz = z - icz;
                    if (Math.abs(lx) <= hallHalfLen && Math.abs(lz) <= hallHalfWid) {
                        boolean endWall = Math.abs(lx) == hallHalfLen;
                        boolean sideWall = Math.abs(lz) == hallHalfWid;
                        boolean doorway = endWall && Math.abs(lz) <= 1;

                        // Gabled plank roof profile (steep sides, flat 3-block top deck where the bridge stairs land)
                        int roofDrop = Math.max(0, Math.abs(lz) - 1);
                        int roofY = baseY + roofHeight - roofDrop;

                        // Heavy triple-log vertical corner buttresses (exact foreground detail in Image 1!)
                        boolean isCornerLog = Math.abs(lz) >= hallHalfWid - 1
                                && (Math.abs(lx) == hallHalfLen || Math.abs(lx) == hallHalfLen - 1);
                        if (isCornerLog) {
                            for (int y = baseY - 3; y <= roofY + 1; y++) {
                                setBlockInChunk(chunk, x, y, z, DARK_OAK_WOOD, oceanFloor, worldSurface);
                            }
                        } else if ((endWall || sideWall) && !doorway) {
                            for (int y = baseY + 1; y < roofY; y++) {
                                boolean window = sideWall && y == baseY + 2 && Math.abs(lx) % 3 == 1;
                                BlockState wallBlock = (Math.abs(lx) % 4 == 0)
                                        ? DARK_OAK_WOOD
                                        : (window ? DARK_OAK_FENCE : SPRUCE_PLANKS);
                                setBlockInChunk(chunk, x, y, z, wallBlock, oceanFloor, worldSurface);
                            }
                        }

                        // Gabled roof planks + upper roof boardwalk where the zig-zag stair bridge lands
                        BlockState roofMat = (Math.abs(lx) % 4 == 0 || Math.abs(lz) == hallHalfWid)
                                ? DARK_OAK_WOOD : SPRUCE_PLANKS;
                        setBlockInChunk(chunk, x, roofY, z, roofMat, oceanFloor, worldSurface);
                        if (Math.abs(lz) <= 1) {
                            setBlockInChunk(chunk, x, roofY + 1, z, SPRUCE_PLANKS, oceanFloor, worldSurface);
                            if (Math.abs(lz) == 1 && Math.abs(lx) <= hallHalfLen - 1) {
                                setBlockInChunk(chunk, x, roofY + 2, z, DARK_OAK_FENCE, oceanFloor, worldSurface);
                            }
                        }

                        // Interior furnishings of the Seeker Camp lodge
                        if (lx == 3 && lz == 0) {
                            setBlockInChunk(chunk, x, baseY + 1, z, CAMPFIRE_LIT, oceanFloor, worldSurface);
                        } else if (lx == -4 && lz == -3) {
                            setBlockInChunk(chunk, x, baseY + 1, z, CRAFTING_TABLE, oceanFloor, worldSurface);
                        } else if (lx == -5 && lz == -3) {
                            setBlockInChunk(chunk, x, baseY + 1, z, CARTOGRAPHY_TABLE, oceanFloor, worldSurface);
                        } else if (Math.abs(lx) == 6 && Math.abs(lz) == 3) {
                            setBlockInChunk(chunk, x, baseY + 1, z, BARREL, oceanFloor, worldSurface);
                        }
                        if (lz == 0 && (lx == -4 || lx == 4)) {
                            setBlockInChunk(chunk, x, roofY - 1, z, LANTERN_HANGING, oceanFloor, worldSurface);
                            setBlockInChunk(chunk, x, baseY + 2, z, SOFT_LIGHT, oceanFloor, worldSurface);
                        }
                    }

                    // 3. Exterior staircase connecting the upper roof landing down to the main deck porch
                    if (lz == hallHalfWid + 1 && lx >= -3 && lx <= 4) {
                        int stepY = baseY + 1 + (lx + 3);
                        int maxStepY = roofLandingY();
                        if (stepY <= maxStepY) {
                            for (int sy = baseY + 1; sy <= stepY; sy++) {
                                setBlockInChunk(chunk, x, sy, z, SPRUCE_PLANKS, oceanFloor, worldSurface);
                            }
                        }
                    }
                }
            }
        }
    }

    // ========================================================================
    // 4. Walkable Zig-Zag Wooden Bridge & Stairway (Image 1)
    // ========================================================================

    private static final class BridgeSegment {
        final double x1, y1, z1;
        final double x2, y2, z2;
        final boolean carveCliffLanding;
        final int minX, maxX, minY, maxY, minZ, maxZ;

        BridgeSegment(double x1, double y1, double z1,
                      double x2, double y2, double z2,
                      boolean carveCliffLanding) {
            this.x1 = x1;
            this.y1 = y1;
            this.z1 = z1;
            this.x2 = x2;
            this.y2 = y2;
            this.z2 = z2;
            this.carveCliffLanding = carveCliffLanding;

            int pad = 6;
            this.minX = (int) Math.floor(Math.min(x1, x2)) - pad;
            this.maxX = (int) Math.ceil(Math.max(x1, x2)) + pad;
            this.minZ = (int) Math.floor(Math.min(z1, z2)) - pad;
            this.maxZ = (int) Math.ceil(Math.max(z1, z2)) + pad;
            this.minY = (int) Math.floor(Math.min(y1, y2)) - 4;
            this.maxY = (int) Math.ceil(Math.max(y1, y2)) + 7;
        }

        boolean intersectsXZ(int cMinX, int cMaxX, int cMinZ, int cMaxZ) {
            return cMaxX >= minX && cMinX <= maxX && cMaxZ >= minZ && cMinZ <= maxZ;
        }

        void renderInChunk(ChunkAccess chunk, int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                           Heightmap oceanFloor, Heightmap worldSurface) {
            int xStart = Math.max(cMinX, minX);
            int xEnd = Math.min(cMaxX, maxX);
            int zStart = Math.max(cMinZ, minZ);
            int zEnd = Math.min(cMaxZ, maxZ);

            double dx = x2 - x1;
            double dz = z2 - z1;
            double lenSq = dx * dx + dz * dz;
            if (lenSq < 1.0E-4) {
                return;
            }
            double len = Math.sqrt(lenSq);

            for (int x = xStart; x <= xEnd; x++) {
                for (int z = zStart; z <= zEnd; z++) {
                    double px = x + 0.5 - x1;
                    double pz = z + 0.5 - z1;
                    double s = Mth.clamp((px * dx + pz * dz) / lenSq, 0.0, 1.0);
                    double closestX = x1 + s * dx;
                    double closestZ = z1 + s * dz;
                    double perpX = (x + 0.5) - closestX;
                    double perpZ = (z + 0.5) - closestZ;
                    double perpDist = Math.sqrt(perpX * perpX + perpZ * perpZ);

                    if (perpDist > 2.45) {
                        continue;
                    }

                    double exactY = Mth.lerp(s, y1, y2);
                    int floorY = Mth.floor(exactY);
                    double fracY = exactY - floorY;
                    double along = s * len;
                    int distAlong = (int) Math.round(along);
                    // Exclude the clamped ends (s < 0.08 or s > 0.92) and use a narrow 0.35-block slice
                    // so support posts never bunch up in a cluster of 4..5 posts on diagonal bridges.
                    boolean isSupportRib = s > 0.08 && s < 0.92
                            && Math.abs(along - Math.round(along / 6.0) * 6.0) < 0.35;

                    if (perpDist <= 1.55) {
                        // Solid sub-deck so diagonal steps never have gaps underneath
                        setBlockInChunk(chunk, x, floorY - 1, z,
                                isSupportRib ? DARK_OAK_WOOD : SPRUCE_PLANKS, oceanFloor, worldSurface);

                        // Walkable half-slab or full-plank tread for smooth walking without jumping
                        BlockState tread = (fracY < 0.5) ? SPRUCE_SLAB_BOTTOM : SPRUCE_PLANKS;
                        setBlockInChunk(chunk, x, floorY, z, tread, oceanFloor, worldSurface);

                        // Clear 4 blocks of headroom above the walkway (including carving into cliff landings)
                        for (int cy = floorY + 1; cy <= floorY + 4; cy++) {
                            BlockState above = getBlockInChunk(chunk, x, cy, z);
                            if (carveCliffLanding && s > 0.72) {
                                setBlockInChunk(chunk, x, cy, z, AIR, oceanFloor, worldSurface);
                            } else if (!above.isAir() && !above.is(Blocks.DARK_OAK_WOOD)) {
                                setBlockInChunk(chunk, x, cy, z, AIR, oceanFloor, worldSurface);
                            }
                        }

                        if (isSupportRib && perpDist < 0.65 && (distAlong % 12 == 0)) {
                            setBlockInChunk(chunk, x, floorY + 2, z, SOFT_LIGHT, oceanFloor, worldSurface);
                        }
                    } else {
                        // Side curb beam & single-height wooden fence guardrail (1.55 < perpDist <= 2.45)
                        setBlockInChunk(chunk, x, floorY - 1, z, DARK_OAK_WOOD, oceanFloor, worldSurface);
                        setBlockInChunk(chunk, x, floorY, z,
                                isSupportRib ? DARK_OAK_WOOD : DARK_OAK_PLANKS, oceanFloor, worldSurface);
                        setBlockInChunk(chunk, x, floorY + 1, z, DARK_OAK_FENCE, oceanFloor, worldSurface);
                    }
                }
            }

            // Place at most ONE single lantern at the exact midpoint curb of longer bridge segments
            if (len >= 16.0) {
                double nx = -dz / len;
                double nz = dx / len;
                int lampX = (int) Math.round((x1 + x2) * 0.5 + nx * 2.0);
                int lampZ = (int) Math.round((z1 + z2) * 0.5 + nz * 2.0);
                int lampFloorY = Mth.floor((y1 + y2) * 0.5);
                if (lampX >= cMinX && lampX <= cMaxX && lampZ >= cMinZ && lampZ <= cMaxZ) {
                    setBlockInChunk(chunk, lampX, lampFloorY, lampZ, DARK_OAK_WOOD, oceanFloor, worldSurface);
                    setBlockInChunk(chunk, lampX, lampFloorY + 1, lampZ, DARK_OAK_FENCE, oceanFloor, worldSurface);
                    setBlockInChunk(chunk, lampX, lampFloorY + 2, lampZ, LANTERN_STANDING, oceanFloor, worldSurface);
                }
            }
        }
    }

    // ========================================================================
    // 5. Strictly Vertical, Doubly-Anchored Suspension Chains
    // ========================================================================

    private static final class TensionCable {
        final int bx;
        final int startY;
        final int bz;

        TensionCable(int bx, int startY, int bz) {
            this.bx = bx;
            this.startY = startY;
            this.bz = bz;
        }

        boolean intersectsXZ(int cMinX, int cMaxX, int cMinZ, int cMaxZ) {
            return bx >= cMinX && bx <= cMaxX && bz >= cMinZ && bz <= cMaxZ;
        }

        void renderInChunk(ChunkAccess chunk, int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                           Heightmap oceanFloor, Heightmap worldSurface) {
            if (!intersectsXZ(cMinX, cMaxX, cMinZ, cMaxZ)) {
                return;
            }
            int minBuildY = chunk.getMinBuildHeight() + 2;
            int maxBuildY = chunk.getMaxBuildHeight() - 2;

            // 1. Find the actual solid bottom anchor (bridge post or canopy rim) at (bx, bz)
            int bottomAnchorY = -1;
            for (int y = Math.min(maxBuildY, startY + 2); y >= Math.max(minBuildY, startY - 5); y--) {
                BlockState s = getBlockInChunk(chunk, bx, y, bz);
                if (isSolidChainAnchor(s)) {
                    bottomAnchorY = y;
                    break;
                }
            }
            if (bottomAnchorY < 0) {
                return; // No solid bottom post -> never spawn a floating chain!
            }

            // 2. Scan straight upward in the exact same (bx, bz) column for a solid ceiling branch/tree/arch
            int topAnchorY = -1;
            int maxScanY = Math.min(maxBuildY, bottomAnchorY + 96);
            for (int y = bottomAnchorY + 1; y <= maxScanY; y++) {
                BlockState s = getBlockInChunk(chunk, bx, y, bz);
                if (!s.isAir() && !s.is(Blocks.LIGHT)) {
                    if (isSolidChainAnchor(s)) {
                        topAnchorY = y;
                    }
                    break;
                }
            }
            if (topAnchorY < bottomAnchorY + 5) {
                return; // No solid overhead anchor directly above -> never spawn an unanchored chain!
            }

            // 3. Both bottom and top solid anchors exist in this column: connect them with a vertical chain
            for (int y = bottomAnchorY + 1; y < topAnchorY; y++) {
                setBlockInChunk(chunk, bx, y, bz, CHAIN_Y, oceanFloor, worldSurface);
            }
        }

        private static boolean isSolidChainAnchor(BlockState s) {
            return !s.isAir()
                    && !s.is(Blocks.LIGHT)
                    && !s.is(Blocks.CHAIN)
                    && !s.is(Blocks.LANTERN)
                    && !s.is(Blocks.HANGING_ROOTS)
                    && !s.is(Blocks.SPORE_BLOSSOM);
        }
    }

    /**
     * Returns {@code {distSq, s}} where {@code s in [0, 1]} is the closest point parameter on segment AB.
     */
    private static double[] projectPointToSegment(double px, double py, double pz,
                                                  double ax, double ay, double az,
                                                  double bx, double by, double bz) {
        double abx = bx - ax;
        double aby = by - ay;
        double abz = bz - az;
        double lenSq = abx * abx + aby * aby + abz * abz;
        double s = 0.0;
        if (lenSq > 1.0E-6) {
            s = ((px - ax) * abx + (py - ay) * aby + (pz - az) * abz) / lenSq;
            s = Mth.clamp(s, 0.0, 1.0);
        }
        double cx = ax + s * abx;
        double cy = ay + s * aby;
        double cz = az + s * abz;
        double dx = (px + 0.5) - cx;
        double dy = (py + 0.5) - cy;
        double dz = (pz + 0.5) - cz;
        return new double[]{dx * dx + dy * dy + dz * dz, s};
    }
}
