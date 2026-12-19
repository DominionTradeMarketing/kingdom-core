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

    /** Ground speed in blocks a tick, smoothed over a few ticks (a single tick's step is jumpy on other players' screens). */
    private double groundSpeed;
    /** 0 idle, 1 walk, 2 run. Kept between frames so the gait only changes when the speed clearly crosses a line. */
    private int gait;

    @Override
    public void tick() {
        super.tick();
        airTicks = onGround() || isInWater() ? 0 : Math.min(airTicks + 1, 100);
        double dx = getX() - xo, dz = getZ() - zo;
        groundSpeed = groundSpeed * 0.5 + Math.sqrt(dx * dx + dz * dz) * 0.5;
        gait = nextGait(gait, groundSpeed);
        // On the rider's own screen the legs follow the keys, not the speed: they start the moment you press
        // forward and settle the moment you let go, instead of waiting for the mount to speed up or slow down.
        if (level().isClientSide && getControllingPassenger() instanceof net.minecraft.world.entity.player.Player rider
                && isControlledByLocalInstance()) {
            gait = gaitForInput(gait, rider.zza, rider.xxa, groundSpeed);
        }
    }

    /**
     * The gait for this speed, given the gait it had: each line has a gap between going up and coming back down, so a
     * mount moving right at a line doesn't flip between two animations every frame.
     */
    static int nextGait(int gait, double speed) {
        if (speed < 0.015) return 0;
        if (gait == 0) return speed > 0.03 ? (speed > 0.24 ? 2 : 1) : 0;
        if (gait == 1) return speed > 0.24 ? 2 : 1;
        return speed < 0.16 ? 1 : 2;
    }

    /** The gait the rider's keys ask for: any movement key walks at once, at speed it gallops, no key stops. */
    static int gaitForInput(int gait, float forward, float strafe, double speed) {
        boolean moving = Math.abs(forward) > 0.01f || Math.abs(strafe) > 0.01f;
        if (!moving) return speed > 0.12 ? 1 : 0;
        if (forward > 0.01f) return nextGait(Math.max(gait, 1), Math.max(speed, 0.031));
        return 1;
    }

    private PlayState animate(AnimationState<GeoMountEntity> state) {
        // The animation speed stays at 1 on purpose. GeckoLib multiplies the whole time an animation has been playing
        // by its speed, so changing the speed while it plays (it used to follow the mount's pace every frame) made the
        // legs jump to another point of the stride: the run and walk stuttered whenever the pace changed a little.
        state.getController().setAnimationSpeed(1.0);
        if (flies() && airborne()) return state.setAndContinue(FLY);
        return state.setAndContinue(gait == 2 ? RUN : gait == 1 ? WALK : IDLE);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "move", 2, this::animate));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
