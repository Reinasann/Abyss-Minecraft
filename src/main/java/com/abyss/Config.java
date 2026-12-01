package com.abyss;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central configuration for the Abyss mod, loaded from {@code config/abyss.properties}.
 * <p>
 * The file is created with default values on first launch. Edit it and restart the game to apply;
 * no recompiling needed. Shape values (radius, wall, caves, shafts) only affect chunks generated
 * <b>after</b> the change - use a new world or unexplored area to avoid visible seams.
 */
public final class Config {
    private Config() {}

    private static final String FILE_NAME = "abyss.properties";

    // ---------------------------------------------------------------- legacy shape defaults (kept for reference / easy restore)
    public static final double LEGACY_BASE_RADIUS = 144.0;
    public static final double LEGACY_LAYER_2_WIDEN = 0.6;
    public static final double LEGACY_WALL_SHELL_THICKNESS = 40.0;
    public static final double LEGACY_RIM_HEIGHT = 48.0;
    public static final double LEGACY_RIM_WIDTH = 72.0;
    public static final int LEGACY_LEDGE_STEP = 10;

    // ---------------------------------------------------------------- shape
    /** Average radius of the hole near the surface (blocks). (Legacy value: 144.0) */
    public static double BASE_RADIUS = 1500.0;
    /** How much wider the hole becomes in Layer 2 (0.45 = +45%). (Legacy value: 0.6) */
    public static double LAYER_2_WIDEN = 0.45;
    /** Thickness of the solid rock cliff shell generated around the Abyss in layer dimensions. (Legacy value: 40.0) */
    public static double WALL_SHELL_THICKNESS = 56.0;
    /** Extra height (blocks) added to the Overworld mouth/rim of the Abyss above surrounding terrain. (Legacy value: 48.0) */
    public static double RIM_HEIGHT = 34.0;
    /** Outward width (blocks) over which the raised Overworld rim slopes back to normal terrain. (Legacy value: 72.0) */
    public static double RIM_WIDTH = 80.0;
    /** Vertical step height (blocks) between cliff ledges/terraces. (Legacy value: 10) */
    public static int LEDGE_STEP = 16;
    /** Default the Overworld to a Single Biome Deep Ocean world surrounding the Abyss island. */
    public static boolean OVERWORLD_DEEP_OCEAN = true;
    /** Total solid block thickness of the Overworld ocean floor above the void (3..16; 4 = 3-4 blocks before void). */
    public static int OCEAN_FLOOR_THICKNESS = 4;
    /** Disable all vanilla Minecraft structures (monuments, shipwrecks, villages, mineshafts, dungeons, geodes, etc.). */
    public static boolean DISABLE_VANILLA_STRUCTURES = true;
    /** Ring of mountains surrounding the mouth of the Abyss (island rising out of the Deep Ocean). */
    public static boolean MOUNTAIN_RING_ENABLED = true;
    /** Peak height (blocks) of the mountain ring above the mouth lip. */
    public static double MOUNTAIN_HEIGHT = 90.0;
    /** Outward width (blocks) of the mountain ring, from the mouth lip down to the ocean floor. */
    public static double MOUNTAIN_WIDTH = 170.0;
    /** Width (blocks) of the flat walkable lip between the cliff edge and the mountain ring. */
    public static double MOUTH_LIP_WIDTH = 24.0;

    /** Total outward width of the Overworld island/rim around the cliff edge. */
    public static double outerRimWidth() {
        return MOUNTAIN_RING_ENABLED ? MOUTH_LIP_WIDTH + MOUNTAIN_WIDTH : Math.max(16.0, RIM_WIDTH);
    }

    // ---------------------------------------------------------------- upside down forest (Layer 2)
    /** Master switch for the Inverted Forest (Upside-Down Forest) & Seeker Camp in Layer 2. */
    public static boolean UPSIDE_DOWN_FOREST_ENABLED = true;
    /** Total number of giant inverted cup-canopy trees hanging across Layer 2. */
    public static int UPSIDE_DOWN_FOREST_TREE_COUNT = 54;
    /** Generate zig-zagging wooden plank bridges, tension cables, and the Seeker Camp platform. */
    public static boolean UPSIDE_DOWN_FOREST_BRIDGES = true;

