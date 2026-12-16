package com.dominiontrademarketing.kingdomcore.client;

import java.util.Set;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuardian;

import net.minecraft.client.model.IronGolemModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Kingdom guardians: the iron golem body painted in their theme (textures/entity/guardian/&lt;theme&gt;.png). */
public class GuardianRenderer extends MobRenderer<KingdomGuardian, IronGolemModel<KingdomGuardian>> {
    private static final Set<String> THEMES = Set.of("stone", "dread", "sylvan", "dwarven", "arcane");

    public GuardianRenderer(EntityRendererProvider.Context context) {
        super(context, new IronGolemModel<>(context.bakeLayer(ModelLayers.IRON_GOLEM)), 0.7f);
    }

    @Override
    public ResourceLocation getTextureLocation(KingdomGuardian guardian) {
        String theme = THEMES.contains(guardian.theme()) ? guardian.theme() : "stone";
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/entity/guardian/" + theme + ".png");
    }
}
