package com.abyss.client;

import com.abyss.Config;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * In-game configuration menu accessible directly from the <b>Create New World</b> screen.
 * <p>
 * Allows players to customize all Abyss mod settings (hole radius, Layer 2 widening, wall shell
 * thickness, Overworld crater rim, Upside-Down Forest density/bridges, side caves, vertical shafts,
 * and lighting) or pick from one-click scale presets before creating a world.
 */
public class AbyssConfigScreen extends Screen {
    private final Screen parent;

    // 0 = Shape & Rim, 1 = Upside-Down Forest, 2 = Caves & Shafts, 3 = Lighting
    private int activeTab = 0;

    // Working copy of all configurable parameters (committed on "Save & Apply")
    private double baseRadius = Config.BASE_RADIUS;
    private double layer2Widen = Config.LAYER_2_WIDEN;
    private double wallShellThickness = Config.WALL_SHELL_THICKNESS;
    private double rimHeight = Config.RIM_HEIGHT;
    private double rimWidth = Config.RIM_WIDTH;
    private int ledgeStep = Config.LEDGE_STEP;
    private int seamBlendHalfHeight = Config.SEAM_BLEND_HALF_HEIGHT;
    private boolean overworldDeepOcean = Config.OVERWORLD_DEEP_OCEAN;
    private boolean disableVanillaStructures = Config.DISABLE_VANILLA_STRUCTURES;

    private boolean forestEnabled = Config.UPSIDE_DOWN_FOREST_ENABLED;
    private int forestTreeCount = Config.UPSIDE_DOWN_FOREST_TREE_COUNT;
    private boolean forestBridges = Config.UPSIDE_DOWN_FOREST_BRIDGES;

    private boolean cavesEnabled = Config.CAVES_ENABLED;
    private double caveTunnelWidth = Config.CAVE_TUNNEL_WIDTH;
    private double caveCavernThreshold = Config.CAVE_CAVERN_THRESHOLD;
    private double caveOuterMargin = Config.CAVE_OUTER_MARGIN;

    private boolean shaftsEnabled = Config.SHAFTS_ENABLED;
    private int shaftSpacing = Config.SHAFT_SPACING;
    private double shaftChance = Config.SHAFT_CHANCE;
    private double shaftRadius = Config.SHAFT_RADIUS;
    private boolean shaftSpiralRamp = Config.SHAFT_SPIRAL_RAMP;

    private boolean lightEnabled = Config.LIGHT_ENABLED;
    private double lightIntensity = Config.LIGHT_INTENSITY;
    private int lightShaftCount = Config.LIGHT_SHAFT_COUNT;
    private boolean lightWallRimGlow = Config.LIGHT_WALL_RIM_GLOW;
    private boolean lightMotes = Config.LIGHT_MOTES;
    private boolean wallLightEnabled = Config.WALL_LIGHT_ENABLED;
    private int wallLightLevel = Config.WALL_LIGHT_LEVEL;
    private int wallLightSpacing = Config.WALL_LIGHT_SPACING;
    private boolean caveLightEnabled = Config.CAVE_LIGHT_ENABLED;
    private int caveLightLevel = Config.CAVE_LIGHT_LEVEL;
    private int caveLightSpacing = Config.CAVE_LIGHT_SPACING;

    private boolean cloudsEnabled = Config.CLOUDS_ENABLED;
    private boolean cloudsSoftVeil = Config.CLOUDS_SOFT_VEIL;
    private boolean clouds3dEnabled = Config.CLOUDS_3D_ENABLED;
    private int cloudsLayerSpacing = Config.CLOUDS_LAYER_SPACING;
    private double cloudsOpacity = Config.CLOUDS_OPACITY;
    private double cloudsBrightness = Config.CLOUDS_BRIGHTNESS;
    private double cloudsSpeed = Config.CLOUDS_SPEED;
    private boolean cloudsDepthTint = Config.CLOUDS_DEPTH_TINT;

