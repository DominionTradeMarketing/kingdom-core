package com.dominiontrademarketing.kingdomcore.boss;

import com.dominiontrademarketing.kingdomcore.enemy.Creatures;
import com.dominiontrademarketing.kingdomcore.registry.ModBosses;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Rare boss: the Hollow Stag. A huge stag of mist and bone that walks the forests at night (gone at dawn).
 * It blinks from tree to tree around you, calls spirit wolves of blue light, charges with its antlers, and its
 * presence chills: players near it are slowed. Its glowing antlers light up the fog.
 */
public class HollowStag extends Creatures.GeoMonster {
    private final RareBossCore core = new RareBossCore(this, "hollow_stag", BossEvent.BossBarColor.BLUE);
    private int callCooldown = 100;
    private int blinkCooldown = 160;

    public HollowStag(EntityType<? extends Monster> type, Level level) {
        super(type, level, 100);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 240.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 11.0)
                .add(Attributes.ATTACK_KNOCKBACK, 2.0)
                .add(Attributes.ARMOR, 6.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9)
                .add(Attributes.FOLLOW_RANGE, 40.0)
                .add(Attributes.STEP_HEIGHT, 1.5);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        if (level.isDay() && tickCount > 100) {
            core.leave();
            return;
        }
        if (tickCount % 20 == 0) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 3.2, getZ(), 4, 0.8, 0.4, 0.8, 0.01);
            for (Player p : level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(10), Player::isAlive)) {
                if (!p.isCreative() && !p.isSpectator()) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0), this);
            }
        }
        if (blinkCooldown > 0) blinkCooldown--;
        if (blinkCooldown == 0 && getTarget() != null) {
            blinkCooldown = 200 + random.nextInt(100);
            blink(level, getTarget());
        }
        if (callCooldown > 0) callCooldown--;
        if (callCooldown == 0 && getTarget() != null) {
            callCooldown = 500;
            callWolves(level);
        }
    }

    /** Fades and reappears 6-10 blocks away from its target, somewhere else among the trees. */
    private void blink(ServerLevel level, LivingEntity target) {
        double fx = getX(), fy = getY(), fz = getZ();
        for (int tries = 0; tries < 8; tries++) {
            double a = random.nextDouble() * Math.PI * 2;
            double r = 6 + random.nextDouble() * 4;
            if (randomTeleport(target.getX() + Math.cos(a) * r, target.getY(), target.getZ() + Math.sin(a) * r, false)) {
                level.sendParticles(ParticleTypes.SOUL, fx, fy + 1.5, fz, 25, 0.6, 1.0, 0.6, 0.02);
                level.sendParticles(ParticleTypes.SOUL, getX(), getY() + 1.5, getZ(), 25, 0.6, 1.0, 0.6, 0.02);
                playSound(SoundEvents.ENDERMAN_TELEPORT, 1.5f, 0.5f);
                return;
            }
        }
    }

    /** Up to three spirit wolves at once; they fade after 30 seconds. */
    private void callWolves(ServerLevel level) {
        playSound(SoundEvents.WOLF_HOWL, 3.0f, 1.4f);
        int near = level.getEntitiesOfClass(SpiritWolf.class, getBoundingBox().inflate(24)).size();
        for (int i = near; i < 3; i++) {
            SpiritWolf w = ModBosses.SPIRIT_WOLF.get().create(level);
            if (w == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            w.moveTo(getX() + Math.cos(a) * 4, getY(), getZ() + Math.sin(a) * 4, random.nextFloat() * 360, 0);
            w.setTarget(getTarget());
            w.timed = true;
            level.addFreshEntity(w);
            level.sendParticles(ParticleTypes.SOUL, w.getX(), w.getY() + 0.5, w.getZ(), 12, 0.4, 0.4, 0.4, 0.02);
        }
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
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.SOUL_ESCAPE.value();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.SKELETON_HORSE_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.SKELETON_HORSE_DEATH;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    /** A wolf of blue light, called by the Hollow Stag. Fades after 30 seconds and drops nothing. */
    public static class SpiritWolf extends Creatures.MossWolf {
        /** Only wolves the Stag calls fade after 30 s; one from a spawn egg or /summon stays (it isn't saved anyway). */
        public boolean timed;

        public SpiritWolf(EntityType<? extends Monster> type, Level level) {
            super(type, level);
            this.xpReward = 0;
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Creatures.MossWolf.createAttributes().add(Attributes.MAX_HEALTH, 14.0).add(Attributes.ATTACK_DAMAGE, 4.0);
        }

        @Override
        public void tick() {
            super.tick();
            if (!level().isClientSide && timed && tickCount > 600) {
                ((ServerLevel) level()).sendParticles(ParticleTypes.SOUL, getX(), getY() + 0.5, getZ(), 10, 0.3, 0.3, 0.3, 0.02);
                discard();
            }
        }

        @Override
        protected boolean shouldDropLoot() {
            return false;
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit && target instanceof LivingEntity l) l.setTicksFrozen(Math.min(l.getTicksRequiredToFreeze() + 40, l.getTicksFrozen() + 60));
            return hit;
        }
    }
}
