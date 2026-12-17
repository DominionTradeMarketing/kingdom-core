package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.mount.MountEntity;

import net.minecraft.client.model.HorseModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.AbstractHorseRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/** Horse-bodied mounts: the vanilla horse model with the coat the owner picked at the Stable. */
public class MountRenderer extends AbstractHorseRenderer<MountEntity, HorseModel<MountEntity>> {
    private static final ResourceLocation FALLBACK = ResourceLocation.withDefaultNamespace("textures/entity/horse/horse_brown.png");
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();

    public MountRenderer(EntityRendererProvider.Context context) {
        super(context, new HorseModel<>(context.bakeLayer(ModelLayers.HORSE)), 1.1f);
    }

    @Override
    public ResourceLocation getTextureLocation(MountEntity mount) {
        String t = mount.texture();
        if (t == null || t.isEmpty()) return FALLBACK;
        return CACHE.computeIfAbsent(t, k -> {
            ResourceLocation r = ResourceLocation.tryParse(k);
            return r == null ? FALLBACK : r;
        });
    }
}
