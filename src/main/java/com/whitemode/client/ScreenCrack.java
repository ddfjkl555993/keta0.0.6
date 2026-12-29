package com.whitemode.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

import java.util.Random;

/** The stab: a copy of the picture is cut into shards that slide apart like a broken mirror. */
final class ScreenCrack {
    private static TextureTarget copy;

    static void draw(GuiGraphics g, float strength) {
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        g.flush();
        if (copy == null || copy.width != main.width || copy.height != main.height) {
            if (copy != null) copy.destroyBuffers();
            copy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        }
        GlStateManager._glBindFramebuffer(36008, main.frameBufferId); // read
        GlStateManager._glBindFramebuffer(36009, copy.frameBufferId); // draw
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, main.width, main.height, 16384, 9728);
        main.bindWrite(true);

        int w = g.guiWidth(), h = g.guiHeight();
        g.fill(0, 0, w, h, 0xFF000000); // gaps between the shards
        g.flush();

        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, copy.getColorTextureId());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        Matrix4f matrix = g.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        Random r = new Random(5);
        int rays = 14;
        float[] rings = {0, .12f, .3f, .55f, 1.3f};
        float[][][] p = new float[rays][rings.length][2];
        float diagonal = (float) Math.hypot(w, h) / 2;
        for (int i = 0; i < rays; i++) {
            double angle = i * Math.PI * 2 / rays + r.nextDouble() * .3;
            for (int k = 0; k < rings.length; k++) {
                float far = rings[k] * diagonal * (k == 4 ? 1 : .8f + r.nextFloat() * .4f);
                p[i][k][0] = w / 2f + (float) Math.cos(angle) * far;
                p[i][k][1] = h / 2f + (float) Math.sin(angle) * far;
            }
        }
        for (int i = 0; i < rays; i++) {
            int n = (i + 1) % rays;
            for (int k = 0; k + 1 < rings.length; k++) {
                shard(buffer, matrix, r, strength, w, h, p[i][k], p[i][k + 1], p[n][k + 1]);
                shard(buffer, matrix, r, strength, w, h, p[i][k], p[n][k + 1], p[n][k]);
            }
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        Shatter.drawCracks(g, w, h, 4);
    }

    private static void shard(BufferBuilder buffer, Matrix4f m, Random r, float strength, int w, int h, float[] a, float[] b, float[] c) {
        float cx = (a[0] + b[0] + c[0]) / 3, cy = (a[1] + b[1] + c[1]) / 3;
        float dx = ((r.nextFloat() - .5f) * 30 + (cx - w / 2f) * .04f) * strength;
        float dy = ((r.nextFloat() - .5f) * 30 + (cy - h / 2f) * .04f) * strength;
        float zoom = 1 + (r.nextFloat() - .5f) * .16f * strength; // each piece refracts a little differently
        for (float[] v : new float[][]{a, b, c}) {
            float u = (cx + (v[0] - cx) * zoom) / w, t = (cy + (v[1] - cy) * zoom) / h;
            buffer.addVertex(m, v[0] + dx, v[1] + dy, 0).setUv(u, 1 - t);
        }
    }
}
