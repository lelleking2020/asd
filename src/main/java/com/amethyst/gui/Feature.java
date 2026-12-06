package com.amethyst.gui;

import com.amethyst.module.BlockEsp;
import com.amethyst.module.SusFlag;
import net.minecraft.client.option.KeyBinding;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** One card in the click GUI: a module (with on/off switch) or a settings group (no switch). */
public final class Feature {
    public enum Category {
        VISUALS("Visuals", "See more, react faster", "◉"),
        WORLD("World", "Base hunting tools", "▦"),
        CAMERA("Camera", "Freecam & view", "✈"),
        FINDS("Finds", "Areas you've found", "⌖"),
        HUD("HUD", "On-screen overlays", "▣"),
        SETTINGS("Settings", "Customize your client", "⚙");

        public final String title, subtitle, icon;

        Category(String title, String subtitle, String icon) {
            this.title = title;
            this.subtitle = subtitle;
            this.icon = icon;
        }
    }

    public final String name;
    public final String description;
    public final Category category;
    public final BooleanSupplier isOn;     // null = no switch
    public final Runnable toggle;          // null = no switch
    public final KeyBinding key;           // null = no keybind chip
    public final List<Setting> settings = new ArrayList<>();
    public float anim;                     // switch animation 0..1

    public Feature(String name, String description, Category category,
                   BooleanSupplier isOn, Runnable toggle, KeyBinding key) {
        this.name = name;
        this.description = description;
        this.category = category;
        this.isOn = isOn;
        this.toggle = toggle;
        this.key = key;
    }

    public boolean hasSwitch() { return isOn != null && toggle != null; }

    public Feature add(Setting s) {
        settings.add(s);
        return this;
    }

    public boolean matches(String q) {
        if (q.isEmpty()) return true;
        if (name.toLowerCase().contains(q) || description.toLowerCase().contains(q)) return true;
        for (Setting s : settings) if (s.label().toLowerCase().contains(q)) return true;
        return false;
    }

    // ------------------------------------------------------------------ settings

    public sealed interface Setting permits Bool, Slider, Color, Action, Key, Flag, BlockRow {
        String label();
        int height();
    }

    public record Bool(String label, BooleanSupplier get, Consumer<Boolean> set) implements Setting {
        public int height() { return 18; }
    }

    public record Slider(String label, int min, int max, IntSupplier get, IntConsumer set, String unit, int divisor)
            implements Setting {
        public Slider(String label, int min, int max, IntSupplier get, IntConsumer set, String unit) {
            this(label, min, max, get, set, unit, 1);
        }
        public int height() { return 22; }
        public String shown() {
            int v = get.getAsInt();
            return (divisor == 1 ? String.valueOf(v) : String.format("%.1f", v / (float) divisor)) + unit;
        }
    }

    public record Color(String label, IntSupplier get, IntConsumer set) implements Setting {
        public int height() { return 18; }
    }

    public record Action(String label, Runnable run) implements Setting {
        public int height() { return 20; }
    }

    public record Key(String label, KeyBinding binding) implements Setting {
        public int height() { return 18; }
    }

    public record Flag(SusFlag flag) implements Setting {
        public String label() { return flag.title + " " + flag.description; }
        public int height() { return 26; }
    }

    public record BlockRow(BlockEsp.Target target) implements Setting {
        public String label() { return target.title; }
        public int height() { return 18; }
    }
}
