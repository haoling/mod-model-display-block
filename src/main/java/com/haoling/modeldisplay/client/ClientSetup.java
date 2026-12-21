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
        public static void join(ClientPlayerNetworkEvent.LoggingIn e) {
            ClientModelCache.clear();
        }
    }
}
