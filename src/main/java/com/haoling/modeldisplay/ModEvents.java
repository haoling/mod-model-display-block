package com.haoling.modeldisplay;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = ModelDisplayMod.MOD_ID)
public final class ModEvents {
    private ModEvents() { }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent e) {
        ModelCommand.register(e.getDispatcher());
    }
}
