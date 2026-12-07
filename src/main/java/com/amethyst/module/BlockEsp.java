package com.amethyst.module;

import com.amethyst.Config;
import com.amethyst.util.Projector;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.*;

/**
 * Block ESP for ANY block. Loaded chunks around you are scanned a few per tick
 * (palette check first, so chunks without your blocks cost almost nothing), and the
 * whole area is re-scanned continuously so placed/broken blocks show up within seconds.
 */
public final class BlockEsp {
    private BlockEsp() {}

    private static final int MAX_PER_CHUNK = 1024;

    private static final Map<Block, Config.BlockSel> ACTIVE = new HashMap<>();
    private static final Map<Long, List<BlockPos>> FOUND = new HashMap<>();
    private static List<Long> cycle = new ArrayList<>();
    private static int cursor;
    private static List<BlockPos> render = new ArrayList<>();
    private static int sortTimer;
    private static ClientWorld lastWorld;
    private static boolean dirty = true;

    // ------------------------------------------------------------------ selection

    public static LinkedHashMap<String, Config.BlockSel> defaultSelection() {
        LinkedHashMap<String, Config.BlockSel> m = new LinkedHashMap<>();
        for (Block b : Registries.BLOCK) {
            String p = Registries.BLOCK.getId(b).getPath();
            if (p.endsWith("shulker_box")) m.put("minecraft:" + p, new Config.BlockSel(0xFF55FF, true));
        }
        m.put("minecraft:ender_chest", new Config.BlockSel(0x9B6BFF, true));
        m.put("minecraft:spawner", new Config.BlockSel(0xFF3B3B, true));
        m.put("minecraft:beacon", new Config.BlockSel(0x3BE8FF, true));
        m.put("minecraft:chest", new Config.BlockSel(0xFFA024, false));
        m.put("minecraft:trapped_chest", new Config.BlockSel(0xFFA024, false));
        m.put("minecraft:barrel", new Config.BlockSel(0xFFE83B, false));
        return m;
    }

    public static boolean isSelected(Block b) {
        return Config.INSTANCE.blockSelection.containsKey(id(b));
    }

    public static void toggle(Block b) {
        Map<String, Config.BlockSel> sel = Config.INSTANCE.blockSelection;
        String id = id(b);
        if (sel.remove(id) == null) sel.put(id, new Config.BlockSel(0x9B6BFF, false));
        markDirty();
    }

    public static Config.BlockSel get(Block b) {
        return Config.INSTANCE.blockSelection.get(id(b));
    }

    public static String id(Block b) {
        return Registries.BLOCK.getId(b).toString();
    }

    private static Map<String, Block> byId;

    public static Block block(String id) {
        if (byId == null) {
            byId = new HashMap<>();
            for (Block b : Registries.BLOCK) byId.put(Registries.BLOCK.getId(b).toString(), b);
        }
        return byId.getOrDefault(id, Blocks.AIR);
    }

    /** Every block in the game except air, for the picker. */
    private static List<Block> all;

    public static List<Block> allBlocks() {
        if (all == null) {
            all = new ArrayList<>();
            for (Block b : Registries.BLOCK) {
                if (b == Blocks.AIR || b == Blocks.CAVE_AIR || b == Blocks.VOID_AIR) continue;
                all.add(b);
            }
        }
        return all;
    }

    /** Call after the selection changes: rebuilds the lookup and rescans. */
    public static void markDirty() {
        dirty = true;
    }

    private static void rebuild() {
        ACTIVE.clear();
        for (Map.Entry<String, Config.BlockSel> e : Config.INSTANCE.blockSelection.entrySet()) {
            Block b = block(e.getKey());
            if (b != Blocks.AIR) ACTIVE.put(b, e.getValue());
        }
        FOUND.clear();
        cursor = 0;
        dirty = false;
    }

    // ------------------------------------------------------------------ scanning

