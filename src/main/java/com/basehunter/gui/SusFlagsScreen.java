package com.basehunter.gui;

import com.basehunter.Config;
import com.basehunter.module.SusChunks;
import com.basehunter.module.SusFlag;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

/** Choose what the sus-chunk scanner flags, and how much each thing counts. */
public class SusFlagsScreen extends Screen {
    private final Screen parent;

    public SusFlagsScreen(Screen parent) {
        super(Text.literal("Sus chunk flags"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        SusFlag[] flags = SusFlag.values();
        int perCol = (flags.length + 1) / 2;
        int toggleW = 130, sliderW = 80, gap = 4, colGap = 12;
        int colW = toggleW + gap + sliderW;
        int left = (width - (colW * 2 + colGap)) / 2;
        int top = 34;

        for (int i = 0; i < flags.length; i++) {
            SusFlag f = flags[i];
            Config.Flag cfg = f.cfg();
            int x = left + (i / perCol) * (colW + colGap);
            int y = top + (i % perCol) * 21;

            ButtonWidget t = Widgets.toggle(x, y, toggleW, f.title, () -> cfg.enabled, v -> cfg.enabled = v);
            t.setTooltip(Tooltip.of(Text.literal(f.description)));
            addDrawableChild(t);

            ClickableWidget s = Widgets.slider(x + toggleW + gap, y, sliderW, "", 0, 300,
                    () -> cfg.weight, v -> cfg.weight = v, "%");
            s.setTooltip(Tooltip.of(Text.literal("How much " + f.title.toLowerCase() + " count (100% = default)")));
            addDrawableChild(s);
        }

        addDrawableChild(ButtonWidget.builder(Text.literal("Reset to defaults"), b -> {
            for (SusFlag f : flags) {
                f.cfg().enabled = f.defaultOn;
                f.cfg().weight = 100;
            }
            clearAndInit();
        }).dimensions(width / 2 - 154, height - 24, 150, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(width / 2 + 4, height - 24, 150, 20).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, "§c§lWhat counts as a base?", width / 2, 8, 0xFFFFFFFF);
        ctx.drawCenteredTextWithShadow(textRenderer, "§7Hover for details. Slider = how much it counts.", width / 2, 20, 0xFFFFFFFF);
    }

    @Override
    public void close() {
        Config.save();
        SusChunks.initWeights();
        SusChunks.clear(); // rescan with the new rules
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() { return false; }
}
