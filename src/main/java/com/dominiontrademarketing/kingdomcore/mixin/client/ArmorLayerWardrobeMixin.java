package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.dominiontrademarketing.kingdomcore.look.WardrobeClient;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * The Wardrobe (look/Wardrobe): before the armor layer draws a piece, a player's hidden piece is skipped and a
 * costume piece is drawn in its place. At the head of the method, so a costume shows on an empty armor slot too.
 */
@Mixin(HumanoidArmorLayer.class)
public abstract class ArmorLayerWardrobeMixin<T extends LivingEntity, M extends HumanoidModel<T>, A extends HumanoidModel<T>> extends RenderLayer<T, M> {
    private ArmorLayerWardrobeMixin(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @Shadow
    protected abstract void setPartVisibility(A model, EquipmentSlot slot);

    @Inject(method = "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void kingdom_core$wardrobe(PoseStack pose, MultiBufferSource buffers, T entity, EquipmentSlot slot, int light, A model,
            float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (WardrobeClient.of(entity) == null) return;
        this.getParentModel().copyPropertiesTo(model);
        this.setPartVisibility(model, slot);
        if (WardrobeClient.override(pose, entity, slot, model, light)) ci.cancel();
    }
}
