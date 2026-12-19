package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.curse.Curses;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;

/**
 * Skills and traits of the spin-off classes (kingdom_classes with a "parent"). Skills a spin-off keeps from its base
 * class run the base class's code; these are the new ones. Numbers are Draft.
 *
 * <p>Werewolf (Warrior spin-off), trait Moonblood (in curse/Curses): Feral Leap, Howl, Rend, Pack Hunter, Blood Moon.
 * <p>Berserker (Warrior spin-off), trait Blood Frenzy: Reckless Swing, Bloodrush, Unstoppable, Rampage, Undying Rage.
 */
public final class SpinOffSkills {
    public static final String WEREWOLF = "werewolf";
    public static final String BERSERKER = "berserker";

    /** Blood Frenzy: the most extra damage, reached at {@link #FRENZY_FULL_AT} health or less. */
    static final float FRENZY_MAX = 0.40f;
    static final float FRENZY_FULL_AT = 0.10f;

    private static final Map<UUID, Float> UNDYING_DEALT = new HashMap<>();
    private static final String[] TIMERS = {"blood_moon", "bloodrush", "undying", "reckless"};

    private SpinOffSkills() {}

    static void register() {
        SkillRegistry.register("werewolf:feral_leap", SpinOffSkills::feralLeap);
        SkillRegistry.register("werewolf:howl", SpinOffSkills::howl);
        SkillRegistry.register("werewolf:rend", SpinOffSkills::rend);
        SkillRegistry.register("werewolf:blood_moon", SpinOffSkills::bloodMoon);
        SkillRegistry.register("berserker:reckless_swing", SpinOffSkills::recklessSwing);
        SkillRegistry.register("berserker:bloodrush", SpinOffSkills::bloodrush);
        SkillRegistry.register("berserker:undying_rage", SpinOffSkills::undyingRage);
        AssassinSpinOffSkills.register();
        MageSpinOffSkills.register();
        ArcherSpinOffSkills.register();
        BastionSpinOffSkills.register();
    }

    /** Passives this file runs (the boot check compares Passives.KNOWN with the class files). */
    static final Set<String> PASSIVES = passives();

    private static Set<String> passives() {
        Set<String> all = new HashSet<>(Set.of("werewolf:pack_hunter", "berserker:unstoppable", "berserker:rampage"));
        all.addAll(AssassinSpinOffSkills.PASSIVES);
        all.addAll(MageSpinOffSkills.PASSIVES);
        all.addAll(ArcherSpinOffSkills.PASSIVES);
        all.addAll(BastionSpinOffSkills.PASSIVES);
        return Set.copyOf(all);
    }

    private static long now(ServerPlayer p) {
        return p.server.getTickCount();
    }

    private static void sound(ServerPlayer p, SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    private static boolean bleeding(LivingEntity e) {
        return e.hasEffect(ModEffects.BLEEDING);
    }

    private static void bleed(ServerPlayer p, LivingEntity t) {
        t.addEffect(new MobEffectInstance(ModEffects.BLEEDING, 100, 0), p);
    }

    private static final DustParticleOptions BLOOD = new DustParticleOptions(new org.joml.Vector3f(0.6f, 0.05f, 0.05f), 1.2f);

    // ------------------------------------------------------------------ Werewolf

    /** Pounce on the looked-at enemy (12 blocks): 6 + weapon damage, and it bleeds. */
    private static boolean feralLeap(ServerPlayer p) {
        LivingEntity target = Abilities.assistTarget(p, 12);
        if (target == null) return Skills.noTarget(p);
        Vec3 to = target.position().subtract(p.position());
        double dist = Math.max(1.0, to.horizontalDistance());
        Vec3 flat = new Vec3(to.x, 0, to.z).normalize();
        double speed = Math.min(2.2, 0.45 + dist * 0.16);
        p.setDeltaMovement(flat.x * speed, 0.42 + Math.max(0, to.y) * 0.08, flat.z * speed);
        p.hurtMarked = true;
        p.resetFallDistance();
        boolean[] landed = {false};
        Abilities.repeat(p.server, 14, 1, () -> {
            if (landed[0] || !p.isAlive() || !target.isAlive()) return;
            p.serverLevel().sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.3, p.getZ(), 1, 0.1, 0.1, 0.1, 0);
            if (p.distanceTo(target) > 2.4) return;
            landed[0] = true;
            Abilities.hit(p, target, 6f + Abilities.weaponDamage(p));
            bleed(p, target);
            p.serverLevel().sendParticles(BLOOD, target.getX(), target.getY(0.6), target.getZ(), 14, 0.3, 0.3, 0.3, 0);
            sound(p, SoundEvents.WOLF_GROWL, 1f, 0.8f);
        });
        sound(p, SoundEvents.WOLF_AMBIENT, 1f, 0.7f);
        return true;
    }

