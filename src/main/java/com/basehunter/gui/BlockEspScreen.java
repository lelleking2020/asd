package com.basehunter.gui;

import com.basehunter.Config;
import com.basehunter.module.BlockEsp;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Per block type: box on/off, tracer on/off, colour. */
public class BlockEspScreen extends Screen {
    private final Screen parent;

    public BlockEspScreen(Screen parent) {
        super(Text.literal("Block ESP"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int nameW = 0, boxW = 90, tracerW = 90, colorW = 100, gap = 4;
        int total = boxW + tracerW + colorW + gap * 2;
        int left = (width - total) / 2 + 40;
        int top = 34;

        BlockEsp.Target[] targets = BlockEsp.Target.values();
        for (int i = 0; i < targets.length; i++) {
            Config.BlockTarget c = targets[i].cfg();
            int y = top + i * 21;
            int x = left + nameW;
            addDrawableChild(Widgets.toggle(x, y, boxW, "Box", () -> c.esp, v -> c.esp = v));
            addDrawableChild(Widgets.toggle(x + boxW + gap, y, tracerW, "Tracer", () -> c.tracer, v -> c.tracer = v));
            addDrawableChild(Widgets.color(x + boxW + tracerW + gap * 2, y, colorW, "", () -> c.color, v -> c.color = v));
        }

        addDrawableChild(ButtonWidget.builder(Text.literal("Reset to defaults"), b -> {
            for (BlockEsp.Target t : targets) {
                t.cfg().esp = t.defaultEsp;
                t.cfg().tracer = t.defaultTracer;
                t.cfg().color = t.defaultColor;
            }
            clearAndInit();
        }).dimensions(width / 2 - 154, height - 24, 150, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(width / 2 + 4, height - 24, 150, 20).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, "§c§lBlock ESP & tracers", width / 2, 8, 0xFFFFFFFF);
        ctx.drawCenteredTextWithShadow(textRenderer, "§7Tracers also need 'Block tracers' ON in the main menu", width / 2, 20, 0xFFFFFFFF);

        int boxW = 90, tracerW = 90, colorW = 100, gap = 4;
        int left = (width - (boxW + tracerW + colorW + gap * 2)) / 2 + 40;
        BlockEsp.Target[] targets = BlockEsp.Target.values();
        for (int i = 0; i < targets.length; i++) {
            int y = 34 + i * 21 + 5;
            String name = targets[i].title;
            ctx.drawTextWithShadow(textRenderer, name, left - 8 - textRenderer.getWidth(name), y,
                    0xFF000000 | (targets[i].cfg().color & 0xFFFFFF));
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
