package com.basehunter.module;

import com.basehunter.Config;
import com.basehunter.util.Projector;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.*;

/**
 * Scans loaded chunks for evidence of players and turns it into a
 * "how likely is there a base here" percentage.
 *
 * Two kinds of evidence (each a {@link SusFlag} you can toggle and weight):
 *  - placed blocks/entities (storage, beds, redstone, signs ...)
 *  - "loaded for a long time" signs: rotated deepslate, kelp grown past worldgen age,
 *    amethyst geodes with more clusters than buds, mature crops, and optionally old pre-1.17 chunks.
 *
 * Score = sum of (base weight x flag weight%).  Probability = 1 - e^(-score / sensitivity).
 */
public final class SusChunks {
    private SusChunks() {}

    public record Result(int chunkX, int chunkZ, float score, float probability, int avgY,
                         String reasons, long scannedAt) {}

    /** A plain "this block is suspicious" entry. */
    private record Entry(SusFlag flag, float weight, String label) {}

    private static final Map<Block, Entry> ENTRIES = new HashMap<>();
    private static final Map<Long, Result> RESULTS = new HashMap<>();
    private static final LinkedHashSet<Long> QUEUE = new LinkedHashSet<>();
    private static ClientWorld lastWorld;
    private static int requeueTimer;

    // per-scan cache of flag settings (avoids map lookups in the hot loop)
    private static final boolean[] ON = new boolean[SusFlag.values().length];
    private static final float[] MULT = new float[SusFlag.values().length];

    // tuning for the "long loaded" checks
    private static final float W_ROTATED_DEEPSLATE = 2.0f;  // per block
    private static final float W_GROWN_KELP = 0.4f;         // per grown kelp top
    private static final float W_GROWN_AMETHYST = 0.8f;     // per cluster above the natural ratio
    private static final float W_GROWN_CROP = 0.25f;        // per mature crop
    private static final float W_OLD_CHUNK = 6.0f;          // flat, once per chunk

    // ------------------------------------------------------------------ weights

    public static void initWeights() {
        ENTRIES.clear();
        for (Block b : Registries.BLOCK) {
            Identifier id = Registries.BLOCK.getId(b);
            if (!id.getNamespace().equals("minecraft")) continue;
            Entry e = classify(id.getPath());
            if (e != null) ENTRIES.put(b, e);
        }
    }

    private static Entry e(SusFlag f, float w, String label) { return new Entry(f, w, label); }

