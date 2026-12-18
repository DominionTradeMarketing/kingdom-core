package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonObject;

/**
 * Prices for town services, from data/kingdom_core/kingdom_settings/town.json. All Draft numbers.
 *
 * @param repairBase        coins to repair any damaged item
 * @param repairPerPercent  extra coins per 1% of durability restored
 * @param enchantedRepairX  repair cost multiplier for enchanted items
 * @param cleanseCost       coins for the Alchemist to remove all bad effects
 * @param partySize         most players in one party
 * @param partyShareRange   party members within this many blocks share quest kills, XP and kill coins
 * @param partyXpShare      unused since vanilla XP was cut (lean loot 2026-12-18); Level XP is shared by Levels
 * @param partyCoinShare    share of a kill's coins each nearby party member gets (1 = the same as the killer)
 */
public record TownSettings(int repairBase, double repairPerPercent, double enchantedRepairX, int cleanseCost,
                           int partySize, int partyShareRange, double partyXpShare, double partyCoinShare) {
    public static final TownSettings DEFAULTS = new TownSettings(5, 0.5, 2.0, 20, 6, 48, 1.0, 1.0);

    public static TownSettings fromJson(String id, JsonObject json) {
        return new TownSettings(
                json.has("repair_base") ? Math.max(0, json.get("repair_base").getAsInt()) : DEFAULTS.repairBase,
                json.has("repair_per_percent") ? Math.max(0, json.get("repair_per_percent").getAsDouble()) : DEFAULTS.repairPerPercent,
                json.has("enchanted_repair_multiplier") ? Math.max(1, json.get("enchanted_repair_multiplier").getAsDouble()) : DEFAULTS.enchantedRepairX,
                json.has("cleanse_cost") ? Math.max(0, json.get("cleanse_cost").getAsInt()) : DEFAULTS.cleanseCost,
                json.has("party_size") ? Math.max(2, json.get("party_size").getAsInt()) : DEFAULTS.partySize,
                json.has("party_share_range") ? Math.max(0, json.get("party_share_range").getAsInt()) : DEFAULTS.partyShareRange,
                json.has("party_xp_share") ? Math.max(0, json.get("party_xp_share").getAsDouble()) : DEFAULTS.partyXpShare,
                json.has("party_coin_share") ? Math.max(0, json.get("party_coin_share").getAsDouble()) : DEFAULTS.partyCoinShare);
    }

    /** Coins to repair an item that is missing {@code damage} of {@code maxDamage} durability. 0 if it isn't damaged. */
    public int repairCost(int damage, int maxDamage, boolean enchanted) {
        if (damage <= 0 || maxDamage <= 0) return 0;
        double percent = 100.0 * Math.min(damage, maxDamage) / maxDamage;
        double cost = repairBase + percent * repairPerPercent;
        if (enchanted) cost *= enchantedRepairX;
        return (int) Math.ceil(cost);
    }
}
