package com.dominiontrademarketing.kingdomcore.gear;

import java.util.Locale;

import com.google.gson.JsonObject;

/**
 * One gear set (4 armor pieces and a weapon) for one class, from data/kingdom_core/kingdom_gear/&lt;id&gt;.json.
 * Plain Java, so it can be unit tested. All numbers are Draft.
 */
public record GearDefinition(String id, String name, String classId, int tier, Armor armor, Weapon weapon, SetBonus bonus) {
    /** The gear ladder's top tier (kingdom_settings/gear_tiers.json, tools/gear/make_tiers.py). */
    public static final int MAX_TIER = 10;

    public enum WeaponType { LONGSWORD, DAGGER, BOW, HAMMER, STAFF }

    /**
     * KILL_HEAL: health healed per hostile kill. SPEED: extra movement speed (0.05 = 5%). ARROW_SLOW: chance per arrow hit.
     * HEALTH: extra max health. MAGIC_RESIST: share of fire and magic damage removed.
     */
    public enum BonusType { KILL_HEAL, SPEED, ARROW_SLOW, HEALTH, MAGIC_RESIST }

    /**
     * {@code durability} is the armor multiplier (iron is 15). {@code sound} is "iron" or "leather". {@code health} is
     * extra max health from the whole set (split over the pieces worn, any class), for the top tiers where Minecraft's
     * armor points stop helping.
     */
    public record Armor(int helmet, int chestplate, int leggings, int boots, float toughness, int durability,
            int enchantability, String sound, String repair, int health) {
        public int total() {
            return helmet + chestplate + leggings + boots;
        }
    }

    /** {@code damage} and {@code speed} are the final numbers players see. The bonuses are shares (0.05 = 5%). */
    public record Weapon(String id, WeaponType type, double damage, double speed, int durability,
            float arrowBonus, float boltDamage, float skillBonus) {
        /**
         * One number for "how hard this weapon hits", comparable within a weapon type: melee damage, a bow's arrow
         * multiplier, a staff's bolt damage. Used to scale a weapon down to the tier its holder may use.
         */
        public double power() {
            return switch (type) {
                case BOW -> 1 + arrowBonus;
                case STAFF -> boltDamage > 0 ? boltDamage : damage;
                default -> damage;
            };
        }
    }

    public record SetBonus(BonusType type, double amount, String text) {}

    public static GearDefinition fromJson(String id, JsonObject json) {
        JsonObject a = json.getAsJsonObject("armor");
        Armor armor = new Armor(a.get("helmet").getAsInt(), a.get("chestplate").getAsInt(), a.get("leggings").getAsInt(),
                a.get("boots").getAsInt(), (float) number(a, "toughness", 0), a.get("durability").getAsInt(),
                a.get("enchantability").getAsInt(), a.get("sound").getAsString(), a.get("repair").getAsString(),
                (int) number(a, "health", 0));
        JsonObject w = json.getAsJsonObject("weapon");
        Weapon weapon = new Weapon(w.get("id").getAsString(), WeaponType.valueOf(upper(w, "type")), number(w, "damage", 1),
                number(w, "speed", 4), w.get("durability").getAsInt(), (float) number(w, "arrow_bonus", 0),
                (float) number(w, "bolt_damage", 0), (float) number(w, "skill_bonus", 0));
        JsonObject b = json.getAsJsonObject("set_bonus");
        SetBonus bonus = new SetBonus(BonusType.valueOf(upper(b, "type")), b.get("amount").getAsDouble(), b.get("text").getAsString());
        int tier = json.get("tier").getAsInt();
        if (tier < 1 || tier > MAX_TIER) throw new IllegalArgumentException("Gear " + id + ": tier must be 1 to " + MAX_TIER);
        if (armor.health() < 0) throw new IllegalArgumentException("Gear " + id + ": armor health can't be negative");
        if (armor.durability() < 1 || weapon.durability() < 1) throw new IllegalArgumentException("Gear " + id + ": durability must be at least 1");
        if (bonus.amount() < 0) throw new IllegalArgumentException("Gear " + id + ": set bonus can't be negative");
        if ((bonus.type() == BonusType.ARROW_SLOW || bonus.type() == BonusType.MAGIC_RESIST) && bonus.amount() > 1) {
            throw new IllegalArgumentException("Gear " + id + ": that set bonus is a share, so at most 1");
        }
        return new GearDefinition(id, json.get("name").getAsString(), json.get("class").getAsString(), tier, armor, weapon, bonus);
    }

    private static String upper(JsonObject o, String key) {
        return o.get(key).getAsString().toUpperCase(Locale.ROOT);
    }

    private static double number(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }
}
