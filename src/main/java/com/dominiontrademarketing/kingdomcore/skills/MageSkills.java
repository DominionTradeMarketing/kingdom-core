package com.dominiontrademarketing.kingdomcore.skills;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.anim.MageEffect;
import com.dominiontrademarketing.kingdomcore.anim.MageEffect.Kind;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Mage: area damage. No skill breaks blocks or sets the world on fire. Numbers are Draft. */
final class MageSkills {
    private MageSkills() {}

    static void register() {
        SkillRegistry.register("mage:fireball", MageSkills::fireball);
        SkillRegistry.register("mage:frost_nova", MageSkills::frostNova);
        SkillRegistry.register("mage:blink", MageSkills::blink);
        SkillRegistry.register("mage:chain_lightning", MageSkills::chainLightning);
        SkillRegistry.register("mage:meteor", MageSkills::meteor);
        SkillRegistry.register("mage:arcane_barrier", MageSkills::arcaneBarrier);
        SkillRegistry.register("mage:blizzard", MageSkills::blizzard);
    }

    private static boolean ignite(ServerPlayer p) {
        return Abilities.hasPassive(p, "mage", "ignite");
    }

    private static void burn(ServerPlayer p, LivingEntity t, int seconds) {
        com.dominiontrademarketing.kingdomcore.registry.ModEffects.burn(t, ignite(p) ? seconds * 2 : seconds, p);
    }

    private static void freeze(LivingEntity t, int ticks) {
        t.setTicksFrozen(Math.max(t.getTicksFrozen(), t.getTicksRequiredToFreeze() + ticks));
    }