    // ---------------------------------------------------------------- side caves
    /** Master switch for side caves inside the cliff shell. */
    public static boolean CAVES_ENABLED = true;
    /** Horizontal noise frequency of tunnels. Smaller = longer, more spread-out tunnels. */
    public static double CAVE_SCALE_XZ = 0.018;
    /** Vertical noise frequency of tunnels. Larger than XZ = flatter, more walkable tunnels. */
    public static double CAVE_SCALE_Y = 0.045;
    /** Tunnel thickness (0.05 - 0.2). Larger = wider and more frequent tunnels. */
    public static double CAVE_TUNNEL_WIDTH = 0.11;
    /** Large cavern threshold (0.3 - 0.9). Smaller = more / bigger caverns. */
    public static double CAVE_CAVERN_THRESHOLD = 0.52;
    /** Noise frequency of caverns. */
    public static double CAVE_CAVERN_SCALE = 0.012;
    /** Solid rock kept next to the bedrock containment wall so caves never expose the void. */
    public static double CAVE_OUTER_MARGIN = 4.0;

    // ---------------------------------------------------------------- seam blending
    /** Half height (blocks) of the zone where wall materials of two layers mix at the border. */
    public static int SEAM_BLEND_HALF_HEIGHT = 48;

    // ---------------------------------------------------------------- abyss light (client + worldgen)
    /** Glowing light pillar / sun shafts in the middle of the hole. */
    public static boolean LIGHT_ENABLED = true;
    /** Overall brightness of the light shafts (0..2). */
    public static double LIGHT_INTENSITY = 0.75;
    /** Number of extra sun shafts around the central pillar. */
    public static int LIGHT_SHAFT_COUNT = 9;
    /** Soft glowing light curtain hugging the cliff walls around the hole. */
    public static boolean LIGHT_WALL_RIM_GLOW = true;
    /** Floating glowing motes inside the hole. */
    public static boolean LIGHT_MOTES = true;
    /** Place invisible light blocks (minecraft:light) along outer cliff faces and ledges during worldgen. */
    public static boolean WALL_LIGHT_ENABLED = true;
    /** Block light level (1..15) of the outer cliff light blocks (9 = soft twilight glow). */
    public static int WALL_LIGHT_LEVEL = 9;
    /** Grid spacing (blocks) between outer cliff light blocks. Larger = softer, more shadowy. */
    public static int WALL_LIGHT_SPACING = 10;
    /** Place very dim invisible light blocks inside side caves and shafts. */
    public static boolean CAVE_LIGHT_ENABLED = true;
    /** Block light level (1..15) inside caves (5 = very dim, much darker than outside). */
    public static int CAVE_LIGHT_LEVEL = 5;
    /** Grid spacing (blocks) between cave light blocks. */
    public static int CAVE_LIGHT_SPACING = 14;

    // ---------------------------------------------------------------- hybrid multi-layer pit clouds (client visual)
    /** Master switch for multi-layer clouds inside the Abyss pit. */
    public static boolean CLOUDS_ENABLED = true;
    /** Render soft swirling horizontal mist / cloud-sea veils across the pit. */
    public static boolean CLOUDS_SOFT_VEIL = true;
    /** Render Minecraft-style 3D voxel cloud clusters drifting across the pit. */
    public static boolean CLOUDS_3D_ENABLED = true;
    /** Vertical spacing (blocks) between stacked cloud strata inside the Abyss (60..512). */
    public static int CLOUDS_LAYER_SPACING = 180;
    /** Overall cloud transparency / density (0.05..1.0). */
    public static double CLOUDS_OPACITY = 0.55;
    /** Cloud brightness multiplier (0.3..1.5; ~0.88 avoids shader bloom blowout). */
    public static double CLOUDS_BRIGHTNESS = 0.88;
    /** Drift & swirl animation speed multiplier (0.0..4.0). */
    public static double CLOUDS_SPEED = 1.0;
    /** Shift cloud color palette smoothly with Abyss layer depth (white -> turquoise -> amber -> violet). */
    public static boolean CLOUDS_DEPTH_TINT = true;

