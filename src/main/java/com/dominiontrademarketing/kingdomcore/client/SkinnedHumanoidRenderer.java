package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.util.Skinned;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.BowItem;

/**
 * Draws companions and NPCs with the player model, a skin chosen on the server, held items and armor.
 * Skins are vanilla or from this mod's assets. Art can be improved later.
 */
public class SkinnedHumanoidRenderer<T extends Mob & Skinned> extends HumanoidMobRenderer<T, HumanoidModel<T>> {
    private static final ResourceLocation FALLBACK = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    private final Map<String, ResourceLocation> cache = new HashMap<>();

    public SkinnedHumanoidRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5f);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        addLayer(new HumanoidDecor<>(this));   // 3D hoods, capes, robes... for enemies that have decor/<id>.json
    }

    /** Bow drawn while fighting; items held out rather than hanging by the side. */
    @Override
    public void render(T entity, float yaw, float partialTicks, PoseStack pose, MultiBufferSource buffers, int light) {
        HumanoidModel<T> model = getModel();
        boolean bow = entity.getMainHandItem().getItem() instanceof BowItem;
        model.rightArmPose = bow && entity.isAggressive() ? HumanoidModel.ArmPose.BOW_AND_ARROW
                : entity.getMainHandItem().isEmpty() ? HumanoidModel.ArmPose.EMPTY : HumanoidModel.ArmPose.ITEM;
        model.leftArmPose = entity.getOffhandItem().isEmpty() ? HumanoidModel.ArmPose.EMPTY : HumanoidModel.ArmPose.ITEM;
        super.render(entity, yaw, partialTicks, pose, buffers, light);
    }

    /** Draft: companion name tag size, a bit over half of vanilla's 0.025. */
    static final float COMPANION_TAG_SCALE = 0.016f;

    /**
     * Companions get a small, crisp name tag (play test 2026-12-18: big and blurry). Vanilla draws name tags twice,
     * once see-through with a dark box; shader packs blur that see-through pass. This draws the text once, normal
     * depth-tested text with a shadow and no box, smaller, and only within 24 blocks.
     */
    @Override
    protected void renderNameTag(T entity, net.minecraft.network.chat.Component name, PoseStack pose, MultiBufferSource buffers,
                                 int light, float partialTick) {
        if (!(entity instanceof com.dominiontrademarketing.kingdomcore.companion.CompanionEntity)) {
            super.renderNameTag(entity, name, pose, buffers, light, partialTick);
            return;
        }
        if (entityRenderDispatcher.distanceToSqr(entity) > 24 * 24) return;
        pose.pushPose();
        pose.translate(0, entity.getBbHeight() + 0.35, 0);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        pose.scale(COMPANION_TAG_SCALE, -COMPANION_TAG_SCALE, COMPANION_TAG_SCALE);
        net.minecraft.client.gui.Font font = getFont();
        float x = -font.width(name) / 2f;
        font.drawInBatch(name, x, 0, 0xFF9FE8FF, true, pose.last().pose(), buffers,
                net.minecraft.client.gui.Font.DisplayMode.NORMAL, 0, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return cache.computeIfAbsent(entity.skin(), s -> {
            ResourceLocation rl = ResourceLocation.tryParse(s);
            return rl != null ? rl : FALLBACK;
        });
    }
}
