package com.haoling.modeldisplay.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.haoling.modeldisplay.ModelDisplayMod;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.slf4j.Logger;

/**
 * Named fixed cameras and still capture from them without moving the player.
 * A capture swaps the camera entity for a marker at the saved pose, hides GUI/hand/self/outlines for a few frames,
 * saves the main framebuffer as PNG, and restores everything.
 */
public final class FixedCamera {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new Gson();
    private static final int WARMUP_FRAMES = 3;

    public record Pose(double x, double y, double z, float yaw, float pitch, int fov) { }

    /** True while a capture runs: renderers skip frames, outlines and the local player. */
    public static volatile boolean capturing;

    private static int pendingW, pendingH;
    private static String pendingName;
    private static Pose pendingPose;
    private static int frames;
    private static long startNanos;
    private static Entity oldCamera;
    private static Entity marker;
    private static boolean oldHideGui;
    private static CameraType oldType;
    private static int oldFov;

    private FixedCamera() { }

    private static Path file() {
        return FMLPaths.GAMEDIR.get().resolve("modeldisplay").resolve("cameras.json");
    }

    private static Map<String, Pose> load() {
        Path f = file();
        if (!Files.isRegularFile(f)) return new TreeMap<>();
        try (Reader r = Files.newBufferedReader(f)) {
            Map<String, Pose> m = GSON.fromJson(r, new TypeToken<TreeMap<String, Pose>>() { }.getType());
            return m != null ? m : new TreeMap<>();
        } catch (IOException | RuntimeException e) {
            LOG.warn("cameras.json unreadable: {}", e.toString());
            return new TreeMap<>();
        }
    }

    private static void store(Map<String, Pose> m) throws IOException {
        Files.createDirectories(file().getParent());
        try (Writer w = Files.newBufferedWriter(file())) {
            GSON.toJson(m, w);
        }
    }

