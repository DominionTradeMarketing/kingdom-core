package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A coin shop, loaded from data/kingdom_core/kingdom_shops/&lt;id&gt;.json. All prices are Draft.
 * {@code npc} is the town NPC role that runs the shop (like "market_trader"); players must stand near it to buy.
 */
public record ShopDefinition(String id, String title, String npc, String greeting, List<Entry> entries) {

    /**
     * One thing for sale: {@code count} of {@code item} for {@code price} coins.
     * {@code potion} is set for potions, tipped arrows and the like (a potion id like "minecraft:healing").
     */
    public record Entry(String item, int count, int price, String potion, String category) {}

    public static ShopDefinition fromJson(String id, JsonObject json) {
        List<Entry> entries = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("items")) {
            JsonObject o = e.getAsJsonObject();
            int count = o.has("count") ? o.get("count").getAsInt() : 1;
            int price = o.get("price").getAsInt();
            if (count < 1 || count > 64) throw new IllegalArgumentException("Shop " + id + ": count must be 1 to 64");
            if (price < 0) throw new IllegalArgumentException("Shop " + id + ": price can't be negative");
            entries.add(new Entry(o.get("item").getAsString(), count, price,
                    QuestDefinition.string(o, "potion", ""), QuestDefinition.string(o, "category", "")));
        }
        if (entries.isEmpty()) throw new IllegalArgumentException("Shop " + id + " sells nothing");
        return new ShopDefinition(id, QuestDefinition.string(json, "title", id), QuestDefinition.string(json, "npc", ""),
                QuestDefinition.string(json, "greeting", ""), List.copyOf(entries));
    }

    /** The entry at {@code index}, or null if there isn't one. */
    public Entry entry(int index) {
        return index >= 0 && index < entries.size() ? entries.get(index) : null;
    }
}