    // ---------------------------------------------------------------- vertical shafts
    /** Master switch for vertical shafts linking caves (and layers) together. */
    public static boolean SHAFTS_ENABLED = true;
    /** Grid cell size; at most one shaft per cell. */
    public static int SHAFT_SPACING = 56;
    /** Chance (0..1) that a cell contains a shaft. */
    public static double SHAFT_CHANCE = 0.45;
    /** Shaft radius in blocks. */
    public static double SHAFT_RADIUS = 4.5;
    /** Blocks of depth per full turn of the spiral ramp inside the shaft. */
    public static double SHAFT_SPIRAL_PERIOD = 28.0;
    /** Generate the spiral ramp so players can walk down/up instead of falling. */
    public static boolean SHAFT_SPIRAL_RAMP = true;

    // ---------------------------------------------------------------- portals & server->client Voxy LOD streaming
    /** Cross-portal real chunk loading radius in chunks (2..64). Lower = better FPS/TPS when Voxy renders far LODs. */
    public static int PORTAL_CHUNK_LOAD_RADIUS = 12;
    /** Half-width of the rendered VerticalConnectingPortal window in chunks (16..1024) so Voxy LODs show across the whole horizon. */
    public static int PORTAL_VIEW_RADIUS_CHUNKS = 256;
    /** Maximum distance (blocks) at which vertical layer portals stay rendered (prevents portals vanishing inside 1024-tall layers). */
    public static double PORTAL_RENDER_RANGE_BLOCKS = 8192.0;
    /** Maximum number of stacked portal layers rendered simultaneously (1..8; 7 reaches from Overworld to Layer 7). */
    public static int PORTAL_MAX_LAYERS = 4;

    /** Master switch for Abyss Server -> Voxy Client LOD streaming (fills unloaded cross-portal areas with LODs). */
    public static boolean LOD_SERVER_STREAMING_ENABLED = true;
    /** Horizontal radius in chunks around (0,0) / player streamed from Abyss server to Voxy clients (8..128). */
    public static int LOD_SYNC_RADIUS_CHUNKS = 40;
    /** Maximum LOD chunk columns dispatched per server tick per player (1..32). */
    public static int LOD_CHUNKS_PER_TICK = 4;
    /** Gently generate unvisited Abyss hole/wall chunks asynchronously in the background when server MSPT is low. */
    public static boolean LOD_AUTO_GENERATE = true;
    /** How many Abyss layers above/below the player's current layer to stream LODs for (1..7). */
    public static int LOD_MAX_LAYERS_AHEAD = 3;

    // ---------------------------------------------------------------- cave floor materials
    /** Default cave floor block (block id). */
    public static String CAVE_FLOOR_DEFAULT = "minecraft:coarse_dirt";
    /** Per-biome cave floor: key = biome id, value = block id. */
    private static final Map<String, String> CAVE_FLOOR_BY_BIOME = new ConcurrentHashMap<>();
    private static final Map<String, BlockState> RESOLVED = new ConcurrentHashMap<>();

    static {
        CAVE_FLOOR_BY_BIOME.put("abyss:edge_of_the_abyss", "minecraft:moss_block");
        CAVE_FLOOR_BY_BIOME.put("abyss:forest_of_temptation", "minecraft:rooted_dirt");
        CAVE_FLOOR_BY_BIOME.put("abyss:great_fault", "minecraft:red_sandstone");
        CAVE_FLOOR_BY_BIOME.put("abyss:goblet_of_giants", "minecraft:mud");
        CAVE_FLOOR_BY_BIOME.put("abyss:sea_of_corpses", "minecraft:packed_ice");
        CAVE_FLOOR_BY_BIOME.put("abyss:capital_of_the_unreturned", "minecraft:gilded_blackstone");
        CAVE_FLOOR_BY_BIOME.put("abyss:final_maelstrom", "minecraft:sculk");
        load();
    }

    /** Forces the class to load (called from mod init so the file is created early). */
    public static void init() {}

