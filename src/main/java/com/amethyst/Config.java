package com.amethyst;

import com.amethyst.module.BlockEsp;
import com.amethyst.module.SusFlag;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** Every setting lives here and is saved to config/amethyst.json. */
public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("amethyst");
    private static final Path FILE = DIR.resolve("config.json");
    public static Config INSTANCE = new Config();

    // ---------- Theme ----------
    public int accentColor = 0x9B6BFF;
    public boolean guiGrid = false;
    public boolean guiDim = true;

    // ---------- Entity ESP ----------
    public boolean espEnabled = false;
    public boolean espPlayers = true;
    public boolean espHostiles = true;
    public boolean espPassives = false;
    public boolean espItems = true;
    public boolean espOther = false;
    public boolean espTracers = true;
    public boolean espLabels = true;
    public boolean espGlow = true;          // vanilla outline through walls
    public int espBoxStyle = 2;             // 0 none, 1 full 2D box, 2 corners
    public boolean espHealthBar = true;
    public boolean lineGlow = true;         // soft glow under every ESP/tracer line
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
    public int blockEspMax = 300;
    public int blockEspChunksPerTick = 6;
    /** block id -> how to draw it. Pick blocks in the menu (Visual > Block ESP > Choose blocks). */
    public LinkedHashMap<String, BlockSel> blockSelection = null;

    public static class BlockSel {
        public int color;
        public boolean tracer;
        public BlockSel() {}
        public BlockSel(int color, boolean tracer) { this.color = color; this.tracer = tracer; }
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
    public boolean susBeams = true;            // vertical beam at each area so you can spot it from far
    public boolean susShowReasons = true;
    public boolean susMergeAreas = true;       // join neighbouring sus chunks into one area
    public int susThresholdPercent = 40;       // only show chunks/areas at or above this
    public int susSensitivity = 25;            // score needed for ~63%
    public int susStructureDampen = 35;        // % of score kept when a natural structure is detected
    public int susChunksPerTick = 2;
    public int susRescanSeconds = 30;
    public int susMaxShown = 40;
    public int susMaxDistance = 1024;
    public boolean susRememberUnloaded = true;
    public boolean susNotify = true;           // chat + sound when a strong find appears
    public int susNotifyPercent = 75;
    public boolean susLogFinds = true;         // append finds to config/amethyst/finds.txt
    public boolean susTrackTracer = true;      // tracer to the area you clicked "Track" on
    public Set<Long> susIgnored = new HashSet<>();

    // ---------- Radar ----------
    public boolean radarEnabled = true;
    public int radarSize = 110;
    public int radarRangeChunks = 16;

    // ---------- Freecam ----------
    public float freecamSpeed = 1.0f;
    public float freecamSprintMultiplier = 3.0f;
    /** true = movement keys walk your real player while the camera stays detached. */
    public boolean freecamControlPlayer = false;
    /** while walking the player, the camera moves along with you. */
    public boolean freecamCameraFollow = false;
    /** while walking the player, the mouse turns the player (lets you aim/mine) instead of the camera. */
    public boolean freecamPlayerLook = true;

    // ---------- Sus chunks: underground ----------
    public boolean susSurfaceFlag = true;     // draw underground bases' square on the surface + dig depth

    // ---------- Fullbright / Zoom ----------
    public boolean fullbright = false;
    public int zoomFov = 30;
    public boolean zoomSmooth = true;

    // ---------- Spotify ----------
    public boolean spotifyEnabled = false;
    public int spotifyCorner = 1;             // 0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right
    public int spotifyOffsetX = 6;
    public int spotifyOffsetY = 124;          // sits under the radar by default
    public int spotifyPollSeconds = 3;

    // ---------- Notifications ----------
    public boolean notifyEnabled = true;
    public int notifyCorner = 3;              // same corners as above
    public int notifySeconds = 3;
    public boolean notifyModules = true;
    public boolean notifyFinds = true;
    public boolean notifyPlayers = true;
    public boolean notifyPlayersLeave = false;
    public boolean notifySound = true;

    // ---------- HUD ----------
    public boolean hudWatermark = true;
    public boolean hudModuleList = true;

    public static void load() {
        try {
            Files.createDirectories(DIR);
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE)) {
                    Config c = GSON.fromJson(r, Config.class);
                    if (c != null) INSTANCE = c;
                }
            }
        } catch (Exception e) {
            AmethystClient.LOGGER.warn("Could not read config, using defaults", e);
        }
        if (INSTANCE.susFlags == null) INSTANCE.susFlags = new LinkedHashMap<>();
        if (INSTANCE.blockSelection == null) INSTANCE.blockSelection = BlockEsp.defaultSelection();
        if (INSTANCE.susIgnored == null) INSTANCE.susIgnored = new HashSet<>();
        SusFlag.ensureDefaults();
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(DIR);
            try (Writer w = Files.newBufferedWriter(FILE)) {
                GSON.toJson(INSTANCE, w);
            }
        } catch (Exception e) {
            AmethystClient.LOGGER.warn("Could not save config", e);
        }
    }
}
