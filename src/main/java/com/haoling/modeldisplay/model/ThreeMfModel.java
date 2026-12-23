package com.haoling.modeldisplay.model;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 3MF loader. The result is an {@link ObjModel} whose coordinates are already in the Minecraft frame,
 * measured in blocks (see the spec: 1 source unit = 1/16 block, (x, y, z) -> (x, z, -y)).
 * The model's {@code unit} attribute is deliberately ignored: OpenSCAD writes mm, but the numbers mean 1/16 block.
 */
public final class ThreeMfModel {
    public static final long MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024;
    public static final int WARN_TRIANGLES = 20_000;
    public static final int MAX_TRIANGLES = 100_000;
    private static final float UNIT = 1f / 16f;

    private ThreeMfModel() {
    }

    public static ObjModel load(Path file) throws IOException {
        byte[] xml = readModelPart(file);
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            doc = f.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new IOException("3MF XML could not be read: " + e.getMessage(), e);
        }
        Element root = doc.getDocumentElement();
        Element resources = child(root, "resources");
        Element build = child(root, "build");
        if (resources == null || build == null) throw new IOException("3MF has no resources/build");

        Map<String, Element> objects = new HashMap<>();
        Map<String, int[]> groupColors = new HashMap<>();
        for (Element e : children(resources)) {
            String n = e.getLocalName();
            if (n.equals("basematerials")) {
                List<Integer> cs = new ArrayList<>();
                for (Element b : children(e)) cs.add(parseColor(b.getAttribute("displaycolor")));
                groupColors.put(e.getAttribute("id"), cs.stream().mapToInt(Integer::intValue).toArray());
            } else if (n.equals("colorgroup")) {
                List<Integer> cs = new ArrayList<>();
                for (Element b : children(e)) cs.add(parseColor(b.getAttribute("color")));
                groupColors.put(e.getAttribute("id"), cs.stream().mapToInt(Integer::intValue).toArray());
            } else if (n.equals("object")) {
                objects.put(e.getAttribute("id"), e);
            }
        }

