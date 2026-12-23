package com.haoling.modeldisplay.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.haoling.modeldisplay.ModelDisplayMod;
import com.haoling.modeldisplay.model.ModelFiles;
import com.haoling.modeldisplay.model.ObjModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

/** Loads models from the client's models folder on demand and keeps them (with their textures) until cleared. */
public final class ClientModelCache {
    private static final Logger LOG = LogUtils.getLogger();
    public static final int MAX_TRIANGLES = 200_000;

    public record Part(ObjModel.Group group, ResourceLocation texture) { }

    public record Loaded(ObjModel model, List<Part> parts) { }

    private static final Map<String, Loaded> CACHE = new HashMap<>();
    private static final Map<String, Boolean> FAILED = new HashMap<>();
    private static ResourceLocation white;
    private static int counter;

    private ClientModelCache() { }

    public static Loaded get(String name) {
        if (name.isEmpty() || FAILED.containsKey(name)) return null;
        Loaded l = CACHE.get(name);
        if (l != null) return l;
        try {
            Path obj = ModelFiles.find(ModelDisplayMod.modelsDir(), name);
            if (obj == null) throw new IOException("no model file: " + name);
            ObjModel m = ModelFiles.load(obj);
            if (m.triangles > MAX_TRIANGLES) throw new IOException("too many triangles: " + m.triangles);
            List<Part> parts = new ArrayList<>();
            for (ObjModel.Group g : m.groups) parts.add(new Part(g, texture(obj, g.texture)));
            l = new Loaded(m, parts);
            CACHE.put(name, l);
            return l;
        } catch (IOException | RuntimeException e) {
            LOG.warn("Failed to load model {}: {}", name, e.toString());
            FAILED.put(name, Boolean.TRUE);
            return null;
        }
    }

    /** Forget everything so the next draw reloads files (used on world join). */
    public static void clear() {
        for (Loaded l : CACHE.values()) {
            for (Part p : l.parts()) {
                if (p.texture() != white) Minecraft.getInstance().getTextureManager().release(p.texture());
            }
        }
        CACHE.clear();
        FAILED.clear();
    }

    private static ResourceLocation texture(Path obj, String file) {
        if (file != null) {
            Path p = obj.resolveSibling(file).normalize();
            if (p.startsWith(obj.getParent()) && Files.isRegularFile(p)) {
                try (InputStream in = Files.newInputStream(p)) {
                    NativeImage img = NativeImage.read(in);
                    ResourceLocation id = ResourceLocation.fromNamespaceAndPath(ModelDisplayMod.MOD_ID, "dyn/" + (counter++));
                    Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(img));
                    return id;
                } catch (IOException e) {
                    LOG.warn("Failed to load texture {}: {}", p, e.toString());
                }
            }
        }
        return white();
    }

    private static ResourceLocation white() {
        if (white == null) {
            NativeImage img = new NativeImage(1, 1, false);
            img.setPixelRGBA(0, 0, 0xFFFFFFFF);
            white = ResourceLocation.fromNamespaceAndPath(ModelDisplayMod.MOD_ID, "dyn/white");
            Minecraft.getInstance().getTextureManager().register(white, new DynamicTexture(img));
        }
        return white;
    }
}
