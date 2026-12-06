package com.amethyst.mixin;

import com.amethyst.module.Esp;
import com.amethyst.module.Freecam;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityMixin {
    /** ESP outline colour per category. */
    @Inject(method = "getTeamColorValue", at = @At("HEAD"), cancellable = true)
    private void amethyst$espColor(CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        if (Esp.shouldHighlight(self)) cir.setReturnValue(Esp.color(Esp.categorize(self)));
    }

    /** In freecam the mouse turns the camera (unless you're walking the player with player-look on). */
    @Inject(method = "changeLookDirection", at = @At("HEAD"), cancellable = true)
    private void amethyst$freecamLook(double cursorDeltaX, double cursorDeltaY, CallbackInfo ci) {
        if (Freecam.mouseMovesCamera() && (Object) this == MinecraftClient.getInstance().player) {
            Freecam.rotate(cursorDeltaX, cursorDeltaY);
            ci.cancel();
        }
    }
}
