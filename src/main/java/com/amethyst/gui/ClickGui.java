package com.amethyst.gui;

import com.amethyst.AmethystClient;
import com.amethyst.Config;
import com.amethyst.gui.Feature.*;
import com.amethyst.module.BlockEsp;
import com.amethyst.module.SusChunks;
import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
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
 * Amethyst click GUI.
 * Sidebar (MODULES / GENERAL sections with counts), "Italic Bold" header with module counter,
 * search box, All/Enabled/Disabled chips, list/grid view, module row cards with chevron + switch.
 */
public class ClickGui extends Screen {
    // ---- palette ----
    private static final int PANEL = 0xF20B0912;
    private static final int SIDEBAR = 0xF2080710;
    private static final int CARD = 0xE0130F1B;
    private static final int CARD_HOVER = 0xE01A1524;
    private static final int FIELD = 0xE0120E1A;
    private static final int TEXT = 0xFFEDE8F5;
    private static final int SUB = 0xFF8C8499;
    private static final int DIM = 0xFF5E5768;
    private static final int[] SWATCHES = {0x9B6BFF, 0xD77BFF, 0xFF55FF, 0xFF6BD0, 0xFF3B3B, 0xFFA024,
            0xFFE83B, 0x4CFF6A, 0x3BE8FF, 0x3B8BFF, 0xAAAAAA, 0xFFFFFF};

    private enum Filter { ALL, ENABLED, DISABLED }

    private static Feature.Category current = Feature.Category.VISUALS;
    private static Filter filter = Filter.ALL;
    private static final Set<String> EXPANDED = new HashSet<>();

    /** Block picker page (opened from Block ESP > Choose blocks). */
    private static boolean picker;
    private static boolean resetView;
    private static final Map<Block, ItemStack> ICONS = new HashMap<>();
    private Block hoveredBlock;

    public static void openPicker() {
        picker = true;
        resetView = true;
    }

    private final List<Feature> features = Features.build();
    private TextFieldWidget search;
    private double scroll, scrollTarget;
    private int maxScroll;
    private long lastFrame;
    private KeyBinding listening;

    // layout
    private int px, py, pw, ph, cx, cw;
    private static final int SIDE_W = 128;
    private static final int SEARCH_W = 124;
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
        pw = Math.min(width - 20, 540);
        ph = Math.min(height - 20, 330);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        cx = px + SIDE_W + 14;
        cw = pw - SIDE_W - 28;
        String old = search != null ? search.getText() : "";
        search = new TextFieldWidget(textRenderer, cx + cw - SEARCH_W + 18, py + 17, SEARCH_W - 24, 12, Text.literal("Search"));
        search.setDrawsBackground(false);
        search.setMaxLength(40);
        search.setPlaceholder(Text.literal("§8Search modules"));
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
        Config cfg = Config.INSTANCE;
        int acc = cfg.accentColor;

        if (resetView) {
            resetView = false;
            scroll = scrollTarget = 0;
            search.setText("");
        }
        hoveredBlock = null;
        if (cfg.guiDim) ctx.fill(0, 0, width, height, 0x66000000);

        // ---- panel + purple glow ----
        Render2D.roundRect(ctx, px - 1, py - 1, pw + 2, ph + 2, 9, Render2D.withAlpha(acc, 0x40));
        Render2D.roundRect(ctx, px, py, pw, ph, 8, PANEL);
        ctx.fillGradient(px + SIDE_W + 1, py + 8, px + pw - 8, py + ph * 2 / 3, Render2D.withAlpha(acc, 0x26), 0x00000000);
        ctx.fillGradient(px + SIDE_W + 1, py + ph * 2 / 3, px + pw - 8, py + ph - 8, 0x00000000, Render2D.withAlpha(acc, 0x10));

        clipTop = 0;
        clipBottom = height;
        drawSidebar(ctx, mx, my, acc);

        // ---- header ----
        String q = search.getText().trim().toLowerCase();
        boolean searching = !q.isEmpty();
        String italic = picker ? "Block" : searching ? "Search" : current.italic;
        String bold = picker ? "Picker" : searching ? "Results" : current.bold;
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(cx, py + 11);
        ctx.getMatrices().scale(1.45f, 1.45f);
        ctx.drawTextWithShadow(textRenderer, "§o§l" + italic + "§r §l" + bold, 0, 0, TEXT);
        ctx.getMatrices().popMatrix();

