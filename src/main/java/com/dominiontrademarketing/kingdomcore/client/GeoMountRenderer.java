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
        this.shadowRadius = shadow;
        if (model.startsWith("roost_")) withScale(com.dominiontrademarketing.kingdomcore.mount.Mounts.ROOST_SCALE);
    }
}
