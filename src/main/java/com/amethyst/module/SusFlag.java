package com.amethyst.module;

import com.amethyst.Config;

/** Every kind of evidence the sus-chunk scanner can use. Each one can be toggled and weighted. */
public enum SusFlag {
    // --- placed blocks ---
    STORAGE("Storage", "Chests, barrels, hoppers, droppers", true),
    SHULKERS("Shulkers & ender chests", "Shulker boxes and ender chests: the strongest storage signal", true),
    UTILITY("Utility blocks", "Crafting tables, furnaces, anvils, enchanting tables, brewing stands", true),
    BEDS("Beds", "Player beds (spawn points)", true),
    REDSTONE("Redstone", "Pistons, observers, comparators, repeaters, wire, lamps", true),
    BUILDING("Build blocks", "Concrete, glass, wool, carpet, glazed terracotta, quartz", true),
    SIGNS("Signs & banners", "Signs, hanging signs, banners", true),
    VALUABLES("Valuable blocks", "Diamond, netherite, iron, gold, emerald blocks, beacons, conduits", true),
    PORTALS("Portals & obsidian", "Obsidian and nether portals", true),
    LIGHTS("Torches & lights", "Torches, lanterns, jack o'lanterns", true),
    ICE_ROADS("Ice roads", "Packed/blue ice outside the overworld (nether highways)", true),

    // --- entities & activity ---
    DECORATIONS("Item frames & stands", "Item frames, armor stands, paintings, leash knots", true),
    PETS("Pets & named mobs", "Tamed animals and name-tagged mobs", true),
    FARMS("Animal farms", "8+ animals of one kind packed into a chunk", true),
    DROPPED_ITEMS("Dropped items", "Items on the ground despawn in 5 min, so they mean recent activity", false),
    PLAYERS_SEEN("Players seen here", "Chunks where you've watched other players move around", true),

    // --- "this chunk has been loaded for a long time" ---
    ROTATED_DEEPSLATE("Rotated deepslate", "Sideways deepslate never generates naturally", true),
    GROWN_KELP("Fully grown kelp", "Kelp tops at age 24-25; worldgen kelp stops lower", true),
    GROWN_AMETHYST("Grown amethyst", "More clusters than buds in a geode means it grew", true),
    GROWN_CROPS("Grown crops", "Mature wheat, carrots, potatoes, beetroot, nether wart", true),
    OLD_CHUNKS("Old chunks", "Experimental: no copper ore above y=0, generated before 1.17", false),

    // --- correction ---
    DAMPENERS("Structure filter", "Villages, dungeons, trial chambers, strongholds, ancient cities get their score cut", true);

    public final String title;
    public final String description;
    public final boolean defaultOn;

    SusFlag(String title, String description, boolean defaultOn) {
        this.title = title;
        this.description = description;
        this.defaultOn = defaultOn;
    }

    public Config.Flag cfg() {
        return Config.INSTANCE.susFlags.computeIfAbsent(name(), k -> new Config.Flag(defaultOn, 100));
    }

    public static void ensureDefaults() {
        for (SusFlag f : values()) f.cfg();
    }
}