    private int portalChunkLoadRadius = Config.PORTAL_CHUNK_LOAD_RADIUS;
    private int portalViewRadiusChunks = Config.PORTAL_VIEW_RADIUS_CHUNKS;
    private double portalRenderRangeBlocks = Config.PORTAL_RENDER_RANGE_BLOCKS;
    private int portalMaxLayers = Config.PORTAL_MAX_LAYERS;

    private boolean lodStreamingEnabled = Config.LOD_SERVER_STREAMING_ENABLED;
    private int lodSyncRadiusChunks = Config.LOD_SYNC_RADIUS_CHUNKS;
    private int lodChunksPerTick = Config.LOD_CHUNKS_PER_TICK;
    private boolean lodAutoGenerate = Config.LOD_AUTO_GENERATE;
    private int lodMaxLayersAhead = Config.LOD_MAX_LAYERS_AHEAD;

    private EditBox radiusInputBox;
    private boolean updatingRadiusWidgets = false;

    public AbyssConfigScreen(Screen parent) {
        super(Component.literal("Abyss World Generation Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.clearWidgets();

        int centerX = this.width / 2;

        // ------------------------------------------------------------------
        // Top Category Tabs
        // ------------------------------------------------------------------
        String[] tabNames = {
                "1. Shape",
                "2. Forest",
                "3. Caves",
                "4. Light",
                "5. Clouds",
                "6. Portals"
        };
        int tabW = 68;
        int totalTabsW = tabNames.length * tabW + (tabNames.length - 1) * 2;
        int tabStartX = centerX - totalTabsW / 2;
        for (int i = 0; i < tabNames.length; i++) {
            final int tabIdx = i;
            String label = (activeTab == i) ? ("[" + tabNames[i] + "]") : tabNames[i];
            Button tabBtn = Button.builder(Component.literal(label), b -> {
                activeTab = tabIdx;
                init();
            }).bounds(tabStartX + i * (tabW + 2), 24, tabW, 20).build();
            this.addRenderableWidget(tabBtn);
        }

        // ------------------------------------------------------------------
        // Quick Scale Presets Bar
        // ------------------------------------------------------------------
        int presetY = 48;
        int presetW = 102;
        int presetStartX = centerX - (4 * presetW + 3 * 4) / 2;
        this.addRenderableWidget(Button.builder(Component.literal("Preset: Compact (100)"), b -> {
            applyPreset(100.0, 0.45, 56.0, 34.0, 80.0, 16);
        }).bounds(presetStartX, presetY, presetW, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("Preset: Classic (144)"), b -> {
            applyPreset(144.0, 0.60, 40.0, 48.0, 72.0, 10);
        }).bounds(presetStartX + (presetW + 4), presetY, presetW, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("Preset: Large (350)"), b -> {
            applyPreset(350.0, 0.45, 56.0, 42.0, 96.0, 16);
        }).bounds(presetStartX + 2 * (presetW + 4), presetY, presetW, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("Preset: Colossal (1500)"), b -> {
            applyPreset(1500.0, 0.45, 56.0, 34.0, 80.0, 16);
        }).bounds(presetStartX + 3 * (presetW + 4), presetY, presetW, 18).build());

        // ------------------------------------------------------------------
        // Active Tab Content Area
        // ------------------------------------------------------------------
        int colLeft = centerX - 164;
        int colRight = centerX + 4;
        int colW = 160;
        int startY = 74;
        int rowStep = 24;

        if (activeTab == 0) {
            buildShapeTab(colLeft, colRight, colW, startY, rowStep);
        } else if (activeTab == 1) {
            buildForestTab(centerX - 130, 260, startY, rowStep);
        } else if (activeTab == 2) {
            buildCavesAndShaftsTab(colLeft, colRight, colW, startY, rowStep);
        } else if (activeTab == 3) {
            buildLightingTab(colLeft, colRight, colW, startY, rowStep);
        } else if (activeTab == 4) {
            buildCloudsTab(colLeft, colRight, colW, startY, rowStep);
        } else {
            buildPortalsAndLodTab(colLeft, colRight, colW, startY, rowStep);
        }

        // ------------------------------------------------------------------
        // Bottom Footer Buttons (Save & Apply / Reset / Cancel)
        // ------------------------------------------------------------------
        int bottomY = this.height - 26;
        this.addRenderableWidget(Button.builder(Component.literal("Save & Apply"), b -> {
            commitToConfig();
            if (this.minecraft != null) {
                this.minecraft.setScreen(parent);
            }
        }).bounds(centerX - 156, bottomY, 100, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Reset (1500)"), b -> {
            applyPreset(1500.0, 0.45, 56.0, 34.0, 80.0, 16);
            overworldDeepOcean = true;
            disableVanillaStructures = true;
            forestEnabled = true;
            forestTreeCount = 54;
            forestBridges = true;
            cavesEnabled = true;
            shaftsEnabled = true;
            lightEnabled = true;
            cloudsEnabled = true;
            cloudsSoftVeil = true;
            clouds3dEnabled = true;
            cloudsLayerSpacing = 180;
            cloudsOpacity = 0.55;
            cloudsBrightness = 0.88;
            cloudsSpeed = 1.0;
            cloudsDepthTint = true;
            init();
        }).bounds(centerX - 50, bottomY, 100, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> {
            if (this.minecraft != null) {
                this.minecraft.setScreen(parent);
            }
        }).bounds(centerX + 56, bottomY, 100, 20).build());
    }

    private void applyPreset(double r, double l2Widen, double wall, double rHeight, double rWidth, int step) {
        this.baseRadius = r;
        this.layer2Widen = l2Widen;
        this.wallShellThickness = wall;
        this.rimHeight = rHeight;
        this.rimWidth = rWidth;
        this.ledgeStep = step;
        init();
    }

    private void buildShapeTab(int colLeft, int colRight, int colW, int startY, int rowStep) {
        // Row 0: Base Radius Slider (left) + Exact Number EditBox (right)
        final DoubleSlider radiusSlider = new DoubleSlider(
                colLeft, startY, colW, 20,
                "Base Radius", " blocks",
                32.0, 5000.0, baseRadius, 0,
                val -> {
                    baseRadius = Math.round(val);
                    if (!updatingRadiusWidgets && radiusInputBox != null) {
                        updatingRadiusWidgets = true;
                        radiusInputBox.setValue(String.valueOf((int) Math.round(baseRadius)));
                        updatingRadiusWidgets = false;
                    }
                }
        );
        this.addRenderableWidget(radiusSlider);

        radiusInputBox = new EditBox(this.font, colRight + 68, startY + 1, colW - 68, 18,
                Component.literal("Exact Radius"));
        radiusInputBox.setMaxLength(6);
        radiusInputBox.setValue(String.valueOf((int) Math.round(baseRadius)));
        radiusInputBox.setResponder(text -> {
            if (updatingRadiusWidgets) {
                return;
            }
            try {
                double parsed = Double.parseDouble(text.trim());
                baseRadius = Mth.clamp(parsed, 32.0, 5000.0);
                updatingRadiusWidgets = true;
                radiusSlider.setFromExternalValue(baseRadius);
                updatingRadiusWidgets = false;
            } catch (NumberFormatException ignored) {
            }
        });
        this.addRenderableWidget(radiusInputBox);

        // Row 1: Layer 2 Widen & Wall Shell Thickness
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep, colW, 20,
                "Layer 2 Widen", "x",
                0.0, 2.0, layer2Widen, 2,
                val -> layer2Widen = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep, colW, 20,
                "Wall Shell", " blocks",
                8.0, 256.0, wallShellThickness, 0,
                val -> wallShellThickness = Math.round(val)
        ));

