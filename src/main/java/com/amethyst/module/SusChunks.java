package com.amethyst.module;

import com.amethyst.Config;
import com.amethyst.util.Projector;
import com.amethyst.util.Render2D;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.decoration.LeashKnotEntity;
import net.minecraft.entity.decoration.painting.PaintingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Scans loaded chunks for evidence of players and turns it into a
 * "how likely is there a base here" percentage.
 *
 *  1. Every chunk gets a score from the enabled {@link SusFlag}s (placed blocks, entities,
 *     "loaded a long time" signs like grown kelp/amethyst/rotated deepslate, players seen).
 *  2. Chunks with natural-structure markers (bells, spawners, trial chambers, ...) get their score cut.
 *  3. Neighbouring suspicious chunks are merged into one AREA, because bases span chunks.
 *     Area probability = 1 - e^(-total score / sensitivity).
 *  4. Strong areas trigger a chat ping + sound and get written to config/amethyst/finds.txt.
 */
public final class SusChunks {
    private SusChunks() {}

    // ================================================================== data

    public record Result(int chunkX, int chunkZ, float score, float blockScore, float entityScore,
                         int avgY, int surfaceY, Map<String, Integer> counts, boolean structure, long scannedAt) {
        public float probability() { return prob(score); }
        public long key() { return ChunkPos.toLong(chunkX, chunkZ); }
    }

    public static final class Area {
        public int minCX, maxCX, minCZ, maxCZ;
        public float score;
        public int avgY;
        public int surfaceY = Integer.MIN_VALUE; // MIN_VALUE = no surface (nether roof etc.)
        public long key;            // strongest chunk in the area, used for tracking/ignoring
        public int chunks;
        public boolean structure;
        public final Map<String, Integer> counts = new HashMap<>();
        public final List<Long> chunkKeys = new ArrayList<>();

        public float probability() { return prob(score); }
        public int percent() { return Math.round(probability() * 100); }
        public double centerX() { return (minCX + maxCX + 1) * 8.0; }
        public double centerZ() { return (minCZ + maxCZ + 1) * 8.0; }

        /** Base sits well below the ground: flag goes on the surface, label says how deep to dig. */
        public boolean underground() { return surfaceY != Integer.MIN_VALUE && avgY < surfaceY - 6; }

        public String reasons(int max) {
            StringBuilder sb = new StringBuilder();
            counts.entrySet().stream()
                    .sorted((a, b) -> b.getValue() - a.getValue())
                    .limit(max)
                    .forEach(en -> {
                        if (!sb.isEmpty()) sb.append(", ");
                        if (en.getKey().equals("old chunk")) sb.append("old chunk");
                        else sb.append(en.getValue()).append(' ').append(en.getKey());
                    });
            if (structure) sb.append(sb.isEmpty() ? "" : ", ").append("§7structure?");
            return sb.toString();
        }
    }

    private record Entry(SusFlag flag, float weight, String label) {}

    private static final Map<Block, Entry> ENTRIES = new HashMap<>();
    private static final Set<Block> STRUCTURE_MARKERS = new HashSet<>();
    private static final Map<Long, Result> RESULTS = new HashMap<>();
    private static final LinkedHashSet<Long> QUEUE = new LinkedHashSet<>();
    private static final Map<Long, Integer> SIGHTINGS = new HashMap<>();
    private static final Map<UUID, Long> LAST_PLAYER_CHUNK = new HashMap<>();
    private static final Set<Long> NOTIFIED = new HashSet<>();
    private static List<Area> areas = new ArrayList<>();
    private static ClientWorld lastWorld;
    private static int requeueTimer, areaTimer;
    private static Long trackedKey;
    private static boolean scanningOverworld;

    private static final boolean[] ON = new boolean[SusFlag.values().length];
    private static final float[] MULT = new float[SusFlag.values().length];

    // tuning
    private static final float W_ROTATED_DEEPSLATE = 2.0f;
    private static final float W_GROWN_KELP = 0.4f;
    private static final float W_GROWN_AMETHYST = 0.8f;
    private static final float W_GROWN_CROP = 0.25f;
    private static final float W_OLD_CHUNK = 6.0f;
    private static final float W_PLAYER_SIGHTING = 1.5f;

    public static float prob(float score) {
        return (float) (1.0 - Math.exp(-Math.max(0, score) / Math.max(1, Config.INSTANCE.susSensitivity)));
    }

    // ================================================================== block weights

    public static void initWeights() {
        ENTRIES.clear();
        STRUCTURE_MARKERS.clear();
        for (Block b : Registries.BLOCK) {
            Identifier id = Registries.BLOCK.getId(b);
            if (!id.getNamespace().equals("minecraft")) continue;
            String p = id.getPath();
            Entry e = classify(p);
            if (e != null) ENTRIES.put(b, e);
            if (isStructureMarker(p)) STRUCTURE_MARKERS.add(b);
        }
    }

