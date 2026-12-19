package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.Brightness;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Without shaders, a place with no light at all is never fully black ({@link Brightness#FLOOR}): an unlit cave room
 * measured 11 of 255 with 87% of the floor nearly black (play test 2026-12-18). Shader packs don't use this table; the
 * pack's shader settings give them their own floor.
 */
@Mixin(LightTexture.class)
public abstract class LightTextureMixin {
    @Inject(method = "getBrightness(Lnet/minecraft/world/level/dimension/DimensionType;I)F", at = @At("RETURN"), cancellable = true)
    private static void kingdom_core$neverBlack(DimensionType dimensionType, int lightLevel, CallbackInfoReturnable<Float> cir) {
        if (cir.getReturnValueF() < Brightness.FLOOR) cir.setReturnValue(Brightness.FLOOR);
    }
}
