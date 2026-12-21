package com.haoling.modeldisplay.model;

import java.util.ArrayList;
import java.util.List;

/** Turns a model into a coarse N*N*N occupancy grid inside one block, then merges it into few boxes. */
public final class Voxelizer {
    public static final int N = 8;

    private Voxelizer() { }

    /** Returns boxes as {x1,y1,z1,x2,y2,z2} in cell units (0..N). */
    public static List<int[]> boxes(ObjModel m, ModelTransform tf) {
        boolean[][][] g = new boolean[N][N][N];
        float[] t = new float[9];
        for (ObjModel.Group grp : m.groups) {
            for (float[] p : grp.pos) {
                for (int k = 0; k < 3; k++) tf.apply(p[k * 3], p[k * 3 + 1], p[k * 3 + 2], t, k * 3);
                mark(g, t);
            }
        }
        return merge(g);
    }

    private static void mark(boolean[][][] g, float[] t) {
        float h = 1f / N;
        int[] lo = new int[3];
        int[] hi = new int[3];
        for (int d = 0; d < 3; d++) {
            float mn = Math.min(t[d], Math.min(t[3 + d], t[6 + d]));
            float mx = Math.max(t[d], Math.max(t[3 + d], t[6 + d]));
            lo[d] = Math.max(0, (int) Math.floor(mn * N));
            hi[d] = Math.min(N - 1, (int) Math.floor(mx * N));
        }
        for (int x = lo[0]; x <= hi[0]; x++)
            for (int y = lo[1]; y <= hi[1]; y++)
                for (int z = lo[2]; z <= hi[2]; z++) {
                    if (g[x][y][z]) continue;
                    if (triBox(t, (x + 0.5f) * h, (y + 0.5f) * h, (z + 0.5f) * h, h / 2f)) g[x][y][z] = true;
                }
    }

    private static List<int[]> merge(boolean[][][] g) {
        boolean[][][] used = new boolean[N][N][N];
        List<int[]> out = new ArrayList<>();
        for (int y = 0; y < N; y++)
            for (int z = 0; z < N; z++)
                for (int x = 0; x < N; x++) {
                    if (!g[x][y][z] || used[x][y][z]) continue;
                    int x2 = x;
                    while (x2 + 1 < N && g[x2 + 1][y][z] && !used[x2 + 1][y][z]) x2++;
                    int z2 = z;
                    while (z2 + 1 < N && rowFull(g, used, x, x2, y, z2 + 1)) z2++;
                    int y2 = y;
                    while (y2 + 1 < N && layerFull(g, used, x, x2, y2 + 1, z, z2)) y2++;
                    for (int a = x; a <= x2; a++)
                        for (int b = y; b <= y2; b++)
                            for (int c = z; c <= z2; c++) used[a][b][c] = true;
                    out.add(new int[]{x, y, z, x2 + 1, y2 + 1, z2 + 1});
                }
        return out;
    }

    private static boolean rowFull(boolean[][][] g, boolean[][][] used, int x1, int x2, int y, int z) {
        for (int x = x1; x <= x2; x++) if (!g[x][y][z] || used[x][y][z]) return false;
        return true;
    }

    private static boolean layerFull(boolean[][][] g, boolean[][][] used, int x1, int x2, int y, int z1, int z2) {
        for (int z = z1; z <= z2; z++) if (!rowFull(g, used, x1, x2, y, z)) return false;
        return true;
    }

    /** Akenine-Moller triangle / axis-aligned box overlap test (box centered at c, half size h). */
    static boolean triBox(float[] t, float cx, float cy, float cz, float h) {
        float[] v0 = {t[0] - cx, t[1] - cy, t[2] - cz};
        float[] v1 = {t[3] - cx, t[4] - cy, t[5] - cz};
        float[] v2 = {t[6] - cx, t[7] - cy, t[8] - cz};
        float[] e0 = sub(v1, v0), e1 = sub(v2, v1), e2 = sub(v0, v2);
        float[][] edges = {e0, e1, e2};
        float[][] axes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (float[] e : edges) {
            for (float[] a : axes) {
                float[] ax = cross(a, e);
                if (ax[0] == 0 && ax[1] == 0 && ax[2] == 0) continue;
                float p0 = dot(ax, v0), p1 = dot(ax, v1), p2 = dot(ax, v2);
                float r = h * (Math.abs(ax[0]) + Math.abs(ax[1]) + Math.abs(ax[2]));
                if (Math.max(p0, Math.max(p1, p2)) < -r || Math.min(p0, Math.min(p1, p2)) > r) return false;
            }
        }
        for (int d = 0; d < 3; d++) {
            float mn = Math.min(v0[d], Math.min(v1[d], v2[d]));
            float mx = Math.max(v0[d], Math.max(v1[d], v2[d]));
            if (mx < -h || mn > h) return false;
        }
        float[] n = cross(e0, e1);
        float r = h * (Math.abs(n[0]) + Math.abs(n[1]) + Math.abs(n[2]));
        return Math.abs(dot(n, v0)) <= r;
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