    /** Blocks that only (or almost only) generate in natural structures. */
    private static boolean isStructureMarker(String p) {
        return p.equals("bell")                          // villages
                || p.equals("spawner")                   // dungeons, mineshafts, fortresses, strongholds
                || p.equals("trial_spawner") || p.equals("vault")       // trial chambers
                || p.equals("end_portal_frame")          // strongholds
                || p.equals("reinforced_deepslate") || p.equals("sculk_shrieker") // ancient cities
                || p.equals("suspicious_sand") || p.equals("suspicious_gravel")   // pyramids, ruins
                || p.equals("crying_obsidian")           // ruined portals
                || p.equals("gilded_blackstone")         // bastions
                || p.equals("dragon_head") || p.equals("dragon_wall_head");       // end ships
    }

    private static Entry e(SusFlag f, float w, String label) { return new Entry(f, w, label); }

    private static Entry classify(String p) {
        if (p.endsWith("shulker_box")) return e(SusFlag.SHULKERS, 10f, "shulkers");
        if (p.equals("ender_chest")) return e(SusFlag.SHULKERS, 6f, "ender chests");

        if (p.equals("chest") || p.equals("trapped_chest")) return e(SusFlag.STORAGE, 3f, "chests");
        if (p.equals("hopper")) return e(SusFlag.STORAGE, 3f, "hoppers");
        if (p.equals("barrel")) return e(SusFlag.STORAGE, 2f, "barrels");
        if (p.equals("dropper") || p.equals("dispenser")) return e(SusFlag.STORAGE, 1.5f, "droppers");

        if (p.equals("beacon")) return e(SusFlag.VALUABLES, 15f, "beacons");
        if (p.equals("netherite_block")) return e(SusFlag.VALUABLES, 8f, "netherite blocks");
        if (p.equals("conduit")) return e(SusFlag.VALUABLES, 6f, "conduits");
        if (p.equals("diamond_block")) return e(SusFlag.VALUABLES, 5f, "diamond blocks");
        if (p.equals("emerald_block")) return e(SusFlag.VALUABLES, 4f, "emerald blocks");
        if (p.equals("iron_block") || p.equals("gold_block")) return e(SusFlag.VALUABLES, 2f, "ore blocks");

        if (p.endsWith("_bed")) return e(SusFlag.BEDS, 1.25f, "beds"); // two halves per bed

        if (p.equals("enchanting_table")) return e(SusFlag.UTILITY, 6f, "enchanting tables");
        if (p.equals("lodestone")) return e(SusFlag.UTILITY, 6f, "lodestones");
        if (p.contains("anvil")) return e(SusFlag.UTILITY, 4f, "anvils");
        if (p.equals("brewing_stand")) return e(SusFlag.UTILITY, 4f, "brewing stands");
        if (p.equals("crafting_table")) return e(SusFlag.UTILITY, 2f, "crafting tables");
        if (p.equals("beehive")) return e(SusFlag.UTILITY, 2f, "beehives");
        if (p.equals("blast_furnace")) return e(SusFlag.UTILITY, 2f, "furnaces");
        if (p.equals("furnace") || p.equals("smoker")) return e(SusFlag.UTILITY, 1.5f, "furnaces");
        if (p.equals("jukebox") || p.equals("chiseled_bookshelf")) return e(SusFlag.UTILITY, 1f, p.replace('_', ' '));
        if (p.equals("grindstone") || p.equals("stonecutter") || p.equals("loom") || p.equals("lectern"))
            return e(SusFlag.UTILITY, 0.5f, p.replace('_', ' '));
        if (p.equals("bookshelf")) return e(SusFlag.UTILITY, 0.4f, "bookshelves");
        if (p.equals("composter") || p.equals("cartography_table") || p.equals("smithing_table"))
            return e(SusFlag.UTILITY, 0.3f, p.replace('_', ' '));

        if (p.equals("comparator") || p.equals("observer") || p.equals("sticky_piston")) return e(SusFlag.REDSTONE, 1.5f, "redstone");
        if (p.equals("repeater") || p.equals("piston") || p.equals("slime_block") || p.equals("honey_block")
                || p.equals("target") || p.equals("daylight_detector") || p.equals("redstone_lamp")
                || p.equals("redstone_torch") || p.equals("redstone_wall_torch")) return e(SusFlag.REDSTONE, 1f, "redstone");
        if (p.equals("tnt")) return e(SusFlag.REDSTONE, 0.3f, "tnt"); // desert pyramids have 9
        if (p.equals("note_block") || p.equals("powered_rail")) return e(SusFlag.REDSTONE, 0.5f, "redstone");
        if (p.equals("redstone_wire")) return e(SusFlag.REDSTONE, 0.3f, "redstone");
        if (p.equals("rail")) return e(SusFlag.REDSTONE, 0.1f, "rails");

        if (p.endsWith("_banner")) return e(SusFlag.SIGNS, 2.5f, "banners");
        if (p.endsWith("_sign")) return e(SusFlag.SIGNS, 1.5f, "signs");

        if (p.endsWith("_glazed_terracotta")) return e(SusFlag.BUILDING, 0.5f, "terracotta");
        if (p.endsWith("_concrete")) return e(SusFlag.BUILDING, 0.4f, "concrete");
        if (p.endsWith("_concrete_powder")) return e(SusFlag.BUILDING, 0.3f, "concrete");
        if (p.endsWith("_stained_glass") || p.endsWith("_stained_glass_pane")) return e(SusFlag.BUILDING, 0.3f, "glass");
        if (p.equals("quartz_block") || p.equals("quartz_bricks") || p.equals("smooth_quartz") || p.equals("quartz_pillar"))
            return e(SusFlag.BUILDING, 0.3f, "quartz");
        if (p.endsWith("_wool") || p.endsWith("_carpet")) return e(SusFlag.BUILDING, 0.2f, "wool");
        if (p.equals("glass")) return e(SusFlag.BUILDING, 0.2f, "glass");
        if (p.equals("glass_pane")) return e(SusFlag.BUILDING, 0.1f, "glass");

        if (p.equals("obsidian")) return e(SusFlag.PORTALS, 0.6f, "obsidian");
        if (p.equals("nether_portal")) return e(SusFlag.PORTALS, 0.4f, "portal");

        if (p.equals("jack_o_lantern")) return e(SusFlag.LIGHTS, 0.5f, "lights");
        if (p.equals("torch") || p.equals("wall_torch") || p.equals("soul_torch") || p.equals("soul_wall_torch"))
            return e(SusFlag.LIGHTS, 0.3f, "torches");
        if (p.equals("lantern") || p.equals("soul_lantern")) return e(SusFlag.LIGHTS, 0.2f, "lights");
        return null;
    }

