package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Titles and collections, from data/kingdom_core/kingdom_settings/titles.json. All Draft.
 * Collections (Hypixel SkyBlock style): picking up certain items counts toward tiers that pay coins.
 * Titles (WoW style): earned for bosses, kills, events, collections...; one can be worn before your name.
 * Plain Java so it can be unit tested.
 */
public record TitleSettings(List<Collection> collections, List<Title> titles) {

    /**
     * @param items item ids, or "#namespace:tag" for an item tag
     * @param tiers counts for each tier, lowest first
     * @param coins coins paid on reaching each tier (same length as tiers)
     */
    public record Collection(String id, String name, String icon, List<String> items, int[] tiers, int[] coins) {
        /** Tiers reached with this many collected. */
        public int tier(long count) {
            int t = 0;
            for (int need : tiers) if (count >= need) t++;
            return t;
        }

        /** Count needed for the next tier, or -1 when every tier is done. */
        public int next(long count) {
            int t = tier(count);
            return t >= tiers.length ? -1 : tiers[t];
        }
    }

    public enum Type {
        /** Beat the gate boss {@code target} (a dungeon id). */
        BOSS,
        /** Beat every gate boss. */
        ALL_BOSSES,
        /** Kill {@code count} monsters of any kind. */
        MONSTER_KILLS,
        /** Kill {@code target} (an entity id) {@code count} times. */
        KILL,
        /** Slay every world enemy in the bestiary at least once. */
        BESTIARY,
        /** Reach tier {@code count} of collection {@code target}. */
        COLLECTION,
        /** Win {@code count} world events. */
        WORLD_EVENTS,
        /** Earn {@code count} Daily Chests. */
        DAILY_CHESTS,
        /** Find {@code count} wild sites. */
        SITES_FOUND,
        /** Loot {@code count} wild site caches. */
        SITES_LOOTED,
        /** Find every page of the traveler's journal. */
        LORE,
        /** Reach player level {@code count}. */
        LEVEL,
        /** Mine {@code count} ores with a pickaxe. */
        ORES_MINED
    }

    /** @param color a Minecraft text color name */
    public record Title(String id, String name, String color, String desc, Type type, String target, int count) {}

    public static final TitleSettings DEFAULTS = new TitleSettings(List.of(), List.of());

    public static TitleSettings fromJson(String id, JsonObject json) {
        List<Collection> collections = new ArrayList<>();
        if (json.has("collections")) {
            for (JsonElement e : json.getAsJsonArray("collections")) {
                JsonObject c = e.getAsJsonObject();
                int[] tiers = ints(c.getAsJsonArray("tiers"));
                int[] coins = c.has("coins") ? ints(c.getAsJsonArray("coins")) : new int[tiers.length];
                if (coins.length != tiers.length) throw new IllegalArgumentException(c.get("id") + ": coins and tiers differ in length");
                List<String> items = new ArrayList<>();
                for (JsonElement i : c.getAsJsonArray("items")) items.add(i.getAsString());
                collections.add(new Collection(c.get("id").getAsString(), c.get("name").getAsString(),
                        c.has("icon") ? c.get("icon").getAsString() : "minecraft:chest", List.copyOf(items), tiers, coins));
            }
        }
        List<Title> titles = new ArrayList<>();
        if (json.has("titles")) {
            for (JsonElement e : json.getAsJsonArray("titles")) {
                JsonObject t = e.getAsJsonObject();
                titles.add(new Title(t.get("id").getAsString(), t.get("name").getAsString(),
                        t.has("color") ? t.get("color").getAsString() : "gold",
                        t.has("desc") ? t.get("desc").getAsString() : "",
                        Type.valueOf(t.get("type").getAsString().toUpperCase(Locale.ROOT)),
                        t.has("target") ? t.get("target").getAsString() : "",
                        t.has("count") ? Math.max(1, t.get("count").getAsInt()) : 1));
            }
        }
        return new TitleSettings(List.copyOf(collections), List.copyOf(titles));
    }

    private static int[] ints(JsonArray a) {
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsInt();
        return out;
    }

    @Nullable
    public Collection collection(String id) {
        return collections.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }

    @Nullable
    public Title title(String id) {
        return titles.stream().filter(t -> t.id().equals(id)).findFirst().orElse(null);
    }
}
