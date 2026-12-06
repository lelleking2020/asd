package com.amethyst.gui;

import com.amethyst.AmethystClient;
import com.amethyst.Config;
import com.amethyst.gui.Feature.*;
import com.amethyst.module.BlockEsp;
import com.amethyst.module.Freecam;
import com.amethyst.module.SusChunks;
import com.amethyst.module.SusFlag;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;

/** Everything that shows up in the click GUI. */
public final class Features {
    private Features() {}

    /** Set when sus flags change, so the GUI can trigger a rescan on close. */
    public static boolean flagsDirty;

    public static List<Feature> build() {
        Config c = Config.INSTANCE;
        List<Feature> list = new ArrayList<>();

        // ================= VISUALS =================
        list.add(new Feature("Entity ESP", "Outlines entities through walls", Feature.Category.VISUALS,
                () -> c.espEnabled, () -> c.espEnabled = !c.espEnabled, AmethystClient.ESP)
                .add(new Bool("Players", () -> c.espPlayers, v -> c.espPlayers = v))
                .add(new Bool("Hostiles", () -> c.espHostiles, v -> c.espHostiles = v))
                .add(new Bool("Passives", () -> c.espPassives, v -> c.espPassives = v))
                .add(new Bool("Items", () -> c.espItems, v -> c.espItems = v))
                .add(new Bool("Other (boats, carts)", () -> c.espOther, v -> c.espOther = v))
                .add(new Bool("Tracers", () -> c.espTracers, v -> c.espTracers = v))
                .add(new Bool("Name + distance", () -> c.espLabels, v -> c.espLabels = v))
                .add(new Slider("Range", 16, 1024, () -> c.espMaxDistance, v -> c.espMaxDistance = v, "m"))
                .add(new Color("Players color", () -> c.colorPlayers, v -> c.colorPlayers = v))
                .add(new Color("Hostiles color", () -> c.colorHostiles, v -> c.colorHostiles = v))
                .add(new Color("Passives color", () -> c.colorPassives, v -> c.colorPassives = v))
                .add(new Color("Items color", () -> c.colorItems, v -> c.colorItems = v))
                .add(new Color("Other color", () -> c.colorOther, v -> c.colorOther = v))
                .add(new Key("Toggle tracers", AmethystClient.TRACERS)));

        Feature blocks = new Feature("Block ESP", "Boxes on storage and valuables", Feature.Category.VISUALS,
                () -> c.blockEspEnabled, () -> c.blockEspEnabled = !c.blockEspEnabled, AmethystClient.BLOCK_ESP)
                .add(new Bool("Tracers", () -> c.blockTracers, v -> c.blockTracers = v))
                .add(new Slider("Range", 16, 256, () -> c.blockEspRange, v -> c.blockEspRange = v, "m"))
                .add(new Slider("Max blocks", 10, 1000, () -> c.blockEspMax, v -> c.blockEspMax = v, ""));
        for (BlockEsp.Target t : BlockEsp.Target.values()) blocks.add(new BlockRow(t));
        blocks.add(new Action("Reset block list", () -> {
            for (BlockEsp.Target t : BlockEsp.Target.values()) {
                t.cfg().esp = t.defaultEsp;
                t.cfg().tracer = t.defaultTracer;
                t.cfg().color = t.defaultColor;
            }
        }));
        list.add(blocks);

        // ================= WORLD =================
        list.add(new Feature("Sus Chunks", "Finds bases and shows how likely they are", Feature.Category.WORLD,
                () -> c.susEnabled, () -> c.susEnabled = !c.susEnabled, AmethystClient.SUS)
                .add(new Bool("Red squares in world", () -> c.susWorldSquares, v -> c.susWorldSquares = v))
                .add(new Bool("Beams", () -> c.susBeams, v -> c.susBeams = v))
                .add(new Bool("Show reasons", () -> c.susShowReasons, v -> c.susShowReasons = v))
                .add(new Bool("Merge nearby chunks into areas", () -> c.susMergeAreas, v -> c.susMergeAreas = v))
                .add(new Slider("Min chance", 5, 99, () -> c.susThresholdPercent, v -> c.susThresholdPercent = v, "%"))
                .add(new Slider("Sensitivity", 5, 100, () -> c.susSensitivity, v -> c.susSensitivity = v, ""))
                .add(new Slider("Structure filter keeps", 0, 100, () -> c.susStructureDampen, v -> c.susStructureDampen = v, "%"))
                .add(new Slider("Scan speed", 1, 16, () -> c.susChunksPerTick, v -> c.susChunksPerTick = v, " ch/t"))
                .add(new Slider("Rescan every", 5, 300, () -> c.susRescanSeconds, v -> c.susRescanSeconds = v, "s"))
                .add(new Slider("Max shown", 5, 200, () -> c.susMaxShown, v -> c.susMaxShown = v, ""))
                .add(new Slider("Show range", 64, 4096, () -> c.susMaxDistance, v -> c.susMaxDistance = v, "m"))
                .add(new Bool("Remember unloaded chunks", () -> c.susRememberUnloaded, v -> c.susRememberUnloaded = v))
                .add(new Bool("Notify in chat + sound", () -> c.susNotify, v -> c.susNotify = v))
                .add(new Slider("Notify at", 30, 99, () -> c.susNotifyPercent, v -> c.susNotifyPercent = v, "%"))
                .add(new Bool("Log finds to file", () -> c.susLogFinds, v -> c.susLogFinds = v))
                .add(new Bool("Tracer to tracked area", () -> c.susTrackTracer, v -> c.susTrackTracer = v))
                .add(new Action("Rescan now", SusChunks::clear))
                .add(new Key("Clear cache key", AmethystClient.CLEAR)));

        Feature flags = new Feature("Detection flags", "Choose what counts as a base, and how much", Feature.Category.WORLD,
                null, null, null);
        for (SusFlag f : SusFlag.values()) flags.add(new Flag(f));
        flags.add(new Action("Reset flags to default", () -> {
            for (SusFlag f : SusFlag.values()) {
                f.cfg().enabled = f.defaultOn;
                f.cfg().weight = 100;
            }
            flagsDirty = true;
        }));
        list.add(flags);

        // ================= CAMERA =================
        list.add(new Feature("Freecam", "Fly the camera anywhere, client-side", Feature.Category.CAMERA,
                Freecam::isActive, () -> {
                    if (MinecraftClient.getInstance().player != null) Freecam.toggle();
                }, AmethystClient.FREECAM)
                .add(new Bool("Walk player while flying", () -> c.freecamControlPlayer, v -> Freecam.switchControl()))
                .add(new Bool("Camera follows player", () -> c.freecamCameraFollow, v -> c.freecamCameraFollow = v))
                .add(new Bool("Mouse turns player", () -> c.freecamPlayerLook, v -> c.freecamPlayerLook = v))
                .add(new Slider("Speed", 1, 100, () -> Math.round(c.freecamSpeed * 10), v -> c.freecamSpeed = v / 10f, "", 10))
                .add(new Slider("Sprint boost", 10, 100, () -> Math.round(c.freecamSprintMultiplier * 10), v -> c.freecamSprintMultiplier = v / 10f, "x", 10))
                .add(new Key("Switch camera / player", AmethystClient.FREECAM_SWITCH))
                .add(new Key("Speed +", AmethystClient.FREECAM_FASTER))
                .add(new Key("Speed -", AmethystClient.FREECAM_SLOWER)));

        // ================= HUD =================
        list.add(new Feature("Watermark", "Amethyst logo, FPS and server", Feature.Category.HUD,
                () -> c.hudWatermark, () -> c.hudWatermark = !c.hudWatermark, null));
        list.add(new Feature("Module list", "Shows what's turned on", Feature.Category.HUD,
                () -> c.hudModuleList, () -> c.hudModuleList = !c.hudModuleList, null));
        list.add(new Feature("Radar", "Mini map of sus chunks around you", Feature.Category.HUD,
                () -> c.radarEnabled, () -> c.radarEnabled = !c.radarEnabled, AmethystClient.RADAR)
                .add(new Slider("Size", 60, 220, () -> c.radarSize, v -> c.radarSize = v, "px"))
                .add(new Slider("Range", 4, 48, () -> c.radarRangeChunks, v -> c.radarRangeChunks = v, " chunks")));

        // ================= SETTINGS =================
        list.add(new Feature("Accent color", "Used for highlights, switches and the logo", Feature.Category.THEME, null, null, null)
                .add(new Color("Accent", () -> c.accentColor, v -> c.accentColor = v)));
        list.add(new Feature("Layout", "How the module list looks", Feature.Category.THEME, null, null, null)
                .add(new Bool("Grid view", () -> c.guiGrid, v -> c.guiGrid = v))
                .add(new Bool("Dim game behind menu", () -> c.guiDim, v -> c.guiDim = v)));
        list.add(new Feature("Modules", "Click a key, then press the new one (Esc = unbind)", Feature.Category.KEYBINDS,
                null, null, null)
                .add(new Key("Open this menu", AmethystClient.MENU))
                .add(new Key("Entity ESP", AmethystClient.ESP))
                .add(new Key("Entity tracers", AmethystClient.TRACERS))
                .add(new Key("Block ESP", AmethystClient.BLOCK_ESP))
                .add(new Key("Sus Chunks", AmethystClient.SUS))
                .add(new Key("Radar", AmethystClient.RADAR)));
        list.add(new Feature("Freecam", "Flying, switching and speed", Feature.Category.KEYBINDS, null, null, null)
                .add(new Key("Toggle freecam", AmethystClient.FREECAM))
                .add(new Key("Switch camera / player", AmethystClient.FREECAM_SWITCH))
                .add(new Key("Speed +", AmethystClient.FREECAM_FASTER))
                .add(new Key("Speed -", AmethystClient.FREECAM_SLOWER)));
        list.add(new Feature("Sus Chunks", "Cache", Feature.Category.KEYBINDS, null, null, null)
                .add(new Key("Clear sus chunk cache", AmethystClient.CLEAR)));
        list.add(new Feature("Files", "Config, finds log, vanilla controls", Feature.Category.SETTINGS, null, null, null)
                .add(new Action("Open Amethyst folder", () -> Util.getOperatingSystem().open(Config.DIR.toUri())))
                .add(new Action("Vanilla key binds", () -> {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    mc.setScreen(new KeybindsScreen(mc.currentScreen, mc.options));
                })));
        return list;
    }
}