        List<Feature> shown = new ArrayList<>();
        for (Feature f : features) {
            if (searching ? !f.matches(q) : f.category != current) continue;
            if (filter == Filter.ENABLED && !(f.hasSwitch() && f.isOn.getAsBoolean())) continue;
            if (filter == Filter.DISABLED && !(f.hasSwitch() && !f.isOn.getAsBoolean())) continue;
            shown.add(f);
        }
        String sub;
        if (picker) {
            sub = cfg.blockSelection.size() + " selected · " + BlockEsp.foundCount() + " found nearby";
        } else if (!searching && current == Feature.Category.FINDS) {
            sub = SusChunks.getAreas().size() + " areas · " + SusChunks.scannedCount() + " chunks scanned";
        } else {
            long total = features.stream().filter(f -> searching ? f.matches(q) : f.category == current).count();
            long on = features.stream().filter(f -> (searching ? f.matches(q) : f.category == current)
                    && f.hasSwitch() && f.isOn.getAsBoolean()).count();
            boolean mods = searching || current.modules;
            sub = total + (mods ? " modules · " + on + " enabled" : (total == 1 ? " group" : " groups"));
        }
        small(ctx, sub, cx, py + 27, SUB);

        // search box (text field widget sits on top of this)
        int sx = cx + cw - SEARCH_W;
        Render2D.roundRect(ctx, sx, py + 12, SEARCH_W, 19, 5, FIELD);
        Render2D.roundRectOutline(ctx, sx, py + 12, SEARCH_W, 19, 5,
                search.isFocused() ? Render2D.withAlpha(acc, 0xC0) : 0x26FFFFFF);
        ctx.drawTextWithShadow(textRenderer, "⌕", sx + 7, py + 17, SUB);

        // ---- chips row ----
        int rowY = py + 40;
        boolean moduleView = !picker && (searching || current != Feature.Category.FINDS);
        if (picker) {
            int bx = pill(ctx, "‹ Back", cx, rowY - 1, mx, my, acc, () -> { picker = false; resetView = true; }) + 5;
            bx = pill(ctx, "Clear all", bx, rowY - 1, mx, my, acc, () -> { cfg.blockSelection.clear(); BlockEsp.markDirty(); }) + 5;
            pill(ctx, "Defaults", bx, rowY - 1, mx, my, acc, () -> { cfg.blockSelection = BlockEsp.defaultSelection(); BlockEsp.markDirty(); });
        } else if (moduleView) {
            int chipX = cx;
            for (Filter fl : Filter.values()) {
                String label = fl == Filter.ALL ? "All" : fl == Filter.ENABLED ? "Enabled" : "Disabled";
                chipX = chip(ctx, label, chipX, rowY, filter == fl, mx, my, acc, () -> {
                    filter = fl;
                    scrollTarget = 0;
                }) + 5;
            }
            // view switch: list / grid
            int vx = cx + cw - 36;
            viewButton(ctx, "☰", vx, rowY, !cfg.guiGrid, acc, () -> cfg.guiGrid = false);
            viewButton(ctx, "▦", vx + 19, rowY, cfg.guiGrid, acc, () -> cfg.guiGrid = true);
        }

        // ---- list ----
        int listTop = (moduleView || picker) ? py + 60 : py + 42, listBottom = py + ph - 8;
        clipTop = listTop;
        clipBottom = listBottom;
        ctx.enableScissor(px + SIDE_W + 1, listTop, px + pw - 1, listBottom);
        int y = listTop - (int) Math.round(scroll);
        if (picker) {
            y = drawPicker(ctx, cx, y, cw, mx, my, acc, q);
        } else if (!moduleView) {
            y = drawFinds(ctx, cx, y, cw, mx, my, acc);
        } else if (shown.isEmpty()) {
            Render2D.roundRect(ctx, cx, y, cw, 34, 6, CARD);
            ctx.drawTextWithShadow(textRenderer, "Nothing here", cx + 12, y + 8, TEXT);
            small(ctx, filter != Filter.ALL ? "Try the \"All\" filter" : "Try another search", cx + 12, y + 20, SUB);
            y += 40;
        } else {
            y = drawCards(ctx, shown, y, mx, my, acc, dt);
        }
        ctx.disableScissor();
        if (hoveredBlock != null) ctx.drawTooltip(textRenderer, hoveredBlock.getName(), mx, my);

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