    private static boolean on(SusFlag f) { return ON[f.ordinal()]; }
    private static float mult(SusFlag f) { return MULT[f.ordinal()]; }

    private static boolean isAmethyst(BlockState s) {
        return s.isOf(Blocks.AMETHYST_CLUSTER) || s.isOf(Blocks.LARGE_AMETHYST_BUD)
                || s.isOf(Blocks.MEDIUM_AMETHYST_BUD) || s.isOf(Blocks.SMALL_AMETHYST_BUD);
    }

    private static boolean isMatureCrop(BlockState s) {
        if (s.getBlock() instanceof CropBlock crop) return crop.isMature(s);
        if (s.isOf(Blocks.NETHER_WART)) return s.get(Properties.AGE_3) == 3;
        return false;
    }

    private static boolean isIceRoad(BlockState s) {
        return !scanningOverworld && (s.isOf(Blocks.PACKED_ICE) || s.isOf(Blocks.BLUE_ICE));
    }

    /** Fast check used against each section's palette before scanning it. */
    private static boolean interesting(BlockState s) {
        Entry e = ENTRIES.get(s.getBlock());
        if (e != null) return on(e.flag());
        if (STRUCTURE_MARKERS.contains(s.getBlock())) return on(SusFlag.DAMPENERS);
        if (s.isOf(Blocks.DEEPSLATE)) return on(SusFlag.ROTATED_DEEPSLATE) && s.get(Properties.AXIS) != Direction.Axis.Y;
        if (s.isOf(Blocks.KELP)) return on(SusFlag.GROWN_KELP) && s.get(Properties.AGE_25) >= 24;
        if (isAmethyst(s)) return on(SusFlag.GROWN_AMETHYST);
        if (on(SusFlag.GROWN_CROPS) && isMatureCrop(s)) return true;
        if (on(SusFlag.ICE_ROADS) && isIceRoad(s)) return true;
        return false;
    }

    // ================================================================== lifecycle

    public static void onChunkLoad(WorldChunk chunk) {
        QUEUE.add(chunk.getPos().toLong());
    }

    public static void onChunkUnload(WorldChunk chunk) {
        long key = chunk.getPos().toLong();
        QUEUE.remove(key);
        if (!Config.INSTANCE.susRememberUnloaded) RESULTS.remove(key);
    }

    /** Forget all scans; nearby loaded chunks get re-queued within 2 seconds. */
    public static void clear() {
        RESULTS.clear();
        QUEUE.clear();
        areas = new ArrayList<>();
        requeueTimer = 40;
    }

    private static void resetWorld() {
        clear();
        SIGHTINGS.clear();
        LAST_PLAYER_CHUNK.clear();
        NOTIFIED.clear();
        trackedKey = null;
    }

