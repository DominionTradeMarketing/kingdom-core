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
 * Rare boss: Cinderwing, a young ember dragon that circles the badlands by day. It breathes volleys of fire bolts
 * from the air (they burn players, never the land), and its bite sets you alight. Fire can't hurt it.
 */
public class Cinderwing extends Creatures.Flier {
    private static final int BREATH_COOLDOWN = 70;

    private final RareBossCore core = new RareBossCore(this, "cinderwing", BossEvent.BossBarColor.RED);
    private int breathCooldown = 60;
    private int volleyLeft;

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
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        if (tickCount % 8 == 0) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 1.2, getZ(), 2, 0.6, 0.2, 0.6, 0.01);
        }
        if (breathCooldown > 0) breathCooldown--;
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) return;
        if (breathCooldown == 0 && distanceTo(target) > 4 && distanceTo(target) < 28 && hasLineOfSight(target)) {
            breathCooldown = BREATH_COOLDOWN;
            volleyLeft = 3;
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
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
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
