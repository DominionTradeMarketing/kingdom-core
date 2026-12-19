package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.enemy.ai.SmartMeleeGoal;
import com.dominiontrademarketing.kingdomcore.enemy.ai.SmartRangedGoal;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.economy.Coins;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Batch 2 world enemies drawn with the player model (Draft roster, round 2 concept art). Each one has a single
 * clear trick so they're easy to tell apart in a fight.
 */
public final class Wilds {
    private Wilds() {}

    /** The usual melee set: swim, chase, wander, look, fight back and hunt players. */
    static void meleeGoals(PathfinderMob mob, double chase, @Nullable Predicate<LivingEntity> huntWhen) {
        mob.goalSelector.addGoal(0, new FloatGoal(mob));
        mob.goalSelector.addGoal(3, new SmartMeleeGoal(mob, chase, false));
        wander(mob);
        mob.targetSelector.addGoal(1, new HurtByTargetGoal(mob));
        mob.targetSelector.addGoal(2, huntWhen == null
                ? new NearestAttackableTargetGoal<>(mob, Player.class, true)
                : new NearestAttackableTargetGoal<>(mob, Player.class, 10, true, false, huntWhen));
    }

    static void wander(PathfinderMob mob) {
        mob.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(mob, 0.8));
        mob.goalSelector.addGoal(6, new LookAtPlayerGoal(mob, Player.class, 8.0f));
        mob.goalSelector.addGoal(6, new RandomLookAroundGoal(mob));
    }

    static AttributeSupplier.Builder stats(double health, double speed, double damage, double armor) {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, health)
                .add(Attributes.MOVEMENT_SPEED, speed)
                .add(Attributes.ATTACK_DAMAGE, damage)
                .add(Attributes.ARMOR, armor)
                .add(Attributes.FOLLOW_RANGE, 28.0);
    }

    static void effect(Entity target, Holder<MobEffect> effect, int ticks, int amp, Entity source) {
        if (target instanceof LivingEntity living) living.addEffect(new MobEffectInstance(effect, ticks, amp), source);
    }

    /** Base for the humanoids: equipment is handed out on spawn. */
    abstract static class Armed extends HumanoidEnemy {
        Armed(EntityType<? extends Monster> type, Level level, int xp) {
            super(type, level);
            this.xpReward = xp;
        }

        abstract void arm();

        @Override
        protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
            arm();
        }

        @Override
        @Nullable
        public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
            data = super.finalizeSpawn(level, difficulty, reason, data);
            arm();
            return data;
        }
    }

    /** Steals a few coins on a hit and runs; kill it to get them back (plus its own). */
    abstract static class Thief extends Armed {
        private final int stealPerHit;
        private long stolen;
        private int fleeTicks;

        Thief(EntityType<? extends Monster> type, Level level, int xp, int stealPerHit) {
            super(type, level, xp);
            this.stealPerHit = stealPerHit;
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Player.class, 16.0f, 1.2, 1.5, p -> fleeTicks > 0));
            meleeGoals(this, 1.2, null);
        }

        @Override
        public void tick() {
            super.tick();
            if (fleeTicks > 0 && --fleeTicks == 0) setTarget(null);
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit && target instanceof ServerPlayer p && fleeTicks == 0) {
                // thieves can only grab carried coins: banked coins are safe
                long take = Math.min(stealPerHit, Coins.carried(p.server, p.getUUID()));
                if (take > 0 && Coins.spendCash(p, take)) {
                    stolen += take;
                    p.sendSystemMessage(Component.literal(getName().getString() + " stole " + take + " coins. Kill it to get them back.")
                            .withStyle(ChatFormatting.RED));
                    playSound(SoundEvents.ITEM_PICKUP, 1.0f, 1.4f);
                    fleeTicks = 160;
                    setTarget(null);
                }
            }
            return hit;
        }

        @Override
        public void die(DamageSource source) {
            super.die(source);
            if (stolen > 0 && source.getEntity() instanceof ServerPlayer p) {
                Coins.give(p, stolen, "got back stolen coins");
                stolen = 0;
            }
        }

        @Override
        public void addAdditionalSaveData(CompoundTag tag) {
            super.addAdditionalSaveData(tag);
            tag.putLong("Stolen", stolen);
        }

        @Override
        public void readAdditionalSaveData(CompoundTag tag) {
            super.readAdditionalSaveData(tag);
            stolen = tag.getLong("Stolen");
        }
    }

    /** T1 plains: a hooded bandit with a short sword who snatches coins and runs. */
    public static class RoadBandit extends Thief {
        public RoadBandit(EntityType<? extends Monster> type, Level level) {
            super(type, level, 6, 8);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(20, 0.3, 3, 2);
        }

        @Override
        void arm() {
            hold(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
        }
    }

    /** T1 caves: a small goblin with a miner's lamp. Quick, grabs coins and scurries off. */
    public static class TunnelGoblin extends Thief {
        public TunnelGoblin(EntityType<? extends Monster> type, Level level) {
            super(type, level, 4, 4);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(12, 0.34, 2, 0);
        }

        @Override
        public boolean isBaby() {
            return true; // drawn and sized like a child
        }

        @Override
        void arm() {
            hold(EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_PICKAXE));
        }

        @Override
        public float getVoicePitch() {
            return 1.6f;
        }
    }

    /** T2 plains at night: a fast, thin ghoul in packs. Its claws give Hunger: food heals half as much for a while. */
    public static class CarrionGhoul extends Armed {
        public CarrionGhoul(EntityType<? extends Monster> type, Level level) {
            super(type, level, 6);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(18, 0.34, 4, 0);
        }

        @Override
        void arm() {}

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(2, new LeapAtTargetGoal(this, 0.35f));
            meleeGoals(this, 1.3, null);
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit) effect(target, MobEffects.HUNGER, 200, 1, this);
            return hit;
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.ZOMBIE_AMBIENT;
        }

        @Override
        public float getVoicePitch() {
            return 1.4f;
        }
    }

    /** T2 swamps: a witch who throws poison and slowness potions and drinks healing when hurt. */
    public static class BogCrone extends Armed implements RangedAttackMob {
        private int drinkCooldown;

        public BogCrone(EntityType<? extends Monster> type, Level level) {
            super(type, level, 8);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(26, 0.25, 2, 0);
        }

        @Override
        void arm() {
            ItemStack potion = PotionContents.createItemStack(Items.SPLASH_POTION, Potions.POISON);
            hold(EquipmentSlot.MAINHAND, potion);
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(0, new FloatGoal(this));
            this.goalSelector.addGoal(2, new SmartRangedGoal<>(this, 1.0, 60, 10.0f));
            wander(this);
            this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
            this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        }

        @Override
        public void performRangedAttack(LivingEntity target, float power) {
            Holder<net.minecraft.world.item.alchemy.Potion> kind = random.nextBoolean() ? Potions.POISON : Potions.SLOWNESS;
            ThrownPotion potion = new ThrownPotion(level(), this);
            potion.setItem(PotionContents.createItemStack(Items.SPLASH_POTION, kind));
            Vec3 move = target.getDeltaMovement();
            double dx = target.getX() + move.x - getX();
            double dy = target.getEyeY() - 1.1 - getY();
            double dz = target.getZ() + move.z - getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            potion.setXRot(potion.getXRot() + 20.0f);
            potion.shoot(dx, dy + dist * 0.2, dz, 0.75f, 8.0f);
            playSound(SoundEvents.WITCH_THROW, 1.0f, 0.8f + random.nextFloat() * 0.4f);
            level().addFreshEntity(potion);
        }

        @Override
        public void tick() {
            super.tick();
            if (level().isClientSide) return;
            if (drinkCooldown > 0) drinkCooldown--;
            if (drinkCooldown == 0 && getHealth() < getMaxHealth() * 0.4f) {
                drinkCooldown = 400;
                heal(10.0f);
                playSound(SoundEvents.WITCH_DRINK, 1.0f, 0.8f);
            }
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.WITCH_CELEBRATE;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.WITCH_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.WITCH_DEATH;
        }
    }

    /** T3 night: a skeleton in rusty plate. Its shield stops arrows from the front. */
    public static class GraveKnight extends Armed {
        public GraveKnight(EntityType<? extends Monster> type, Level level) {
            super(type, level, 12);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(40, 0.24, 6, 10).add(Attributes.KNOCKBACK_RESISTANCE, 0.5);
        }

        @Override
        void arm() {
            hold(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            hold(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        }

        @Override
        protected void registerGoals() {
            meleeGoals(this, 1.0, null);
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            Vec3 from = source.getSourcePosition();
            if (source.is(DamageTypeTags.IS_PROJECTILE) && from != null) {
                Vec3 look = getViewVector(1.0f);
                Vec3 to = from.subtract(position()).normalize();
                if (look.x * to.x + look.z * to.z > 0.3) {
                    playSound(SoundEvents.SHIELD_BLOCK, 1.0f, 0.9f);
                    return false;
                }
            }
            return super.hurt(source, amount);
        }

        @Override
        public boolean isSensitiveToWater() {
            return false;
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.SKELETON_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.SKELETON_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.SKELETON_DEATH;
        }
    }

    /** T4 night: a necromancer who keeps its distance and raises skeletons (up to four at a time). */
    public static class BoneCaller extends Armed {
        private int summonCooldown = 60;

        public BoneCaller(EntityType<? extends Monster> type, Level level) {
            super(type, level, 16);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(34, 0.26, 3, 2);
        }

        @Override
        void arm() {
            hold(EquipmentSlot.MAINHAND, new ItemStack(Items.BONE));
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(0, new FloatGoal(this));
            this.goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Player.class, 7.0f, 1.0, 1.2));
            wander(this);
            this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
            this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        }

        @Override
        public void tick() {
            super.tick();
            if (!(level() instanceof ServerLevel level) || getTarget() == null) return;
            if (--summonCooldown > 0) return;
            summonCooldown = 200;
            int near = level.getEntitiesOfClass(Skeleton.class, getBoundingBox().inflate(16)).size();
            for (int i = near; i < Math.min(4, near + 2); i++) {
                Skeleton s = EntityType.SKELETON.create(level);
                if (s == null) continue;
                double a = random.nextDouble() * Math.PI * 2;
                s.moveTo(getX() + Math.cos(a) * 2.5, getY(), getZ() + Math.sin(a) * 2.5, random.nextFloat() * 360, 0);
                s.finalizeSpawn(level, level.getCurrentDifficultyAt(s.blockPosition()), MobSpawnType.MOB_SUMMONED, null);
                s.setTarget(getTarget());
                level.addFreshEntity(s);
                level.sendParticles(ParticleTypes.SOUL, s.getX(), s.getY() + 0.5, s.getZ(), 10, 0.3, 0.5, 0.3, 0.02);
            }
            playSound(SoundEvents.EVOKER_PREPARE_SUMMON, 1.0f, 0.8f);
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.EVOKER_AMBIENT;
        }
    }

    /** T2 deserts: a mummy with ember eyes. Its touch sets you on fire; it doesn't burn itself. */
    public static class SunCursed extends Armed {
        public SunCursed(EntityType<? extends Monster> type, Level level) {
            super(type, level, 7);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(28, 0.24, 4, 3);
        }

        @Override
        void arm() {}

        @Override
        protected void registerGoals() {
            meleeGoals(this, 1.0, null);
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit) target.igniteForSeconds(4);
            return hit;
        }

        @Override
        public boolean fireImmune() {
            return true;
        }

        @Override
        public void aiStep() {
            super.aiStep();
            if (level().isClientSide && random.nextInt(6) == 0) {
                level().addParticle(ParticleTypes.SMALL_FLAME, getRandomX(0.4), getRandomY(), getRandomZ(0.4), 0, 0.02, 0);
            }
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.HUSK_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.HUSK_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.HUSK_DEATH;
        }
    }

    /** T3 night: a floating ghost. Every few seconds she screams: everyone close is slowed, weakened and hurt. */
    public static class WailingBanshee extends Armed {
        private int screamCooldown = 80;

        public WailingBanshee(EntityType<? extends Monster> type, Level level) {
            super(type, level, 12);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(24, 0.28, 3, 0).add(Attributes.GRAVITY, 0.02);
        }

        @Override
        void arm() {}

        @Override
        protected void registerGoals() {
            meleeGoals(this, 1.0, null);
        }

        @Override
        public void tick() {
            super.tick();
            if (!(level() instanceof ServerLevel level)) return;
            if (getTarget() == null || --screamCooldown > 0) return;
            screamCooldown = 160;
            playSound(SoundEvents.GHAST_SCREAM, 2.0f, 1.4f);
            level.sendParticles(ParticleTypes.SONIC_BOOM, getX(), getEyeY(), getZ(), 1, 0, 0, 0, 0);
            for (Player p : level.getEntitiesOfClass(Player.class, new AABB(blockPosition()).inflate(8), Player::isAlive)) {
                if (p.isCreative() || p.isSpectator()) continue;
                p.hurt(damageSources().mobAttack(this), 4.0f);
                p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1), this);
                p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 0), this);
            }
        }

        @Override
        public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
            return false;
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.VEX_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.VEX_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.VEX_DEATH;
        }
    }

    /** T3 snowy mountains: a spirit of snow that throws freezing snowballs and chills you on a hit. */
    public static class BlizzardWraith extends Armed implements RangedAttackMob {
        public BlizzardWraith(EntityType<? extends Monster> type, Level level) {
            super(type, level, 12);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return stats(26, 0.3, 4, 0).add(Attributes.GRAVITY, 0.04);
        }

        @Override
        void arm() {}

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(0, new FloatGoal(this));
            this.goalSelector.addGoal(2, new SmartRangedGoal<>(this, 1.0, 30, 12.0f));
            wander(this);
            this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
            this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        }

        @Override
        public void performRangedAttack(LivingEntity target, float power) {
            Snowball ball = new Snowball(level(), this) {
                @Override
                protected void onHitEntity(net.minecraft.world.phys.EntityHitResult hit) {
                    super.onHitEntity(hit);
                    Entity e = hit.getEntity();
                    e.hurt(damageSources().thrown(this, getOwner()), 3.0f);
                    e.setTicksFrozen(Math.min(e.getTicksRequiredToFreeze() + 60, e.getTicksFrozen() + 80));
                    effect(e, MobEffects.MOVEMENT_SLOWDOWN, 60, 1, getOwner());
                }
            };
            double dx = target.getX() - getX();
            double dy = target.getY(0.33) - ball.getY();
            double dz = target.getZ() - getZ();
            ball.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.2, dz, 1.5f, 6.0f);
            playSound(SoundEvents.SNOW_GOLEM_SHOOT, 1.0f, 0.6f);
            level().addFreshEntity(ball);
        }

        @Override
        public boolean canFreeze() {
            return false;
        }

        @Override
        public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
            return false;
        }

        @Override
        public void aiStep() {
            super.aiStep();
            if (level().isClientSide && random.nextInt(3) == 0) {
                level().addParticle(ParticleTypes.SNOWFLAKE, getRandomX(0.5), getRandomY(), getRandomZ(0.5), 0, -0.02, 0);
            }
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.POWDER_SNOW_STEP;
        }

        @Override
        public float getVoicePitch() {
            return 0.6f + Mth.clamp(random.nextFloat(), 0, 0.2f);
        }
    }
}