    private static boolean fireball(ServerPlayer p) {
        LivingEntity target = Abilities.assistTarget(p, 24);
        Vec3 from = p.getEyePosition().subtract(0, 0.2, 0);
        Vec3 impact = target != null ? target.position().add(0, target.getBbHeight() / 2, 0) : Abilities.lookPoint(p, 24);
        ServerLevel level = p.serverLevel();
        MageEffect.send(level, Kind.FIRE, from, impact);
        for (LivingEntity t : Abilities.enemiesNear(p, impact, 2.5)) {
            Abilities.hit(p, t, ignite(p) ? 9f : 7f);
            burn(p, t, 3);
        }
        level.sendParticles(ParticleTypes.EXPLOSION, impact.x, impact.y, impact.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LAVA, impact.x, impact.y, impact.z, 6, 0.5, 0.5, 0.5, 0);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.8f, 1.1f);
        return true;
    }

    private static boolean frostNova(ServerPlayer p) {
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 6)) {
            Abilities.hit(p, t, 4f);
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 3), p);
            freeze(t, 100);
        }
        ServerLevel level = p.serverLevel();
        MageEffect.send(level, Kind.NOVA, p.position());
        Abilities.ring(level, ParticleTypes.SNOWFLAKE, p.position(), 6, 36);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1f, 0.6f);
        return true;
    }

    private static boolean blink(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 dir = p.getViewVector(1f);
        Vec3 start = p.position().add(0, 0.1, 0);
        Vec3 end = start.add(dir.scale(8));
        BlockHitResult hit = level.clip(new ClipContext(p.getEyePosition(), p.getEyePosition().add(dir.scale(8)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.MISS) {
            double dist = Math.max(0, hit.getLocation().distanceTo(p.getEyePosition()) - 0.8);
            end = start.add(dir.scale(dist));
        }
        // Step back until the player fits.
        Vec3 dest = null;
        for (double back = 0; back <= 8; back += 0.5) {
            Vec3 tryAt = end.subtract(dir.scale(back));
            if (level.noCollision(p, p.getBoundingBox().move(tryAt.subtract(p.position())))) {
                dest = tryAt;
                break;
            }
        }
        if (dest == null || dest.distanceTo(start) < 1) {
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("No room to blink"), true);
            return false;
        }
        MageEffect.send(level, Kind.BLINK, p.position(), dest);
        level.sendParticles(ParticleTypes.PORTAL, p.getX(), p.getY() + 1, p.getZ(), 30, 0.3, 0.5, 0.3, 0.5);
        p.teleportTo(dest.x, dest.y, dest.z);
        p.fallDistance = 0;
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, dest.x, dest.y + 1, dest.z, 30, 0.3, 0.5, 0.3, 0.05);
        level.playSound(null, dest.x, dest.y, dest.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.6f);
        return true;
    }

    private static boolean chainLightning(ServerPlayer p) {
        LivingEntity first = Abilities.assistTarget(p, 20);
        if (first == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Set<Integer> hit = new HashSet<>();
        List<LivingEntity> chain = new ArrayList<>();
        LivingEntity current = first;
        while (current != null && chain.size() < 5) {
            chain.add(current);
            hit.add(current.getId());
            LivingEntity next = null;
            double best = 36;
            for (LivingEntity e : Abilities.enemiesNear(p, current.position(), 6)) {
                if (hit.contains(e.getId())) continue;
                double d = e.distanceToSqr(current);
                if (d < best) {
                    best = d;
                    next = e;
                }
            }
            current = next;
        }
        Vec3 from = p.getEyePosition().subtract(0, 0.2, 0);
        List<Vec3> path = new ArrayList<>();
        path.add(from);
        for (LivingEntity t : chain) {
            Vec3 to = t.position().add(0, t.getBbHeight() / 2, 0);
            path.add(to);
            Abilities.hit(p, t, 6f);
        }
        MageEffect.send(level, Kind.CHAIN, path.toArray(Vec3[]::new));
        level.playSound(null, first.getX(), first.getY(), first.getZ(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 0.7f, 1.5f);
        return true;
    }

    private static boolean meteor(ServerPlayer p) {
        Vec3 target = Abilities.groundTarget(p, 32);
        ServerLevel level = p.serverLevel();
        MageEffect.send(level, Kind.FALL, target);
        // The falling smoke stays under the ceiling indoors.
        double smoke = Math.max(0.5, Abilities.headroom(level, target.add(0, 0.2, 0), 8) - 0.3);
        Abilities.repeat(p.server, 6, 5, () -> {
            Abilities.ring(level, ParticleTypes.FLAME, target, 4, 24);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, target.x, target.y + smoke, target.z, 4, 0.5, 0.5, 0.5, 0);
        });
        Abilities.later(p.server, 30, () -> {
            for (LivingEntity t : Abilities.enemiesNear(p, target, 4)) {
                Abilities.hit(p, t, ignite(p) ? 19f : 16f);
                burn(p, t, 5);
                t.setDeltaMovement(t.getDeltaMovement().add(0, 0.6, 0));
                t.hurtMarked = true;
            }
            MageEffect.send(level, Kind.CRATER, target);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, target.x, target.y, target.z, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.LAVA, target.x, target.y, target.z, 30, 2, 0.5, 2, 0);
            level.sendParticles(ParticleTypes.FLAME, target.x, target.y, target.z, 60, 2, 0.5, 2, 0.05);
            level.playSound(null, target.x, target.y, target.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.5f, 0.8f);
        });
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLAZE_AMBIENT, SoundSource.PLAYERS, 1f, 0.5f);
        return true;
    }

    private static boolean arcaneBarrier(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 200, 2));
        Abilities.ring(p.serverLevel(), ParticleTypes.ENCHANT, p.position().add(0, 1, 0), 1.2, 24);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ILLUSIONER_CAST_SPELL, SoundSource.PLAYERS, 1f, 1.2f);
        return true;
    }

    private static boolean blizzard(ServerPlayer p) {
        Vec3 center = Abilities.groundTarget(p, 24);
        ServerLevel level = p.serverLevel();
        MageEffect.send(level, Kind.STORM, center);
        // Snow and cloud stay under the ceiling indoors.
        double room = Abilities.headroom(level, center.add(0, 0.2, 0), 5.3);
        double snowAt = Math.min(3, room * 0.6), cloudAt = Math.max(0.5, room - 0.3);
        Abilities.repeat(p.server, 12, 10, () -> {
            for (LivingEntity t : Abilities.enemiesNear(p, center, 5)) {
                Abilities.hit(p, t, 2f);
                t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 2), p);
                freeze(t, 40);
            }
            level.sendParticles(ParticleTypes.SNOWFLAKE, center.x, center.y + snowAt, center.z, 26, 3, Math.min(1.5, snowAt / 2), 3, 0.05);
            level.sendParticles(ParticleTypes.CLOUD, center.x, center.y + cloudAt, center.z, 5, 3, 0.3, 3, 0);
        });
        level.playSound(null, center.x, center.y, center.z, SoundEvents.POWDER_SNOW_STEP, SoundSource.PLAYERS, 1.5f, 0.5f);
        return true;
    }
}
