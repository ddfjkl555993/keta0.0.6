package com.whitemode.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4fStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pictures of places that can never be reached, drawn around the camera: space and the endless
 * world seen from far above, the white void under bedrock, and the giant skeletons of the abyss.
 * Only the direction of a point matters here, so anything far away is pulled closer before drawing.
 */
final class SkyIllusion {
    private static BufferBuilder buffer;
    private static boolean warp;
    private static final double BLACK_LINE = Math.PI / 6; // in the abyss only the top quarter stays black
    private static Vec3 anchor;

    private static float clamp(double v) { return (float) Mth.clamp(v, 0, 1); }

    private static boolean overworld() {
        var level = Minecraft.getInstance().level;
        return level != null && level.dimension() == Level.OVERWORLD;
    }

    /** height of the white glass */
    private static int glass() { return Minecraft.getInstance().level.getMinBuildHeight() - 30; }

    static void fog(ViewportEvent.ComputeFogColor e) {
        if (!overworld() || !ClientState.local().white) return;
        double y = e.getCamera().getPosition().y;
        int minY = Minecraft.getInstance().level.getMinBuildHeight();
        if (y < minY && y > glass() - 3) { // inside the white void
            e.setRed(1);
            e.setGreen(1);
            e.setBlue(1);
            return;
        }
        float keep = y < minY ? 0 : 1 - clamp((y - 300) / 2500);
        e.setRed(e.getRed() * keep);
        e.setGreen(e.getGreen() * keep);
        e.setBlue(e.getBlue() * keep);
    }

    static void render(RenderLevelStageEvent event) {
        boolean sky = event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY;
        boolean glassLayer = event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES;
        if ((!sky && !glassLayer) || !overworld() || !ClientState.local().white) return;
        Vec3 cam = event.getCamera().getPosition();
        int minY = Minecraft.getInstance().level.getMinBuildHeight();
        ClientState.Info me = ClientState.local();
        if (sky && cam.y <= 300 && cam.y >= minY) return;
        if (glassLayer && ((me.floorHits == 0 && !me.floorBroken) || cam.y > minY + 200 || cam.y < glass() - 200)) return;

        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.identity();
        stack.mul(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        if (sky) { RenderSystem.disableDepthTest(); RenderSystem.depthMask(false); }
        else { RenderSystem.enableDepthTest(); RenderSystem.depthMask(true); }

        buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (glassLayer) crackedGlass(cam, me);
        else if (cam.y > 300) space(cam);
        else if (cam.y > glass() - 3) dome(new int[]{255, 255, 255}, new int[]{255, 255, 255}, new int[]{255, 255, 255}, 255);
        else abyss(cam);
        MeshData mesh = buffer.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);

        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        stack.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    // ---- primitives (camera relative) ----
    private static void v(double x, double y, double z, int r, int g, int b, int a) {
        if (warp) { // bend the abyss upwards so that its horizon sits 30 degrees above eye level
            double flat = Math.sqrt(x * x + z * z), length = Math.sqrt(flat * flat + y * y);
            double elevation = Math.atan2(y, flat);
            double bent = BLACK_LINE + elevation * (elevation < 0 ? Math.PI / 2 + BLACK_LINE : Math.PI / 2 - BLACK_LINE) / (Math.PI / 2);
            double k = flat < 1e-6 ? 0 : Math.cos(bent) * length / flat;
            x *= k;
            z *= k;
            y = Math.sin(bent) * length;
        }
        double d = Math.sqrt(x * x + y * y + z * z);
        if (d > 90) { // same direction, inside the drawing range
            double k = 90 / d;
            x *= k;
            y *= k;
            z *= k;
        }
        buffer.addVertex((float) x, (float) y, (float) z).setColor(r, g, b, a);
    }

    private static void v(Vec3 p, int[] c, int a) { v(p.x, p.y, p.z, c[0], c[1], c[2], a); }

    private static void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int r, int g, int bl, int alpha) {
        v(a.x, a.y, a.z, r, g, bl, alpha);
        v(b.x, b.y, b.z, r, g, bl, alpha);
        v(c.x, c.y, c.z, r, g, bl, alpha);
        v(d.x, d.y, d.z, r, g, bl, alpha);
    }

