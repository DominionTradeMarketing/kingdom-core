package com.dominiontrademarketing.kingdomcore.enemy.ai;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.rules.EnemyPower;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * Attack tokens (Batman Arkham, God of War, Doom 2016): only a few melee enemies may swing at one target at a time.
 * The rest circle at a short distance and flank, then step in when a token frees up. Fights read better, groups don't
 * stack into one blob, and a pack is still dangerous because the waiting ones close in fast.
 * <p>A token lasts {@link #HOLD_TICKS} unless refreshed, so a mob that dies or wanders off never keeps one.
 */
public final class AttackTokens {
    public static final int HOLD_TICKS = 60;

    /** target -> (mob id -> game time the token runs out). */
    private static final Map<UUID, Map<Integer, Long>> HELD = new HashMap<>();

    private AttackTokens() {}

    /** True if {@code mob} holds (or just got) a token for {@code target}. */
    public static boolean tryTake(Mob mob, LivingEntity target, long now) {
        Map<Integer, Long> held = HELD.computeIfAbsent(target.getUUID(), k -> new HashMap<>());
        prune(held, now);
        if (held.containsKey(mob.getId())) {
            held.put(mob.getId(), now + HOLD_TICKS);
            return true;
        }
        if (held.size() >= EnemyPower.ATTACKERS_PER_TARGET) return false;
        held.put(mob.getId(), now + HOLD_TICKS);
        return true;
    }

    public static boolean holds(Mob mob, LivingEntity target, long now) {
        Map<Integer, Long> held = HELD.get(target.getUUID());
        if (held == null) return false;
        Long until = held.get(mob.getId());
        return until != null && until > now;
    }

    public static void release(Mob mob, LivingEntity target) {
        Map<Integer, Long> held = HELD.get(target.getUUID());
        if (held == null) return;
        held.remove(mob.getId());
        if (held.isEmpty()) HELD.remove(target.getUUID());
    }

    /** Holders for a target right now (for tests and the debug command). */
    public static int count(LivingEntity target, long now) {
        Map<Integer, Long> held = HELD.get(target.getUUID());
        if (held == null) return 0;
        prune(held, now);
        return held.size();
    }

    private static void prune(Map<Integer, Long> held, long now) {
        for (Iterator<Map.Entry<Integer, Long>> it = held.entrySet().iterator(); it.hasNext();) {
            if (it.next().getValue() <= now) it.remove();
        }
    }

    /** Server stop: forget everything. */
    public static void clear() {
        HELD.clear();
    }
}