    private int chip(DrawContext ctx, String label, int x, int y, boolean sel, int mx, int my, int acc, Runnable run) {
        int w = (int) (textRenderer.getWidth(label) * 0.75f) + 16;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + 14;
        Render2D.roundRect(ctx, x, y, w, 14, 4, sel ? Render2D.withAlpha(acc, 0x38) : hover ? 0x18FFFFFF : 0x0CFFFFFF);
        Render2D.roundRectOutline(ctx, x, y, w, 14, 4, sel ? Render2D.withAlpha(acc, 0xB0) : 0x1AFFFFFF);
        small(ctx, label, x + 8, y + 5, sel ? TEXT : 0xFFB8B0C6);
        hit(x, y, w, 14, run);
        return x + w;
    }

    private void viewButton(DrawContext ctx, String icon, int x, int y, boolean sel, int acc, Runnable run) {
        Render2D.roundRect(ctx, x, y, 17, 14, 4, sel ? Render2D.withAlpha(acc, 0x45) : 0x0CFFFFFF);
        if (sel) Render2D.roundRectOutline(ctx, x, y, 17, 14, 4, Render2D.withAlpha(acc, 0xB0));
        ctx.drawTextWithShadow(textRenderer, icon, x + 5, y + 3, sel ? TEXT : SUB);
        hit(x, y, 17, 14, run);
    }

    // ------------------------------------------------------------------ sidebar

    private void drawSidebar(DrawContext ctx, int mx, int my, int acc) {
        Render2D.roundRect(ctx, px, py, SIDE_W, ph, 8, SIDEBAR);
        ctx.fill(px + SIDE_W - 8, py, px + SIDE_W, py + ph, SIDEBAR);
        ctx.fill(px + SIDE_W, py, px + SIDE_W + 1, py + ph, 0x16FFFFFF);
        ctx.fillGradient(px + 1, py + ph / 2, px + SIDE_W, py + ph - 8, 0x00000000, Render2D.withAlpha(acc, 0x14));

        // logo
        Render2D.gem(ctx, px + 15, py + 15, 11, acc);
        ctx.drawTextWithShadow(textRenderer, "§lAmethyst §o§lClient", px + 26, py + 9, TEXT);
        small(ctx, "BETA RELEASE 2.0.0", px + 26, py + 20, DIM);

        boolean searching = !search.getText().trim().isEmpty();
        int y = py + 40;
        small(ctx, "MODULES", px + 14, y, DIM);
        y += 10;
        for (Feature.Category cat : Feature.Category.values()) {
            if (!cat.modules) continue;
            y = sidebarEntry(ctx, cat, y, mx, my, acc, searching);
        }
        ctx.fill(px + 14, y + 4, px + SIDE_W - 14, y + 5, 0x14FFFFFF);
        y += 13;
        small(ctx, "GENERAL", px + 14, y, DIM);
        y += 10;
        for (Feature.Category cat : Feature.Category.values()) {
            if (cat.modules) continue;
            y = sidebarEntry(ctx, cat, y, mx, my, acc, searching);
        }

        // footer: connection
        int fy = py + ph - 16;
        ServerInfo server = client != null ? client.getCurrentServerEntry() : null;
        String where = server != null ? server.address : "Singleplayer";
        if (where.length() > 20) where = where.substring(0, 19) + "…";
        Render2D.circle(ctx, px + 16, fy + 3, 2, 0xFF3BDB6A);
        small(ctx, where, px + 22, fy + 1, SUB);
    }

