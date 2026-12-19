package com.dominiontrademarketing.kingdomcore.boss;

import com.dominiontrademarketing.kingdomcore.combat.Stagger;
import com.dominiontrademarketing.kingdomcore.enemy.Creatures;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
import net.minecraft.world.entity.player.Player;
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
        if (target == null || !target.isAlive()) {
            breathWindup = -1;
            return;
        }
        if (strafing() && volleyLeft == 0 && breathWindup < 0 && volleysThisFlight >= VOLLEYS_PER_FLIGHT) {
            volleysThisFlight = 0;
            groundTicks = GROUND_TICKS;
            swooping = true;
            playSound(SoundEvents.ENDER_DRAGON_GROWL, 2.5f, 1.0f); // swoops down
            Telegraphs.tell(level, this, Component.literal("Cinderwing swoops down!").withStyle(ChatFormatting.GOLD));
        }
        // Comes in low and hard: it crashes and is staggered once on the way down (the melee window opens with a bang).
        if (swooping && !strafing() && getY() - target.getY() < 2.5 && distanceTo(target) < 5) {
            swooping = false;
            Stagger.stagger(this, CRASH_TICKS);
            playSound(SoundEvents.GENERIC_BIG_FALL, 2.5f, 0.6f);
            Telegraphs.tell(level, this, Component.literal("Cinderwing crashes down! Strike now!")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }
        if (groundTicks <= 0) swooping = false;
        if (breathWindup >= 0 && breathAt != null) {
            if (breathWindup % 2 == 0) {
                Telegraphs.ring(level, breathAt, BREATH_RADIUS, Telegraphs.RED);
                level.sendParticles(ParticleTypes.FLAME, breathAt.x, breathAt.y + 0.2, breathAt.z, 3, BREATH_RADIUS * 0.4, 0, BREATH_RADIUS * 0.4, 0.01);
            }
            if (--breathWindup < 0) volleyLeft = 3;
        } else if (strafing() && breathCooldown == 0 && distanceTo(target) > 4 && distanceTo(target) < 28 && hasLineOfSight(target)) {
            // Fire rain (play test 2026-12-19: rare boss attacks "didn't make sense"): it marks where you stand with a
            // red ring for BREATH_WINDUP ticks, then three bolts burst there. Step out of the ring.
            breathCooldown = BREATH_COOLDOWN;
            breathAt = target.position();
            breathWindup = BREATH_WINDUP;
            volleysThisFlight++;
            playSound(SoundEvents.ENDER_DRAGON_GROWL, 2.0f, 1.6f);
            Telegraphs.tell(level, this, Component.literal("⚠ Cinderwing marks you for fire: get out of the red ring!")
                    .withStyle(ChatFormatting.RED));
        }
        if (volleyLeft > 0 && tickCount % 6 == 0 && breathAt != null) {
            volleyLeft--;
            breathe(level, breathAt);
        }
    }

    static final int BREATH_WINDUP = 22, CRASH_TICKS = 50;
    static final double BREATH_RADIUS = 2.5;
    private int breathWindup = -1;
    private boolean swooping;
    @javax.annotation.Nullable private Vec3 breathAt;

    /** One fire bolt at the marked spot. It bursts on the ground and burns anyone in the ring; never lights or breaks blocks. */
    private void breathe(ServerLevel level, Vec3 spot) {
        Vec3 mouth = position().add(getLookAngle().scale(1.6)).add(0, 1.0, 0);
        Vec3 aim = spot.add(random.triangle(0, 0.8), 0.1, random.triangle(0, 0.8));
        Vec3 dir = aim.subtract(mouth).normalize();
        Cinderwing self = this;
        SmallFireball bolt = new SmallFireball(level, this, dir) {
            @Override
            protected void onHitBlock(BlockHitResult hit) {
                if (level() instanceof ServerLevel l) {
                    Vec3 at = hit.getLocation();
                    l.sendParticles(ParticleTypes.FLAME, at.x, at.y + 0.2, at.z, 14, 0.8, 0.2, 0.8, 0.03);
                    l.sendParticles(ParticleTypes.LAVA, at.x, at.y + 0.2, at.z, 3, 0.5, 0.1, 0.5, 0);
                    for (Player p : l.getEntitiesOfClass(Player.class, new net.minecraft.world.phys.AABB(at, at).inflate(BREATH_RADIUS, 2, BREATH_RADIUS), Player::isAlive)) {
                        if (p.isCreative() || p.isSpectator() || p.position().distanceTo(spot) > BREATH_RADIUS + 0.5) continue;
                        if (p.hurt(damageSources().fireball(this, self), 5.0f)) p.igniteForSeconds(3);
                    }
                    discard();
                }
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
