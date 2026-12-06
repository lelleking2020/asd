package com.amethyst.gui;

import com.amethyst.AmethystClient;
import com.amethyst.Config;
import com.amethyst.gui.Feature.*;
import com.amethyst.module.BlockEsp;
import com.amethyst.module.SusChunks;
import com.amethyst.util.Render2D;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.util.*;
import java.util.function.DoubleConsumer;

/**
 * Amethyst click GUI: dark rounded panel, category sidebar with search,
 * module cards with switches, sliders, color swatches and keybind chips.
 */
public class ClickGui extends Screen {
    // ---- palette ----
    private static final int BG = 0xF50D0A13;
    private static final int SIDEBAR = 0xF5120E1A;
    private static final int CARD = 0xFF16121E;
    private static final int CARD_HOVER = 0xFF1C1726;
    private static final int FIELD = 0xFF1C1726;
    private static final int TEXT = 0xFFEDE8F5;
    private static final int SUB = 0xFF8C8499;
    private static final int DIM = 0xFF5E5768;
    private static final int[] SWATCHES = {0x9B6BFF, 0xD77BFF, 0xFF55FF, 0xFF6BD0, 0xFF3B3B, 0xFFA024,
            0xFFE83B, 0x4CFF6A, 0x3BE8FF, 0x3B8BFF, 0xAAAAAA, 0xFFFFFF};

    private static Feature.Category current = Feature.Category.VISUALS;
    private static final Set<String> EXPANDED = new HashSet<>();

    private final List<Feature> features = Features.build();
    private TextFieldWidget search;
    private double scroll, scrollTarget;
    private int maxScroll;
    private long lastFrame;
    private KeyBinding listening;

    // layout
    private int px, py, pw, ph;
    private static final int SIDE_W = 134;
    private int clipTop, clipBottom;

