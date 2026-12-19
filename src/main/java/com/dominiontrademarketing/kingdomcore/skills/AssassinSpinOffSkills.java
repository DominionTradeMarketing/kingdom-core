package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * The Assassin's spin-off classes (see {@link SpinOffSkills} for how spin-offs work). Numbers are Draft.
 *
 * <p>Vampire, trait Nightblood (in curse/Curses): Blood Bite, Bat Swarm, Mist Form, Blood Thirst, Crimson Feast.
 * <p>Hexblade, trait Hex (skill hits hex; hexed enemies take 15% more from you and hit you 15% weaker): Curse Brand,
 * Soul Rend, Dark Pact, Malediction, Cursed Edge.
 */
final class AssassinSpinOffSkills {
    static final String VAMPIRE = "vampire";
    static final String HEXBLADE = "hexblade";

    static final int HEX_TICKS = 160;
    static final float HEX_TAKEN = 1.15f;
    static final float HEX_DEALT = 0.85f;
    /** Crimson Feast: how much more the Nightblood life steal heals while it lasts. */
    public static final float FEAST_LIFE_STEAL = 3f;

    /** Hexed enemy to the Hexblade who hexed it. Expiry is in {@link Abilities.Timers} under "hex" (by enemy). */
    private static final Map<UUID, UUID> HEXED_BY = new HashMap<>();
    /** Buffs on the player, ended on a class change. */
    static final String[] TIMERS = {"mist_form", "crimson_feast", "malediction"};

    static final Set<String> PASSIVES = Set.of("vampire:blood_thirst", "hexblade:dark_pact", "hexblade:cursed_edge");

    private static final DustParticleOptions BLOOD = new DustParticleOptions(new org.joml.Vector3f(0.6f, 0.05f, 0.05f), 1.2f);
    private static final DustParticleOptions HEX = new DustParticleOptions(new org.joml.Vector3f(0.55f, 0.2f, 0.8f), 1.1f);

    private AssassinSpinOffSkills() {}

    static void register() {
        SkillRegistry.register("vampire:blood_bite", AssassinSpinOffSkills::bloodBite);
        SkillRegistry.register("vampire:bat_swarm", AssassinSpinOffSkills::batSwarm);
        SkillRegistry.register("vampire:mist_form", AssassinSpinOffSkills::mistForm);
        SkillRegistry.register("vampire:crimson_feast", AssassinSpinOffSkills::crimsonFeast);
        SkillRegistry.register("hexblade:curse_brand", AssassinSpinOffSkills::curseBrand);
        SkillRegistry.register("hexblade:soul_rend", AssassinSpinOffSkills::soulRend);
        SkillRegistry.register("hexblade:malediction", AssassinSpinOffSkills::malediction);
    }

    private static long now(ServerPlayer p) {
        return p.server.getTickCount();
    }