        ObjModel m = new ObjModel();
        m.blockUnits = true;
        Map<Integer, ObjModel.Group> byColor = new LinkedHashMap<>();
        for (Element item : children(build)) {
            if (!item.getLocalName().equals("item")) continue;
            Element obj = objects.get(item.getAttribute("objectid"));
            if (obj == null) throw new IOException("build item refers to missing object " + item.getAttribute("objectid"));
            emit(obj, objects, groupColors, parseTransform(item.getAttribute("transform")), m, byColor, 0);
        }
        for (ObjModel.Group g : byColor.values()) if (!g.pos.isEmpty()) m.groups.add(g);
        if (m.triangles == 0) throw new IOException("3MF has no triangles: " + file.getFileName());
        if (m.triangles > MAX_TRIANGLES) {
            throw new IOException("3MF has " + m.triangles + " triangles (limit " + MAX_TRIANGLES + ")");
        }
        return m;
    }

    private static void emit(Element obj, Map<String, Element> objects, Map<String, int[]> colors, float[] tf,
                             ObjModel m, Map<Integer, ObjModel.Group> byColor, int depth) throws IOException {
        if (depth > 8) throw new IOException("3MF components are nested too deeply");
        int objPid = intAttr(obj, "pid", -1);
        int objPindex = intAttr(obj, "pindex", 0);
        Element mesh = child(obj, "mesh");
        if (mesh != null) {
            Element ve = child(mesh, "vertices");
            Element te = child(mesh, "triangles");
            if (ve == null || te == null) throw new IOException("mesh without vertices/triangles");
            List<Element> vs = children(ve);
            float[][] v = new float[vs.size()][];
            for (int i = 0; i < v.length; i++) {
                Element e = vs.get(i);
                v[i] = apply(tf, fl(e, "x"), fl(e, "y"), fl(e, "z"));
            }
            for (Element t : children(te)) {
                int[] vi = {intAttr(t, "v1", -1), intAttr(t, "v2", -1), intAttr(t, "v3", -1)};
                for (int k : vi) if (k < 0 || k >= v.length) throw new IOException("triangle vertex index out of range");
                int pid = t.hasAttribute("pid") ? intAttr(t, "pid", -1) : objPid;
                int p1 = t.hasAttribute("p1") ? intAttr(t, "p1", 0) : objPindex;
                int argb = colorOf(colors, pid, p1);
                ObjModel.Group g = byColor.computeIfAbsent(argb, c -> {
                    ObjModel.Group ng = new ObjModel.Group(String.format("c%08x", c));
                    ng.color = c;
                    return ng;
                });
                float[] p = new float[9];
                for (int k = 0; k < 3; k++) System.arraycopy(v[vi[k]], 0, p, k * 3, 3);
                m.addTriangle(g, p);
                if (m.triangles > MAX_TRIANGLES) {
                    throw new IOException("3MF has more than " + MAX_TRIANGLES + " triangles");
                }
            }
            return;
        }
        Element comps = child(obj, "components");
        if (comps == null) return;
        for (Element c : children(comps)) {
            Element sub = objects.get(c.getAttribute("objectid"));
            if (sub == null) throw new IOException("component refers to missing object " + c.getAttribute("objectid"));
            float[] ct = parseTransform(c.getAttribute("transform"));
            emit(sub, objects, colors, multiply(ct, tf), m, byColor, depth + 1);
        }
    }

    private static int colorOf(Map<String, int[]> colors, int pid, int idx) {
        if (pid < 0) return 0xFFFFFFFF;
        int[] cs = colors.get(Integer.toString(pid));
        if (cs == null || idx < 0 || idx >= cs.length) return 0xFFFFFFFF;
        return cs[idx];
    }

    private static int parseColor(String s) {
        if (s == null || s.isEmpty()) return 0xFFFFFFFF;
        if (s.charAt(0) == '#') s = s.substring(1);
        try {
            if (s.length() == 6) return 0xFF000000 | Integer.parseUnsignedInt(s, 16);
            if (s.length() == 8) { // #RRGGBBAA
                long v = Long.parseLong(s, 16);
                return (int) (((v & 0xFF) << 24) | (v >> 8));
            }
        } catch (NumberFormatException ignored) {
        }
        return 0xFFFFFFFF;
    }

    /** 3MF transform: 12 numbers, row vector convention, p' = p * M (last column implied 0 0 0 1). */
    private static float[] parseTransform(String s) throws IOException {
        float[] t = {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0};
        if (s == null || s.isBlank()) return t;
        String[] p = s.trim().split("\\s+");
        if (p.length != 12) throw new IOException("transform must have 12 numbers");
        for (int i = 0; i < 12; i++) t[i] = Float.parseFloat(p[i]);
        return t;
    }

    /** Result applies a first, then b. */
    private static float[] multiply(float[] a, float[] b) {
        float[] r = new float[12];
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 3; col++) {
                float sum = row == 3 ? b[9 + col] : 0;
                for (int k = 0; k < 3; k++) {
                    float ak = row < 3 ? a[row * 3 + k] : a[9 + k];
                    sum += ak * b[k * 3 + col];
                }
                r[row * 3 + col] = sum;
            }
        }
        return r;
    }

    /** Applies the 3MF transform, then converts to blocks and to Minecraft axes: (x, y, z) -> (x, z, -y). */
    private static float[] apply(float[] t, float x, float y, float z) {
        float ox = x * t[0] + y * t[3] + z * t[6] + t[9];
        float oy = x * t[1] + y * t[4] + z * t[7] + t[10];
        float oz = x * t[2] + y * t[5] + z * t[8] + t[11];
        return new float[]{ox * UNIT, oz * UNIT, -oy * UNIT};
    }

    private static byte[] readModelPart(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry e = zip.getEntry("3D/3dmodel.model");
            if (e == null) {
                for (var en = zip.entries(); en.hasMoreElements(); ) {
                    ZipEntry c = en.nextElement();
                    if (c.getName().toLowerCase().endsWith(".model")) { e = c; break; }
                }
            }
            if (e == null) throw new IOException("3MF has no 3D model part");
            try (InputStream in = zip.getInputStream(e)) {
                byte[] buf = in.readNBytes((int) MAX_UNCOMPRESSED_BYTES + 1);
                if (buf.length > MAX_UNCOMPRESSED_BYTES) throw new IOException("3MF model part is too large");
                return buf;
            }
        }
    }

    private static Element child(Element p, String name) {
        for (Node n = p.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && name.equals(e.getLocalName())) return e;
        }
        return null;
    }

    private static List<Element> children(Element p) {
        List<Element> out = new ArrayList<>();
        NodeList l = p.getChildNodes();
        for (int i = 0; i < l.getLength(); i++) if (l.item(i) instanceof Element e) out.add(e);
        return out;
    }

    private static float fl(Element e, String a) {
        return Float.parseFloat(e.getAttribute(a));
    }

    private static int intAttr(Element e, String a, int def) {
        String s = e.getAttribute(a);
        return s.isEmpty() ? def : Integer.parseInt(s);
    }
}