    private int sidebarEntry(DrawContext ctx, Feature.Category cat, int y, int mx, int my, int acc, boolean searching) {
        boolean sel = !searching && cat == current;
        int x = px + 8, w = SIDE_W - 16, h = 20;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        if (sel) {
            Render2D.roundRect(ctx, x, y, w, h, 5, Render2D.withAlpha(acc, 0x30));
            Render2D.roundRectOutline(ctx, x, y, w, h, 5, Render2D.withAlpha(acc, 0xC0));
        } else if (hover) {
            Render2D.roundRect(ctx, x, y, w, h, 5, 0x10FFFFFF);
        }
        ctx.drawTextWithShadow(textRenderer, cat.icon, x + 7, y + 6, sel ? TEXT : SUB);
        ctx.drawTextWithShadow(textRenderer, cat.title(), x + 21, y + 6, sel ? TEXT : 0xFFC4BCD2);

        String count = null;
        if (cat.modules) count = String.valueOf(features.stream().filter(f -> f.category == cat).count());
        else if (cat == Feature.Category.FINDS && !SusChunks.getAreas().isEmpty()) count = String.valueOf(SusChunks.getAreas().size());
        if (count != null) {
            small(ctx, count, x + w - 7 - (int) (textRenderer.getWidth(count) * 0.75f), y + 7, sel ? SUB : DIM);
        }
        hit(x, y, w, h, () -> {
            picker = false;
            current = cat;
            scrollTarget = scroll = 0;
            search.setText("");
        });
        return y + h + 2;
    }

    // ------------------------------------------------------------------ module cards

    private boolean isExpanded(Feature f) {
        return !f.hasSwitch() || EXPANDED.contains(f.name);
    }

    /** Lays cards out as a list, or a 2-column grid where opened cards take a full row. */
    private int drawCards(DrawContext ctx, List<Feature> shown, int y, int mx, int my, int acc, float dt) {
        if (!Config.INSTANCE.guiGrid) {
            for (Feature f : shown) y = drawFeature(ctx, f, cx, y, cw, mx, my, acc, dt, true) + 5;
            return y;
        }
        int colW = (cw - 6) / 2;
        int col = 0, rowH = 0;
        for (Feature f : shown) {
            if (isExpanded(f) && !f.settings.isEmpty()) {
                if (col == 1) { y += rowH + 5; col = 0; rowH = 0; }
                y = drawFeature(ctx, f, cx, y, cw, mx, my, acc, dt, true) + 5;
                continue;
            }
            int bottom = drawFeature(ctx, f, cx + col * (colW + 6), y, colW, mx, my, acc, dt, false);
            rowH = Math.max(rowH, bottom - y);
            if (col == 1) { y += rowH + 5; col = 0; rowH = 0; } else col = 1;
        }
        if (col == 1) y += rowH + 5;
        return y;
    }

    private int drawFeature(DrawContext ctx, Feature f, int x, int y, int w, int mx, int my, int acc, float dt, boolean wide) {
        boolean exp = isExpanded(f) && !f.settings.isEmpty();
        int head = 34;
        int body = 0;
        if (exp) {
            for (Setting s : f.settings) body += s.height();
            body += 8;
        }
        int total = head + body;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + head && my >= clipTop && my < clipBottom;
        boolean on = f.hasSwitch() && f.isOn.getAsBoolean();
        f.anim += ((on ? 1f : 0f) - f.anim) * Math.min(1f, dt * 14f);

        Render2D.roundRect(ctx, x, y, w, total, 6, hover ? CARD_HOVER : CARD);
        Render2D.roundRectOutline(ctx, x, y, w, total, 6, on ? Render2D.withAlpha(acc, 0x70) : 0x16FFFFFF);
        if (on) ctx.fillGradient(x + 1, y + 1, x + w / 2, y + head - 1, Render2D.withAlpha(acc, 0x18), 0x00000000);
        hit(x, y, w, head, () -> {
            if (!f.hasSwitch()) return;
            if (f.settings.isEmpty()) f.toggle.run();
            else if (!EXPANDED.remove(f.name)) EXPANDED.add(f.name);
        });

        // right side: switch, chevron, key chip
        int right = x + w - 12;
        if (f.hasSwitch()) {
            right -= 22;
            Render2D.toggle(ctx, right, y + 11, f.anim, acc);
            hit(right - 3, y + 7, 28, 20, f.toggle);
            right -= 8;
        }
        if (!f.settings.isEmpty() && f.hasSwitch()) {
            ctx.drawTextWithShadow(textRenderer, exp ? "▾" : "›", right - 5, y + 13, exp ? 0xFF000000 | acc : TEXT);
            right -= 14;
        }
        if (f.key != null && wide) {
            right = keyChip(ctx, f.key, right, y + 11, mx, my, acc);
        }

        // name + description (trimmed so they never run under the controls)
        int textMax = right - (x + 12) - 4;
        ctx.drawTextWithShadow(textRenderer, trim("§l" + f.name, textMax), x + 12, y + 8, TEXT);
        small(ctx, trim(f.description, (int) (textMax / 0.75f)), x + 12, y + 21, SUB);


        if (exp) {
            int sy = y + head;
            ctx.fill(x + 12, sy - 2, x + w - 12, sy - 1, 0x12FFFFFF);
            for (Setting s : f.settings) {
                drawSetting(ctx, s, x + 14, sy + 2, w - 28, mx, my, acc);
                sy += s.height();
            }
        }
        return y + total;
    }

