package com.haoling.modeldisplay;

import java.util.ArrayList;
import java.util.List;

import com.haoling.modeldisplay.model.Voxelizer;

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

public class ModelBlockEntity extends BlockEntity {
    public static final int ORIGIN_CENTER = 0;
    public static final int ORIGIN_CORNER = 1;
    public static final int COLLISION_NONE = 0;
    public static final int COLLISION_BOX = 1;
    public static final int COLLISION_VOXEL = 2;

    private String model = "";
    private float scale = 1f;
    private int rotation = 0;
    private int collision = COLLISION_VOXEL;
    /** Collision boxes in 1/8 block cells: {x1,y1,z1,x2,y2,z2}. */
    private List<int[]> boxes = new ArrayList<>();
    private VoxelShape shape;
    /** Frame size in 1/16 block: width (x), depth (z), height (y), before rotation. */
    private int fw = 16, fd = 16, fh = 16;
    /** Offset of the frame/model origin from the block center (floor), 1/16 block, model space: x right, y up, z front. */
    private int ox, oy, oz;
    /** Where the model origin sits: ORIGIN_CORNER = front-left-bottom corner of the frame (OpenSCAD cube default), ORIGIN_CENTER = bottom center. */
    private int originMode = ORIGIN_CORNER;

    public ModelBlockEntity(BlockPos pos, BlockState state) {
        super(ModelDisplayMod.MODEL_BE.get(), pos, state);
    }

    public String model() { return model; }
    public float scale() { return scale; }
    public int rotation() { return rotation; }
    public int collision() { return collision; }
    public int frameWidth() { return fw; }
    public int frameDepth() { return fd; }
    public int frameHeight() { return fh; }
    public int originMode() { return originMode; }

    public void setOriginMode(int m) {
        originMode = m;
        changed();
    }

    /** Frame bounds in model space (x right, z front), 1/16 block, relative to the model origin. */
    public int frameMinX() { return originMode == ORIGIN_CORNER ? 0 : -fw / 2; }
    public int frameMaxX() { return frameMinX() + fw; }
    public int frameMaxZ() { return originMode == ORIGIN_CORNER ? 0 : fd / 2; }
    public int frameMinZ() { return frameMaxZ() - fd; }

    /** Model origin relative to the block center / floor, 1/16 block, including the user offset. */
    public int originShiftX() { return (originMode == ORIGIN_CORNER ? -8 : 0) + ox; }
    public int originShiftZ() { return (originMode == ORIGIN_CORNER ? 8 : 0) + oz; }

    /** Pushes the frame against block faces: dx -1 left / 1 right, dz -1 back / 1 front, 0 centered on that axis. */
    public void alignFrame(int dx, int dz) {
        int baseX = originMode == ORIGIN_CORNER ? -8 : 0, baseZ = originMode == ORIGIN_CORNER ? 8 : 0;
        int tx = dx < 0 ? -8 - frameMinX() : dx > 0 ? 8 - frameMaxX() : -(frameMinX() + frameMaxX()) / 2;
        int tz = dz < 0 ? -8 - frameMinZ() : dz > 0 ? 8 - frameMaxZ() : -(frameMinZ() + frameMaxZ()) / 2;
        ox = tx - baseX;
        oz = tz - baseZ;
        changed();
    }

    public int offsetX() { return ox; }
    public int offsetY() { return oy; }
    public int offsetZ() { return oz; }

    public void setOffset(int x, int y, int z) {
        ox = x;
        oy = y;
        oz = z;
        changed();
    }

    public void setFrame(int w, int d, int h) {
        fw = w;
        fd = d;
        fh = h;
        changed();
    }

    /** Back to frame-only display (the frame size stays). */
    public void clearModel() {
        model = "";
        boxes = new ArrayList<>();
        collision = COLLISION_BOX;
        changed();
    }

    public void setRotation(int r) {
        rotation = r & 3;
        changed();
    }

    /** Server side: sets everything and sends the update to clients. */
    public void configure(String model, float scale, int collision, List<int[]> boxes) {
        this.model = model;
        this.scale = scale;
        this.collision = collision;
        this.boxes = boxes;
        changed();
    }

    private void changed() {
        shape = null;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public VoxelShape collisionShape() {
        if (shape == null) {
            if (collision == COLLISION_NONE) {
                shape = Shapes.empty();
            } else if (model.isEmpty()) {
                shape = frameShape();
            } else if (collision == COLLISION_BOX || boxes.isEmpty()) {
                shape = Shapes.block();
            } else {
                VoxelShape s = Shapes.empty();
                double h = 1.0 / Voxelizer.N;
                for (int[] b : boxes) {
                    s = Shapes.or(s, Shapes.box(b[0] * h, b[1] * h, b[2] * h, b[3] * h, b[4] * h, b[5] * h));
                }
                shape = s.optimize();
            }
        }
        return shape;
    }

    /** Frame footprint centered on the block, rotated by the placement. */
    public VoxelShape frameShape() {
        double sx = originShiftX() / 16.0, sz = originShiftZ() / 16.0;
        double[] xs = {sx + frameMinX() / 16.0, sx + frameMaxX() / 16.0};
        double[] zs = {sz + frameMinZ() / 16.0, sz + frameMaxZ() / 16.0};
        int cos = new int[]{1, 0, -1, 0}[rotation & 3], sin = new int[]{0, 1, 0, -1}[rotation & 3];
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (double x : xs) {
            for (double z : zs) {
                double px = x * cos - z * sin + 0.5, pz = x * sin + z * cos + 0.5;
                minX = Math.min(minX, px);
                maxX = Math.max(maxX, px);
                minZ = Math.min(minZ, pz);
                maxZ = Math.max(maxZ, pz);
            }
        }
        return Shapes.box(minX, oy / 16.0, minZ, maxX, oy / 16.0 + fh / 16.0, maxZ);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.saveAdditional(tag, lookup);
        tag.putString("Model", model);
        tag.putFloat("Scale", scale);
        tag.putInt("Rot", rotation);
        tag.putInt("Collision", collision);
        tag.putInt("FW", fw);
        tag.putInt("FD", fd);
        tag.putInt("FH", fh);
        tag.putInt("OM", originMode);
        tag.putInt("OX", ox);
        tag.putInt("OY", oy);
        tag.putInt("OZ", oz);
        int[] flat = new int[boxes.size() * 6];
        for (int i = 0; i < boxes.size(); i++) System.arraycopy(boxes.get(i), 0, flat, i * 6, 6);
        tag.putIntArray("Boxes", flat);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.loadAdditional(tag, lookup);
        model = tag.getString("Model");
        scale = tag.contains("Scale") ? tag.getFloat("Scale") : 1f;
        rotation = tag.getInt("Rot") & 3;
        fw = tag.contains("FW") ? tag.getInt("FW") : 16;
        fd = tag.contains("FD") ? tag.getInt("FD") : 16;
        fh = tag.contains("FH") ? tag.getInt("FH") : 16;
        originMode = tag.contains("OM") ? tag.getInt("OM") : ORIGIN_CENTER;
        ox = tag.getInt("OX");
        oy = tag.getInt("OY");
        oz = tag.getInt("OZ");
        collision = tag.contains("Collision") ? tag.getInt("Collision") : COLLISION_VOXEL;
        int[] flat = tag.getIntArray("Boxes");
        boxes = new ArrayList<>();
        for (int i = 0; i + 5 < flat.length; i += 6) {
            boxes.add(new int[]{flat[i], flat[i + 1], flat[i + 2], flat[i + 3], flat[i + 4], flat[i + 5]});
        }
        shape = null;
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
