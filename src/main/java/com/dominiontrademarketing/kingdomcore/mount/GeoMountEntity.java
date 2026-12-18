package com.dominiontrademarketing.kingdomcore.mount;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * A mount with its own GeckoLib model (geo/entity/mount_&lt;model&gt;.geo.json from tools/mounts/make_mounts.py):
 * idle when still, walk, and run once it's going fast.
 */
public class GeoMountEntity extends MountEntity implements GeoEntity {
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("run");
    private static final RawAnimation FLY = RawAnimation.begin().thenLoop("fly");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public GeoMountEntity(EntityType<? extends AbstractHorse> type, Level level) {
        super(type, level);
    }

    /** Ticks in a row off the ground. The wings only open after a few, so a one-tick "not on the ground" blip can't flap them. */
    private int airTicks;

    /** True once the mount has really left the ground (used for the wing animation). */
    public boolean airborne() {
        return airTicks >= AIR_TICKS;
    }

    static final int AIR_TICKS = 5;

    @Override
    public void tick() {
        super.tick();
        airTicks = onGround() || isInWater() ? 0 : Math.min(airTicks + 1, 100);
    }

    private PlayState animate(AnimationState<GeoMountEntity> state) {
        double dx = getX() - xo, dz = getZ() - zo;
        double speed = Math.sqrt(dx * dx + dz * dz);
        if (flies() && airborne()) {
            state.getController().setAnimationSpeed(1.0);
            return state.setAndContinue(FLY);
        }
        if (speed < 0.02) {
            state.getController().setAnimationSpeed(1.0);
            return state.setAndContinue(IDLE);
        }
        if (speed > 0.2) {
            state.getController().setAnimationSpeed(Math.min(1.6, 0.8 + speed * 1.5));
            return state.setAndContinue(RUN);
        }
        state.getController().setAnimationSpeed(Math.max(0.6, speed * 7));
        return state.setAndContinue(WALK);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "move", 4, this::animate));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
