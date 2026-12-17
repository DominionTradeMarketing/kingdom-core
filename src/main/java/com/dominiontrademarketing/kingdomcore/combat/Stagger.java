package com.dominiontrademarketing.kingdomcore.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.rules.CombatSettings;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * Stagger bars. Every player hit fills the enemy's bar (heavier weapons, heavy attacks and skills fill it faster).
 * A full bar staggers the enemy: it stops, its swings miss, and it takes extra damage for a moment. Bosses have a
 * bigger bar and stay immune longer afterwards, so a boss fight gets a few big openings rather than a stun lock.
 * The bar drains if nobody hits for a few seconds. Party members fill the same bar.
 */
public final class Stagger {
    private static final class Bar {
        double value;
        long lastHit;
        long immuneUntil;
    }

    private static final Map<UUID, Bar> BARS = new HashMap<>();

    private Stagger() {}

    /** Adds {@code fill} to the victim's bar. Returns true if this hit staggered it. */
    static boolean add(ServerPlayer p, LivingEntity victim, double fill) {
        if (!victim.isAlive() || fill <= 0) return false;
        CombatSettings s = Combat.settings();
        long now = p.server.getTickCount();
        Bar bar = BARS.computeIfAbsent(victim.getUUID(), k -> new Bar());
        if (now < bar.immuneUntil || victim.hasEffect(ModEffects.STAGGERED)) return false;
        double size = s.staggerBar(victim.getMaxHealth());
        bar.value = s.decayed(bar.value, size, now - bar.lastHit) + fill;
        bar.lastHit = now;
        if (bar.value < size) return false;
        bar.value = 0;
        int ticks = s.staggerTicks(victim.getMaxHealth());
        bar.immuneUntil = now + ticks + s.immuneTicks(victim.getMaxHealth());
        stagger(victim, ticks);
        return true;
    }

    /** Staggers an enemy now: stops it, its swings miss and it takes more damage, for {@code ticks}. */
    public static void stagger(LivingEntity victim, int ticks) {
        victim.addEffect(new MobEffectInstance(ModEffects.STAGGERED, ticks, 0, false, true, true));
        if (victim instanceof Mob mob) mob.getNavigation().stop();
        if (!(victim.level() instanceof ServerLevel level)) return;
        double top = victim.getY() + victim.getBbHeight() + 0.3;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            double r = Math.max(0.5, victim.getBbWidth() * 0.6);
            level.sendParticles(ParticleTypes.CRIT, victim.getX() + Math.cos(a) * r, top, victim.getZ() + Math.sin(a) * r, 2, 0.05, 0.05, 0.05, 0.05);
        }
        level.sendParticles(ParticleTypes.FLASH, victim.getX(), victim.getY(0.6), victim.getZ(), 1, 0, 0, 0, 0);
        level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, SoundSource.PLAYERS, 0.7f, 1.3f);
        level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.35f, 1.8f);
    }

    /** How full the victim's bar is, 0 to 1 (for the self test and debugging). */
    public static double fill(LivingEntity victim, long now) {
        Bar bar = BARS.get(victim.getUUID());
        if (bar == null) return 0;
        CombatSettings s = Combat.settings();
        double size = s.staggerBar(victim.getMaxHealth());
        return Math.min(1, s.decayed(bar.value, size, now - bar.lastHit) / size);
    }

    /** Drops bars nobody has touched for a minute (dead or unloaded enemies). */
    static void sweep(long now) {
        BARS.values().removeIf(b -> now - b.lastHit > 1200 && now > b.immuneUntil);
    }

    static void reset() {
        BARS.clear();
    }
}