    public static void tick() {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld world = mc.world;
        if (world != lastWorld) {
            lastWorld = world;
            dirty = true;
        }
        if (!cfg.blockEspEnabled || world == null || mc.player == null) {
            render = new ArrayList<>();
            return;
        }
        if (dirty) rebuild();
        if (ACTIVE.isEmpty()) {
            render = new ArrayList<>();
            return;
        }

        // the cycle is every loaded chunk in range, nearest first; rebuilt each time it wraps
        if (cursor >= cycle.size()) {
            cycle = chunksInRange(mc, world);
            cursor = 0;
            Set<Long> keep = new HashSet<>(cycle);
            FOUND.keySet().removeIf(k -> !keep.contains(k));
        }
        int budget = Math.max(1, cfg.blockEspChunksPerTick);
        while (budget-- > 0 && cursor < cycle.size()) {
            long key = cycle.get(cursor++);
            int cx = ChunkPos.getPackedX(key), cz = ChunkPos.getPackedZ(key);
            if (!world.getChunkManager().isChunkLoaded(cx, cz)) { FOUND.remove(key); continue; }
            List<BlockPos> hits = scan(world.getChunk(cx, cz));
            if (hits.isEmpty()) FOUND.remove(key); else FOUND.put(key, hits);
        }

        if (++sortTimer >= 5) {
            sortTimer = 0;
            Vec3d me = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            double r2 = (double) cfg.blockEspRange * cfg.blockEspRange;
            List<BlockPos> list = new ArrayList<>();
            for (List<BlockPos> l : FOUND.values()) for (BlockPos p : l) if (p.getSquaredDistance(me) <= r2) list.add(p);
            list.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(me)));
            if (list.size() > cfg.blockEspMax) list = new ArrayList<>(list.subList(0, cfg.blockEspMax));
            render = list;
        }
    }

    private static List<Long> chunksInRange(MinecraftClient mc, ClientWorld world) {
        int r = Math.min(mc.options.getViewDistance().getValue(), Config.INSTANCE.blockEspRange / 16 + 1);
        ChunkPos c = mc.player.getChunkPos();
        List<long[]> withDist = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (!world.getChunkManager().isChunkLoaded(c.x + dx, c.z + dz)) continue;
                withDist.add(new long[]{ChunkPos.toLong(c.x + dx, c.z + dz), (long) dx * dx + (long) dz * dz});
            }
        }
        withDist.sort(Comparator.comparingLong(a -> a[1]));
        List<Long> out = new ArrayList<>(withDist.size());
        for (long[] a : withDist) out.add(a[0]);
        return out;
    }

    private static List<BlockPos> scan(WorldChunk chunk) {
        List<BlockPos> out = new ArrayList<>();
        ChunkSection[] sections = chunk.getSectionArray();
        int bottom = chunk.getBottomSectionCoord();
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection s = sections[i];
            if (s == null || s.isEmpty()) continue;
            if (!s.hasAny(st -> ACTIVE.containsKey(st.getBlock()))) continue;
            int by = (bottom + i) << 4;
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++)
                    for (int x = 0; x < 16; x++) {
                        if (ACTIVE.containsKey(s.getBlockState(x, y, z).getBlock())) {
                            out.add(new BlockPos(bx + x, by + y, bz + z));
                            if (out.size() >= MAX_PER_CHUNK) return out;
                        }
                    }
        }
        return out;
    }

    public static int foundCount() {
        int n = 0;
        for (List<BlockPos> l : FOUND.values()) n += l.size();
        return n;
    }

    // ------------------------------------------------------------------ rendering

    public static void renderHud(DrawContext ctx, Projector proj) {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.blockEspEnabled || mc.world == null) return;
        Vec3d start = proj.forwardPoint(1.0);
        for (BlockPos p : render) {
            Config.BlockSel sel = ACTIVE.get(mc.world.getBlockState(p).getBlock());
            if (sel == null) continue; // block was broken since the last scan
            int rgb = sel.color & 0xFFFFFF;
            double in = 0.04;
            proj.box(ctx, p.getX() + in, p.getY() + in, p.getZ() + in,
                    p.getX() + 1 - in, p.getY() + 1 - in, p.getZ() + 1 - in, 1.5f, 0xE0000000 | rgb);
            if (cfg.blockTracers && sel.tracer) {
                proj.line3d(ctx, start.x, start.y, start.z,
                        p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 1f, 0xB0000000 | rgb);
            }
        }
    }
}
