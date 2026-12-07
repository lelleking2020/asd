package com.amethyst.module;

import com.amethyst.Config;
import com.amethyst.util.Render2D;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.util.Util;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * "Now playing" HUD for the Spotify desktop app. No login needed, it asks the OS:
 *  - Windows: the Spotify window title ("Artist - Song"; just "Spotify ..." when paused)
 *  - macOS:   AppleScript (also gives position/duration for the progress bar)
 *  - Linux:   playerctl (MPRIS)
 * Polling runs on a background thread so it can never stall the game.
 */
public final class Spotify {
    private Spotify() {}

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Amethyst-Spotify");
        t.setDaemon(true);
        return t;
    });

    private static volatile String title = "";
    private static volatile String artist = "";
    private static volatile boolean playing;
    private static volatile boolean found;            // Spotify running at all
    private static volatile double position = -1, duration = -1;
    private static volatile long sampledAt;
    private static volatile boolean busy;
    private static long lastPoll;
    private static float barAnim;

    public static void tick() {
        Config cfg = Config.INSTANCE;
        if (!cfg.spotifyEnabled || busy) return;
        long now = System.currentTimeMillis();
        if (now - lastPoll < Math.max(1, cfg.spotifyPollSeconds) * 1000L) return;
        lastPoll = now;
        busy = true;
        POOL.submit(() -> {
            try { poll(); } catch (Exception ignored) { found = false; } finally { busy = false; }
        });
    }

    // ------------------------------------------------------------------ polling (background thread)

    private static void poll() throws Exception {
        switch (Util.getOperatingSystem()) {
            case WINDOWS -> pollWindows();
            case OSX -> pollMac();
            default -> pollLinux();
        }
    }

    private static void pollWindows() throws Exception {
        List<String> out = run("powershell", "-NoProfile", "-NonInteractive", "-Command",
                "[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
                        + "(Get-Process Spotify -ErrorAction SilentlyContinue | Where-Object {$_.MainWindowTitle} "
                        + "| Select-Object -First 1).MainWindowTitle");
        String t = out.isEmpty() ? "" : out.get(0).trim();
        if (t.isEmpty()) { found = false; playing = false; return; }
        found = true;
        int split = t.indexOf(" - ");
        if (t.startsWith("Spotify") || split < 0) {   // "Spotify Premium" / "Spotify Free" = paused
            playing = false;
            return;
        }
        artist = t.substring(0, split).trim();
        title = t.substring(split + 3).trim();
        playing = true;
        position = duration = -1;
    }

    private static void pollMac() throws Exception {
        List<String> out = run("osascript", "-e",
                "if application \"Spotify\" is running then tell application \"Spotify\" to return "
                        + "(player state as string) & linefeed & artist of current track & linefeed & name of current track"
                        + " & linefeed & (player position as string) & linefeed & ((duration of current track) / 1000 as string)");
        if (out.size() < 3) { found = false; playing = false; return; }
        found = true;
        playing = out.get(0).trim().equalsIgnoreCase("playing");
        artist = out.get(1).trim();
        title = out.get(2).trim();
        position = out.size() > 3 ? parse(out.get(3)) : -1;
        duration = out.size() > 4 ? parse(out.get(4)) : -1;
        sampledAt = System.currentTimeMillis();
    }

    private static void pollLinux() throws Exception {
        List<String> out = run("playerctl", "-p", "spotify", "metadata", "--format",
                "{{status}}\n{{artist}}\n{{title}}\n{{position}}\n{{mpris:length}}");
        if (out.size() < 3) { found = false; playing = false; return; }
        found = true;
        playing = out.get(0).trim().equalsIgnoreCase("Playing");
        artist = out.get(1).trim();
        title = out.get(2).trim();
        position = out.size() > 3 ? parse(out.get(3)) / 1_000_000.0 : -1;
        duration = out.size() > 4 ? parse(out.get(4)) / 1_000_000.0 : -1;
        sampledAt = System.currentTimeMillis();
    }

    private static double parse(String s) {
        try { return Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return -1; }
    }

    private static List<String> run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) if (!line.isBlank()) lines.add(line);
        }
        if (!p.waitFor(4, TimeUnit.SECONDS)) p.destroyForcibly();
        return lines;
    }

    // ------------------------------------------------------------------ HUD

    public static void render(DrawContext ctx, float dt) {
        Config cfg = Config.INSTANCE;
        if (!cfg.spotifyEnabled) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        TextRenderer tr = mc.textRenderer;
        int acc = cfg.accentColor;
        int green = 0x1ED760;

        String t = !found ? "Spotify isn't open" : title.isEmpty() ? "Nothing playing" : title;
        String a = !found ? "Start the desktop app" : artist.isEmpty() ? "" : artist;
        int w = 170, h = 42;
        int[] xy = corner(ctx, cfg.spotifyCorner, w, h, cfg.spotifyOffsetX, cfg.spotifyOffsetY);
        int x = xy[0], y = xy[1];

        Render2D.roundRect(ctx, x, y, w, h, 7, 0xE0110D18);
        Render2D.roundRectOutline(ctx, x, y, w, h, 7, Render2D.withAlpha(acc, 0x50));
        ctx.fillGradient(x + 1, y + 6, x + w - 1, y + h - 6, Render2D.withAlpha(acc, 0x16), 0x00000000);

        // "cover": gradient tile with a note
        Render2D.roundRect(ctx, x + 6, y + 6, 30, 30, 5, 0xFF000000 | acc);
        ctx.fillGradient(x + 7, y + 7, x + 35, y + 35, 0x00000000, 0x90000000);
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(x + 15, y + 13);
        ctx.getMatrices().scale(1.6f, 1.6f);
        ctx.drawTextWithShadow(tr, "♪", 0, 0, 0xFFFFFFFF);
        ctx.getMatrices().popMatrix();

        int tx = x + 42, maxW = w - 48;
        ctx.drawTextWithShadow(tr, scrollText(tr, t, maxW), tx, y + 7, 0xFFEDE8F5);
        small(ctx, tr, trim(tr, a, (int) (maxW / 0.75f)), tx, y + 18, 0xFF9A90B0);

        // status dot
        Render2D.circle(ctx, x + w - 8, y + 8, 2, playing ? 0xFF000000 | green : 0xFF5E5768);

        // progress bar (macOS/Linux) or animated equalizer (Windows)
        int by = y + h - 9;
        if (duration > 0 && position >= 0) {
            double pos = position + (playing ? (System.currentTimeMillis() - sampledAt) / 1000.0 : 0);
            float pr = (float) Math.max(0, Math.min(1, pos / duration));
            Render2D.roundRect(ctx, tx, by, maxW - 30, 3, 1, 0xFF2A2533);
            Render2D.roundRect(ctx, tx, by, Math.max(3, (int) ((maxW - 30) * pr)), 3, 1, 0xFF000000 | acc);
            small(ctx, tr, time(pos) + "/" + time(duration), tx + maxW - 27, by - 2, 0xFF8C8499);
        } else {
            barAnim += dt * (playing ? 6f : 0f);
            for (int i = 0; i < 5; i++) {
                int bh = playing ? 2 + (int) (4 * (0.5 + 0.5 * Math.sin(barAnim + i * 1.3))) : 2;
                ctx.fill(tx + i * 4, by + 4 - bh, tx + i * 4 + 2, by + 4, Render2D.withAlpha(playing ? green : 0x5E5768, 0xFF));
            }
            small(ctx, tr, playing ? "Now playing" : found ? "Paused" : "Offline", tx + 24, by, 0xFF8C8499);
        }
    }

    private static String time(double s) {
        int t = (int) s;
        return t / 60 + ":" + String.format("%02d", t % 60);
    }

    /** Long titles slowly scroll back and forth. */
    private static String scrollText(TextRenderer tr, String s, int maxW) {
        if (tr.getWidth(s) <= maxW) return s;
        int overflow = s.length();
        long phase = (System.currentTimeMillis() / 250) % (overflow * 2L + 16);
        int start = (int) Math.max(0, Math.min(overflow, phase - 8));
        String cut = s.substring(Math.min(start, s.length() - 1));
        return trim(tr, cut, maxW);
    }

    private static String trim(TextRenderer tr, String s, int maxW) {
        if (tr.getWidth(s) <= maxW) return s;
        while (s.length() > 1 && tr.getWidth(s + "…") > maxW) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private static void small(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(x, y);
        ctx.getMatrices().scale(0.75f, 0.75f);
        ctx.drawTextWithShadow(tr, s, 0, 0, color);
        ctx.getMatrices().popMatrix();
    }

    /** Position of a w*h box in a screen corner: 0 TL, 1 TR, 2 BL, 3 BR. */
    public static int[] corner(DrawContext ctx, int corner, int w, int h, int ox, int oy) {
        int sw = ctx.getScaledWindowWidth(), sh = ctx.getScaledWindowHeight();
        int x = (corner == 1 || corner == 3) ? sw - w - ox : ox;
        int y = (corner == 2 || corner == 3) ? sh - h - oy : oy;
        return new int[]{x, y};
    }
}
