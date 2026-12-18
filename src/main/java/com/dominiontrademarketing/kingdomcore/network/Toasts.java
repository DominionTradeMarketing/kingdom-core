package com.dominiontrademarketing.kingdomcore.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;

/**
 * The one small banner at the top of the screen for rewards and finished things (client/RewardToasts draws it).
 * Play test 2026-12-18: finishing a quest showed a huge title, a subtitle, three chat lines and an action bar line,
 * all saying the same thing. Now a finished quest is ONE banner: "Quest complete / Swamp Scout Recon / +60 coins
 * +90 XP". Coins and XP given while a banner is being put together ({@link #begin}) become chips on it instead of
 * their own messages; outside of that they show as a small one-line banner.
 */
public final class Toasts {
    /** Rewards collected for the banners being put together, per player (nested: a level up inside a quest). */
    private static final Map<UUID, java.util.Deque<List<String>>> OPEN = new HashMap<>();
    /** Banners made inside another one (a level up while a quest finishes), shown right after it. */
    private static final Map<UUID, List<JsonObject>> AFTER = new HashMap<>();

    private Toasts() {}

    /** Starts collecting coin and XP chips for a banner; always pair with {@link #end}. */
    public static void begin(ServerPlayer p) {
        OPEN.computeIfAbsent(p.getUUID(), k -> new java.util.ArrayDeque<>()).push(new ArrayList<>());
    }

    /** Stops collecting and returns the chips collected since {@link #begin}. */
    public static List<String> end(ServerPlayer p) {
        java.util.Deque<List<String>> stack = OPEN.get(p.getUUID());
        if (stack == null || stack.isEmpty()) return List.of();
        List<String> chips = stack.pop();
        if (stack.isEmpty()) OPEN.remove(p.getUUID());
        return chips;
    }

    /**
     * A reward line such as "+60 coins": a chip on the banner being put together, or its own small banner
     * ({@code reason} beside it) when none is.
     */
    public static void reward(ServerPlayer p, String chip, String reason) {
        java.util.Deque<List<String>> stack = OPEN.get(p.getUUID());
        if (stack != null && !stack.isEmpty()) {
            stack.peek().add(chip);
            return;
        }
        show(p, "reward", "", reason == null ? "" : reason, "", List.of(chip));
    }

    /**
     * Shows a banner. {@code kind} picks its colour (quest, bounty, level, starter, found, reward); {@code head} is
     * the small gold heading ("Quest complete"), {@code title} the big line, {@code line} an optional grey line under
     * it and {@code chips} the rewards.
     */
    public static void show(ServerPlayer p, String kind, String head, String title, String line, List<String> chips) {
        if (p.connection == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        o.addProperty("head", head);
        o.addProperty("title", title);
        o.addProperty("line", line);
        JsonArray a = new JsonArray();
        for (String c : chips) a.add(c);
        o.add("chips", a);
        if (OPEN.containsKey(p.getUUID())) {
            // made inside another banner: show it after that one
            AFTER.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).add(o);
            return;
        }
        KingdomPayloads.send(p, new KingdomPayloads.OpenScreen("toast", o.toString()));
        List<JsonObject> after = AFTER.remove(p.getUUID());
        if (after != null) for (JsonObject later : after) KingdomPayloads.send(p, new KingdomPayloads.OpenScreen("toast", later.toString()));
    }
}
