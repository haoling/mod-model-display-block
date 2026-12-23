package com.haoling.modeldisplay;

import java.nio.file.Path;
import java.util.function.Supplier;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(ModelDisplayMod.MOD_ID)
public class ModelDisplayMod {
    public static final String MOD_ID = "modeldisplay";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);

    public static final DeferredBlock<ModelBlock> MODEL_BLOCK = BLOCKS.register("model_display",
            () -> new ModelBlock(BlockBehaviour.Properties.of().strength(1.0f).noOcclusion().forceSolidOn()));
    public static final DeferredItem<BlockItem> MODEL_ITEM = ITEMS.registerSimpleBlockItem("model_display", MODEL_BLOCK);
    public static final Supplier<BlockEntityType<ModelBlockEntity>> MODEL_BE = BLOCK_ENTITIES.register("model_display",
            () -> BlockEntityType.Builder.of(ModelBlockEntity::new, MODEL_BLOCK.get()).build(null));

    public static final DeferredBlock<ColliderBlock> COLLIDER_BLOCK = BLOCKS.register("model_collider",
            () -> new ColliderBlock(BlockBehaviour.Properties.of().strength(1.0f).noOcclusion().noLootTable()
                    .forceSolidOn().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final Supplier<BlockEntityType<ColliderBlockEntity>> COLLIDER_BE = BLOCK_ENTITIES.register("model_collider",
            () -> BlockEntityType.Builder.of(ColliderBlockEntity::new, COLLIDER_BLOCK.get()).build(null));

    public ModelDisplayMod(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(BuildCreativeModeTabContentsEvent.class, e -> {
            if (e.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) e.accept(MODEL_ITEM.get());
        });
    }

    /** Folder that holds the model files (server and client each read their own game directory). */
    public static Path modelsDir() {
        return FMLPaths.GAMEDIR.get().resolve("models");
    }
}