    private static Entry classify(String p) {
        // shulkers & ender chests
        if (p.endsWith("shulker_box")) return e(SusFlag.SHULKERS, 10f, "shulkers");
        if (p.equals("ender_chest")) return e(SusFlag.SHULKERS, 6f, "ender chests");
        // storage
        if (p.equals("chest") || p.equals("trapped_chest")) return e(SusFlag.STORAGE, 3f, "chests");
        if (p.equals("hopper")) return e(SusFlag.STORAGE, 3f, "hoppers");
        if (p.equals("barrel")) return e(SusFlag.STORAGE, 2f, "barrels");
        if (p.equals("dropper") || p.equals("dispenser")) return e(SusFlag.STORAGE, 1.5f, "droppers");
        // valuables
        if (p.equals("beacon")) return e(SusFlag.VALUABLES, 15f, "beacons");
        if (p.equals("netherite_block")) return e(SusFlag.VALUABLES, 8f, "netherite blocks");
        if (p.equals("conduit")) return e(SusFlag.VALUABLES, 6f, "conduits");
        if (p.equals("diamond_block")) return e(SusFlag.VALUABLES, 5f, "diamond blocks");
        if (p.equals("emerald_block")) return e(SusFlag.VALUABLES, 4f, "emerald blocks");
        if (p.equals("iron_block") || p.equals("gold_block")) return e(SusFlag.VALUABLES, 2f, "ore blocks");
        // beds & anchors
        if (p.equals("respawn_anchor")) return e(SusFlag.BEDS, 6f, "respawn anchors");
        if (p.endsWith("_bed")) return e(SusFlag.BEDS, 1.25f, "beds"); // two halves per bed
        // utility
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
            return e(SusFlag.UTILITY, 0.3f, p.replace('_', ' ')); // villages have these too
        // redstone
        if (p.equals("comparator") || p.equals("observer") || p.equals("sticky_piston")) return e(SusFlag.REDSTONE, 1.5f, "redstone");
        if (p.equals("repeater") || p.equals("piston") || p.equals("slime_block") || p.equals("honey_block")
                || p.equals("tnt") || p.equals("target") || p.equals("daylight_detector") || p.equals("redstone_lamp")
                || p.equals("redstone_torch") || p.equals("redstone_wall_torch")) return e(SusFlag.REDSTONE, 1f, "redstone");
        if (p.equals("note_block") || p.equals("powered_rail")) return e(SusFlag.REDSTONE, 0.5f, "redstone");
        if (p.equals("redstone_wire")) return e(SusFlag.REDSTONE, 0.3f, "redstone");
        if (p.equals("rail")) return e(SusFlag.REDSTONE, 0.1f, "rails"); // mineshafts have rails
        // signs & banners
        if (p.endsWith("_banner")) return e(SusFlag.SIGNS, 2.5f, "banners");
        if (p.endsWith("_sign")) return e(SusFlag.SIGNS, 1.5f, "signs"); // covers wall/hanging signs
        // build blocks
        if (p.endsWith("_glazed_terracotta")) return e(SusFlag.BUILDING, 0.5f, "terracotta");
        if (p.endsWith("_concrete")) return e(SusFlag.BUILDING, 0.4f, "concrete");
        if (p.endsWith("_concrete_powder")) return e(SusFlag.BUILDING, 0.3f, "concrete");
        if (p.endsWith("_stained_glass") || p.endsWith("_stained_glass_pane")) return e(SusFlag.BUILDING, 0.3f, "glass");
        if (p.equals("quartz_block") || p.equals("quartz_bricks") || p.equals("smooth_quartz") || p.equals("quartz_pillar"))
            return e(SusFlag.BUILDING, 0.3f, "quartz");
        if (p.endsWith("_wool") || p.endsWith("_carpet")) return e(SusFlag.BUILDING, 0.2f, "wool");
        if (p.equals("glass")) return e(SusFlag.BUILDING, 0.2f, "glass");
        if (p.equals("glass_pane")) return e(SusFlag.BUILDING, 0.1f, "glass");
        // portals & obsidian
        if (p.equals("obsidian")) return e(SusFlag.PORTALS, 0.6f, "obsidian");
        if (p.equals("nether_portal")) return e(SusFlag.PORTALS, 0.4f, "portal");
        // lights
        if (p.equals("jack_o_lantern")) return e(SusFlag.LIGHTS, 0.5f, "lights");
        if (p.equals("torch") || p.equals("wall_torch") || p.equals("soul_torch") || p.equals("soul_wall_torch"))
            return e(SusFlag.LIGHTS, 0.3f, "torches");
        if (p.equals("lantern") || p.equals("soul_lantern")) return e(SusFlag.LIGHTS, 0.2f, "lights");
        // natural structure dampeners (negative)
        if (p.equals("bell")) return e(SusFlag.DAMPENERS, -3f, null);     // villages
        if (p.equals("spawner")) return e(SusFlag.DAMPENERS, -4f, null);  // dungeons, mineshafts
        if (p.equals("cobweb")) return e(SusFlag.DAMPENERS, -0.2f, null); // mineshafts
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

    /** Fast check used against each section's palette before scanning it. */
    private static boolean interesting(BlockState s) {
        Entry e = ENTRIES.get(s.getBlock());
        if (e != null) return on(e.flag());
        if (s.isOf(Blocks.DEEPSLATE)) return on(SusFlag.ROTATED_DEEPSLATE) && s.get(Properties.AXIS) != Direction.Axis.Y;
        if (s.isOf(Blocks.KELP)) return on(SusFlag.GROWN_KELP) && s.get(Properties.AGE_25) >= 24;
        if (isAmethyst(s)) return on(SusFlag.GROWN_AMETHYST);
        if (on(SusFlag.GROWN_CROPS) && isMatureCrop(s)) return true;
        return false;
    }

    // ------------------------------------------------------------------ lifecycle

    public static void onChunkLoad(WorldChunk chunk) {
        QUEUE.add(chunk.getPos().toLong());
    }

    public static void onChunkUnload(WorldChunk chunk) {
        long key = chunk.getPos().toLong();
        QUEUE.remove(key);
        if (!Config.INSTANCE.susRememberUnloaded) RESULTS.remove(key);
    }

    /** Forget everything; nearby loaded chunks get re-queued automatically within 2 seconds. */
    public static void clear() {
        RESULTS.clear();
        QUEUE.clear();
        requeueTimer = 40;
    }

    public static void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld world = mc.world;
        if (world != lastWorld) {
            clear();
            lastWorld = world;
        }
        if (world == null || mc.player == null || !Config.INSTANCE.susEnabled) return;

        // periodically re-queue nearby loaded chunks whose scan is stale (bases get built/changed)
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

        for (SusFlag f : SusFlag.values()) {
            Config.Flag c = f.cfg();
            ON[f.ordinal()] = c.enabled;
            MULT[f.ordinal()] = c.weight / 100f;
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

        // keep memory bounded
        if (RESULTS.size() > 4000) {
            RESULTS.values().removeIf(r -> r.probability() * 100 < Config.INSTANCE.susThresholdPercent);
        }
    }

    // ------------------------------------------------------------------ scanning

    private static final class Tally {
        float score;
        double ySum, yWeight;
        final Map<String, Integer> counts = new HashMap<>();

        void add(float w, double y, String label) {
            score += w;
            if (w > 0) {
                ySum += y * w;
                yWeight += w;
                if (label != null) counts.merge(label, 1, Integer::sum);
            }
        }
    }

    private static void scan(ClientWorld world, WorldChunk chunk) {
        ChunkPos pos = chunk.getPos();
        Tally t = new Tally();
        int clusters = 0, buds = 0;
        double amethystY = 0;
        boolean overworld = world.getRegistryKey() == World.OVERWORLD;
        int stoneSectionsAbove0 = 0;
        boolean copperAbove0 = false;

        ChunkSection[] sections = chunk.getSectionArray();
        int bottomSection = chunk.getBottomSectionCoord();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            if (section == null || section.isEmpty()) continue;
            int baseY = (bottomSection + i) << 4;

            // old-chunk check: pre-1.17 terrain above y=0 has stone but never copper ore
            if (overworld && on(SusFlag.OLD_CHUNKS) && baseY >= 0 && baseY < 96) {
                if (section.hasAny(s -> s.isOf(Blocks.STONE))) stoneSectionsAbove0++;
                if (section.hasAny(s -> s.isOf(Blocks.COPPER_ORE))) copperAbove0 = true;
            }

            if (!section.hasAny(SusChunks::interesting)) continue; // fast palette check
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState s = section.getBlockState(lx, ly, lz);
                        if (!interesting(s)) continue;
                        int y = baseY + ly;
                        Entry e = ENTRIES.get(s.getBlock());
                        if (e != null) {
                            float w = e.weight() * mult(e.flag());
                            // only count labels for things that matter, so reasons stay readable
                            t.add(w, y, e.weight() >= 1f ? e.label() : null);
                        } else if (s.isOf(Blocks.DEEPSLATE)) {
                            t.add(W_ROTATED_DEEPSLATE * mult(SusFlag.ROTATED_DEEPSLATE), y, "rotated deepslate");
                        } else if (s.isOf(Blocks.KELP)) {
                            t.add(W_GROWN_KELP * mult(SusFlag.GROWN_KELP), y, "grown kelp");
                        } else if (isAmethyst(s)) {
                            if (s.isOf(Blocks.AMETHYST_CLUSTER)) clusters++; else buds++;
                            amethystY += y;
                        } else {
                            t.add(W_GROWN_CROP * mult(SusFlag.GROWN_CROPS), y, "grown crops");
                        }
                    }
                }
            }
        }

        // Geodes generate clusters and the 3 bud sizes in roughly equal numbers, so naturally
        // clusters < buds. Every cluster beyond that means buds grew while the chunk was loaded.
        if (on(SusFlag.GROWN_AMETHYST)) {
            int grown = clusters - buds;
            if (grown > 0) {
                float w = grown * W_GROWN_AMETHYST * mult(SusFlag.GROWN_AMETHYST);
                double avg = amethystY / Math.max(1, clusters + buds);
                t.score += w;
                t.ySum += avg * w;
                t.yWeight += w;
                t.counts.merge("grown amethyst", grown, Integer::sum);
            }
        }

        if (overworld && on(SusFlag.OLD_CHUNKS) && stoneSectionsAbove0 >= 3 && !copperAbove0) {
            t.score += W_OLD_CHUNK * mult(SusFlag.OLD_CHUNKS);
            t.counts.merge("old chunk", 1, Integer::sum);
        }

        // entities that almost only exist in player builds
        if (on(SusFlag.ENTITIES)) {
            int minX = pos.getStartX(), minZ = pos.getStartZ();
            Box box = new Box(minX, world.getBottomY(), minZ, minX + 16, world.getTopYInclusive() + 1, minZ + 16);
            for (Entity en : world.getEntitiesByClass(Entity.class, box,
                    x -> x instanceof ItemFrameEntity || x instanceof ArmorStandEntity || x instanceof EndCrystalEntity)) {
                float base = en instanceof EndCrystalEntity ? 5f : en instanceof ArmorStandEntity ? 3f : 2f;
                String label = en instanceof EndCrystalEntity ? "crystals" : en instanceof ArmorStandEntity ? "armor stands" : "item frames";
                t.add(base * mult(SusFlag.ENTITIES), en.getY(), label);
            }
        }

        float score = Math.max(0f, t.score);
        float prob = (float) (1.0 - Math.exp(-score / Math.max(1, Config.INSTANCE.susSensitivity)));
        int avgY = t.yWeight > 0 ? (int) Math.round(t.ySum / t.yWeight) : 64;

        StringBuilder reasons = new StringBuilder();
        t.counts.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue())
                .limit(3)
                .forEach(en -> {
                    if (!reasons.isEmpty()) reasons.append(", ");
                    if (en.getKey().equals("old chunk")) reasons.append("old chunk");
                    else reasons.append(en.getValue()).append(' ').append(en.getKey());
                });

        RESULTS.put(pos.toLong(), new Result(pos.x, pos.z, score, prob, avgY, reasons.toString(), System.currentTimeMillis()));
    }

    // ------------------------------------------------------------------ rendering

    private static List<Result> visible() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Config cfg = Config.INSTANCE;
        double maxD2 = (double) cfg.susMaxDistance * cfg.susMaxDistance;
        double px = mc.player.getX(), pz = mc.player.getZ();
        List<Result> list = new ArrayList<>();
        for (Result r : RESULTS.values()) {
            if (r.probability() * 100f < cfg.susThresholdPercent) continue;
            double dx = r.chunkX() * 16 + 8 - px, dz = r.chunkZ() * 16 + 8 - pz;
            if (dx * dx + dz * dz > maxD2) continue;
            list.add(r);
        }
        list.sort((a, b) -> Float.compare(b.probability(), a.probability()));
        if (list.size() > cfg.susMaxShown) return list.subList(0, cfg.susMaxShown);
        return list;
    }

    public static int colorFor(float prob, int alpha) {
        // yellow -> orange -> red as the probability rises
        int g = (int) (200 * (1f - prob));
        return (alpha << 24) | (0xFF << 16) | (Math.max(0, g) << 8) | 0x20;
    }

    public static void renderHud(DrawContext ctx, Projector proj) {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.susEnabled || mc.world == null || mc.player == null) return;
        List<Result> list = visible();
        if (cfg.susWorldSquares) {
            for (Result r : list) drawWorldSquare(ctx, proj, r);
        }
        if (cfg.susRadar) drawRadar(ctx, list);
    }

    private static void drawWorldSquare(DrawContext ctx, Projector proj, Result r) {
        MinecraftClient mc = MinecraftClient.getInstance();
        double x0 = r.chunkX() * 16, z0 = r.chunkZ() * 16, x1 = x0 + 16, z1 = z0 + 16;
        double y = r.avgY() + 0.05;
        int edge = colorFor(r.probability(), 0xE0);
        float t = 2.5f;
        proj.line3d(ctx, x0, y, z0, x1, y, z0, t, edge);
        proj.line3d(ctx, x1, y, z0, x1, y, z1, t, edge);
        proj.line3d(ctx, x1, y, z1, x0, y, z1, t, edge);
        proj.line3d(ctx, x0, y, z1, x0, y, z0, t, edge);
        // inner ring makes it read as a filled square from a distance
        double in = 2.0;
        int inner = colorFor(r.probability(), 0x60);
        proj.line3d(ctx, x0 + in, y, z0 + in, x1 - in, y, z0 + in, t, inner);
        proj.line3d(ctx, x1 - in, y, z0 + in, x1 - in, y, z1 - in, t, inner);
        proj.line3d(ctx, x1 - in, y, z1 - in, x0 + in, y, z1 - in, t, inner);
        proj.line3d(ctx, x0 + in, y, z1 - in, x0 + in, y, z0 + in, t, inner);

        float[] s = proj.project(x0 + 8, y + 1.5, z0 + 8);
        if (s == null) return;
        int pct = Math.round(r.probability() * 100);
        String title = "BASE " + pct + "%";
        String sub = Config.INSTANCE.susShowReasons && !r.reasons().isEmpty() ? r.reasons() : null;
        int w1 = mc.textRenderer.getWidth(title);
        int w2 = sub == null ? 0 : mc.textRenderer.getWidth(sub);
        int w = Math.max(w1, w2);
        int x = (int) s[0], yy = (int) s[1];
        int h = sub == null ? 12 : 22;
        ctx.fill(x - w / 2 - 4, yy - 2, x + w / 2 + 4, yy + h, 0xB0100000);
        ctx.fill(x - w / 2 - 4, yy - 2, x + w / 2 + 4, yy - 1, edge);
        ctx.drawTextWithShadow(mc.textRenderer, title, x - w1 / 2, yy + 1, colorFor(r.probability(), 0xFF));
        if (sub != null) ctx.drawTextWithShadow(mc.textRenderer, sub, x - w2 / 2, yy + 11, 0xFFDDDDDD);
    }

    private static void drawRadar(DrawContext ctx, List<Result> list) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Config cfg = Config.INSTANCE;
        int size = cfg.radarSize;
        int range = Math.max(2, cfg.radarRangeChunks);
        int left = ctx.getScaledWindowWidth() - size - 6, top = 6;
        float cell = size / (range * 2f + 1f);

        ctx.fill(left - 1, top - 1, left + size + 1, top + size + 1, 0xFF7A1010);
        ctx.fill(left, top, left + size, top + size, 0xA0000000);

        ChunkPos me = mc.player.getChunkPos();
        for (Result r : list) {
            int dx = r.chunkX() - me.x, dz = r.chunkZ() - me.z;
            if (Math.abs(dx) > range || Math.abs(dz) > range) continue;
            int x = left + (int) ((dx + range) * cell);
            int y = top + (int) ((dz + range) * cell);
            ctx.fill(x, y, x + Math.max(2, (int) cell), y + Math.max(2, (int) cell),
                    colorFor(r.probability(), 0x50 + (int) (0xAF * r.probability())));
        }
        // player marker + facing tick
        int cxp = left + size / 2, cyp = top + size / 2;
        ctx.fill(cxp - 1, cyp - 1, cxp + 2, cyp + 2, 0xFFFFFFFF);
        double yaw = Math.toRadians(mc.gameRenderer.getCamera().getYaw());
        Projector.line2d(ctx, cxp, cyp, (float) (cxp - Math.sin(yaw) * 8), (float) (cyp + Math.cos(yaw) * 8), 1f, 0xFFFFFFFF);
        ctx.drawTextWithShadow(mc.textRenderer, "N", cxp - 2, top + 2, 0xFFAAAAAA);
        String count = list.size() + " sus";
        ctx.drawTextWithShadow(mc.textRenderer, count, left + 3, top + size - 10, 0xFFFF5555);
    }
}
