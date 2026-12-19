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

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's Ur-Ghast, in its dungeon (person 2026-12-18: "combat isn't really that
 * fun. Not every class can solo a boss or contribute. I just did the urghast dungeon with 3 of my friends and it felt
 * too easy"). Twilight Forest's fight is a flying target with 250 health that only archers can reach, with a trap
 * rule nobody finds. Like a WoW or Monster Hunter flyer (adds feed an objective, the objective grounds the boss, the
 * grounded boss is the burst window), every class now has a job (Draft numbers):
 *
 * <ul>
 * <li><b>Ghastlings</b> come in waves, more for a bigger party. Killing one within {@link #CHARGE_RANGE} blocks of a
 *     ghast trap charges that trap; {@link #CHARGES} kills fill it. Any class can do this.</li>
 * <li><b>Pull the lever</b> of a charged trap (right-click the lever or the trap) and the Ur-Ghast is dragged to the
 *     floor for {@link #GROUNDED_TICKS} ticks: melee can reach it and every hit does {@link #GROUNDED_BONUS}x.
 *     Three or more players need two charged traps at once.</li>
 * <li><b>In the air</b> it takes {@link #AIR_SHARE} of a hit, except while it is charging a fireball (its open
 *     mouth: an archer's or mage's weak point, full damage) and from its own fireballs knocked back (melee's way
 *     to hurt it in the air, double damage).</li>
 * <li><b>Below 66%</b> its tears fall on every player: a red circle, then the hit. <b>Below 33%</b> lightning runs
 *     across the floor along a red lane.</li>
 * </ul>
 * Twilight Forest's own tantrum (it takes a tenth of the damage and summons more ghasts at random) is switched off:
 * our phases replace it.
 */
public final class UrGhastFight {
    private UrGhastFight() {}

    static final String UR_GHAST = "twilightforest:ur_ghast";
    static final String GHASTLING = "twilightforest:carminite_ghastling";
    static final String TRAP = "twilightforest:ghast_trap";
    static final String GHASTLING_TAG = "kingdom_core_ghastling";

    static final int CHARGES = 3;
    static final double CHARGE_RANGE = 14;
    static final int GROUNDED_TICKS = 200;
    static final float GROUNDED_BONUS = 1.5f;
    static final float AIR_SHARE = 0.4f;
    static final float REFLECT_BONUS = 2.0f;
    static final int WAVE_EVERY = 400;
    static final int TEARS_EVERY = 140;
    static final int TEAR_FALL = 30;
    static final double TEAR_RADIUS = 3.0;
    static final float TEAR_DAMAGE = 6f;
    static final int LANE_EVERY = 200;
    static final int LANE_WINDUP = 40;
    static final double LANE_HALF_WIDTH = 2.5;
    static final float LANE_DAMAGE = 10f;
    static final double ARENA = 40;
    /** Ghastlings are pushed back down above this height over the floor. */
    static final double GHASTLING_HEIGHT = 2.5;

    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 2.0f);
    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1.0f, 0.8f, 0.1f), 1.6f);

    private record Tear(Vec3 at, long lands) {}

    static final class State {
        Vec3 home;
        final List<BlockPos> traps = new ArrayList<>();
        final Map<BlockPos, Integer> charge = new HashMap<>();
        final List<Tear> tears = new ArrayList<>();
        int grounded;
        int wave = 100;
        int tearsIn = TEARS_EVERY;
        int laneIn = LANE_EVERY;
        int laneTicks;
        Vec3 laneDir;
        boolean briefed;
        boolean readyTold;
        long lastSeen;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<Class<?>, Map<String, Method>> METHODS = new HashMap<>();

    public static boolean isUrGhast(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(UR_GHAST);
    }

    private static boolean fair(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.isCreative();
    }

    private static List<ServerPlayer> players(ServerLevel level, Vec3 home) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (fair(p) && p.position().subtract(home).horizontalDistanceSqr() < ARENA * ARENA) out.add(p);
        }
        return out;
    }

    /** Traps that must be charged at once: one, or two for three or more players. */
    static int trapsNeeded(int players) {
        return players >= 3 ? 2 : 1;
    }

    static int ghastlingsPerWave(int players) {
        return 2 + Math.max(1, players);
    }

    // ------------------------------------------------------------ tick

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob boss) || !(boss.level() instanceof ServerLevel level)) return;
        if (!isUrGhast(boss) || !boss.isAlive() || !inDungeon(boss)) return;
        tick(level, boss);
    }

    /** Only the dungeon's Ur-Ghast (it has a run tag): one summoned elsewhere keeps Twilight Forest's rules. */
    private static boolean inDungeon(Entity boss) {
        for (String tag : boss.getTags()) {
            if (tag.startsWith("kingdom_core_token:")) return true;
        }
        return false;
    }

    static State state(ServerLevel level, Mob boss) {
        State s = STATES.get(boss.getUUID());
        if (s == null) {
            s = new State();
            // The arena center the dungeon gave it (Twilight Forest's "HomePos"); where it stands if that's missing.
            net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
            boss.saveWithoutId(saved);
            BlockPos home = saved.contains("HomePos")
                    ? net.minecraft.core.GlobalPos.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved.get("HomePos")).result().map(net.minecraft.core.GlobalPos::pos).orElse(boss.blockPosition())
                    : boss.blockPosition();
            s.home = Vec3.atBottomCenterOf(home);
            // The arena's traps sit in the floor around the ring.
            BlockPos c = BlockPos.containing(s.home);
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-(int) ARENA, -3, -(int) ARENA), c.offset((int) ARENA, 3, (int) ARENA))) {
                if (BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).toString().equals(TRAP)) s.traps.add(p.immutable());
            }
            STATES.put(boss.getUUID(), s);
        }
        return s;
    }

    static void tick(ServerLevel level, Mob boss) {
        State s = state(level, boss);
        long now = level.getGameTime();
        s.lastSeen = now;
        if (now % 200 == 0) STATES.values().removeIf(o -> now - o.lastSeen > 1200);
        // Our phases replace Twilight Forest's tantrum (a tenth of the damage, random ghasts).
        if (flag(boss, "isInTantrum")) call(boss, "setInTantrum", false);

        List<ServerPlayer> players = players(level, s.home);
        if (players.isEmpty()) return;
        if (!s.briefed) {
            s.briefed = true;
            for (ServerPlayer p : players) {
                p.sendSystemMessage(Component.literal("Ur-Ghast: kill ghastlings beside a trap to charge it (" + CHARGES + " kills), then pull its lever to drag the Ur-Ghast down. "
                        + "In the air, shoot it while it charges a fireball, or knock its fireballs back.").withStyle(ChatFormatting.GOLD));
            }
        }

        if (s.grounded > 0) {
            s.grounded--;
            Vec3 at = groundSpot(s);
            boss.setPos(at.x, at.y, at.z);
            boss.setDeltaMovement(Vec3.ZERO);
            if (s.grounded % 5 == 0) ring(level, at, 6, GOLD);
            if (s.grounded == 0) {
                tell(players, Component.literal("The Ur-Ghast breaks free!").withStyle(ChatFormatting.RED));
                level.playSound(null, at.x, at.y, at.z, SoundEvents.GHAST_SCREAM, SoundSource.HOSTILE, 4f, 0.6f);
            }
            return; // no waves, tears or lightning while it's down: this is the players' turn
        }

        // Ghastlings hover low, so a sword reaches them as well as an arrow does.
        if (now % 5 == 0) {
            for (Entity e : level.getEntities(boss, boss.getBoundingBox().inflate(ARENA * 2), x -> x.getTags().contains(GHASTLING_TAG))) {
                if (e.getY() > s.home.y + GHASTLING_HEIGHT) e.setDeltaMovement(e.getDeltaMovement().x * 0.6, -0.25, e.getDeltaMovement().z * 0.6);
            }
        }

        // Ghastling waves: fuel for the traps.
        if (--s.wave <= 0) {
            s.wave = WAVE_EVERY;
            int alive = 0;
            for (Entity e : level.getEntities(boss, boss.getBoundingBox().inflate(ARENA * 2), x -> x.getTags().contains(GHASTLING_TAG))) alive++;
            int want = ghastlingsPerWave(players.size());
            for (int i = alive; i < want * 2 && i < alive + want; i++) spawnGhastling(level, boss, s);
        }

        float health = boss.getHealth() / boss.getMaxHealth();
        // Below 66%: tears on every player.
        if (health < 0.66f && --s.tearsIn <= 0) {
            s.tearsIn = health < 0.33f ? TEARS_EVERY * 3 / 4 : TEARS_EVERY;
            for (ServerPlayer p : players) s.tears.add(new Tear(new Vec3(p.getX(), p.getY(), p.getZ()), now + TEAR_FALL));
            warn(players, "Tears are falling! Step out of the red circle.");
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.GHAST_WARN, SoundSource.HOSTILE, 4f, 0.5f);
        }
        for (Iterator<Tear> it = s.tears.iterator(); it.hasNext();) {
            Tear t = it.next();
            if (now % 4 == 0) ring(level, t.at(), TEAR_RADIUS, RED);
            if (now < t.lands()) continue;
            it.remove();
            level.sendParticles(ParticleTypes.FALLING_WATER, t.at().x, t.at().y + 6, t.at().z, 60, TEAR_RADIUS / 2, 3, TEAR_RADIUS / 2, 0);
            level.sendParticles(ParticleTypes.SPLASH, t.at().x, t.at().y + 0.2, t.at().z, 40, TEAR_RADIUS / 2, 0.1, TEAR_RADIUS / 2, 0);
            level.playSound(null, t.at().x, t.at().y, t.at().z, SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 2f, 0.7f);
            for (ServerPlayer p : players) {
                if (p.position().subtract(t.at()).horizontalDistanceSqr() <= TEAR_RADIUS * TEAR_RADIUS && Math.abs(p.getY() - t.at().y) < 4) {
                    p.hurt(boss.damageSources().mobAttack(boss), TEAR_DAMAGE);
                }
            }
        }

        // Below 33%: lightning along a red lane through one of the players.
        if (health < 0.33f) {
            if (s.laneTicks > 0) {
                s.laneTicks--;
                if (s.laneTicks % 4 == 0) lane(level, s.home, s.laneDir, RED);
                if (s.laneTicks == 0) strikeLane(level, boss, s, players);
            } else if (--s.laneIn <= 0) {
                s.laneIn = LANE_EVERY;
                ServerPlayer aim = players.get(level.random.nextInt(players.size()));
                Vec3 d = new Vec3(aim.getX() - s.home.x, 0, aim.getZ() - s.home.z);
                s.laneDir = d.lengthSqr() < 1 ? new Vec3(1, 0, 0) : d.normalize();
                s.laneTicks = LANE_WINDUP;
                warn(players, "Lightning! Get off the red lane.");
                level.playSound(null, s.home.x, s.home.y, s.home.z, SoundEvents.TRIDENT_THUNDER.value(), SoundSource.HOSTILE, 3f, 1.4f);
            }
        }
    }

    private static Vec3 groundSpot(State s) {
        return new Vec3(s.home.x, s.home.y + 1, s.home.z);
    }

    private static void strikeLane(ServerLevel level, Mob boss, State s, List<ServerPlayer> players) {
        for (double t = -ARENA; t <= ARENA; t += 6) {
            Vec3 at = s.home.add(s.laneDir.scale(t));
            var bolt = EntityType.LIGHTNING_BOLT.create(level);
            if (bolt != null) {
                bolt.moveTo(at.x, at.y, at.z);
                bolt.setVisualOnly(true);
                level.addFreshEntity(bolt);
            }
        }
        Vec3 side = new Vec3(-s.laneDir.z, 0, s.laneDir.x);
        for (ServerPlayer p : players) {
            Vec3 rel = p.position().subtract(s.home);
            if (Math.abs(rel.x * side.x + rel.z * side.z) <= LANE_HALF_WIDTH && Math.abs(p.getY() - s.home.y) < 6) {
                p.hurt(boss.damageSources().mobAttack(boss), LANE_DAMAGE);
            }
        }
    }

    private static void spawnGhastling(ServerLevel level, Mob boss, State s) {
        EntityType<?> type = EntityType.byString(GHASTLING).orElse(null);
        if (type == null || !(type.create(level) instanceof Mob m)) return;
        // Beside a trap when there is one, so the kill counts without luring.
        Vec3 at;
        if (s.traps.isEmpty()) {
            at = s.home.add(level.random.nextInt(17) - 8, 2, level.random.nextInt(17) - 8);
        } else {
            BlockPos trap = s.traps.get(level.random.nextInt(s.traps.size()));
            at = Vec3.atBottomCenterOf(trap).add(level.random.nextInt(9) - 4, 2 + level.random.nextInt(2), level.random.nextInt(9) - 4);
        }
        m.moveTo(at.x, at.y, at.z, level.random.nextFloat() * 360f, 0f);
        EventHooks.finalizeMobSpawn(m, level, level.getCurrentDifficultyAt(BlockPos.containing(at)), MobSpawnType.EVENT, null);
        m.setPersistenceRequired();
        m.addTag(GHASTLING_TAG);
        // Same run as the boss, so the dungeon clears them with it.
        for (String tag : boss.getTags()) {
            if (tag.startsWith("kingdom_core")) m.addTag(tag);
        }
        level.addFreshEntity(m);
        level.sendParticles(ParticleTypes.POOF, at.x, at.y, at.z, 10, 0.4, 0.4, 0.4, 0.02);
    }

    // ------------------------------------------------------------ traps

    /** A ghastling dies: the nearest trap in range takes a charge. */
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level) || !dead.getTags().contains(GHASTLING_TAG)) return;
        for (State s : STATES.values()) {
            if (dead.position().subtract(s.home).horizontalDistanceSqr() > ARENA * ARENA * 4) continue;
            charge(level, s, dead.position());
            return;
        }
    }

    /** Adds a charge to the nearest trap within range of a spot. Returns the trap, or null if none was near. */
    @Nullable
    static BlockPos charge(ServerLevel level, State s, Vec3 at) {
        List<ServerPlayer> players = players(level, s.home);
        BlockPos best = null;
        double bestD = CHARGE_RANGE * CHARGE_RANGE;
        for (BlockPos trap : s.traps) {
            if (s.charge.getOrDefault(trap, 0) >= CHARGES) continue;
            double d = Vec3.atCenterOf(trap).subtract(at).horizontalDistanceSqr();
            if (d < bestD) {
                bestD = d;
                best = trap;
            }
        }
        if (best == null) {
            if (s.grounded <= 0 && chargedTraps(s) < s.traps.size()) {
                tell(players, Component.literal("Too far from a trap: kill ghastlings beside one to charge it.").withStyle(ChatFormatting.GRAY));
            }
            return null;
        }
        int have = s.charge.merge(best, 1, Integer::sum);
        Vec3 top = Vec3.atBottomCenterOf(best.above());
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, top.x, top.y + 0.5, top.z, 20 * have, 0.3, 0.6, 0.3, 0.02);
        level.playSound(null, top.x, top.y, top.z, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 2f, 0.7f + 0.2f * have);
        int needed = trapsNeeded(players.size());
        if (ready(s, players.size())) {
            tell(players, Component.literal("A trap is charged! Pull its lever to drag the Ur-Ghast down.").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        } else if (have >= CHARGES) {
            tell(players, Component.literal("Trap charged. Charge " + (needed - chargedTraps(s)) + " more for a party this size.").withStyle(ChatFormatting.YELLOW));
        } else {
            tell(players, Component.literal("Trap charge " + have + "/" + CHARGES).withStyle(ChatFormatting.YELLOW));
        }
        return best;
    }

    static int chargedTraps(State s) {
        int n = 0;
        for (int c : s.charge.values()) {
            if (c >= CHARGES) n++;
        }
        return n;
    }

    static boolean ready(State s, int players) {
        return chargedTraps(s) >= trapsNeeded(players);
    }

    /** Pulling the lever on (or right-clicking) a trap. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer p)) return;
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        BlockPos trap = state.is(Blocks.LEVER) ? pos.below() : pos;
        for (Map.Entry<UUID, State> e : STATES.entrySet()) {
            State s = e.getValue();
            if (!s.traps.contains(trap)) continue;
            Entity boss = level.getEntity(e.getKey());
            if (!(boss instanceof Mob mob) || !mob.isAlive()) return;
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            int players = players(level, s.home).size();
            if (s.grounded > 0) return;
            if (s.charge.getOrDefault(trap, 0) < CHARGES) {
                p.displayClientMessage(Component.literal("This trap needs " + CHARGES + " ghastling kills nearby (" + s.charge.getOrDefault(trap, 0) + "/" + CHARGES + ").")
                        .withStyle(ChatFormatting.YELLOW), true);
            } else if (!ready(s, players)) {
                p.displayClientMessage(Component.literal("A party this size needs " + trapsNeeded(players) + " charged traps at once (" + chargedTraps(s) + " so far).")
                        .withStyle(ChatFormatting.YELLOW), true);
            } else {
                ground(level, mob, s);
            }
            return;
        }
    }

    /** The traps fire: the Ur-Ghast is dragged to the middle of the floor. */
    static void ground(ServerLevel level, Mob boss, State s) {
        s.grounded = GROUNDED_TICKS;
        s.tears.clear();
        s.laneTicks = 0;
        Vec3 at = groundSpot(s);
        for (Map.Entry<BlockPos, Integer> c : s.charge.entrySet()) {
            if (c.getValue() < CHARGES) continue;
            Vec3 from = Vec3.atBottomCenterOf(c.getKey().above());
            Vec3 d = boss.position().subtract(from);
            for (double t = 0; t <= 1; t += 0.05) {
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, from.x + d.x * t, from.y + d.y * t, from.z + d.z * t, 2, 0.1, 0.1, 0.1, 0);
            }
        }
        s.charge.clear();
        boss.setTarget(null);
        boss.setPos(at.x, at.y, at.z);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GHAST_HURT, SoundSource.HOSTILE, 5f, 0.5f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.BLOCKS, 3f, 0.6f);
        tell(players(level, s.home), Component.literal("The Ur-Ghast is down! Every hit lands harder, strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
    }

    public static boolean grounded(Entity boss) {
        State s = STATES.get(boss.getUUID());
        return s != null && s.grounded > 0;
    }

    // ------------------------------------------------------------ damage

    /** Grounded: bonus. In the air: a share, except into its open mouth (charging a shot) or from its own fireball. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide() || !STATES.containsKey(victim.getUUID())) return;
        event.setAmount(event.getAmount() * damageShare(victim, event.getSource().getDirectEntity(), event.getSource().getEntity()));
    }

    static float damageShare(LivingEntity boss, @Nullable Entity direct, @Nullable Entity attacker) {
        if (!(attacker instanceof Player)) return 1f;
        if (grounded(boss)) return GROUNDED_BONUS;
        // Its own fireball, knocked back: anything that isn't an arrow or a player's own magic.
        if (direct instanceof net.minecraft.world.entity.projectile.AbstractHurtingProjectile) return REFLECT_BONUS;
        if (direct instanceof Projectile && flag(boss, "isCharging")) return 1f;
        return AIR_SHARE;
    }

    // ------------------------------------------------------------ helpers

    private static void ring(ServerLevel level, Vec3 c, double r, DustParticleOptions dust) {
        int n = (int) (r * 6);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            level.sendParticles(dust, c.x + Math.cos(a) * r, c.y + 0.2, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private static void lane(ServerLevel level, Vec3 home, Vec3 dir, DustParticleOptions dust) {
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        for (double t = -ARENA; t <= ARENA; t += 1.5) {
            for (double w : new double[] {-LANE_HALF_WIDTH, LANE_HALF_WIDTH}) {
                Vec3 q = home.add(dir.scale(t)).add(side.scale(w));
                level.sendParticles(dust, q.x, q.y + 0.2, q.z, 1, 0, 0, 0, 0);
            }
        }
    }

    private static void warn(List<ServerPlayer> players, String text) {
        tell(players, Component.literal("⚠ " + text).withStyle(ChatFormatting.RED));
    }

    private static void tell(List<ServerPlayer> players, Component text) {
        for (ServerPlayer p : players) p.displayClientMessage(text, true);
    }

    @Nullable
    private static Method method(Object o, String name, Class<?>... args) {
        return METHODS.computeIfAbsent(o.getClass(), c -> new HashMap<>()).computeIfAbsent(name, n -> {
            for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    Method m = c.getDeclaredMethod(n, args);
                    m.setAccessible(true);
                    return m;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // keep looking up the class chain
                }
            }
            return null;
        });
    }

    static boolean flag(Object o, String name) {
        Method m = method(o, name);
        try {
            return m != null && Boolean.TRUE.equals(m.invoke(o));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static void call(Object o, String name, boolean value) {
        Method m = method(o, name, boolean.class);
        try {
            if (m != null) m.invoke(o, value);
        } catch (ReflectiveOperationException e) {
            KingdomCore.LOGGER.debug("Ur-Ghast: {} failed", name, e);
        }
    }

    public static void reset() {
        STATES.clear();
    }

    // ------------------------------------------------------------ boot check

    /**
     * For the arena boot check: the arena has traps, three ghastling kills charge one, the lever drags the Ur-Ghast
     * to the floor, hits on it there land harder than in the air, and a bigger party needs two traps.
     */
    public static String selfTest(ServerLevel level, Mob boss) {
        List<String> bad = new ArrayList<>();
        State s = state(level, boss);
        if (s.traps.size() < 2) return "FAIL only " + s.traps.size() + " traps found";
        if (trapsNeeded(1) != 1 || trapsNeeded(4) != 2) bad.add("party trap rule");
        if (ghastlingsPerWave(4) <= ghastlingsPerWave(1)) bad.add("party wave rule");
        BlockPos trap = s.traps.get(0);
        Vec3 beside = Vec3.atBottomCenterOf(trap.above()).add(3, 2, 0);
        for (int i = 0; i < CHARGES; i++) {
            if (!trap.equals(charge(level, s, beside))) bad.add("kill " + (i + 1) + " didn't charge the trap beside it");
        }
        if (!ready(s, 1)) bad.add("three kills don't ready a trap");
        if (ready(s, 4)) bad.add("one trap is enough for four players");
        if (charge(level, s, s.home.add(0, 40, 0).add(1000, 0, 0)) != null) bad.add("a far kill charged a trap");
        var tester = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        float air = damageShare(boss, null, tester);
        boss.moveTo(s.home.x, s.home.y + 20, s.home.z);
        ground(level, boss, s);
        tick(level, boss);
        if (!grounded(boss) || Math.abs(boss.getY() - (s.home.y + 1)) > 0.5) bad.add("lever didn't ground it (y " + boss.getY() + ")");
        float down = damageShare(boss, null, tester);
        if (!(down > 1f && air < 1f)) bad.add("grounded " + down + " vs air " + air);
        if (!s.charge.isEmpty()) bad.add("charges kept after firing");
        int spawned = 0;
        spawnGhastling(level, boss, s);
        for (Entity e : level.getEntities(boss, boss.getBoundingBox().inflate(ARENA * 2), x -> x.getTags().contains(GHASTLING_TAG))) {
            spawned++;
            e.discard();
        }
        if (spawned != 1) bad.add("ghastling didn't spawn");
        STATES.remove(boss.getUUID());
        return bad.isEmpty() ? "ok(" + s.traps.size() + " traps, air x" + air + ", down x" + down + ")" : "FAIL " + bad;
    }
}