        // Row 2: Overworld Rim Height & Rim Slope Width
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 2, colW, 20,
                "Rim Height", " blocks",
                0.0, 180.0, rimHeight, 0,
                val -> rimHeight = Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 2, colW, 20,
                "Rim Width", " blocks",
                16.0, 256.0, rimWidth, 0,
                val -> rimWidth = Math.round(val)
        ));

        // Row 3: Cliff Ledge Step & Seam Blend Height
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 3, colW, 20,
                "Ledge Step", " blocks",
                6.0, 48.0, ledgeStep, 0,
                val -> ledgeStep = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 3, colW, 20,
                "Seam Blend", " blocks",
                0.0, 128.0, seamBlendHalfHeight, 0,
                val -> seamBlendHalfHeight = (int) Math.round(val)
        ));

        // Row 4: Abyssal Deep Ocean (3-4 blk floor) & Vanilla Minecraft Structures toggles
        this.addRenderableWidget(Button.builder(
                Component.literal("Abyssal Ocean (3-4 blk): " + (overworldDeepOcean ? "ON" : "OFF")),
                b -> {
                    overworldDeepOcean = !overworldDeepOcean;
                    b.setMessage(Component.literal("Abyssal Ocean (3-4 blk): " + (overworldDeepOcean ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY + rowStep * 4, colW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("MC Structures: " + (disableVanillaStructures ? "OFF" : "ON")),
                b -> {
                    disableVanillaStructures = !disableVanillaStructures;
                    b.setMessage(Component.literal("MC Structures: " + (disableVanillaStructures ? "OFF" : "ON")));
                }
        ).bounds(colRight, startY + rowStep * 4, colW, 20).build());
    }

    private void buildForestTab(int x, int w, int startY, int rowStep) {
        this.addRenderableWidget(Button.builder(
                Component.literal("Upside-Down Forest (Layer 2): " + (forestEnabled ? "ON" : "OFF")),
                b -> {
                    forestEnabled = !forestEnabled;
                    b.setMessage(Component.literal("Upside-Down Forest (Layer 2): " + (forestEnabled ? "ON" : "OFF")));
                }
        ).bounds(x, startY, w, 20).build());

        this.addRenderableWidget(new DoubleSlider(
                x, startY + rowStep, w, 20,
                "Base Inverted Tree Count", " trees",
                12.0, 140.0, forestTreeCount, 0,
                val -> forestTreeCount = (int) Math.round(val)
        ));

        this.addRenderableWidget(Button.builder(
                Component.literal("Zig-Zag Bridges, Chains & Seeker Camp: " + (forestBridges ? "ON" : "OFF")),
                b -> {
                    forestBridges = !forestBridges;
                    b.setMessage(Component.literal("Zig-Zag Bridges, Chains & Seeker Camp: " + (forestBridges ? "ON" : "OFF")));
                }
        ).bounds(x, startY + rowStep * 2, w, 20).build());
    }

    private void buildCavesAndShaftsTab(int colLeft, int colRight, int colW, int startY, int rowStep) {
        // Left column: Side Caves
        this.addRenderableWidget(Button.builder(
                Component.literal("Side Caves: " + (cavesEnabled ? "ON" : "OFF")),
                b -> {
                    cavesEnabled = !cavesEnabled;
                    b.setMessage(Component.literal("Side Caves: " + (cavesEnabled ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY, colW, 20).build());

        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep, colW, 20,
                "Tunnel Width", "",
                0.04, 0.25, caveTunnelWidth, 2,
                val -> caveTunnelWidth = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 2, colW, 20,
                "Cavern Threshold", "",
                0.30, 0.90, caveCavernThreshold, 2,
                val -> caveCavernThreshold = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 3, colW, 20,
                "Outer Rock Margin", " blk",
                2.0, 32.0, caveOuterMargin, 0,
                val -> caveOuterMargin = Math.round(val)
        ));

        // Right column: Vertical Shafts
        this.addRenderableWidget(Button.builder(
                Component.literal("Vertical Shafts: " + (shaftsEnabled ? "ON" : "OFF")),
                b -> {
                    shaftsEnabled = !shaftsEnabled;
                    b.setMessage(Component.literal("Vertical Shafts: " + (shaftsEnabled ? "ON" : "OFF")));
                }
        ).bounds(colRight, startY, colW, 20).build());

        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep, colW, 20,
                "Shaft Grid Spacing", " blk",
                24.0, 160.0, shaftSpacing, 0,
                val -> shaftSpacing = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 2, colW, 20,
                "Shaft Chance", "",
                0.0, 1.0, shaftChance, 2,
                val -> shaftChance = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 3, colW, 20,
                "Shaft Radius", " blk",
                2.0, 12.0, shaftRadius, 1,
                val -> shaftRadius = val
        ));
        this.addRenderableWidget(Button.builder(
                Component.literal("Walkable Spiral Ramp: " + (shaftSpiralRamp ? "ON" : "OFF")),
                b -> {
                    shaftSpiralRamp = !shaftSpiralRamp;
                    b.setMessage(Component.literal("Walkable Spiral Ramp: " + (shaftSpiralRamp ? "ON" : "OFF")));
                }
        ).bounds(colRight, startY + rowStep * 4, colW, 20).build());
    }

    private void buildLightingTab(int colLeft, int colRight, int colW, int startY, int rowStep) {
        // Left column: Visual Sun Shafts & Particles
        this.addRenderableWidget(Button.builder(
                Component.literal("Light Shafts Pillar: " + (lightEnabled ? "ON" : "OFF")),
                b -> {
                    lightEnabled = !lightEnabled;
                    b.setMessage(Component.literal("Light Shafts Pillar: " + (lightEnabled ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY, colW, 20).build());

        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep, colW, 20,
                "Beam Brightness", "",
                0.0, 2.0, lightIntensity, 2,
                val -> lightIntensity = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 2, colW, 20,
                "Sun Shaft Count", "",
                0.0, 24.0, lightShaftCount, 0,
                val -> lightShaftCount = (int) Math.round(val)
        ));
        this.addRenderableWidget(Button.builder(
                Component.literal("Cliff Wall Glow Curtain: " + (lightWallRimGlow ? "ON" : "OFF")),
                b -> {
                    lightWallRimGlow = !lightWallRimGlow;
                    b.setMessage(Component.literal("Cliff Wall Glow Curtain: " + (lightWallRimGlow ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY + rowStep * 3, colW, 20).build());
        this.addRenderableWidget(Button.builder(
                Component.literal("Floating Abyss Motes: " + (lightMotes ? "ON" : "OFF")),
                b -> {
                    lightMotes = !lightMotes;
                    b.setMessage(Component.literal("Floating Abyss Motes: " + (lightMotes ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY + rowStep * 4, colW, 20).build());

        // Right column: Worldgen Block Lights
        this.addRenderableWidget(Button.builder(
                Component.literal("Cliff Block Lights: " + (wallLightEnabled ? "ON" : "OFF")),
                b -> {
                    wallLightEnabled = !wallLightEnabled;
                    b.setMessage(Component.literal("Cliff Block Lights: " + (wallLightEnabled ? "ON" : "OFF")));
                }
        ).bounds(colRight, startY, colW, 20).build());

        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep, colW, 20,
                "Cliff Light Level", "",
                1.0, 15.0, wallLightLevel, 0,
                val -> wallLightLevel = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 2, colW, 20,
                "Cliff Light Spacing", " blk",
                3.0, 24.0, wallLightSpacing, 0,
                val -> wallLightSpacing = (int) Math.round(val)
        ));
        this.addRenderableWidget(Button.builder(
                Component.literal("Cave Block Lights: " + (caveLightEnabled ? "ON" : "OFF")),
                b -> {
                    caveLightEnabled = !caveLightEnabled;
                    b.setMessage(Component.literal("Cave Block Lights: " + (caveLightEnabled ? "ON" : "OFF")));
                }
        ).bounds(colRight, startY + rowStep * 3, colW, 20).build());
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 4, colW, 20,
                "Cave Light Level", "",
                1.0, 15.0, caveLightLevel, 0,
                val -> caveLightLevel = (int) Math.round(val)
        ));
    }

    private void buildCloudsTab(int colLeft, int colRight, int colW, int startY, int rowStep) {
        // Left column: Hybrid Cloud Toggles
        this.addRenderableWidget(Button.builder(
                Component.literal("Pit Clouds: " + (cloudsEnabled ? "ON" : "OFF")),
                b -> {
                    cloudsEnabled = !cloudsEnabled;
                    b.setMessage(Component.literal("Pit Clouds: " + (cloudsEnabled ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY, colW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Soft Mist Veils: " + (cloudsSoftVeil ? "ON" : "OFF")),
                b -> {
                    cloudsSoftVeil = !cloudsSoftVeil;
                    b.setMessage(Component.literal("Soft Mist Veils: " + (cloudsSoftVeil ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY + rowStep, colW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("3D Voxel Clouds: " + (clouds3dEnabled ? "ON" : "OFF")),
                b -> {
                    clouds3dEnabled = !clouds3dEnabled;
                    b.setMessage(Component.literal("3D Voxel Clouds: " + (clouds3dEnabled ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY + rowStep * 2, colW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Depth Layer Tint: " + (cloudsDepthTint ? "ON" : "OFF")),
                b -> {
                    cloudsDepthTint = !cloudsDepthTint;
                    b.setMessage(Component.literal("Depth Layer Tint: " + (cloudsDepthTint ? "ON" : "OFF")));
                }
        ).bounds(colLeft, startY + rowStep * 3, colW, 20).build());

        // Right column: Density, Spacing, Shader Brightness & Speed
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY, colW, 20,
                "Layer Spacing", " blk",
                60.0, 512.0, cloudsLayerSpacing, 0,
                val -> cloudsLayerSpacing = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep, colW, 20,
                "Cloud Opacity", "",
                0.05, 1.0, cloudsOpacity, 2,
                val -> cloudsOpacity = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 2, colW, 20,
                "Brightness", "x",
                0.30, 1.50, cloudsBrightness, 2,
                val -> cloudsBrightness = val
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 3, colW, 20,
                "Drift Speed", "x",
                0.0, 4.0, cloudsSpeed, 2,
                val -> cloudsSpeed = val
        ));
    }

    private void buildPortalsAndLodTab(int colLeft, int colRight, int colW, int startY, int rowStep) {
        // Left column: 8-Layer Portal Loading & Horizon View Area
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY, colW, 20,
                "Portal Load Radius", " ch",
                2.0, 64.0, portalChunkLoadRadius, 0,
                val -> portalChunkLoadRadius = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep, colW, 20,
                "Portal View Window", " ch",
                16.0, 1024.0, portalViewRadiusChunks, 0,
                val -> portalViewRadiusChunks = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 2, colW, 20,
                "Portal Max Dist", " blk",
                256.0, 16384.0, portalRenderRangeBlocks, 0,
                val -> portalRenderRangeBlocks = Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colLeft, startY + rowStep * 3, colW, 20,
                "Max Portal Layers", "",
                1.0, 8.0, portalMaxLayers, 0,
                val -> portalMaxLayers = (int) Math.round(val)
        ));

        // Right column: Abyss Server -> Voxy LOD Streaming
        this.addRenderableWidget(Button.builder(
                Component.literal("Server LOD Stream: " + (lodStreamingEnabled ? "ON" : "OFF")),
                b -> {
                    lodStreamingEnabled = !lodStreamingEnabled;
                    b.setMessage(Component.literal("Server LOD Stream: " + (lodStreamingEnabled ? "ON" : "OFF")));
                }
        ).bounds(colRight, startY, colW, 20).build());

        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep, colW, 20,
                "LOD Sync Radius", " ch",
                8.0, 128.0, lodSyncRadiusChunks, 0,
                val -> lodSyncRadiusChunks = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 2, colW, 20,
                "LOD Chunks/Tick", "",
                1.0, 24.0, lodChunksPerTick, 0,
                val -> lodChunksPerTick = (int) Math.round(val)
        ));
        this.addRenderableWidget(new DoubleSlider(
                colRight, startY + rowStep * 3, colW, 20,
                "LOD Layer Depth", "",
                1.0, 7.0, lodMaxLayersAhead, 0,
                val -> lodMaxLayersAhead = (int) Math.round(val)
        ));
        this.addRenderableWidget(Button.builder(
                Component.literal("Auto-Gen Far Chunks: " + (lodAutoGenerate ? "ON" : "OFF")),
                b -> {
                    lodAutoGenerate = !lodAutoGenerate;
                    b.setMessage(Component.literal("Auto-Gen Far Chunks: " + (lodAutoGenerate ? "ON" : "OFF")));
                }
        ).bounds(colRight, startY + rowStep * 4, colW, 20).build());
    }

    private void commitToConfig() {
        Config.BASE_RADIUS = Math.round(baseRadius * 10.0) / 10.0;
        Config.LAYER_2_WIDEN = Math.round(layer2Widen * 100.0) / 100.0;
        Config.WALL_SHELL_THICKNESS = Math.round(wallShellThickness);
        Config.RIM_HEIGHT = Math.round(rimHeight);
        Config.RIM_WIDTH = Math.round(rimWidth);
        Config.LEDGE_STEP = ledgeStep;
        Config.SEAM_BLEND_HALF_HEIGHT = seamBlendHalfHeight;
        Config.OVERWORLD_DEEP_OCEAN = overworldDeepOcean;
        Config.DISABLE_VANILLA_STRUCTURES = disableVanillaStructures;

        if (parent instanceof CreateWorldScreen createWorldScreen) {
            AbyssClient.applyOverworldBiomePreset(createWorldScreen.getUiState(), overworldDeepOcean);
            createWorldScreen.getUiState().setGenerateStructures(!disableVanillaStructures);
            if (disableVanillaStructures) {
                createWorldScreen.getUiState().setBonusChest(false);
            }
        }

        Config.UPSIDE_DOWN_FOREST_ENABLED = forestEnabled;
        Config.UPSIDE_DOWN_FOREST_TREE_COUNT = forestTreeCount;
        Config.UPSIDE_DOWN_FOREST_BRIDGES = forestBridges;

        Config.CAVES_ENABLED = cavesEnabled;
        Config.CAVE_TUNNEL_WIDTH = Math.round(caveTunnelWidth * 100.0) / 100.0;
        Config.CAVE_CAVERN_THRESHOLD = Math.round(caveCavernThreshold * 100.0) / 100.0;
        Config.CAVE_OUTER_MARGIN = Math.round(caveOuterMargin);

        Config.SHAFTS_ENABLED = shaftsEnabled;
        Config.SHAFT_SPACING = shaftSpacing;
        Config.SHAFT_CHANCE = Math.round(shaftChance * 100.0) / 100.0;
        Config.SHAFT_RADIUS = Math.round(shaftRadius * 10.0) / 10.0;
        Config.SHAFT_SPIRAL_RAMP = shaftSpiralRamp;

        Config.LIGHT_ENABLED = lightEnabled;
        Config.LIGHT_INTENSITY = Math.round(lightIntensity * 100.0) / 100.0;
        Config.LIGHT_SHAFT_COUNT = lightShaftCount;
        Config.LIGHT_WALL_RIM_GLOW = lightWallRimGlow;
        Config.LIGHT_MOTES = lightMotes;
        Config.WALL_LIGHT_ENABLED = wallLightEnabled;
        Config.WALL_LIGHT_LEVEL = wallLightLevel;
        Config.WALL_LIGHT_SPACING = wallLightSpacing;
        Config.CAVE_LIGHT_ENABLED = caveLightEnabled;
        Config.CAVE_LIGHT_LEVEL = caveLightLevel;
        Config.CAVE_LIGHT_SPACING = caveLightSpacing;

        Config.CLOUDS_ENABLED = cloudsEnabled;
        Config.CLOUDS_SOFT_VEIL = cloudsSoftVeil;
        Config.CLOUDS_3D_ENABLED = clouds3dEnabled;
        Config.CLOUDS_LAYER_SPACING = cloudsLayerSpacing;
        Config.CLOUDS_OPACITY = Math.round(cloudsOpacity * 100.0) / 100.0;
        Config.CLOUDS_BRIGHTNESS = Math.round(cloudsBrightness * 100.0) / 100.0;
        Config.CLOUDS_SPEED = Math.round(cloudsSpeed * 100.0) / 100.0;
        Config.CLOUDS_DEPTH_TINT = cloudsDepthTint;

        Config.PORTAL_CHUNK_LOAD_RADIUS = portalChunkLoadRadius;
        Config.PORTAL_VIEW_RADIUS_CHUNKS = portalViewRadiusChunks;
        Config.PORTAL_RENDER_RANGE_BLOCKS = portalRenderRangeBlocks;
        Config.PORTAL_MAX_LAYERS = portalMaxLayers;

        Config.LOD_SERVER_STREAMING_ENABLED = lodStreamingEnabled;
        Config.LOD_SYNC_RADIUS_CHUNKS = lodSyncRadiusChunks;
        Config.LOD_CHUNKS_PER_TICK = lodChunksPerTick;
        Config.LOD_AUTO_GENERATE = lodAutoGenerate;
        Config.LOD_MAX_LAYERS_AHEAD = lodMaxLayersAhead;

        Config.saveConfig();
        AbyssClient.applyClientPortalConfig();
        AbyssLodClient.pushConfigToServerIfConnected();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 8, 0xFFFFFF);

        if (activeTab == 0) {
            int centerX = this.width / 2;
            graphics.drawString(this.font, "Exact R:", centerX + 6, 80, 0xCCCCCC);

            int mouthDiameter = (int) Math.round(baseRadius * 2.0);
            int layer2VaultDiameter = (int) Math.round(baseRadius * (1.15 + layer2Widen * 1.45) * 2.0);
            String summary = String.format(Locale.ROOT,
                    "Mouth Diameter: %d blocks  |  Layer 2 Cave Vault Diameter: %d blocks  |  Total Depth: 7,168 blocks",
                    mouthDiameter, layer2VaultDiameter);
            graphics.drawCenteredString(this.font, summary, centerX, 198, 0x80FF9E);
        } else if (activeTab == 4) {
            int centerX = this.width / 2;
            String mode = !cloudsEnabled ? "Disabled"
                    : (cloudsSoftVeil && clouds3dEnabled ? "Hybrid (Soft Mist Veils + 3D Voxel Clouds)"
                    : (cloudsSoftVeil ? "Soft Mist Veils Only"
                    : (clouds3dEnabled ? "3D Voxel Clouds Only" : "None Selected")));
            int decksPerLayer = Math.max(1, (int) Math.round(1024.0 / Math.max(60, cloudsLayerSpacing)));
            String cloudSummary = mode + "  |  ~" + decksPerLayer + " decks per layer";
            graphics.drawCenteredString(this.font, cloudSummary, centerX, 198, 0x80E5FF);
        } else if (activeTab == 5) {
            int centerX = this.width / 2;
            String voxyState = VoxyClientBridge.isAvailable()
                    ? ("Voxy Active | Streamed LOD Columns: " + AbyssLodClient.getReceivedColumnsCount())
                    : "Voxy Not Installed (Real portal chunks only)";
            graphics.drawCenteredString(this.font, voxyState, centerX, 198, 0x80FF9E);
        }

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    private static final class DoubleSlider extends AbstractSliderButton {
        private final String label;
        private final String suffix;
        private final double min;
        private final double max;
        private final int decimals;
        private final DoubleConsumer onChange;

        DoubleSlider(int x, int y, int width, int height,
                     String label, String suffix,
                     double min, double max, double current, int decimals,
                     DoubleConsumer onChange) {
            super(x, y, width, height, Component.empty(),
                    Mth.clamp((current - min) / Math.max(1.0E-6, max - min), 0.0, 1.0));
            this.label = label;
            this.suffix = suffix;
            this.min = min;
            this.max = max;
            this.decimals = decimals;
            this.onChange = onChange;
            updateMessage();
        }

        void setFromExternalValue(double val) {
            this.value = Mth.clamp((val - min) / Math.max(1.0E-6, max - min), 0.0, 1.0);
            updateMessage();
        }

        private double currentValue() {
            return Mth.lerp(this.value, min, max);
        }

        @Override
        protected void updateMessage() {
            double v = currentValue();
            String fmt = (decimals <= 0)
                    ? String.valueOf(Math.round(v))
                    : String.format(Locale.ROOT, "%." + decimals + "f", v);
            this.setMessage(Component.literal(label + ": " + fmt + suffix));
        }

        @Override
        protected void applyValue() {
            onChange.accept(currentValue());
        }
    }
}
