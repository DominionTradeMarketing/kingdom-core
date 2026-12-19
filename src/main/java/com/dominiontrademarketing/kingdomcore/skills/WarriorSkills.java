package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Warrior: melee damage. Numbers are Draft. */
final class WarriorSkills {
    private WarriorSkills() {}

    static void register() {
        SkillRegistry.register("warrior:charge", WarriorSkills::charge);
        SkillRegistry.register("warrior:cleave", WarriorSkills::cleave);
        SkillRegistry.register("warrior:war_cry", WarriorSkills::warCry);
        SkillRegistry.register("warrior:ground_slam", WarriorSkills::groundSlam);
        SkillRegistry.register("warrior:rage", WarriorSkills::rage);
        SkillRegistry.register("warrior:whirlwind", WarriorSkills::whirlwind);
        SkillRegistry.register("warrior:earthshatter", WarriorSkills::earthshatter);
    }

    private static float weapon(ServerPlayer p) {
        return Abilities.weaponDamage(p);
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    /** Dash about 8 blocks; enemies run through take 6 and are knocked aside. */
    private static boolean charge(ServerPlayer p) {
        Vec3 dir = Abilities.flatLook(p);
        p.setDeltaMovement(dir.x * 1.8, 0.25, dir.z * 1.8);
        p.hurtMarked = true;
        Set<Integer> hit = new HashSet<>();
        Abilities.repeat(p.server, 10, 1, () -> {
            if (!p.isAlive()) return;
            ServerLevel level = p.serverLevel();
            level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.2, p.getZ(), 2, 0.2, 0.05, 0.2, 0);
            for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 1.6)) {
                if (!hit.add(t.getId())) continue;
                Abilities.hit(p, t, 6f);
                Vec3 push = t.position().subtract(p.position());
                t.knockback(1.2, -push.x, -push.z);
                level.sendParticles(ParticleTypes.CRIT, t.getX(), t.getY(0.5), t.getZ(), 10, 0.3, 0.3, 0.3, 0.2);
            }
        });
        sound(p, SoundEvents.RAVAGER_ROAR, 0.6f, 1.4f);
        return true;
    }

    private static boolean cleave(ServerPlayer p) {
        float damage = 4f + weapon(p);
        Vec3 look = Abilities.flatLook(p);
        for (LivingEntity t : Abilities.enemiesInFront(p, 4.0, 0.3)) {
            Abilities.hit(p, t, damage);
            Vec3 to = t.position().subtract(p.position());
            t.knockback(0.5, -to.x, -to.z);
        }
        ServerLevel level = p.serverLevel();
        for (int i = -2; i <= 2; i++) {
            Vec3 arc = look.yRot(i * 0.35f).scale(2.0);
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, p.getX() + arc.x, p.getY(0.6), p.getZ() + arc.z, 1, 0, 0, 0, 0);
        }
        sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 0.8f);
        return true;
    }

    private static boolean warCry(ServerPlayer p) {
        for (LivingEntity ally : Abilities.alliesNear(p, p.position(), 10)) {
            ally.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 0), p);
            p.serverLevel().sendParticles(ParticleTypes.ANGRY_VILLAGER, ally.getX(), ally.getY(1.0) + 0.3, ally.getZ(), 3, 0.3, 0.2, 0.3, 0);
        }
        sound(p, SoundEvents.EVOKER_PREPARE_ATTACK, 1f, 0.7f);
        return true;
    }

    private static boolean groundSlam(ServerPlayer p) {
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 5)) {
            Abilities.hit(p, t, 5f);
            t.setDeltaMovement(t.getDeltaMovement().add(0, 0.8, 0));
            t.hurtMarked = true;
        }
        ServerLevel level = p.serverLevel();
        Abilities.ring(level, ParticleTypes.EXPLOSION, p.position(), 3, 8);
        Abilities.ring(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, p.position(), 4.5, 16);
        sound(p, SoundEvents.GENERIC_EXPLODE.value(), 0.6f, 1.3f);
        return true;
    }

    private static boolean rage(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 1));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 160, 0));
        p.serverLevel().sendParticles(ParticleTypes.LAVA, p.getX(), p.getY(1.0), p.getZ(), 10, 0.4, 0.4, 0.4, 0);
        sound(p, SoundEvents.RAVAGER_ROAR, 1f, 0.9f);
        return true;
    }

    /** Spin for 3 seconds, hitting everything close by every half second. */
    private static boolean whirlwind(ServerPlayer p) {
        Abilities.repeat(p.server, 6, 10, () -> {
            if (!p.isAlive()) return;
            for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 3.5)) Abilities.hit(p, t, 3f + weapon(p) * 0.5f);
            Abilities.ring(p.serverLevel(), ParticleTypes.SWEEP_ATTACK, p.position().add(0, 0.8, 0), 2.0, 6);
            sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.8f, 1.2f);
        });
        return true;
    }

    /** A shockwave travelling 12 blocks forward along the ground. */
    private static boolean earthshatter(ServerPlayer p) {
        Vec3 dir = Abilities.flatLook(p);
        ServerLevel level = p.serverLevel();
        // Follows the ground: up steps, down ledges, and it stops at a wall.
        java.util.List<Vec3> path = Abilities.groundPath(level, p.position(), dir, 12);
        Set<Integer> hit = new HashSet<>();
        for (int i = 1; i <= path.size(); i++) {
            int step = i;
            Vec3 at = path.get(i - 1);
            Abilities.later(p.server, i, () -> {
                level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y + 0.3, at.z, 1, 0.2, 0.1, 0.2, 0);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, at.x, at.y + 0.2, at.z, 3, 0.4, 0.1, 0.4, 0.01);
                for (LivingEntity t : Abilities.enemiesNear(p, at, 1.8)) {
                    if (!hit.add(t.getId())) continue;
                    Abilities.hit(p, t, 9f);
                    t.setDeltaMovement(t.getDeltaMovement().add(0, 0.9, 0));
                    t.hurtMarked = true;
                }
                if (step % 3 == 0) level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.4f, 1.6f);
            });
        }
        return true;
    }
}
