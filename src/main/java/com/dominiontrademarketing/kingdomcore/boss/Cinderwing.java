package com.dominiontrademarketing.kingdomcore.boss;

import com.dominiontrademarketing.kingdomcore.enemy.Creatures;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Rare boss: Cinderwing, a young ember dragon that circles the badlands by day. It strafes high above its target,
 * breathing volleys of fire bolts (they burn players, never the land), then swoops down to fight up close for a
 * while before taking off again. Its bite sets you alight. Fire can't hurt it.
 */
public class Cinderwing extends Creatures.Flier {
    private static final int BREATH_COOLDOWN = 70;
    /** Volleys in the air before it comes down to fight. */
    private static final int VOLLEYS_PER_FLIGHT = 3;
    private static final int GROUND_TICKS = 200;

    private final RareBossCore core = new RareBossCore(this, "cinderwing", BossEvent.BossBarColor.RED);
    private int breathCooldown = 60;
    private int volleyLeft;
    private int volleysThisFlight;
    private int groundTicks;

    public Cinderwing(EntityType<? extends Monster> type, Level level) {
        super(type, level, 100);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 250.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FLYING_SPEED, 0.5)
                .add(Attributes.ATTACK_DAMAGE, 10.0)
                .add(Attributes.ARMOR, 8.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9)
                .add(Attributes.FOLLOW_RANGE, 48.0);
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(1, new StrafeGoal());
    }

    /** True while it's circling high and breathing fire; false while it's down fighting. */
    boolean strafing() {
        return groundTicks <= 0;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        if (tickCount % 8 == 0) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 1.2, getZ(), 2, 0.6, 0.2, 0.6, 0.01);
        }
        if (breathCooldown > 0) breathCooldown--;
        if (groundTicks > 0 && --groundTicks == 0) playSound(SoundEvents.ENDER_DRAGON_FLAP, 3.0f, 0.8f); // takes off
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) return;
        if (strafing() && volleyLeft == 0 && volleysThisFlight >= VOLLEYS_PER_FLIGHT) {
            volleysThisFlight = 0;
            groundTicks = GROUND_TICKS;
            playSound(SoundEvents.ENDER_DRAGON_GROWL, 2.5f, 1.0f); // swoops down
        }
        if (strafing() && breathCooldown == 0 && distanceTo(target) > 4 && distanceTo(target) < 28 && hasLineOfSight(target)) {
            breathCooldown = BREATH_COOLDOWN;
            volleyLeft = 3;
            volleysThisFlight++;
            playSound(SoundEvents.ENDER_DRAGON_GROWL, 2.0f, 1.6f);
        }
        if (volleyLeft > 0 && tickCount % 6 == 0) {
            volleyLeft--;
            breathe(level, target);
        }
    }

    /** One fire bolt at the target. Hits players like a blaze bolt; never lights or breaks blocks. */
    private void breathe(ServerLevel level, LivingEntity target) {
        Vec3 mouth = position().add(getLookAngle().scale(1.6)).add(0, 1.0, 0);
        Vec3 dir = new Vec3(target.getX() - mouth.x, target.getY(0.5) - mouth.y, target.getZ() - mouth.z);
        dir = dir.normalize().add(random.triangle(0, 0.06), random.triangle(0, 0.04), random.triangle(0, 0.06));
        SmallFireball bolt = new SmallFireball(level, this, dir.normalize()) {
            @Override
            protected void onHitBlock(BlockHitResult hit) {
                if (!level().isClientSide) discard();
            }
        };
        bolt.setPos(mouth.x, mouth.y, mouth.z);
        level.addFreshEntity(bolt);
        playSound(SoundEvents.BLAZE_SHOOT, 1.5f, 0.7f);
    }

    /** Circles the target about 10 blocks out and 7 up while it breathes fire. Blocks the melee goal meanwhile. */
    private class StrafeGoal extends net.minecraft.world.entity.ai.goal.Goal {
        private double angle;

        StrafeGoal() {
            setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return strafing() && t != null && t.isAlive();
        }

        @Override
        public void start() {
            LivingEntity t = getTarget();
            if (t != null) angle = Math.atan2(getZ() - t.getZ(), getX() - t.getX());
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            angle += 0.035;
            double x = t.getX() + Math.cos(angle) * 10;
            double z = t.getZ() + Math.sin(angle) * 10;
            double y = t.getY() + 7;
            getNavigation().stop();
            getMoveControl().setWantedPosition(x, y, z, 1.0);
            getLookControl().setLookAt(t, 30.0f, 30.0f);
        }
    }

    @Override
    protected void onHit(Entity target) {
        target.igniteForSeconds(4);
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
        tag.putInt("GroundTicks", groundTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
        groundTicks = tag.getInt("GroundTicks");
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.ENDER_DRAGON_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ENDER_DRAGON_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.BLAZE_DEATH;
    }

    @Override
    protected float getSoundVolume() {
        return 1.6f;
    }
}
