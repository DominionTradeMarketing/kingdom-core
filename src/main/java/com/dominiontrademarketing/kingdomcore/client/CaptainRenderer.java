package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.kingdom.RaidCaptain;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** Draws a raid captain with its theme's GeckoLib model, animations and texture (captain_&lt;theme&gt;). */
public class CaptainRenderer extends GeoEntityRenderer<RaidCaptain> {
    public CaptainRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        this.shadowRadius = 0.9f;
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, path);
    }

    static class Model extends GeoModel<RaidCaptain> {
        @Override
        public ResourceLocation getModelResource(RaidCaptain captain) {
            return id("geo/entity/captain_" + captain.variant() + ".geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(RaidCaptain captain) {
            return id("textures/entity/captain_" + captain.variant() + ".png");
        }

        @Override
        public ResourceLocation getAnimationResource(RaidCaptain captain) {
            return id("animations/entity/captain_" + captain.variant() + ".animation.json");
        }
    }
}
