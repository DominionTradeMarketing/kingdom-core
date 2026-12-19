package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.dominiontrademarketing.kingdomcore.client.CameraFeel;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;

/** First-person weapon sway ({@link CameraFeel#swayHands}): both hands lag a little behind turns and lean into strafes. */
@Mixin(ItemInHandRenderer.class)
public abstract class HandSwayMixin {
    @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
    private void kingdom_core$sway(float partialTicks, PoseStack poseStack, MultiBufferSource.BufferSource buffer, LocalPlayer player,
            int light, CallbackInfo ci) {
        CameraFeel.swayHands(poseStack, partialTicks);
    }
}
