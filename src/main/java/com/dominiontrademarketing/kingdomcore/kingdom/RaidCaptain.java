package com.dominiontrademarketing.kingdomcore.kingdom;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * The raid captain that leads a theme's last wave (Bandit Warlord, Dread Reaver, Mossback Elder, Deep Troll,
 * Archconjurer). One entity type, one GeckoLib model per theme (geo/entity/captain_&lt;theme&gt;.geo.json),
 * after the person's Gemini turnarounds.
 */
public class RaidCaptain extends Monster implements GeoEntity {
    private static final EntityDataAccessor<String> VARIANT = SynchedEntityData.defineId(RaidCaptain.class, EntityDataSerializers.STRING);
    static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public RaidCaptain(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 40;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 60.0)
                .add(Attributes.MOVEMENT_SPEED, 0.26)
                .add(Attributes.ATTACK_DAMAGE, 9.0)
                .add(Attributes.ATTACK_KNOCKBACK, 0.8)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.7)
                .add(Attributes.ARMOR, 6.0)
                .add(Attributes.FOLLOW_RANGE, 40.0)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VARIANT, "stone");
    }

    /** The kingdom theme this captain belongs to: stone, dread, sylvan, dwarven or arcane. */
    public String variant() {
        return this.entityData.get(VARIANT);
    }

    public void setVariant(String theme) {
        this.entityData.set(VARIANT, theme == null || theme.isEmpty() ? "stone" : theme);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, true));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 12.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || tickCount % 10 != 0 || !(level() instanceof ServerLevel level)) return;
        switch (variant()) {
            case "dread" -> level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 2.2, getZ(), 4, 0.5, 0.6, 0.5, 0.01);
            case "arcane" -> level.sendParticles(ParticleTypes.WITCH, getX(), getY() + 2.4, getZ(), 3, 0.6, 0.3, 0.6, 0.01);
            case "dwarven" -> level.sendParticles(ParticleTypes.SMALL_FLAME, getX(), getY() + 2.6, getZ(), 2, 0.6, 0.2, 0.6, 0.0);
            case "sylvan" -> level.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR, getX(), getY() + 2.2, getZ(), 2, 0.8, 0.4, 0.8, 0.0);
            default -> { }
        }
    }

    @Override
    public boolean fireImmune() {
        return "dread".equals(variant()) || super.fireImmune();
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) triggerAnim("main", "attack");
        return hit;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return switch (variant()) {
            case "dread" -> SoundEvents.WITHER_SKELETON_AMBIENT;
            case "sylvan", "dwarven" -> SoundEvents.RAVAGER_AMBIENT;
            case "arcane" -> SoundEvents.EVOKER_AMBIENT;
            default -> SoundEvents.VINDICATOR_AMBIENT;
        };
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return switch (variant()) {
            case "dread" -> SoundEvents.WITHER_SKELETON_HURT;
            case "sylvan", "dwarven" -> SoundEvents.RAVAGER_HURT;
            case "arcane" -> SoundEvents.EVOKER_HURT;
            default -> SoundEvents.VINDICATOR_HURT;
        };
    }

    @Override
    protected SoundEvent getDeathSound() {
        return switch (variant()) {
            case "dread" -> SoundEvents.WITHER_SKELETON_DEATH;
            case "sylvan", "dwarven" -> SoundEvents.RAVAGER_DEATH;
            case "arcane" -> SoundEvents.EVOKER_DEATH;
            default -> SoundEvents.VINDICATOR_DEATH;
        };
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Variant", variant());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setVariant(tag.getString("Variant"));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 5,
                state -> state.setAndContinue(state.isMoving() ? WALK : IDLE)).triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
