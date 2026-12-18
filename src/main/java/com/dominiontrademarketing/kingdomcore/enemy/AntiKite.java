package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * No enemy can just be shot to death from out of reach (person 2026-12-18: "archers can easily just kill him since
 * he's so slow. Not fun at all. Make sure no enemies are like this"). Reference: melee enemies in action RPGs get a
 * gap closer or a ranged option so kiting isn't free (Souls leaps, Skyrim/Witcher trolls throwing rocks).
 * <p>Shared rule for every Kingdom Core enemy without its own ranged attack: shot by a player more than 8 blocks
 * away, it turns on them, crouches for half a second with a growl (the warning), leaps at them and runs faster for a
 * few seconds (once every 7 seconds). It lands winded (slowed for 1 s), so an Archer can roll away or shoot back
 * instead of being run down (person 2026-12-18: "it's easy to get rushed"). Slow heavies also throw rocks
 * (see {@link #throwRock}). Draft numbers.
 */
public final class AntiKite {
    public static final double KITE_RANGE = 8.0;
    public static final int COOLDOWN_TICKS = 140;
    /** Ticks of crouched warning before the leap, and of being winded after landing. Draft. */
    public static final int WINDUP_TICKS = 10;
    public static final int WINDED_TICKS = 20;
    /** Ticks from the leap until it counts as landed. */
    static final int AIR_TICKS = 15;
    private static final String NEXT_TAG = "kingdom_core_antikite_next";

    private AntiKite() {}

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
        if (!(event.getSource().getDirectEntity() instanceof Projectile) || !(event.getSource().getEntity() instanceof ServerPlayer shooter)) return;
        if (!reacts(mob) || mob.distanceTo(shooter) <= KITE_RANGE) return;
        long now = level.getGameTime();
        if (now < mob.getPersistentData().getLong(NEXT_TAG)) return;
        mob.getPersistentData().putLong(NEXT_TAG, now + COOLDOWN_TICKS);
        mob.setTarget(shooter);
        windUp(mob, shooter);
        com.dominiontrademarketing.kingdomcore.skills.Abilities.later(level.getServer(), WINDUP_TICKS, () -> pounce(mob, shooter));
    }

    /** The warning: the enemy stops, crouches and growls, with angry puffs above it. */
    public static void windUp(Mob mob, LivingEntity target) {
        mob.getNavigation().stop();
        mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, WINDUP_TICKS, 6, false, false));
        mob.lookAt(target, 360, 360);
        if (mob.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, mob.getX(), mob.getY() + mob.getBbHeight() + 0.3, mob.getZ(), 3, 0.3, 0.1, 0.3, 0);
        }
        mob.playSound(SoundEvents.RAVAGER_ROAR, 0.8f, 1.5f);
    }

    /** After the warning: leap and rush, then land winded. Does nothing if either side is gone. */
    public static boolean pounce(Mob mob, LivingEntity target) {
        if (!mob.isAlive() || !target.isAlive() || mob.level() != target.level()) return false;
        mob.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        if (!leapAt(mob, target, 1.0)) return false;
        mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 80, 0, false, false));
        if (mob.level() instanceof ServerLevel level) {
            com.dominiontrademarketing.kingdomcore.skills.Abilities.later(level.getServer(), AIR_TICKS, () -> winded(mob));
        }
        return true;
    }

    /** Lands winded: briefly slowed, with a dizzy puff, so the shooter gets a moment to react. */
    public static void winded(Mob mob) {
        if (!mob.isAlive()) return;
        mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, WINDED_TICKS, 3, false, false));
        if (mob.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CRIT, mob.getX(), mob.getY() + mob.getBbHeight() + 0.2, mob.getZ(), 6, 0.3, 0.1, 0.3, 0.05);
        }
    }

    /** Our melee enemies: hostile, ours, no ranged attack of their own, not flying. */
    public static boolean reacts(Mob mob) {
        return mob instanceof Enemy && !(mob instanceof RangedAttackMob) && !mob.isNoGravity()
                && BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace().equals(KingdomCore.MODID)
                && !(mob instanceof Creatures.Flier) && !(mob instanceof com.dominiontrademarketing.kingdomcore.boss.Cinderwing)
                && !(mob instanceof com.dominiontrademarketing.kingdomcore.boss.gate.GateBoss); // gate bosses have their own pulls
    }

    /**
     * Jumps toward the target: about 8 blocks on flat ground at strength 1. Only from the ground.
     * @return true if it jumped
     */
    public static boolean leapAt(Mob mob, LivingEntity target, double strength) {
        if (!mob.onGround() || mob.isInWater()) return false;
        Vec3 d = new Vec3(target.getX() - mob.getX(), 0, target.getZ() - mob.getZ());
        if (d.lengthSqr() < 1.0E-4) return false;
        double reach = Math.min(1.0, d.length() / 10.0);
        Vec3 h = d.normalize().scale(1.1 * strength * Math.max(0.5, reach));
        mob.setDeltaMovement(h.x, 0.55 + 0.15 * strength, h.z);
        mob.hasImpulse = true;
        mob.lookAt(target, 360, 360);
        if (mob.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CLOUD, mob.getX(), mob.getY() + 0.2, mob.getZ(), 8, 0.4, 0.1, 0.4, 0.02);
        }
        mob.playSound(SoundEvents.RAVAGER_STEP, 1.0f, 0.8f);
        return true;
    }

    /**
     * Throws a rock at a target 6 to {@code maxRange} blocks away in sight. Callers keep their own cooldown.
     * @return true if it threw
     */
    public static boolean throwRock(Mob mob, LivingEntity target, double maxRange) {
        if (!mob.hasLineOfSight(target)) return false;
        double dist = mob.distanceTo(target);
        if (dist < 6 || dist > maxRange) return false;
        Trolls.Boulder b = new Trolls.Boulder(ModEnemies.BOULDER.get(), mob, mob.level());
        double dx = target.getX() - mob.getX();
        double dy = target.getY(0.5) - b.getY();
        double dz = target.getZ() - mob.getZ();
        b.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.18, dz, 1.1f, 4.0f);
        mob.playSound(SoundEvents.RAVAGER_ROAR, 1.0f, 1.1f);
        mob.level().addFreshEntity(b);
        return true;
    }
}
