package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The Bastion's spin-off classes (see {@link SpinOffSkills} for how spin-offs work). Numbers are Draft.
 *
 * <p>Paladin, trait Oath of Light (your own hits heal you and the most hurt ally near you for 15% of the damage; the
 * undead take 20% more from you): Smite, Lay on Hands, Aura of Devotion, Hammer of Justice, Avenging Wrath.
 * <p>Grave Knight, trait Soul Armor (each enemy hit gives a 6s stack, up to 5, each taking 4% off damage you take):
 * Grave Strike, Chains of the Dead, Death Shroud, Dread Presence, Unholy Ground.
 */
final class BastionSpinOffSkills {
    static final String PALADIN = "paladin";
    static final String GRAVE_KNIGHT = "grave_knight";

    static final float OATH_HEAL = 0.15f;
    static final float UNDEAD_BONUS = 1.2f;
    static final float WRATH_DAMAGE = 1.25f;
    static final float DEVOTION = 0.9f;
    static final int SOUL_ARMOR_MAX = 5;
    static final float SOUL_ARMOR_EACH = 0.04f;
    static final int SOUL_ARMOR_TICKS = 120;

    static final Set<String> PASSIVES = Set.of("paladin:aura_of_devotion", "grave_knight:dread_presence");
    private static final String[] TIMERS = {"avenging_wrath", "death_shroud", "soul_armor"};
    private static final Map<UUID, Integer> SOUL_ARMOR = new HashMap<>();

    private BastionSpinOffSkills() {}

    static void register() {
        SkillRegistry.register("paladin:smite", BastionSpinOffSkills::smite);
        SkillRegistry.register("paladin:lay_on_hands", BastionSpinOffSkills::layOnHands);
        SkillRegistry.register("paladin:hammer_of_justice", BastionSpinOffSkills::hammerOfJustice);
        SkillRegistry.register("paladin:avenging_wrath", BastionSpinOffSkills::avengingWrath);
        SkillRegistry.register("grave_knight:grave_strike", BastionSpinOffSkills::graveStrike);
        SkillRegistry.register("grave_knight:chains_of_the_dead", BastionSpinOffSkills::chainsOfTheDead);
        SkillRegistry.register("grave_knight:death_shroud", BastionSpinOffSkills::deathShroud);
        SkillRegistry.register("grave_knight:unholy_ground", BastionSpinOffSkills::unholyGround);
    }

    private static long now(ServerPlayer p) {
        return p.server.getTickCount();
    }

