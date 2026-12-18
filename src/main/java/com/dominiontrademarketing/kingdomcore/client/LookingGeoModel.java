package com.dominiontrademarketing.kingdomcore.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.model.data.EntityModelData;

/**
 * GeckoLib entity model whose "head" bone turns to look at things ON TOP of its modelled pose.
 *
 * <p>GeckoLib's own head turning ({@code new DefaultedEntityGeoModel<>(id, true)}) SETS the head bone's rotation to
 * the look angles, which throws away the head's rest rotation and its animation. Our remodelled creatures tilt the
 * head on purpose (a hunched troll looks up, the dragon's head bends down off a raised neck), so with the stock
 * behaviour the Cinderwing's snout pointed at the sky. This one adds the look to whatever the bone already has.
 */
public class LookingGeoModel<T extends GeoAnimatable> extends DefaultedEntityGeoModel<T> {
    public LookingGeoModel(ResourceLocation assetSubpath) {
        super(assetSubpath, false);
    }

    @Override
    public void setCustomAnimations(T animatable, long instanceId, AnimationState<T> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        GeoBone head = getAnimationProcessor().getBone("head");
        EntityModelData data = animationState.getData(DataTickets.ENTITY_MODEL_DATA);
        if (head == null || data == null) return;
        head.setRotX(head.getRotX() + data.headPitch() * Mth.DEG_TO_RAD);
        head.setRotY(head.getRotY() + data.netHeadYaw() * Mth.DEG_TO_RAD);
    }
}
