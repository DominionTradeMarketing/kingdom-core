package com.dominiontrademarketing.kingdomcore.combat;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.rules.CombatSettings;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Skill combos: one hit sets an enemy up, another cashes it in. They work across a party, so a Mage's freeze
 * becomes a Warrior's shatter.
 * <ul>
 * <li>Shatter: a heavy hit (heavy attack, hammer, axe or a heavy skill such as Ground Slam) on a frozen enemy.
 *     Big bonus, and the ice breaks.</li>
 * <li>Combust: a burst skill (Meteor, Explosive Arrow, Chain Lightning, Fan of Knives) on a burning enemy.</li>
 * <li>Exposed: Backstab, Execute or Fan of Knives on a staggered or stunned (rooted) enemy.</li>
 * <li>Marked: anyone hitting a glowing (Death Mark or Hunter's Instinct) enemy does a little more.</li>
 * </ul>
 */
final class Combos {
    record Result(double bonus, @Nullable String label) {}

    private Combos() {}

    @Nullable
    static Result check(ServerPlayer p, LivingEntity victim, String kind, boolean heavy, @Nullable String skill) {
        CombatSettings s = Combat.settings();
        double bonus = 0;
        String label = null;
        ServerLevel level = p.serverLevel();
        boolean heavyHit = heavy || "heavy".equals(kind) || s.heavySkill(skill);

        if (heavyHit && victim.isFullyFrozen()) {
            bonus += s.combos().shatter();
            label = "SHATTER!";
            victim.setTicksFrozen(0);
            level.sendParticles(ParticleTypes.SNOWFLAKE, victim.getX(), victim.getY(0.5), victim.getZ(), 30, 0.4, 0.5, 0.4, 0.15);
            level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1f, 0.8f);
        }
        if (s.burstSkill(skill) && com.dominiontrademarketing.kingdomcore.registry.ModEffects.burning(victim)) {
            bonus += s.combos().combust();
            if (label == null) label = "COMBUST!";
            level.sendParticles(ParticleTypes.FLAME, victim.getX(), victim.getY(0.5), victim.getZ(), 25, 0.4, 0.5, 0.4, 0.08);
            level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.8f, 0.8f);
        }
        if (s.exposeSkill(skill) && exposed(victim)) {
            bonus += s.combos().exposed();
            if (label == null) label = "EXPOSED!";
            level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, victim.getX(), victim.getY(0.7), victim.getZ(), 6, 0.3, 0.3, 0.3, 0.1);
        }
        // The assassin who placed a Death Mark already gets +50% from it; everyone else gets the Marked bonus.
        if (victim.hasEffect(MobEffects.GLOWING) && !Abilities.markedBy(victim, p)) bonus += s.combos().marked();
        return bonus > 0 ? new Result(bonus, label) : null;
    }

    /** Staggered, or stunned/rooted by Shield Bash, Snare Arrow or a heavy slow. */
    static boolean exposed(LivingEntity victim) {
        if (victim.hasEffect(ModEffects.STAGGERED)) return true;
        MobEffectInstance slow = victim.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        return slow != null && slow.getAmplifier() >= 5;
    }
}
