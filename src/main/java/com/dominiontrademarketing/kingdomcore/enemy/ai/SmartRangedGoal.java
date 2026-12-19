package com.dominiontrademarketing.kingdomcore.enemy.ai;

import java.util.EnumSet;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Casters and throwers (Bog Crone, Blizzard Wraith) in place of vanilla's RangedAttackGoal, which stood still and
 * fired. Like ranged enemies in Diablo or WoW: it keeps {@link #KEEP_AWAY} to its range away, strafes side to side,
 * backs off when you rush it, walks closer when it can't see you, and shows a short tell (spell sparks and a sound)
 * before each cast. Draft numbers.
 */
public class SmartRangedGoal<T extends PathfinderMob & RangedAttackMob> extends Goal {
    public static final double KEEP_AWAY = 6.0;
    public static final int CAST_TICKS = 10;

    private final T mob;
    private final double speed;
    private final int interval;
    private final float range;

    private int cooldown;
    private int cast = -1;
    private int repath;
    private float strafeDir = 1;
    private int strafeTimer;
    private int casts;

    public SmartRangedGoal(T mob, double speed, int interval, float range) {
        this.mob = mob;
        this.speed = speed;
        this.interval = interval;
        this.range = range;
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity t = mob.getTarget();
        return t != null && t.isAlive() && !(t instanceof Player p && (p.isCreative() || p.isSpectator()));
    }

    @Override
    public void start() {
        cooldown = Math.max(10, interval / 2);
        cast = -1;
        repath = 0;
        LivingEntity t = mob.getTarget();
        if (t != null) EnemyBrain.onEngage(mob, t);
    }

    @Override
    public void stop() {
        cast = -1;
        mob.getNavigation().stop();
        mob.getMoveControl().strafe(0, 0);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    /** Casts made since this goal was created (tests). */
    public int casts() {
        return casts;
    }

    @Override
    public void tick() {
        LivingEntity t = mob.getTarget();
        if (t == null) return;
        mob.getLookControl().setLookAt(t, 30.0f, 30.0f);
        double dist = mob.distanceTo(t);
        boolean sees = mob.getSensing().hasLineOfSight(t);
        if (cooldown > 0) cooldown--;

        // Spacing
        if (!sees || dist > range) {
            if (--repath <= 0) {
                repath = 8;
                mob.getNavigation().moveTo(t, speed);
            }
        } else if (dist < KEEP_AWAY) {
            if (--repath <= 0 || mob.getNavigation().isDone()) {
                repath = 15;
                Vec3 away = DefaultRandomPos.getPosAway(mob, 10, 4, t.position());
                if (away != null) mob.getNavigation().moveTo(away.x, away.y, away.z, speed * 1.2);
                else mob.getMoveControl().strafe(-0.6f, strafeDir * 0.4f);
            }
        } else {
            mob.getNavigation().stop();
            if (--strafeTimer <= 0) {
                strafeTimer = 30 + mob.getRandom().nextInt(40);
                strafeDir = -strafeDir;
            }
            mob.getMoveControl().strafe(dist > range * 0.8 ? 0.4f : 0.0f, strafeDir * 0.45f);
        }

        // Casting
        if (cast >= 0) {
            if (--cast <= 0) {
                cast = -1;
                if (sees && dist <= range + 2) {
                    mob.performRangedAttack(t, (float) Math.min(1.0, dist / range));
                    casts++;
                }
                cooldown = interval;
            }
        } else if (cooldown <= 0 && sees && dist <= range) {
            cast = CAST_TICKS;
            if (mob.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.WITCH, mob.getX(), mob.getY() + mob.getBbHeight() + 0.2, mob.getZ(), 10, 0.3, 0.2, 0.3, 0.02);
            }
            mob.playSound(SoundEvents.EVOKER_PREPARE_ATTACK, 0.8f, 1.3f);
        }
    }
}