    // click regions rebuilt every frame
    private record Hit(int x, int y, int w, int h, Runnable click, DoubleConsumer drag) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }
    private final List<Hit> hits = new ArrayList<>();
    private Hit dragging;

    public ClickGui() {
        super(Text.literal("Amethyst"));
    }

    @Override
    protected void init() {
        pw = Math.min(width - 20, 520);
        ph = Math.min(height - 20, 320);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        String old = search != null ? search.getText() : "";
        search = new TextFieldWidget(textRenderer, px + 24, py + 42, SIDE_W - 36, 12, Text.literal("Search"));
        search.setDrawsBackground(false);
        search.setMaxLength(40);
        search.setPlaceholder(Text.literal("§8Search features..."));
        search.setEditableColor(TEXT);
        search.setText(old);
        search.setChangedListener(s -> scrollTarget = 0);
        addDrawableChild(search);
    }

    // ================================================================== render

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        drawGui(ctx, mouseX, mouseY);
    }

    private void drawGui(DrawContext ctx, int mx, int my) {
        hits.clear();
        long now = Util.getMeasuringTimeMs();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        scroll += (scrollTarget - scroll) * Math.min(1f, dt * 14f);
        int acc = Config.INSTANCE.accentColor;

        ctx.fill(0, 0, width, height, 0x55000000);

        // ---- panel ----
        Render2D.roundRect(ctx, px - 1, py - 1, pw + 2, ph + 2, 9, Render2D.withAlpha(acc, 0x45));
        Render2D.roundRect(ctx, px, py, pw, ph, 8, BG);
        Render2D.roundRect(ctx, px, py, SIDE_W, ph, 8, SIDEBAR);
        ctx.fill(px + SIDE_W - 8, py, px + SIDE_W, py + ph, SIDEBAR);
        ctx.fill(px + SIDE_W, py + 8, px + SIDE_W + 1, py + ph - 8, 0x14FFFFFF);

        clipTop = 0;
        clipBottom = height;
        drawSidebar(ctx, mx, my, acc, dt);

        // ---- content header ----
        int cx = px + SIDE_W + 14, cw = pw - SIDE_W - 28;
        String q = search.getText().trim().toLowerCase();
        boolean searching = !q.isEmpty();
        ctx.drawTextWithShadow(textRenderer, "§l" + (searching ? "Search" : current.title), cx, py + 13, TEXT);
        small(ctx, searching ? "Results for \"" + q + "\"" : current.subtitle, cx, py + 25, SUB);

        long enabled = features.stream().filter(f -> f.hasSwitch() && f.isOn.getAsBoolean()).count();
        String chip = enabled + " active";
        int chipW = (int) (textRenderer.getWidth(chip) * 0.75f) + 14;
        Render2D.roundRect(ctx, cx + cw - chipW, py + 13, chipW, 14, 7, Render2D.withAlpha(acc, 0x30));
        Render2D.circle(ctx, cx + cw - chipW + 6, py + 20, 2, 0xFF000000 | acc);
        small(ctx, chip, cx + cw - chipW + 10, py + 17, TEXT);

        // ---- content list ----
        int listTop = py + 38, listBottom = py + ph - 8;
        clipTop = listTop;
        clipBottom = listBottom;
        ctx.enableScissor(px + SIDE_W + 1, listTop, px + pw - 1, listBottom);
        int y = listTop - (int) Math.round(scroll);
        if (!searching && current == Feature.Category.FINDS) {
            y = drawFinds(ctx, cx, y, cw, mx, my, acc);
        } else {
            for (Feature f : features) {
                boolean show = searching ? f.matches(q) : f.category == current;
                if (!show) continue;
                y = drawFeature(ctx, f, cx, y, cw, mx, my, acc, dt, searching) + 6;
            }
        }
        ctx.disableScissor();

        int content = y + (int) Math.round(scroll) - listTop;
        maxScroll = Math.max(0, content - (listBottom - listTop));
        scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget));
        if (maxScroll > 0) {
            int track = listBottom - listTop;
            int bar = Math.max(20, track * track / (content + 1));
            int barY = listTop + (int) ((track - bar) * (scroll / maxScroll));
            Render2D.roundRect(ctx, px + pw - 6, barY, 3, bar, 1, Render2D.withAlpha(acc, 0x90));
        }
    }

    // ------------------------------------------------------------------ sidebar

    private void drawSidebar(DrawContext ctx, int mx, int my, int acc, float dt) {
        Render2D.gem(ctx, px + 20, py + 19, 14, acc);
        ctx.drawTextWithShadow(textRenderer, "§lAmethyst", px + 32, py + 11, TEXT);
        small(ctx, "§oAnarchy Edition 2.0", px + 32, py + 22, SUB);

        Render2D.roundRect(ctx, px + 10, py + 37, SIDE_W - 20, 18, 5, FIELD);
        if (search.isFocused()) Render2D.roundRectOutline(ctx, px + 10, py + 37, SIDE_W - 20, 18, 5, Render2D.withAlpha(acc, 0x90));
        ctx.drawTextWithShadow(textRenderer, "⌕", px + 15, py + 42, SUB);

        int y = py + 64;
        boolean searching = !search.getText().trim().isEmpty();
        for (Feature.Category cat : Feature.Category.values()) {
            boolean sel = !searching && cat == current;
            boolean hover = mx >= px + 8 && mx < px + SIDE_W - 8 && my >= y && my < y + 26;
            if (sel) {
                Render2D.roundRect(ctx, px + 8, y, SIDE_W - 16, 26, 5, Render2D.withAlpha(acc, 0x2A));
                Render2D.roundRect(ctx, px + 8, y + 5, 2, 16, 1, 0xFF000000 | acc);
            } else if (hover) {
                Render2D.roundRect(ctx, px + 8, y, SIDE_W - 16, 26, 5, 0x10FFFFFF);
            }
            ctx.drawTextWithShadow(textRenderer, cat.icon, px + 16, y + 9, sel ? 0xFF000000 | acc : SUB);
            ctx.drawTextWithShadow(textRenderer, cat.title, px + 30, y + 4, sel ? TEXT : 0xFFB8B0C6);
            small(ctx, cat.subtitle, px + 30, y + 15, sel ? SUB : DIM);
            final Feature.Category c = cat;
            hit(px + 8, y, SIDE_W - 16, 26, () -> {
                current = c;
                scrollTarget = scroll = 0;
                search.setText("");
            });
            y += 28;
        }

        // footer card
        int fy = py + ph - 36;
        Render2D.roundRect(ctx, px + 8, fy, SIDE_W - 16, 28, 6, 0xFF17131F);
        Render2D.circle(ctx, px + 18, fy + 9, 3, 0xFF3BDB6A);
        ctx.drawTextWithShadow(textRenderer, "§lAmethyst", px + 25, fy + 5, TEXT);
        ServerInfo server = client != null ? client.getCurrentServerEntry() : null;
        String where = server != null ? server.address : "Singleplayer";
        if (textRenderer.getWidth(where) * 0.75f > SIDE_W - 40) where = where.substring(0, Math.min(where.length(), 18)) + "…";
        small(ctx, "Server: §d" + where, px + 16, fy + 17, SUB);
    }

    // ------------------------------------------------------------------ feature cards

    private int drawFeature(DrawContext ctx, Feature f, int x, int y, int w, int mx, int my, int acc, float dt, boolean searching) {
        boolean exp = EXPANDED.contains(f.name) || (searching && !f.settings.isEmpty() && f.settings.size() <= 6) || !f.hasSwitch();
        int head = 32;
        int body = 0;
        if (exp && !f.settings.isEmpty()) {
            for (Setting s : f.settings) body += s.height();
            body += 8;
        }
        int total = head + body;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + head && my >= clipTop && my < clipBottom;
        boolean on = f.hasSwitch() && f.isOn.getAsBoolean();
        f.anim += ((on ? 1f : 0f) - f.anim) * Math.min(1f, dt * 14f);

        Render2D.roundRect(ctx, x, y, w, total, 6, hover ? CARD_HOVER : CARD);
        Render2D.roundRectOutline(ctx, x, y, w, total, 6, on ? Render2D.withAlpha(acc, 0x50) : 0x12FFFFFF);
        if (on) Render2D.roundRect(ctx, x, y + 8, 2, 16, 1, 0xFF000000 | acc);

        ctx.drawTextWithShadow(textRenderer, f.name, x + 10, y + 7, TEXT);
        small(ctx, f.description, x + 10, y + 19, SUB);

        int right = x + w - 10;
        if (!f.settings.isEmpty() && f.hasSwitch()) {
            ctx.drawTextWithShadow(textRenderer, exp ? "▾" : "▸", right - 6, y + 11, SUB);
            right -= 14;
        }
        hit(x, y, w, head, () -> {
            if (!f.hasSwitch()) return;
            if (f.settings.isEmpty()) f.toggle.run();
            else if (!EXPANDED.remove(f.name)) EXPANDED.add(f.name);
        });
        if (f.hasSwitch()) {
            right -= 22;
            Render2D.toggle(ctx, right, y + 10, f.anim, acc);
            hit(right - 2, y + 6, 26, 20, f.toggle);
            right -= 6;
        }
        if (f.key != null) {
            right = keyChip(ctx, f.key, right, y + 9, mx, my, acc);
        }

        if (exp && !f.settings.isEmpty()) {
            int sy = y + head;
            ctx.fill(x + 10, sy - 2, x + w - 10, sy - 1, 0x10FFFFFF);
            for (Setting s : f.settings) {
                drawSetting(ctx, s, x + 12, sy + 2, w - 24, mx, my, acc);
                sy += s.height();
            }
        }
        return y + total;
    }

    /** Draws a keybind chip ending at {@code right}; returns the new right edge. */
    private int keyChip(DrawContext ctx, KeyBinding kb, int right, int y, int mx, int my, int acc) {
        boolean wait = listening == kb;
        String label = wait ? "press a key" : kb.isUnbound() ? "none" : kb.getBoundKeyLocalizedText().getString();
        int w = (int) (textRenderer.getWidth(label) * 0.75f) + 10;
        int x = right - w;
        boolean hover = mx >= x && mx < right && my >= y && my < y + 13;
        Render2D.roundRect(ctx, x, y, w, 13, 4, wait ? Render2D.withAlpha(acc, 0x70) : hover ? 0xFF2A2436 : 0xFF221C2D);
        small(ctx, label, x + 5, y + 4, wait ? TEXT : 0xFFC9C0D8);
        hit(x, y, w, 13, () -> listening = wait ? null : kb);
        return x - 5;
    }

    // ------------------------------------------------------------------ settings

    private void drawSetting(DrawContext ctx, Setting s, int x, int y, int w, int mx, int my, int acc) {
        switch (s) {
            case Bool b -> {
                boolean v = b.get().getAsBoolean();
                ctx.drawTextWithShadow(textRenderer, b.label(), x, y + 4, 0xFFCFC8DA);
                Render2D.toggle(ctx, x + w - 22, y + 2, v ? 1f : 0f, acc);
                hit(x, y, w, 16, () -> b.set().accept(!b.get().getAsBoolean()));
            }
            case Slider sl -> {
                ctx.drawTextWithShadow(textRenderer, sl.label(), x, y + 1, 0xFFCFC8DA);
                String val = sl.shown();
                small(ctx, val, x + w - (int) (textRenderer.getWidth(val) * 0.75f), y + 3, 0xFF000000 | acc);
                int ty = y + 13;
                float t = (sl.get().getAsInt() - sl.min()) / (float) (sl.max() - sl.min());
                t = Math.max(0, Math.min(1, t));
                Render2D.roundRect(ctx, x, ty, w, 4, 2, 0xFF2A2533);
                Render2D.roundRect(ctx, x, ty, Math.max(4, (int) (w * t)), 4, 2, 0xFF000000 | acc);
                Render2D.circle(ctx, x + (int) (w * t), ty + 2, 4, 0xFFF4F0FF);
                hitDrag(x - 3, y, w + 6, 20, mx2 -> {
                    double p = Math.max(0, Math.min(1, (mx2 - x) / w));
                    sl.set().accept((int) Math.round(sl.min() + p * (sl.max() - sl.min())));
                });
            }
            case Color c -> {
                ctx.drawTextWithShadow(textRenderer, c.label(), x, y + 4, 0xFFCFC8DA);
                int cur = c.get().getAsInt() & 0xFFFFFF;
                int sx = x + w - SWATCHES.length * 12 + 2;
                for (int col : SWATCHES) {
                    boolean sel = col == cur;
                    if (sel) Render2D.roundRect(ctx, sx - 1, y + 2, 12, 12, 3, 0xFFFFFFFF);
                    Render2D.roundRect(ctx, sx, y + 3, 10, 10, 3, 0xFF000000 | col);
                    final int chosen = col;
                    hit(sx, y + 3, 10, 10, () -> c.set().accept(chosen));
                    sx += 12;
                }
            }
            case Action a -> {
                int bw = textRenderer.getWidth(a.label()) + 16;
                boolean hover = mx >= x && mx < x + bw && my >= y + 2 && my < y + 17 && my >= clipTop && my < clipBottom;
                Render2D.roundRect(ctx, x, y + 2, bw, 15, 4, hover ? Render2D.withAlpha(acc, 0x80) : 0xFF241E30);
                ctx.drawTextWithShadow(textRenderer, a.label(), x + 8, y + 6, TEXT);
                hit(x, y + 2, bw, 15, a.run());
            }
            case Key k -> {
                ctx.drawTextWithShadow(textRenderer, k.label(), x, y + 4, 0xFFCFC8DA);
                keyChip(ctx, k.binding(), x + w, y + 2, mx, my, acc);
            }
            case Flag fl -> {
                Config.Flag cfg = fl.flag().cfg();
                Render2D.toggle(ctx, x, y + 3, cfg.enabled ? 1f : 0f, acc);
                ctx.drawTextWithShadow(textRenderer, fl.flag().title, x + 28, y + 2, cfg.enabled ? 0xFFCFC8DA : DIM);
                small(ctx, fl.flag().description, x + 28, y + 13, DIM);
                hit(x, y, w - 96, 22, () -> {
                    cfg.enabled = !cfg.enabled;
                    Features.flagsDirty = true;
                });
                int sw = 64, sx = x + w - sw;
                String val = cfg.weight + "%";
                small(ctx, val, sx - 4 - (int) (textRenderer.getWidth(val) * 0.75f), y + 5, cfg.enabled ? 0xFF000000 | acc : DIM);
                float t = cfg.weight / 300f;
                Render2D.roundRect(ctx, sx, y + 6, sw, 4, 2, 0xFF2A2533);
                Render2D.roundRect(ctx, sx, y + 6, Math.max(4, (int) (sw * t)), 4, 2, cfg.enabled ? 0xFF000000 | acc : 0xFF3A3445);
                Render2D.circle(ctx, sx + (int) (sw * t), y + 8, 4, 0xFFF4F0FF);
                hitDrag(sx - 4, y, sw + 8, 18, mx2 -> {
                    double p = Math.max(0, Math.min(1, (mx2 - sx) / sw));
                    cfg.weight = (int) Math.round(p * 60) * 5; // steps of 5%
                    Features.flagsDirty = true;
                });
            }
            case BlockRow br -> {
                Config.BlockTarget t = br.target().cfg();
                Render2D.roundRect(ctx, x, y + 3, 10, 10, 3, 0xFF000000 | t.color);
                hit(x, y + 3, 10, 10, () -> t.color = nextSwatch(t.color));
                ctx.drawTextWithShadow(textRenderer, br.target().title, x + 16, y + 4, 0xFFCFC8DA);
                int bx = x + w - 22;
                Render2D.toggle(ctx, bx, y + 2, t.tracer ? 1f : 0f, acc);
                hit(bx - 2, y, 26, 16, () -> t.tracer = !t.tracer);
                small(ctx, "Tracer", bx - 30, y + 5, SUB);
                bx -= 66;
                Render2D.toggle(ctx, bx, y + 2, t.esp ? 1f : 0f, acc);
                hit(bx - 2, y, 26, 16, () -> t.esp = !t.esp);
                small(ctx, "Box", bx - 18, y + 5, SUB);
            }
        }
    }

    private static int nextSwatch(int rgb) {
        int cur = rgb & 0xFFFFFF;
        for (int i = 0; i < SWATCHES.length; i++) if (SWATCHES[i] == cur) return SWATCHES[(i + 1) % SWATCHES.length];
        return SWATCHES[0];
    }

    // ------------------------------------------------------------------ finds page

    private int drawFinds(DrawContext ctx, int x, int y, int w, int mx, int my, int acc) {
        Config cfg = Config.INSTANCE;
        // toolbar
        int bx = x;
        bx = pill(ctx, "⟳ Rescan", bx, y, mx, my, acc, SusChunks::clear) + 6;
        bx = pill(ctx, "Clear ignored (" + cfg.susIgnored.size() + ")", bx, y, mx, my, acc, SusChunks::clearIgnored) + 6;
        pill(ctx, "Open finds log", bx, y, mx, my, acc, () -> Util.getOperatingSystem().open(Config.DIR.toUri()));
        y += 22;

        if (!cfg.susEnabled) {
            Render2D.roundRect(ctx, x, y, w, 40, 6, CARD);
            ctx.drawTextWithShadow(textRenderer, "Sus Chunks is off", x + 10, y + 8, TEXT);
            small(ctx, "Turn it on to start finding bases", x + 10, y + 21, SUB);
            pill(ctx, "Turn on", x + w - 60, y + 12, mx, my, acc, () -> cfg.susEnabled = true);
            return y + 46;
        }

        List<SusChunks.Area> areas = SusChunks.getAreas();
        if (areas.isEmpty()) {
            Render2D.roundRect(ctx, x, y, w, 40, 6, CARD);
            ctx.drawTextWithShadow(textRenderer, "Nothing suspicious yet", x + 10, y + 8, TEXT);
            small(ctx, SusChunks.scannedCount() + " chunks scanned. Keep exploring.", x + 10, y + 21, SUB);
            return y + 46;
        }

        int i = 1;
        double pxp = client.player != null ? client.player.getX() : 0, pzp = client.player != null ? client.player.getZ() : 0;
        for (SusChunks.Area a : areas) {
            boolean tracked = SusChunks.isTracked(a);
            int h = 44;
            Render2D.roundRect(ctx, x, y, w, h, 6, tracked ? Render2D.withAlpha(acc, 0x28) : CARD);
            Render2D.roundRectOutline(ctx, x, y, w, h, 6, tracked ? Render2D.withAlpha(acc, 0x90) : 0x12FFFFFF);

            int col = SusChunks.colorFor(a.probability(), 0xFF);
            String pct = a.percent() + "%";
            ctx.getMatrices().pushMatrix();
            ctx.getMatrices().translate(x + 10, y + 12);
            ctx.getMatrices().scale(1.6f, 1.6f);
            ctx.drawTextWithShadow(textRenderer, pct, 0, 0, col);
            ctx.getMatrices().popMatrix();

            int tx = x + 54;
            int bxw = (int) a.centerX(), bzw = (int) a.centerZ();
            int dist = (int) Math.sqrt((bxw - pxp) * (bxw - pxp) + (bzw - pzp) * (bzw - pzp));
            ctx.drawTextWithShadow(textRenderer, "Area #" + i + "  §8·  §7" + a.chunks + (a.chunks == 1 ? " chunk" : " chunks"), tx, y + 6, TEXT);
            small(ctx, "X " + bxw + "   Y " + a.avgY + "   Z " + bzw + "   §8·   §7" + dist + "m away", tx, y + 18, 0xFFC9C0D8);
            small(ctx, a.reasons(4), tx, y + 29, SUB);

            int r = x + w - 8;
            r = pillRight(ctx, "Ignore", r, y + 14, mx, my, acc, () -> SusChunks.ignore(a)) - 4;
            r = pillRight(ctx, "Copy", r, y + 14, mx, my, acc, () -> client.keyboard.setClipboard(bxw + " " + a.avgY + " " + bzw)) - 4;
            pillRight(ctx, tracked ? "Untrack" : "Track", r, y + 14, mx, my, acc, () -> SusChunks.track(a));
            y += h + 6;
            i++;
        }
        return y;
    }

    private int pill(DrawContext ctx, String label, int x, int y, int mx, int my, int acc, Runnable run) {
        int w = textRenderer.getWidth(label) + 14;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + 15 && my >= clipTop && my < clipBottom;
        Render2D.roundRect(ctx, x, y, w, 15, 4, hover ? Render2D.withAlpha(acc, 0x80) : 0xFF241E30);
        ctx.drawTextWithShadow(textRenderer, label, x + 7, y + 4, TEXT);
        hit(x, y, w, 15, run);
        return x + w;
    }

    private int pillRight(DrawContext ctx, String label, int right, int y, int mx, int my, int acc, Runnable run) {
        int w = textRenderer.getWidth(label) + 14;
        pill(ctx, label, right - w, y, mx, my, acc, run);
        return right - w;
    }

    // ------------------------------------------------------------------ helpers

    private void small(DrawContext ctx, String s, int x, int y, int color) {
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(x, y);
        ctx.getMatrices().scale(0.75f, 0.75f);
        ctx.drawTextWithShadow(textRenderer, s, 0, 0, color);
        ctx.getMatrices().popMatrix();
    }

    private void hit(int x, int y, int w, int h, Runnable click) {
        addHit(new Hit(x, y, w, h, click, null));
    }

    private void hitDrag(int x, int y, int w, int h, DoubleConsumer drag) {
        addHit(new Hit(x, y, w, h, null, drag));
    }

    private void addHit(Hit h) {
        // ignore parts of the list that are scrolled out of view
        int top = Math.max(h.y, clipTop), bottom = Math.min(h.y + h.h, clipBottom);
        if (bottom <= top) return;
        hits.add(new Hit(h.x, top, h.w, bottom - top, h.click, h.drag));
    }

    private void bind(KeyBinding kb, InputUtil.Key key) {
        kb.setBoundKey(key);
        KeyBinding.updateKeysByCode();
        client.options.write();
    }

    // ================================================================== input

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (listening != null) {
            bind(listening, InputUtil.Type.MOUSE.createFromCode(click.button()));
            listening = null;
            return true;
        }
        if (search.isMouseOver(click.x(), click.y())) return super.mouseClicked(click, doubled);
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.contains(click.x(), click.y())) continue;
            if (click.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return true;
            setFocused(null);
            search.setFocused(false);
            if (h.drag != null) {
                dragging = h;
                h.drag.accept(click.x());
            } else if (h.click != null) {
                h.click.run();
            }
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        if (dragging != null) {
            dragging.drag.accept(click.x());
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        dragging = null;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX > px + SIDE_W && mouseX < px + pw && mouseY > py && mouseY < py + ph) {
            scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget - verticalAmount * 28));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (listening != null) {
            bind(listening, key == GLFW.GLFW_KEY_ESCAPE ? InputUtil.UNKNOWN_KEY : InputUtil.Type.KEYSYM.createFromCode(key));
            listening = null;
            return true;
        }
        if (!search.isFocused() && key == KeyBindingHelper.getBoundKeyOf(AmethystClient.MENU).getCode()) {
            close();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void close() {
        Config.save();
        if (Features.flagsDirty) {
            Features.flagsDirty = false;
            SusChunks.initWeights();
            SusChunks.clear();
        }
        super.close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
