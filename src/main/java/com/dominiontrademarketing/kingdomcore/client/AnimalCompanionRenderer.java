package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.companion.AnimalCompanionEntity;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * Animal companions: the GeckoLib model named by the companion's data file (geo/entity/&lt;model&gt;.geo.json, its
 * animations and texture), drawn at the companion's scale. Magic ones (Fairy, Moonwolf, Ember Whelp; models with
 * "glow" or "fairy" or "spirit" in the name) are full-bright and see-through where their texture is.
 */
public class AnimalCompanionRenderer extends GeoEntityRenderer<AnimalCompanionEntity> {
    private static final Map<String, ResourceLocation> IDS = new HashMap<>();

    public AnimalCompanionRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        this.shadowRadius = 0.45f;
    }

    static ResourceLocation id(String path) {
        return IDS.computeIfAbsent(path, p -> ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, p));
    }

    static boolean glows(AnimalCompanionEntity e) {
        String m = e.model();
        return m.contains("fairy") || m.contains("moonwolf") || m.contains("whelp");
    }

    @Override
    public void render(AnimalCompanionEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers, int light) {
        float s = entity.modelScale();
        this.shadowRadius = entity.flies() ? 0f : 0.45f * s;
        if (s == 1f) {
            super.render(entity, entityYaw, partialTick, poseStack, buffers, light);
            return;
        }
        // scale the model only: the name tag is drawn after, unscaled, so small companions keep a readable name
        poseStack.pushPose();
        poseStack.scale(s, s, s);
        hideName = true;
        try {
            super.render(entity, entityYaw, partialTick, poseStack, buffers, light);
        } finally {
            hideName = false;
            poseStack.popPose();
        }
        if (super.shouldShowName(entity)) renderNameTag(entity, entity.getDisplayName(), poseStack, buffers, light, partialTick);
    }

    private boolean hideName;

    @Override
    public boolean shouldShowName(AnimalCompanionEntity entity) {
        return !hideName && super.shouldShowName(entity);
    }

    @Override
    protected int getBlockLightLevel(AnimalCompanionEntity entity, BlockPos pos) {
        return glows(entity) ? 15 : super.getBlockLightLevel(entity, pos);
    }

    @Override
    public RenderType getRenderType(AnimalCompanionEntity animatable, ResourceLocation texture, MultiBufferSource buffers, float partialTick) {
        return glows(animatable) ? RenderType.entityTranslucent(texture) : super.getRenderType(animatable, texture, buffers, partialTick);
    }

    static class Model extends GeoModel<AnimalCompanionEntity> {
        @Override
        public ResourceLocation getModelResource(AnimalCompanionEntity e) {
            return id("geo/entity/" + e.model() + ".geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(AnimalCompanionEntity e) {
            String t = e.texture();
            if (!t.isEmpty()) {
                ResourceLocation r = ResourceLocation.tryParse(t);
                if (r != null) return r;
            }
            return id("textures/entity/" + e.model() + ".png");
        }

        @Override
        public ResourceLocation getAnimationResource(AnimalCompanionEntity e) {
            return id("animations/entity/" + e.model() + ".animation.json");
        }
    }
}
