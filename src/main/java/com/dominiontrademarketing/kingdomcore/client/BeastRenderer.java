package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.kingdom.RoostBeast;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** Draws a roost beast with its theme's GeckoLib model, animations and texture (beast_&lt;theme&gt;). */
public class BeastRenderer extends GeoEntityRenderer<RoostBeast> {
    public BeastRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        this.shadowRadius = 0.7f;
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, path);
    }

    static class Model extends GeoModel<RoostBeast> {
        @Override
        public ResourceLocation getModelResource(RoostBeast beast) {
            return id("geo/entity/beast_" + beast.variant() + ".geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(RoostBeast beast) {
            return id("textures/entity/beast_" + beast.variant() + ".png");
        }

        @Override
        public ResourceLocation getAnimationResource(RoostBeast beast) {
            return id("animations/entity/beast_" + beast.variant() + ".animation.json");
        }
    }
}
