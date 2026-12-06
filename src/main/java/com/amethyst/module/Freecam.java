package com.amethyst.module;

import com.amethyst.Config;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side freecam with two control modes (switch with the "Freecam: switch control" key):
 *  - CAMERA: movement keys fly the camera, your player stands still (server sees nothing).
 *  - PLAYER: movement keys walk your real player while the camera stays where you left it
 *            (or follows you, if "camera follows" is on). Mouse turns the player so you can mine/aim.
 */
public final class Freecam {
    private static boolean active;
    private static double x, y, z, prevX, prevY, prevZ;
    private static float yaw, pitch;
    private static boolean savedCulling = true;
    private static Vec3d lastPlayerPos;

    private Freecam() {}

    public static boolean isActive() { return active; }

    public static boolean controllingPlayer() { return active && Config.INSTANCE.freecamControlPlayer; }

    public static void toggle() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        if (!active) {
            Camera cam = mc.gameRenderer.getCamera();
            Vec3d p = cam.getCameraPos();
            x = prevX = p.x; y = prevY = p.y; z = prevZ = p.z;
            yaw = cam.getYaw(); pitch = cam.getPitch();
            savedCulling = mc.chunkCullingEnabled;
            mc.chunkCullingEnabled = false; // avoids holes when the camera is inside blocks
            lastPlayerPos = playerPos(mc);
            active = true;
        } else {
            disable();
        }
    }

    public static void disable() {
        if (!active) return;
        active = false;
        MinecraftClient.getInstance().chunkCullingEnabled = savedCulling;
    }

    public static void switchControl() {
        Config cfg = Config.INSTANCE;
        cfg.freecamControlPlayer = !cfg.freecamControlPlayer;
        Config.save();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) lastPlayerPos = playerPos(mc);
    }

    /** Should the mouse rotate the freecam (true) or the player (false)? */
    public static boolean mouseMovesCamera() {
        return active && (!Config.INSTANCE.freecamControlPlayer || !Config.INSTANCE.freecamPlayerLook);
    }

    public static void rotate(double dx, double dy) {
        yaw += (float) dx * 0.15f;
        pitch = MathHelper.clamp(pitch + (float) dy * 0.15f, -90f, 90f);
    }

    public static float getYaw() { return yaw; }
    public static float getPitch() { return pitch; }

    public static double lerpX(float t) { return MathHelper.lerp(t, prevX, x); }
    public static double lerpY(float t) { return MathHelper.lerp(t, prevY, y); }
    public static double lerpZ(float t) { return MathHelper.lerp(t, prevZ, z); }

    /** Start of client tick: in CAMERA mode, stop the real player from walking. */
    public static void freezePlayerInput() {
        if (!active || Config.INSTANCE.freecamControlPlayer) return;
        GameOptions o = MinecraftClient.getInstance().options;
        for (KeyBinding k : new KeyBinding[]{o.forwardKey, o.backKey, o.leftKey, o.rightKey, o.jumpKey, o.sneakKey, o.sprintKey}) {
            k.setPressed(false);
        }
    }

    /** End of client tick: move the camera. */
    public static void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!active) return;
        if (mc.player == null || mc.world == null) { disable(); return; }
        prevX = x; prevY = y; prevZ = z;

        Config cfg = Config.INSTANCE;
        Vec3d now = playerPos(mc);
        if (cfg.freecamControlPlayer) {
            // walking the real player: optionally drag the camera along by the same amount
            if (cfg.freecamCameraFollow && lastPlayerPos != null) {
                x += now.x - lastPlayerPos.x;
                y += now.y - lastPlayerPos.y;
                z += now.z - lastPlayerPos.z;
            }
            lastPlayerPos = now;
            return;
        }
        lastPlayerPos = now;
        if (mc.currentScreen != null) return; // don't fly while typing in chat etc.

        GameOptions o = mc.options;
        double forward = (held(o.forwardKey) ? 1 : 0) - (held(o.backKey) ? 1 : 0);
        double strafe = (held(o.leftKey) ? 1 : 0) - (held(o.rightKey) ? 1 : 0);
        double vertical = (held(o.jumpKey) ? 1 : 0) - (held(o.sneakKey) ? 1 : 0);

        double speed = cfg.freecamSpeed * (held(o.sprintKey) ? cfg.freecamSprintMultiplier : 1.0);
        double rad = Math.toRadians(yaw);
        double sin = Math.sin(rad), cos = Math.cos(rad);
        double mx = (-sin * forward + cos * strafe);
        double mz = (cos * forward + sin * strafe);
        double len = Math.sqrt(mx * mx + mz * mz);
        if (len > 1e-4) { mx /= len; mz /= len; }

        x += mx * speed;
        z += mz * speed;
        y += vertical * speed;
    }

    public static void changeSpeed(float factor) {
        Config cfg = Config.INSTANCE;
        cfg.freecamSpeed = MathHelper.clamp(cfg.freecamSpeed * factor, 0.05f, 20f);
        Config.save();
    }

    private static Vec3d playerPos(MinecraftClient mc) {
        return new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    /** Reads the physical key (works even though we un-press the KeyBinding every tick). */
    private static boolean held(KeyBinding binding) {
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(binding);
        long window = MinecraftClient.getInstance().getWindow().getHandle();
        int code = key.getCode();
        if (code < 0) return false;
        if (key.getCategory() == InputUtil.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, code) == GLFW.GLFW_PRESS;
        }
        if (key.getCategory() == InputUtil.Type.KEYSYM) {
            return GLFW.glfwGetKey(window, code) == GLFW.GLFW_PRESS;
        }
        return false;
    }
}
