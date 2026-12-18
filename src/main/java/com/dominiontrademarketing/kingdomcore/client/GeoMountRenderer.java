package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.mount.GeoMountEntity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** GeckoLib mounts (Moss Wolf, Thorn Boar, ...): model mount_&lt;model&gt;, with the coat texture the owner picked. */
public class GeoMountRenderer extends GeoEntityRenderer<GeoMountEntity> {
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();

    public GeoMountRenderer(EntityRendererProvider.Context context, String model, float shadow) {
        super(context, new DefaultedEntityGeoModel<GeoMountEntity>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, com.dominiontrademarketing.kingdomcore.mount.Mounts.modelAsset(model)), true) {
            @Override
            public ResourceLocation getTextureResource(GeoMountEntity mount) {
                String t = mount.texture();
                if (t == null || t.isEmpty()) return super.getTextureResource(mount);
                return CACHE.computeIfAbsent(t, k -> {
                    ResourceLocation r = ResourceLocation.tryParse(k);
                    return r != null ? r : ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/entity/" + com.dominiontrademarketing.kingdomcore.mount.Mounts.modelAsset(model) + ".png");
                });
            }
        });
        float scale = com.dominiontrademarketing.kingdomcore.mount.Mounts.renderScale(model);
        this.shadowRadius = shadow * scale;
        this.ghost = GHOSTS.contains(model);
        withScale(scale);
    }

    /** Spectral mounts: drawn see-through and full-bright, like the Hollow Stag boss they come from. */
    private static final java.util.Set<String> GHOSTS = java.util.Set.of("ghost_stag");
    private final boolean ghost;

    @Override
    public net.minecraft.client.renderer.RenderType getRenderType(GeoMountEntity animatable, ResourceLocation texture,
            net.minecraft.client.renderer.MultiBufferSource bufferSource, float partialTick) {
        return ghost ? net.minecraft.client.renderer.RenderType.entityTranslucent(texture) : super.getRenderType(animatable, texture, bufferSource, partialTick);
    }

    @Override
    protected int getBlockLightLevel(GeoMountEntity entity, net.minecraft.core.BlockPos pos) {
        return ghost ? 15 : super.getBlockLightLevel(entity, pos);
    }
}
