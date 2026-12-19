package com.dominiontrademarketing.kingdomcore.boss;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Our fight rules on top of Twilight Forest's Knight Phantoms, in their dungeon (person 2026-12-18: "make the
 * twilight forest bosses actually work for our gameplay"). Six ghosts wheel around the room and only the one that
 * breaks off to charge can be hit, which nothing in the fight tells you: players swung at the circling ones and
 * thought their hits were broken. Draft:
 *
 * <ul>
 * <li>The knight that is charging <b>glows</b>, so everyone sees which one can be hit.</li>
 * <li>A <b>red lane</b> runs from him to the spot he charges at.</li>
 * </ul>
 */
public final class KnightPhantomFight {
    private KnightPhantomFight() {}

    static final String KNIGHT = "twilightforest:knight_phantom";
    static final double ARENA = 40;

    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.9f, 0.1f, 0.05f), 1.6f);
    private static final Set<UUID> CHARGING = new HashSet<>();
    private static final Set<UUID> BRIEFED = new HashSet<>();
    private static final Map<String, Method> METHODS = new HashMap<>();

    public static boolean isKnight(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(KNIGHT);
    }

    private static boolean inDungeon(Entity boss) {
        for (String tag : boss.getTags()) {
            if (tag.startsWith("kingdom_core_token:")) return true;
        }
        return false;
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob knight) || !(knight.level() instanceof ServerLevel level)) return;
        if (!isKnight(knight) || !knight.isAlive() || !inDungeon(knight)) return;
        boolean charging = flag(knight, "isChargingAtPlayer");
        if (charging != knight.hasGlowingTag()) knight.setGlowingTag(charging);
        if (!charging) {
            CHARGING.remove(knight.getUUID());
            return;
        }
        if (CHARGING.add(knight.getUUID())) {
            for (ServerPlayer p : level.players()) {
                if (p.isSpectator() || p.distanceToSqr(knight) > ARENA * ARENA) continue;
                if (BRIEFED.add(p.getUUID())) {
                    p.sendSystemMessage(Component.literal("Knight Phantoms: only the glowing knight, the one charging, can be hit. Step out of his red lane, then strike him.")
                            .withStyle(ChatFormatting.GOLD));
                }
                p.displayClientMessage(Component.literal("⚠ A knight charges! He glows: hit him now.").withStyle(ChatFormatting.RED), true);
            }
        }
        if (level.getGameTime() % 4 == 0 && invoke(knight, "getChargePos") instanceof BlockPos to) lane(level, knight.position(), Vec3.atBottomCenterOf(to));
    }

    private static void lane(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 d = to.subtract(from);
        double len = d.length();
        if (len < 0.5 || len > 64) return;
        for (double t = 0; t <= len; t += 1.0) {
            level.sendParticles(RED, from.x + d.x * t / len, to.y + 0.3, from.z + d.z * t / len, 1, 0, 0, 0, 0);
        }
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

    public static void reset() {
        CHARGING.clear();
        BRIEFED.clear();
    }

    /** For the arena boot check: the Twilight Forest handles we read exist. */
    public static String selfTest(Mob knight) {
        List<String> bad = new ArrayList<>();
        for (String name : List.of("isChargingAtPlayer", "getChargePos")) {
            if (method(knight, name) == null) bad.add("knight." + name + " missing");
        }
        return bad.isEmpty() ? "ok(charging knight glows)" : "FAIL " + bad;
    }
}
