package com.basehunter.mixin;

import com.basehunter.module.Esp;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    /** Forces the vanilla glow outline (drawn through walls) on ESP targets. */
    @Inject(method = "hasOutline", at = @At("HEAD"), cancellable = true)
    private void basehunter$espOutline(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (Esp.shouldHighlight(entity)) cir.setReturnValue(true);
    }
}
