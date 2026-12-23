package com.haoling.modeldisplay.model;

/** Fits an OBJ into one block (base on the floor, centered) and applies scale and quarter-turn rotation. */
public final class ModelTransform {
    private final float cx, cz, y0, k, cos, sin;
    /** Placement offset in blocks (model space: x right, y up, z front). */
    private final float ox, oy, oz;

    public ModelTransform(ObjModel m, float scale, int rot) {
        this(m, scale, rot, 0, 0, 0);
    }

    /** Offsets are in 1/16 block and only apply to real-size (3MF) models, like the frame. */
    public ModelTransform(ObjModel m, float scale, int rot, int offX, int offY, int offZ) {
        ox = m.blockUnits ? offX / 16f : 0;
        oy = m.blockUnits ? offY / 16f : 0;
        oz = m.blockUnits ? offZ / 16f : 0;
        if (m.blockUnits) { // real size: origin stays where the author put it (footprint center, floor)
            cx = 0;
            cz = 0;
            y0 = 0;
            k = 1;
        } else {
            cx = (m.min[0] + m.max[0]) / 2f;
            cz = (m.min[2] + m.max[2]) / 2f;
            y0 = m.min[1];
            float ext = Math.max(m.max[0] - m.min[0], Math.max(m.max[1] - m.min[1], m.max[2] - m.min[2]));
            k = ext > 0 ? scale / ext : scale;
        }
        double a = Math.toRadians(90.0 * rot);
        cos = (float) Math.round(Math.cos(a));
        sin = (float) Math.round(Math.sin(a));
    }

    /** Writes the block-space position of the model-space point (x,y,z) to out[o..o+2]. */
    public void apply(float x, float y, float z, float[] out, int o) {
        float px = (x - cx) * k + ox;
        float py = (y - y0) * k + oy;
        float pz = (z - cz) * k + oz;
        out[o] = px * cos - pz * sin + 0.5f;
        out[o + 1] = py;
        out[o + 2] = px * sin + pz * cos + 0.5f;
    }
}
