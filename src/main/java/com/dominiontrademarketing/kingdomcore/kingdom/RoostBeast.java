package com.dominiontrademarketing.kingdomcore.kingdom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * The beast of a Beast Roost (Griffin, Crimson Drake, Moss Owl, Clockwork Hawk, Crystal Dragon), after the person's
 * Gemini art. It flies out of its nest when a raid starts, dives at raiders (only at monsters, never at players) and
 * flies home when the raid ends. Never saved to disk. One GeckoLib model per theme: geo/entity/beast_&lt;theme&gt;.
 */
public class RoostBeast extends PathfinderMob implements GeoEntity {
    private static final EntityDataAccessor<String> VARIANT = SynchedEntityData.defineId(RoostBeast.class, EntityDataSerializers.STRING);
    static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    static final RawAnimation FLY = RawAnimation.begin().thenLoop("fly");
    static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    /** The nest it circles back to when no raider is near. */
    private BlockPos home;

    public RoostBeast(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.moveControl = new FlyingMoveControl(this, 20, true);
        setNoGravity(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 50.0)
                .add(Attributes.FLYING_SPEED, 0.6)
                .add(Attributes.MOVEMENT_SPEED, 0.35)
                .add(Attributes.ATTACK_DAMAGE, 7.0)
                .add(Attributes.ARMOR, 4.0)
                .add(Attributes.FOLLOW_RANGE, 40.0);
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        nav.setCanPassDoors(true);
        return nav;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VARIANT, "stone");
    }

    /** The kingdom theme: stone, dread, sylvan, dwarven or arcane. */
    public String variant() {
        return this.entityData.get(VARIANT);
    }

    public void setVariant(String theme) {
        this.entityData.set(VARIANT, theme == null || theme.isEmpty() ? "stone" : theme);
    }

    /** The beast's name per theme (the Beast Roost is named after it). */
    public static String title(String theme) {
        return switch (theme == null ? "" : theme) {
            case "dread" -> "Crimson Drake";
            case "sylvan" -> "Moss Owl";
            case "dwarven" -> "Clockwork Hawk";
            case "arcane" -> "Crystal Dragon";
            default -> "Griffin";
        };
    }

    public void setHome(BlockPos home) {
        this.home = home;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.3, true));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        // monsters only: raiders, never players or the clan's own animals
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Mob.class, 5, false, false, e -> e instanceof Enemy));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || !(level() instanceof ServerLevel level)) return;
        // circle the nest while there's nothing to dive at
        if (home != null && getTarget() == null && tickCount % 40 == 0) {
            double a = tickCount / 40.0;
            getNavigation().moveTo(home.getX() + 0.5 + Math.cos(a) * 6, home.getY() + 6, home.getZ() + 0.5 + Math.sin(a) * 6, 1.0);
        }
        if (tickCount % 8 != 0) return;
        switch (variant()) {
            case "dread" -> level.sendParticles(ParticleTypes.SMALL_FLAME, getX(), getY(0.6), getZ(), 2, 0.4, 0.2, 0.4, 0.0);
            case "arcane" -> level.sendParticles(ParticleTypes.END_ROD, getX(), getY(0.6), getZ(), 1, 0.6, 0.3, 0.6, 0.0);
            case "dwarven" -> level.sendParticles(ParticleTypes.SMOKE, getX(), getY(0.6), getZ(), 1, 0.2, 0.1, 0.2, 0.0);
            case "sylvan" -> level.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR, getX(), getY(0.6), getZ(), 1, 0.5, 0.2, 0.5, 0.0);
            default -> { }
        }
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean fireImmune() {
        return "dread".equals(variant()) || super.fireImmune();
    }

    @Override
    public boolean canAttack(net.minecraft.world.entity.LivingEntity target) {
        return target instanceof Enemy && super.canAttack(target);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) triggerAnim("main", "attack");
        return hit;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return switch (variant()) {
            case "dread", "arcane" -> SoundEvents.ENDER_DRAGON_AMBIENT;
            case "sylvan" -> SoundEvents.PARROT_AMBIENT;
            case "dwarven" -> SoundEvents.IRON_GOLEM_STEP;
            default -> SoundEvents.PHANTOM_AMBIENT;
        };
    }

    @Override
    protected float getSoundVolume() {
        return 0.5f;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return "dwarven".equals(variant()) ? SoundEvents.IRON_GOLEM_HURT : SoundEvents.PHANTOM_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return "dwarven".equals(variant()) ? SoundEvents.IRON_GOLEM_DEATH : SoundEvents.PHANTOM_DEATH;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4,
                state -> state.setAndContinue(onGround() && !state.isMoving() ? IDLE : FLY)).triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
