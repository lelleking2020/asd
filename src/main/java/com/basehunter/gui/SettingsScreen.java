package com.basehunter.gui;

import com.basehunter.Config;
import com.basehunter.module.SusChunks;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Main menu, three columns: Entity ESP | Sus chunks | Block ESP, freecam & more. */
public class SettingsScreen extends Screen {
    private final Screen parent;
    private int col, row, top, colW;

    public SettingsScreen(Screen parent) {
        super(Text.literal("Basehunter"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = Config.INSTANCE;
        colW = Math.min(150, (width - 40) / 3);
        top = 30;

        // ---- Entity ESP ----
        column(0);
        toggle("Entity ESP", () -> c.espEnabled, v -> c.espEnabled = v);
        toggle("Players", () -> c.espPlayers, v -> c.espPlayers = v);
        toggle("Hostiles", () -> c.espHostiles, v -> c.espHostiles = v);
        toggle("Passives", () -> c.espPassives, v -> c.espPassives = v);
        toggle("Items", () -> c.espItems, v -> c.espItems = v);
        toggle("Other (boats, carts)", () -> c.espOther, v -> c.espOther = v);
        toggle("Tracers", () -> c.espTracers, v -> c.espTracers = v);
        toggle("Name + distance", () -> c.espLabels, v -> c.espLabels = v);
        slider("Range", 16, 1024, () -> c.espMaxDistance, v -> c.espMaxDistance = v, "m");
        color("Players", () -> c.colorPlayers, v -> c.colorPlayers = v);
        color("Hostiles", () -> c.colorHostiles, v -> c.colorHostiles = v);
        color("Passives", () -> c.colorPassives, v -> c.colorPassives = v);
        color("Items", () -> c.colorItems, v -> c.colorItems = v);
        color("Other", () -> c.colorOther, v -> c.colorOther = v);

        // ---- Sus chunks ----
        column(1);
        toggle("Sus chunks", () -> c.susEnabled, v -> c.susEnabled = v);
        button("§eWhat to flag...", () -> client.setScreen(new SusFlagsScreen(this)));
        toggle("Red squares", () -> c.susWorldSquares, v -> c.susWorldSquares = v);
        toggle("Radar", () -> c.susRadar, v -> c.susRadar = v);
        toggle("Show reasons", () -> c.susShowReasons, v -> c.susShowReasons = v);
        toggle("Remember unloaded", () -> c.susRememberUnloaded, v -> c.susRememberUnloaded = v);
        slider("Min chance", 5, 99, () -> c.susThresholdPercent, v -> c.susThresholdPercent = v, "%");
        slider("Sensitivity", 5, 100, () -> c.susSensitivity, v -> c.susSensitivity = v, "");
        slider("Scan speed", 1, 16, () -> c.susChunksPerTick, v -> c.susChunksPerTick = v, " ch/t");
        slider("Rescan", 5, 300, () -> c.susRescanSeconds, v -> c.susRescanSeconds = v, "s");
        slider("Max shown", 5, 200, () -> c.susMaxShown, v -> c.susMaxShown = v, "");
        slider("Show range", 64, 2048, () -> c.susMaxDistance, v -> c.susMaxDistance = v, "m");
        slider("Radar size", 60, 220, () -> c.radarSize, v -> c.radarSize = v, "px");
        slider("Radar range", 4, 48, () -> c.radarRangeChunks, v -> c.radarRangeChunks = v, " ch");

        // ---- Block ESP / Freecam / misc ----
        column(2);
        toggle("Block ESP", () -> c.blockEspEnabled, v -> c.blockEspEnabled = v);
        button("§eBlocks & tracers...", () -> client.setScreen(new BlockEspScreen(this)));
        toggle("Block tracers", () -> c.blockTracers, v -> c.blockTracers = v);
        slider("Block range", 16, 256, () -> c.blockEspRange, v -> c.blockEspRange = v, "m");
        slider("Max blocks", 10, 1000, () -> c.blockEspMax, v -> c.blockEspMax = v, "");
        row++;
        slider("Freecam speed", 1, 100, () -> Math.round(c.freecamSpeed * 10), v -> c.freecamSpeed = v / 10f, "", 10);
        slider("Sprint boost", 10, 100, () -> Math.round(c.freecamSprintMultiplier * 10), v -> c.freecamSprintMultiplier = v / 10f, "x", 10);
        row++;
        toggle("Status text", () -> c.hudStatus, v -> c.hudStatus = v);
        button("Edit keybinds...", () -> client.setScreen(new KeybindsScreen(this, client.options)));
        button("§cClear sus cache", SusChunks::clear);

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(width / 2 - 75, height - 24, 150, 20).build());
    }

    // ------------------------------------------------------------ layout helpers

    private void column(int i) { col = i; row = 0; }

    private int x() {
        return (width - (colW * 3 + 20)) / 2 + col * (colW + 10);
    }

    private int nextY() { return top + 12 + (row++) * 20; }

    private void toggle(String name, Supplier<Boolean> get, Consumer<Boolean> set) {
        addDrawableChild(Widgets.toggle(x(), nextY(), colW, name, get, set));
    }

    private void color(String name, IntSupplier get, IntConsumer set) {
        addDrawableChild(Widgets.color(x(), nextY(), colW, name, get, set));
    }

    private void slider(String name, int min, int max, IntSupplier get, IntConsumer set, String unit) {
        addDrawableChild(Widgets.slider(x(), nextY(), colW, name, min, max, get, set, unit));
    }

    private void slider(String name, int min, int max, IntSupplier get, IntConsumer set, String unit, int div) {
        addDrawableChild(Widgets.slider(x(), nextY(), colW, name, min, max, get, set, unit, div));
    }

    private void button(String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x(), nextY(), colW, 18).build());
    }

    // ------------------------------------------------------------ screen

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, "§c§lBasehunter", width / 2, 8, 0xFFFFFFFF);
        String[] heads = {"Entity ESP", "Sus chunks", "Block ESP / Freecam"};
        for (int i = 0; i < 3; i++) {
            col = i;
            ctx.drawCenteredTextWithShadow(textRenderer, "§e" + heads[i], x() + colW / 2, top, 0xFFFFFFFF);
        }
    }

    @Override
    public void close() {
        Config.save();
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() { return false; }
}
