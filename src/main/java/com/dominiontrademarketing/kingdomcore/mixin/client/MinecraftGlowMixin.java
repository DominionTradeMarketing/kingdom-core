package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.EnemyOutline;
import com.dominiontrademarketing.kingdomcore.client.MatesClient;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * A party or clan mate you can't plainly see (client/MatesClient) and every enemy near you (client/EnemyOutline) get an
 * outline through walls, on your screen only.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftGlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void kingdom_core$mateGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (MatesClient.outlined(entity) || EnemyOutline.outlined(entity)) cir.setReturnValue(true);
    }
}
