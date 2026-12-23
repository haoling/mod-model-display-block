package com.haoling.modeldisplay;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Remembers which placement block owns this invisible collider. */
public class ColliderBlockEntity extends BlockEntity {
    private BlockPos master = BlockPos.ZERO;

    public ColliderBlockEntity(BlockPos pos, BlockState state) {
        super(ModelDisplayMod.COLLIDER_BE.get(), pos, state);
    }

    public BlockPos master() {
        return master;
    }

    public void setMaster(BlockPos p) {
        master = p;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public VoxelShape shape() {
        if (level != null && level.getBlockEntity(master) instanceof ModelBlockEntity be) {
            return be.shapeForOffset(worldPosition.getX() - master.getX(), worldPosition.getY() - master.getY(),
                    worldPosition.getZ() - master.getZ());
        }
        return Shapes.empty();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.saveAdditional(tag, lookup);
        tag.putLong("Master", master.asLong());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.loadAdditional(tag, lookup);
        master = BlockPos.of(tag.getLong("Master"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        return saveWithoutMetadata(lookup);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
