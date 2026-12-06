package com.basehunter;

import com.basehunter.gui.SettingsScreen;
import com.basehunter.module.BlockEsp;
import com.basehunter.module.Esp;
import com.basehunter.module.Freecam;
import com.basehunter.module.SusChunks;
import com.basehunter.util.Projector;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BasehunterClient implements ClientModInitializer {
    public static final String MOD_ID = "basehunter";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));

    // All defaults can be changed in Options > Controls > Key Binds > Basehunter
    public static KeyBinding MENU, ESP, BLOCK_ESP, TRACERS, SUS, RADAR, FREECAM, FREECAM_FASTER, FREECAM_SLOWER, CLEAR;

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
        FREECAM_FASTER = key("freecam_faster", GLFW.GLFW_KEY_EQUAL);
        FREECAM_SLOWER = key("freecam_slower", GLFW.GLFW_KEY_MINUS);
        CLEAR = key("clear", InputUtil.UNKNOWN_KEY.getCode());

        ClientTickEvents.START_CLIENT_TICK.register(mc -> Freecam.freezePlayerInput());
        ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> SusChunks.onChunkLoad(chunk));
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> SusChunks.onChunkUnload(chunk));

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.of(MOD_ID, "overlay"), BasehunterClient::renderHud);

        LOGGER.info("Basehunter loaded");
    }

    private static KeyBinding key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key." + MOD_ID + "." + name, InputUtil.Type.KEYSYM, code, CATEGORY));
    }

    private void onEndTick(MinecraftClient mc) {
        Config cfg = Config.INSTANCE;
        boolean changed = false;

        while (MENU.wasPressed()) mc.setScreen(new SettingsScreen(mc.currentScreen));
        while (ESP.wasPressed()) { cfg.espEnabled = !cfg.espEnabled; toast(mc, "ESP", cfg.espEnabled); changed = true; }
        while (BLOCK_ESP.wasPressed()) { cfg.blockEspEnabled = !cfg.blockEspEnabled; toast(mc, "Block ESP", cfg.blockEspEnabled); changed = true; }
        while (TRACERS.wasPressed()) { cfg.espTracers = !cfg.espTracers; toast(mc, "Tracers", cfg.espTracers); changed = true; }
        while (SUS.wasPressed()) { cfg.susEnabled = !cfg.susEnabled; toast(mc, "Sus chunks", cfg.susEnabled); changed = true; }
        while (RADAR.wasPressed()) { cfg.susRadar = !cfg.susRadar; toast(mc, "Radar", cfg.susRadar); changed = true; }
        while (FREECAM.wasPressed()) { Freecam.toggle(); toast(mc, "Freecam", Freecam.isActive()); }
        while (CLEAR.wasPressed()) { SusChunks.clear(); if (mc.player != null) mc.player.sendMessage(Text.literal("§c[Basehunter] §fsus chunk cache cleared"), true); }
        // speed keys only do something while flying, so they don't fight other binds
        if (Freecam.isActive()) {
            while (FREECAM_FASTER.wasPressed()) { Freecam.changeSpeed(1.25f); speedMsg(mc); }
            while (FREECAM_SLOWER.wasPressed()) { Freecam.changeSpeed(0.8f); speedMsg(mc); }
        }

        if (changed) Config.save();
        Freecam.tick();
        SusChunks.tick();
        BlockEsp.tick();
    }

    private static void toast(MinecraftClient mc, String what, boolean on) {
        if (mc.player != null) {
            mc.player.sendMessage(Text.literal("§c[Basehunter] §f" + what + ": " + (on ? "§aON" : "§7OFF")), true);
        }
    }

    private static void speedMsg(MinecraftClient mc) {
        if (mc.player != null) {
            mc.player.sendMessage(Text.literal(String.format("§c[Basehunter] §fFreecam speed: %.2f", Config.INSTANCE.freecamSpeed)), true);
        }
    }

    private static void renderHud(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;
        float tickDelta = tickCounter.getTickProgress(false);
        PROJECTOR.setup(ctx);
        SusChunks.renderHud(ctx, PROJECTOR);
        BlockEsp.renderHud(ctx, PROJECTOR);
        Esp.renderHud(ctx, PROJECTOR, tickDelta);

        if (Config.INSTANCE.hudStatus) {
            Config c = Config.INSTANCE;
            String s = "§cBasehunter §7| " + flag("ESP", c.espEnabled) + " " + flag("BLOCKS", c.blockEspEnabled) + " " + flag("SUS", c.susEnabled)
                    + " " + flag("FREECAM", Freecam.isActive());
            ctx.drawTextWithShadow(mc.textRenderer, s, 4, 4, 0xFFFFFFFF);
        }
    }

    private static String flag(String name, boolean on) {
        return (on ? "§a" : "§8") + name;
    }
}
