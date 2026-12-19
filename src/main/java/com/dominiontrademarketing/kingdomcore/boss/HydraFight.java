package com.dominiontrademarketing.kingdomcore.boss;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's Hydra (play test 2026-12-18: "the hydra boss sucks, doesn't move and i
 * couldn't hit him"). Twilight Forest's Hydra never walks and only takes full damage on an open mouth, so a melee
 * player either hugs its body (no bites, chip damage only) or gets flamed from range. Following how other games run a
 * big many-headed boss (Dragon's Dogma's Hydra: a head that strikes the ground is open to a big hit, losing a head
 * makes the body collapse and wide open; Monster Hunter's topple; Souls-style telegraph, then a punish window), we add:
 *
 * <ul>
 * <li><b>Stalk</b>: it crawls after a target that keeps its distance, so nobody can plink it from the edge.</li>
 * <li><b>Tail sweep</b>: a player hugging the body or tail sees a red ring for 1.5 s, then gets swept out. Dodge
 *     (Left Alt) or step out. Puts melee players back in bite range, where the heads come down to them.</li>
 * <li><b>Charge</b>: a roar and a red lane on the ground for 2 s, then it lunges down the lane. After a charge it's
 *     <b>winded</b> for 3 s.</li>
 * <li><b>Reel</b>: losing a head makes it reel for 5 s.</li>
 * <li>While winded or reeling, <b>every hit counts in full</b> wherever it lands (body, neck, tail, shut mouth), for
 *     every class: swords, arrows, bolts and skills. That's the melee window the fight was missing.</li>
 * <li>Below half health it's <b>enraged</b>: faster, and its sweep and charge come back sooner.</li>
 * </ul>
 * Hits from over 20 blocks still do nothing (Twilight Forest's own anti-sniping rule), and players are told so.
 *
 * <p>Balance (Draft, solo at the Hydra's ready level, Lv 25 in tier 5 gear, about 13 damage a swing, see
 * rules/BossBalance): 360 health. A charge comes every 18 s (12 s enraged) and leaves 3 s of full hits (about 4
 * swings, ~50 damage); each lost head gives 5 s more (~80). Between windows, open mouths take full hits and shut
 * ones 1/8, as in Twilight Forest. That's roughly 2 to 3 minutes alone, shorter with a party (party scaling adds
 * health, the windows are shared). The tells hurt: sweep 9 and charge 14 before chapter scaling (x1.3) and armor,
 * so about a fifth and a third of a ready player's health. Weak-spot hits skip the hurt cooldown but each player
 * lands one at most every half second, so ticking skills can't melt it.
 */
public final class HydraFight {
    private HydraFight() {}

    /** Draft numbers. Damage is before party and chapter scaling. */
    static final double STALK_FROM = 11;
    static final double STALK_SPEED = 0.07;
    static final double STALK_SPEED_ENRAGED = 0.11;
    static final double LEASH = 30;
    static final double SWEEP_RADIUS = 7.5;
    static final int SWEEP_WINDUP = 30;
    static final int SWEEP_COOLDOWN = 160;
    static final float SWEEP_DAMAGE = 9f;
    static final double CHARGE_MIN = 8;
    static final double CHARGE_MAX = 32;
    static final int CHARGE_WINDUP = 40;
    static final int CHARGE_TICKS = 14;
    static final double CHARGE_SPEED = 1.1;
    static final double CHARGE_HIT_RADIUS = 4.5;
    static final float CHARGE_DAMAGE = 14f;
    static final int CHARGE_COOLDOWN = 360;
    static final int WINDED_TICKS = 60;
    static final int REEL_TICKS = 100;
    /** Twilight Forest ignores hits from farther than this (blocks). */
    static final double MAX_HIT_RANGE = 20;
    static final double ENRAGED_COOLDOWN = 0.65;

    public static final ResourceKey<DamageType> WEAK_SPOT = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "weak_spot"));
    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 2.0f);
    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1.0f, 0.8f, 0.1f), 1.6f);

    enum Action { NONE, SWEEP_WINDUP, CHARGE_WINDUP, CHARGING, WINDED, REELING }

    static final class State {
        Vec3 home;
        Action action = Action.NONE;
        int ticks;
        int sweepCooldown = 60;
        int chargeCooldown = 200;
        Vec3 chargeDir = Vec3.ZERO;
        final Set<UUID> chargeHit = new HashSet<>();
        boolean[] deadHeads = new boolean[0];
        long lastSeen;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Long> FAR_NOTICE = new HashMap<>();
    private static final Map<UUID, Long> LAST_WEAK_HIT = new HashMap<>();
    /** Ticks between one player's weak-spot hits (vanilla's hurt cooldown is 10). */
    static final int WEAK_HIT_GAP = 10;

    // ------------------------------------------------------------ queries

    @Nullable
    static State state(Entity hydra) {
        return STATES.get(hydra.getUUID());
    }

    /** True while the Hydra is winded or reeling: every hit lands in full. */
    public static boolean exposed(Entity hydra) {
        State s = state(hydra);
        return s != null && (s.action == Action.WINDED || s.action == Action.REELING);
    }

    public static boolean enraged(LivingEntity hydra) {
        return hydra.getHealth() < hydra.getMaxHealth() * 0.5f;
    }

    // ------------------------------------------------------------ ticking

    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity e = event.getEntity();
        // Twilight Forest places the Hydra's body, tail and legs from its body turn, which the client and the server
        // each work out on their own; once it walks they drift apart, and a sword hit on the body the client shows
        // lands where the server has no body (#258: "5 blocks" away). Both sides now turn the body with the Hydra.
        if (e instanceof LivingEntity body && BossParts.isHydra(e)) {
            body.yBodyRot = body.getYRot();
            body.yBodyRotO = body.yRotO;
        }
        if (!(e.level() instanceof ServerLevel level) || !(e instanceof Mob hydra) || !hydra.isAlive() || !BossParts.isHydra(e)) return;
        tick(level, hydra);
    }

    static void tick(ServerLevel level, Mob hydra) {
        State s = STATES.computeIfAbsent(hydra.getUUID(), k -> new State());
        if (s.home == null) {
            s.home = hydra.hasRestriction() ? Vec3.atBottomCenterOf(hydra.getRestrictCenter()) : hydra.position();
            // It never walked before, so it never needed to climb: let it crawl over rubble and one-block steps.
            var step = hydra.getAttribute(Attributes.STEP_HEIGHT);
            if (step != null && step.getBaseValue() < 1.5) step.setBaseValue(1.5);
        }
        long now = level.getGameTime();
        s.lastSeen = now;
        if (now % 200 == 0) STATES.values().removeIf(o -> now - o.lastSeen > 1200);

        checkHeads(level, hydra, s);
        Player target = target(level, hydra);
        boolean enraged = enraged(hydra);
        if (s.sweepCooldown > 0) s.sweepCooldown--;
        // Hiding under its body (play test 2026-12-18: a friend stood under it and nothing could reach him) brings
        // the tail sweep back three times as fast, so the safe spot is a dodge away, not a free hiding place.
        if (s.sweepCooldown > 0 && underBody(level, hydra)) s.sweepCooldown = Math.max(0, s.sweepCooldown - 2);
        if (s.chargeCooldown > 0) s.chargeCooldown--;
        if (s.ticks > 0) s.ticks--;

        switch (s.action) {
            case NONE -> {
                if (target == null) return;
                if (s.sweepCooldown <= 0 && !inSweep(level, hydra).isEmpty()) {
                    start(s, Action.SWEEP_WINDUP, enraged ? SWEEP_WINDUP * 4 / 5 : SWEEP_WINDUP);
                    level.playSound(null, hydra.getX(), hydra.getY(), hydra.getZ(), SoundEvents.RAVAGER_STUNNED, SoundSource.HOSTILE, 2.5f, 0.6f);
                    warn(level, hydra, "The Hydra coils its tail! Get out of the red ring or dodge.");
                    return;
                }
                double dist = flatDistance(hydra, target);
                if (s.chargeCooldown <= 0 && dist >= CHARGE_MIN && dist <= CHARGE_MAX) {
                    Vec3 d = new Vec3(target.getX() - hydra.getX(), 0, target.getZ() - hydra.getZ());
                    s.chargeDir = d.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, hydra.getYRot()) : d.normalize();
                    start(s, Action.CHARGE_WINDUP, enraged ? CHARGE_WINDUP * 3 / 4 : CHARGE_WINDUP);
                    face(hydra, s.chargeDir);
                    level.playSound(null, hydra.getX(), hydra.getY(), hydra.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 3.0f, 0.7f);
                    warn(level, hydra, "The Hydra is about to charge! Get out of its path.");
                    return;
                }
                if (dist > STALK_FROM) stalk(level, hydra, s, target, enraged);
            }
            case SWEEP_WINDUP -> {
                hold(hydra);
                if (s.ticks % 4 == 0) ring(level, bodyCenter(hydra), SWEEP_RADIUS, RED);
                if (s.ticks <= 0) {
                    sweep(level, hydra);
                    s.sweepCooldown = cooldown(SWEEP_COOLDOWN, enraged);
                    s.action = Action.NONE;
                }
            }
            case CHARGE_WINDUP -> {
                hold(hydra);
                face(hydra, s.chargeDir);
                if (s.ticks % 4 == 0) lane(level, hydra.position(), s.chargeDir);
                if (s.ticks <= 0) {
                    s.chargeHit.clear();
                    start(s, Action.CHARGING, CHARGE_TICKS);
                }
            }
            case CHARGING -> {
                face(hydra, s.chargeDir);
                Vec3 next = hydra.position().add(s.chargeDir.scale(CHARGE_SPEED));
                if (next.subtract(s.home).horizontalDistance() > LEASH) s.ticks = 0;
                else hydra.setDeltaMovement(s.chargeDir.x * CHARGE_SPEED, hydra.getDeltaMovement().y, s.chargeDir.z * CHARGE_SPEED);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, hydra.getX(), hydra.getY() + 0.5, hydra.getZ(), 4, 1.5, 0.2, 1.5, 0.01);
                chargeHits(level, hydra, s);
                if (s.ticks <= 0) {
                    hold(hydra);
                    s.chargeCooldown = cooldown(CHARGE_COOLDOWN, enraged);
                    expose(level, hydra, s, Action.WINDED, WINDED_TICKS, "The Hydra is winded! Every hit lands in full, strike now!");
                    level.playSound(null, hydra.getX(), hydra.getY(), hydra.getZ(), SoundEvents.GENERIC_BIG_FALL, SoundSource.HOSTILE, 2.0f, 0.5f);
                }
            }
            case WINDED, REELING -> {
                hold(hydra);
                if (s.ticks % 5 == 0) {
                    Vec3 c = bodyCenter(hydra);
                    level.sendParticles(GOLD, c.x, c.y + 3, c.z, 6, 2.0, 1.0, 2.0, 0);
                    level.sendParticles(ParticleTypes.CRIT, c.x, c.y + 3.5, c.z, 6, 1.5, 0.5, 1.5, 0.1);
                }
                if (s.ticks <= 0) s.action = Action.NONE;
            }
        }
    }

    private static void start(State s, Action a, int ticks) {
        s.action = a;
        s.ticks = ticks;
    }

    private static int cooldown(int base, boolean enraged) {
        return enraged ? (int) (base * ENRAGED_COOLDOWN) : base;
    }

    /** A head that just died makes the Hydra reel. */
    private static void checkHeads(ServerLevel level, Mob hydra, State s) {
        Object[] heads = BossParts.heads(hydra);
        if (s.deadHeads.length != heads.length) {
            s.deadHeads = new boolean[heads.length];
            for (int i = 0; i < heads.length; i++) s.deadHeads[i] = BossParts.headFlag(heads[i], "isDead");
            return;
        }
        boolean lost = false;
        for (int i = 0; i < heads.length; i++) {
            boolean dead = BossParts.headFlag(heads[i], "isDead");
            if (dead && !s.deadHeads[i]) lost = true;
            s.deadHeads[i] = dead;
        }
        if (lost && s.action != Action.REELING) {
            expose(level, hydra, s, Action.REELING, REEL_TICKS, "A head falls! The Hydra reels: hit it anywhere for full damage!");
            level.playSound(null, hydra.getX(), hydra.getY(), hydra.getZ(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.5f, 0.5f);
        }
    }

    private static void expose(ServerLevel level, Mob hydra, State s, Action a, int ticks, String message) {
        start(s, a, ticks);
        hydra.addEffect(new MobEffectInstance(ModEffects.STAGGERED, ticks, 0, false, true, true));
        tell(level, hydra, Component.literal(message).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
    }

    @Nullable
    private static Player target(ServerLevel level, Mob hydra) {
        if (hydra.getTarget() instanceof Player p && fair(p) && p.distanceToSqr(hydra) < 48 * 48) return p;
        Player best = null;
        double bestD = 40 * 40;
        for (ServerPlayer p : level.players()) {
            double d = p.distanceToSqr(hydra);
            if (fair(p) && d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    private static boolean fair(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.isCreative();
    }

    private static void stalk(ServerLevel level, Mob hydra, State s, Player target, boolean enraged) {
        Vec3 d = new Vec3(target.getX() - hydra.getX(), 0, target.getZ() - hydra.getZ()).normalize();
        double speed = enraged ? STALK_SPEED_ENRAGED : STALK_SPEED;
        if (hydra.position().add(d.scale(speed)).subtract(s.home).horizontalDistance() > LEASH) return;
        hydra.setDeltaMovement(d.x * speed, hydra.getDeltaMovement().y, d.z * speed);
        if (level.getGameTime() % 12 == 0) {
            level.playSound(null, hydra.getX(), hydra.getY(), hydra.getZ(), SoundEvents.RAVAGER_STEP, SoundSource.HOSTILE, 2.0f, 0.5f);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, hydra.getX(), hydra.getY() + 0.2, hydra.getZ(), 3, 1.5, 0.1, 1.5, 0.005);
        }
    }

    private static void hold(Mob hydra) {
        hydra.setDeltaMovement(0, hydra.getDeltaMovement().y, 0);
    }

    private static void face(Mob hydra, Vec3 dir) {
        float yaw = (float) (Mth.atan2(dir.z, dir.x) * (180 / Math.PI)) - 90f;
        hydra.setYRot(yaw);
        hydra.setYBodyRot(yaw);
        hydra.setYHeadRot(yaw);
    }

    /** Twilight Forest puts the Hydra's body 3 blocks behind its position (its front, where the necks start). */
    static Vec3 bodyCenter(Entity hydra) {
        float angle = (hydra instanceof LivingEntity le ? le.yBodyRot : hydra.getYRot()) * Mth.DEG_TO_RAD + Mth.PI;
        return new Vec3(hydra.getX() - Mth.sin(angle) * 3.0, hydra.getY(), hydra.getZ() + Mth.cos(angle) * 3.0);
    }

    private static double flatDistance(Entity a, Entity b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    static final double UNDER_BODY = 4.5;

    /** Someone is standing under (or right against) its body, where the heads can't bite. */
    static boolean underBody(ServerLevel level, Entity hydra) {
        Vec3 c = bodyCenter(hydra);
        for (ServerPlayer p : level.players()) {
            if (!fair(p)) continue;
            double dx = p.getX() - c.x;
            double dz = p.getZ() - c.z;
            if (dx * dx + dz * dz <= UNDER_BODY * UNDER_BODY && Math.abs(p.getY() - c.y) < 4) return true;
        }
        return false;
    }

    static List<ServerPlayer> inSweep(ServerLevel level, Entity hydra) {
        Vec3 c = bodyCenter(hydra);
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!fair(p)) continue;
            double dx = p.getX() - c.x;
            double dz = p.getZ() - c.z;
            if (dx * dx + dz * dz <= SWEEP_RADIUS * SWEEP_RADIUS && Math.abs(p.getY() - c.y) < 4) out.add(p);
        }
        return out;
    }

    private static void sweep(ServerLevel level, Mob hydra) {
        Vec3 c = bodyCenter(hydra);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 3.0f, 0.5f);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.RAVAGER_ATTACK, SoundSource.HOSTILE, 2.5f, 0.6f);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y + 1, c.z, 12, SWEEP_RADIUS / 2, 0.3, SWEEP_RADIUS / 2, 0);
        for (ServerPlayer p : inSweep(level, hydra)) {
            if (p.hurt(hydra.damageSources().mobAttack(hydra), SWEEP_DAMAGE)) {
                Vec3 away = new Vec3(p.getX() - c.x, 0, p.getZ() - c.z);
                away = away.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : away.normalize();
                p.push(away.x * 1.6, 0.5, away.z * 1.6);
                p.hurtMarked = true;
            }
        }
    }

    private static void chargeHits(ServerLevel level, Mob hydra, State s) {
        Vec3 front = hydra.position().add(s.chargeDir.scale(1.5));
        for (ServerPlayer p : level.players()) {
            if (!fair(p) || s.chargeHit.contains(p.getUUID())) continue;
            double dx = p.getX() - front.x;
            double dz = p.getZ() - front.z;
            if (dx * dx + dz * dz > CHARGE_HIT_RADIUS * CHARGE_HIT_RADIUS || Math.abs(p.getY() - hydra.getY()) > 4) continue;
            s.chargeHit.add(p.getUUID());
            if (p.hurt(hydra.damageSources().mobAttack(hydra), CHARGE_DAMAGE)) {
                Vec3 side = new Vec3(-s.chargeDir.z, 0, s.chargeDir.x);
                if (side.dot(p.position().subtract(hydra.position())) < 0) side = side.scale(-1);
                p.push(side.x * 1.2 + s.chargeDir.x * 0.6, 0.7, side.z * 1.2 + s.chargeDir.z * 0.6);
                p.hurtMarked = true;
            }
        }
    }

    // ------------------------------------------------------------ telegraphs

    private static void ring(ServerLevel level, Vec3 c, double r, DustParticleOptions dust) {
        int n = (int) (r * 6);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            level.sendParticles(dust, c.x + Math.cos(a) * r, c.y + 0.2, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private static void lane(ServerLevel level, Vec3 from, Vec3 dir) {
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        double len = CHARGE_TICKS * CHARGE_SPEED + 3;
        for (double t = 2; t <= len; t += 1.0) {
            Vec3 p = from.add(dir.scale(t));
            for (double w : new double[] {-CHARGE_HIT_RADIUS + 0.5, 0, CHARGE_HIT_RADIUS - 0.5}) {
                Vec3 q = p.add(side.scale(w));
                level.sendParticles(RED, q.x, q.y + 0.2, q.z, 1, 0.1, 0, 0.1, 0);
            }
        }
    }

    private static void warn(ServerLevel level, Entity hydra, String text) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(hydra) < 48 * 48) p.displayClientMessage(Component.literal("⚠ " + text).withStyle(ChatFormatting.RED), true);
        }
    }

    private static void tell(ServerLevel level, Entity hydra, Component text) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(hydra) < 48 * 48) p.displayClientMessage(text, true);
        }
    }

    // ------------------------------------------------------------ hits

    /** A weak-spot hit: lands in full on the Hydra itself (its own hurt only lets invulnerability-bypassing hits in). */
    static boolean hitExposed(LivingEntity hydra, DamageSource source, float amount) {
        Entity by = source.getEntity();
        if (by instanceof ServerPlayer p && tooFar(p, hydra)) return false;
        // Weak-spot hits skip the usual half-second between hits (so a whole party can pile in), but each player
        // still lands at most one every half second: ticking skills (Blizzard, bleeds) can't melt it in a window.
        if (by != null) {
            long now = hydra.level().getGameTime();
            Long last = LAST_WEAK_HIT.get(by.getUUID());
            if (last != null && now - last < WEAK_HIT_GAP && now >= last) return false;
            LAST_WEAK_HIT.put(by.getUUID(), now);
        }
        DamageSource weak = new DamageSource(hydra.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(WEAK_SPOT),
                source.getDirectEntity(), by);
        boolean hurt = hydra.hurt(weak, amount);
        if (hurt && hydra.level() instanceof ServerLevel level) {
            Vec3 at = source.getDirectEntity() != null ? source.getDirectEntity().position() : bodyCenter(hydra);
            level.sendParticles(ParticleTypes.CRIT, at.x, at.y + 1, at.z, 8, 0.4, 0.4, 0.4, 0.2);
        }
        return hurt;
    }

    /** Twilight Forest's rule: no damage from over 20 blocks. Tells the player (once every 3 s) why nothing happened. */
    static boolean tooFar(ServerPlayer p, Entity hydra) {
        if (p.distanceToSqr(hydra) <= MAX_HIT_RANGE * MAX_HIT_RANGE) return false;
        long now = p.serverLevel().getGameTime();
        Long last = FAR_NOTICE.get(p.getUUID());
        if (last == null || now - last > 60) {
            FAR_NOTICE.put(p.getUUID(), now);
            p.displayClientMessage(Component.literal("Too far: the Hydra shrugs off hits from more than 20 blocks away.").withStyle(ChatFormatting.YELLOW), true);
        }
        return true;
    }

    /**
     * Sword hits on the Hydra always do something (play test 2026-12-18: "couldn't hit him at all"). An open mouth
     * takes the full hit (Twilight Forest's own rule), any other part a chip ({@link #CHIP}), and everything lands in
     * full while it's winded or reeling.
     */
    public static void onAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide()) return;
        Entity owner = BossParts.owner(event.getTarget());
        if (!(owner instanceof LivingEntity hydra) || !BossParts.isHydra(owner)) return;
        if (event.getTarget() != owner && BossParts.mouthOpen(event.getTarget()) > 0.5f) return; // already a full hit
        event.setCanceled(true);
        if (tooFar(p, hydra)) {
            testNote(p, "too far (" + Math.round(p.distanceTo(hydra)) + " blocks from its middle)");
            return;
        }
        boolean full = exposed(hydra);
        float charge = p.getAttackStrengthScale(0.5f);
        float damage = meleeDamage(p, hydra) * (full ? 1f : CHIP);
        p.resetAttackStrengthTicker();
        float before = hydra.getHealth();
        boolean landed = damage > 0 && hitExposed(hydra, p.damageSources().playerAttack(p), damage);
        KingdomCore.LOGGER.debug("Hydra swing by {} on {}: {} damage, exposed {}, landed {}", p.getGameProfile().getName(),
                net.minecraft.world.entity.EntityType.getKey(event.getTarget().getType()), damage, full, landed);
        testNote(p, String.format(java.util.Locale.ROOT, "%s, charge %.2f, damage %.2f, exposed %s, landed %s, health %.1f -> %.1f, invulnerable %d",
                event.getTarget().getClass().getSimpleName(), charge, damage, full, landed, before, hydra.getHealth(), hydra.invulnerableTime));
        if (landed) {
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), full ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_WEAK,
                    SoundSource.PLAYERS, 1f, 1f);
            if (!full) chipNotice(p);
        }
    }

    /**
     * On the CI play test server only: tells the tester what the server made of a swing on the Hydra (the play test
     * puts the chat in its failure message). Main run 50436893118 read 0 health lost with nothing to say why.
     */
    static void testNote(ServerPlayer p, String what) {
        if (com.dominiontrademarketing.kingdomcore.PlaytestServer.active()) p.sendSystemMessage(Component.literal("[test] Hydra swing: " + what));
    }

    /** Runs before every other attack listener, canceled or not: a swing that never reaches {@link #onAttack} says who stopped it. */
    public static void onAttackSeen(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !com.dominiontrademarketing.kingdomcore.PlaytestServer.active()) return;
        if (BossParts.isHydra(BossParts.owner(event.getTarget()))) testNote(p, "reached the server on " + event.getTarget().getClass().getSimpleName()
                + (event.isCanceled() ? " (already canceled)" : ""));
    }

    /** Chip hits deal this share of the damage: steady, but the open mouths and the winded windows are where it dies. */
    static final float CHIP = 0.25f;
    private static final Map<UUID, Long> CHIP_NOTICE = new HashMap<>();

    /** Once every 20 s: why a hit only scratched it, and what to do instead. */
    static void chipNotice(ServerPlayer p) {
        long now = p.serverLevel().getGameTime();
        Long last = CHIP_NOTICE.get(p.getUUID());
        if (last != null && now - last < 400 && now >= last) return;
        CHIP_NOTICE.put(p.getUUID(), now);
        p.displayClientMessage(Component.literal("Its scales soak most of that. Hit an open mouth, or strike hard when it's winded.")
                .withStyle(ChatFormatting.GRAY), true);
    }

    /** What a vanilla swing would deal (weapon, enchantments, charge, jump crit), before armor. */
    static float meleeDamage(Player p, LivingEntity target) {
        float base = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE);
        DamageSource src = p.damageSources().playerAttack(p);
        float withEnch = p.level() instanceof ServerLevel level ? EnchantmentHelper.modifyDamage(level, p.getMainHandItem(), target, src, base) : base;
        float charge = p.getAttackStrengthScale(0.5f);
        float dmg = base * (0.2f + charge * charge * 0.8f) + (withEnch - base) * charge;
        if (charge > 0.9f && p.fallDistance > 0 && !p.onGround() && !p.onClimbable() && !p.isInWater() && !p.isPassenger()) dmg *= 1.5f;
        return dmg;
    }

    /** Player arrows on any part while the Hydra is exposed land in full. Also tells far shooters they're too far. */
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) return;
        Projectile proj = event.getProjectile();
        if (proj.level().isClientSide() || !(proj.getOwner() instanceof ServerPlayer p)) return;
        Entity owner = BossParts.owner(hit.getEntity());
        if (!(owner instanceof LivingEntity hydra) || !BossParts.isHydra(owner)) return;
        if (tooFar(p, hydra) || !(proj instanceof AbstractArrow arrow)) return;
        if (hit.getEntity() != owner && BossParts.mouthOpen(hit.getEntity()) > 0.5f) return;
        event.setCanceled(true);
        boolean full = exposed(hydra);
        float damage = (float) Mth.clamp(arrow.getDeltaMovement().length() * arrow.getBaseDamage(), 0, 100) * (full ? 1f : CHIP);
        if (hitExposed(hydra, p.damageSources().arrow(arrow, p), full ? (float) Math.ceil(damage) : damage) && !full) chipNotice(p);
        arrow.discard();
    }

    public static void reset() {
        STATES.clear();
        FAR_NOTICE.clear();
        CHIP_NOTICE.clear();
        LAST_WEAK_HIT.clear();
    }

    // ------------------------------------------------------------ self test

    /** For the boot check: forces the Hydra into its winded state. */
    static void forceExposed(Mob hydra) {
        State s = STATES.computeIfAbsent(hydra.getUUID(), k -> new State());
        if (s.home == null) s.home = hydra.position();
        s.action = Action.WINDED;
        s.ticks = WINDED_TICKS;
    }

    static void forgetWeakHits() {
        LAST_WEAK_HIT.clear();
    }

    static void clearState(Entity hydra) {
        STATES.remove(hydra.getUUID());
        LAST_WEAK_HIT.clear();
    }
}