    private String trim(String s, int maxWidth) {
        if (textRenderer.getWidth(s) <= maxWidth) return s;
        while (s.length() > 1 && textRenderer.getWidth(s + "…") > maxWidth) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    /** Draws a keybind chip ending at {@code right}; returns the new right edge. */
    private int keyChip(DrawContext ctx, KeyBinding kb, int right, int y, int mx, int my, int acc) {
        boolean wait = listening == kb;
        String label = wait ? "press a key" : kb.isUnbound() ? "none" : kb.getBoundKeyLocalizedText().getString();
        int w = (int) (textRenderer.getWidth(label) * 0.75f) + 10;
        int x = right - w;
        boolean hover = mx >= x && mx < right && my >= y && my < y + 13;
        Render2D.roundRect(ctx, x, y, w, 13, 4, wait ? Render2D.withAlpha(acc, 0x70) : hover ? 0xFF2A2436 : 0xFF1E1929);
        small(ctx, label, x + 5, y + 4, wait ? TEXT : 0xFFC9C0D8);
        hit(x, y, w, 13, () -> listening = wait ? null : kb);
        return x - 6;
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
            case Cycle cy -> {
                ctx.drawTextWithShadow(textRenderer, cy.label(), x, y + 4, 0xFFCFC8DA);
                String val = cy.options()[Math.floorMod(cy.get().getAsInt(), cy.options().length)];
                int bw = textRenderer.getWidth(val) + 22;
                int bx = x + w - bw;
                boolean hover = mx >= bx && mx < bx + bw && my >= y + 1 && my < y + 16 && my >= clipTop && my < clipBottom;
                Render2D.roundRect(ctx, bx, y + 1, bw, 15, 4, hover ? Render2D.withAlpha(acc, 0x60) : 0xFF221C2D);
                ctx.drawTextWithShadow(textRenderer, "‹ " + val + " ›", bx + 4, y + 5, TEXT);
                hit(bx, y + 1, bw, 15, () -> cy.set().accept((cy.get().getAsInt() + 1) % cy.options().length));
            }
        }
    }

    private static int nextSwatch(int rgb) {
        int cur = rgb & 0xFFFFFF;
        for (int i = 0; i < SWATCHES.length; i++) if (SWATCHES[i] == cur) return SWATCHES[(i + 1) % SWATCHES.length];
        return SWATCHES[0];
    }

    // ------------------------------------------------------------------ block picker

    private ItemStack icon(Block b) {
        return ICONS.computeIfAbsent(b, k -> new ItemStack(k.asItem()));
    }

    private void drawBlockIcon(DrawContext ctx, Block b, int x, int y, int acc) {
        ItemStack st = icon(b);
        if (!st.isEmpty()) {
            ctx.drawItem(st, x, y);
        } else {
            // blocks without an item (portals, fire, water...): letter tile
            Render2D.roundRect(ctx, x + 1, y + 1, 14, 14, 3, Render2D.withAlpha(acc, 0x60));
            String l = b.getName().getString().substring(0, 1).toUpperCase();
            ctx.drawTextWithShadow(textRenderer, l, x + 8 - textRenderer.getWidth(l) / 2, y + 4, TEXT);
        }
    }

