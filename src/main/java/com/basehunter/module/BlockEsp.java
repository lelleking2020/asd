package com.basehunter.module;

import com.basehunter.Config;
import com.basehunter.util.Projector;
import net.minecraft.block.entity.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;

/**
 * Block ESP: boxes (and optional tracers) on storage and other interesting block entities.
 * Block entities are sent with chunk data, so this is cheap and sees through walls.
 */
public final class BlockEsp {
    private BlockEsp() {}

    /** Defaults: storage that matters on anarchy gets boxes; the rarest/most valuable also get tracers. */
    public enum Target {
        SHULKER("Shulker boxes", true, true, 0xFF55FF),
        ENDER_CHEST("Ender chests", true, true, 0x9B4DFF),
        SPAWNER("Spawners", true, true, 0xFF3B3B),
        BEACON("Beacons", true, true, 0x3BE8FF),
        CHEST("Chests", true, false, 0xFFA024),
        BARREL("Barrels", true, false, 0xFFE83B),
        HOPPER("Hoppers", false, false, 0xAAAAAA),
        DISPENSER("Dispensers/droppers", false, false, 0x777777),
        FURNACE("Furnaces", false, false, 0xDDDDDD),
        BED("Beds", false, false, 0xFF6BD0);

        public final String title;
        public final boolean defaultEsp, defaultTracer;
        public final int defaultColor;

        Target(String title, boolean esp, boolean tracer, int color) {
            this.title = title;
            this.defaultEsp = esp;
            this.defaultTracer = tracer;
            this.defaultColor = color;
        }

        public Config.BlockTarget cfg() {
            return Config.INSTANCE.blockTargets.computeIfAbsent(name(),
                    k -> new Config.BlockTarget(defaultEsp, defaultTracer, defaultColor));
        }
    }

    public static void ensureDefaults() {
        for (Target t : Target.values()) t.cfg();
    }

    private record Found(BlockPos pos, Target target) {}

    private static List<Found> found = new ArrayList<>();
    private static int timer;

    public static Target classify(BlockEntity be) {
        if (be instanceof ShulkerBoxBlockEntity) return Target.SHULKER;
        if (be instanceof EnderChestBlockEntity) return Target.ENDER_CHEST;
        if (be instanceof MobSpawnerBlockEntity) return Target.SPAWNER;
        if (be instanceof BeaconBlockEntity) return Target.BEACON;
        if (be instanceof ChestBlockEntity) return Target.CHEST; // includes trapped chests
        if (be instanceof BarrelBlockEntity) return Target.BARREL;
        if (be instanceof HopperBlockEntity) return Target.HOPPER;
        if (be instanceof DispenserBlockEntity) return Target.DISPENSER; // includes droppers
        if (be instanceof AbstractFurnaceBlockEntity) return Target.FURNACE;
        if (be instanceof BedBlockEntity) return Target.BED;
        return null;
    }

    /** Refreshes the list of targets twice a second. */
    public static void tick() {
        Config cfg = Config.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld world = mc.world;
        if (!cfg.blockEspEnabled || world == null || mc.player == null) {
            found = new ArrayList<>();
            return;
        }
        if (++timer < 10) return;
        timer = 0;

        Vec3d me = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        double range2 = (double) cfg.blockEspRange * cfg.blockEspRange;
        int r = Math.min(mc.options.getViewDistance().getValue(), cfg.blockEspRange / 16 + 1);
        ChunkPos center = mc.player.getChunkPos();
        List<Found> list = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int cx = center.x + dx, cz = center.z + dz;
                if (!world.getChunkManager().isChunkLoaded(cx, cz)) continue;
                WorldChunk chunk = world.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    Target t = classify(be);
                    if (t == null || !t.cfg().esp) continue;
                    BlockPos p = be.getPos();
                    if (p.getSquaredDistance(me) > range2) continue;
                    list.add(new Found(p.toImmutable(), t));
                }
            }
        }
        list.sort((a, b) -> Double.compare(a.pos().getSquaredDistance(me), b.pos().getSquaredDistance(me)));
        if (list.size() > cfg.blockEspMax) list = new ArrayList<>(list.subList(0, cfg.blockEspMax));
        found = list;
    }

    public static void renderHud(DrawContext ctx, Projector proj) {
        Config cfg = Config.INSTANCE;
        if (!cfg.blockEspEnabled) return;
        Vec3d start = proj.forwardPoint(1.0);
        for (Found f : found) {
            Config.BlockTarget t = f.target().cfg();
            int rgb = t.color & 0xFFFFFF;
            BlockPos p = f.pos();
            double in = 0.06;
            proj.box(ctx, p.getX() + in, p.getY() + in, p.getZ() + in,
                    p.getX() + 1 - in, p.getY() + 1 - in, p.getZ() + 1 - in, 1.5f, 0xE0000000 | rgb);
            if (cfg.blockTracers && t.tracer) {
                proj.line3d(ctx, start.x, start.y, start.z,
                        p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 1f, 0xB0000000 | rgb);
            }
        }
    }
}