    public static void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld world = mc.world;
        if (world != lastWorld) {
            resetWorld();
            lastWorld = world;
        }
        if (world == null || mc.player == null || !Config.INSTANCE.susEnabled) return;

        for (SusFlag f : SusFlag.values()) {
            Config.Flag c = f.cfg();
            ON[f.ordinal()] = c.enabled;
            MULT[f.ordinal()] = c.weight / 100f;
        }

        if (on(SusFlag.PLAYERS_SEEN)) trackPlayers(mc, world);

        if (++requeueTimer >= 40) {
            requeueTimer = 0;
            long now = System.currentTimeMillis();
            long maxAge = Config.INSTANCE.susRescanSeconds * 1000L;
            int view = mc.options.getViewDistance().getValue();
            ChunkPos center = mc.player.getChunkPos();
            for (int dx = -view; dx <= view; dx++) {
                for (int dz = -view; dz <= view; dz++) {
                    int cx = center.x + dx, cz = center.z + dz;
                    if (!world.getChunkManager().isChunkLoaded(cx, cz)) continue;
                    long key = ChunkPos.toLong(cx, cz);
                    Result r = RESULTS.get(key);
                    if (r == null || now - r.scannedAt() > maxAge) QUEUE.add(key);
                }
            }
        }

        int budget = Math.max(1, Config.INSTANCE.susChunksPerTick);
        Iterator<Long> it = QUEUE.iterator();
        while (budget > 0 && it.hasNext()) {
            long key = it.next();
            it.remove();
            int cx = ChunkPos.getPackedX(key), cz = ChunkPos.getPackedZ(key);
            if (!world.getChunkManager().isChunkLoaded(cx, cz)) continue;
            scan(world, world.getChunk(cx, cz));
            budget--;
        }

        if (RESULTS.size() > 6000) {
            RESULTS.values().removeIf(r -> r.probability() < 0.1f);
        }

