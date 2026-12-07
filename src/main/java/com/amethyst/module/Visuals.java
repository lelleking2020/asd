package com.amethyst.module;

import com.amethyst.AmethystClient;
import com.amethyst.Config;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;

/** Fullbright (client-side night vision) and hold-to-zoom. */
public final class Visuals {
    private Visuals() {}

    /** Amplifier used to recognise our own night vision so we never remove a real potion. */
    private static final int MARKER = 42;

    private static boolean zooming;
    private static int savedFov;
    private static boolean savedSmooth;

    public static void tick(MinecraftClient mc) {
        Config cfg = Config.INSTANCE;
        if (mc.player == null) {
            zooming = false;
            return;
        }

        // ---- fullbright ----
        StatusEffectInstance nv = mc.player.getStatusEffect(StatusEffects.NIGHT_VISION);
        if (cfg.fullbright) {
            if (nv == null || (nv.getAmplifier() == MARKER && nv.getDuration() < 400)) {
                mc.player.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 1200, MARKER, false, false, false));
            }
        } else if (nv != null && nv.getAmplifier() == MARKER) {
            mc.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
        }

        // ---- zoom (hold) ----
        boolean held = AmethystClient.ZOOM.isPressed() && mc.currentScreen == null;
        if (held && !zooming) {
            savedFov = mc.options.getFov().getValue();
            savedSmooth = mc.options.smoothCameraEnabled;
            mc.options.getFov().setValue(Math.max(30, Math.min(110, cfg.zoomFov)));
            if (cfg.zoomSmooth) mc.options.smoothCameraEnabled = true;
            zooming = true;
        } else if (!held && zooming) {
            mc.options.getFov().setValue(savedFov);
            mc.options.smoothCameraEnabled = savedSmooth;
            zooming = false;
        }
    }

    public static boolean isZooming() { return zooming; }
}
