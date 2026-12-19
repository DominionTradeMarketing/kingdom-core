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
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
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
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's two snow bosses, in their dungeons (person 2026-12-18: "make the
 * twilight forest bosses actually work for our gameplay. Modify them until they're a good fit"). Draft:
 *
 * <ul>
 * <li><b>Alpha Yeti</b>: Twilight Forest already has the loop (it rampages, then it's tired) but never says so.
 *     Players are warned when the rampage starts, and while it is tired every hit does {@link #TIRED_BONUS}x.</li>
 * <li><b>Snow Queen</b>: her drop phase only ended once she had landed on a player enough times, so a player who
 *     dodged well was stuck in it. Now a red ring shows where she will land, and a drop that hits nobody counts
 *     too: her ice cracks and she is staggered for {@link #shatterTicks} ticks. While she breathes frost, hits
 *     from behind her do {@link #BEHIND_BONUS}x.</li>
 * </ul>
 */
public final class FrostFights {
    private FrostFights() {}

    static final String YETI = "twilightforest:alpha_yeti";
    static final String QUEEN = "twilightforest:snow_queen";
    static final float TIRED_BONUS = 1.5f;
    static final float BEHIND_BONUS = 1.5f;
    static final double DROP_RADIUS = 3;
    static final double ARENA = 40;

    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 2.0f);

    static final class State {
        boolean rampaging;
        boolean tired;
        String phase = "";
        boolean falling;
        long lastHitPlayer = -100;
        boolean briefed;
        long lastSeen;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();

    private static String id(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
    }

    public static boolean isYeti(Entity e) {
        return id(e).equals(YETI);
    }

    public static boolean isQueen(Entity e) {
        return id(e).equals(QUEEN);
    }

    /** How long a dodged drop leaves the Snow Queen staggered: shorter for a bigger party. */
    static int shatterTicks(int players) {
        return players >= 3 ? 40 : 50;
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
        if (!(event.getEntity() instanceof Mob boss) || !(boss.level() instanceof ServerLevel level) || !boss.isAlive()) return;
        boolean yeti = isYeti(boss);
        if (!yeti && !isQueen(boss)) return;
        if (!inDungeon(boss)) return;
        State s = STATES.computeIfAbsent(boss.getUUID(), k -> new State());
        long now = level.getGameTime();
        s.lastSeen = now;
        if (now % 200 == 0) STATES.values().removeIf(o -> now - o.lastSeen > 1200);
        List<ServerPlayer> players = players(level, boss);
        if (players.isEmpty()) return;
        if (yeti) tickYeti(level, boss, s, players);
        else tickQueen(level, boss, s, players, now);
    }

    private static void tickYeti(ServerLevel level, Mob boss, State s, List<ServerPlayer> players) {
        if (!s.briefed) {
            s.briefed = true;
            for (ServerPlayer p : players) {
                p.sendSystemMessage(Component.literal("Alpha Yeti: hurt it and it rampages. Keep moving under the falling ice, then strike hard while it is tired.")
                        .withStyle(ChatFormatting.GOLD));
            }
        }
        boolean rampaging = flag(boss, "isRampaging");
        boolean tired = flag(boss, "isTired");
        if (rampaging && !s.rampaging) {
            tell(players, Component.literal("⚠ Rampage! Keep moving, ice is falling.").withStyle(ChatFormatting.RED));
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 3f, 0.7f);
        }
        if (tired && !s.tired) tell(players, Component.literal("The Alpha Yeti is tired! Every hit lands harder, strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        s.rampaging = rampaging;
        s.tired = tired;
    }

    private static void tickQueen(ServerLevel level, Mob boss, State s, List<ServerPlayer> players, long now) {
        if (!s.briefed) {
            s.briefed = true;
            for (ServerPlayer p : players) {
                p.sendSystemMessage(Component.literal("Snow Queen: kill her ice knights first. When she rises, leave the red ring: a drop that misses cracks her ice. "
                        + "When she breathes frost, get behind her.").withStyle(ChatFormatting.GOLD));
            }
        }
        String phase = phase(boss);
        if (!phase.equals(s.phase)) {
            s.phase = phase;
            s.falling = false;
            switch (phase) {
                case "DROP" -> tell(players, Component.literal("⚠ She rises! Leave the red ring before she drops.").withStyle(ChatFormatting.RED));
                case "BEAM" -> tell(players, Component.literal("⚠ Frost breath! Get behind her and strike.").withStyle(ChatFormatting.RED));
                case "SUMMON" -> tell(players, Component.literal("She calls her ice knights. Cut them down.").withStyle(ChatFormatting.YELLOW));
                default -> { }
            }
        }
        if (!"DROP".equals(phase)) return;
        // Where she will land: straight below her.
        if (!boss.onGround() && now % 4 == 0) {
            net.minecraft.core.BlockPos.MutableBlockPos under = boss.blockPosition().mutable();
            for (int i = 0; i < 24 && level.getBlockState(under).getCollisionShape(level, under).isEmpty(); i++) under.move(0, -1, 0);
            ring(level, new Vec3(boss.getX(), under.getY() + 1, boss.getZ()), DROP_RADIUS);
        }
        boolean falling = !boss.onGround() && boss.getDeltaMovement().y < -0.4;
        if (s.falling && boss.onGround()) {
            // She landed. On nobody: the drop still counts, and her ice cracks.
            if (now - s.lastHitPlayer > 10) shatter(level, boss, players);
        }
        s.falling = falling || (s.falling && !boss.onGround());
    }

    /** A drop that hit nobody: counts toward ending the drop phase, and staggers her. */
    static void shatter(ServerLevel level, Mob boss, List<ServerPlayer> players) {
        invoke(boss, "incrementSuccessfulDrops");
        Stagger.stagger(boss, shatterTicks(players.size()));
        level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 3f, 0.6f);
        tell(players, Component.literal("She misses and her ice cracks! Strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
    }

    // ------------------------------------------------------------ damage

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        Entity attacker = event.getSource().getEntity();
        if (victim instanceof Player) {
            if (attacker instanceof PartEntity<?> part) attacker = part.getParent();
            State s = attacker == null ? null : STATES.get(attacker.getUUID());
            if (s != null) s.lastHitPlayer = victim.level().getGameTime();
            return;
        }
        if (!(attacker instanceof Player player) || !STATES.containsKey(victim.getUUID())) return;
        event.setAmount(event.getAmount() * damageShare(victim, player));
    }

    static float damageShare(LivingEntity boss, Player attacker) {
        if (isYeti(boss)) return flag(boss, "isTired") ? TIRED_BONUS : 1f;
        if (isQueen(boss) && "BEAM".equals(phase(boss)) && Abilities.isBehind(attacker, boss)) return BEHIND_BONUS;
        return 1f;
    }

    // ------------------------------------------------------------ helpers

    private static void ring(ServerLevel level, Vec3 c, double r) {
        int n = (int) (r * 6);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            level.sendParticles(RED, c.x + Math.cos(a) * r, c.y + 0.2, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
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
    private static Object invoke(Object o, String name) {
        Method m = method(o, name);
        try {
            return m == null ? null : m.invoke(o);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static boolean flag(Object o, String name) {
        return Boolean.TRUE.equals(invoke(o, name));
    }

    /** SUMMON, DROP or BEAM ("" if Twilight Forest changed). */
    static String phase(Entity queen) {
        Object phase = invoke(queen, "getCurrentPhase");
        return phase == null ? "" : phase.toString();
    }

    public static void reset() {
        STATES.clear();
    }

    // ------------------------------------------------------------ boot check

    /** For the arena boot check: the Twilight Forest handles we read exist and the rules hold. */
    public static String selfTest(ServerLevel level, Mob boss) {
        List<String> bad = new ArrayList<>();
        if (isYeti(boss)) {
            for (String name : List.of("isRampaging", "isTired")) {
                if (method(boss, name) == null) bad.add("yeti." + name + " missing");
            }
            return bad.isEmpty() ? "ok(tired x" + TIRED_BONUS + ")" : "FAIL " + bad;
        }
        for (String name : List.of("getCurrentPhase", "incrementSuccessfulDrops")) {
            if (method(boss, name) == null) bad.add("queen." + name + " missing");
        }
        if (phase(boss).isEmpty()) bad.add("no phase");
        if (shatterTicks(1) <= shatterTicks(4)) bad.add("party shatter rule");
        shatter(level, boss, List.of());
        if (!boss.hasEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED)) bad.add("a dodged drop didn't stagger her");
        boss.removeEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED);
        return bad.isEmpty() ? "ok(shatter " + shatterTicks(1) + "/" + shatterTicks(4) + " ticks, behind x" + BEHIND_BONUS + ")" : "FAIL " + bad;
    }
}
