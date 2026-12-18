package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.MatesClient;

import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

/** Your party mates get crossed swords and clan mates a banner in front of their name in the player list (Tab). */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void kingdom_core$mateIcon(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        Component icon = MatesClient.icon(info.getProfile().getId());
        if (icon != null) cir.setReturnValue(Component.empty().append(icon).append(cir.getReturnValue()));
    }
}