    private static void dome(int[] bottom, int[] middle, int[] top, int alpha) {
        int lat = 12, lon = 24;
        for (int i = 0; i < lat; i++)
            for (int j = 0; j < lon; j++) {
                int[][] corners = {{i, j}, {i, j + 1}, {i + 1, j + 1}, {i + 1, j}};
                for (int[] c : corners) {
                    double p = Math.PI * c[0] / lat - Math.PI / 2, q = Math.PI * 2 * c[1] / lon;
                    double h = Math.sin(p);
                    int[] to = h < 0 ? bottom : top;
                    double k = Math.abs(h);
                    v(Math.cos(p) * Math.cos(q) * 80, h * 80, Math.cos(p) * Math.sin(q) * 80,
                            (int) Mth.lerp(k, middle[0], to[0]), (int) Mth.lerp(k, middle[1], to[1]),
                            (int) Mth.lerp(k, middle[2], to[2]), alpha);
                }
            }
    }

    private static Vec3[] plane(Vec3 dir) {
        Vec3 u = dir.cross(new Vec3(0, 1, 0));
        u = u.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : u.normalize();
        return new Vec3[]{u, u.cross(dir).normalize()};
    }

    private static void star(Vec3 dir, double size, int r, int g, int b, int a) {
        Vec3[] p = plane(dir);
        Vec3 at = dir.scale(80), u = p[0].scale(size), w = p[1].scale(size);
        quad(at.subtract(u), at.subtract(w), at.add(u), at.add(w), r, g, b, a);
    }

    /** A soft round cloud of light: bright in the middle, fading to nothing. */
    private static void glow(Vec3 dir, double size, int r, int g, int b, int a) {
        Vec3[] p = plane(dir);
        Vec3 at = dir.scale(80);
        int n = 14;
        for (int i = 0; i < n; i++) {
            double x = Math.PI * 2 * i / n, y = Math.PI * 2 * (i + 1) / n;
            Vec3 first = at.add(p[0].scale(Math.cos(x) * size)).add(p[1].scale(Math.sin(x) * size));
            Vec3 second = at.add(p[0].scale(Math.cos(y) * size)).add(p[1].scale(Math.sin(y) * size));
            v(at.x, at.y, at.z, r, g, b, a);
            v(at.x, at.y, at.z, r, g, b, a);
            v(first.x, first.y, first.z, r, g, b, 0);
            v(second.x, second.y, second.z, r, g, b, 0);
        }
    }

    private static Vec3 randomDir(Random r) {
        return new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
    }

