package com.basehunter.gui;

import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Small factories so every screen builds toggles, sliders and color pickers the same way. */
public final class Widgets {
    private Widgets() {}

    public static final int[] COLORS = {0xFF3B3B, 0xFFA024, 0xFFE83B, 0x4CFF6A, 0x3BE8FF, 0x3BC8FF, 0x3B5BFF,
            0x9B4DFF, 0xD77BFF, 0xFF55FF, 0xFF6BD0, 0xAAAAAA, 0x777777, 0xDDDDDD, 0xFFFFFF};
    public static final String[] COLOR_NAMES = {"Red", "Orange", "Yellow", "Green", "Aqua", "Cyan", "Blue",
            "Violet", "Purple", "Magenta", "Pink", "Gray", "Dark gray", "Light gray", "White"};

    public static ButtonWidget toggle(int x, int y, int w, String name, Supplier<Boolean> get, Consumer<Boolean> set) {
        return ButtonWidget.builder(toggleText(name, get.get()), b -> {
            set.accept(!get.get());
            b.setMessage(toggleText(name, get.get()));
        }).dimensions(x, y, w, 18).build();
    }

    public static Text toggleText(String name, boolean on) {
        return Text.literal(name + ": " + (on ? "§aON" : "§7OFF"));
    }

    public static ButtonWidget color(int x, int y, int w, String name, IntSupplier get, IntConsumer set) {
        return ButtonWidget.builder(colorText(name, get.getAsInt()), b -> {
            int idx = -1;
            for (int i = 0; i < COLORS.length; i++) if (COLORS[i] == (get.getAsInt() & 0xFFFFFF)) idx = i;
            set.accept(COLORS[(idx + 1) % COLORS.length]);
            b.setMessage(colorText(name, get.getAsInt()));
        }).dimensions(x, y, w, 18).build();
    }

    public static Text colorText(String name, int rgb) {
        String n = "Custom";
        for (int i = 0; i < COLORS.length; i++) if (COLORS[i] == (rgb & 0xFFFFFF)) n = COLOR_NAMES[i];
        return Text.literal(name.isEmpty() ? "" : name + ": ").append(Text.literal("■ " + n).withColor(rgb & 0xFFFFFF));
    }

    public static ClickableWidget slider(int x, int y, int w, String name, int min, int max,
                                         IntSupplier get, IntConsumer set, String unit) {
        return slider(x, y, w, name, min, max, get, set, unit, 1);
    }

    public static ClickableWidget slider(int x, int y, int w, String name, int min, int max,
                                         IntSupplier get, IntConsumer set, String unit, int divisor) {
        double start = (MathHelper.clamp(get.getAsInt(), min, max) - min) / (double) (max - min);
        return new SliderWidget(x, y, w, 18, Text.empty(), start) {
            { updateMessage(); }

            private int current() {
                return (int) Math.round(min + value * (max - min));
            }

            @Override
            protected void updateMessage() {
                int v = current();
                String shown = divisor == 1 ? String.valueOf(v) : String.format("%.1f", v / (float) divisor);
                setMessage(Text.literal((name.isEmpty() ? "" : name + ": ") + shown + unit));
            }

            @Override
            protected void applyValue() {
                set.accept(current());
            }
        };
    }
}
