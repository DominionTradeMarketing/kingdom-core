package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/** The Mossback's cousins (same GeckoLib body, own colours and tricks). */
public final class Trolls {
    private Trolls() {}

    /** T2 plains and hills: a tan troll that throws boulders at anyone out of reach. Doesn't nap. */
    public static class HillTroll extends MossbackTroll {
        private static final int THROW_COOLDOWN = 80;
        private int throwCooldown = 40;

        public HillTroll(EntityType<? extends Monster> type, Level level) {
            super(type, level);
            this.xpReward = 15;
        }

        public static AttributeSupplier.Builder createAttributes() {
            return MossbackTroll.createAttributes()
                    .add(Attributes.MAX_HEALTH, 70.0)
                    .add(Attributes.ATTACK_DAMAGE, 8.0);
        }

        @Override
        protected boolean naps() {
            return false;
        }

        @Override
        protected float regenPerHalfSecond() {
            return 0.5f;
        }

        @Override
        public void tick() {
            super.tick();
            if (level().isClientSide) return;
            LivingEntity target = getTarget();
            if (throwCooldown > 0) throwCooldown--;
            if (target == null || throwCooldown > 0 || !hasLineOfSight(target)) return;
            double dist = distanceTo(target);
            if (dist < 6 || dist > 20) return;
            throwCooldown = THROW_COOLDOWN;
            Boulder b = new Boulder(ModEnemies.BOULDER.get(), this, level());
            double dx = target.getX() - getX();
            double dy = target.getY(0.5) - b.getY();
            double dz = target.getZ() - getZ();
            b.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.18, dz, 1.1f, 4.0f);
            triggerAnim("main", "attack");
            playSound(SoundEvents.RAVAGER_ROAR, 1.0f, 1.1f);
            level().addFreshEntity(b);
        }
    }

    /** T4 snowy peaks: a pale blue troll in an ice shell. Its blows freeze; fire melts it twice as fast. */
    public static class FrostTroll extends MossbackTroll {
        public FrostTroll(EntityType<? extends Monster> type, Level level) {
            super(type, level);
            this.xpReward = 25;
        }

        public static AttributeSupplier.Builder createAttributes() {
            return MossbackTroll.createAttributes()
                    .add(Attributes.MAX_HEALTH, 90.0)
                    .add(Attributes.ATTACK_DAMAGE, 12.0)
                    .add(Attributes.ARMOR, 10.0);
        }

        @Override
        protected boolean naps() {
            return false;
        }

        /** Heals quickly in the cold, slowly anywhere else. */
        @Override
        protected float regenPerHalfSecond() {
            return level().getBiome(blockPosition()).is(BiomeTags.SPAWNS_SNOW_FOXES) ? 1.5f : 0.5f;
        }

        @Override
        public boolean canFreeze() {
            return false;
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (source.is(DamageTypeTags.IS_FIRE)) amount *= 1.4f; // on top of the Mossback's 1.5x
            return super.hurt(source, amount);
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit && target instanceof LivingEntity living) {
                living.setTicksFrozen(Math.min(living.getTicksRequiredToFreeze() + 100, living.getTicksFrozen() + 120));
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 1), this);
            }
            return hit;
        }
    }

    /** A thrown rock. Hurts and knocks back what it hits; breaks into dust (never places blocks). */
    public static class Boulder extends ThrowableItemProjectile {
        public Boulder(EntityType<? extends Boulder> type, Level level) {
            super(type, level);
        }

        public Boulder(EntityType<? extends Boulder> type, LivingEntity owner, Level level) {
            super(type, owner, level);
        }

        @Override
        protected Item getDefaultItem() {
            return Items.COBBLESTONE;
        }

        @Override
        protected double getDefaultGravity() {
            return 0.05;
        }

        @Override
        protected void onHitEntity(EntityHitResult hit) {
            super.onHitEntity(hit);
            Entity e = hit.getEntity();
            if (e == getOwner()) return;
            e.hurt(damageSources().thrown(this, getOwner()), 7.0f);
            if (e instanceof LivingEntity living) {
                living.knockback(0.8, getX() - e.getX(), getZ() - e.getZ());
            }
        }

        @Override
        protected void onHit(HitResult result) {
            super.onHit(result);
            if (level() instanceof ServerLevel level) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COBBLESTONE.defaultBlockState()),
                        getX(), getY(), getZ(), 20, 0.3, 0.3, 0.3, 0.1);
                level.playSound(null, blockPosition(), SoundEvents.STONE_BREAK, getSoundSource(), 1.0f, 0.7f);
                discard();
            }
        }
    }
}
