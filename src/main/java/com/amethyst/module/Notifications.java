package com.amethyst.module;

import com.amethyst.Config;
import com.amethyst.util.Render2D;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Util;

import java.util.*;

/** Animated toast notifications + player enter/leave alerts. */
public final class Notifications {
    private Notifications() {}

    public enum Type {
        ON(0x4CFF6A, "✔"), OFF(0x8C8499, "✖"), INFO(-1, "◆"), FIND(0xFF4D8D, "⌖"), PLAYER(0xFFA024, "☺");

        final int color; // -1 = accent
        final String icon;

        Type(int color, String icon) {
            this.color = color;
            this.icon = icon;
        }
    }

    private record Toast(String title, String text, Type type, long start, long life) {}

    private static final List<Toast> TOASTS = new ArrayList<>();
    private static final int W = 168, H = 32;

    public static void push(String title, String text, Type type) {
        Config cfg = Config.INSTANCE;
        if (!cfg.notifyEnabled) return;
        long life = Math.max(1, cfg.notifySeconds) * 1000L + (type == Type.FIND ? 3000 : 0);
        TOASTS.add(0, new Toast(title, text, type, Util.getMeasuringTimeMs(), life));
        while (TOASTS.size() > 6) TOASTS.remove(TOASTS.size() - 1);
        MinecraftClient mc = MinecraftClient.getInstance();
        if (cfg.notifySound && mc.player != null && type != Type.OFF) {
            float pitch = type == Type.FIND ? 1.6f : type == Type.PLAYER ? 0.8f : 1.2f;
            mc.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, type == Type.ON ? 0.25f : 0.6f, pitch);
        }
    }

    public static void module(String name, boolean on) {
        if (!Config.INSTANCE.notifyModules) return;
        push(name, on ? "Enabled" : "Disabled", on ? Type.ON : Type.OFF);
    }

    // ------------------------------------------------------------------ player alerts

    private static final Map<UUID, String> SEEN = new HashMap<>();
    private static ClientWorld lastWorld;
    private static int warmup;

    public static void tick(MinecraftClient mc) {
        ClientWorld world = mc.world;
        if (world != lastWorld) {
            lastWorld = world;
            SEEN.clear();
            warmup = 60; // don't spam everyone who's already there when you join
        }
        if (world == null || mc.player == null) return;
        Config cfg = Config.INSTANCE;

        Set<UUID> now = new HashSet<>();
        for (PlayerEntity p : world.getPlayers()) {
            if (p == mc.player) continue;
            now.add(p.getUuid());
            if (SEEN.containsKey(p.getUuid())) continue;
            String name = p.getName().getString();
            SEEN.put(p.getUuid(), name);
            if (warmup <= 0 && cfg.notifyPlayers) {
                int dist = (int) Math.sqrt(p.squaredDistanceTo(mc.player));
                push(name, "Entered render distance · " + dist + "m · " + (int) p.getX() + " " + (int) p.getZ(), Type.PLAYER);
            }
        }
        Iterator<Map.Entry<UUID, String>> it = SEEN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, String> e = it.next();
            if (now.contains(e.getKey())) continue;
            it.remove();
            if (warmup <= 0 && cfg.notifyPlayers && cfg.notifyPlayersLeave) push(e.getValue(), "Left render distance", Type.OFF);
        }
        if (warmup > 0) warmup--;
    }

    // ------------------------------------------------------------------ rendering

    public static void render(DrawContext ctx) {
        if (TOASTS.isEmpty()) return;
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        TextRenderer tr = mc.textRenderer;
        long now = Util.getMeasuringTimeMs();
        TOASTS.removeIf(t -> now > t.start() + t.life() + 300);

        int corner = cfg.notifyCorner;
        boolean right = corner == 1 || corner == 3, bottom = corner == 2 || corner == 3;
        int[] base = Spotify.corner(ctx, corner, W, H, 6, bottom ? 24 : 6);
        int stack = 0;
        for (Toast t : TOASTS) {
            float in = Math.min(1f, (now - t.start()) / 250f);
            float out = Math.min(1f, Math.max(0f, (t.start() + t.life() + 300 - now) / 300f));
            float k = ease(Math.min(in, out));
            int x = base[0] + (int) ((right ? 1 : -1) * (1 - k) * (W + 12));
            int y = base[1] + (bottom ? -stack : stack);
            stack += (int) ((H + 4) * k);

            int col = t.type().color == -1 ? cfg.accentColor : t.type().color;
            Render2D.roundRect(ctx, x, y, W, H, 6, 0xEC110D18);
            Render2D.roundRectOutline(ctx, x, y, W, H, 6, Render2D.withAlpha(col, 0x60));
            ctx.fillGradient(x + 1, y + 4, x + W / 2, y + H - 4, Render2D.withAlpha(col, 0x1C), 0x00000000);

            Render2D.circle(ctx, x + 15, y + 15, 9, Render2D.withAlpha(col, 0x40));
            Render2D.circle(ctx, x + 15, y + 15, 7, Render2D.withAlpha(col, 0xFF));
            ctx.drawTextWithShadow(tr, t.type().icon, x + 15 - tr.getWidth(t.type().icon) / 2, y + 11, 0xFFFFFFFF);

            ctx.drawTextWithShadow(tr, trim(tr, "§l" + t.title(), W - 36), x + 29, y + 6, 0xFFEDE8F5);
            ctx.getMatrices().pushMatrix();
            ctx.getMatrices().translate(x + 29, y + 18);
            ctx.getMatrices().scale(0.75f, 0.75f);
            ctx.drawTextWithShadow(tr, trim(tr, t.text(), (int) ((W - 36) / 0.75f)), 0, 0, 0xFF9A90B0);
            ctx.getMatrices().popMatrix();

            float left = 1f - Math.min(1f, (now - t.start()) / (float) t.life());
            ctx.fill(x + 6, y + H - 2, x + 6 + (int) ((W - 12) * left), y + H - 1, Render2D.withAlpha(col, 0xC0));
        }
    }

    private static float ease(float t) {
        return 1f - (float) Math.pow(1f - t, 3);
    }

    private static String trim(TextRenderer tr, String s, int maxW) {
        if (tr.getWidth(s) <= maxW) return s;
        while (s.length() > 1 && tr.getWidth(s + "…") > maxW) s = s.substring(0, s.length() - 1);
        return s + "…";
    }
}