    public static String save(String name) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) throw new IOException("ワールドに入っていません");
        var p = mc.player.getEyePosition();
        Pose pose = new Pose(p.x, p.y, p.z, mc.player.getYRot(), mc.player.getXRot(), mc.options.fov().get());
        Map<String, Pose> m = load();
        m.put(name, pose);
        store(m);
        String inside = solidAt(mc.level, pose.x, pose.y, pose.z);
        if (inside != null) {
            return String.format("カメラ %s を保存しましたが、位置がブロック（%s）の中です。このままでは撮影できません", name, inside);
        }
        return String.format("カメラ %s を保存しました（%.2f, %.2f, %.2f / 向き %.1f, %.1f / 視野角 %d）",
                name, pose.x, pose.y, pose.z, pose.yaw, pose.pitch, pose.fov);
    }

    public static Map<String, Pose> all() {
        return load();
    }

    /** Returns the id of the solid block the point is inside of, or null. */
    private static String solidAt(net.minecraft.client.multiplayer.ClientLevel level, double x, double y, double z) {
        var pos = net.minecraft.core.BlockPos.containing(x, y, z);
        var st = level.getBlockState(pos);
        if (st.isAir()) return null;
        // outline shape (covers slabs/stairs/panes) and collision shape, grown by the near-clip margin
        java.util.List<net.minecraft.world.phys.AABB> boxes = new java.util.ArrayList<>(st.getShape(level, pos).toAabbs());
        boxes.addAll(st.getCollisionShape(level, pos).toAabbs());
        for (var a : boxes) {
            if (a.move(pos).inflate(0.1).contains(x, y, z)) {
                return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).toString();
            }
        }
        return null;
    }

    /** Starts a capture; the result is reported in chat when done. */
    public static void shoot(String name, int w, int h) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) throw new IOException("ワールドに入っていません");
        if (capturing) throw new IOException("撮影中です");
        Pose pose = load().get(name);
        if (pose == null) throw new IOException("カメラ " + name + " がありません");
        String inside = solidAt(mc.level, pose.x, pose.y, pose.z);
        if (inside != null) {
            throw new IOException(String.format("カメラの位置がブロック（%s）の中です（%.2f, %.2f, %.2f）。壁や天井から離して保存し直してください",
                    inside, pose.x, pose.y, pose.z));
        }
        // spec C-6: do not shoot when the chunks around the camera are not loaded
        int cx = (int) Math.floor(pose.x) >> 4, cz = (int) Math.floor(pose.z) >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (mc.level.getChunkSource().getChunk(cx + dx, cz + dz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) {
                    throw new IOException("カメラの周りのチャンクが読み込まれていません。近くまで行ってから撮ってください");
                }
            }
        }
        Entity m = EntityType.MARKER.create(mc.level);
        if (m == null) throw new IOException("カメラ用エンティティを作れません");
        m.setPos(pose.x, pose.y, pose.z);
        m.setYRot(pose.yaw);
        m.setXRot(pose.pitch);
        m.setOldPosAndRot();
        oldCamera = mc.getCameraEntity();
        oldHideGui = mc.options.hideGui;
        oldType = mc.options.getCameraType();
        oldFov = mc.options.fov().get();
        marker = m;
        pendingName = name;
        pendingW = w;
        pendingH = h;
        pendingPose = pose;
        frames = 0;
        startNanos = System.nanoTime();
        capturing = true;
        mc.options.hideGui = true;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.options.fov().set(Math.max(30, Math.min(110, pose.fov)));
        mc.setCameraEntity(m);
    }

    public static void onFrame(RenderFrameEvent.Post e) {
        if (!capturing) return;
        Minecraft mc = Minecraft.getInstance();
        mc.hitResult = null;
        // Camera.eyeHeight eases from the player's value to the marker's over several ticks: wait ~0.7 s so it settles
        if (++frames < WARMUP_FRAMES || System.nanoTime() - startNanos < 700_000_000L) return;
        String msg;
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve("modeldisplay").resolve("shots");
            Files.createDirectories(dir);
            Path out = dir.resolve(pendingName + "_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".png");
            try (NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                if (pendingW > 0 && pendingH > 0) writeScaled(img, out, pendingW, pendingH);
                else img.writeToFile(out);
            }
            msg = "撮影しました: " + out;
        } catch (IOException | RuntimeException ex) {
            msg = "撮影に失敗: " + ex;
        }
        restore(mc);
        String m = msg;
        mc.player.displayClientMessage(Component.literal(m), false);
    }

    /** Center-crops to the requested aspect ratio, then scales to w x h and writes a PNG. */
    private static void writeScaled(NativeImage img, Path out, int w, int h) throws IOException {
        System.setProperty("java.awt.headless", "true");
        java.awt.image.BufferedImage src = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(img.asByteArray()));
        double want = (double) w / h;
        int cw = src.getWidth(), ch = src.getHeight();
        if ((double) cw / ch > want) cw = (int) Math.round(ch * want);
        else ch = (int) Math.round(cw / want);
        int x0 = (src.getWidth() - cw) / 2, y0 = (src.getHeight() - ch) / 2;
        java.awt.image.BufferedImage dst = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = dst.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, x0, y0, x0 + cw, y0 + ch, null);
        g.dispose();
        javax.imageio.ImageIO.write(dst, "png", out.toFile());
    }

    private static void restore(Minecraft mc) {
        mc.setCameraEntity(oldCamera != null ? oldCamera : mc.player);
        mc.options.hideGui = oldHideGui;
        mc.options.setCameraType(oldType);
        mc.options.fov().set(oldFov);
        capturing = false;
        marker = null;
        pendingName = null;
        pendingPose = null;
    }

    public static void onPlayerRender(RenderPlayerEvent.Pre e) {
        if (capturing) e.setCanceled(true);
    }

    public static void onFramePre(RenderFrameEvent.Pre e) {
        if (capturing) Minecraft.getInstance().hitResult = null;
    }
}
