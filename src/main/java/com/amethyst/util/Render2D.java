package com.amethyst.util;

import net.minecraft.client.gui.DrawContext;

/** Rounded shapes built from plain fills, so they work on any GUI backend. */
public final class Render2D {
    private Render2D() {}

    /** Filled rounded rectangle. */
    public static void roundRect(DrawContext ctx, int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        if (r == 0) {
            ctx.fill(x, y, x + w, y + h, argb);
            return;
        }
        ctx.fill(x, y + r, x + w, y + h - r, argb);
        for (int i = 0; i < r; i++) {
            int inset = inset(r, i);
            ctx.fill(x + inset, y + i, x + w - inset, y + i + 1, argb);
            ctx.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, argb);
        }
    }

    /** 1px rounded outline. */
    public static void roundRectOutline(DrawContext ctx, int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        ctx.fill(x + r, y, x + w - r, y + 1, argb);
        ctx.fill(x + r, y + h - 1, x + w - r, y + h, argb);
        ctx.fill(x, y + r, x + 1, y + h - r, argb);
        ctx.fill(x + w - 1, y + r, x + w, y + h - r, argb);
        int prev = r;
        for (int i = 0; i < r; i++) {
            int inset = inset(r, i);
            int from = inset, to = Math.max(inset + 1, prev);
            // top-left / top-right / bottom-left / bottom-right arcs
            ctx.fill(x + from, y + i, x + to, y + i + 1, argb);
            ctx.fill(x + w - to, y + i, x + w - from, y + i + 1, argb);
            ctx.fill(x + from, y + h - i - 1, x + to, y + h - i, argb);
            ctx.fill(x + w - to, y + h - i - 1, x + w - from, y + h - i, argb);
            prev = inset;
        }
    }

    public static void rectOutline(DrawContext ctx, int x, int y, int w, int h, int argb) {
        ctx.fill(x, y, x + w, y + 1, argb);
        ctx.fill(x, y + h - 1, x + w, y + h, argb);
        ctx.fill(x, y, x + 1, y + h, argb);
        ctx.fill(x + w - 1, y, x + w, y + h, argb);
    }

    private static int inset(int r, int row) {
        double dy = r - row - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
    }

    public static void circle(DrawContext ctx, int cx, int cy, int r, int argb) {
        for (int dy = -r; dy < r; dy++) {
            double yy = dy + 0.5;
            int half = (int) Math.round(Math.sqrt(Math.max(0, r * r - yy * yy)));
            ctx.fill(cx - half, cy + dy, cx + half, cy + dy + 1, argb);
        }
    }

    /** Pill-shaped on/off switch. t = 0..1 animation progress. */
    public static void toggle(DrawContext ctx, int x, int y, float t, int accent) {
        int w = 22, h = 12;
        int off = 0xFF2A2533;
        int bg = lerpColor(off, 0xFF000000 | accent, t);
        roundRect(ctx, x, y, w, h, 6, bg);
        int knobX = x + 2 + Math.round(t * (w - h));
        circle(ctx, knobX + 4, y + 6, 4, 0xFFF4F0FF);
    }

    /** A small faceted gem: the Amethyst logo. */
    public static void gem(DrawContext ctx, int cx, int cy, int size, int accent) {
        int dark = lerpColor(0xFF000000 | accent, 0xFF1A0F2E, 0.45f);
        int light = lerpColor(0xFF000000 | accent, 0xFFFFFFFF, 0.35f);
        int top = size / 3;
        for (int i = 0; i < size; i++) {
            // upper crown: widens quickly, lower pavilion: narrows to a point
            int half = i < top ? (int) (size * 0.25 + (i / (float) top) * size * 0.25) : (int) ((size - i) / (float) (size - top) * size * 0.5);
            int y = cy - size / 2 + i;
            ctx.fill(cx - half, y, cx, y + 1, i < top ? light : 0xFF000000 | accent);
            ctx.fill(cx, y, cx + half, y + 1, i < top ? 0xFF000000 | accent : dark);
        }
    }

    public static int lerpColor(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    public static int withAlpha(int rgb, int alpha) {
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }
}
