package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.enemy.ai.SmartMeleeGoal;
import javax.annotation.Nullable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * T2 forest enemy: a grey stone-skinned troll with moss and red mushrooms on its back.
 * Sleeps curled up as a mossy mound until you get close or hit it. Big, slow, and heals fast unless it's
 * been burned in the last 5 seconds (fire also hurts it extra).
 */
public class MossbackTroll extends Monster implements GeoEntity {
    private static final EntityDataAccessor<Boolean> SLEEPING = SynchedEntityData.defineId(MossbackTroll.class, EntityDataSerializers.BOOLEAN);
    private static final int WAKE_DISTANCE = 4;
    private static final int FIRE_STOPS_REGEN_TICKS = 100;
    private static final int SLEEP_AFTER_IDLE_TICKS = 600;

    static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    static final RawAnimation SLEEP = RawAnimation.begin().thenLoop("sleep");
    static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int lastBurned = -1000;
    private int idleTicks;

    public MossbackTroll(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 15;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 60.0)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.ATTACK_DAMAGE, 9.0)
                .add(Attributes.ATTACK_KNOCKBACK, 1.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
                .add(Attributes.ARMOR, 4.0)
                .add(Attributes.FOLLOW_RANGE, 24.0)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SLEEPING, false);
    }

    /** Mossbacks curl up and sleep when idle; the hill and frost trolls don't. */
    protected boolean naps() {
        return true;
    }

    /** Health back every half second (unless burned lately). */
    protected float regenPerHalfSecond() {
        return 1.0f;
    }

    public boolean isAsleep() {
        return this.entityData.get(SLEEPING);
    }

    private void setAsleep(boolean asleep) {
        this.entityData.set(SLEEPING, asleep);
        if (asleep) getNavigation().stop();
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new SmartMeleeGoal(this, 1.0, true) {
            @Override
            public boolean canUse() {
                return !isAsleep() && super.canUse();
            }
        });
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7) {
            @Override
            public boolean canUse() {
                return !isAsleep() && super.canUse();
            }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10.0f) {
            @Override
            public boolean canUse() {
                return !isAsleep() && super.canUse();
            }
        });
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return !isAsleep() && super.canUse();
            }
        });
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        // Asleep, it only notices you if you walk right up to it.
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                p -> !isAsleep() || distanceTo(p) < WAKE_DISTANCE));
    }

    private int rockCooldown = 60;

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (com.dominiontrademarketing.kingdomcore.registry.ModEffects.burning(this)) lastBurned = tickCount;
        LivingEntity target = getTarget();
        if (isAsleep()) {
            if (target != null) wake();
        } else if (target == null) {
            if (naps() && ++idleTicks > SLEEP_AFTER_IDLE_TICKS && onGround()) setAsleep(true);
        } else {
            idleTicks = 0;
            // Out of reach: it throws rocks (play test 2026-12-18: slow enemies were free kills for archers).
            if (!(this instanceof Trolls.HillTroll) && --rockCooldown <= 0 && AntiKite.throwRock(this, target, 16)) {
                rockCooldown = 120;
                triggerAnim("main", "attack");
            }
        }
        // Regenerates 1 health every half second unless it's been burned lately.
        if (tickCount % 10 == 0 && getHealth() < getMaxHealth() && tickCount - lastBurned > FIRE_STOPS_REGEN_TICKS) {
            heal(regenPerHalfSecond());
            if (tickCount % 40 == 0 && level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 1.5, getZ(), 3, 0.6, 0.6, 0.6, 0);
            }
        }
    }

    private void wake() {
        setAsleep(false);
        idleTicks = 0;
        playSound(SoundEvents.RAVAGER_ROAR, 1.2f, 0.7f);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FIRE)) {
            lastBurned = tickCount;
            amount *= 1.5f;
        }
        boolean hurt = super.hurt(source, amount);
        if (hurt && isAsleep() && !level().isClientSide) wake();
        return hurt;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && !com.dominiontrademarketing.kingdomcore.enemy.ai.EnemyBrain.windUpAnimated(this)) triggerAnim("main", "attack");
        return hit;
    }

    @Override
    public boolean isPushable() {
        return !isAsleep() && super.isPushable();
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        if (naps() && reason != MobSpawnType.SPAWN_EGG && reason != MobSpawnType.COMMAND) setAsleep(true);
        return data;
    }

    @Override
    @Nullable
    protected SoundEvent getAmbientSound() {
        return isAsleep() ? null : SoundEvents.RAVAGER_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.RAVAGER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.RAVAGER_DEATH;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.IRON_GOLEM_STEP, 1.0f, 0.8f);
    }

    @Override
    public float getVoicePitch() {
        return 0.7f;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Asleep", isAsleep());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setAsleep(tag.getBoolean("Asleep"));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 6, state -> {
            if (isAsleep()) return state.setAndContinue(SLEEP);
            return state.setAndContinue(state.isMoving() ? WALK : IDLE);
        }).triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
