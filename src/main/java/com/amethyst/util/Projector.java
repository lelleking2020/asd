package com.amethyst.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3x2fStack;

/**
 * Projects world positions onto the 2D HUD using the live camera.
 * Doing it this way avoids the world-render pipeline (which changed a lot in 1.21.9+)
 * and works the same in freecam and third person.
 */
public final class Projector {
    private static final double NEAR = 0.05;

    private double cx, cy, cz;
    private double fx, fy, fz, rx, rz, ux, uy, uz;
    private double focal, halfW, halfH;

    /** Call once per frame before projecting. */
    public void setup(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Camera cam = mc.gameRenderer.getCamera();
        Vec3d p = cam.getCameraPos();
        cx = p.x; cy = p.y; cz = p.z;

        double yaw = Math.toRadians(cam.getYaw());
        double pitch = Math.toRadians(cam.getPitch());
        double cp = Math.cos(pitch);
        fx = -Math.sin(yaw) * cp;
        fy = -Math.sin(pitch);
        fz = Math.cos(yaw) * cp;
        rx = -Math.cos(yaw);
        rz = -Math.sin(yaw);
        // up = right x forward (right.y is 0)
        ux = -rz * fy;          // ry*fz - rz*fy
        uy = rz * fx - rx * fz;
        uz = rx * fy;           // rx*fy - ry*fx

        double fov = mc.options.getFov().getValue();
        focal = 1.0 / Math.tan(Math.toRadians(fov) / 2.0);
        halfW = ctx.getScaledWindowWidth() / 2.0;
        halfH = ctx.getScaledWindowHeight() / 2.0;
    }

    public Vec3d cameraPos() { return new Vec3d(cx, cy, cz); }

    public Vec3d forwardPoint(double dist) {
        return new Vec3d(cx + fx * dist, cy + fy * dist, cz + fz * dist);
    }

    /** Camera-space coordinates: [right, up, depth]. */
    private double[] toCam(double x, double y, double z) {
        double dx = x - cx, dy = y - cy, dz = z - cz;
        return new double[]{
                dx * rx + dz * rz,
                dx * ux + dy * uy + dz * uz,
                dx * fx + dy * fy + dz * fz
        };
    }

    private float[] camToScreen(double[] c) {
        double sx = halfW + (c[0] / c[2]) * focal * halfH;
        double sy = halfH - (c[1] / c[2]) * focal * halfH;
        return new float[]{(float) sx, (float) sy};
    }

    /** Returns screen [x, y] or null if behind the camera. */
    public float[] project(double x, double y, double z) {
        double[] c = toCam(x, y, z);
        if (c[2] <= NEAR) return null;
        float[] s = camToScreen(c);
        if (Math.abs(s[0]) > 1e5 || Math.abs(s[1]) > 1e5) return null;
        return s;
    }

    /** Draws a world-space line, clipped against the near plane. */
    public void line3d(DrawContext ctx, double x1, double y1, double z1,
                       double x2, double y2, double z2, float thickness, int argb) {
        double[] a = toCam(x1, y1, z1);
        double[] b = toCam(x2, y2, z2);
        if (a[2] <= NEAR && b[2] <= NEAR) return;
        if (a[2] <= NEAR) a = clip(b, a);
        else if (b[2] <= NEAR) b = clip(a, b);
        float[] sa = camToScreen(a), sb = camToScreen(b);
        if (com.amethyst.Config.INSTANCE.lineGlow) {
            int alpha = (argb >>> 24) / 4;
            line2d(ctx, sa[0], sa[1], sb[0], sb[1], thickness + 3f, (alpha << 24) | (argb & 0xFFFFFF));
        }
        line2d(ctx, sa[0], sa[1], sb[0], sb[1], thickness, argb);
    }

    /** Wireframe box: 12 edges. */
    public void box(DrawContext ctx, double x0, double y0, double z0,
                    double x1, double y1, double z1, float t, int argb) {
        // bottom
        line3d(ctx, x0, y0, z0, x1, y0, z0, t, argb);
        line3d(ctx, x1, y0, z0, x1, y0, z1, t, argb);
        line3d(ctx, x1, y0, z1, x0, y0, z1, t, argb);
        line3d(ctx, x0, y0, z1, x0, y0, z0, t, argb);
        // top
        line3d(ctx, x0, y1, z0, x1, y1, z0, t, argb);
        line3d(ctx, x1, y1, z0, x1, y1, z1, t, argb);
        line3d(ctx, x1, y1, z1, x0, y1, z1, t, argb);
        line3d(ctx, x0, y1, z1, x0, y1, z0, t, argb);
        // pillars
        line3d(ctx, x0, y0, z0, x0, y1, z0, t, argb);
        line3d(ctx, x1, y0, z0, x1, y1, z0, t, argb);
        line3d(ctx, x1, y0, z1, x1, y1, z1, t, argb);
        line3d(ctx, x0, y0, z1, x0, y1, z1, t, argb);
    }

    private static double[] clip(double[] in, double[] out) {
        double t = (in[2] - NEAR) / (in[2] - out[2]);
        return new double[]{
                in[0] + (out[0] - in[0]) * t,
                in[1] + (out[1] - in[1]) * t,
                NEAR
        };
    }

    /** A rotated thin rectangle = a line. */
    public static void line2d(DrawContext ctx, float x1, float y1, float x2, float y2, float thickness, int argb) {
        float dx = x2 - x1, dy = y2 - y1;
        float len = MathHelper.sqrt(dx * dx + dy * dy);
        if (len < 0.5f || len > 20000f) return;
        Matrix3x2fStack m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(x1, y1);
        m.rotate((float) Math.atan2(dy, dx));
        int half = Math.max(1, Math.round(thickness / 2f));
        ctx.fill(0, -half, Math.round(len), half, argb);
        m.popMatrix();
    }
}
