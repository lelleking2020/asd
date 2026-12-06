package com.basehunter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

/** Every setting lives here and is saved to config/basehunter.json. */
public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("basehunter.json");
    public static Config INSTANCE = new Config();

    // ---------- ESP ----------
    public boolean espEnabled = false;
    public boolean espPlayers = true;
    public boolean espHostiles = true;
    public boolean espPassives = false;
    public boolean espItems = true;
    public boolean espOther = false;
    public boolean espTracers = true;
    public boolean espLabels = true;
    public int espMaxDistance = 256;
    public int colorPlayers = 0xFF3B3B;
    public int colorHostiles = 0xFFA024;
    public int colorPassives = 0x4CFF6A;
    public int colorItems = 0x3BC8FF;
    public int colorOther = 0xD77BFF;

    // ---------- Block ESP ----------
    public boolean blockEspEnabled = false;
    public boolean blockTracers = true;
    public int blockEspRange = 128;
    public int blockEspMax = 200;
    public LinkedHashMap<String, BlockTarget> blockTargets = new LinkedHashMap<>();

    public static class BlockTarget {
        public boolean esp;
        public boolean tracer;
        public int color;
        public BlockTarget() {}
        public BlockTarget(boolean esp, boolean tracer, int color) { this.esp = esp; this.tracer = tracer; this.color = color; }
    }

    // ---------- Sus chunks ----------
    public LinkedHashMap<String, Flag> susFlags = new LinkedHashMap<>();

    public static class Flag {
        public boolean enabled;
        public int weight; // percent of the base weight, 0-300
        public Flag() {}
        public Flag(boolean enabled, int weight) { this.enabled = enabled; this.weight = weight; }
    }

    public boolean susEnabled = false;
    public boolean susWorldSquares = true;
    public boolean susRadar = true;
    public boolean susShowReasons = true;
    public int susThresholdPercent = 40;   // only show chunks at/above this probability
    public int susSensitivity = 25;        // score needed for ~63% ("base-ness" curve)
    public int susChunksPerTick = 2;       // scan speed
    public int susRescanSeconds = 30;
    public int susMaxShown = 40;
    public int susMaxDistance = 512;       // blocks
    public boolean susRememberUnloaded = true;
    public int radarSize = 110;            // pixels
    public int radarRangeChunks = 16;

    // ---------- Freecam ----------
    public float freecamSpeed = 1.0f;      // blocks per tick
    public float freecamSprintMultiplier = 3.0f;

    // ---------- HUD ----------
    public boolean hudStatus = true;

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE)) {
                    Config c = GSON.fromJson(r, Config.class);
                    if (c != null) INSTANCE = c;
                }
            }
        } catch (Exception e) {
            BasehunterClient.LOGGER.warn("Could not read config, using defaults", e);
        }
        if (INSTANCE.susFlags == null) INSTANCE.susFlags = new LinkedHashMap<>();
        if (INSTANCE.blockTargets == null) INSTANCE.blockTargets = new LinkedHashMap<>();
        com.basehunter.module.SusFlag.ensureDefaults();
        com.basehunter.module.BlockEsp.ensureDefaults();
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer w = Files.newBufferedWriter(FILE)) {
                GSON.toJson(INSTANCE, w);
            }
        } catch (Exception e) {
            BasehunterClient.LOGGER.warn("Could not save config", e);
        }
    }
}