    private static void sound(ServerPlayer p, SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    /** Bosses and big brutes (more than 100 max health) can't be stunned or pulled, only slowed. */
    private static boolean big(LivingEntity e) {
        return e.getMaxHealth() > 100;
    }

    private static Vec3 chest(LivingEntity e) {
        return e.position().add(0, e.getBbHeight() * 0.6, 0);
    }

    static boolean undead(LivingEntity e) {
        return e.getType().is(EntityTypeTags.UNDEAD);
    }

    /** The ally within {@code range} missing the most health (the player too); null if nobody is hurt. */
    private static LivingEntity mostHurt(ServerPlayer p, double range) {
        LivingEntity best = null;
        float missing = 0.5f;
        for (LivingEntity e : Abilities.alliesNear(p, p.position(), range)) {
            float m = e.getMaxHealth() - e.getHealth();
            if (m > missing) {
                missing = m;
                best = e;
            }
        }
        return best;
    }

    // ------------------------------------------------------------ Paladin

    /** 7 damage at range 16; the undead also burn 3s. */
    private static boolean smite(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 16);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, ParticleTypes.END_ROD, t.position().add(0, t.getBbHeight() + 4, 0), chest(t), 0.4);
        Abilities.hit(p, t, 7f);
        if (undead(t)) t.igniteForSeconds(3);
        level.sendParticles(ParticleTypes.FLASH, t.getX(), t.getY(0.6), t.getZ(), 1, 0, 0, 0, 0);
        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 0.4f, 1.8f);
        sound(p, SoundEvents.BEACON_ACTIVATE, 0.6f, 1.6f);
        return true;
    }

    /** Heal the most hurt ally within 12 (or yourself) for 10 and take off their bad effects. */
    private static boolean layOnHands(ServerPlayer p) {
        LivingEntity t = mostHurt(p, 12);
        if (t == null) t = p;
        t.heal(10f);
        for (MobEffectInstance inst : List.copyOf(t.getActiveEffects())) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) t.removeEffect(inst.getEffect());
        }
        ServerLevel level = p.serverLevel();
        if (t != p) Abilities.line(level, ParticleTypes.END_ROD, chest(p), chest(t), 0.4);
        level.sendParticles(ParticleTypes.HEART, t.getX(), t.getY(1.0), t.getZ(), 8, 0.4, 0.4, 0.4, 0.05);
        level.sendParticles(ParticleTypes.END_ROD, t.getX(), t.getY(0.5), t.getZ(), 20, 0.4, 0.8, 0.4, 0.03);
        sound(p, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.5f, 1.4f);
        return true;
    }

    /** 6 damage at range 16 and stunned 2s (the big ones: Slowness II). */
    private static boolean hammerOfJustice(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 16);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, ParticleTypes.ELECTRIC_SPARK, p.getEyePosition().subtract(0, 0.2, 0), chest(t), 0.4);
        Abilities.hit(p, t, 6f);
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, big(t) ? 1 : 9), p);
        if (!big(t)) t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 2), p);
        level.sendParticles(ParticleTypes.FLASH, t.getX(), t.getY(0.6), t.getZ(), 1, 0, 0, 0, 0);
        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.8f, 1.2f);
        return true;
    }

    /** 12s: hits +25%, Oath of Light heals twice as much. */
    private static boolean avengingWrath(ServerPlayer p) {
        Abilities.Timers.set("avenging_wrath", p.getUUID(), now(p) + 240);
        p.addEffect(new MobEffectInstance(MobEffects.GLOWING, 240, 0, false, false));
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 12, 20, () -> {
            if (!p.isAlive()) return;
            level.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY(1.2), p.getZ(), 6, 0.6, 0.5, 0.6, 0.01);
        });
        for (double r = 1; r <= 3; r += 1) Abilities.ring(level, ParticleTypes.END_ROD, p.position().add(0, 0.3, 0), r, (int) (r * 8));
        sound(p, SoundEvents.BEACON_POWER_SELECT, 1.2f, 1.4f);
        sound(p, SoundEvents.BELL_BLOCK, 1f, 1.2f);
        return true;
    }

    // ------------------------------------------------------------ Grave Knight

    /** The enemy in front (4 blocks): 7 damage, Wither 4s, heal 2. */
    private static boolean graveStrike(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 4);
        if (t == null) {
            List<LivingEntity> front = Abilities.enemiesInFront(p, 4, 0.5);
            if (!front.isEmpty()) t = front.get(0);
        }
        if (t == null) return Skills.noTarget(p);
        Abilities.hit(p, t, 7f);
        t.addEffect(new MobEffectInstance(MobEffects.WITHER, 80, 0), p);
        p.heal(2f);
        p.serverLevel().sendParticles(ParticleTypes.SOUL, t.getX(), t.getY(0.8), t.getZ(), 10, 0.3, 0.4, 0.3, 0.03);
        sound(p, SoundEvents.WITHER_SKELETON_HURT, 1f, 0.7f);
        return true;
    }

    /** Pull every enemy within 10 to you and slow them 3s (the big ones are only slowed). */
    private static boolean chainsOfTheDead(ServerPlayer p) {
        List<LivingEntity> near = Abilities.enemiesNear(p, p.position(), 10);
        if (near.isEmpty()) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : near) {
            Abilities.line(level, ParticleTypes.SMOKE, chest(p), chest(t), 0.5);
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), p);
            if (big(t)) continue;
            Vec3 to = p.position().subtract(t.position());
            double d = Math.max(1, to.horizontalDistance());
            double pull = Math.min(1.6, (d - 1.5) * 0.18);
            if (pull <= 0) continue;
            t.setDeltaMovement(to.x / d * pull, 0.3, to.z / d * pull);
            t.hurtMarked = true;
        }
        sound(p, SoundEvents.CHAIN_BREAK, 1.5f, 0.6f);
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 1.5f, 0.6f);
        return true;
    }

    /** 6s: 20% less damage taken, and whatever hits you withers 3s. */
    private static boolean deathShroud(ServerPlayer p) {
        Abilities.Timers.set("death_shroud", p.getUUID(), now(p) + 120);
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 6, 20, () -> {
            if (!p.isAlive()) return;
            level.sendParticles(ParticleTypes.SOUL, p.getX(), p.getY(1.0), p.getZ(), 8, 0.5, 0.7, 0.5, 0.01);
            level.sendParticles(ParticleTypes.SMOKE, p.getX(), p.getY(0.5), p.getZ(), 10, 0.5, 0.6, 0.5, 0.01);
        });
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 2f, 0.5f);
        sound(p, SoundEvents.WITHER_AMBIENT, 0.4f, 1.2f);
        return true;
    }

    /** 8s (radius 6 around where you stand): enemies 3 damage a second; you heal 1 for each one hit. */
    private static boolean unholyGround(ServerPlayer p) {
        Vec3 center = p.position();
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 8, 20, () -> {
            if (!p.isAlive()) return;
            int n = 0;
            for (LivingEntity t : Abilities.enemiesNear(p, center, 6)) {
                if (Abilities.hit(p, t, 3f)) n++;
            }
            if (n > 0) p.heal(Math.min(4, n));
            Abilities.ring(level, ParticleTypes.SOUL_FIRE_FLAME, center.add(0, 0.2, 0), 6, 36);
            level.sendParticles(ParticleTypes.SOUL, center.x, center.y + 0.3, center.z, 20, 3, 0.1, 3, 0.01);
        });
        Abilities.ring(level, ParticleTypes.SOUL_FIRE_FLAME, center.add(0, 0.2, 0), 6, 36);
        sound(p, SoundEvents.WITHER_SPAWN, 0.4f, 1.6f);
        return true;
    }

    static int soulArmor(ServerPlayer p) {
        if (!Abilities.Timers.active("soul_armor", p.getUUID(), now(p))) {
            SOUL_ARMOR.remove(p.getUUID());
            return 0;
        }
        return SOUL_ARMOR.getOrDefault(p.getUUID(), 0);
    }

    // ------------------------------------------------------------ hooks (from SpinOffSkills)

    /** The player's own hit on {@code victim}. Returns the new amount. */
    static float onAttack(ServerPlayer p, LivingEntity victim, float amount) {
        if (SpinOffs.is(p, PALADIN)) {
            boolean wrath = Abilities.Timers.active("avenging_wrath", p.getUUID(), now(p));
            if (undead(victim)) amount *= UNDEAD_BONUS;
            if (wrath) amount *= WRATH_DAMAGE;
            float heal = amount * OATH_HEAL * (wrath ? 2 : 1);
            p.heal(heal);
            LivingEntity ally = mostHurt(p, 8);
            if (ally != null && ally != p) {
                ally.heal(heal);
                p.serverLevel().sendParticles(ParticleTypes.END_ROD, ally.getX(), ally.getY(1.0), ally.getZ(), 3, 0.2, 0.3, 0.2, 0.01);
            }
        } else if (SpinOffs.is(p, GRAVE_KNIGHT)) {
            int stacks = Math.min(SOUL_ARMOR_MAX, soulArmor(p) + 1);
            SOUL_ARMOR.put(p.getUUID(), stacks);
            Abilities.Timers.set("soul_armor", p.getUUID(), now(p) + SOUL_ARMOR_TICKS);
        }
        return amount;
    }

    /** The player {@code v} is hit. Returns the new amount. */
    static float onHurt(ServerPlayer v, Entity attacker, float amount) {
        if (SpinOffs.is(v, GRAVE_KNIGHT)) {
            amount *= 1f - SOUL_ARMOR_EACH * soulArmor(v);
            if (attacker instanceof LivingEntity a && a != v) {
                if (Abilities.Timers.active("death_shroud", v.getUUID(), now(v))) {
                    amount *= 0.8f;
                    a.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 0), v);
                }
                if (Abilities.hasPassive(v, GRAVE_KNIGHT, "dread_presence")) a.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0), v);
            }
        }
        // Aura of Devotion: a Paladin who has it shields themselves and every player within 8 blocks (once, however many)
        for (ServerPlayer other : v.serverLevel().players()) {
            if (other.distanceToSqr(v) > 64 || !SpinOffs.is(other, PALADIN)) continue;
            if (Abilities.hasPassive(other, PALADIN, "aura_of_devotion")) {
                amount *= DEVOTION;
                break;
            }
        }
        return amount;
    }

    static void clear(UUID player) {
        for (String timer : TIMERS) Abilities.Timers.clear(timer, player);
        SOUL_ARMOR.remove(player);
    }
}
