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
 * away, it leaps at them and runs faster for a few seconds (once every 5 seconds). Slow heavies also throw rocks
 * (see {@link #throwRock}). Draft numbers.
 */
public final class AntiKite {
    public static final double KITE_RANGE = 8.0;
    public static final int COOLDOWN_TICKS = 100;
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
        mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 80, 1, false, false));
        leapAt(mob, shooter, 1.0);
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
