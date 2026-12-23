package com.haoling.modeldisplay.client;

import com.haoling.modeldisplay.ModelDisplayMod;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public final class ClientSetup {
    private ClientSetup() { }

    @EventBusSubscriber(modid = ModelDisplayMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void renderers(EntityRenderersEvent.RegisterRenderers e) {
            e.registerBlockEntityRenderer(ModelDisplayMod.MODEL_BE.get(), ModelBlockRenderer::new);
        }
    }

    @EventBusSubscriber(modid = ModelDisplayMod.MOD_ID, value = Dist.CLIENT)
    public static final class GameBus {
        @SubscribeEvent
        public static void commands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent e) {
            e.getDispatcher().register(net.minecraft.commands.Commands.literal("modeldisplay_cam")
                    .then(net.minecraft.commands.Commands.literal("save")
                            .then(net.minecraft.commands.Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                    .executes(c -> camRun(c.getSource(), () -> FixedCamera.save(
                                            com.mojang.brigadier.arguments.StringArgumentType.getString(c, "name"))))))
                    .then(net.minecraft.commands.Commands.literal("list").executes(c -> {
                        var m = FixedCamera.all();
                        c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                m.isEmpty() ? "カメラがありません" : String.join(", ", m.keySet())), false);
                        return m.size();
                    }))
                    .then(net.minecraft.commands.Commands.literal("shot")
                            .then(net.minecraft.commands.Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                    .executes(c -> camRun(c.getSource(), () -> {
                                        FixedCamera.shoot(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "name"), 0, 0);
                                        return "撮影します…";
                                    }))
                                    .then(net.minecraft.commands.Commands.argument("width", com.mojang.brigadier.arguments.IntegerArgumentType.integer(64, 4096))
                                            .then(net.minecraft.commands.Commands.argument("height", com.mojang.brigadier.arguments.IntegerArgumentType.integer(64, 4096))
                                                    .executes(c -> camRun(c.getSource(), () -> {
                                                        FixedCamera.shoot(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "name"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "width"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "height"));
                                                        return "撮影します…";
                                                    })))))));
            e.getDispatcher().register(net.minecraft.commands.Commands.literal("modeldisplay_reload").executes(c -> {
                ClientModelCache.clear();
                c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                        "モデルを再読み込みします（次の描画で読み直し）"), false);
                return 1;
            }));
        }

        private interface Job {
            String run() throws java.io.IOException;
        }

        private static int camRun(net.minecraft.commands.CommandSourceStack src, Job job) {
            try {
                String msg = job.run();
                src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(msg), false);
                return 1;
            } catch (java.io.IOException ex) {
                src.sendFailure(net.minecraft.network.chat.Component.literal(ex.getMessage()));
                return 0;
            }
        }

        @SubscribeEvent
        public static void framePre(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre e) {
            FixedCamera.onFramePre(e);
        }

        @SubscribeEvent
        public static void framePost(net.neoforged.neoforge.client.event.RenderFrameEvent.Post e) {
            FixedCamera.onFrame(e);
        }

        @SubscribeEvent
        public static void playerPre(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre e) {
            FixedCamera.onPlayerRender(e);
        }

        @SubscribeEvent
        public static void join(ClientPlayerNetworkEvent.LoggingIn e) {
            ClientModelCache.clear();
        }
    }
}
