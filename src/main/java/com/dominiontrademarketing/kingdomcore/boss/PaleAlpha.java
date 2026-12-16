package com.dominiontrademarketing.kingdomcore.boss;

import java.util.Comparator;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.stats.Stats;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Rare boss: the Pale Alpha. A huge white werewolf that only hunts at night and is gone at dawn. It goes after
 * the strongest hunter nearby (the player with the most mob kills), howls to call werewolves to its side,
 * leaps, and its bite makes you bleed.
 */
public class PaleAlpha extends Monster implements GeoEntity {
    private static final int HOWL_COOLDOWN = 600;
    private static final int MAX_PACK = 4;
    private static final double HUNT_RANGE = 48;

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final RareBossCore core = new RareBossCore(this, "pale_alpha", BossEvent.BossBarColor.WHITE);
    private int howlCooldown = 200;

    public PaleAlpha(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 100;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 260.0)
                .add(Attributes.MOVEMENT_SPEED, 0.34)
                .add(Attributes.ATTACK_DAMAGE, 12.0)
                .add(Attributes.ARMOR, 8.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
                .add(Attributes.FOLLOW_RANGE, HUNT_RANGE)
                .add(Attributes.STEP_HEIGHT, 1.5);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new LeapAtTargetGoal(this, 0.5f));
        this.goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.2, true));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 16.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        if (level.isDay() && tickCount > 100) {
            core.leave(); // gone at dawn
            return;
        }
        if (tickCount % 40 == 0) pickPrey(level);
        if (howlCooldown > 0) howlCooldown--;
        if (howlCooldown == 0 && getTarget() != null) {
            howlCooldown = HOWL_COOLDOWN;
            howl(level);
        }
    }

    /** Hunts the strongest hunter in range: the player with the most mob kills. */
    private void pickPrey(ServerLevel level) {
        if (getTarget() instanceof Player p && p.isAlive() && getLastHurtByMob() == p) return; // keep fighting whoever hit it
        ServerPlayer best = level.getEntitiesOfClass(ServerPlayer.class, getBoundingBox().inflate(HUNT_RANGE),
                        p -> p.isAlive() && !p.isCreative() && !p.isSpectator())
                .stream()
                .max(Comparator.comparingInt(p -> p.getStats().getValue(Stats.CUSTOM.get(Stats.MOB_KILLS))))
                .orElse(null);
        if (best != null && best != getTarget()) setTarget(best);
    }

    /** Calls werewolves to its side (up to four nearby at once). */
    private void howl(ServerLevel level) {
        playSound(SoundEvents.WOLF_HOWL, 4.0f, 0.5f);
        AABB around = getBoundingBox().inflate(24);
        int pack = level.getEntitiesOfClass(com.dominiontrademarketing.kingdomcore.enemy.Werewolf.class, around).size();
        for (int i = pack; i < Math.min(MAX_PACK, pack + 2); i++) {
            var wolf = ModEnemies.WEREWOLF.get().create(level);
            if (wolf == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            double x = getX() + Math.cos(a) * 6, z = getZ() + Math.sin(a) * 6;
            wolf.moveTo(x, getY(), z, random.nextFloat() * 360, 0);
            wolf.finalizeSpawn(level, level.getCurrentDifficultyAt(wolf.blockPosition()), MobSpawnType.MOB_SUMMONED, null);
            if (getTarget() != null) wolf.setTarget(getTarget());
            level.addFreshEntity(wolf);
        }
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) {
            triggerAnim("main", "attack");
            if (target instanceof LivingEntity living) living.addEffect(new MobEffectInstance(ModEffects.BLEEDING, 140), this);
        }
        return hit;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide) core.onHurt(source);
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide) core.onDeath();
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        core.startSeenBy(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        core.stopSeenBy(player);
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        core.save(tag);
        tag.putInt("HowlCooldown", howlCooldown);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
        howlCooldown = tag.getInt("HowlCooldown");
    }

    @Override
    @Nullable
    protected SoundEvent getAmbientSound() {
        return SoundEvents.WOLF_GROWL;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.WOLF_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.WOLF_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 0.6f;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4,
                state -> state.setAndContinue(state.isMoving() ? WALK : IDLE))
                .triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
