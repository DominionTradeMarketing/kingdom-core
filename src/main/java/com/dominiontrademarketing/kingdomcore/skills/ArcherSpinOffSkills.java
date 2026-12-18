package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Archer's spin-off classes (see {@link SpinOffSkills} for how spin-offs work). Numbers are Draft.
 * Both answer the Archer's real weakness, getting rushed, without raising the damage of a plain shot.
 *
 * <p>Beastmaster, trait Wild Bond (15% less damage taken while a beast is out; beasts hunt what you hit):
 * Hawk Strike, Wolf Pack, Pack Tactics, Bear Roar, Stampede.
 * <p>Spirit Hunter, trait Spirit Step (Roll makes you a spirit for 2s; the next arrow hit within 5s deals 30% more):
 * Spirit Arrow, Wisp Snare, Soul Tracker, Stag Charge, Wild Hunt.
 */
final class ArcherSpinOffSkills {
    static final String BEASTMASTER = "beastmaster";
    static final String SPIRIT_HUNTER = "spirit_hunter";

    static final float WILD_BOND = 0.85f;
    static final float PACK_TACTICS = 1.15f;
    static final int SPIRIT_TICKS = 40;
    static final int SPIRIT_SHOT_TICKS = 100;
    static final float SPIRIT_SHOT = 1.3f;
    static final float SOUL_TRACKER = 1.15f;
    static final float WILD_HUNT_ECHO = 0.5f;
    private static final int PACK_TICKS = 400;

    static final Set<String> PASSIVES = Set.of("beastmaster:pack_tactics", "spirit_hunter:soul_tracker");
    private static final String[] TIMERS = {"spirit", "spirit_shot", "wild_hunt"};

    private ArcherSpinOffSkills() {}

    static void register() {
        SkillRegistry.register("beastmaster:hawk_strike", ArcherSpinOffSkills::hawkStrike);
        SkillRegistry.register("beastmaster:wolf_pack", ArcherSpinOffSkills::wolfPack);
        SkillRegistry.register("beastmaster:bear_roar", ArcherSpinOffSkills::bearRoar);
        SkillRegistry.register("beastmaster:stampede", ArcherSpinOffSkills::stampede);
        SkillRegistry.register("spirit_hunter:spirit_arrow", ArcherSpinOffSkills::spiritArrow);
        SkillRegistry.register("spirit_hunter:wisp_snare", ArcherSpinOffSkills::wispSnare);
        SkillRegistry.register("spirit_hunter:stag_charge", ArcherSpinOffSkills::stagCharge);
        SkillRegistry.register("spirit_hunter:wild_hunt", ArcherSpinOffSkills::wildHunt);
    }

    private static long now(ServerPlayer p) {
        return p.server.getTickCount();
    }