    private static double hash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 1023) / 1023.0;
    }

    private static double noise(double x, double z) {
        int ix = Mth.floor(x), iz = Mth.floor(z);
        double fx = x - ix, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        return Mth.lerp(fz, Mth.lerp(fx, hash(ix, iz), hash(ix + 1, iz)), Mth.lerp(fx, hash(ix, iz + 1), hash(ix + 1, iz + 1)));
    }

    // ---- far above the world ----
    private static void space(Vec3 cam) {
        float dark = clamp((cam.y - 300) / 2500);
        int[] black = {0, 0, 0};
        dome(black, black, black, (int) (255 * dark));

        float galaxy = clamp((cam.y - 2000) / 5000);
        if (galaxy > 0) milkyWay(galaxy);

        Random r = new Random(1);
        int stars = (int) (7000 * clamp((cam.y - 400) / 6000));
        long time = System.currentTimeMillis();
        for (int i = 0; i < stars; i++) {
            Vec3 d = randomDir(r);
            double size = .04 + Math.pow(r.nextDouble(), 4) * .28;
            int kind = r.nextInt(6);
            double twinkle = .75 + .25 * Math.sin(time / 350.0 + i);
            star(d, size, kind == 0 ? 255 : kind == 1 ? 180 : 245, kind == 0 ? 205 : kind == 1 ? 210 : 248,
                    kind == 0 ? 160 : 255, (int) (255 * dark * twinkle));
        }
        Random bright = new Random(9); // a few great stars with cross shaped flares
        for (int i = 0; i < 45; i++) {
            Vec3 d = randomDir(bright);
            Vec3[] p = plane(d);
            Vec3 at = d.scale(80);
            double length = .6 + bright.nextDouble() * 1.1;
            int a = (int) (230 * dark);
            quad(at.add(p[0].scale(length)), at.add(p[1].scale(.05)), at.subtract(p[0].scale(length)), at.subtract(p[1].scale(.05)), 220, 235, 255, a);
            quad(at.add(p[1].scale(length)), at.add(p[0].scale(.05)), at.subtract(p[1].scale(length)), at.subtract(p[0].scale(.05)), 220, 235, 255, a);
            glow(d, length * .6, 170, 200, 255, a / 2);
        }

        float ground = clamp((cam.y - 600) / 1400);
        if (ground > 0) world(cam, ground);
    }

    private static void milkyWay(float alpha) {
        Vec3 a = new Vec3(1, .45, .15).normalize(), b = a.cross(new Vec3(.25, 1, .5)).normalize(), n = a.cross(b).normalize();
        int along = 150, across = 14;
        // the smooth glowing band, warm in the core and violet-blue at the arms
        for (int i = 0; i < along; i++)
            for (int j = 0; j < across; j++) {
                int[][] corners = {{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                for (int[] c : corners) {
                    int k = c[0] % along;
                    double t = Math.PI * 2 * k / along, off = (c[1] - across / 2.0) / (across / 2.0);
                    double core = Math.pow(Math.max(0, Math.cos(t)), 4);
                    Vec3 d = a.scale(Math.cos(t)).add(b.scale(Math.sin(t))).add(n.scale(off * (.26 + core * .16))).normalize();
                    double cloud = noise(k * .23, c[1] * .9) * .6 + noise(k * .71, c[1] * 2.1) * .4;
                    double fall = Math.max(0, 1 - off * off);
                    double dust = Math.abs(off - (noise(k * .17, 3.5) - .5) * .5) < .16 ? .35 : 1; // dark lane
                    int opacity = (int) Math.min(255, 190 * alpha * fall * fall * (.25 + cloud) * dust * (.7 + core));
                    v(d.x * 80, d.y * 80, d.z * 80, (int) Mth.lerp(core, 130, 255), (int) Mth.lerp(core, 140, 220),
                            (int) Mth.lerp(core, 235, 175), opacity);
                }
            }
        Random r = new Random(2);
        for (int i = 0; i < 90; i++) { // nebulae
            double t = r.nextDouble() * Math.PI * 2;
            Vec3 d = a.scale(Math.cos(t)).add(b.scale(Math.sin(t))).add(n.scale(r.nextGaussian() * .11)).normalize();
            int kind = r.nextInt(3);
            glow(d, 2 + r.nextDouble() * 7, kind == 0 ? 255 : 110, kind == 1 ? 210 : 110, kind == 0 ? 170 : 255,
                    (int) ((22 + r.nextInt(34)) * alpha));
        }
        for (int i = 0; i < 9000; i++) { // countless stars inside the band
            double t = r.nextDouble() * Math.PI * 2;
            Vec3 d = a.scale(Math.cos(t)).add(b.scale(Math.sin(t))).add(n.scale(r.nextGaussian() * .12)).normalize();
            int tint = r.nextInt(70);
            star(d, .035 + Math.pow(r.nextDouble(), 3) * .09, 255 - tint, 235, 185 + tint, (int) (230 * alpha));
        }
    }

    /**
     * The endless flat world. Its horizon sinks 30 degrees below eye level, so the world fills
     * only the lowest quarter of the sky and everything above is space.
     */
    private static void world(Vec3 cam, float alpha) {
        double height = 20, zoom = 1 + (cam.y - 600) / 2500;
        double dip = Math.toRadians(30 * clamp((cam.y - 600) / 5000));
        double edge = 95;
        int sectors = 192;
        List<Double> radii = new ArrayList<>();
        for (double radius = 0; radius < 4000; radius = radius * 1.095 + .8) {
            if (!radii.isEmpty() && radii.get(radii.size() - 1) < edge && radius > edge) radii.add(edge);
            radii.add(radius);
        }
        double scrollX = cam.x * .02, scrollZ = cam.z * .02;
        for (int k = radii.size() - 2; k >= 0; k--) { // far to near
            double r0 = radii.get(k), r1 = radii.get(k + 1);
            boolean farLands = r0 >= edge - .001;
            if (r1 <= edge + .001 && r1 >= edge - .001) farLandsWall(height, dip, edge, alpha);
            for (int s = 0; s < sectors; s++) {
                double a0 = Math.PI * 2 * s / sectors, a1 = Math.PI * 2 * (s + 1) / sectors;
                if (farLands) farLandsTop(height, dip, r0, r1, a0, a1, s, alpha);
                else terrain(height, dip, zoom, scrollX, scrollZ, r0, r1, a0, a1, alpha);
            }
        }
        // the thin blue glow of the atmosphere along the horizon
        for (int s = 0; s < sectors; s++) {
            double a0 = Math.PI * 2 * s / sectors, a1 = Math.PI * 2 * (s + 1) / sectors;
            int[][] bands = {{-4, 0}, {0, 190}, {7, 0}};
            for (int i = 0; i < 2; i++) {
                double low = -dip + Math.toRadians(bands[i][0] / 1.6), high = -dip + Math.toRadians(bands[i + 1][0] / 1.6);
                v(sphere(a0, low), new int[]{110, 180, 255}, (int) (bands[i][1] * alpha));
                v(sphere(a1, low), new int[]{110, 180, 255}, (int) (bands[i][1] * alpha));
                v(sphere(a1, high), new int[]{110, 180, 255}, (int) (bands[i + 1][1] * alpha));
                v(sphere(a0, high), new int[]{110, 180, 255}, (int) (bands[i + 1][1] * alpha));
            }
        }
    }

    private static Vec3 sphere(double angle, double elevation) {
        return new Vec3(Math.cos(angle) * Math.cos(elevation), Math.sin(elevation), Math.sin(angle) * Math.cos(elevation)).scale(80);
    }

    /** A point of the world (distance, angle, raise above ground) seen from the camera. */
    private static Vec3 ground(double height, double dip, double radius, double angle, double raise) {
        double down = Math.atan2(height - raise, radius); // 90 degrees straight below, 0 at infinity
        double seen = dip + down * (Math.PI / 2 - dip) / (Math.PI / 2);
        return sphere(angle, -seen);
    }

    private static double terrainValue(double x, double z) {
        return noise(x * .022, z * .022) * .72 + noise(x * .06 + 9, z * .06 + 4) * .22 + noise(x * .14, z * .14) * .06;
    }

    private static final double[] LEVELS = {0, .36, .45, .49, .51, .55, .63, .70, .76, .84, 1};
    private static final int[][] RAMP = {{10, 30, 90}, {16, 55, 130}, {30, 95, 170}, {85, 155, 195}, {205, 192, 140},
            {100, 150, 70}, {52, 112, 52}, {88, 104, 66}, {128, 116, 100}, {232, 236, 244}, {250, 252, 255}};

    /** smooth colour from the height value, without hard blotches */
    private static int[] ramp(double t) {
        int i = 0;
        while (i < LEVELS.length - 2 && t > LEVELS[i + 1]) i++;
        double k = Mth.clamp((t - LEVELS[i]) / (LEVELS[i + 1] - LEVELS[i]), 0, 1);
        return new int[]{(int) Mth.lerp(k, RAMP[i][0], RAMP[i + 1][0]), (int) Mth.lerp(k, RAMP[i][1], RAMP[i + 1][1]),
                (int) Mth.lerp(k, RAMP[i][2], RAMP[i + 1][2])};
    }

    private static void terrain(double height, double dip, double zoom, double sx, double sz, double r0, double r1,
                                double a0, double a1, float alpha) {
        double[][] corners = {{r0, a0}, {r0, a1}, {r1, a1}, {r1, a0}};
        for (double[] c : corners) {
            double x = Math.cos(c[1]) * c[0] * zoom + sx, z = Math.sin(c[1]) * c[0] * zoom + sz;
            // detail finer than the mesh would only turn into mush, so it fades to an even tone
            double sharp = clamp(1.25 - c[0] * .095 * zoom / 28);
            double t = terrainValue(x, z);
            double relief = Math.max(0, t - .55) * height * .8 * sharp * clamp(1 - c[0] / edgeFade());
            double light = Mth.clamp(1 + (t - terrainValue(x + 3, z + 2)) * 2.2 * sharp, .72, 1.18);
            int[] color = ramp(t);
            double haze = c[0] / (c[0] + 240);
            double cloud = clamp((noise(x * .024 + 31, z * .03 + 17) * .72 + noise(x * .07, z * .07) * .28 - .60) * 3.2)
                    * .75 * sharp;
            int[] mean = {48, 92, 122};
            int[] out = new int[3];
            int[] sky = {105, 160, 235};
            for (int k = 0; k < 3; k++) {
                double land = Math.min(255, Mth.lerp(sharp, mean[k], color[k] * light));
                out[k] = (int) Mth.lerp(cloud, Mth.lerp(haze, land, sky[k]), 250);
            }
            v(ground(height, dip, c[0], c[1], relief), out, (int) (255 * alpha));
        }
    }

    private static double edgeFade() { return 95; }

    private static boolean tunnel(int column, int layer) {
        return noise(column * .11, layer * .85) > .60 || noise(column * .37 + 7, layer * .6 + 3) > .72;
    }

    /** The face of the Far Lands: a little taller than the land, riddled with long tunnels and slits. */
    private static void farLandsWall(double height, double dip, double edge, float alpha) {
        int columns = 768, layers = 16;
        double tall = height * .38;
        for (int i = 0; i < columns; i++) {
            double a0 = Math.PI * 2 * i / columns, a1 = Math.PI * 2 * (i + 1) / columns;
            boolean crevice = i % 32 < 2;
            int fringe = hash(i, 91) > .5 ? 2 : 1;
            for (int j = 0; j < layers; j++) {
                boolean hole = j > 0 && j < layers - 2 && (tunnel(i, j) || crevice);
                boolean ledge = !hole && j < layers - 3 && tunnel(i, j + 1); // lit floor of a tunnel
                int[] color = hole ? (tunnel(i, j + 1) ? new int[]{12, 10, 10} : new int[]{38, 32, 28})
                        : j == layers - 1 ? new int[]{104, 166, 66}
                        : j >= layers - 1 - fringe ? new int[]{74, 130, 48}
                        : j >= layers - 5 ? new int[]{134, 96, 66}
                        : j % 4 == 0 ? new int[]{82, 82, 88} : new int[]{122, 122, 126};
                int shade = hole ? 0 : (int) (hash(i, j) * 22) - 11 + (ledge ? 34 : 0) - (i % 4 == 0 ? 22 : 0);
                double low = tall * j / layers, high = tall * (j + 1) / layers;
                int[] c = {Mth.clamp(color[0] + shade, 0, 255), Mth.clamp(color[1] + shade, 0, 255), Mth.clamp(color[2] + shade, 0, 255)};
                v(ground(height, dip, edge, a0, low), c, (int) (255 * alpha));
                v(ground(height, dip, edge, a1, low), c, (int) (255 * alpha));
                v(ground(height, dip, edge, a1, high), c, (int) (255 * alpha));
                v(ground(height, dip, edge, a0, high), c, (int) (255 * alpha));
            }
        }
    }

    /** Beyond the edge the Far Lands go on forever in even grassy slices with deep gaps. */
    private static void farLandsTop(double height, double dip, double r0, double r1, double a0, double a1, int sector, float alpha) {
        double step = (a1 - a0) / 4;
        for (int i = 0; i < 4; i++) {
            boolean gap = i == 2;
            double raise = gap ? height * .1 : height * .38;
            double haze = r0 / (r0 + 380);
            int shade = (int) (noise(sector * .3 + i, r0 * .06) * 34) - 17;
            int[] base = gap ? new int[]{36, 28, 22} : i == 3 ? new int[]{68, 120, 50} : new int[]{92, 150, 62};
            int[] sky = {105, 160, 235};
            int[] c = new int[3];
            for (int k = 0; k < 3; k++) c[k] = (int) Mth.lerp(haze, Mth.clamp(base[k] + shade, 0, 255), sky[k]);
            double from = a0 + step * i, to = from + step;
            v(ground(height, dip, r0, from, raise), c, (int) (255 * alpha));
            v(ground(height, dip, r0, to, raise), c, (int) (255 * alpha));
            v(ground(height, dip, r1, to, raise), c, (int) (255 * alpha));
            v(ground(height, dip, r1, from, raise), c, (int) (255 * alpha));
        }
    }

    // ---- the white glass under bedrock ----
    private static void line(Vec3 a, Vec3 b, double width, int grey) {
        Vec3 side = new Vec3(-(b.z - a.z), 0, b.x - a.x);
        if (side.lengthSqr() < 1e-6) return;
        side = side.normalize().scale(width / 2);
        for (Vec3 p : new Vec3[]{a.add(side), b.add(side), b.subtract(side), a.subtract(side)})
            buffer.addVertex((float) p.x, (float) p.y, (float) p.z).setColor(grey, grey + 8, grey + 25, 255);
    }

    private static void crackedGlass(Vec3 cam, ClientState.Info me) {
        Vec3 centre = new Vec3(me.floorPos.x - cam.x, glass() + .03 - cam.y, me.floorPos.z - cam.z);
        int hits = me.floorBroken ? 10 : me.floorHits;
        double reach = 3 + hits * 4.2;
        Random r = new Random(5);
        int rays = 18;
        Vec3[][] points = new Vec3[rays][7];
        for (int i = 0; i < rays; i++) {
            double angle = Math.PI * 2 * i / rays + r.nextDouble() * .3;
            Vec3 at = centre;
            for (int k = 0; k < 7; k++) {
                double a = angle + (r.nextDouble() - .5) * .7;
                Vec3 next = at.add(Math.cos(a) * reach / 6, 0, Math.sin(a) * reach / 6);
                line(at, next, (.12 + hits * .045) * (1 - k * .11), 70);
                if (hits > 3 && r.nextInt(3) == 0)
                    line(next, next.add(Math.cos(a + 1) * reach / 8, 0, Math.sin(a + 1) * reach / 8), .12, 130);
                at = next;
                points[i][k] = at;
            }
        }
        for (int k = 0; k < Math.min(6, 1 + hits / 2); k++) // the web between the cracks
            for (int i = 0; i < rays; i++)
                if (r.nextInt(4) != 0) line(points[i][k], points[(i + 1) % rays][k], .1 + hits * .012, 110);
        if (!me.floorBroken) return;
        // the hole, black void showing through, with a jagged edge
        Vec3 middle = centre.add(0, .02, 0);
        int n = 40;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double r0 = i % 2 == 0 ? 30 : 36, r1 = (i + 1) % 2 == 0 ? 30 : 36;
            Vec3 p = middle.add(Math.cos(a0) * r0, 0, Math.sin(a0) * r0), q = middle.add(Math.cos(a1) * r1, 0, Math.sin(a1) * r1);
            for (Vec3 c : new Vec3[]{middle, middle, p, q})
                buffer.addVertex((float) c.x, (float) c.y, (float) c.z).setColor(0, 0, 0, 255);
            line(p.add(0, .02, 0), q.add(0, .02, 0), .9, 190);
        }
    }

    // ---- the abyss ----
    private static int[] shade(float light, int r, int g, int b) {
        return new int[]{(int) (r * light), (int) (g * light), (int) (b * light)};
    }

    private static void abyss(Vec3 cam) {
        float light = clamp((-10000 - cam.y) / 3000);
        abyssSky(light);
        if (light <= .03f) return;
        ClientState.Info me = ClientState.local();
        if (me.floorHits > 0 || me.floorBroken) anchor = me.floorPos;
        else if (anchor == null || anchor.distanceTo(new Vec3(cam.x, anchor.y, cam.z)) > 100000) anchor = cam;
        int a = (int) (255 * Math.min(1, light * 1.5));
        warp = true;
        double depth = 260, ox = cam.x * .25, oz = cam.z * .25;
        boneGround(depth, ox, oz, light, a);
        // one colossal rib very far away
        rib(new Vec3(1500, -depth, -800), new Vec3(-.45, 0, .89), 700, 70, shade(light, 160, 160, 165), a);
        rib(new Vec3(-1700, -depth, 900), new Vec3(.5, 0, -.86), 800, 60, shade(light, 135, 135, 142), a);
        ribcage(new Vec3((anchor.x - cam.x) * .25, -depth + 6, (anchor.z - cam.z) * .25), light, a);
        // the endless serpents lie east to west: fly along them and they stream past
        double across = Mth.clamp((anchor.z - cam.z) * .15, -260, 260);
        serpent(cam.x * .25, -165, -230 + across * .5, 3.2, shade(light, 135, 135, 142), a);
        serpent(cam.x * .7, -100, 55 + across, 4.0, shade(light, 236, 232, 222), a);
        warp = false;
    }

    /** Black only in the top quarter; white from there all the way down. */
    private static void abyssSky(float light) {
        int lat = 36, lon = 32;
        for (int i = 0; i < lat; i++)
            for (int j = 0; j < lon; j++) {
                int[][] corners = {{i, j}, {i, j + 1}, {i + 1, j + 1}, {i + 1, j}};
                for (int[] c : corners) {
                    double p = Math.PI * c[0] / lat - Math.PI / 2, q = Math.PI * 2 * c[1] / lon;
                    double white = clamp((BLACK_LINE + .12 - p) / .32) * light;
                    v(Math.cos(p) * Math.cos(q) * 80, Math.sin(p) * 80, Math.cos(p) * Math.sin(q) * 80,
                            (int) (196 * white), (int) (200 * white), (int) (212 * white), 255);
                }
            }
    }

    private static void flat(double x0, double z0, double x1, double z1, double width, double y, int[] c, int a) {
        double dx = x1 - x0, dz = z1 - z0, length = Math.max(1e-4, Math.sqrt(dx * dx + dz * dz));
        double sx = -dz / length * width / 2, sz = dx / length * width / 2;
        v(x0 + sx, y, z0 + sz, c[0], c[1], c[2], a);
        v(x1 + sx, y, z1 + sz, c[0], c[1], c[2], a);
        v(x1 - sx, y, z1 - sz, c[0], c[1], c[2], a);
        v(x0 - sx, y, z0 - sz, c[0], c[1], c[2], a);
    }

    /** The white floor of the world's deepest place, buried in countless bones. */
    private static void boneGround(double depth, double ox, double oz, float light, int a) {
        int sectors = 96;
        double r0 = 0;
        List<Double> radii = new ArrayList<>();
        radii.add(r0);
        for (double r = 40; r < 40000; r *= 1.22) radii.add(r);
        for (int k = radii.size() - 2; k >= 0; k--)
            for (int s = 0; s < sectors; s++) {
                double a0 = Math.PI * 2 * s / sectors, a1 = Math.PI * 2 * (s + 1) / sectors;
                double[][] corners = {{radii.get(k), a0}, {radii.get(k), a1}, {radii.get(k + 1), a1}, {radii.get(k + 1), a0}};
                for (double[] c : corners) {
                    double x = Math.cos(c[1]) * c[0], z = Math.sin(c[1]) * c[0];
                    double mottled = noise((x + ox) * .02, (z + oz) * .02) * clamp(1 - c[0] / 600);
                    double far = c[0] / (c[0] + 1800);
                    int grey = (int) (Mth.lerp(far, 148 + mottled * 52, 196) * light);
                    v(x, -depth, z, grey, grey + 2, Math.min(255, grey + 12), 255);
                }
            }
        double cell = 46;
        int reach = 20, bx = Mth.floor(ox / cell), bz = Mth.floor(oz / cell);
        int[] dark = shade(light, 70, 72, 84);
        for (int i = -reach; i <= reach; i++)
            for (int j = -reach; j <= reach; j++) {
                int cx = bx + i, cz = bz + j;
                if (i * i + j * j > reach * reach) continue;
                for (int n = 0; n < 4; n++) {
                    double x = (cx + hash(cx * 5 + n, cz)) * cell - ox, z = (cz + hash(cx, cz * 5 + n + 11)) * cell - oz;
                    double angle = hash(cx + n * 31, cz - n * 17) * Math.PI * 2;
                    double length = 7 + hash(cx - n * 13, cz + n * 7) * 30, width = 1 + length * .055;
                    double ex = x + Math.cos(angle) * length, ez = z + Math.sin(angle) * length;
                    int[] bone = shade(light, 250, 244 - n * 6, 228 - n * 8);
                    flat(x + 2, z + 3, ex + 2, ez + 3, width * 1.5, -depth + .5, dark, a);
                    flat(x, z, ex, ez, width, -depth + 1.5 + n * .2, bone, a);
                    double kx = Math.cos(angle) * width, kz = Math.sin(angle) * width;
                    flat(x - kx, z - kz, x + kx, z + kz, width * 2.3, -depth + 1.8 + n * .2, bone, a); // joints
                    flat(ex - kx, ez - kz, ex + kx, ez + kz, width * 2.3, -depth + 1.8 + n * .2, bone, a);
                }
                if (hash(cx * 3 + 1, cz * 3 + 2) > .8) { // a broken rib sticking out of the pile
                    double angle = hash(cz, cx) * Math.PI * 2;
                    rib(new Vec3((cx + .5) * cell - ox, -depth, (cz + .5) * cell - oz), new Vec3(Math.cos(angle), 0, Math.sin(angle)),
                            8 + hash(cx + 4, cz + 9) * 16, 1.6, bone(light), a);
                }
            }
    }

    private static int[] bone(float light) { return shade(light, 240, 234, 220); }

    private static void bone(Vec3 from, Vec3 to, double r0, double r1, int[] color, int alpha) {
        Vec3[] p = plane(to.subtract(from).normalize());
        Vec3 middle = from.add(to).scale(.5);
        int sides = 8;
        for (int i = 0; i < sides; i++) {
            double a0 = Math.PI * 2 * i / sides, a1 = Math.PI * 2 * (i + 1) / sides, mid = (a0 + a1) / 2;
            Vec3 x = p[0].scale(Math.cos(a0)).add(p[1].scale(Math.sin(a0)));
            Vec3 y = p[0].scale(Math.cos(a1)).add(p[1].scale(Math.sin(a1)));
            Vec3 normal = p[0].scale(Math.cos(mid)).add(p[1].scale(Math.sin(mid)));
            if (normal.dot(middle) > 0) continue; // the far side is hidden
            double k = .68 + .32 * Math.max(0, normal.y);
            quad(from.add(x.scale(r0)), from.add(y.scale(r0)), to.add(y.scale(r1)), to.add(x.scale(r1)),
                    (int) (color[0] * k), (int) (color[1] * k), (int) (color[2] * k), alpha);
        }
    }

    /** A curved rib lying on its back, rising to a sharp point. */
    private static void rib(Vec3 base, Vec3 out, double size, double thick, int[] color, int alpha) {
        Vec3 last = base;
        int parts = size > 100 ? 30 : 9;
        for (int n = 1; n <= parts; n++) {
            double t = (double) n / parts * 2.65;
            Vec3 next = base.add(out.scale(Math.sin(t) * size)).add(0, (1 - Math.cos(t)) * size * .72, 0);
            bone(last, next, thick * (1 - (n - 1.0) / (parts + 1)), thick * (1 - (double) n / (parts + 1)), color, alpha);
            last = next;
        }
    }

    private static Vec3 spine(double s, double depth, double side) {
        return new Vec3(s, depth + Math.sin(s * .011) * 14, side + Math.sin(s * .019) * 55 + Math.sin(s * .0073) * 35);
    }

    /** Stretches to the horizon in both directions; far pieces are drawn coarser. */
    private static void serpent(double scroll, double depth, double side, double scale, int[] color, int alpha) {
        double step = 3.2 * scale;
        List<double[]> pieces = new ArrayList<>();
        // pieces are fixed to the serpent, so single bones visibly stream past as you fly along it
        double start = -Math.floorMod((long) (scroll * 1000), (long) (step * 1000)) / 1000.0;
        for (int direction = -1; direction <= 1; direction += 2) {
            double x = start;
            while (Math.abs(x) < 20000) {
                double length = step * Math.max(1, Math.abs(x) / 300);
                double next = x + direction * length;
                pieces.add(new double[]{Math.min(x, next), Math.max(x, next)});
                x = next;
            }
        }
        pieces.sort((p, q) -> Double.compare(Math.abs(q[0]), Math.abs(p[0]))); // far first
        for (double[] piece : pieces) {
            double x = piece[0], next = piece[1], wide = (next - x) / step;
            Vec3 at = spine(x + scroll, depth, side).subtract(scroll, 0, 0);
            Vec3 to = spine(next + scroll, depth, side).subtract(scroll, 0, 0);
            bone(at, at.add(to.subtract(at).scale(.74)), 2.4 * scale, 1.7 * scale, color, alpha);
            bone(at, at.add(0, 6.5 * scale, 0), .85 * scale, .1, color, alpha);
            if (wide > 6) continue; // too far to see single ribs
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 last = at;
                for (int n = 1; n <= 6; n++) {
                    double t = n / 6.0 * 2.3;
                    Vec3 p = at.add(n * .3 * scale, -(1 - Math.cos(t)) * 6 * scale, sign * Math.sin(t) * 11 * scale);
                    bone(last, p, (1.0 - n * .12) * scale, (.88 - n * .12) * scale, color, alpha);
                    last = p;
                }
            }
        }
    }

    /** One ribcage, seven times larger than before, forming the floor around the spot it rests on. */
    private static void ribcage(Vec3 centre, float light, int alpha) {
        int[] color = shade(light, 232, 226, 212);
        for (int i = -9; i < 9; i++)
            bone(centre.add(i * 49, 0, 0), centre.add(i * 49 + 38, 0, 0), 25, 20, color, alpha);
        List<int[]> ribs = new ArrayList<>();
        for (int k = -4; k <= 4; k++)
            for (int sign = -1; sign <= 1; sign += 2) ribs.add(new int[]{k, sign});
        ribs.sort((p, q) -> Double.compare(centre.add(q[0] * 91, 0, q[1] * 200).lengthSqr(),
                centre.add(p[0] * 91, 0, p[1] * 200).lengthSqr()));
        for (int[] r : ribs)
            rib(centre.add(r[0] * 91, 0, 0), new Vec3(0, 0, r[1]), (52 - Math.abs(r[0]) * 3.5) * 7,
                    (2.6 - Math.abs(r[0]) * .2) * 7, color, alpha);
    }
}
