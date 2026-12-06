package com.basehunter.module;

import com.basehunter.Config;
import com.basehunter.util.Projector;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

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

    public static void renderHud(DrawContext ctx, Projector proj, float tickDelta) {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.espEnabled || mc.world == null || mc.player == null) return;
        if (!cfg.espTracers && !cfg.espLabels) return;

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
            if (cfg.espLabels) {
                float[] s = proj.project(pos.x, pos.y + e.getHeight() + 0.5, pos.z);
                if (s == null) continue;
                int dist = (int) Math.sqrt(e.squaredDistanceTo(mc.player));
                String text = e.getName().getString() + " [" + dist + "m]";
                int w = mc.textRenderer.getWidth(text);
                int x = (int) s[0] - w / 2, y = (int) s[1] - 4;
                ctx.fill(x - 2, y - 2, x + w + 2, y + 10, 0x90000000);
                ctx.drawTextWithShadow(mc.textRenderer, text, x, y, argb);
            }
        }
    }
}
