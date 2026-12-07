package com.amethyst;

import com.amethyst.gui.ClickGui;
import com.amethyst.module.BlockEsp;
import com.amethyst.module.Esp;
import com.amethyst.module.Freecam;
import com.amethyst.module.Notifications;
import com.amethyst.module.Spotify;
import com.amethyst.module.Visuals;
import com.amethyst.module.SusChunks;
import com.amethyst.util.Projector;
import com.amethyst.util.Render2D;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

public class AmethystClient implements ClientModInitializer {
    public static final String MOD_ID = "amethyst";
    public static final Logger LOGGER = LoggerFactory.getLogger("Amethyst");

    private static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));

    // All rebindable in the Amethyst menu (Settings > Keybinds) or vanilla Controls
    public static KeyBinding MENU, ESP, BLOCK_ESP, TRACERS, SUS, RADAR, FREECAM, FREECAM_SWITCH,
            FREECAM_FASTER, FREECAM_SLOWER, CLEAR, ZOOM, FULLBRIGHT, SPOTIFY;

    private static final Projector PROJECTOR = new Projector();

    @Override
    public void onInitializeClient() {
        Config.load();
        SusChunks.initWeights();

        MENU = key("menu", GLFW.GLFW_KEY_RIGHT_CONTROL);
        ESP = key("esp", GLFW.GLFW_KEY_J);
        BLOCK_ESP = key("block_esp", GLFW.GLFW_KEY_I);
        TRACERS = key("tracers", InputUtil.UNKNOWN_KEY.getCode());
        SUS = key("sus", GLFW.GLFW_KEY_K);
        RADAR = key("radar", InputUtil.UNKNOWN_KEY.getCode());
        FREECAM = key("freecam", GLFW.GLFW_KEY_U);
        FREECAM_SWITCH = key("freecam_switch", GLFW.GLFW_KEY_N);
        FREECAM_FASTER = key("freecam_faster", GLFW.GLFW_KEY_EQUAL);
        FREECAM_SLOWER = key("freecam_slower", GLFW.GLFW_KEY_MINUS);
        CLEAR = key("clear", InputUtil.UNKNOWN_KEY.getCode());
        ZOOM = key("zoom", GLFW.GLFW_KEY_Z);
        FULLBRIGHT = key("fullbright", InputUtil.UNKNOWN_KEY.getCode());
        SPOTIFY = key("spotify", InputUtil.UNKNOWN_KEY.getCode());

        ClientTickEvents.START_CLIENT_TICK.register(mc -> Freecam.freezePlayerInput());
        ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> SusChunks.onChunkLoad(chunk));
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> SusChunks.onChunkUnload(chunk));

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.of(MOD_ID, "overlay"), AmethystClient::renderHud);

        LOGGER.info("Amethyst loaded");
    }

    private static KeyBinding key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key." + MOD_ID + "." + name, InputUtil.Type.KEYSYM, code, CATEGORY));
    }

    private void onEndTick(MinecraftClient mc) {
        Config cfg = Config.INSTANCE;
        boolean changed = false;

        while (MENU.wasPressed()) if (mc.currentScreen == null) mc.setScreen(new ClickGui());
        while (ESP.wasPressed()) { cfg.espEnabled = !cfg.espEnabled; toast(mc, "Entity ESP", cfg.espEnabled); changed = true; }
        while (BLOCK_ESP.wasPressed()) { cfg.blockEspEnabled = !cfg.blockEspEnabled; toast(mc, "Block ESP", cfg.blockEspEnabled); changed = true; }
        while (TRACERS.wasPressed()) { cfg.espTracers = !cfg.espTracers; toast(mc, "Tracers", cfg.espTracers); changed = true; }
        while (SUS.wasPressed()) { cfg.susEnabled = !cfg.susEnabled; toast(mc, "Sus Chunks", cfg.susEnabled); changed = true; }
        while (RADAR.wasPressed()) { cfg.radarEnabled = !cfg.radarEnabled; toast(mc, "Radar", cfg.radarEnabled); changed = true; }
        while (FREECAM.wasPressed()) { Freecam.toggle(); toast(mc, "Freecam", Freecam.isActive()); }
        while (FULLBRIGHT.wasPressed()) { cfg.fullbright = !cfg.fullbright; toast(mc, "Fullbright", cfg.fullbright); changed = true; }
        while (SPOTIFY.wasPressed()) { cfg.spotifyEnabled = !cfg.spotifyEnabled; toast(mc, "Spotify", cfg.spotifyEnabled); changed = true; }
        while (CLEAR.wasPressed()) { SusChunks.clear(); msg(mc, "§fSus chunk cache cleared"); }
        while (FREECAM_SWITCH.wasPressed()) {
            if (Freecam.isActive()) {
                Freecam.switchControl();
                Notifications.push("Freecam", cfg.freecamControlPlayer ? "Controls: player (walk around)" : "Controls: camera (fly)", Notifications.Type.INFO);
            }
        }
        if (Freecam.isActive()) {
            while (FREECAM_FASTER.wasPressed()) { Freecam.changeSpeed(1.25f); speedMsg(mc); }
            while (FREECAM_SLOWER.wasPressed()) { Freecam.changeSpeed(0.8f); speedMsg(mc); }
        }

        if (changed) Config.save();
        Freecam.tick();
        SusChunks.tick();
        BlockEsp.tick();
        Visuals.tick(mc);
        Spotify.tick();
        Notifications.tick(mc);
    }

    private static void toast(MinecraftClient mc, String what, boolean on) {
        if (Config.INSTANCE.notifyEnabled) Notifications.module(what, on);
        else msg(mc, "§f" + what + " " + (on ? "§aON" : "§7OFF"));
    }

    private static void msg(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal("§d◆ Amethyst §8» " + s), true);
    }

    private static void speedMsg(MinecraftClient mc) {
        msg(mc, String.format("§fFreecam speed §d%.2f", Config.INSTANCE.freecamSpeed));
    }

    private static long lastFrame;

    // ================================================================== HUD

    private static void renderHud(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;
        float tickDelta = tickCounter.getTickProgress(false);
        PROJECTOR.setup(ctx);
        SusChunks.renderHud(ctx, PROJECTOR);
        BlockEsp.renderHud(ctx, PROJECTOR);
        Esp.renderHud(ctx, PROJECTOR, tickDelta);
        drawWatermark(ctx, mc);
        long now = net.minecraft.util.Util.getMeasuringTimeMs();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        Spotify.render(ctx, dt);
        Notifications.render(ctx);
    }

    private static void drawWatermark(DrawContext ctx, MinecraftClient mc) {
        Config c = Config.INSTANCE;
        int acc = c.accentColor;
        int y = 4;
        if (c.hudWatermark) {
            ServerInfo server = mc.getCurrentServerEntry();
            String info = mc.getCurrentFps() + " fps  §8|  §7" + (server != null ? server.address : "singleplayer");
            int w = 50 + mc.textRenderer.getWidth(info) + 10;
            Render2D.roundRect(ctx, 4, y, w, 16, 5, 0xD0120E1A);
            Render2D.roundRect(ctx, 4, y + 15, w, 1, 0, Render2D.withAlpha(acc, 0xC0));
            Render2D.gem(ctx, 12, y + 8, 9, acc);
            ctx.drawTextWithShadow(mc.textRenderer, "Amethyst", 19, y + 4, 0xFF000000 | acc);
            ctx.drawTextWithShadow(mc.textRenderer, info, 19 + mc.textRenderer.getWidth("Amethyst") + 6, y + 4, 0xFFB8B0C6);
            y += 20;
        }
        if (c.hudModuleList) {
            List<String> on = new ArrayList<>();
            if (c.espEnabled) on.add("Entity ESP");
            if (c.blockEspEnabled) on.add("Block ESP");
            if (c.susEnabled) on.add("Sus Chunks §7" + SusChunks.getAreas().size());
            if (Freecam.isActive()) on.add("Freecam §7" + (c.freecamControlPlayer ? "player" : "camera"));
            if (c.susEnabled && c.radarEnabled) on.add("Radar");
            if (c.fullbright) on.add("Fullbright");
            if (c.spotifyEnabled) on.add("Spotify");
            if (Visuals.isZooming()) on.add("Zoom");
            on.sort((a, b) -> mc.textRenderer.getWidth(b) - mc.textRenderer.getWidth(a));
            for (String s : on) {
                int w = mc.textRenderer.getWidth(s) + 8;
                ctx.fill(4, y, 4 + w, y + 11, 0xA0120E1A);
                ctx.fill(4, y, 6, y + 11, 0xFF000000 | acc);
                ctx.drawTextWithShadow(mc.textRenderer, s, 9, y + 2, 0xFFEDE8F5);
                y += 11;
            }
        }
    }
}
