package com.haoling.modeldisplay.model;

/** Fits an OBJ into one block (base on the floor, centered) and applies scale and quarter-turn rotation. */
public final class ModelTransform {
    private final float cx, cz, y0, k, cos, sin;

    public ModelTransform(ObjModel m, float scale, int rot) {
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
        float px = (x - cx) * k;
        float py = (y - y0) * k;
        float pz = (z - cz) * k;
        out[o] = px * cos - pz * sin + 0.5f;
        out[o + 1] = py;
        out[o + 2] = px * sin + pz * cos + 0.5f;
    }
}
