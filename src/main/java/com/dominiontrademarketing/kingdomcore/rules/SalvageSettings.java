package com.dominiontrademarketing.kingdomcore.rules;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Weapon and armor salvage at the town Blacksmith, from data/kingdom_core/kingdom_settings/salvage.json. All Draft numbers.
 * Plain Java (no Minecraft types), so it can be unit tested.
 *
 * @param coins       coins paid per weapon, by roll rarity id
 * @param unrolled    coins for a weapon that has no roll yet
 * @param confirmFrom rarity id from which a single salvage asks "are you sure?" first
 * @param bulkUpTo    highest rarity id the "salvage all" button takes
 * @param armor       armor salvage (the 10-tier gear ladder)
 */
public record SalvageSettings(Map<String, Integer> coins, int unrolled, String confirmFrom, String bulkUpTo, Armor armor) {
    /**
     * Armor salvage. {@code tierCoins[t - 1]} is paid for a gear-ladder piece of tier t; {@code other} for any other
     * armor (vanilla, odd drops). Pieces of tier {@code partFrom} and up also give back one of their tier's part, the
     * alloy or ingot it was forged with: a refund of the last upgrade, never a profit, because the piece below and the
     * monster part stay spent. A single salvage asks first from tier {@code confirmFrom}, or when it's the best piece
     * the player has for that slot (their next forge needs it).
     */
    public record Armor(int[] tierCoins, int other, int partFrom, int confirmFrom) {
        public static final Armor DEFAULTS = new Armor(new int[] {8, 12, 18, 26, 36, 48, 62, 78, 96, 120}, 3, 3, 4);

        /** Coins for a piece of ladder tier {@code tier} (0 = not ladder gear). */
        public int price(int tier) {
            if (tier <= 0) return other;
            return tierCoins[Math.min(tier, tierCoins.length) - 1];
        }

        public boolean givesPart(int tier) {
            return tier >= partFrom && partFrom > 0;
        }

        static Armor fromJson(JsonObject o) {
            int[] coins = DEFAULTS.tierCoins.clone();
            if (o.has("tier_coins") && o.get("tier_coins").isJsonArray()) {
                var arr = o.getAsJsonArray("tier_coins");
                coins = new int[arr.size()];
                for (int i = 0; i < arr.size(); i++) coins[i] = Math.max(0, arr.get(i).getAsInt());
                if (coins.length == 0) coins = DEFAULTS.tierCoins.clone();
            }
            return new Armor(coins,
                    o.has("other") ? Math.max(0, o.get("other").getAsInt()) : DEFAULTS.other,
                    o.has("part_from_tier") ? o.get("part_from_tier").getAsInt() : DEFAULTS.partFrom,
                    o.has("confirm_from_tier") ? o.get("confirm_from_tier").getAsInt() : DEFAULTS.confirmFrom);
        }
    }

    public static final SalvageSettings DEFAULTS = new SalvageSettings(defaults(), 4, "epic", "common", Armor.DEFAULTS);

    private static Map<String, Integer> defaults() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("common", 8);
        m.put("uncommon", 15);
        m.put("rare", 35);
        m.put("epic", 80);
        m.put("legendary", 200);
        return m;
    }

    public static SalvageSettings fromJson(String id, JsonObject json) {
        Map<String, Integer> coins = new LinkedHashMap<>(DEFAULTS.coins);
        if (json.has("coins") && json.get("coins").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("coins").entrySet()) {
                coins.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
            }
        }
        return new SalvageSettings(Map.copyOf(coins),
                json.has("unrolled") ? Math.max(0, json.get("unrolled").getAsInt()) : DEFAULTS.unrolled,
                json.has("confirm_from") ? json.get("confirm_from").getAsString() : DEFAULTS.confirmFrom,
                json.has("bulk_up_to") ? json.get("bulk_up_to").getAsString() : DEFAULTS.bulkUpTo,
                json.has("armor") && json.get("armor").isJsonObject() ? Armor.fromJson(json.getAsJsonObject("armor")) : Armor.DEFAULTS);
    }

    /** Coins for a weapon of this rarity ({@code null} or "" for an unrolled weapon). */
    public int price(String rarity) {
        if (rarity == null || rarity.isEmpty()) return unrolled;
        return coins.getOrDefault(rarity, unrolled);
    }
}