    /** Allies: Speed I + Strength I 10s. Enemies within 8: Weakness + Slowness 6s. */
    private static boolean howl(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        for (LivingEntity ally : Abilities.alliesNear(p, p.position(), 10)) {
            ally.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0), p);
            ally.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 0), p);
        }
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 8)) {
            t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 120, 0), p);
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 120, 1), p);
            level.sendParticles(ParticleTypes.SMOKE, t.getX(), t.getY(1.0), t.getZ(), 6, 0.2, 0.3, 0.2, 0.01);
        }
        Abilities.ring(level, ParticleTypes.SONIC_BOOM, p.position().add(0, 1, 0), 2.5, 6);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WOLF_HOWL, SoundSource.PLAYERS, 2.5f, 0.6f);
        return true;
    }

    /** Three quick swipes in front: 3 + half weapon each, double on bleeding enemies. */
    private static boolean rend(ServerPlayer p) {
        Abilities.repeat(p.server, 3, 4, () -> {
            if (!p.isAlive()) return;
            float dmg = 3f + Abilities.weaponDamage(p) * 0.5f;
            for (LivingEntity t : Abilities.enemiesInFront(p, 3.2, 0.3)) {
                Abilities.hit(p, t, bleeding(t) ? dmg * 2f : dmg);
                bleed(p, t);
                p.serverLevel().sendParticles(BLOOD, t.getX(), t.getY(0.6), t.getZ(), 6, 0.25, 0.25, 0.25, 0);
            }
            Vec3 look = Abilities.flatLook(p);
            p.serverLevel().sendParticles(ParticleTypes.SWEEP_ATTACK, p.getX() + look.x * 1.6, p.getY(0.6), p.getZ() + look.z * 1.6, 1, 0, 0, 0, 0);
            sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.8f, 1.5f);
        });
        return true;
    }

    /** 12s: wolf form, Strength II, Speed II, Resistance I, hits heal 2. */
    private static boolean bloodMoon(ServerPlayer p) {
        Curses.becomeWolf(p);
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 240, 1));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 240, 1));
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 240, 0));
        Abilities.Timers.set("blood_moon", p.getUUID(), now(p) + 240);
        Abilities.repeat(p.server, 12, 20, () -> {
            if (p.isAlive()) p.serverLevel().sendParticles(BLOOD, p.getX(), p.getY(1.0), p.getZ(), 8, 0.4, 0.6, 0.4, 0);
        });
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WOLF_HOWL, SoundSource.PLAYERS, 3f, 0.5f);
        p.displayClientMessage(Component.literal("The Blood Moon rises in you").withStyle(ChatFormatting.DARK_RED), true);
        return true;
    }

    // ------------------------------------------------------------------ Berserker

    /** 8 + 1.5x weapon on the enemy in front; you take 20% more damage for 3s. */
    private static boolean recklessSwing(ServerPlayer p) {
        LivingEntity target = Abilities.lookTarget(p, 4.5);
        if (target == null) {
            var front = Abilities.enemiesInFront(p, 3.5, 0.5);
            if (front.isEmpty()) return Skills.noTarget(p);
            target = front.get(0);
        }
        Abilities.hit(p, target, 8f + Abilities.weaponDamage(p) * 1.5f);
        Vec3 push = target.position().subtract(p.position());
        target.knockback(0.8, -push.x, -push.z);
        Abilities.Timers.set("reckless", p.getUUID(), now(p) + 60);
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY(0.6), target.getZ(), 20, 0.3, 0.4, 0.3, 0.3);
        level.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY(0.4), target.getZ(), 1, 0, 0, 0, 0);
        sound(p, SoundEvents.ANVIL_LAND, 0.6f, 0.6f);
        return true;
    }

    /** Pay 20% of current health: Strength II + Speed II 8s, hits heal 25% of their damage. */
    private static boolean bloodrush(ServerPlayer p) {
        float cost = p.getHealth() * 0.2f;
        if (p.getHealth() - cost >= 1f) p.setHealth(p.getHealth() - cost);
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 1));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 160, 1));
        Abilities.Timers.set("bloodrush", p.getUUID(), now(p) + 160);
        p.serverLevel().sendParticles(BLOOD, p.getX(), p.getY(1.0), p.getZ(), 30, 0.4, 0.6, 0.4, 0);
        sound(p, SoundEvents.PLAYER_HURT, 1f, 0.6f);
        sound(p, SoundEvents.RAVAGER_ROAR, 0.8f, 1.2f);
        return true;
    }

    /** 6s you can't drop below 1 health; then heal 30% of the damage dealt meanwhile. */
    private static boolean undyingRage(ServerPlayer p) {
        UUID id = p.getUUID();
        Abilities.Timers.set("undying", id, now(p) + 120);
        UNDYING_DEALT.put(id, 0f);
        p.serverLevel().sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY(1.0), p.getZ(), 40, 0.5, 0.8, 0.5, 0.3);
        sound(p, SoundEvents.TOTEM_USE, 0.7f, 0.8f);
        Abilities.repeat(p.server, 6, 20, () -> {
            if (p.isAlive()) p.serverLevel().sendParticles(ParticleTypes.FLAME, p.getX(), p.getY(0.5), p.getZ(), 6, 0.4, 0.5, 0.4, 0.02);
        });
        Abilities.later(p.server, 121, () -> {
            Float dealt = UNDYING_DEALT.remove(id);
            if (dealt == null || !p.isAlive()) return;
            float heal = dealt * 0.3f;
            if (heal > 0) {
                p.heal(heal);
                p.displayClientMessage(Component.literal("Undying Rage: healed " + Math.round(heal) + "").withStyle(ChatFormatting.GOLD), true);
            }
        });
        return true;
    }

    // ------------------------------------------------------------------ hooks (Passives)

    /** Blood Frenzy's multiplier for a Berserker at this health: 1 at full, up to 1.4 at 10% or less. */
    public static float frenzy(float health, float maxHealth) {
        if (maxHealth <= 0) return 1f;
        float missing = 1f - Math.max(0f, Math.min(1f, health / maxHealth));
        return 1f + FRENZY_MAX * Math.min(1f, missing / (1f - FRENZY_FULL_AT));
    }

    /**
     * The player {@code p} hits {@code victim} for {@code amount} (after other passives). Returns the new amount.
     * {@code own} is false for hits that are only credited to the player (a companion's spell, a burn): those get no
     * frenzy and feed no life steal, or a Cleric's smite would heal its owner through Bloodrush.
     */
    static float onAttack(ServerPlayer p, LivingEntity victim, float amount, boolean own) {
        if (!own) return amount;
        Summons.onOwnerHit(p, victim);
        amount = AssassinSpinOffSkills.onAttack(p, victim, amount, Abilities.isSkillHit());
        amount = MageSpinOffSkills.onAttack(p, victim, amount, Abilities.isSkillHit());
        amount = BastionSpinOffSkills.onAttack(p, victim, amount);
        if (SpinOffs.is(p, BERSERKER)) amount *= frenzy(p.getHealth(), p.getMaxHealth());
        if (Abilities.hasPassive(p, WEREWOLF, "pack_hunter") && bleeding(victim)) amount *= 1.2f;
        long now = now(p);
        if (Abilities.Timers.active("bloodrush", p.getUUID(), now)) p.heal(amount * 0.25f);
        if (Abilities.Timers.active("blood_moon", p.getUUID(), now)) p.heal(2f);
        if (Abilities.Timers.active("undying", p.getUUID(), now)) UNDYING_DEALT.merge(p.getUUID(), amount, Float::sum);
        return amount;
    }

    /** The player {@code v} is hit for {@code amount}. Returns the new amount. */
    static float onHurt(ServerPlayer v, Entity attacker, float amount) {
        long now = now(v);
        if (Abilities.Timers.active("reckless", v.getUUID(), now)) amount *= 1.2f;
        if (Abilities.hasPassive(v, BERSERKER, "unstoppable") && v.getHealth() < v.getMaxHealth() * 0.5f) amount *= 0.85f;
        if (Abilities.Timers.active("undying", v.getUUID(), now) && v.getHealth() - amount < 1f) amount = Math.max(0f, v.getHealth() - 1f);
        amount = AssassinSpinOffSkills.onHurt(v, attacker, amount);
        amount = MageSpinOffSkills.onHurt(v, amount);
        amount = ArcherSpinOffSkills.onHurt(v, amount);
        amount = BastionSpinOffSkills.onHurt(v, attacker, amount);
        return amount;
    }

    /** Undying Rage: nothing gets through (true damage, burning, a fall) while it lasts. */
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer v)) return;
        if (!Abilities.Timers.active("undying", v.getUUID(), now(v))) return;
        event.setCanceled(true);
        v.setHealth(1f);
    }

    /** Rampage (kills take 2s off every cooldown) and Pack Hunter (wolf-form kills heal 3 hearts). */
    static void onKill(ServerPlayer p, LivingEntity dead) {
        if (!Abilities.wasEnemy(dead)) return;
        AssassinSpinOffSkills.onKill(p, dead);
        MageSpinOffSkills.onKill(p, dead);
        if (Abilities.hasPassive(p, BERSERKER, "rampage")) {
            var c = Skills.cooldowns(p.getUUID());
            if (c != null) c.shorten(40, p.server.overworld().getGameTime());
        }
        if (Abilities.hasPassive(p, WEREWOLF, "pack_hunter") && Curses.inWolfForm(p)) {
            p.heal(6f);
            p.serverLevel().sendParticles(ParticleTypes.HEART, p.getX(), p.getY(1.2), p.getZ(), 3, 0.3, 0.2, 0.3, 0);
        }
    }

    /** Unstoppable: a hurt Berserker can't be knocked back. */
    public static void onKnockBack(LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer v && Abilities.hasPassive(v, BERSERKER, "unstoppable")
                && v.getHealth() < v.getMaxHealth() * 0.5f) {
            event.setCanceled(true);
        }
    }

    public static void forget(UUID player) {
        clear(player);
    }

    /** Ends every running spin-off buff: on a class change (they belong to the class you left) and on logout. */
    public static void clear(UUID player) {
        for (String timer : TIMERS) Abilities.Timers.clear(timer, player);
        UNDYING_DEALT.remove(player);
        AssassinSpinOffSkills.clear(player);
        MageSpinOffSkills.clear(player, net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer());
        ArcherSpinOffSkills.clear(player, net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer());
        BastionSpinOffSkills.clear(player);
    }

    /** A summoned beast left behind by a crash (nobody summoned it this session) is removed as it loads. */
    public static void onEntityJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && Summons.stray(event.getEntity())) event.setCanceled(true);
    }

    /** Mist Form (Vampire), Spirit Step (Spirit Hunter): nothing hurts the player while it lasts. */
    public static boolean untouchable(ServerPlayer v) {
        return AssassinSpinOffSkills.misty(v) || ArcherSpinOffSkills.spirit(v);
    }

    /** The player's own arrow hit (Beastmaster, Spirit Hunter). Returns the new amount. */
    static float onArrow(ServerPlayer p, LivingEntity victim, float amount) {
        return ArcherSpinOffSkills.onArrow(p, victim, amount);
    }

    /** The Archer family's Roll was used (Spirit Hunter: Spirit Step). */
    static void onRoll(ServerPlayer p) {
        ArcherSpinOffSkills.onRoll(p);
    }

    /** Soul Armor stacks a Grave Knight has right now (0 to 5). */
    public static int soulArmor(ServerPlayer p) {
        return BastionSpinOffSkills.soulArmor(p);
    }

    /** Souls a Necromancer holds right now (0 to 5). */
    public static int souls(ServerPlayer p) {
        return MageSpinOffSkills.souls(p);
    }

    /** Crimson Feast (Vampire): what the Nightblood life steal is multiplied by right now. */
    public static float lifeStealBoost(ServerPlayer p) {
        return AssassinSpinOffSkills.feasting(p) ? AssassinSpinOffSkills.FEAST_LIFE_STEAL : 1f;
    }

    /** For the boot check: Blood Frenzy at full, half and 10% health. */
    public static Set<String> selfCheckPublic() {
        Set<String> bad = new HashSet<>();
        if (Math.abs(frenzy(20, 20) - 1f) > 1e-4) bad.add("Blood Frenzy at full health isn't x1");
        if (Math.abs(frenzy(2, 20) - 1.4f) > 1e-3) bad.add("Blood Frenzy at 10% isn't x1.4");
        if (frenzy(10, 20) <= 1.1f || frenzy(10, 20) >= 1.3f) bad.add("Blood Frenzy at half health is off");
        return bad;
    }
}
