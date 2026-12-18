package com.dominiontrademarketing.kingdomcore.rules;

import java.util.HashMap;
import java.util.Map;

/**
 * Tracks when each ability is ready again, by game tick. No Minecraft code, so it can be unit tested.
 */
public final class Cooldowns {
    private final Map<String, Long> readyAt = new HashMap<>();
    private final Map<String, Long> length = new HashMap<>();

    /** Ticks left before {@code key} can be used, or 0 if it is ready. */
    public long remaining(String key, long now) {
        Long ready = readyAt.get(key);
        return ready == null ? 0 : Math.max(0, ready - now);
    }

    public boolean isReady(String key, long now) {
        return remaining(key, now) == 0;
    }

    /**
     * Uses {@code key} if it is ready and starts its cooldown.
     * @return true if it was used, false if it is still cooling down
     */
    public boolean tryUse(String key, long now, long cooldownTicks) {
        if (!isReady(key, now)) {
            return false;
        }
        readyAt.put(key, now + cooldownTicks);
        length.put(key, cooldownTicks);
        return true;
    }

    /** Game tick when {@code key} is ready again, or 0 if it was never used. */
    public long readyAt(String key) {
        return readyAt.getOrDefault(key, 0L);
    }

    /** Length in ticks of the last cooldown started for {@code key}. */
    public long length(String key) {
        return length.getOrDefault(key, 0L);
    }

    /** Makes {@code key} ready right away. */
    public void reset(String key) {
        readyAt.remove(key);
    }

    /** Brings {@code key} forward by {@code ticks} (never below ready). Does nothing if it isn't cooling down. */
    public void shorten(String key, long ticks) {
        Long ready = readyAt.get(key);
        if (ready != null) readyAt.put(key, ready - Math.max(0, ticks));
    }

    public void clear() {
        readyAt.clear();
        length.clear();
    }

    /** Whole seconds left, rounded up, for messages. */
    public static long ticksToSeconds(long ticks) {
        return (ticks + 19) / 20;
    }

    /** Takes {@code ticks} off every cooldown still running (never below ready). */
    public void shorten(long ticks, long now) {
        for (Map.Entry<String, Long> e : readyAt.entrySet()) {
            if (e.getValue() > now) e.setValue(Math.max(now, e.getValue() - ticks));
        }
    }
}