        if (++areaTimer >= 10) {
            areaTimer = 0;
            areas = buildAreas(mc);
            notifyNew(mc, world);
        }
    }

    /** Remembers every chunk where another player walked around. */
    private static void trackPlayers(MinecraftClient mc, ClientWorld world) {
        for (PlayerEntity p : world.getPlayers()) {
            if (p == mc.player) continue;
            long key = p.getChunkPos().toLong();
            Long last = LAST_PLAYER_CHUNK.put(p.getUuid(), key);
            if (last == null || last != key) {
                SIGHTINGS.merge(key, 1, Integer::sum);
                QUEUE.add(key);
            }
        }
    }

    // ================================================================== scanning

    private static final class Tally {
        float score;
        double ySum, yWeight;
        final Map<String, Integer> counts = new HashMap<>();

        void add(float w, double y, String label, int n) {
            score += w;
            if (w > 0) {
                ySum += y * w;
                yWeight += w;
                if (label != null) counts.merge(label, n, Integer::sum);
            }
        }
    }

    private static void scan(ClientWorld world, WorldChunk chunk) {
        ChunkPos pos = chunk.getPos();
        Tally t = new Tally();
        int clusters = 0, buds = 0, structureHits = 0;
        double amethystY = 0;
        scanningOverworld = world.getRegistryKey() == World.OVERWORLD;
        int stoneSectionsAbove0 = 0;
        boolean copperAbove0 = false;

        ChunkSection[] sections = chunk.getSectionArray();
        int bottomSection = chunk.getBottomSectionCoord();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            if (section == null || section.isEmpty()) continue;
            int baseY = (bottomSection + i) << 4;

            if (scanningOverworld && on(SusFlag.OLD_CHUNKS) && baseY >= 0 && baseY < 96) {
                if (section.hasAny(s -> s.isOf(Blocks.STONE))) stoneSectionsAbove0++;
                if (section.hasAny(s -> s.isOf(Blocks.COPPER_ORE))) copperAbove0 = true;
            }

            if (!section.hasAny(SusChunks::interesting)) continue;
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState s = section.getBlockState(lx, ly, lz);
                        if (!interesting(s)) continue;
                        int y = baseY + ly;
                        Entry e = ENTRIES.get(s.getBlock());
                        if (e != null) {
                            t.add(e.weight() * mult(e.flag()), y, e.weight() >= 1f ? e.label() : null, 1);
                        } else if (STRUCTURE_MARKERS.contains(s.getBlock())) {
                            structureHits++;
                        } else if (s.isOf(Blocks.DEEPSLATE)) {
                            t.add(W_ROTATED_DEEPSLATE * mult(SusFlag.ROTATED_DEEPSLATE), y, "rotated deepslate", 1);
                        } else if (s.isOf(Blocks.KELP)) {
                            t.add(W_GROWN_KELP * mult(SusFlag.GROWN_KELP), y, "grown kelp", 1);
                        } else if (isAmethyst(s)) {
                            if (s.isOf(Blocks.AMETHYST_CLUSTER)) clusters++; else buds++;
                            amethystY += y;
                        } else if (isIceRoad(s)) {
                            t.add((s.isOf(Blocks.BLUE_ICE) ? 1f : 0.5f) * mult(SusFlag.ICE_ROADS), y, "ice road", 1);
                        } else {
                            t.add(W_GROWN_CROP * mult(SusFlag.GROWN_CROPS), y, "grown crops", 1);
                        }
                    }
                }
            }
        }

        // geodes generate clusters and the 3 bud sizes in similar numbers, so clusters < buds naturally
        if (on(SusFlag.GROWN_AMETHYST) && clusters > buds) {
            int grown = clusters - buds;
            t.add(grown * W_GROWN_AMETHYST * mult(SusFlag.GROWN_AMETHYST),
                    amethystY / Math.max(1, clusters + buds), "grown amethyst", grown);
        }

        if (scanningOverworld && on(SusFlag.OLD_CHUNKS) && stoneSectionsAbove0 >= 3 && !copperAbove0) {
            t.score += W_OLD_CHUNK * mult(SusFlag.OLD_CHUNKS);
            t.counts.merge("old chunk", 1, Integer::sum);
        }

        long key = pos.toLong();
        if (on(SusFlag.PLAYERS_SEEN)) {
            int seen = Math.min(10, SIGHTINGS.getOrDefault(key, 0));
            if (seen > 0) {
                t.score += seen * W_PLAYER_SIGHTING * mult(SusFlag.PLAYERS_SEEN);
                t.counts.merge("player sightings", seen, Integer::sum);
            }
        }

        float blockScore = t.score;

        // ---- entities (only visible within entity tracking range, so keep a decaying memory) ----
        Tally et = new Tally();
        boolean villagers = scanEntities(world, pos, et);
        Result old = RESULTS.get(key);
        float entityScore = et.score;
        if (old != null && old.entityScore() * 0.9f > entityScore) {
            entityScore = old.entityScore() * 0.9f;
        } else {
            et.counts.forEach((k, v) -> t.counts.merge(k, v, Integer::sum));
            t.ySum += et.ySum;
            t.yWeight += et.yWeight;
        }

        float score = Math.max(0f, blockScore) + entityScore;

        // ---- natural structure filter ----
        boolean structure = on(SusFlag.DAMPENERS) && (structureHits > 0 || (villagers && t.counts.containsKey("beds")));
        if (structure) {
            float keep = Config.INSTANCE.susStructureDampen / 100f;
            float strength = Math.min(1f, mult(SusFlag.DAMPENERS));
            score *= 1f - (1f - keep) * strength;
        }

        int avgY = t.yWeight > 0 ? (int) Math.round(t.ySum / t.yWeight) : 64;
        int surface = world.getDimension().hasCeiling() ? Integer.MIN_VALUE
                : chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, 8, 8);
        RESULTS.put(key, new Result(pos.x, pos.z, score, blockScore, entityScore, avgY, surface,
                t.counts, structure, System.currentTimeMillis()));
    }

    /** @return true if 3+ villagers were found (village hint). */
    private static boolean scanEntities(ClientWorld world, ChunkPos pos, Tally t) {
        int minX = pos.getStartX(), minZ = pos.getStartZ();
        Box box = new Box(minX, world.getBottomY(), minZ, minX + 16, world.getTopYInclusive() + 1, minZ + 16);
        Map<EntityType<?>, Integer> animals = new HashMap<>();
        int villagers = 0, items = 0;
        double animalY = 0;

        for (Entity e : world.getEntitiesByClass(Entity.class, box, x -> !(x instanceof PlayerEntity))) {
            if (on(SusFlag.DECORATIONS)) {
                float m = mult(SusFlag.DECORATIONS);
                if (e instanceof ArmorStandEntity) { t.add(3f * m, e.getY(), "armor stands", 1); continue; }
                if (e instanceof ItemFrameEntity) { t.add(2f * m, e.getY(), "item frames", 1); continue; }
                if (e instanceof PaintingEntity) { t.add(1.5f * m, e.getY(), "paintings", 1); continue; }
                if (e instanceof LeashKnotEntity) { t.add(1f * m, e.getY(), "leads", 1); continue; }
            }
            if (e instanceof ItemEntity) {
                items++;
                continue;
            }
            if (e instanceof VillagerEntity) villagers++;
            if (on(SusFlag.PETS)) {
                boolean tamed = (e instanceof TameableEntity te && te.isTamed())
                        || (e instanceof AbstractHorseEntity h && h.isTame());
                if (tamed) { t.add(3f * mult(SusFlag.PETS), e.getY(), "pets", 1); continue; }
                if (e instanceof LivingEntity && e.hasCustomName()) { t.add(2f * mult(SusFlag.PETS), e.getY(), "named mobs", 1); continue; }
            }
            if (e instanceof LivingEntity && !(e instanceof Monster)) {
                animals.merge(e.getType(), 1, Integer::sum);
                animalY += e.getY();
            }
        }

        if (on(SusFlag.FARMS)) {
            int total = animals.values().stream().mapToInt(Integer::intValue).sum();
            double y = total > 0 ? animalY / total : 64;
            for (Map.Entry<EntityType<?>, Integer> en : animals.entrySet()) {
                int n = en.getValue();
                if (en.getKey() == EntityType.VILLAGER) {
                    if (n >= 6) t.add(Math.min(10f, (n - 4) * 0.6f) * mult(SusFlag.FARMS), y, "villagers (trading hall?)", n);
                } else if (n >= 8) {
                    t.add(Math.min(10f, (n - 6) * 0.5f) * mult(SusFlag.FARMS), y, "farm animals", n);
                }
            }
        }
        if (on(SusFlag.DROPPED_ITEMS) && items > 0) {
            t.add(Math.min(5f, items * 0.3f) * mult(SusFlag.DROPPED_ITEMS), 64, "dropped items", items);
        }
        return villagers >= 3;
    }

    // ================================================================== areas

    private static List<Area> buildAreas(MinecraftClient mc) {
        Config cfg = Config.INSTANCE;
        float candidate = Math.max(0.08f, cfg.susThresholdPercent / 200f); // weaker chunks can join an area
        Map<Long, Result> cand = new HashMap<>();
        for (Result r : RESULTS.values()) {
            if (r.probability() >= candidate && !cfg.susIgnored.contains(r.key())) cand.put(r.key(), r);
        }

        List<Area> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Result start : cand.values()) {
            if (!seen.add(start.key())) continue;
            Area a = new Area();
            a.minCX = a.maxCX = start.chunkX();
            a.minCZ = a.maxCZ = start.chunkZ();
            double ySum = 0, yW = 0;
            float best = -1;
            ArrayDeque<Result> stack = new ArrayDeque<>();
            stack.push(start);
            while (!stack.isEmpty()) {
                Result r = stack.pop();
                a.score += r.score();
                a.chunks++;
                a.chunkKeys.add(r.key());
                a.structure |= r.structure();
                a.minCX = Math.min(a.minCX, r.chunkX()); a.maxCX = Math.max(a.maxCX, r.chunkX());
                a.minCZ = Math.min(a.minCZ, r.chunkZ()); a.maxCZ = Math.max(a.maxCZ, r.chunkZ());
                ySum += r.avgY() * r.score(); yW += r.score();
                r.counts().forEach((k, v) -> a.counts.merge(k, v, Integer::sum));
                if (r.score() > best) { best = r.score(); a.key = r.key(); a.surfaceY = r.surfaceY(); }
                if (!cfg.susMergeAreas) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long nk = ChunkPos.toLong(r.chunkX() + dx, r.chunkZ() + dz);
                        Result n = cand.get(nk);
                        if (n != null && seen.add(nk)) stack.push(n);
                    }
                }
            }
            a.avgY = yW > 0 ? (int) Math.round(ySum / yW) : 64;
            if (a.percent() >= cfg.susThresholdPercent) out.add(a);
        }

        double px = mc.player.getX(), pz = mc.player.getZ();
        double max2 = (double) cfg.susMaxDistance * cfg.susMaxDistance;
        out.removeIf(a -> sq(a.centerX() - px) + sq(a.centerZ() - pz) > max2);
        out.sort((x, y) -> Float.compare(y.score, x.score));
        if (out.size() > cfg.susMaxShown) out = new ArrayList<>(out.subList(0, cfg.susMaxShown));
        return out;
    }

    private static double sq(double v) { return v * v; }

    public static List<Area> getAreas() { return areas; }
    public static int scannedCount() { return RESULTS.size(); }

    public static Area tracked() {
        if (trackedKey == null) return null;
        for (Area a : areas) if (a.chunkKeys.contains(trackedKey)) return a;
        return null;
    }

    public static boolean isTracked(Area a) { return trackedKey != null && a.chunkKeys.contains(trackedKey); }

    public static void track(Area a) { trackedKey = (a == null || isTracked(a)) ? null : a.key; }

    public static void ignore(Area a) {
        Config.INSTANCE.susIgnored.addAll(a.chunkKeys);
        Config.save();
        areas = new ArrayList<>(areas);
        areas.remove(a);
    }

    public static void clearIgnored() {
        Config.INSTANCE.susIgnored.clear();
        Config.save();
    }

    // ================================================================== notifications

    private static void notifyNew(MinecraftClient mc, ClientWorld world) {
        Config cfg = Config.INSTANCE;
        if (!cfg.susNotify && !cfg.susLogFinds) return;
        for (Area a : areas) {
            if (a.percent() < cfg.susNotifyPercent) continue;
            boolean already = false;
            for (long k : a.chunkKeys) if (NOTIFIED.contains(k)) { already = true; break; }
            NOTIFIED.addAll(a.chunkKeys);
            if (already) continue;

            int x = (int) a.centerX(), z = (int) a.centerZ();
            String reasons = a.reasons(3).replace("§7", "");
            if (a.underground()) reasons = "underground, dig to Y " + a.avgY + ", " + reasons;
            if (cfg.susNotify && mc.player != null) {
                mc.player.sendMessage(Text.literal("§d◆ Amethyst §f» §dBase " + a.percent() + "% §fat §e"
                        + x + " " + a.avgY + " " + z + " §7(" + reasons + ")"), false);
                if (cfg.notifyFinds && cfg.notifyEnabled) {
                    Notifications.push("Base " + a.percent() + "% found", x + " " + a.avgY + " " + z + " · " + reasons, Notifications.Type.FIND);
                } else {
                    mc.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.6f);
                }
            }
            if (cfg.susLogFinds) log(mc, world, a, x, z, reasons);
        }
    }

    private static void log(MinecraftClient mc, ClientWorld world, Area a, int x, int z, String reasons) {
        try {
            Files.createDirectories(Config.DIR);
            ServerInfo server = mc.getCurrentServerEntry();
            String line = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date())
                    + " | " + (server != null ? server.address : "singleplayer")
                    + " | " + world.getRegistryKey().getValue()
                    + " | " + x + " " + a.avgY + " " + z
                    + " | " + a.percent() + "%"
                    + " | " + reasons + System.lineSeparator();
            Files.writeString(Config.DIR.resolve("finds.txt"), line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
        }
    }

    // ================================================================== rendering

    public static int colorFor(float prob, int alpha) {
        // amethyst pink -> hot red as probability rises
        int r = 0xFF;
        int g = (int) (90 * (1f - prob));
        int b = (int) (200 * (1f - prob)) + 40;
        return (alpha << 24) | (r << 16) | (g << 8) | Math.min(255, b);
    }

    public static void renderHud(DrawContext ctx, Projector proj) {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.susEnabled || mc.world == null || mc.player == null) return;
        if (cfg.susWorldSquares) {
            for (Area a : areas) drawArea(ctx, proj, a);
        }
        Area t = tracked();
        if (t != null && cfg.susTrackTracer) {
            Vec3d s = proj.forwardPoint(1.0);
            proj.line3d(ctx, s.x, s.y, s.z, t.centerX(), t.avgY + 1, t.centerZ(), 2f, 0xFF000000 | cfg.accentColor);
        }
        if (cfg.radarEnabled) drawRadar(ctx);
    }

    private static void drawArea(DrawContext ctx, Projector proj, Area a) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Config cfg = Config.INSTANCE;
        double x0 = a.minCX * 16, z0 = a.minCZ * 16, x1 = (a.maxCX + 1) * 16, z1 = (a.maxCZ + 1) * 16;
        boolean under = cfg.susSurfaceFlag && a.underground();
        double y = (under ? a.surfaceY : a.avgY) + 0.05;   // underground bases: flag on the ground
        float p = a.probability();
        boolean tracked = isTracked(a);
        int edge = tracked ? 0xFF000000 | cfg.accentColor : colorFor(p, 0xE0);
        float t = 2.5f;
        square(proj, ctx, x0, z0, x1, z1, y, t, edge);
        int inner = colorFor(p, 0x55);
        for (double in = 2; in <= 8 && in < Math.min(x1 - x0, z1 - z0) / 2 - 1; in += 3) {
            square(proj, ctx, x0 + in, z0 + in, x1 - in, z1 - in, y, 2f, inner);
        }

        double cxw = a.centerX(), czw = a.centerZ();
        if (under) {
            // dashed shaft from the flag down to where the stuff is, plus a faint square at that depth
            for (double yy = y; yy > a.avgY; yy -= 4) {
                proj.line3d(ctx, cxw, yy, czw, cxw, Math.max(a.avgY, yy - 2), czw, 2f, colorFor(p, 0xB0));
            }
            square(proj, ctx, x0 + 4, z0 + 4, x1 - 4, z1 - 4, a.avgY + 0.05, 1.5f, colorFor(p, 0x70));
        }
        if (cfg.susBeams) {
            proj.line3d(ctx, cxw, y, czw, cxw, y + 220, czw, 3f, colorFor(p, 0x90));
        }

        float[] s = proj.project(cxw, y + 1.5, czw);
        if (s == null) return;
        int dist = (int) Math.sqrt(sq(cxw - mc.player.getX()) + sq(czw - mc.player.getZ()));
        String title = "BASE " + a.percent() + "%  §7" + dist + "m";
        String depth = under ? "§e↓ dig to Y " + a.avgY + " §7(" + (a.surfaceY - a.avgY) + " blocks down)" : "";
        String sub = cfg.susShowReasons ? a.reasons(3) : "";
        int w1 = mc.textRenderer.getWidth(title);
        int w2 = sub.isEmpty() ? 0 : mc.textRenderer.getWidth(sub);
        int w3 = depth.isEmpty() ? 0 : mc.textRenderer.getWidth(depth);
        int w = Math.max(w1, Math.max(w2, w3)) + 10;
        int h = 14 + (sub.isEmpty() ? 0 : 10) + (depth.isEmpty() ? 0 : 10);
        int x = (int) s[0] - w / 2, yy = (int) s[1] - h / 2;
        Render2D.roundRect(ctx, x, yy, w, h, 3, 0xD0120E1A);
        Render2D.roundRect(ctx, x, yy, 3, h, 1, edge);
        int line = yy + 3;
        ctx.drawTextWithShadow(mc.textRenderer, title, x + 6, line, colorFor(p, 0xFF));
        line += 10;
        if (!depth.isEmpty()) { ctx.drawTextWithShadow(mc.textRenderer, depth, x + 6, line, 0xFFFFFFFF); line += 10; }
        if (!sub.isEmpty()) ctx.drawTextWithShadow(mc.textRenderer, sub, x + 6, line, 0xFFD8D0E8);
    }

    private static void square(Projector proj, DrawContext ctx, double x0, double z0, double x1, double z1,
                               double y, float t, int color) {
        proj.line3d(ctx, x0, y, z0, x1, y, z0, t, color);
        proj.line3d(ctx, x1, y, z0, x1, y, z1, t, color);
        proj.line3d(ctx, x1, y, z1, x0, y, z1, t, color);
        proj.line3d(ctx, x0, y, z1, x0, y, z0, t, color);
    }

    private static void drawRadar(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Config cfg = Config.INSTANCE;
        int size = cfg.radarSize;
        int range = Math.max(2, cfg.radarRangeChunks);
        int left = ctx.getScaledWindowWidth() - size - 6, top = 6;
        float cell = size / (range * 2f + 1f);

        Render2D.roundRect(ctx, left - 2, top - 2, size + 4, size + 4, 5, 0xE0120E1A);
        Render2D.roundRectOutline(ctx, left - 2, top - 2, size + 4, size + 4, 5, 0x60000000 | cfg.accentColor);
        ctx.enableScissor(left, top, left + size, top + size);

        ChunkPos me = mc.player.getChunkPos();
        for (Result r : RESULTS.values()) {
            float p = r.probability();
            if (p < 0.08f) continue;
            int dx = r.chunkX() - me.x, dz = r.chunkZ() - me.z;
            if (Math.abs(dx) > range || Math.abs(dz) > range) continue;
            int x = left + (int) ((dx + range) * cell);
            int y = top + (int) ((dz + range) * cell);
            int a = p * 100 >= cfg.susThresholdPercent ? 0x60 + (int) (0x9F * p) : 0x28;
            ctx.fill(x, y, x + Math.max(2, (int) Math.ceil(cell)), y + Math.max(2, (int) Math.ceil(cell)), colorFor(p, a));
        }
        Area tr = tracked();
        if (tr != null) {
            int x = left + (int) ((tr.minCX - me.x + range) * cell);
            int y = top + (int) ((tr.minCZ - me.z + range) * cell);
            int w = (int) ((tr.maxCX - tr.minCX + 1) * cell), h = (int) ((tr.maxCZ - tr.minCZ + 1) * cell);
            Render2D.rectOutline(ctx, x - 1, y - 1, w + 2, h + 2, 0xFF000000 | cfg.accentColor);
        }
        ctx.disableScissor();

        int cx = left + size / 2, cy = top + size / 2;
        double yaw = Math.toRadians(mc.gameRenderer.getCamera().getYaw());
        Projector.line2d(ctx, cx, cy, (float) (cx - Math.sin(yaw) * 9), (float) (cy + Math.cos(yaw) * 9), 1f, 0xFFFFFFFF);
        ctx.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);
        ctx.drawTextWithShadow(mc.textRenderer, "N", cx - 2, top + 2, 0xFF9A90B0);
        ctx.drawTextWithShadow(mc.textRenderer, areas.size() + " areas", left + 3, top + size - 10, 0xFF000000 | cfg.accentColor);
    }
}
