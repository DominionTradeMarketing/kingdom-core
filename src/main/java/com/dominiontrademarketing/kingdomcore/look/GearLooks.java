package com.dominiontrademarketing.kingdomcore.look;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * What our class gear looks like (card 2026-12-18: "Use Fantasy Armor + Weapons mods"; the person found our own
 * flat armor and small weapons ugly). Every gear set keeps its own items, names, stats, tier and boss gate; worn and
 * held, it shows the 3D armor of a Fantasy Armor set and the big model of a Fantasy Weapons weapon instead.
 *
 * <p>The table is data/kingdom_core/kingdom_settings/gear_looks.json: per class, one armor set per look step and one
 * weapon per tier. We never copy the two mods' files (All Rights Reserved): they are installed next to ours and
 * {@link GearLookClient} borrows their renderer and baked models by item id. Their own items can't be crafted
 * (qol/VanillaCuts.CUT_RECIPE_MODS), so nobody skips the ladder.
 */
public final class GearLooks {
    public static final String ARMOR_MOD = "fantasy_armor";
    public static final String WEAPON_MOD = "fantasy_weapons";
    private static final String FILE = "/data/" + KingdomCore.MODID + "/kingdom_settings/gear_looks.json";

    /** First gear tier of each armor look step. */
    private static final int[] STEPS;
    private static final Map<String, List<String>> ARMOR = new LinkedHashMap<>();
    private static final Map<String, List<String>> WEAPONS = new LinkedHashMap<>();

    static {
        try (InputStream in = GearLooks.class.getResourceAsStream(FILE)) {
            if (in == null) throw new IllegalStateException("Missing " + FILE);
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray steps = json.getAsJsonArray("armor_steps");
            STEPS = new int[steps.size()];
            for (int i = 0; i < STEPS.length; i++) STEPS[i] = steps.get(i).getAsInt();
            read(json.getAsJsonObject("armor"), ARMOR);
            read(json.getAsJsonObject("weapons"), WEAPONS);
        } catch (IOException e) {
            throw new IllegalStateException("Can't read " + FILE, e);
        }
    }

    private GearLooks() {}

    private static void read(JsonObject from, Map<String, List<String>> into) {
        for (Map.Entry<String, JsonElement> e : from.entrySet()) {
            List<String> names = new ArrayList<>();
            e.getValue().getAsJsonArray().forEach(n -> names.add(n.getAsString()));
            into.put(e.getKey(), List.copyOf(names));
        }
    }

    public static void register(IEventBus modBus) {
        Wardrobe.register();
        if (FMLEnvironment.dist.isClient()) GearLookClient.init(modBus);
    }

    /** Which armor look step a gear tier wears (0 = the first). */
    public static int step(int tier) {
        int step = 0;
        for (int i = 0; i < STEPS.length; i++) if (tier >= STEPS[i]) step = i;
        return step;
    }

    /** One armor look of one class: {@code tier} is the first gear tier that wears {@code set}. */
    @FunctionalInterface
    public interface ArmorLook {
        void accept(String classId, int tier, String set);
    }

    /** Every class's armor looks, class by class, lowest tier first ({@link Costumes} offers them in the Wardrobe). */
    public static void eachArmorLook(ArmorLook each) {
        for (Map.Entry<String, List<String>> e : ARMOR.entrySet()) {
            for (int i = 0; i < e.getValue().size() && i < STEPS.length; i++) each.accept(e.getKey(), STEPS[i], e.getValue().get(i));
        }
    }

    /** The Fantasy Armor set this gear set looks like ("silver_knight"), or null if it keeps its own look. */
    @Nullable
    public static String armorSet(GearDefinition def) {
        List<String> sets = ARMOR.get(def.classId());
        if (sets == null || sets.isEmpty()) return null;
        return sets.get(Math.min(step(def.tier()), sets.size() - 1));
    }

    /** The Fantasy Armor item whose model this gear set's piece wears in {@code slot}, or null. */
    @Nullable
    public static ResourceLocation armorPiece(GearDefinition def, EquipmentSlot slot) {
        String set = armorSet(def);
        String piece = switch (slot) {
            case HEAD -> "helmet";
            case CHEST -> "chestplate";
            case LEGS -> "leggings";
            case FEET -> "boots";
            default -> null;
        };
        return set == null || piece == null ? null : ResourceLocation.fromNamespaceAndPath(ARMOR_MOD, set + "_" + piece);
    }

    /** The Fantasy Weapons item whose models this gear set's weapon wears, or null if it keeps its own (bows). */
    @Nullable
    public static ResourceLocation weapon(GearDefinition def) {
        List<String> names = WEAPONS.get(def.classId());
        if (names == null || names.isEmpty()) return null;
        return ResourceLocation.fromNamespaceAndPath(WEAPON_MOD, "weapon_" + names.get(Math.min(def.tier(), names.size()) - 1));
    }

    /**
     * Boot check: every gear set has an armor look whose four pieces exist, every non-bow weapon has a look that
     * exists, no two classes share an armor set, and a class's look changes at every step (so a new tier that should
     * look new does).
     */
    public static String selfTest() {
        List<String> bad = new ArrayList<>();
        Map<String, String> owner = new HashMap<>();
        int armor = 0;
        int weapons = 0;
        int own = 0;
        for (GearDefinition def : Gear.definitions()) {
            String set = armorSet(def);
            if (set == null) {
                bad.add(def.id() + " has no armor look");
            } else {
                String other = owner.putIfAbsent(set, def.classId());
                if (other != null && !other.equals(def.classId())) bad.add(set + " is worn by both the " + other + " and the " + def.classId());
                boolean whole = true;
                for (EquipmentSlot slot : Gear.ARMOR_SLOTS) {
                    ResourceLocation piece = armorPiece(def, slot);
                    if (piece == null || !BuiltInRegistries.ITEM.containsKey(piece)) {
                        bad.add(def.id() + ": no item " + piece);
                        whole = false;
                    }
                }
                if (whole) armor++;
            }
            ResourceLocation weapon = weapon(def);
            if (weapon == null) {
                if (def.weapon().type() == GearDefinition.WeaponType.BOW) own++;
                else bad.add(def.weapon().id() + " has no weapon look");
            } else if (!BuiltInRegistries.ITEM.containsKey(weapon)) {
                bad.add(def.weapon().id() + ": no item " + weapon);
            } else {
                weapons++;
            }
        }
        for (Map.Entry<String, List<String>> e : ARMOR.entrySet()) {
            if (e.getValue().size() != STEPS.length) bad.add(e.getKey() + " has " + e.getValue().size() + " armor looks for " + STEPS.length + " steps");
            if (e.getValue().stream().distinct().count() != e.getValue().size()) bad.add(e.getKey() + " repeats an armor look");
        }
        for (Map.Entry<String, List<String>> e : WEAPONS.entrySet()) {
            if (e.getValue().size() != GearDefinition.MAX_TIER) bad.add(e.getKey() + " has " + e.getValue().size() + " weapon looks for " + GearDefinition.MAX_TIER + " tiers");
            if (e.getValue().stream().distinct().count() != e.getValue().size()) bad.add(e.getKey() + " repeats a weapon look");
        }
        if (step(1) != 0 || step(GearDefinition.MAX_TIER) != STEPS.length - 1) bad.add("armor steps don't span tiers 1 to " + GearDefinition.MAX_TIER);
        if (!bad.isEmpty()) return "FAIL " + bad;
        return "OK " + armor + " armor sets wear " + owner.size() + " looks, " + weapons + " weapons wear a big model, " + own + " bows keep their own";
    }
}
