package com.dominiontrademarketing.kingdomcore.enemy;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomFlyingGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Batch 2 creature enemies with GeckoLib models (geo/entity/&lt;id&gt;.geo.json from tools/enemies/creatures.py).
 * Each model has idle, walk and attack animations.
 */
public final class Creatures {
    private Creatures() {}

    static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");
    static final RawAnimation HIDDEN_ANIM = RawAnimation.begin().thenLoop("hidden");

    /** A monster drawn with a GeckoLib model; plays "attack" whenever a hit lands. */
    public abstract static class GeoMonster extends Monster implements GeoEntity {
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

        protected GeoMonster(EntityType<? extends Monster> type, Level level, int xp) {
            super(type, level);
            this.xpReward = xp;
        }

        @Override
        protected void registerGoals() {
            Wilds.meleeGoals(this, 1.2, null);
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit) {
                if (!com.dominiontrademarketing.kingdomcore.enemy.ai.EnemyBrain.windUpAnimated(this)) triggerAnim("main", "attack");
                onHit(target);
            }
            return hit;
        }

        /** Extra effect when a melee hit lands. */
        protected void onHit(Entity target) {}

        protected PlayState animate(software.bernie.geckolib.animation.AnimationState<GeoMonster> state) {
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

    /** Flies (no gravity) and chases through the air. */
    public abstract static class Flier extends GeoMonster {
        protected Flier(EntityType<? extends Monster> type, Level level, int xp) {
            super(type, level, xp);
            this.moveControl = new FlyingMoveControl(this, 20, true);
            setNoGravity(true);
        }

        @Override
        protected PathNavigation createNavigation(Level level) {
            FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
            nav.setCanOpenDoors(false);
            nav.setCanFloat(true);
            return nav;
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(0, new FloatGoal(this));
            this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, true));
            this.goalSelector.addGoal(5, new WaterAvoidingRandomFlyingGoal(this, 0.8));
            this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10.0f));
            this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
            this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
            this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        }

        @Override
        public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
            return false;
        }

        @Override
        protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

        static AttributeSupplier.Builder flyStats(double health, double speed, double damage) {
            return Wilds.stats(health, speed, damage, 0).add(Attributes.FLYING_SPEED, speed * 1.6);
        }
    }

    /** Hurting the thorny ones in melee pricks you back. */
    static void prick(LivingEntity self, DamageSource source, float amount) {
        if (source.getDirectEntity() instanceof LivingEntity attacker && attacker.distanceTo(self) < 4 && !self.level().isClientSide) {
            attacker.hurt(self.damageSources().thorns(self), amount);
        }
    }

    // ------------------------------------------------------------------ forests

    /** T1 forests: a round thorny bush on twig legs. Comes in little groups; hitting it pricks you. */
    public static class Thornling extends GeoMonster {
        public Thornling(EntityType<? extends Monster> type, Level level) {
            super(type, level, 3);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Wilds.stats(10, 0.3, 2, 2);
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            boolean hurt = super.hurt(source, amount);
            if (hurt) prick(this, source, 1.0f);
            return hurt;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.SWEET_BERRY_BUSH_BREAK;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.AZALEA_LEAVES_BREAK;
        }
    }

    /** T2 forests: a grey wolf grown over with moss. Hunts in packs; hurt one and the whole pack comes for you. */
    public static class MossWolf extends GeoMonster {
        public MossWolf(EntityType<? extends Monster> type, Level level) {
            super(type, level, 8);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Wilds.stats(26, 0.33, 5, 2);
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(2, new LeapAtTargetGoal(this, 0.4f));
            Wilds.meleeGoals(this, 1.3, null);
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            boolean hurt = super.hurt(source, amount);
            if (hurt && !level().isClientSide && source.getEntity() instanceof LivingEntity attacker) {
                for (MossWolf w : level().getEntitiesOfClass(MossWolf.class, getBoundingBox().inflate(16), w -> w != this && w.getTarget() == null)) {
                    w.setTarget(attacker);
                }
            }
            return hurt;
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return getTarget() != null ? SoundEvents.WOLF_GROWL : SoundEvents.WOLF_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.WOLF_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.WOLF_DEATH;
        }
    }

    /** T2 forests: a brown boar with thorny sticks on its back. Charges from range; hitting it pricks you. */
    public static class ThornBoar extends GeoMonster {
        private int chargeCooldown = 40;
        private int charging;

        public ThornBoar(EntityType<? extends Monster> type, Level level) {
            super(type, level, 9);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Wilds.stats(32, 0.27, 6, 4).add(Attributes.ATTACK_KNOCKBACK, 1.5).add(Attributes.KNOCKBACK_RESISTANCE, 0.5);
        }

        @Override
        public void tick() {
            super.tick();
            if (level().isClientSide) return;
            LivingEntity target = getTarget();
            if (charging > 0) {
                charging--;
                if (target != null) {
                    Vec3 dir = target.position().subtract(position()).multiply(1, 0, 1).normalize();
                    setDeltaMovement(dir.x * 0.6, getDeltaMovement().y, dir.z * 0.6);
                    if (distanceTo(target) < 2.2) {
                        doHurtTarget(target);
                        charging = 0;
                    }
                }
                return;
            }
            if (chargeCooldown > 0) chargeCooldown--;
            if (target != null && chargeCooldown == 0 && onGround()) {
                double d = distanceTo(target);
                if (d > 5 && d < 14 && hasLineOfSight(target)) {
                    chargeCooldown = 100;
                    charging = 30;
                    playSound(SoundEvents.HOGLIN_ANGRY, 1.2f, 1.0f);
                }
            }
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            boolean hurt = super.hurt(source, amount);
            if (hurt) prick(this, source, 2.0f);
            return hurt;
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.HOGLIN_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.HOGLIN_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.HOGLIN_DEATH;
        }
    }

    // ------------------------------------------------------------------ swamps

    /** T1 swamps at night: a floating ball of pale light. Its touch drains you (slowness and a little magic damage). */
    public static class MarshWisp extends Flier {
        public MarshWisp(EntityType<? extends Monster> type, Level level) {
            super(type, level, 4);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return flyStats(10, 0.25, 1);
        }

        @Override
        protected void onHit(Entity target) {
            target.hurt(damageSources().indirectMagic(this, this), 2.0f);
            Wilds.effect(target, MobEffects.MOVEMENT_SLOWDOWN, 80, 1, this);
        }

        @Override
        public void aiStep() {
            super.aiStep();
            if (level().isClientSide && random.nextInt(3) == 0) {
                level().addParticle(ParticleTypes.GLOW, getRandomX(0.4), getRandomY(), getRandomZ(0.4), 0, 0.01, 0);
            }
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.ALLAY_AMBIENT_WITHOUT_ITEM;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.ALLAY_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.ALLAY_DEATH;
        }
    }

    /** T2 swamps: a mud lump with long arms. Barely moves, but drags anyone close into its reach and holds them. */
    public static class MireGrabber extends GeoMonster {
        private int grabCooldown = 40;

        public MireGrabber(EntityType<? extends Monster> type, Level level) {
            super(type, level, 9);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Wilds.stats(36, 0.12, 6, 4).add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
        }

        @Override
        public void tick() {
            super.tick();
            if (level().isClientSide) return;
            if (grabCooldown > 0) grabCooldown--;
            LivingEntity target = getTarget();
            if (target == null || grabCooldown > 0) return;
            double d = distanceTo(target);
            if (d < 6 && d > 1.5) {
                grabCooldown = 100;
                Vec3 pull = position().subtract(target.position()).normalize().scale(0.9);
                target.setDeltaMovement(pull.x, 0.2, pull.z);
                target.hurtMarked = true;
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 3), this);
                triggerAnim("main", "attack");
                playSound(SoundEvents.MUD_BREAK, 1.5f, 0.6f);
            }
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.MUD_HIT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.MUD_BREAK;
        }
    }

    // ------------------------------------------------------------------ mountains

    /** T2 mountains: a winged harpy that swoops down from the cliffs; her talons knock you back. */
    public static class CliffHarpy extends Flier {
        public CliffHarpy(EntityType<? extends Monster> type, Level level) {
            super(type, level, 8);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return flyStats(22, 0.3, 4).add(Attributes.ATTACK_KNOCKBACK, 1.2);
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.PARROT_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.PARROT_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.PARROT_DEATH;
        }

        @Override
        public float getVoicePitch() {
            return 0.7f;
        }
    }

    /** T4 caves: a slow dark-stone golem grown with crystals. Shrugs off swords; picks and maces crack it. */
    public static class CrystalGolem extends MossbackTroll {
        public CrystalGolem(EntityType<? extends Monster> type, Level level) {
            super(type, level);
            this.xpReward = 25;
        }

        public static AttributeSupplier.Builder createAttributes() {
            return MossbackTroll.createAttributes()
                    .add(Attributes.MAX_HEALTH, 80.0)
                    .add(Attributes.ATTACK_DAMAGE, 11.0)
                    .add(Attributes.ARMOR, 12.0)
                    .add(Attributes.MOVEMENT_SPEED, 0.18);
        }

        @Override
        protected boolean naps() {
            return false;
        }

        @Override
        protected float regenPerHalfSecond() {
            return 0.0f;
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (source.getEntity() instanceof LivingEntity attacker) {
                var held = attacker.getMainHandItem();
                boolean cracks = held.is(ItemTags.PICKAXES) || held.is(net.minecraft.world.item.Items.MACE);
                amount *= cracks ? 1.5f : 0.5f;
            }
            boolean hurt = super.hurt(source, amount);
            if (hurt) playSound(SoundEvents.AMETHYST_BLOCK_HIT, 1.2f, 0.8f);
            return hurt;
        }
    }

    // ------------------------------------------------------------------ deserts

    /** T3 deserts: a big sand-coloured scorpion with a purple sting that poisons. */
    public static class DuneScorpion extends GeoMonster {
        public DuneScorpion(EntityType<? extends Monster> type, Level level) {
            super(type, level, 10);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Wilds.stats(30, 0.3, 5, 6);
        }

        @Override
        protected void onHit(Entity target) {
            Wilds.effect(target, MobEffects.POISON, 100, 1, this);
        }

        @Override
        protected SoundEvent getAmbientSound() {
            return SoundEvents.SPIDER_AMBIENT;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.SPIDER_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.SPIDER_DEATH;
        }
    }

    /** T3 deserts: a giant sand worm that waits buried, bursts up when you get close, and burrows away when hurt. */
    public static class DuneBurrower extends GeoMonster {
        private static final EntityDataAccessor<Boolean> HIDDEN = SynchedEntityData.defineId(DuneBurrower.class, EntityDataSerializers.BOOLEAN);
        private int upTicks;
        private boolean fledOnce;

        public DuneBurrower(EntityType<? extends Monster> type, Level level) {
            super(type, level, 14);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Wilds.stats(44, 0.0, 8, 4).add(Attributes.KNOCKBACK_RESISTANCE, 1.0).add(Attributes.FOLLOW_RANGE, 12.0);
        }

        @Override
        protected void defineSynchedData(SynchedEntityData.Builder builder) {
            super.defineSynchedData(builder);
            builder.define(HIDDEN, true);
        }

        public boolean isHidden() {
            return entityData.get(HIDDEN);
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0f));
            this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
            this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, p -> distanceTo(p) < 6));
        }

        @Override
        public void tick() {
            super.tick();
            if (!(level() instanceof ServerLevel level)) return;
            LivingEntity target = getTarget();
            if (isHidden()) {
                if (target != null && distanceTo(target) < 5) {
                    entityData.set(HIDDEN, false);
                    upTicks = 0;
                    playSound(SoundEvents.RAVAGER_ROAR, 1.2f, 1.6f);
                    level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.5, getZ(), 20, 0.6, 0.3, 0.6, 0.05);
                }
            } else if (++upTicks > 200 && (target == null || distanceTo(target) > 8)) {
                burrow(level);
            } else if (target != null && upTicks % 30 == 15 && distanceTo(target) < 4.5) {
                getLookControl().setLookAt(target);
                doHurtTarget(target); // it can't walk: it lunges from where it is
            }
        }

        /** Sinks into the sand and pops up somewhere close by. */
        private void burrow(ServerLevel level) {
            entityData.set(HIDDEN, true);
            level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.5, getZ(), 20, 0.6, 0.3, 0.6, 0.05);
            for (int i = 0; i < 10; i++) {
                int x = (int) getX() + random.nextInt(17) - 8, z = (int) getZ() + random.nextInt(17) - 8;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (level.getBlockState(new BlockPos(x, y - 1, z)).is(net.minecraft.tags.BlockTags.SAND)) {
                    teleportTo(x + 0.5, y, z + 0.5);
                    break;
                }
            }
            setTarget(null);
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            boolean hurt = super.hurt(source, amount);
            if (hurt && !fledOnce && !isHidden() && getHealth() < getMaxHealth() * 0.5f && level() instanceof ServerLevel level) {
                fledOnce = true;
                burrow(level);
            }
            return hurt;
        }

        @Override
        public boolean isPushable() {
            return false;
        }

        @Override
        protected PlayState animate(software.bernie.geckolib.animation.AnimationState<GeoMonster> state) {
            return state.setAndContinue(isHidden() ? HIDDEN_ANIM : IDLE);
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.SNIFFER_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.SNIFFER_DEATH;
        }

        @Override
        public void addAdditionalSaveData(CompoundTag tag) {
            super.addAdditionalSaveData(tag);
            tag.putBoolean("Hidden", isHidden());
            tag.putBoolean("FledOnce", fledOnce);
        }

        @Override
        public void readAdditionalSaveData(CompoundTag tag) {
            super.readAdditionalSaveData(tag);
            if (tag.contains("Hidden")) entityData.set(HIDDEN, tag.getBoolean("Hidden"));
            fledOnce = tag.getBoolean("FledOnce");
        }
    }

    // ------------------------------------------------------------------ night

    /** T1 night anywhere: small red-eyed bats that come in swarms. Weak alone, annoying together. */
    public static class NightBat extends Flier {
        public NightBat(EntityType<? extends Monster> type, Level level) {
            super(type, level, 2);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return flyStats(6, 0.3, 2);
        }

        @Override
        @Nullable
        protected SoundEvent getAmbientSound() {
            return random.nextInt(4) == 0 ? SoundEvents.BAT_AMBIENT : null;
        }

        @Override
        protected SoundEvent getHurtSound(DamageSource source) {
            return SoundEvents.BAT_HURT;
        }

        @Override
        protected SoundEvent getDeathSound() {
            return SoundEvents.BAT_DEATH;
        }
    }
}