    private int drawPicker(DrawContext ctx, int x, int y, int w, int mx, int my, int acc, String q) {
        Config cfg = Config.INSTANCE;

        // ---- selected blocks ----
        small(ctx, "SELECTED  §8(" + cfg.blockSelection.size() + ")", x, y + 2, DIM);
        y += 12;
        if (cfg.blockSelection.isEmpty()) {
            small(ctx, "Nothing selected yet: click blocks below to add them.", x, y + 2, SUB);
            y += 14;
        }
        for (String id : new ArrayList<>(cfg.blockSelection.keySet())) {
            Config.BlockSel sel = cfg.blockSelection.get(id);
            Block b = BlockEsp.block(id);
            if (y + 22 >= clipTop && y <= clipBottom) {
                Render2D.roundRect(ctx, x, y, w, 21, 5, CARD);
                drawBlockIcon(ctx, b, x + 3, y + 2, acc);
                ctx.drawTextWithShadow(textRenderer, trim(b.getName().getString(), w - 190), x + 24, y + 7, TEXT);

                int r = x + w - 6;
                r = pillRight(ctx, "✕", r, y + 3, mx, my, acc, () -> { cfg.blockSelection.remove(id); BlockEsp.markDirty(); }) - 8;
                r -= 22;
                Render2D.toggle(ctx, r, y + 5, sel.tracer ? 1f : 0f, acc);
                hit(r - 2, y + 2, 26, 17, () -> sel.tracer = !sel.tracer);
                small(ctx, "Tracer", r - 28, y + 8, SUB);
                r -= 44;
                int sw = r - 12;
                Render2D.roundRect(ctx, sw - 1, y + 4, 14, 14, 4, 0xFFFFFFFF);
                Render2D.roundRect(ctx, sw, y + 5, 12, 12, 3, 0xFF000000 | sel.color);
                hit(sw, y + 5, 12, 12, () -> sel.color = nextSwatch(sel.color));
                small(ctx, "Color", sw - 24, y + 8, SUB);
            }
            y += 23;
        }

        // ---- all blocks grid ----
        List<Block> list = new ArrayList<>();
        for (Block b : BlockEsp.allBlocks()) {
            if (q.isEmpty() || b.getName().getString().toLowerCase().contains(q) || BlockEsp.id(b).contains(q)) list.add(b);
        }
        y += 6;
        small(ctx, "ALL BLOCKS  §8(" + list.size() + (q.isEmpty() ? "" : " matching") + ")   §7click to add / remove", x, y + 2, DIM);
        y += 12;
        int cell = 20, gap = 2;
        int cols = Math.max(1, (w + gap) / (cell + gap));
        for (int i = 0; i < list.size(); i++) {
            int cxp = x + (i % cols) * (cell + gap);
            int cyp = y + (i / cols) * (cell + gap);
            if (cyp + cell < clipTop || cyp > clipBottom) continue;
            Block b = list.get(i);
            boolean sel = BlockEsp.isSelected(b);
            boolean hover = mx >= cxp && mx < cxp + cell && my >= cyp && my < cyp + cell && my >= clipTop && my < clipBottom;
            Render2D.roundRect(ctx, cxp, cyp, cell, cell, 4, sel ? Render2D.withAlpha(acc, 0x55) : hover ? 0xFF241E30 : CARD);
            if (sel) Render2D.roundRectOutline(ctx, cxp, cyp, cell, cell, 4, 0xFF000000 | acc);
            drawBlockIcon(ctx, b, cxp + 2, cyp + 2, acc);
            if (hover) hoveredBlock = b;
            hit(cxp, cyp, cell, cell, () -> BlockEsp.toggle(b));
        }
        int rows = (list.size() + cols - 1) / cols;
        return y + rows * (cell + gap) + 4;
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
            String depth = a.underground() ? "   §8·   §e↓ underground, dig to Y " + a.avgY : "";
            small(ctx, "X " + bxw + "   Y " + a.avgY + "   Z " + bzw + "   §8·   §7" + dist + "m away" + depth, tx, y + 18, 0xFFC9C0D8);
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
