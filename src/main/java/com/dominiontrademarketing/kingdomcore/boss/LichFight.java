package com.dominiontrademarketing.kingdomcore.boss;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's Lich, in its dungeon (person 2026-12-18: "make the twilight forest
 * bosses actually work for our gameplay"). Twilight Forest's shield only breaks on magic damage or on the Lich's
 * own bolts knocked back, so a Warrior or an Archer could do nothing in the first phase but play tennis. Draft:
 *
 * <ul>
 * <li><b>Shield</b>: every class cracks it. A skill hit breaks a layer; plain sword and arrow hits break one
 *     every {@link #hitsPerLayer} hits. Knocking a bolt back still breaks one (Twilight Forest's rule).</li>
 * <li><b>Minions</b>: each minion killed staggers the Lich for {@link #MINION_STAGGER} ticks: it stops teleporting
 *     and takes more, so the party that clears his servants gets its opening.</li>
 * <li><b>The duel</b> (no shield, no minions): every {@link #NOVA_EVERY} ticks a death circle grows around him.
 *     Step out before it bursts; afterwards he is spent for {@link #NOVA_STAGGER} ticks.</li>
 * </ul>
 */
public final class LichFight {
    private LichFight() {}

    static final String LICH = "twilightforest:lich";
    static final String MINION = "twilightforest:lich_minion";
    static final int CRACK_COOLDOWN = 20;
    static final int MINION_STAGGER = 40;
    static final int NOVA_EVERY = 160;
    static final int NOVA_WINDUP = 30;
    static final double NOVA_RADIUS = 5;
    static final float NOVA_DAMAGE = 8f;
    static final int NOVA_STAGGER = 40;
    static final double ARENA = 40;

    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 2.0f);

    static final class State {
        int cracks;
        long lastCrack = -100;
        int novaIn = NOVA_EVERY;
        int novaTicks;
        Vec3 novaAt;
        boolean briefed;
        boolean duelTold;
        long lastSeen;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();

    public static boolean isLich(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(LICH);
    }

    /** Plain hits needed to break one shield layer: more for a party, which lands more of them. */
    static int hitsPerLayer(int players) {
        return players >= 3 ? 5 : 3;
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

    /** The real Lich of a dungeon run, not one of his shadow copies. */
    private static boolean ours(Entity e) {
        return isLich(e) && inDungeon(e) && !flag(e, "isShadowClone");
    }

    // ------------------------------------------------------------ tick

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob boss) || !(boss.level() instanceof ServerLevel level)) return;
        if (!boss.isAlive() || !ours(boss)) return;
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
                p.sendSystemMessage(Component.literal("Lich: every hit cracks his shield, and skills break a whole layer. Kill his minions to stagger him. "
                        + "In the duel, step out of his death circle, then strike.").withStyle(ChatFormatting.GOLD));
            }
        }
        if (phase(boss) != 3) return;
        if (!s.duelTold) {
            s.duelTold = true;
            tell(players, Component.literal("The Lich draws his sword. Watch for the death circle!").withStyle(ChatFormatting.RED));
        }
        if (s.novaTicks > 0) {
            s.novaTicks--;
            if (s.novaTicks % 4 == 0) ring(level, s.novaAt, NOVA_RADIUS * (1 - s.novaTicks / (double) NOVA_WINDUP * 0.5));
            if (s.novaTicks == 0) burst(level, boss, s, players);
        } else if (--s.novaIn <= 0) {
            s.novaIn = NOVA_EVERY;
            s.novaTicks = NOVA_WINDUP;
            s.novaAt = boss.position();
            tell(players, Component.literal("⚠ Death circle! Get out of the red ring.").withStyle(ChatFormatting.RED));
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.WITHER_AMBIENT, SoundSource.HOSTILE, 2f, 1.4f);
        }
    }

    private static void burst(ServerLevel level, Mob boss, State s, List<ServerPlayer> players) {
        level.sendParticles(ParticleTypes.SOUL, s.novaAt.x, s.novaAt.y + 0.5, s.novaAt.z, 80, NOVA_RADIUS / 2, 0.4, NOVA_RADIUS / 2, 0.02);
        level.playSound(null, s.novaAt.x, s.novaAt.y, s.novaAt.z, SoundEvents.WITHER_BREAK_BLOCK, SoundSource.HOSTILE, 1.5f, 0.7f);
        for (ServerPlayer p : players) {
            if (!inNova(s.novaAt, p.position())) continue;
            p.hurt(boss.damageSources().mobAttack(boss), NOVA_DAMAGE);
            p.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 0));
        }
        // Spent: the opening.
        Stagger.stagger(boss, NOVA_STAGGER);
    }

    static boolean inNova(Vec3 center, Vec3 p) {
        return p.subtract(center).horizontalDistanceSqr() <= NOVA_RADIUS * NOVA_RADIUS && Math.abs(p.y - center.y) < 4;
    }

    // ------------------------------------------------------------ shield and minions

    // Twilight Forest's shield swallows a hit before any damage event fires, so the three ways a player hits are
    // caught where they start: a swing, an arrow landing, a skill.

    /** A sword swing at the shielded Lich. */
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && event.getTarget() instanceof Mob boss) hitShield(p, boss, false);
    }

    /** A player's arrow (or other projectile) landing on the shielded Lich. */
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit) || !(hit.getEntity() instanceof Mob boss)) return;
        if (event.getProjectile().getOwner() instanceof ServerPlayer p) hitShield(p, boss, false);
    }

    /** A skill hit (called by Abilities.hit through BossParts.route). */
    public static void onSkillHit(Player attacker, LivingEntity target) {
        if (attacker instanceof ServerPlayer p && target instanceof Mob boss) hitShield(p, boss, true);
    }

    private static void hitShield(ServerPlayer p, Mob boss, boolean skill) {
        if (!(boss.level() instanceof ServerLevel level) || !boss.isAlive() || !ours(boss) || shield(boss) <= 0) return;
        State s = STATES.computeIfAbsent(boss.getUUID(), k -> new State());
        crack(level, boss, s, skill, players(level, boss), p);
    }

    /** One hit on the shield. Returns true if it broke a layer. */
    static boolean crack(ServerLevel level, Mob boss, State s, boolean skill, List<ServerPlayer> players, @Nullable ServerPlayer by) {
        long now = level.getGameTime();
        int need = hitsPerLayer(players.size());
        if (skill) {
            // One layer a skill, however many enemies or ticks it hits.
            if (now - s.lastCrack < CRACK_COOLDOWN) return false;
            s.cracks = need;
        } else {
            s.cracks++;
        }
        if (s.cracks < need) {
            if (by != null) by.displayClientMessage(Component.literal("Shield cracking " + s.cracks + "/" + need).withStyle(ChatFormatting.YELLOW), true);
            return false;
        }
        s.cracks = 0;
        s.lastCrack = now;
        int left = Math.max(0, shield(boss) - 1);
        setShield(boss, left);
        level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 2f, 0.7f + 0.1f * left);
        level.sendParticles(ParticleTypes.ENCHANTED_HIT, boss.getX(), boss.getY(1.0), boss.getZ(), 30, 0.6, 0.8, 0.6, 0.2);
        tell(players, left > 0
                ? Component.literal("Lich shield: " + left + " left").withStyle(ChatFormatting.YELLOW)
                : Component.literal("The Lich's shield is broken!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        return true;
    }

    /** A minion dies: its master staggers. */
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level)) return;
        if (!BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString().equals(MINION)) return;
        for (UUID id : STATES.keySet()) {
            if (!(level.getEntity(id) instanceof Mob boss) || !boss.isAlive() || boss.distanceToSqr(dead) > ARENA * ARENA) continue;
            if (shield(boss) > 0) return;
            Stagger.stagger(boss, MINION_STAGGER);
            tell(players(level, boss), Component.literal("A minion falls: the Lich staggers!").withStyle(ChatFormatting.GOLD));
            return;
        }
    }

    // ------------------------------------------------------------ helpers

    private static void ring(ServerLevel level, Vec3 c, double r) {
        int n = (int) (r * 6);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            level.sendParticles(RED, c.x + Math.cos(a) * r, c.y + 0.2, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            level.sendParticles(RED, c.x + Math.cos(a) * NOVA_RADIUS, c.y + 0.2, c.z + Math.sin(a) * NOVA_RADIUS, 1, 0, 0, 0, 0);
        }
    }

    private static void tell(List<ServerPlayer> players, Component text) {
        for (ServerPlayer p : players) p.displayClientMessage(text, true);
    }

    @Nullable
    private static Method method(Object o, String name, Class<?>... args) {
        return METHODS.computeIfAbsent(o.getClass().getName() + "#" + name, k -> {
            for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    Method m = c.getDeclaredMethod(name, args);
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
    private static Object call(Object o, String name) {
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

    static int shield(Entity boss) {
        return call(boss, "getShieldStrength") instanceof Integer i ? i : 0;
    }

    static void setShield(Entity boss, int value) {
        Method m = method(boss, "setShieldStrength", int.class);
        try {
            if (m != null) m.invoke(boss, value);
        } catch (ReflectiveOperationException ignored) {
            // the boot check catches a missing handle
        }
    }

    /** 1 shield and shadows, 2 minions, 3 the duel (0 if Twilight Forest changed). */
    static int phase(Entity boss) {
        return call(boss, "getPhase") instanceof Integer i ? i : 0;
    }

    public static void reset() {
        STATES.clear();
    }

    // ------------------------------------------------------------ boot check

    /**
     * For the arena boot check: Twilight Forest's Lich still has the handles we use, a skill hit breaks a shield
     * layer, plain hits break one every few, a party needs more of them, and the death circle covers its ground.
     */
    public static String selfTest(ServerLevel level, Mob boss) {
        List<String> bad = new ArrayList<>();
        for (String name : List.of("getShieldStrength", "getPhase", "isShadowClone")) {
            if (method(boss, name) == null) bad.add("lich." + name + " missing");
        }
        if (method(boss, "setShieldStrength", int.class) == null) bad.add("lich.setShieldStrength missing");
        if (!bad.isEmpty()) return "FAIL " + bad;
        if (hitsPerLayer(4) <= hitsPerLayer(1)) bad.add("party shield rule");
        int before = shield(boss);
        setShield(boss, 6);
        State s = new State();
        if (!crack(level, boss, s, true, List.of(), null) || shield(boss) != 5) bad.add("a skill hit didn't break a layer (" + shield(boss) + ")");
        if (crack(level, boss, s, true, List.of(), null)) bad.add("two layers from one skill");
        for (int i = 1; i <= hitsPerLayer(1); i++) {
            boolean broke = crack(level, boss, s, false, List.of(), null);
            if (broke != (i == hitsPerLayer(1))) bad.add("plain hit " + i + " broke=" + broke);
        }
        if (shield(boss) != 4) bad.add("plain hits left the shield at " + shield(boss));
        if (phase(boss) != 1) bad.add("shielded phase " + phase(boss));
        if (!inNova(boss.position(), boss.position().add(NOVA_RADIUS - 0.5, 0, 0)) || inNova(boss.position(), boss.position().add(NOVA_RADIUS + 0.5, 0, 0))) bad.add("death circle size");
        setShield(boss, before);
        STATES.remove(boss.getUUID());
        return bad.isEmpty() ? "ok(skill 1 layer, " + hitsPerLayer(1) + "/" + hitsPerLayer(4) + " hits a layer)" : "FAIL " + bad;
    }
}
