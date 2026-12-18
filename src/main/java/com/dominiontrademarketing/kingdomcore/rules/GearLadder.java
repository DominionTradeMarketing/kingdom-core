package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The gear ladder's table (kingdom_settings/gear_tiers.json): what each tier needs before a player may use it. Plain
 * Java, so it can be unit tested. Numbers are Draft.
 *
 * @param items other gear that counts as a tier (item id to tier), such as the Gemforged mining set
 * @param itemRanks gear from {@code items} that a mining rank opens instead of the tier's level and boss (item id to
 *                  mining rank id, like "delver"): the mining set follows mining progress, not combat (person 2026-12-18)
 */
public record GearLadder(List<Tier> tiers, Map<String, Integer> items, Map<String, String> itemRanks) {

    /**
     * One tier. {@code boss} is a dungeon id ("" for none), {@code bossName} how players read it, {@code part} the
     * tier's main material (for guide text), {@code ring} the enemy ring it is meant for.
     */
    public record Tier(int tier, String name, int level, int ring, String boss, String bossName, String part) {
        public boolean open(int playerLevel, Collection<String> clears) {
            return playerLevel >= level && (boss.isEmpty() || clears.contains(boss));
        }
    }

    public static GearLadder fromJson(JsonObject json) {
        List<Tier> tiers = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("tiers")) {
            JsonObject o = e.getAsJsonObject();
            tiers.add(new Tier(o.get("tier").getAsInt(), o.get("name").getAsString(), o.get("level").getAsInt(),
                    o.has("ring") ? o.get("ring").getAsInt() : 0, text(o, "boss"), text(o, "boss_name"), text(o, "part")));
        }
        for (int i = 0; i < tiers.size(); i++) {
            Tier t = tiers.get(i);
            if (t.tier() != i + 1) throw new IllegalArgumentException("gear_tiers: tiers must be listed 1, 2, 3 ... in order");
            if (i > 0 && t.level() < tiers.get(i - 1).level()) throw new IllegalArgumentException("gear_tiers: tier " + t.tier() + " needs a lower level than the tier below");
        }
        if (tiers.isEmpty() || tiers.get(0).level() > 1 || !tiers.get(0).boss().isEmpty()) {
            throw new IllegalArgumentException("gear_tiers: tier 1 must be open to everyone");
        }
        Map<String, Integer> items = new LinkedHashMap<>();
        if (json.has("items")) {
            json.getAsJsonObject("items").entrySet().forEach(en -> items.put(en.getKey(), en.getValue().getAsInt()));
        }
        Map<String, String> ranks = new LinkedHashMap<>();
        if (json.has("item_ranks")) {
            json.getAsJsonObject("item_ranks").entrySet().forEach(en -> ranks.put(en.getKey(), en.getValue().getAsString()));
        }
        return new GearLadder(List.copyOf(tiers), Map.copyOf(items), Map.copyOf(ranks));
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }

    public int top() {
        return tiers.size();
    }

    @Nullable
    public Tier tier(int tier) {
        return tier >= 1 && tier <= tiers.size() ? tiers.get(tier - 1) : null;
    }

    /**
     * The highest tier a player may use: every tier up to it must be open, so beating a later boss early doesn't skip
     * the level of the tiers before it.
     */
    public int allowed(int playerLevel, Collection<String> clears) {
        int out = 1;
        for (Tier t : tiers) {
            if (!t.open(playerLevel, clears)) break;
            out = t.tier();
        }
        return out;
    }

    /** Why {@code tier} is still shut, like "needs Lv 25 and the Hydra beaten", or null when the player may use it. */
    @Nullable
    public String lock(int tier, int playerLevel, Collection<String> clears) {
        if (tier <= allowed(playerLevel, clears)) return null;
        // the first shut tier on the way decides, so the player gets the very next step
        for (Tier t : tiers) {
            if (t.tier() > tier) break;
            if (t.open(playerLevel, clears)) continue;
            boolean lvl = playerLevel < t.level();
            boolean boss = !t.boss().isEmpty() && !clears.contains(t.boss());
            String need = lvl && boss ? "Lv " + t.level() + " and " + t.bossName() + " beaten"
                    : lvl ? "Lv " + t.level() : t.bossName() + " beaten";
            return t.tier() == tier ? "needs " + need : "needs tier " + t.tier() + " first (" + need + ")";
        }
        return null;
    }

    /** The mining rank id that opens this item instead of its tier, or "" when its tier decides. */
    public String itemRank(String itemId) {
        return itemRanks.getOrDefault(itemId, "");
    }

    /** A non-class item's tier from the table, or 0. */
    public int itemTier(String itemId) {
        return items.getOrDefault(itemId, 0);
    }
}
