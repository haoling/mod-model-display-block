package com.haoling.modeldisplay.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Wavefront OBJ (+ optional MTL) parsed into per-material triangle groups. Y-up is assumed. */
public final class ObjModel {
    /** One material's triangles. pos = 9 floats / triangle, uv = 6 floats / triangle. */
    public static final class Group {
        public final String material;
        public int color = 0xFFFFFFFF; // ARGB (Kd)
        public String texture;          // file name relative to the OBJ, or null
        public final List<float[]> pos = new ArrayList<>();
        public final List<float[]> uv = new ArrayList<>();

        public Group(String material) {
            this.material = material;
        }

        public int triangleCount() {
            return pos.size();
        }
    }

    public final List<Group> groups = new ArrayList<>();
    public final float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
    public final float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
    public int triangles;
    /** True for 3MF: coordinates are already real-size block units with the origin at the footprint center. */
    public boolean blockUnits;
    /** SHA-256 (hex) of the source file, set by {@link ModelFiles#load}. */
    public String sha256;

    /** Outer size in 1/16 block for real-size models, in source units otherwise: {width(x), depth(z), height(y)}. */
    public float[] sizeSixteenths() {
        float k = blockUnits ? 16f : 1f;
        return new float[]{(max[0] - min[0]) * k, (max[2] - min[2]) * k, (max[1] - min[1]) * k};
    }

    public static ObjModel load(Path obj) throws IOException {
        List<String> lines = Files.readAllLines(obj);
        Map<String, Mtl> mtls = new HashMap<>();
        List<float[]> v = new ArrayList<>();
        List<float[]> vt = new ArrayList<>();
        Map<String, Group> byMat = new LinkedHashMap<>();
        ObjModel m = new ObjModel();
        Group cur = null;
        // "# modeldisplay units=1/16" in the file: real-size model, 1 unit = 1/16 block, Y up (Blender default export)
        boolean sixteenths = lines.stream().limit(30).anyMatch(l -> l.startsWith("#") && l.replace(" ", "").contains("modeldisplayunits=1/16"));
        m.blockUnits = sixteenths;
        float vk = sixteenths ? 1f / 16f : 1f;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            String[] t = line.split("\\s+");
            switch (t[0]) {
                case "mtllib" -> {
                    for (int i = 1; i < t.length; i++) {
                        Path p = obj.resolveSibling(t[i]);
                        if (Files.isRegularFile(p)) mtls.putAll(Mtl.load(p));
                    }
                }
                case "usemtl" -> {
                    String name = t.length > 1 ? t[1] : "";
                    cur = byMat.computeIfAbsent(name, Group::new);
                }
                case "v" -> v.add(new float[]{f(t, 1) * vk, f(t, 2) * vk, f(t, 3) * vk});
                case "vt" -> vt.add(new float[]{f(t, 1), f(t, 2)});
                case "f" -> {
                    if (cur == null) cur = byMat.computeIfAbsent("", Group::new);
                    int n = t.length - 1;
                    if (n < 3) break;
                    int[] vi = new int[n];
                    int[] ti = new int[n];
                    for (int i = 0; i < n; i++) {
                        String[] p = t[i + 1].split("/");
                        vi[i] = idx(p[0], v.size());
                        ti[i] = p.length > 1 && !p[1].isEmpty() ? idx(p[1], vt.size()) : -1;
                    }
                    for (int i = 1; i < n - 1; i++) {
                        m.addTri(cur, v, vt, vi[0], vi[i], vi[i + 1], ti[0], ti[i], ti[i + 1]);
                    }
                }
                default -> { }
            }
        }
        for (Group g : byMat.values()) {
            if (g.pos.isEmpty()) continue;
            Mtl mtl = mtls.get(g.material);
            if (mtl != null) {
                g.color = mtl.color;
                g.texture = mtl.texture;
            }
            m.groups.add(g);
        }
        if (m.triangles == 0) throw new IOException("OBJ has no faces: " + obj.getFileName());
        return m;
    }

    /** Adds a triangle given 9 position floats (no UV). Used by other loaders such as {@link ThreeMfModel}. */
    void addTriangle(Group g, float[] p) {
        for (int k = 0; k < 3; k++) {
            for (int d = 0; d < 3; d++) {
                min[d] = Math.min(min[d], p[k * 3 + d]);
                max[d] = Math.max(max[d], p[k * 3 + d]);
            }
        }
        g.pos.add(p);
        g.uv.add(new float[6]);
        triangles++;
    }

    private void addTri(Group g, List<float[]> v, List<float[]> vt, int a, int b, int c, int ta, int tb, int tc) {
        float[] p = new float[9];
        float[] u = new float[6];
        int[] vi = {a, b, c};
        int[] ti = {ta, tb, tc};
        for (int k = 0; k < 3; k++) {
            float[] pv = v.get(vi[k]);
            for (int d = 0; d < 3; d++) {
                p[k * 3 + d] = pv[d];
                min[d] = Math.min(min[d], pv[d]);
                max[d] = Math.max(max[d], pv[d]);
            }
            if (ti[k] >= 0) {
                float[] tv = vt.get(ti[k]);
                u[k * 2] = tv[0];
                u[k * 2 + 1] = 1f - tv[1]; // OBJ v is bottom-up
            }
        }
        g.pos.add(p);
        g.uv.add(u);
        triangles++;
    }

    private static float f(String[] t, int i) {
        return i < t.length ? Float.parseFloat(t[i]) : 0f;
    }

    private static int idx(String s, int size) {
        int i = Integer.parseInt(s);
        return i > 0 ? i - 1 : size + i;
    }

    private record Mtl(int color, String texture) {
        static Map<String, Mtl> load(Path p) throws IOException {
            Map<String, Mtl> out = new HashMap<>();
            String name = null;
            float[] kd = {1, 1, 1};
            float d = 1;
            String tex = null;
            for (String raw : Files.readAllLines(p)) {
                String line = raw.trim();
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] t = line.split("\\s+");
                switch (t[0]) {
                    case "newmtl" -> {
                        if (name != null) out.put(name, make(kd, d, tex));
                        name = t.length > 1 ? t[1] : "";
                        kd = new float[]{1, 1, 1};
                        d = 1;
                        tex = null;
                    }
                    case "Kd" -> kd = new float[]{f(t, 1), f(t, 2), f(t, 3)};
                    case "d" -> d = f(t, 1);
                    case "map_Kd" -> tex = t.length > 1 ? t[t.length - 1] : null;
                    default -> { }
                }
            }
            if (name != null) out.put(name, make(kd, d, tex));
            return out;
        }

        private static Mtl make(float[] kd, float d, String tex) {
            int a = Math.round(Math.max(0, Math.min(1, d)) * 255);
            int r = Math.round(Math.max(0, Math.min(1, kd[0])) * 255);
            int g = Math.round(Math.max(0, Math.min(1, kd[1])) * 255);
            int b = Math.round(Math.max(0, Math.min(1, kd[2])) * 255);
            return new Mtl(a << 24 | r << 16 | g << 8 | b, tex);
        }
    }
}
