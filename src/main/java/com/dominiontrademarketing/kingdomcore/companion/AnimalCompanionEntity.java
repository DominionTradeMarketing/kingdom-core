package com.dominiontrademarketing.kingdomcore.companion;

import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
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
 * An animal companion (Wolfhound, War Boar, Spirit Wolf): the same ally as a person companion (it follows you, fights
 * what you fight, has a role ability, shows on the party frame and the Companions page, shares the one companion slot),
 * but drawn with a GeckoLib model in its own coat, and it bites instead of swinging a weapon.
 *
 * <p>The model and coat come from the companion's data file ({@code model}, {@code texture}) and are synced to clients,
 * because clients don't load the server's data files. Models need "idle", "walk" and "attack" animations.
 */
public class AnimalCompanionEntity extends CompanionEntity implements GeoEntity {
    private static final EntityDataAccessor<String> MODEL = SynchedEntityData.defineId(AnimalCompanionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> TEXTURE = SynchedEntityData.defineId(AnimalCompanionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> FLIES = SynchedEntityData.defineId(AnimalCompanionEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> SCALE = SynchedEntityData.defineId(AnimalCompanionEntity.class, EntityDataSerializers.FLOAT);
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public AnimalCompanionEntity(EntityType<? extends CompanionEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MODEL, "moss_wolf");
        builder.define(TEXTURE, "");
        builder.define(FLIES, false);
        builder.define(SCALE, 1f);
    }

    @Override
    void setup(CompanionDefinition def, ServerPlayer owner) {
        super.setup(def, owner);
        if (!def.model().isEmpty()) this.entityData.set(MODEL, def.model());
        this.entityData.set(FLIES, def.flies());
        this.entityData.set(SCALE, Math.max(0.2f, def.scale()));
        if (def.flies()) {
            setNoGravity(true);
            this.noPhysics = true;
        }
    }

    /** An animal's look is its coat: the model's texture ("" = the model's own). */
    @Override
    void showLook(String texture) {
        this.entityData.set(TEXTURE, texture);
    }

    /** Fairy, Ember Whelp, Moss Owl: hovers by its owner's shoulder, never walks. */
    public boolean flies() {
        return this.entityData.get(FLIES);
    }

    /** How big the model is drawn (the renderer scales it). */
    public float modelScale() {
        return this.entityData.get(SCALE);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || isRemoved() || !flies()) return;
        ServerPlayer owner = owner();
        if (owner == null) return;
        // Fliers hover instead of walking: by the owner's shoulder, or in a fight a few blocks up between the owner and
        // the monster (in sight of both). They float through leaves and walls, so they never get stuck behind you.
        setNoGravity(true);
        this.noPhysics = true;
        getNavigation().stop();
        net.minecraft.world.entity.LivingEntity foe = foe();
        net.minecraft.world.phys.Vec3 want;
        if (foe != null && foe.isAlive()) {
            net.minecraft.world.phys.Vec3 away = owner.position().subtract(foe.position());
            away = away.lengthSqr() < 1e-4 ? new net.minecraft.world.phys.Vec3(1, 0, 0) : away.normalize();
            want = foe.position().add(away.scale(4)).add(0, foe.getBbHeight() + 1.5, 0);
            getLookControl().setLookAt(foe, 30f, 30f);
        } else {
            double yaw = Math.toRadians(owner.getYRot());
            // right shoulder, a little behind and above the head
            double sx = -Math.cos(yaw) * 0.9 + Math.sin(yaw) * 0.4, sz = -Math.sin(yaw) * 0.9 - Math.cos(yaw) * 0.4;
            want = owner.position().add(sx, owner.getBbHeight() + 0.35 + Math.sin(tickCount * 0.12) * 0.12, sz);
        }
        net.minecraft.world.phys.Vec3 step = want.subtract(position()).scale(0.25);
        if (step.length() > 0.9) step = step.normalize().scale(0.9);
        setDeltaMovement(step);
        if (step.horizontalDistanceSqr() > 0.002 && foe == null) {
            float yaw = (float) Math.toDegrees(Math.atan2(-step.x, step.z));
            setYRot(yaw);
            this.yBodyRot = yaw;
        }
        this.fallDistance = 0;
    }

    /** Fliers go where {@link #tick} steers them, ignoring walking input from the follow/fight goals. */
    @Override
    public void travel(net.minecraft.world.phys.Vec3 input) {
        if (!flies()) {
            super.travel(input);
            return;
        }
        move(net.minecraft.world.entity.MoverType.SELF, getDeltaMovement());
        calculateEntityAnimation(true);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, net.minecraft.world.damagesource.DamageSource source) {
        return !flies() && super.causeFallDamage(distance, multiplier, source);
    }

    /** The GeckoLib model name: geo/entity/&lt;model&gt;.geo.json and animations/entity/&lt;model&gt;.animation.json. */
    public String model() {
        return this.entityData.get(MODEL);
    }

    /** Its coat, like kingdom_core:textures/entity/companion_wolfhound.png; empty means the model's own texture. */
    public String texture() {
        return this.entityData.get(TEXTURE);
    }

    @Override
    protected void onStrike() {
        triggerAnim("main", "attack");
    }

    @Override
    protected SoundEvent strikeSound() {
        return model().contains("boar") ? SoundEvents.HOGLIN_ATTACK : SoundEvents.WOLF_GROWL;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return model().contains("boar") ? SoundEvents.PIG_AMBIENT : SoundEvents.WOLF_PANT;
    }

    @Override
    protected SoundEvent getHurtSound(net.minecraft.world.damagesource.DamageSource source) {
        return model().contains("boar") ? SoundEvents.HOGLIN_HURT : SoundEvents.WOLF_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return model().contains("boar") ? SoundEvents.HOGLIN_DEATH : SoundEvents.WOLF_WHINE;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 400;
    }

    private PlayState animate(AnimationState<AnimalCompanionEntity> state) {
        // fliers' "idle" is their hover (wings beating); companion models all have idle, walk and attack
        if (flies()) return state.setAndContinue(IDLE);
        return state.setAndContinue(state.isMoving() ? WALK : IDLE);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4, this::animate).triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