    private static void sound(ServerPlayer p, SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    /** Bosses and big brutes (more than 100 max health) can't be rooted or thrown, only slowed. */
    private static boolean big(LivingEntity e) {
        return e.getMaxHealth() > 100;
    }

    private static void root(ServerPlayer p, LivingEntity t, int ticks) {
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, big(t) ? 1 : 9), p);
    }

    private static Vec3 chest(LivingEntity e) {
        return e.position().add(0, e.getBbHeight() * 0.6, 0);
    }

    /**
     * Something charges {@code length} blocks ahead of the player along the ground, 4 blocks every 2 ticks. Each enemy
     * within 2.5 blocks of its path is hit once and thrown ({@code up} into the air, {@code aside} sideways).
     */
    private static void charge(ServerPlayer p, int length, float damage, double up, double aside, ParticleOptions trail, SoundEvent hoof) {
        ServerLevel level = p.serverLevel();
        Vec3 dir = Abilities.flatLook(p);
        Vec3 start = p.position().add(dir.scale(1.5));
        Set<UUID> hit = new HashSet<>();
        for (int step = 0; step * 4 < length; step++) {
            int n = step;
            Runnable run = () -> {
                if (!p.isAlive()) return;
                for (int i = 0; i < 2; i++) {
                    Vec3 at = start.add(dir.scale(n * 4 + i * 2));
                    level.sendParticles(trail, at.x, at.y + 0.8, at.z, 14, 0.7, 0.6, 0.7, 0.02);
                    level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.1, at.z, 4, 0.6, 0.05, 0.6, 0.01);
                    for (LivingEntity t : Abilities.enemiesNear(p, at, 2.5)) {
                        if (!hit.add(t.getUUID())) continue;
                        Abilities.hit(p, t, damage);
                        if (big(t)) continue;
                        Vec3 side = new Vec3(-dir.z, 0, dir.x);
                        if (t.position().subtract(at).dot(side) < 0) side = side.scale(-1);
                        t.setDeltaMovement(t.getDeltaMovement().add(side.x * aside + dir.x * 0.3, up, side.z * aside + dir.z * 0.3));
                        t.hurtMarked = true;
                    }
                }
                Vec3 at = start.add(dir.scale(n * 4));
                level.playSound(null, at.x, at.y, at.z, hoof, SoundSource.PLAYERS, 1.2f, 0.8f);
            };
            if (n == 0) run.run();
            else Abilities.later(p.server, n * 2, run);
        }
    }

    // ------------------------------------------------------------------ Beastmaster

    /** 5 damage at range 24; slowed and weakened 3s. */
    private static boolean hawkStrike(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 24);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, ParticleTypes.CLOUD, t.position().add(0, t.getBbHeight() + 6, 0), chest(t), 0.5);
        Abilities.hit(p, t, 5f);
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), p);
        t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0), p);
        level.sendParticles(ParticleTypes.CRIT, t.getX(), t.getY(1.0), t.getZ(), 12, 0.3, 0.3, 0.3, 0.2);
        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.PARROT_FLY, SoundSource.PLAYERS, 1.5f, 0.7f);
        sound(p, SoundEvents.PHANTOM_SWOOP, 0.8f, 1.6f);
        return true;
    }

    /** 2 unkillable wolves for 20s. */
    private static boolean wolfPack(ServerPlayer p) {
        if (Summons.call(p, 2, "Pack Wolf", ChatFormatting.GREEN, PACK_TICKS, 5.0, ParticleTypes.CLOUD).isEmpty()) return false;
        sound(p, SoundEvents.WOLF_HOWL, 1.5f, 1.0f);
        return true;
    }

    /** Enemies within 8: thrown back, Slowness II and Weakness I for 4s. */
    private static boolean bearRoar(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 8)) {
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 1), p);
            t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0), p);
            if (t instanceof Mob mob && mob.getTarget() == p && Summons.has(p.getUUID())) {
                List<Wolf> pack = Summons.beasts(p.getUUID(), p.server);
                if (!pack.isEmpty()) mob.setTarget(pack.get(0));
            }
            if (big(t)) continue;
            t.knockback(1.6, p.getX() - t.getX(), p.getZ() - t.getZ());
            t.hurtMarked = true;
        }
        for (double r = 2; r <= 8; r += 2) Abilities.ring(level, ParticleTypes.CLOUD, p.position().add(0, 0.4, 0), r, (int) (r * 6));
        sound(p, SoundEvents.POLAR_BEAR_WARNING, 2f, 0.7f);
        sound(p, SoundEvents.RAVAGER_ROAR, 0.8f, 1.1f);
        return true;
    }

    /** 20 blocks ahead: 12 damage and thrown into the air. */
    private static boolean stampede(ServerPlayer p) {
        charge(p, 20, 12f, 0.7, 0.2, ParticleTypes.POOF, SoundEvents.HORSE_GALLOP);
        sound(p, SoundEvents.RAVAGER_ROAR, 1f, 0.8f);
        sound(p, SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(1).value(), 1f, 1f);
        return true;
    }

    private static boolean beastFights(ServerPlayer p, LivingEntity victim) {
        if (!Summons.has(p.getUUID())) return false;
        for (Wolf beast : Summons.beasts(p.getUUID(), p.server)) {
            if (beast.getTarget() == victim) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ Spirit Hunter

    /** Roll was used: the Spirit Hunter becomes a spirit. */
    static void onRoll(ServerPlayer p) {
        if (!SpinOffs.is(p, SPIRIT_HUNTER)) return;
        long now = now(p);
        Abilities.Timers.set("spirit", p.getUUID(), now + SPIRIT_TICKS);
        Abilities.Timers.set("spirit_shot", p.getUUID(), now + SPIRIT_SHOT_TICKS);
        p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, SPIRIT_TICKS, 0, false, false));
        AABB box = p.getBoundingBox().inflate(24);
        for (Mob mob : p.serverLevel().getEntitiesOfClass(Mob.class, box, m -> m.getTarget() == p)) mob.setTarget(null);
        p.serverLevel().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.getX(), p.getY(1.0), p.getZ(), 20, 0.3, 0.6, 0.3, 0.03);
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 2f, 1.2f);
    }

    /** True while the Spirit Hunter is a spirit: nothing hurts them. */
    static boolean spirit(ServerPlayer p) {
        return Abilities.Timers.active("spirit", p.getUUID(), now(p));
    }

    /** 7 damage at range 30; Slowness II 3s. */
    private static boolean spiritArrow(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 30);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, ParticleTypes.SOUL_FIRE_FLAME, p.getEyePosition().subtract(0, 0.2, 0), chest(t), 0.4);
        Abilities.hit(p, t, 7f);
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), p);
        level.sendParticles(ParticleTypes.SOUL, t.getX(), t.getY(1.0), t.getZ(), 8, 0.3, 0.4, 0.3, 0.02);
        sound(p, SoundEvents.ARROW_SHOOT, 1f, 0.6f);
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 1.5f, 1.4f);
        return true;
    }

    /** A wisp where the player stands for 15s: the first enemy within 3 takes 6 and is rooted 3s. */
    private static boolean wispSnare(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 at = p.position();
        boolean[] sprung = {false};
        Abilities.repeat(p.server, 60, 5, () -> {
            if (sprung[0]) return;
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, at.x, at.y + 0.8, at.z, 3, 0.15, 0.25, 0.15, 0.005);
            List<LivingEntity> near = Abilities.enemiesNear(p, at, 3);
            if (near.isEmpty()) return;
            sprung[0] = true;
            LivingEntity t = near.get(0);
            Abilities.hit(p, t, 6f);
            root(p, t, 60);
            Abilities.ring(level, ParticleTypes.SOUL_FIRE_FLAME, at.add(0, 0.2, 0), 3, 24);
            Abilities.line(level, ParticleTypes.SOUL, at.add(0, 0.8, 0), chest(t), 0.3);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.PLAYERS, 1.2f, 1.4f);
        });
        level.sendParticles(ParticleTypes.SOUL, at.x, at.y + 0.8, at.z, 10, 0.2, 0.3, 0.2, 0.02);
        sound(p, SoundEvents.RESPAWN_ANCHOR_CHARGE, 0.8f, 1.6f);
        return true;
    }

    /** 16 blocks ahead: 8 damage and thrown aside. */
    private static boolean stagCharge(ServerPlayer p) {
        charge(p, 16, 8f, 0.35, 0.9, ParticleTypes.SOUL_FIRE_FLAME, SoundEvents.HORSE_GALLOP);
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 2f, 0.6f);
        return true;
    }

    /** 8s: every arrow hit is followed by a spirit arrow for half its damage. */
    private static boolean wildHunt(ServerPlayer p) {
        Abilities.Timers.set("wild_hunt", p.getUUID(), now(p) + 160);
        ServerLevel level = p.serverLevel();
        for (double r = 1; r <= 3; r += 1) Abilities.ring(level, ParticleTypes.SOUL_FIRE_FLAME, p.position().add(0, 0.3, 0), r, (int) (r * 8));
        sound(p, SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(2).value(), 1.2f, 1f);
        sound(p, SoundEvents.WOLF_HOWL, 1f, 1.4f);
        return true;
    }

    // ------------------------------------------------------------------ hooks (from SpinOffSkills)

    /** The player's own arrow hits {@code victim}. Returns the new amount. */
    static float onArrow(ServerPlayer p, LivingEntity victim, float amount) {
        if (SpinOffs.is(p, BEASTMASTER)) {
            if (Abilities.hasPassive(p, BEASTMASTER, "pack_tactics") && beastFights(p, victim)) amount *= PACK_TACTICS;
        } else if (SpinOffs.is(p, SPIRIT_HUNTER)) {
            long now = now(p);
            if (Abilities.Timers.active("spirit_shot", p.getUUID(), now)) {
                Abilities.Timers.clear("spirit_shot", p.getUUID());
                amount *= SPIRIT_SHOT;
                p.serverLevel().sendParticles(ParticleTypes.SOUL, victim.getX(), victim.getY(1.0), victim.getZ(), 10, 0.3, 0.4, 0.3, 0.03);
            }
            if (Abilities.hasPassive(p, SPIRIT_HUNTER, "soul_tracker") && victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) amount *= SOUL_TRACKER;
            if (Abilities.Timers.active("wild_hunt", p.getUUID(), now)) {
                float echo = amount * WILD_HUNT_ECHO;
                Abilities.later(p.server, 4, () -> {
                    if (!victim.isAlive() || !p.isAlive()) return;
                    victim.invulnerableTime = 0;
                    Abilities.hit(p, victim, echo);
                    p.serverLevel().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, victim.getX(), victim.getY(1.0), victim.getZ(), 8, 0.2, 0.3, 0.2, 0.03);
                });
            }
        }
        return amount;
    }

    /** The player {@code v} is hit. Returns the new amount. */
    static float onHurt(ServerPlayer v, float amount) {
        if (SpinOffs.is(v, BEASTMASTER) && Summons.has(v.getUUID())) amount *= WILD_BOND;
        return amount;
    }

    /** Ends the timers and sends the pack away (class change, logout). */
    static void clear(UUID player, MinecraftServer server) {
        for (String timer : TIMERS) Abilities.Timers.clear(timer, player);
        Summons.dismiss(player, server);
    }
}
