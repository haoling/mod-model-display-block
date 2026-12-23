package com.haoling.modeldisplay.client;

import com.haoling.modeldisplay.ModelBlockEntity;
import com.haoling.modeldisplay.model.ModelTransform;
import com.haoling.modeldisplay.model.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;

public class ModelBlockRenderer implements BlockEntityRenderer<ModelBlockEntity> {
    public ModelBlockRenderer(BlockEntityRendererProvider.Context ctx) { }

    @Override
    public void render(ModelBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        ClientModelCache.Loaded l = ClientModelCache.get(be.model());
        if (l == null) {
            drawFrame(be, ps, buf);
            return;
        }
        ModelTransform tf = new ModelTransform(l.model(), be.scale(), be.rotation(),
                be.originShiftX(), be.offsetY(), be.originShiftZ());
        PoseStack.Pose pose = ps.last();
        float[] t = new float[9];
        for (ClientModelCache.Part part : l.parts()) {
            ObjModel.Group g = part.group();
            VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(part.texture()));
            int a = g.color >>> 24 & 255, r = g.color >> 16 & 255, gr = g.color >> 8 & 255, b = g.color & 255;
            for (int i = 0; i < g.pos.size(); i++) {
                float[] p = g.pos.get(i);
                float[] uv = g.uv.get(i);
                for (int k = 0; k < 3; k++) tf.apply(p[k * 3], p[k * 3 + 1], p[k * 3 + 2], t, k * 3);
                float ux = t[3] - t[0], uy = t[4] - t[1], uz = t[5] - t[2];
                float vx = t[6] - t[0], vy = t[7] - t[1], vz = t[8] - t[2];
                float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
                float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (len > 0) { nx /= len; ny /= len; nz /= len; }
                for (int k = 0; k < 3; k++) {
                    vc.addVertex(pose, t[k * 3], t[k * 3 + 1], t[k * 3 + 2])
                            .setColor(r, gr, b, a)
                            .setUv(uv[k * 2], uv[k * 2 + 1])
                            .setOverlay(overlay)
                            .setLight(light)
                            .setNormal(pose, nx, ny, nz);
                }
                // 4th vertex = 3rd, so the triangle is drawn as a degenerate quad
                vc.addVertex(pose, t[6], t[7], t[8])
                        .setColor(r, gr, b, a)
                        .setUv(uv[4], uv[5])
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(pose, nx, ny, nz);
            }
        }
    }

    /** Translucent-looking frame: a line box plus a faint fill. */
    private static void drawFrame(ModelBlockEntity be, PoseStack ps, MultiBufferSource buf) {
        if (FixedCamera.capturing) return; // frames never appear in shots (spec C-3)
        var s = be.frameShape().bounds();
        VertexConsumer lines = buf.getBuffer(RenderType.lines());
        net.minecraft.client.renderer.LevelRenderer.renderLineBox(ps, lines,
                s.minX, s.minY, s.minZ, s.maxX, s.maxY, s.maxZ, 0.2f, 0.9f, 1f, 1f);
    }

    @Override
    public AABB getRenderBoundingBox(ModelBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(4.0);
    }
}
