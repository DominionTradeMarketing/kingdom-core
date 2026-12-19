package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Bastion: tank and support. Numbers are Draft. */
final class BastionSkills {
    /** Guardian Link: protected ally to the Bastion. Expiry is in {@link Abilities.Timers} under "guardian_link". */
    static final Map<UUID, UUID> LINKED_TO = new HashMap<>();

    private BastionSkills() {}

    static void register() {
        SkillRegistry.register("bastion:taunt", BastionSkills::taunt);
        SkillRegistry.register("bastion:shield_wall", BastionSkills::shieldWall);
        SkillRegistry.register("bastion:guardian_link", BastionSkills::guardianLink);
        SkillRegistry.register("bastion:shield_bash", BastionSkills::shieldBash);
        SkillRegistry.register("bastion:holy_ground", BastionSkills::holyGround);
        SkillRegistry.register("bastion:rallying_banner", BastionSkills::rallyingBanner);
        SkillRegistry.register("bastion:divine_shield", BastionSkills::divineShield);
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    static boolean taunt(ServerPlayer p) {
        java.util.List<LivingEntity> near = Abilities.enemiesNear(p, p.position(), 12);
        near.removeIf(t -> !(t instanceof Mob));
        // Nothing to taunt: no free Resistance, no cooldown.
        if (near.isEmpty()) return Skills.noTarget(p);
        for (LivingEntity t : near) {
            ((Mob) t).setTarget(p);
            p.serverLevel().sendParticles(ParticleTypes.ANGRY_VILLAGER, t.getX(), t.getY(1.0) + 0.3, t.getZ(), 2, 0.2, 0.2, 0.2, 0);
        }
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 80, 0));
        sound(p, SoundEvents.RAVAGER_ROAR, 0.8f, 0.7f);
        return true;
    }

    private static boolean shieldWall(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 2));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 0));
        for (LivingEntity ally : Abilities.alliesNear(p, p.position(), 6)) {
            if (ally != p) ally.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 0), p);
        }
        Abilities.ring(p.serverLevel(), ParticleTypes.WAX_ON, p.position().add(0, 0.8, 0), 1.2, 16);
        sound(p, SoundEvents.SHIELD_BLOCK, 1f, 0.8f);
        return true;
    }

    private static boolean guardianLink(ServerPlayer p) {
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity ally : Abilities.alliesNear(p, p.position(), 12)) {
            if (ally == p) continue;
            double d = ally.distanceToSqr(p);
            if (d < bestD) {
                bestD = d;
                best = ally;
            }
        }
        if (best == null) {
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("No ally nearby to link"), true);
            return false;
        }
        LivingEntity ally = best;
        LINKED_TO.put(ally.getUUID(), p.getUUID());
        Abilities.Timers.set("guardian_link", ally.getUUID(), p.server.getTickCount() + 200);
        Abilities.repeat(p.server, 10, 20, () -> {
            if (!p.isAlive() || !ally.isAlive() || ally.level() != p.level()) return;
            Abilities.line(p.serverLevel(), ParticleTypes.END_ROD, p.position().add(0, 1, 0), ally.position().add(0, 1, 0), 0.8);
        });
        sound(p, SoundEvents.BEACON_ACTIVATE, 0.8f, 1.5f);
        return true;
    }

    /** Takes half of the damage meant for a linked ally. Returns the damage the ally still takes. */
    static float shareDamage(LivingEntity ally, float amount) {
        UUID bastionId = LINKED_TO.get(ally.getUUID());
        if (bastionId == null || !(ally.level() instanceof ServerLevel level)) return amount;
        if (!Abilities.Timers.active("guardian_link", ally.getUUID(), level.getServer().getTickCount())) {
            LINKED_TO.remove(ally.getUUID());
            return amount;
        }
        ServerPlayer bastion = level.getServer().getPlayerList().getPlayer(bastionId);
        if (bastion == null || !bastion.isAlive() || bastion.level() != ally.level() || bastion == ally) return amount;
        float shared = amount * 0.5f;
        bastion.hurt(bastion.damageSources().magic(), shared);
        return amount - shared;
    }

    private static boolean shieldBash(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 3.5);
        if (t == null) {
            for (LivingEntity e : Abilities.enemiesInFront(p, 3.5, 0.5)) {
                t = e;
                break;
            }
        }
        if (t == null) return Skills.noTarget(p);
        Abilities.hit(p, t, 4f);
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 9), p);
        t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 2), p);
        Vec3 to = t.position().subtract(p.position());
        t.knockback(0.6, -to.x, -to.z);
        p.serverLevel().sendParticles(ParticleTypes.FLASH, t.getX(), t.getY(0.6), t.getZ(), 1, 0, 0, 0, 0);
        sound(p, SoundEvents.ANVIL_LAND, 0.6f, 1.4f);
        return true;
    }

    private static boolean holyGround(ServerPlayer p) {
        Vec3 center = p.position();
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 8, 20, () -> {
            for (LivingEntity ally : Abilities.alliesNear(p, center, 5)) ally.heal(2f);
            Abilities.ring(level, ParticleTypes.END_ROD, center, 5, 28);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, center.x, center.y + 0.3, center.z, 12, 2.5, 0.2, 2.5, 0);
        });
        sound(p, SoundEvents.BEACON_POWER_SELECT, 1f, 1.2f);
        return true;
    }

    private static boolean rallyingBanner(ServerPlayer p) {
        Vec3 center = p.position();
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 10, 20, () -> {
            for (LivingEntity ally : Abilities.alliesNear(p, center, 6)) {
                ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 40, 0), p);
                ally.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 0), p);
            }
            for (double y = 0; y < 3; y += 0.25) level.sendParticles(ParticleTypes.FLAME, center.x, center.y + y, center.z, 1, 0, 0, 0, 0);
            Abilities.ring(level, ParticleTypes.FLAME, center, 6, 24);
        });
        sound(p, SoundEvents.RAID_HORN.value(), 0.5f, 1.2f);
        return true;
    }

    private static boolean divineShield(ServerPlayer p) {
        for (LivingEntity ally : Abilities.alliesNear(p, p.position(), 8)) {
            ally.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 300, 2), p);
            p.serverLevel().sendParticles(ParticleTypes.TOTEM_OF_UNDYING, ally.getX(), ally.getY(0.6), ally.getZ(), 20, 0.4, 0.6, 0.4, 0.2);
        }
        sound(p, SoundEvents.TOTEM_USE, 0.6f, 1.3f);
        return true;
    }
}
