package com.dominiontrademarketing.kingdomcore.boss;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's Naga, in its dungeon (person 2026-12-18: "make the twilight forest
 * bosses actually work for our gameplay. Modify them until they're a good fit"). Twilight Forest only stuns the
 * Naga when its charge is blocked with a shield, which most of our classes don't carry, so the fight was "hit it
 * while it circles". Like a Souls or Monster Hunter charger (read the wind-up, get out of the way, punish the
 * recovery), with Draft numbers:
 *
 * <ul>
 * <li><b>Wind-up</b>: while it rattles, a red lane shows where the charge will go.</li>
 * <li><b>Make it miss</b> (sidestep, dodge, roll, blink) and it crashes: dazed for {@link #dazeTicks} ticks, every
 *     hit does {@link #DAZED_BONUS}x. Blocking the charge with a shield still dazes it too (Twilight Forest's rule).
 *     Only a <b>close</b> miss counts: the charge must pass within {@link #NEAR_MISS} blocks of a player. A charge
 *     that never got near anyone (a bow user far away) just ends, so you can't stun-lock it from range
 *     (person 2026-12-19: "He would get staggered 24/7 whenever shot").</li>
 * <li><b>Keeping your distance</b>: every {@link #SPIT_EVERY} ticks it spits a venom ring under each player more
 *     than {@link #SPIT_RANGE} blocks away, at any health.</li>
 * <li><b>Red-eyed charges</b> (Twilight Forest's "stunless" charge, more common at low health) can't be made to
 *     crash: just get out of the way.</li>
 * <li><b>Below 66%</b> it spits venom at every player: a green ring, then a pool that poisons for a few seconds.
 *     <b>Below 33%</b> the pools come faster and bigger.</li>
 * </ul>
 */
public final class NagaFight {
    private NagaFight() {}

    static final String NAGA = "twilightforest:naga";
    static final float DAZED_BONUS = 1.5f;
    /** A charge shorter than this never got going (it turned at once): no crash. */
    static final int MIN_CHARGE_TICKS = 8;
    static final int VENOM_EVERY = 160;
    static final int VENOM_WINDUP = 30;
    static final int VENOM_LASTS = 120;
    static final double VENOM_RADIUS = 2.5;
    static final float VENOM_DAMAGE = 2f;
    static final double ARENA = 40;
    /** A charge counts as dodged only if it came this close (blocks, flat) to a player it didn't hit. */
    static final double NEAR_MISS = 4.5;
    /** Players farther than this get spat at every {@link #SPIT_EVERY} ticks. */
    static final double SPIT_RANGE = 10;
    static final int SPIT_EVERY = 70;

    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 2.0f);
    private static final DustParticleOptions GREEN = new DustParticleOptions(new Vector3f(0.3f, 0.85f, 0.1f), 1.8f);

    static final class Pool {
        final Vec3 at;
        final double radius;
        final long lands;
        final long ends;

        Pool(Vec3 at, double radius, long lands) {
            this.at = at;
            this.radius = radius;
            this.lands = lands;
            this.ends = lands + VENOM_LASTS;
        }

        boolean holds(Vec3 p) {
            return p.subtract(at).horizontalDistanceSqr() <= radius * radius && Math.abs(p.y - at.y) < 3;
        }
    }

    static final class State {
        final List<Pool> pools = new ArrayList<>();
        int charging;
        boolean chargeHit;
        boolean chargeStunless;
        boolean nearMiss;
        int spitIn = SPIT_EVERY;
        boolean spitTold;
        int dazed;
        int venomIn = VENOM_EVERY;
        boolean briefed;
        boolean redTold;
        long lastSeen;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();
    @Nullable
    private static Field stunDamage;
    private static boolean stunDamageLooked;

    public static boolean isNaga(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(NAGA);
    }

    /** How long a missed charge leaves it dazed: shorter for a bigger party, which hits more often in that time. */
    static int dazeTicks(int players) {
        return players >= 3 ? 60 : 80;
    }

    private static boolean inDungeon(Entity boss) {
        for (String tag : boss.getTags()) {
            if (tag.startsWith("kingdom_core_token:")) return true;
        }
        return false;
    }

    private static List<ServerPlayer> players(ServerLevel level, Entity boss) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator() && !p.isCreative() && p.distanceToSqr(boss) < ARENA * ARENA) out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------ tick

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob boss) || !(boss.level() instanceof ServerLevel level)) return;
        if (!isNaga(boss) || !boss.isAlive() || !inDungeon(boss)) return;
        tick(level, boss);
    }

    static void tick(ServerLevel level, Mob boss) {
        State s = STATES.computeIfAbsent(boss.getUUID(), k -> new State());
        long now = level.getGameTime();
        s.lastSeen = now;
        if (now % 200 == 0) STATES.values().removeIf(o -> now - o.lastSeen > 1200);
        List<ServerPlayer> players = players(level, boss);

        // Dazed by a missed charge: we hold Twilight Forest's daze for our own time (its own ends after 15 damage).
        if (s.dazed > 0) {
            s.dazed--;
            if (s.dazed == 0) {
                call(pattern(boss), "forceCircle");
                tell(players, Component.literal("The Naga shakes it off!").withStyle(ChatFormatting.RED));
            } else {
                // Twilight Forest drops its daze after 15 damage and jerks back into circling, which looked like a
                // fresh stagger on every arrow. We own this daze, so keep its counter at 0.
                clearStunDamage(boss);
                if (!"DAZE".equals(stateName(boss))) call(pattern(boss), "doDaze");
                boss.getNavigation().stop();
                if (s.dazed % 10 == 0) level.sendParticles(ParticleTypes.CRIT, boss.getX(), boss.getY() + 2.4, boss.getZ(), 12, 0.8, 0.2, 0.8, 0.1);
            }
            return; // the players' turn: no venom while it's down
        }
        if (players.isEmpty()) return;
        if (!s.briefed) {
            s.briefed = true;
            for (ServerPlayer p : players) {
                p.sendSystemMessage(Component.literal("Naga: when it rattles, a red lane shows its charge. Get out of the way and it crashes, dazed: strike then. "
                        + "A red-eyed charge can't be stopped, just move.").withStyle(ChatFormatting.GOLD));
            }
        }

        String state = stateName(boss);
        boolean charging = flag(boss, "isCharging");
        // Wind-up: the lane it will charge down.
        if ("INTIMIDATE".equals(state) && boss.getTarget() != null && now % 4 == 0) {
            lane(level, boss.position(), boss.getTarget().position());
            if (flag(boss, "isStunlessCharging") && !s.redTold) {
                s.redTold = true;
                tell(players, Component.literal("⚠ Its eyes burn red: this charge can't be stopped. Move!").withStyle(ChatFormatting.RED));
            }
        }
        if (charging) {
            if (s.charging == 0) {
                s.chargeHit = false;
                s.chargeStunless = flag(boss, "isStunlessCharging");
                s.nearMiss = false;
            }
            s.charging++;
            for (ServerPlayer p : players) {
                if (p.position().subtract(boss.position()).horizontalDistanceSqr() <= NEAR_MISS * NEAR_MISS) s.nearMiss = true;
            }
        } else if (s.charging > 0) {
            // The charge is over. It hit nobody and it wasn't a red-eyed one: it crashes.
            boolean crashed = crashes(s.charging, s.chargeHit, s.chargeStunless, s.nearMiss) && !"DAZE".equals(state);
            s.charging = 0;
            s.redTold = false;
            if (crashed) {
                crash(level, boss, s, players);
                return;
            }
        }

        // Players who keep their distance get spat at (any health), so standing back and shooting isn't the answer.
        if (--s.spitIn <= 0) {
            s.spitIn = SPIT_EVERY;
            boolean any = false;
            for (ServerPlayer p : players) {
                if (p.distanceToSqr(boss) <= SPIT_RANGE * SPIT_RANGE) continue;
                any = true;
                s.pools.add(new Pool(p.position(), VENOM_RADIUS, now + VENOM_WINDUP));
                if (!s.spitTold) {
                    p.sendSystemMessage(Component.literal("The Naga spits at anyone who keeps away. Get close, make its charge miss, then strike.")
                            .withStyle(ChatFormatting.GOLD));
                }
            }
            if (any) {
                s.spitTold = true;
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.LLAMA_SPIT, SoundSource.HOSTILE, 4f, 0.7f);
            }
        }

        // Below 66%: venom at every player.
        float health = boss.getHealth() / boss.getMaxHealth();
        if (health < 0.66f && --s.venomIn <= 0) {
            boolean low = health < 0.33f;
            s.venomIn = low ? VENOM_EVERY * 5 / 8 : VENOM_EVERY;
            for (ServerPlayer p : players) s.pools.add(new Pool(p.position(), low ? VENOM_RADIUS + 1 : VENOM_RADIUS, now + VENOM_WINDUP));
            tell(players, Component.literal("⚠ Venom! Step out of the green ring.").withStyle(ChatFormatting.RED));
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.LLAMA_SPIT, SoundSource.HOSTILE, 4f, 0.5f);
        }
        for (Iterator<Pool> it = s.pools.iterator(); it.hasNext();) {
            Pool pool = it.next();
            if (now >= pool.ends) {
                it.remove();
                continue;
            }
            if (now % 4 == 0) ring(level, pool.at, pool.radius, now < pool.lands ? RED : GREEN);
            if (now < pool.lands) continue;
            if (now == pool.lands) level.playSound(null, pool.at.x, pool.at.y, pool.at.z, SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.6f);
            if (now % 5 == 0) level.sendParticles(ParticleTypes.ITEM_SLIME, pool.at.x, pool.at.y + 0.2, pool.at.z, 6, pool.radius / 2, 0.05, pool.radius / 2, 0);
            if ((now - pool.lands) % 10 != 0) continue;
            for (ServerPlayer p : players) {
                if (!pool.holds(p.position())) continue;
                p.hurt(boss.damageSources().mobAttack(boss), VENOM_DAMAGE);
                p.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
            }
        }
    }

    /**
     * Whether a finished charge crashes: it got going, hit nobody, wasn't red-eyed, and came close to a player (a
     * real dodge, not a far-off archer it never reached).
     */
    static boolean crashes(int chargeTicks, boolean hit, boolean stunless, boolean nearMiss) {
        return chargeTicks >= MIN_CHARGE_TICKS && !hit && !stunless && nearMiss;
    }

    private static void clearStunDamage(Mob boss) {
        if (!stunDamageLooked) {
            stunDamageLooked = true;
            for (Class<?> c = boss.getClass(); c != null && stunDamage == null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("damageDuringCurrentStun");
                    f.setAccessible(true);
                    stunDamage = f;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // keep looking up the class chain
                }
            }
        }
        if (stunDamage == null) return;
        try {
            stunDamage.setInt(boss, 0);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Twilight Forest changed: its own daze cap applies again
        }
    }

    /** A charge that hit nobody: the Naga crashes and is dazed. */
    static void crash(ServerLevel level, Mob boss, State s, List<ServerPlayer> players) {
        s.dazed = dazeTicks(players.size());
        call(pattern(boss), "doDaze");
        boss.getNavigation().stop();
        boss.setDeltaMovement(Vec3.ZERO);
        level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 2f, 0.6f);
        level.sendParticles(ParticleTypes.EXPLOSION, boss.getX(), boss.getY() + 1, boss.getZ(), 3, 0.6, 0.4, 0.6, 0);
        tell(players, Component.literal("The Naga crashes, dazed! Strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
    }

    public static boolean dazed(Entity boss) {
        State s = STATES.get(boss.getUUID());
        return s != null && s.dazed > 0;
    }

    // ------------------------------------------------------------ damage

    /** Remembers a charge that connected, and makes hits on the dazed Naga land harder. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        if (victim instanceof Player) {
            Entity attacker = event.getSource().getEntity();
            if (attacker instanceof PartEntity<?> part) attacker = part.getParent();
            State s = attacker == null ? null : STATES.get(attacker.getUUID());
            if (s != null && s.charging > 0) s.chargeHit = true;
            return;
        }
        if (dazed(victim) && event.getSource().getEntity() instanceof Player) event.setAmount(event.getAmount() * DAZED_BONUS);
    }

    // ------------------------------------------------------------ helpers

    private static void ring(ServerLevel level, Vec3 c, double r, DustParticleOptions dust) {
        int n = (int) (r * 6);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            level.sendParticles(dust, c.x + Math.cos(a) * r, c.y + 0.2, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    /** A red lane from the Naga through its target and 8 blocks past it. */
    private static void lane(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 d = new Vec3(to.x - from.x, 0, to.z - from.z);
        double len = d.length();
        if (len < 0.5) return;
        Vec3 dir = d.scale(1 / len);
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        for (double t = 2; t <= len + 8; t += 1.2) {
            for (double w : new double[] {-1.5, 1.5}) {
                level.sendParticles(RED, from.x + dir.x * t + side.x * w, to.y + 0.2, from.z + dir.z * t + side.z * w, 1, 0, 0, 0, 0);
            }
        }
    }

    private static void tell(List<ServerPlayer> players, Component text) {
        for (ServerPlayer p : players) p.displayClientMessage(text, true);
    }

    @Nullable
    private static Method method(Object o, String name) {
        return METHODS.computeIfAbsent(o.getClass().getName() + "#" + name, k -> {
            for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    Method m = c.getDeclaredMethod(name);
                    m.setAccessible(true);
                    return m;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // keep looking up the class chain
                }
            }
            return null;
        });
    }

    @Nullable
    private static Object call(@Nullable Object o, String name) {
        if (o == null) return null;
        Method m = method(o, name);
        try {
            return m == null ? null : m.invoke(o);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static boolean flag(Object o, String name) {
        return Boolean.TRUE.equals(call(o, name));
    }

    /** Twilight Forest's NagaMovementPattern goal. */
    @Nullable
    private static Object pattern(Mob boss) {
        return call(boss, "getMovementPattern");
    }

    /** INTIMIDATE, CRUMBLE, CHARGE, STUNLESS_CHARGE, CIRCLE or DAZE ("" if Twilight Forest changed). */
    static String stateName(Mob boss) {
        Object state = call(pattern(boss), "getState");
        return state == null ? "" : state.toString();
    }

    public static void reset() {
        STATES.clear();
    }

    // ------------------------------------------------------------ boot check

    /**
     * For the arena boot check: Twilight Forest's Naga still has the handles we use, a missed charge dazes it and
     * our daze outlasts a tick, hits on it then land harder, and the venom pool covers the right ground.
     */
    public static String selfTest(ServerLevel level, Mob boss) {
        List<String> bad = new ArrayList<>();
        Object pattern = pattern(boss);
        if (pattern == null) return "FAIL no movement pattern on " + boss.getClass().getName();
        for (String name : List.of("doDaze", "forceCircle", "getState")) {
            if (method(pattern, name) == null) bad.add("pattern." + name + " missing");
        }
        for (String name : List.of("isCharging", "isStunlessCharging", "isDazed")) {
            if (method(boss, name) == null) bad.add("naga." + name + " missing");
        }
        if (stateName(boss).isEmpty()) bad.add("no movement state");
        clearStunDamage(boss);
        if (stunDamage == null) bad.add("naga.damageDuringCurrentStun missing");
        if (!crashes(20, false, false, true)) bad.add("a close dodge didn't crash it");
        if (crashes(20, false, false, false)) bad.add("a charge that never came near anyone crashed it (ranged stun lock)");
        if (crashes(20, true, false, true) || crashes(20, false, true, true)) bad.add("a hit or red-eyed charge crashed it");
        if (dazeTicks(1) <= dazeTicks(4)) bad.add("party daze rule");
        State s = STATES.computeIfAbsent(boss.getUUID(), k -> new State());
        crash(level, boss, s, List.of());
        tick(level, boss);
        if (!dazed(boss) || !"DAZE".equals(stateName(boss))) bad.add("a missed charge didn't daze it (state " + stateName(boss) + ")");
        // Arrows on the dazed Naga must not end our daze early (Twilight Forest's 15 damage cap).
        for (int i = 0; i < 4; i++) {
            boss.invulnerableTime = 0;
            boss.hurt(boss.damageSources().generic(), 6f);
            tick(level, boss);
        }
        if (!dazed(boss) || !"DAZE".equals(stateName(boss))) bad.add("hits ended the daze early (state " + stateName(boss) + ")");
        boss.setHealth(boss.getMaxHealth());
        s.dazed = 0;
        Pool pool = new Pool(boss.position(), VENOM_RADIUS, 0);
        if (!pool.holds(boss.position().add(VENOM_RADIUS - 0.5, 0, 0)) || pool.holds(boss.position().add(VENOM_RADIUS + 0.5, 0, 0))) bad.add("venom pool size");
        STATES.remove(boss.getUUID());
        call(pattern, "forceCircle");
        return bad.isEmpty() ? "ok(daze " + dazeTicks(1) + "/" + dazeTicks(4) + " ticks, x" + DAZED_BONUS + ")" : "FAIL " + bad;
    }
}
