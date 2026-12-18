package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.MatesClient;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** A party or clan mate you can't plainly see gets an outline through walls, on your screen only (client/MatesClient). */
@Mixin(Minecraft.class)
public abstract class MinecraftGlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void kingdom_core$mateGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (MatesClient.outlined(entity)) cir.setReturnValue(true);
    }
}
