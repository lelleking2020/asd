package com.basehunter.module;

import com.basehunter.Config;

/** Every kind of evidence the sus-chunk scanner can use. Each one can be toggled and weighted. */
public enum SusFlag {
    // --- "someone lives here" blocks ---
    STORAGE("Storage", "chests, barrels, hoppers, droppers", true),
    SHULKERS("Shulkers & ender chests", "shulker boxes, ender chests", true),
    UTILITY("Utility blocks", "crafting, furnaces, anvils, enchanting, brewing", true),
    BEDS("Beds & anchors", "beds, respawn anchors", true),
    REDSTONE("Redstone", "pistons, observers, comparators, repeaters, wire", true),
    BUILDING("Build blocks", "concrete, glass, wool, carpet, glazed terracotta, quartz", true),
    SIGNS("Signs & banners", "signs, hanging signs, banners", true),
    VALUABLES("Valuable blocks", "diamond/netherite/iron/gold blocks, beacons, conduits", true),
    PORTALS("Portals & obsidian", "obsidian, nether portals", true),
    LIGHTS("Torches & lights", "torches, lanterns, jack o'lanterns", true),
    ENTITIES("Placed entities", "item frames, armor stands, end crystals", true),

    // --- "this chunk has been loaded for a long time" signs ---
    ROTATED_DEEPSLATE("Rotated deepslate", "sideways deepslate never generates naturally", true),
    GROWN_KELP("Fully grown kelp", "kelp tops at age 24-25 (worldgen stops at 23)", true),
    GROWN_AMETHYST("Grown amethyst", "more clusters than buds in a geode", true),
    GROWN_CROPS("Grown crops / farms", "mature wheat, carrots, potatoes, beetroot, nether wart", true),
    OLD_CHUNKS("Old chunks (experimental)", "no copper ore above y=0: generated before 1.17", false),

    // --- natural structure correction ---
    DAMPENERS("Natural dampeners", "bells, spawners, cobwebs LOWER the score", true);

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
