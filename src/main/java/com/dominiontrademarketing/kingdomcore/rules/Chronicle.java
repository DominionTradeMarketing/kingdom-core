package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A theme's story chain for clan kingdoms, from data/kingdom_core/kingdom_chronicles/&lt;theme&gt;.json.
 * The clan works through the steps in order; each pays clan coins and theme components into the clan.
 */
public record Chronicle(String theme, String name, String intro, List<Step> steps) {

    public enum Type { BUILD, STOCK, RAIDS }

    /**
     * BUILD: a {@code target} module in this theme at {@code level} or higher. STOCK: hand in {@code count} of item
     * {@code target} from the clan stock. RAIDS: {@code count} raids won in total.
     */
    public record Step(String name, String text, Type type, String target, int count, int level, long coins, Map<String, Integer> stock) {}

    public static Chronicle fromJson(String id, JsonObject json) {
        List<Step> steps = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("steps")) {
            JsonObject o = e.getAsJsonObject();
            Type type = Type.valueOf(o.get("type").getAsString().toUpperCase(java.util.Locale.ROOT));
            JsonObject r = o.has("reward") ? o.getAsJsonObject("reward") : new JsonObject();
            Map<String, Integer> stock = new LinkedHashMap<>();
            if (r.has("stock")) for (Map.Entry<String, JsonElement> s : r.getAsJsonObject("stock").entrySet()) stock.put(s.getKey(), s.getValue().getAsInt());
            steps.add(new Step(o.get("name").getAsString(), o.has("text") ? o.get("text").getAsString() : "", type,
                    o.has("target") ? o.get("target").getAsString() : "", o.has("count") ? Math.max(1, o.get("count").getAsInt()) : 1,
                    o.has("level") ? Math.max(1, o.get("level").getAsInt()) : 1, r.has("coins") ? r.get("coins").getAsLong() : 0,
                    Collections.unmodifiableMap(stock)));
        }
        return new Chronicle(id, json.has("name") ? json.get("name").getAsString() : id,
                json.has("intro") ? json.get("intro").getAsString() : "", List.copyOf(steps));
    }

    /** The step at {@code done} (how many are finished), or null when the chain is complete. */
    public Step current(int done) {
        return done >= 0 && done < steps.size() ? steps.get(done) : null;
    }

    /**
     * True if a step is met.
     *
     * @param themedLevel highest level of the step's module built in this chronicle's theme (0 if none)
     * @param inStock     how many of the step's item the clan stock holds
     * @param raidsWon    raids the clan has won
     */
    public static boolean met(Step step, int themedLevel, int inStock, int raidsWon) {
        return switch (step.type()) {
            case BUILD -> themedLevel >= step.level();
            case STOCK -> inStock >= step.count();
            case RAIDS -> raidsWon >= step.count();
        };
    }
}
