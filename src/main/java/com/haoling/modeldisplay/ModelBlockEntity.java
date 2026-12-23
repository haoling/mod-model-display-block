package com.haoling.modeldisplay;

import java.util.ArrayList;
import java.util.List;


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
    /** Collision boxes in 1/16 block, relative to this block's origin corner: {x1,y1,z1,x2,y2,z2}. May reach into neighbors. */
    private List<int[]> boxes = new ArrayList<>();
    /** Offsets (from this block) of the collider blocks this placement owns. */
    private List<int[]> colliders = new ArrayList<>();
    private final java.util.Map<Long, VoxelShape> shapes = new java.util.HashMap<>();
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
        rebuild();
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
        rebuild();
    }

    public int offsetX() { return ox; }
    public int offsetY() { return oy; }
    public int offsetZ() { return oz; }

    public void setOffset(int x, int y, int z) {
        ox = x;
        oy = y;
        oz = z;
        rebuild();
    }

    public void setFrame(int w, int d, int h) {
        fw = w;
        fd = d;
        fh = h;
        rebuild();
    }

    /** Back to frame-only display (the frame size stays). */
    public void clearModel() {
        model = "";
        collision = COLLISION_BOX;
        rebuild();
    }

    public void setRotation(int r) {
        rotation = r & 3;
        rebuild();
    }

    /** Server side: sets everything and sends the update to clients. */
    public void configure(String model, float scale, int collision) {
        this.model = model;
        this.scale = scale;
        this.collision = collision;
        rebuild();
    }

    private void changed() {
        shapes.clear();
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public VoxelShape collisionShape() {
        return shapeForOffset(0, 0, 0);
    }

    /** Collision of the cell at (dx,dy,dz) blocks from this one: the boxes clipped to that cell. */
    public VoxelShape shapeForOffset(int dx, int dy, int dz) {
        long key = ((long) (dx + 64) << 16) | ((long) (dy + 64) << 8) | (dz + 64);
        VoxelShape s = shapes.get(key);
        if (s == null) {
            s = Shapes.empty();
            if (collision != COLLISION_NONE) {
                for (int[] b : boxes) {
                    int x1 = Math.max(b[0] - dx * 16, 0), x2 = Math.min(b[3] - dx * 16, 16);
                    int y1 = Math.max(b[1] - dy * 16, 0), y2 = Math.min(b[4] - dy * 16, 16);
                    int z1 = Math.max(b[2] - dz * 16, 0), z2 = Math.min(b[5] - dz * 16, 16);
                    if (x1 >= x2 || y1 >= y2 || z1 >= z2) continue;
                    s = Shapes.or(s, Shapes.box(x1 / 16.0, y1 / 16.0, z1 / 16.0, x2 / 16.0, y2 / 16.0, z2 / 16.0));
                }
                s = s.optimize();
            }
            shapes.put(key, s);
        }
        return s;
    }

    /** Server side: recompute collision boxes from the frame / model files and sync the collider blocks. */
    public void rebuild() {
        List<int[]> nb = new ArrayList<>();
        var fb = frameShape().bounds();
        int[] frameBox = {(int) Math.round(fb.minX * 16), (int) Math.round(fb.minY * 16), (int) Math.round(fb.minZ * 16),
                (int) Math.round(fb.maxX * 16), (int) Math.round(fb.maxY * 16), (int) Math.round(fb.maxZ * 16)};
        com.haoling.modeldisplay.model.ObjModel m = null;
        if (!model.isEmpty()) {
            try {
                java.nio.file.Path f = com.haoling.modeldisplay.model.ModelFiles.find(ModelDisplayMod.modelsDir(), model);
                if (f != null) m = com.haoling.modeldisplay.model.ModelFiles.load(f);
            } catch (java.io.IOException | RuntimeException ignored) {
                // falls back to the frame box
            }
        }
        if (m == null || collision == COLLISION_BOX) {
            if (m != null) {
                var tf = new com.haoling.modeldisplay.model.ModelTransform(m, scale, rotation, originShiftX(), oy, originShiftZ());
                float[] mn = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, mx = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
                float[] t = new float[3];
                for (int xi = 0; xi < 2; xi++) for (int yi = 0; yi < 2; yi++) for (int zi = 0; zi < 2; zi++) {
                    tf.apply(xi == 0 ? m.min[0] : m.max[0], yi == 0 ? m.min[1] : m.max[1], zi == 0 ? m.min[2] : m.max[2], t, 0);
                    for (int d = 0; d < 3; d++) { mn[d] = Math.min(mn[d], t[d]); mx[d] = Math.max(mx[d], t[d]); }
                }
                nb.add(new int[]{Math.round(mn[0] * 16), Math.round(mn[1] * 16), Math.round(mn[2] * 16),
                        Math.max(Math.round(mx[0] * 16), Math.round(mn[0] * 16) + 1),
                        Math.max(Math.round(mx[1] * 16), Math.round(mn[1] * 16) + 1),
                        Math.max(Math.round(mx[2] * 16), Math.round(mn[2] * 16) + 1)});
            } else {
                nb.add(frameBox);
            }
        } else if (collision == COLLISION_VOXEL) {
            nb = com.haoling.modeldisplay.model.Voxelizer.boxes16(m,
                    new com.haoling.modeldisplay.model.ModelTransform(m, scale, rotation, originShiftX(), oy, originShiftZ()));
        }
        boxes = nb;
        changed();
        syncColliders();
    }

    public int boxCount() {
        return boxes.size();
    }

    /** Places invisible collider blocks in neighboring cells that the collision boxes reach into. */
    private void syncColliders() {
        if (level == null || level.isClientSide) return;
        java.util.Set<Long> wanted = new java.util.HashSet<>();
        List<int[]> offs = new ArrayList<>();
        if (collision != COLLISION_NONE) {
            for (int[] b : boxes) {
                int cx1 = Math.floorDiv(b[0], 16), cx2 = Math.floorDiv(b[3] - 1, 16);
                int cy1 = Math.floorDiv(b[1], 16), cy2 = Math.floorDiv(b[4] - 1, 16);
                int cz1 = Math.floorDiv(b[2], 16), cz2 = Math.floorDiv(b[5] - 1, 16);
                for (int x = cx1; x <= cx2; x++) for (int y = cy1; y <= cy2; y++) for (int z = cz1; z <= cz2; z++) {
                    if (x == 0 && y == 0 && z == 0) continue;
                    if (offs.size() >= 512) break;
                    if (wanted.add(((long) (x + 64) << 16) | ((long) (y + 64) << 8) | (z + 64))) offs.add(new int[]{x, y, z});
                }
            }
        }
        // remove old colliders that are no longer wanted
        for (int[] o : colliders) {
            long key = ((long) (o[0] + 64) << 16) | ((long) (o[1] + 64) << 8) | (o[2] + 64);
            if (!wanted.contains(key)) removeCollider(worldPosition.offset(o[0], o[1], o[2]));
        }
        List<int[]> placed = new ArrayList<>();
        for (int[] o : offs) {
            BlockPos p = worldPosition.offset(o[0], o[1], o[2]);
            var st = level.getBlockState(p);
            boolean ours = st.is(ModelDisplayMod.COLLIDER_BLOCK.get())
                    && level.getBlockEntity(p) instanceof ColliderBlockEntity c && c.master().equals(worldPosition);
            if (ours) {
                placed.add(o);
            } else if (st.isAir()) {
                level.setBlock(p, ModelDisplayMod.COLLIDER_BLOCK.get().defaultBlockState(), 3);
                if (level.getBlockEntity(p) instanceof ColliderBlockEntity c) c.setMaster(worldPosition);
                placed.add(o);
            } // occupied by something else: that cell stays without collision
        }
        colliders = placed;
        setChanged();
    }

    private void removeCollider(BlockPos p) {
        if (level.getBlockState(p).is(ModelDisplayMod.COLLIDER_BLOCK.get())
                && level.getBlockEntity(p) instanceof ColliderBlockEntity c && c.master().equals(worldPosition)) {
            level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /** Called when the placement block is removed. */
    public void removeAllColliders() {
        if (level == null || level.isClientSide) return;
        for (int[] o : colliders) removeCollider(worldPosition.offset(o[0], o[1], o[2]));
        colliders = new ArrayList<>();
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
        tag.putIntArray("Boxes16", flat);
        int[] co = new int[colliders.size() * 3];
        for (int i = 0; i < colliders.size(); i++) System.arraycopy(colliders.get(i), 0, co, i * 3, 3);
        tag.putIntArray("Colliders", co);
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
        int[] flat = tag.getIntArray("Boxes16");
        boxes = new ArrayList<>();
        for (int i = 0; i + 5 < flat.length; i += 6) {
            boxes.add(new int[]{flat[i], flat[i + 1], flat[i + 2], flat[i + 3], flat[i + 4], flat[i + 5]});
        }
        int[] co = tag.getIntArray("Colliders");
        colliders = new ArrayList<>();
        for (int i = 0; i + 2 < co.length; i += 3) colliders.add(new int[]{co[i], co[i + 1], co[i + 2]});
        shapes.clear();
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
