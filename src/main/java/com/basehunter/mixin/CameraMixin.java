package com.basehunter.mixin;

import com.basehunter.module.Freecam;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow protected abstract void setPos(double x, double y, double z);
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "update", at = @At("TAIL"))
    private void basehunter$freecam(World area, Entity focusedEntity, boolean thirdPerson,
                                    boolean inverseView, float tickProgress, CallbackInfo ci) {
        if (!Freecam.isActive()) return;
        setRotation(Freecam.getYaw(), Freecam.getPitch());
        setPos(Freecam.lerpX(tickProgress), Freecam.lerpY(tickProgress), Freecam.lerpZ(tickProgress));
    }

    /** Lets your own body render while the camera is detached. */
    @Inject(method = "isThirdPerson", at = @At("HEAD"), cancellable = true)
    private void basehunter$showSelf(CallbackInfoReturnable<Boolean> cir) {
        if (Freecam.isActive()) cir.setReturnValue(true);
    }
}
