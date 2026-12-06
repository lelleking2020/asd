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
        // ---- MODULES section ----
        VISUALS("Visual", "Modules", "◉", true),
        WORLD("World", "Modules", "▦", true),
        CAMERA("Camera", "Modules", "✈", true),
        HUD("HUD", "Modules", "▣", true),
        // ---- GENERAL section ----
        FINDS("Base", "Finds", "⌖", false),
        THEME("Client", "Theme", "◐", false),
        KEYBINDS("Your", "Keybinds", "⌨", false),
        SETTINGS("Client", "Settings", "☰", false);

        public final String italic, bold, icon;
        public final boolean modules;

        Category(String italic, String bold, String icon, boolean modules) {
            this.italic = italic;
            this.bold = bold;
            this.icon = icon;
            this.modules = modules;
        }

        /** Sidebar label. */
        public String title() {
            return switch (this) {
                case VISUALS -> "Visual";
                case WORLD -> "World";
                case CAMERA -> "Camera";
                case HUD -> "HUD";
                case FINDS -> "Finds";
                case THEME -> "Theme";
                case KEYBINDS -> "Keybinds";
                case SETTINGS -> "Settings";
            };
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
