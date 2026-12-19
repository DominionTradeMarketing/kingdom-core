package com.dominiontrademarketing.kingdomcore.combat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.rules.CombatSettings;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.Vec3;

/**
 * Heavy attacks: hold sneak and swing at full charge. What it does depends on the weapon:
 * blade (swords, longswords, tridents) lunges and also cuts up to 2 enemies behind the target;
 * heavy (hammers, axes, maces) slams the ground and hits everything around the target;
 * light (daggers) adds 2 quick extra cuts and a bleed. A sneaking full-draw bow shot is a heavy shot.
 * Heavy hits fill stagger bars much faster. Short cooldown; no stamina.
 */
public final class HeavyAttacks {
    /** Tag on arrows from a heavy (sneaking, full draw) bow shot. */
    public static final String HEAVY_ARROW = "kingdom_core_heavy";

    private static final Map<UUID, Long> READY_AT = new HashMap<>();
    /** The tick a player's current swing turned heavy (Better Combat can hit several enemies in one swing). */
    private static final Map<UUID, Long> HEAVY_TICK = new HashMap<>();
    /** Players whose follow-up already ran this tick, so a swing through 3 enemies slams once. */
    private static final Map<UUID, Long> FOLLOWED_TICK = new HashMap<>();
    /** Set while follow-up hits land, so they aren't heavy themselves. */
    private static boolean following = false;

    private HeavyAttacks() {}

    /** At the start of a swing: is it a heavy one? Sneaking, full charge, a weapon with a heavy, and off cooldown. */
    static void onSwing(ServerPlayer p, Entity target) {
        long now = p.server.getTickCount();
        if (Long.valueOf(now).equals(HEAVY_TICK.get(p.getUUID()))) return;
        if (!p.isShiftKeyDown() || p.getAttackStrengthScale(0.5f) < 0.9f) return;
        if (Combat.settings().heavyBonus(Combat.kind(p.getMainHandItem())) <= 0) return;
        if (now < READY_AT.getOrDefault(p.getUUID(), 0L)) return;
        READY_AT.put(p.getUUID(), now + Combat.settings().heavy().cooldownTicks());
        HEAVY_TICK.put(p.getUUID(), now);
    }

    /** True if the player's melee hit happening now is heavy. */
    public static boolean isHeavyNow(ServerPlayer p) {
        return !following && Long.valueOf(p.server.getTickCount()).equals(HEAVY_TICK.get(p.getUUID()));
    }

    /** A sneaking full-draw bow shot: more damage, and it counts as heavy for stagger. Shares the heavy cooldown. */
    static void onArrow(ServerPlayer p, AbstractArrow arrow) {
        if (arrow.getTags().contains(Abilities.SKILL_PROJECTILE) || !arrow.isCritArrow() || !p.isShiftKeyDown()) return;
        long now = p.server.getTickCount();
        if (now < READY_AT.getOrDefault(p.getUUID(), 0L)) return;
        READY_AT.put(p.getUUID(), now + Combat.settings().heavy().cooldownTicks());
        arrow.addTag(HEAVY_ARROW);
        arrow.setBaseDamage(arrow.getBaseDamage() * 1.5);
        p.serverLevel().sendParticles(ParticleTypes.ELECTRIC_SPARK, arrow.getX(), arrow.getY(), arrow.getZ(), 8, 0.1, 0.1, 0.1, 0.1);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 0.8f, 0.7f);
    }

    /** After a heavy melee hit lands on {@code victim}: the weapon's follow-up (lunge, slam or flurry). */
    static void followUp(ServerPlayer p, LivingEntity victim, String kind) {
        long now = p.server.getTickCount();
        if (Long.valueOf(now).equals(FOLLOWED_TICK.get(p.getUUID()))) return;
        FOLLOWED_TICK.put(p.getUUID(), now);
        CombatSettings.Heavy s = Combat.settings().heavy();
        ServerLevel level = p.serverLevel();
        float base = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE);
        following = true;
        try {
            switch (kind) {
                case "blade" -> {
                    // Lunge: a short step in, and the cut carries through up to 2 enemies behind the target.
                    Vec3 look = Abilities.flatLook(p);
                    p.setDeltaMovement(p.getDeltaMovement().add(look.scale(0.5)));
                    p.hurtMarked = true;
                    Set<LivingEntity> hit = new HashSet<>();
                    for (LivingEntity e : Abilities.enemiesInFront(p, s.lungeRange(), 0.85)) {
                        if (e == victim || hit.size() >= 2) continue;
                        hit.add(e);
                        e.invulnerableTime = 0;
                        e.hurt(p.damageSources().playerAttack(p), base * 0.6f);
                    }
                    Abilities.line(level, ParticleTypes.SWEEP_ATTACK, p.getEyePosition().subtract(0, 0.4, 0),
                            p.getEyePosition().subtract(0, 0.4, 0).add(look.scale(s.lungeRange())), 1.2);
                    level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1f, 0.7f);
                }
                case "heavy" -> {
                    // Slam: everything around the target takes a share and is thrown up a little.
                    Vec3 at = victim.position();
                    for (LivingEntity e : Abilities.enemiesNear(p, at, s.slamRadius())) {
                        if (e == victim) continue;
                        e.invulnerableTime = 0;
                        e.hurt(p.damageSources().playerAttack(p), base * 0.5f);
                        e.push(0, 0.35, 0);
                        e.hurtMarked = true;
                    }
                    Abilities.ring(level, ParticleTypes.CLOUD, at, s.slamRadius() * 0.8, 16);
                    level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y + 0.2, at.z, 1, 0, 0, 0, 0);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.MACE_SMASH_GROUND, SoundSource.PLAYERS, 1f, 0.9f);
                }
                case "light" -> {
                    // Flurry: two more quick cuts on the same target, and it bleeds.
                    float cut = (float) (base * s.flurryHit());
                    for (int i = 1; i <= 2; i++) {
                        Abilities.later(p.server, i * 3, () -> {
                            if (!victim.isAlive() || !p.isAlive() || p.distanceToSqr(victim) > 36) return;
                            victim.invulnerableTime = 0;
                            victim.hurt(p.damageSources().playerAttack(p), cut);
                            p.serverLevel().sendParticles(ParticleTypes.SWEEP_ATTACK, victim.getX(), victim.getY(0.6), victim.getZ(), 1, 0.2, 0.2, 0.2, 0);
                            p.serverLevel().playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.6f, 1.6f);
                        });
                    }
                    victim.addEffect(new MobEffectInstance(ModEffects.BLEEDING, 60, 0), p);
                }
                default -> {}
            }
        } finally {
            following = false;
        }
    }

    /** Ticks until the player's next heavy attack (0 = ready). */
    public static long cooldown(ServerPlayer p) {
        return Math.max(0, READY_AT.getOrDefault(p.getUUID(), 0L) - p.server.getTickCount());
    }

    /** For the self test: makes the player's next hit this tick heavy, as a sneaking full swing would. */
    static void armForTest(ServerPlayer p) {
        READY_AT.remove(p.getUUID());
        HEAVY_TICK.put(p.getUUID(), (long) p.server.getTickCount());
        FOLLOWED_TICK.remove(p.getUUID());
    }

    static void forget(UUID id) {
        READY_AT.remove(id);
        HEAVY_TICK.remove(id);
        FOLLOWED_TICK.remove(id);
    }

    static void reset() {
        READY_AT.clear();
        HEAVY_TICK.clear();
        FOLLOWED_TICK.clear();
    }
}
