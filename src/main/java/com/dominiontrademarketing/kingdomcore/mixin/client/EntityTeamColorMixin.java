package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.EnemyOutline;
import com.dominiontrademarketing.kingdomcore.client.MatesClient;

import net.minecraft.world.entity.Entity;

/** Outline colours (the outline uses the entity's team colour): mates party blue / clan violet, enemies red. Client only. */
@Mixin(Entity.class)
public abstract class EntityTeamColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void kingdom_core$mateColor(CallbackInfoReturnable<Integer> cir) {
        int c = MatesClient.outlineColor((Entity) (Object) this);
        if (c < 0) c = EnemyOutline.color((Entity) (Object) this);
        if (c >= 0) cir.setReturnValue(c);
    }
}
