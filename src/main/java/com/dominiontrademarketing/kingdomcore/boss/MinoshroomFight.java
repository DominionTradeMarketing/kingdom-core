package com.dominiontrademarketing.kingdomcore.boss;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import com.dominiontrademarketing.kingdomcore.combat.Stagger;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's Minoshroom, in its dungeon (person 2026-12-18: the Minoshroom raid
 * "felt so easy... died so quickly"; "make the twilight forest bosses actually work for our gameplay"). Its charge
 * and ground smash came with no warning a player could read and no reason to do anything but stand and swing.
 * Draft:
 *
 * <ul>
 * <li><b>Charge</b>: a red lane runs from it to its target while it charges. If the charge hits nobody, it
 *     overruns and is winded for {@link #windedTicks} ticks (staggered: it stops and takes more).</li>
 * <li><b>Ground smash</b>: a red ring shows the reach while it raises the axe.</li>
 * <li><b>No kiting</b>: with its target more than {@link #PURSUE_FROM} blocks away it runs, and leaps the gap every
 *     {@link #LEAP_EVERY} ticks.</li>
 * <li><b>Below 50%</b>: glowing mushroom patches sprout around the arena. Stand on one to stomp it out; each
 *     patch left for {@link #PATCH_TICKS} ticks heals it {@link #PATCH_HEAL} of its health. More patches for a
 *     bigger party, so somebody has to leave the boss to deal with them.</li>
 * </ul>
 */
public final class MinoshroomFight {
    private MinoshroomFight() {}

    static final String MINOSHROOM = "twilightforest:minoshroom";
    static final int MIN_CHARGE_TICKS = 8;
    static final double SMASH_RADIUS = 5;
    static final int PATCH_EVERY = 300;
    static final int PATCH_TICKS = 140;
    static final double PATCH_RADIUS = 1.6;
    static final float PATCH_HEAL = 0.04f;
    static final double ARENA = 40;
    static final double PURSUE_FROM = 8;
    static final int LEAP_EVERY = 80;

    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 2.0f);
    private static final DustParticleOptions SPORE = new DustParticleOptions(new Vector3f(0.75f, 0.2f, 0.85f), 1.8f);

    private record Patch(Vec3 at, long ripe) {}

    static final class State {
        final List<Patch> patches = new ArrayList<>();
        int charging;
        boolean chargeHit;
        int patchIn = 100;
        int leapIn = 40;
        boolean briefed;
        boolean patchTold;
        long lastSeen;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();

    public static boolean isMinoshroom(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(MINOSHROOM);
    }

    /** How long a missed charge leaves it winded: shorter for a bigger party. */
    static int windedTicks(int players) {
        return players >= 3 ? 45 : 60;
    }

    /** Mushroom patches a wave: one, plus one for every two players. */
    static int patches(int players) {
        return 1 + Math.max(1, players) / 2;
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
        if (!isMinoshroom(boss) || !boss.isAlive() || !inDungeon(boss)) return;
        tick(level, boss);
    }

    static void tick(ServerLevel level, Mob boss) {
        State s = STATES.computeIfAbsent(boss.getUUID(), k -> new State());
        long now = level.getGameTime();
        s.lastSeen = now;
        if (now % 200 == 0) STATES.values().removeIf(o -> now - o.lastSeen > 1200);
        List<ServerPlayer> players = players(level, boss);
        if (players.isEmpty()) return;
        if (!s.briefed) {
            s.briefed = true;
            for (ServerPlayer p : players) {
                p.sendSystemMessage(Component.literal("Minoshroom: get out of the red lane when it charges and it overruns, winded: strike then. "
                        + "Leave the red ring before its axe comes down.").withStyle(ChatFormatting.GOLD));
            }
        }

        // Charge: the lane, and a miss leaves it winded.
        if (flag(boss, "isCharging")) {
            if (s.charging == 0) s.chargeHit = false;
            s.charging++;
            if (boss.getTarget() != null && now % 4 == 0) lane(level, boss.position(), boss.getTarget().position());
        } else if (s.charging > 0) {
            boolean missed = s.charging >= MIN_CHARGE_TICKS && !s.chargeHit;
            s.charging = 0;
            if (missed) overrun(level, boss, players);
        }
        // Nobody out-walks it (person 2026-12-19: bosses beaten by standing at range and shooting): with its target
        // past PURSUE_FROM blocks it runs, and every LEAP_EVERY ticks it leaps the gap.
        net.minecraft.world.entity.LivingEntity target = boss.getTarget();
        if (target != null && !boss.hasEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED)
                && boss.distanceToSqr(target) > PURSUE_FROM * PURSUE_FROM) {
            if (now % 10 == 0) boss.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 30, 1, false, false));
            if (--s.leapIn <= 0 && boss.onGround() && s.charging == 0) {
                s.leapIn = LEAP_EVERY;
                Vec3 leap = leap(boss.position(), target.position());
                boss.setDeltaMovement(leap);
                boss.hurtMarked = true;
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 2f, 1.2f);
            }
        }
        // Ground smash: the reach, while the axe is up.
        if (flag(boss, "isGroundAttackCharge") && now % 4 == 0) ring(level, boss.position(), SMASH_RADIUS, RED);

        // Below half: mushroom patches that heal it unless someone stomps them out.
        if (boss.getHealth() < boss.getMaxHealth() * 0.5f && --s.patchIn <= 0) {
            s.patchIn = PATCH_EVERY;
            for (int i = 0; i < patches(players.size()); i++) {
                double a = level.random.nextDouble() * Math.PI * 2;
                double r = 6 + level.random.nextDouble() * 6;
                s.patches.add(new Patch(new Vec3(boss.getX() + Math.cos(a) * r, boss.getY(), boss.getZ() + Math.sin(a) * r), now + PATCH_TICKS));
            }
            tell(players, Component.literal("⚠ Mushrooms sprout! Stand on the purple patches to stomp them out.").withStyle(ChatFormatting.LIGHT_PURPLE));
            if (!s.patchTold) {
                s.patchTold = true;
                for (ServerPlayer p : players) {
                    p.sendSystemMessage(Component.literal("Each mushroom patch left alone heals the Minoshroom.").withStyle(ChatFormatting.GOLD));
                }
            }
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.FUNGUS_PLACE, SoundSource.HOSTILE, 3f, 0.6f);
        }
        for (Iterator<Patch> it = s.patches.iterator(); it.hasNext();) {
            Patch patch = it.next();
            if (now % 4 == 0) {
                ring(level, patch.at(), PATCH_RADIUS, SPORE);
                level.sendParticles(ParticleTypes.MYCELIUM, patch.at().x, patch.at().y + 0.6, patch.at().z, 4, 0.5, 0.3, 0.5, 0);
            }
            boolean stomped = false;
            for (ServerPlayer p : players) stomped |= onPatch(patch.at(), p.position());
            if (stomped) {
                it.remove();
                level.playSound(null, patch.at().x, patch.at().y, patch.at().z, SoundEvents.FUNGUS_BREAK, SoundSource.PLAYERS, 2f, 1.2f);
                level.sendParticles(ParticleTypes.POOF, patch.at().x, patch.at().y + 0.3, patch.at().z, 12, 0.5, 0.2, 0.5, 0.02);
            } else if (now >= patch.ripe()) {
                it.remove();
                boss.heal(boss.getMaxHealth() * PATCH_HEAL);
                level.sendParticles(ParticleTypes.HEART, boss.getX(), boss.getY() + boss.getBbHeight() + 0.3, boss.getZ(), 6, 0.5, 0.3, 0.5, 0);
                tell(players, Component.literal("The Minoshroom feeds on a mushroom patch and heals.").withStyle(ChatFormatting.RED));
            }
        }
    }

    /** A charge that hit nobody: it overruns and is winded. */
    static void overrun(ServerLevel level, Mob boss, List<ServerPlayer> players) {
        Stagger.stagger(boss, windedTicks(players.size()));
        boss.setDeltaMovement(Vec3.ZERO);
        level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.RAVAGER_STUNNED, SoundSource.HOSTILE, 2f, 0.8f);
        tell(players, Component.literal("The Minoshroom overruns, winded! Strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
    }

    /** The jump that carries it most of the way to a far target: flat speed by distance, capped. */
    static Vec3 leap(Vec3 from, Vec3 to) {
        Vec3 flat = new Vec3(to.x - from.x, 0, to.z - from.z);
        double d = flat.length();
        if (d < 0.1) return Vec3.ZERO;
        return flat.scale(Math.min(1.6, d * 0.11) / d).add(0, 0.45, 0);
    }

    static boolean onPatch(Vec3 patch, Vec3 p) {
        return p.subtract(patch).horizontalDistanceSqr() <= PATCH_RADIUS * PATCH_RADIUS && Math.abs(p.y - patch.y) < 3;
    }

    /** Remembers a charge that connected. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide() || !(victim instanceof Player)) return;
        Entity attacker = event.getSource().getEntity();
        State s = attacker == null ? null : STATES.get(attacker.getUUID());
        if (s != null && s.charging > 0) s.chargeHit = true;
    }

    // ------------------------------------------------------------ helpers

    private static void ring(ServerLevel level, Vec3 c, double r, DustParticleOptions dust) {
        int n = Math.max(8, (int) (r * 6));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            level.sendParticles(dust, c.x + Math.cos(a) * r, c.y + 0.2, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private static void lane(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 d = new Vec3(to.x - from.x, 0, to.z - from.z);
        double len = d.length();
        if (len < 0.5) return;
        Vec3 dir = d.scale(1 / len);
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        for (double t = 1; t <= len + 6; t += 1.2) {
            for (double w : new double[] {-1.2, 1.2}) {
                level.sendParticles(RED, from.x + dir.x * t + side.x * w, from.y + 0.2, from.z + dir.z * t + side.z * w, 1, 0, 0, 0, 0);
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

    private static boolean flag(Object o, String name) {
        Method m = method(o, name);
        try {
            return m != null && Boolean.TRUE.equals(m.invoke(o));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    public static void reset() {
        STATES.clear();
    }

    // ------------------------------------------------------------ boot check

    /**
     * For the arena boot check: Twilight Forest's Minoshroom still has the handles we read, a missed charge leaves
     * it staggered, the party rules hold and a patch covers the right ground.
     */
    public static String selfTest(ServerLevel level, Mob boss) {
        List<String> bad = new ArrayList<>();
        for (String name : List.of("isCharging", "isGroundAttackCharge")) {
            if (method(boss, name) == null) bad.add("minoshroom." + name + " missing");
        }
        if (windedTicks(1) <= windedTicks(4)) bad.add("party winded rule");
        if (patches(4) <= patches(1)) bad.add("party patch rule");
        overrun(level, boss, List.of());
        if (!boss.hasEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED)) bad.add("a missed charge didn't stagger it");
        boss.removeEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED);
        Vec3 jump = leap(boss.position(), boss.position().add(14, 0, 0));
        if (jump.x < 1.2 || jump.y <= 0 || leap(boss.position(), boss.position().add(40, 0, 0)).x > 1.61) bad.add("leap " + jump);
        Vec3 at = boss.position();
        if (!onPatch(at, at.add(PATCH_RADIUS - 0.3, 0, 0)) || onPatch(at, at.add(PATCH_RADIUS + 0.3, 0, 0))) bad.add("patch size");
        STATES.remove(boss.getUUID());
        return bad.isEmpty() ? "ok(winded " + windedTicks(1) + "/" + windedTicks(4) + " ticks, patches " + patches(1) + "/" + patches(4) + ")" : "FAIL " + bad;
    }
}