    /** Saves all current Config fields to {@code config/abyss.properties}. */
    public static void saveConfig() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        save(path);
        AbyssMod.LOGGER.info("[abyss config] Saved settings: radius={} wall={} forest={} caves={} shafts={}",
                BASE_RADIUS, WALL_SHELL_THICKNESS, UPSIDE_DOWN_FOREST_ENABLED, CAVES_ENABLED, SHAFTS_ENABLED);
    }

    /** Cave floor block for the given biome id (e.g. {@code abyss:forest_of_temptation}). */
    public static BlockState caveFloorFor(String biomeId) {
        String blockId = biomeId == null ? null : CAVE_FLOOR_BY_BIOME.get(biomeId);
        if (blockId == null) {
            blockId = CAVE_FLOOR_DEFAULT;
        }
        return RESOLVED.computeIfAbsent(blockId, Config::resolveBlock);
    }

    private static BlockState resolveBlock(String id) {
        ResourceLocation loc = ResourceLocation.tryParse(id.trim());
        if (loc != null && BuiltInRegistries.BLOCK.containsKey(loc)) {
            Block block = BuiltInRegistries.BLOCK.get(loc);
            return block.defaultBlockState();
        }
        AbyssMod.LOGGER.warn("[abyss config] Unknown block '{}', using coarse_dirt", id);
        return Blocks.COARSE_DIRT.defaultBlockState();
    }

    // ---------------------------------------------------------------- file io
    private static void load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        Properties p = new Properties();
        if (Files.exists(path)) {
            try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                p.load(r);
            } catch (IOException e) {
                AbyssMod.LOGGER.error("[abyss config] Failed to read {}, using defaults", path, e);
            }
        }

        BASE_RADIUS = dbl(p, "base_radius", BASE_RADIUS, 32, 5000);
        LAYER_2_WIDEN = dbl(p, "layer_2_widen", LAYER_2_WIDEN, 0, 3);
        WALL_SHELL_THICKNESS = dbl(p, "wall_shell_thickness", WALL_SHELL_THICKNESS, 8, 256);
        RIM_HEIGHT = dbl(p, "rim.height", RIM_HEIGHT, 0, 180);
        RIM_WIDTH = dbl(p, "rim.width", RIM_WIDTH, 16, 256);
        LEDGE_STEP = (int) dbl(p, "ledge_step", LEDGE_STEP, 6, 48);
        OVERWORLD_DEEP_OCEAN = bool(p, "overworld.single_biome_deep_ocean", OVERWORLD_DEEP_OCEAN);
        OCEAN_FLOOR_THICKNESS = (int) dbl(p, "overworld.ocean_floor_thickness", OCEAN_FLOOR_THICKNESS, 3, 16);
        DISABLE_VANILLA_STRUCTURES = bool(p, "overworld.disable_vanilla_structures", DISABLE_VANILLA_STRUCTURES);
        MOUNTAIN_RING_ENABLED = bool(p, "mountain_ring.enabled", MOUNTAIN_RING_ENABLED);
        MOUNTAIN_HEIGHT = dbl(p, "mountain_ring.height", MOUNTAIN_HEIGHT, 0, 200);
        MOUNTAIN_WIDTH = dbl(p, "mountain_ring.width", MOUNTAIN_WIDTH, 48, 512);
        MOUTH_LIP_WIDTH = dbl(p, "mountain_ring.lip_width", MOUTH_LIP_WIDTH, 4, 96);

        UPSIDE_DOWN_FOREST_ENABLED = bool(p, "upside_down_forest.enabled", UPSIDE_DOWN_FOREST_ENABLED);
        UPSIDE_DOWN_FOREST_TREE_COUNT = (int) dbl(p, "upside_down_forest.tree_count", UPSIDE_DOWN_FOREST_TREE_COUNT, 12, 140);
        UPSIDE_DOWN_FOREST_BRIDGES = bool(p, "upside_down_forest.bridges_enabled", UPSIDE_DOWN_FOREST_BRIDGES);

        CAVES_ENABLED = bool(p, "caves.enabled", CAVES_ENABLED);
        CAVE_SCALE_XZ = dbl(p, "caves.scale_xz", CAVE_SCALE_XZ, 0.001, 1);
        CAVE_SCALE_Y = dbl(p, "caves.scale_y", CAVE_SCALE_Y, 0.001, 1);
        CAVE_TUNNEL_WIDTH = dbl(p, "caves.tunnel_width", CAVE_TUNNEL_WIDTH, 0, 1);
        CAVE_CAVERN_THRESHOLD = dbl(p, "caves.cavern_threshold", CAVE_CAVERN_THRESHOLD, 0, 2);
        CAVE_CAVERN_SCALE = dbl(p, "caves.cavern_scale", CAVE_CAVERN_SCALE, 0.001, 1);
        CAVE_OUTER_MARGIN = dbl(p, "caves.outer_margin", CAVE_OUTER_MARGIN, 0, 64);

        SEAM_BLEND_HALF_HEIGHT = (int) dbl(p, "seam.blend_half_height", SEAM_BLEND_HALF_HEIGHT, 0, 256);
        LIGHT_ENABLED = bool(p, "light.enabled", LIGHT_ENABLED);
        LIGHT_INTENSITY = dbl(p, "light.intensity", LIGHT_INTENSITY, 0, 2);
        LIGHT_SHAFT_COUNT = (int) dbl(p, "light.shaft_count", LIGHT_SHAFT_COUNT, 0, 32);
        LIGHT_WALL_RIM_GLOW = bool(p, "light.wall_rim_glow", LIGHT_WALL_RIM_GLOW);
        LIGHT_MOTES = bool(p, "light.motes", LIGHT_MOTES);
        WALL_LIGHT_ENABLED = bool(p, "light.wall_blocks.enabled", WALL_LIGHT_ENABLED);
        WALL_LIGHT_LEVEL = (int) dbl(p, "light.wall_blocks.level", WALL_LIGHT_LEVEL, 1, 15);
        WALL_LIGHT_SPACING = (int) dbl(p, "light.wall_blocks.spacing", WALL_LIGHT_SPACING, 3, 24);
        CAVE_LIGHT_ENABLED = bool(p, "light.cave_blocks.enabled", CAVE_LIGHT_ENABLED);
        CAVE_LIGHT_LEVEL = (int) dbl(p, "light.cave_blocks.level", CAVE_LIGHT_LEVEL, 1, 15);
        CAVE_LIGHT_SPACING = (int) dbl(p, "light.cave_blocks.spacing", CAVE_LIGHT_SPACING, 4, 32);

        CLOUDS_ENABLED = bool(p, "clouds.enabled", CLOUDS_ENABLED);
        CLOUDS_SOFT_VEIL = bool(p, "clouds.soft_veil", CLOUDS_SOFT_VEIL);
        CLOUDS_3D_ENABLED = bool(p, "clouds.voxel_3d", CLOUDS_3D_ENABLED);
        CLOUDS_LAYER_SPACING = (int) dbl(p, "clouds.layer_spacing", CLOUDS_LAYER_SPACING, 60, 512);
        CLOUDS_OPACITY = dbl(p, "clouds.opacity", CLOUDS_OPACITY, 0.05, 1.0);
        CLOUDS_BRIGHTNESS = dbl(p, "clouds.brightness", CLOUDS_BRIGHTNESS, 0.3, 1.5);
        CLOUDS_SPEED = dbl(p, "clouds.speed", CLOUDS_SPEED, 0.0, 4.0);
        CLOUDS_DEPTH_TINT = bool(p, "clouds.depth_tint", CLOUDS_DEPTH_TINT);

        SHAFTS_ENABLED = bool(p, "shafts.enabled", SHAFTS_ENABLED);
        SHAFT_SPACING = (int) dbl(p, "shafts.spacing", SHAFT_SPACING, 16, 512);
        SHAFT_CHANCE = dbl(p, "shafts.chance", SHAFT_CHANCE, 0, 1);
        SHAFT_RADIUS = dbl(p, "shafts.radius", SHAFT_RADIUS, 1.5, 16);
        SHAFT_SPIRAL_PERIOD = dbl(p, "shafts.spiral_period", SHAFT_SPIRAL_PERIOD, 8, 256);
        SHAFT_SPIRAL_RAMP = bool(p, "shafts.spiral_ramp", SHAFT_SPIRAL_RAMP);

        PORTAL_CHUNK_LOAD_RADIUS = (int) dbl(p, "portal.chunk_load_radius", PORTAL_CHUNK_LOAD_RADIUS, 2, 64);
        PORTAL_VIEW_RADIUS_CHUNKS = (int) dbl(p, "portal.view_area_chunks", PORTAL_VIEW_RADIUS_CHUNKS, 16, 1024);
        PORTAL_RENDER_RANGE_BLOCKS = dbl(p, "portal.render_range_blocks", PORTAL_RENDER_RANGE_BLOCKS, 256, 32768);
        PORTAL_MAX_LAYERS = (int) dbl(p, "portal.max_layers", PORTAL_MAX_LAYERS, 1, 8);

        LOD_SERVER_STREAMING_ENABLED = bool(p, "lod_stream.enabled", LOD_SERVER_STREAMING_ENABLED);
        LOD_SYNC_RADIUS_CHUNKS = (int) dbl(p, "lod_stream.radius_chunks", LOD_SYNC_RADIUS_CHUNKS, 8, 128);
        LOD_CHUNKS_PER_TICK = (int) dbl(p, "lod_stream.chunks_per_tick", LOD_CHUNKS_PER_TICK, 1, 32);
        LOD_AUTO_GENERATE = bool(p, "lod_stream.auto_generate", LOD_AUTO_GENERATE);
        LOD_MAX_LAYERS_AHEAD = (int) dbl(p, "lod_stream.layer_depth", LOD_MAX_LAYERS_AHEAD, 1, 7);

        CAVE_FLOOR_DEFAULT = p.getProperty("cave_floor.default", CAVE_FLOOR_DEFAULT).trim();
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith("cave_floor.") && !key.equals("cave_floor.default")) {
                // cave_floor.abyss.forest_of_temptation -> abyss:forest_of_temptation
                String biome = key.substring("cave_floor.".length());
                int dot = biome.indexOf('.');
                if (dot > 0) {
                    biome = biome.substring(0, dot) + ":" + biome.substring(dot + 1);
                }
                CAVE_FLOOR_BY_BIOME.put(biome, p.getProperty(key).trim());
            }
        }

        save(path);
        AbyssMod.LOGGER.info("[abyss config] radius={} wall={} caves={} shafts={}",
                BASE_RADIUS, WALL_SHELL_THICKNESS, CAVES_ENABLED, SHAFTS_ENABLED);
    }

    /** Rewrites the file so newly added keys appear with their current values. */
    private static void save(Path path) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Abyss mod configuration. Restart the game after editing.\n");
        sb.append("# Shape changes only affect newly generated chunks (use a new world to avoid seams).\n\n");
        sb.append("# --- Shape (Legacy values kept in comments & in abyss.properties.legacy) ---\n");
        line(sb, "base_radius", BASE_RADIUS, "Average hole radius near the surface (blocks) [legacy: 144.0]");
        line(sb, "layer_2_widen", LAYER_2_WIDEN, "Extra width in Layer 2 (0.45 = +45%) [legacy: 0.6]");
        line(sb, "wall_shell_thickness", WALL_SHELL_THICKNESS, "Rock thickness around the hole (more = more cave/ruin room) [legacy: 40.0]");
        line(sb, "rim.height", RIM_HEIGHT, "Extra height (blocks) of the raised Abyss mouth/rim in the Overworld [legacy: 48.0]");
        line(sb, "rim.width", RIM_WIDTH, "Outward slope width (blocks) of the raised Overworld rim [legacy: 72.0]");
        line(sb, "ledge_step", LEDGE_STEP, "Vertical step height (blocks) between cliff ledges [legacy: 10]");
        line(sb, "overworld.single_biome_deep_ocean", OVERWORLD_DEEP_OCEAN, "Generate the Overworld as an abyssal Deep Ocean around the Abyss island");
        line(sb, "overworld.ocean_floor_thickness", OCEAN_FLOOR_THICKNESS, "Ocean floor thickness above void in blocks (3..16; 4 = 3-4 blocks above y=-64 void)");
        line(sb, "overworld.disable_vanilla_structures", DISABLE_VANILLA_STRUCTURES, "Disable all vanilla Minecraft structures, dungeons, and geodes");
        line(sb, "mountain_ring.enabled", MOUNTAIN_RING_ENABLED, "Ring of mountains surrounding the mouth of the Abyss");
        line(sb, "mountain_ring.height", MOUNTAIN_HEIGHT, "Peak height (blocks) of the mountain ring above the mouth lip");
        line(sb, "mountain_ring.width", MOUNTAIN_WIDTH, "Outward width (blocks) of the mountain ring down to the ocean floor");
        line(sb, "mountain_ring.lip_width", MOUTH_LIP_WIDTH, "Flat walkable lip (blocks) between the cliff edge and the mountains");
        sb.append("\n# --- Upside-Down Forest (Layer 2: Forest of Temptation) ---\n");
        line(sb, "upside_down_forest.enabled", UPSIDE_DOWN_FOREST_ENABLED, "Giant inverted cup-canopy trees & ceiling branches in Layer 2");
        line(sb, "upside_down_forest.tree_count", UPSIDE_DOWN_FOREST_TREE_COUNT, "Number of giant inverted trees across Layer 2 (12..140)");
        line(sb, "upside_down_forest.bridges_enabled", UPSIDE_DOWN_FOREST_BRIDGES, "Zig-zag wooden bridges, tension cables & Seeker Camp observation platform");
        sb.append("\n# --- Side caves ---\n");
        line(sb, "caves.enabled", CAVES_ENABLED, null);
        line(sb, "caves.scale_xz", CAVE_SCALE_XZ, "Smaller = longer tunnels");
        line(sb, "caves.scale_y", CAVE_SCALE_Y, "Larger than scale_xz = flatter, walkable tunnels");
        line(sb, "caves.tunnel_width", CAVE_TUNNEL_WIDTH, "Larger = wider / more frequent tunnels (0.05 - 0.2)");
        line(sb, "caves.cavern_threshold", CAVE_CAVERN_THRESHOLD, "Smaller = more / bigger caverns (0.3 - 0.9)");
        line(sb, "caves.cavern_scale", CAVE_CAVERN_SCALE, "Noise frequency of caverns");
        line(sb, "caves.outer_margin", CAVE_OUTER_MARGIN, "Solid rock kept before the bedrock wall");
        sb.append("\n# --- Seam blending between layers ---\n");
        line(sb, "seam.blend_half_height", SEAM_BLEND_HALF_HEIGHT, "Blocks above/below a layer border where wall materials mix (0 = hard line)");
        sb.append("\n# --- Abyss light (client visual + worldgen cliff lighting) ---\n");
        line(sb, "light.enabled", LIGHT_ENABLED, "Glowing light pillar and sun shafts in the middle of the hole");
        line(sb, "light.intensity", LIGHT_INTENSITY, "Brightness 0..2");
        line(sb, "light.shaft_count", LIGHT_SHAFT_COUNT, "Extra sun shafts around the centre pillar");
        line(sb, "light.wall_rim_glow", LIGHT_WALL_RIM_GLOW, "Glowing light curtain hugging the side cliff walls");
        line(sb, "light.motes", LIGHT_MOTES, "Floating glowing particles inside the hole");
        line(sb, "light.wall_blocks.enabled", WALL_LIGHT_ENABLED, "Place soft invisible light blocks along outer cliff walls and ledges");
        line(sb, "light.wall_blocks.level", WALL_LIGHT_LEVEL, "Outer cliff block light level 1..15 (9 = dim twilight)");
        line(sb, "light.wall_blocks.spacing", WALL_LIGHT_SPACING, "Spacing in blocks between outer cliff lights (3..24)");
        line(sb, "light.cave_blocks.enabled", CAVE_LIGHT_ENABLED, "Place faint invisible light blocks inside side caves");
        line(sb, "light.cave_blocks.level", CAVE_LIGHT_LEVEL, "Cave block light level 1..15 (5 = very faint)");
        line(sb, "light.cave_blocks.spacing", CAVE_LIGHT_SPACING, "Spacing in blocks between cave lights (4..32)");
        sb.append("\n# --- Hybrid Multi-Layer Abyss Pit Clouds (client visual, shader-compatible) ---\n");
        line(sb, "clouds.enabled", CLOUDS_ENABLED, "Enable multi-layer clouds inside the Abyss pit");
        line(sb, "clouds.soft_veil", CLOUDS_SOFT_VEIL, "Soft swirling cloud-sea / mist veil sheets across each cloud deck");
        line(sb, "clouds.voxel_3d", CLOUDS_3D_ENABLED, "Minecraft-style 3D voxel cloud clusters drifting through the pit");
        line(sb, "clouds.layer_spacing", CLOUDS_LAYER_SPACING, "Vertical distance (blocks) between stacked cloud layers (60..512)");
        line(sb, "clouds.opacity", CLOUDS_OPACITY, "Cloud opacity / density (0.05..1.0)");
        line(sb, "clouds.brightness", CLOUDS_BRIGHTNESS, "Cloud brightness multiplier (0.3..1.5; ~0.88 tuned for Oculus/Iris shaders)");
        line(sb, "clouds.speed", CLOUDS_SPEED, "Cloud drift & swirl speed multiplier (0.0..4.0)");
        line(sb, "clouds.depth_tint", CLOUDS_DEPTH_TINT, "Shift cloud colors smoothly by Abyss layer depth");
        sb.append("\n# --- Vertical shafts (connect caves and layers) ---\n");
        line(sb, "shafts.enabled", SHAFTS_ENABLED, null);
        line(sb, "shafts.spacing", SHAFT_SPACING, "Grid size, max one shaft per cell");
        line(sb, "shafts.chance", SHAFT_CHANCE, "Chance per cell (0..1)");
        line(sb, "shafts.radius", SHAFT_RADIUS, null);
        line(sb, "shafts.spiral_period", SHAFT_SPIRAL_PERIOD, "Blocks of depth per spiral turn");
        line(sb, "shafts.spiral_ramp", SHAFT_SPIRAL_RAMP, "Walkable spiral ramp inside shafts");
        sb.append("\n# --- Portals & Abyss Server->Voxy LOD Streaming ---\n");
        line(sb, "portal.chunk_load_radius", PORTAL_CHUNK_LOAD_RADIUS, "Real cross-portal chunk loading radius in chunks (2..64, e.g. 8 or 12 with Voxy)");
        line(sb, "portal.view_area_chunks", PORTAL_VIEW_RADIUS_CHUNKS, "Rendered global portal window half-width in chunks (16..1024) so far LODs stay visible");
        line(sb, "portal.render_range_blocks", PORTAL_RENDER_RANGE_BLOCKS, "Max vertical/3D distance (blocks) to keep stacked layer portals rendered");
        line(sb, "portal.max_layers", PORTAL_MAX_LAYERS, "Max stacked portal layers rendered simultaneously (1..8; 7 covers all 8 dimensions)");
        line(sb, "lod_stream.enabled", LOD_SERVER_STREAMING_ENABLED, "Stream distant/unloaded Abyss layer chunks from server to Voxy clients as LODs");
        line(sb, "lod_stream.radius_chunks", LOD_SYNC_RADIUS_CHUNKS, "Horizontal LOD sync radius in chunks (8..128)");
        line(sb, "lod_stream.chunks_per_tick", LOD_CHUNKS_PER_TICK, "Max LOD chunks streamed per server tick per player (1..32)");
        line(sb, "lod_stream.auto_generate", LOD_AUTO_GENERATE, "Generate unvisited Abyss hole/wall chunks gently in background when server MSPT is low");
        line(sb, "lod_stream.layer_depth", LOD_MAX_LAYERS_AHEAD, "Number of layers above/below player to stream LODs for (1..7)");
        sb.append("\n# --- Cave floor blocks (cave_floor.<namespace>.<biome> = block id) ---\n");
        line(sb, "cave_floor.default", CAVE_FLOOR_DEFAULT, null);
        CAVE_FLOOR_BY_BIOME.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e ->
                line(sb, "cave_floor." + e.getKey().replace(':', '.'), e.getValue(), null));
        try {
            Files.createDirectories(path.getParent());
            try (Writer w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                w.write(sb.toString());
            }
        } catch (IOException e) {
            AbyssMod.LOGGER.error("[abyss config] Failed to write {}", path, e);
        }
    }

    private static void line(StringBuilder sb, String key, Object value, String comment) {
        if (comment != null) {
            sb.append("# ").append(comment).append('\n');
        }
        sb.append(key).append('=').append(value).append('\n');
    }

    private static double dbl(Properties p, String key, double def, double min, double max) {
        String v = p.getProperty(key);
        if (v == null) {
            return def;
        }
        try {
            double d = Double.parseDouble(v.trim());
            return Math.max(min, Math.min(max, d));
        } catch (NumberFormatException e) {
            AbyssMod.LOGGER.warn("[abyss config] Bad number for {}: '{}'", key, v);
            return def;
        }
    }

    private static boolean bool(Properties p, String key, boolean def) {
        String v = p.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }
}
