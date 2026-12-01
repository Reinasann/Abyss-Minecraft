package com.abyss;

import com.abyss.lod.AbyssLodServer;
import com.abyss.world.AbyssPortals;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Live in-game {@code /abyss} commands for adjusting 8-layer portal loading/rendering
 * and inspecting or resyncing the Abyss Server -> Voxy LOD stream without restarting.
 */
public final class AbyssCommands {
    private AbyssCommands() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("abyss")
                    .then(Commands.literal("portal")
                            .requires(src -> src.getServer().isSingleplayer() || src.hasPermission(2))
                            .then(Commands.literal("loadRadius")
                                    .then(Commands.argument("chunks", IntegerArgumentType.integer(2, 64))
                                            .executes(ctx -> {
                                                int chunks = IntegerArgumentType.getInteger(ctx, "chunks");
                                                Config.PORTAL_CHUNK_LOAD_RADIUS = chunks;
                                                Config.saveConfig();
                                                AbyssPortals.applyServerPortalConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss] Portal chunk load radius set to §f" + chunks + " chunks"), true);
                                                return 1;
                                            })))
                            .then(Commands.literal("viewRadius")
                                    .then(Commands.argument("chunks", IntegerArgumentType.integer(16, 1024))
                                            .executes(ctx -> {
                                                int chunks = IntegerArgumentType.getInteger(ctx, "chunks");
                                                Config.PORTAL_VIEW_RADIUS_CHUNKS = chunks;
                                                Config.saveConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss] Portal rendered view window set to §f" + chunks + " chunks"), true);
                                                return 1;
                                            })))
                            .then(Commands.literal("renderRange")
                                    .then(Commands.argument("blocks", DoubleArgumentType.doubleArg(256.0, 32768.0))
                                            .executes(ctx -> {
                                                double blocks = DoubleArgumentType.getDouble(ctx, "blocks");
                                                Config.PORTAL_RENDER_RANGE_BLOCKS = blocks;
                                                Config.saveConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss] Portal max render range set to §f" + (int) blocks + " blocks"), true);
                                                return 1;
                                            })))
                            .then(Commands.literal("maxLayers")
                                    .then(Commands.argument("layers", IntegerArgumentType.integer(1, 8))
                                            .executes(ctx -> {
                                                int layers = IntegerArgumentType.getInteger(ctx, "layers");
                                                Config.PORTAL_MAX_LAYERS = layers;
                                                Config.saveConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss] Max simultaneous portal layers set to §f" + layers), true);
                                                return 1;
                                            }))))
                    .then(Commands.literal("lod")
                            .then(Commands.literal("status")
                                    .executes(ctx -> {
                                        ServerPlayer player = ctx.getSource().getPlayer();
                                        String status = AbyssLodServer.getStatusSummary(player);
                                        ctx.getSource().sendSuccess(() -> Component.literal("§6[Abyss LOD] §f" + status), false);
                                        return 1;
                                    }))
                            .then(Commands.literal("resync")
                                    .executes(ctx -> {
                                        ServerPlayer player = ctx.getSource().getPlayer();
                                        if (player != null) {
                                            AbyssLodServer.resyncPlayer(ctx.getSource().getServer(), player);
                                            ctx.getSource().sendSuccess(() -> Component.literal(
                                                    "§a[Abyss LOD] Restarted LOD stream for " + player.getGameProfile().getName()), false);
                                        } else {
                                            AbyssLodServer.resyncAll(ctx.getSource().getServer());
                                            ctx.getSource().sendSuccess(() -> Component.literal(
                                                    "§a[Abyss LOD] Restarted LOD stream for all players"), true);
                                        }
                                        return 1;
                                    }))
                            .then(Commands.literal("enabled")
                                    .requires(src -> src.getServer().isSingleplayer() || src.hasPermission(2))
                                    .then(Commands.argument("value", BoolArgumentType.bool())
                                            .executes(ctx -> {
                                                boolean enabled = BoolArgumentType.getBool(ctx, "value");
                                                Config.LOD_SERVER_STREAMING_ENABLED = enabled;
                                                Config.saveConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss LOD] Server LOD streaming set to §f" + enabled), true);
                                                return 1;
                                            })))
                            .then(Commands.literal("radius")
                                    .requires(src -> src.getServer().isSingleplayer() || src.hasPermission(2))
                                    .then(Commands.argument("chunks", IntegerArgumentType.integer(8, 128))
                                            .executes(ctx -> {
                                                int chunks = IntegerArgumentType.getInteger(ctx, "chunks");
                                                Config.LOD_SYNC_RADIUS_CHUNKS = chunks;
                                                Config.saveConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss LOD] Server LOD sync radius set to §f" + chunks + " chunks"), true);
                                                return 1;
                                            })))
                            .then(Commands.literal("chunksPerTick")
                                    .requires(src -> src.getServer().isSingleplayer() || src.hasPermission(2))
                                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 32))
                                            .executes(ctx -> {
                                                int count = IntegerArgumentType.getInteger(ctx, "count");
                                                Config.LOD_CHUNKS_PER_TICK = count;
                                                Config.saveConfig();
                                                AbyssLodServer.broadcastPortalConfig(ctx.getSource().getServer());
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Abyss LOD] Server LOD rate set to §f" + count + " chunks/tick"), true);
                                                return 1;
                                            }))))
            );
        });
    }
}
