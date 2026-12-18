package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.MatesClient;

import net.minecraft.world.entity.Entity;

/** The mate outline's colour: party blue, clan violet (the outline uses the entity's team colour). Client only. */
@Mixin(Entity.class)
public abstract class EntityTeamColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void kingdom_core$mateColor(CallbackInfoReturnable<Integer> cir) {
        int c = MatesClient.outlineColor((Entity) (Object) this);
        if (c >= 0) cir.setReturnValue(c);
    }
}