    private static void sound(ServerPlayer p, SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    private static LivingEntity inFront(ServerPlayer p, double range) {
        LivingEntity best = Abilities.lookTarget(p, range);
        if (best != null) return best;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity e : Abilities.enemiesInFront(p, range, 0.5)) {
            double d = e.distanceToSqr(p);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ Vampire

    /** 5 + weapon on the enemy in front; heal half of it. */
    private static boolean bloodBite(ServerPlayer p) {
        LivingEntity t = inFront(p, 3.5);
        if (t == null) return Skills.noTarget(p);
        float before = t.getHealth();
        Abilities.hit(p, t, 5f + Abilities.weaponDamage(p));
        float dealt = Math.max(0f, before - Math.max(0f, t.getHealth()));
        if (dealt > 0) p.heal(dealt * 0.5f);
        ServerLevel level = p.serverLevel();
        level.sendParticles(BLOOD, t.getX(), t.getY(0.7), t.getZ(), 14, 0.25, 0.3, 0.25, 0);
        Abilities.line(level, BLOOD, t.position().add(0, t.getBbHeight() * 0.7, 0), p.getEyePosition().subtract(0, 0.3, 0), 0.5);
        sound(p, SoundEvents.GENERIC_DRINK, 0.8f, 0.7f);
        return true;
    }

    /** 5s: each second 2 damage and Slowness to enemies within 5; heal 1 per enemy bitten, up to 3. */
    private static boolean batSwarm(ServerPlayer p) {
        sound(p, SoundEvents.BAT_TAKEOFF, 1.2f, 0.8f);
        Abilities.repeat(p.server, 5, 20, () -> {
            if (!p.isAlive() || !SpinOffs.is(p, VAMPIRE)) return;
            ServerLevel level = p.serverLevel();
            int bitten = 0;
            for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 5)) {
                Abilities.hit(p, t, 2f);
                t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 0), p);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, t.getX(), t.getY(1.0), t.getZ(), 3, 0.2, 0.3, 0.2, 0.01);
                bitten++;
            }
            if (bitten > 0) p.heal(Math.min(3, bitten));
            Abilities.ring(level, ParticleTypes.SMOKE, p.position().add(0, 1.2, 0), 2.5, 14);
            sound(p, SoundEvents.BAT_AMBIENT, 0.7f, 0.9f);
        });
        // the first bite lands at once, so the swarm is felt the moment the key is pressed
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 5)) {
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 0), p);
        }
        return true;
    }

    /** 3s: can't be hurt, fast, fires out, enemies lose you. A hit of your own ends it. */
    private static boolean mistForm(ServerPlayer p) {
        Abilities.Timers.set("mist_form", p.getUUID(), now(p) + 60);
        p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 60, 0, false, false));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 2, false, false));
        p.clearFire();
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 12)) {
            if (t instanceof Mob mob && mob.getTarget() == p) mob.setTarget(null);
        }
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY(1.0), p.getZ(), 40, 0.5, 0.8, 0.5, 0.02);
        Abilities.repeat(p.server, 12, 5, () -> {
            if (p.isAlive() && misty(p)) level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY(0.8), p.getZ(), 4, 0.3, 0.5, 0.3, 0.01);
        });
        sound(p, SoundEvents.PHANTOM_FLAP, 1f, 0.6f);
        return true;
    }

    /** True while Mist Form lasts: nothing hurts the player. */
    static boolean misty(ServerPlayer p) {
        return Abilities.Timers.active("mist_form", p.getUUID(), now(p));
    }

    /** 10s: Strength I, 4 hearts of shield, life steal x3 (curse/Curses reads {@link #feasting}). */
    private static boolean crimsonFeast(ServerPlayer p) {
        Abilities.Timers.set("crimson_feast", p.getUUID(), now(p) + 200);
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 0));
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 200, 1));
        ServerLevel level = p.serverLevel();
        level.sendParticles(BLOOD, p.getX(), p.getY(1.0), p.getZ(), 40, 0.5, 0.7, 0.5, 0);
        Abilities.repeat(p.server, 10, 20, () -> {
            if (p.isAlive() && feasting(p)) level.sendParticles(BLOOD, p.getX(), p.getY(1.0), p.getZ(), 8, 0.4, 0.6, 0.4, 0);
        });
        sound(p, SoundEvents.WITHER_AMBIENT, 0.5f, 1.4f);
        p.displayClientMessage(net.minecraft.network.chat.Component.literal("The feast begins")
                .withStyle(net.minecraft.ChatFormatting.DARK_RED), true);
        return true;
    }

    /** True while Crimson Feast lasts. */
    public static boolean feasting(ServerPlayer p) {
        return Abilities.Timers.active("crimson_feast", p.getUUID(), now(p));
    }

    // ------------------------------------------------------------------ Hexblade

    /** Puts (or renews) {@code p}'s Hex on {@code t}. It never shortens a longer Hex of their own (Malediction's). */
    static void hex(ServerPlayer p, LivingEntity t, int ticks) {
        if (t == p || !t.isAlive()) return;
        boolean fresh = !hexedBy(t, p);
        long until = now(p) + ticks;
        Long old = fresh ? null : Abilities.Timers.until("hex", t.getUUID());
        HEXED_BY.put(t.getUUID(), p.getUUID());
        Abilities.Timers.set("hex", t.getUUID(), old == null ? until : Math.max(old, until));
        if (fresh) {
            p.serverLevel().sendParticles(ParticleTypes.WITCH, t.getX(), t.getY(1.0) + 0.2, t.getZ(), 12, 0.3, 0.3, 0.3, 0.02);
        }
    }

    /** True if {@code t} carries a live Hex from {@code p}. */
    static boolean hexedBy(Entity t, ServerPlayer p) {
        return p.getUUID().equals(HEXED_BY.get(t.getUUID())) && Abilities.Timers.active("hex", t.getUUID(), now(p));
    }

    /** 4 damage at range 16, the Hex (as any skill hit) and Weakness 6s. */
    private static boolean curseBrand(ServerPlayer p) {
        LivingEntity t = Abilities.assistTarget(p, 16);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, ParticleTypes.WITCH, p.getEyePosition().subtract(0, 0.3, 0), t.position().add(0, t.getBbHeight() * 0.6, 0), 0.5);
        Abilities.hit(p, t, 4f);
        hex(p, t, HEX_TICKS);
        t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 120, 0), p);
        level.sendParticles(HEX, t.getX(), t.getY(1.0), t.getZ(), 16, 0.3, 0.4, 0.3, 0);
        sound(p, SoundEvents.EVOKER_CAST_SPELL, 0.8f, 1.3f);
        return true;
    }

    /** 6 + weapon in front; on a hexed enemy double, and the Hex jumps to enemies within 5. */
    private static boolean soulRend(ServerPlayer p) {
        LivingEntity t = inFront(p, 4);
        if (t == null) return Skills.noTarget(p);
        boolean hexed = hexedBy(t, p);
        Vec3 at = t.position();
        float dmg = 6f + Abilities.weaponDamage(p);
        Abilities.hit(p, t, hexed ? dmg * 2f : dmg);
        ServerLevel level = p.serverLevel();
        if (hexed) {
            for (LivingEntity near : Abilities.enemiesNear(p, at, 5)) {
                if (near == t) continue;
                hex(p, near, HEX_TICKS);
                Abilities.line(level, HEX, at.add(0, 1, 0), near.position().add(0, near.getBbHeight() * 0.6, 0), 0.6);
            }
            level.sendParticles(ParticleTypes.SOUL, at.x, at.y + 1, at.z, 14, 0.3, 0.4, 0.3, 0.03);
        }
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, t.getX(), t.getY(0.6), t.getZ(), 1, 0, 0, 0, 0);
        sound(p, hexed ? SoundEvents.WITHER_BREAK_BLOCK : SoundEvents.PLAYER_ATTACK_SWEEP, hexed ? 0.5f : 0.9f, 1.3f);
        return true;
    }

    /** 4 damage and a 12s Hex on everything within 8; for 12s your hexed kills burst (8 damage within 4). */
    private static boolean malediction(ServerPlayer p) {
        Abilities.Timers.set("malediction", p.getUUID(), now(p) + 240);
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 8)) {
            Abilities.hit(p, t, 4f);
            hex(p, t, 240);
            level.sendParticles(HEX, t.getX(), t.getY(1.0), t.getZ(), 12, 0.3, 0.5, 0.3, 0);
        }
        Abilities.ring(level, ParticleTypes.WITCH, p.position().add(0, 0.3, 0), 8, 40);
        Abilities.ring(level, ParticleTypes.WITCH, p.position().add(0, 0.3, 0), 4, 20);
        sound(p, SoundEvents.EVOKER_PREPARE_ATTACK, 1f, 0.7f);
        return true;
    }

    // ------------------------------------------------------------------ hooks (from SpinOffSkills)

    /** The player's own hit on {@code victim}. Returns the new amount. */
    static float onAttack(ServerPlayer p, LivingEntity victim, float amount, boolean skillHit) {
        if (SpinOffs.is(p, VAMPIRE)) {
            // striking gives the mist away
            Abilities.Timers.clear("mist_form", p.getUUID());
            if (Abilities.hasPassive(p, VAMPIRE, "blood_thirst") && victim.getHealth() < victim.getMaxHealth() * 0.5f) amount *= 1.2f;
        } else if (SpinOffs.is(p, HEXBLADE)) {
            boolean hexed = hexedBy(victim, p);
            if (hexed) amount *= HEX_TAKEN;
            if (skillHit) {
                hex(p, victim, HEX_TICKS);
            } else if (hexed && Abilities.hasPassive(p, HEXBLADE, "cursed_edge")) {
                amount += 3f;
                hex(p, victim, HEX_TICKS);
            }
        }
        return amount;
    }

    /** The player {@code v} is hit by {@code attacker}. Returns the new amount. */
    static float onHurt(ServerPlayer v, Entity attacker, float amount) {
        if (attacker != null && SpinOffs.is(v, HEXBLADE) && hexedBy(attacker, v)) amount *= HEX_DEALT;
        return amount;
    }

    static void onKill(ServerPlayer p, LivingEntity dead) {
        if (Abilities.hasPassive(p, VAMPIRE, "blood_thirst")) {
            p.heal(4f);
            p.serverLevel().sendParticles(BLOOD, dead.getX(), dead.getY(0.6), dead.getZ(), 10, 0.3, 0.3, 0.3, 0);
        }
        if (!SpinOffs.is(p, HEXBLADE) || !hexedBy(dead, p)) return;
        HEXED_BY.remove(dead.getUUID());
        Abilities.Timers.clear("hex", dead.getUUID());
        if (Abilities.hasPassive(p, HEXBLADE, "dark_pact")) {
            p.heal(4f);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 80, 1));
        }
        if (Abilities.Timers.active("malediction", p.getUUID(), now(p))) {
            Vec3 at = dead.position();
            ServerLevel level = p.serverLevel();
            level.sendParticles(ParticleTypes.WITCH, at.x, at.y + 0.8, at.z, 30, 0.8, 0.6, 0.8, 0.05);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.5f, 1.5f);
            // next tick, so a chain of bursts doesn't run inside the hit that started it
            Abilities.later(p.server, 1, () -> {
                if (!p.isAlive()) return;
                for (LivingEntity near : Abilities.enemiesNear(p, at, 4)) Abilities.hit(p, near, 8f);
            });
        }
    }

    static void clear(UUID player) {
        for (String timer : TIMERS) Abilities.Timers.clear(timer, player);
    }

    /** Drops hexes whose enemy is gone (called now and then, so the map can't grow for ever). */
    static void prune(long now) {
        HEXED_BY.keySet().removeIf(id -> {
            if (Abilities.Timers.active("hex", id, now)) return false;
            Abilities.Timers.clear("hex", id);
            return true;
        });
    }

    static void reset() {
        HEXED_BY.clear();
    }
}
