package com.amethyst.module;

import com.amethyst.Config;
import com.amethyst.util.Projector;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.amethyst.util.Render2D;

/**
 * ESP = vanilla glow outline forced on (visible through walls) with a custom colour per category,
 * plus optional HUD tracers and name/distance labels.
 */
public final class Esp {
    public enum Category { PLAYER, HOSTILE, PASSIVE, ITEM, OTHER }

    private Esp() {}

    public static Category categorize(Entity e) {
        if (e instanceof PlayerEntity) return Category.PLAYER;
        if (e instanceof Monster) return Category.HOSTILE;
        if (e instanceof LivingEntity) return Category.PASSIVE;
        if (e instanceof ItemEntity) return Category.ITEM;
        return Category.OTHER;
    }

    public static boolean categoryEnabled(Category c) {
        Config cfg = Config.INSTANCE;
        return switch (c) {
            case PLAYER -> cfg.espPlayers;
            case HOSTILE -> cfg.espHostiles;
            case PASSIVE -> cfg.espPassives;
            case ITEM -> cfg.espItems;
            case OTHER -> cfg.espOther;
        };
    }

    public static int color(Category c) {
        Config cfg = Config.INSTANCE;
        return switch (c) {
            case PLAYER -> cfg.colorPlayers;
            case HOSTILE -> cfg.colorHostiles;
            case PASSIVE -> cfg.colorPassives;
            case ITEM -> cfg.colorItems;
            case OTHER -> cfg.colorOther;
        } & 0xFFFFFF;
    }

    /** Should this entity get the ESP outline? */
    public static boolean shouldHighlight(Entity e) {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.espEnabled || mc.player == null || e == mc.player) return false;
        if (!categoryEnabled(categorize(e))) return false;
        return e.squaredDistanceTo(mc.player) <= (double) cfg.espMaxDistance * cfg.espMaxDistance;
    }

    /** Projects the 8 corners of the (interpolated) hitbox; returns [minX, minY, maxX, maxY] or null. */
    private static int[] screenBox(Projector proj, Entity e, Vec3d lerped) {
        Box bb = e.getBoundingBox().offset(lerped.x - e.getX(), lerped.y - e.getY(), lerped.z - e.getZ());
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            float[] s = proj.project((i & 1) == 0 ? bb.minX : bb.maxX, (i & 2) == 0 ? bb.minY : bb.maxY, (i & 4) == 0 ? bb.minZ : bb.maxZ);
            if (s == null) return null;
            minX = Math.min(minX, s[0]); minY = Math.min(minY, s[1]);
            maxX = Math.max(maxX, s[0]); maxY = Math.max(maxY, s[1]);
        }
        if (maxX - minX < 2 || maxY - minY < 2) return null;
        return new int[]{(int) minX, (int) minY, (int) maxX, (int) maxY};
    }

    private static void corners(DrawContext ctx, int x, int y, int w, int h, int c) {
        int lx = Math.max(3, w / 4), ly = Math.max(3, h / 5);
        int shadow = 0x90000000;
        int[][] segs = {
                {x, y, x + lx, y + 1}, {x, y, x + 1, y + ly},
                {x + w - lx, y, x + w, y + 1}, {x + w - 1, y, x + w, y + ly},
                {x, y + h - 1, x + lx, y + h}, {x, y + h - ly, x + 1, y + h},
                {x + w - lx, y + h - 1, x + w, y + h}, {x + w - 1, y + h - ly, x + w, y + h}};
        for (int[] sgm : segs) ctx.fill(sgm[0] - 1, sgm[1] - 1, sgm[2] + 1, sgm[3] + 1, shadow);
        for (int[] sgm : segs) ctx.fill(sgm[0], sgm[1], sgm[2], sgm[3], c);
    }

    public static boolean shouldGlow(Entity e) {
        return Config.INSTANCE.espGlow && shouldHighlight(e);
    }

    public static void renderHud(DrawContext ctx, Projector proj, float tickDelta) {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.espEnabled || mc.world == null || mc.player == null) return;
        if (!cfg.espTracers && !cfg.espLabels && cfg.espBoxStyle == 0 && !cfg.espHealthBar) return;

        Vec3d start = proj.forwardPoint(1.0);
        for (Entity e : mc.world.getEntities()) {
            if (!shouldHighlight(e)) continue;
            Category cat = categorize(e);
            int argb = 0xFF000000 | color(cat);
            Vec3d pos = e.getLerpedPos(tickDelta);

            if (cfg.espTracers) {
                proj.line3d(ctx, start.x, start.y, start.z,
                        pos.x, pos.y + e.getHeight() / 2.0, pos.z, 1.5f, (argb & 0x00FFFFFF) | 0xC0000000);
            }
            // ---- 2D box from the projected bounding box ----
            int[] r = screenBox(proj, e, pos);
            if (r != null) {
                int bx = r[0], by = r[1], bw = r[2] - r[0], bh = r[3] - r[1];
                if (cfg.espBoxStyle == 1) {
                    Render2D.rectOutline(ctx, bx - 1, by - 1, bw + 2, bh + 2, 0x90000000);
                    Render2D.rectOutline(ctx, bx + 1, by + 1, bw - 2, bh - 2, 0x60000000);
                    Render2D.rectOutline(ctx, bx, by, bw, bh, argb);
                } else if (cfg.espBoxStyle == 2) {
                    corners(ctx, bx, by, bw, bh, argb);
                }
                if (cfg.espHealthBar && e instanceof LivingEntity le && le.getMaxHealth() > 0) {
                    float hp = Math.max(0, Math.min(1, le.getHealth() / le.getMaxHealth()));
                    int hx = bx - 4;
                    ctx.fill(hx - 1, by - 1, hx + 2, by + bh + 1, 0xA0000000);
                    int fill = (int) (bh * hp);
                    ctx.fill(hx, by + bh - fill, hx + 1, by + bh, Render2D.lerpColor(0xFFFF3B3B, 0xFF4CFF6A, hp));
                }
            }

            if (cfg.espLabels) {
                float[] s = r != null && cfg.espBoxStyle != 0
                        ? new float[]{(r[0] + r[2]) / 2f, r[1] - 8}
                        : proj.project(pos.x, pos.y + e.getHeight() + 0.5, pos.z);
                if (s == null) continue;
                int dist = (int) Math.sqrt(e.squaredDistanceTo(mc.player));
                String text = e.getName().getString() + " §7" + dist + "m";
                if (e instanceof LivingEntity le) text += " §c" + Math.round(le.getHealth()) + "❤";
                int w = mc.textRenderer.getWidth(text);
                int x = (int) s[0] - w / 2, y = (int) s[1] - 4;
                Render2D.roundRect(ctx, x - 3, y - 2, w + 6, 12, 3, 0xA0100C16);
                ctx.fill(x - 3, y + 9, x + w + 3, y + 10, argb);
                ctx.drawTextWithShadow(mc.textRenderer, text, x, y, argb);
            }
        }
    }
}
