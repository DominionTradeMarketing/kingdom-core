package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Kingdom crafting stations, production and rune/ward data. */
class KingdomCraftingTest {
    private static final Path DATA = Path.of("src/main/resources/data/kingdom_core");

    private static JsonObject read(Path p) throws IOException {
        try (Reader r = new InputStreamReader(Files.newInputStream(p), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r).getAsJsonObject();
        }
    }

    private static Map<String, StationRecipe> recipes() throws IOException {
        Map<String, StationRecipe> out = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(DATA.resolve("kingdom_recipes"))) {
            for (Path p : files.sorted().toList()) {
                for (StationRecipe r : StationRecipe.listFromJson(p.getFileName().toString(), read(p))) {
                    assertNull(out.put(r.id(), r), "duplicate recipe id " + r.id());
                }
            }
        }
        return out;
    }

    @Test
    void everyRecipeIsMadeAtARealModuleAndLevel() throws IOException {
        Map<String, StationRecipe> all = recipes();
        assertTrue(all.size() >= 25, "recipes: " + all.size());
        for (StationRecipe r : all.values()) {
            for (String station : r.stations()) {
                assertTrue(Files.exists(DATA.resolve("kingdom_modules/" + station + ".json")), r.id() + " station " + station);
            }
            assertTrue(r.level() >= 1 && r.level() <= 3, r.id() + " level");
            assertTrue(r.tier() >= 0 && r.tier() <= 5, r.id() + " tier");
            for (String item : r.inputs().keySet()) assertTrue(item.contains(":"), r.id() + " input " + item);
        }
        // the alloy ladder: one per tier, each at its tier
        String[] alloys = {"naga_steel", "lichbound_silver", "hydrafire_bronze", "ghastglass_steel", "frostforged_steel", "crownmetal"};
        for (int t = 0; t < alloys.length; t++) {
            StationRecipe r = all.get(alloys[t]);
            assertNotNull(r, alloys[t]);
            assertEquals(t, r.tier(), alloys[t] + " tier");
            assertTrue(r.madeAt("forge"));
        }
    }

    @Test
    void kingdomItemsUsedAsInputsAreMadeSomewhere() throws IOException {
        Map<String, StationRecipe> all = recipes();
        Set<String> made = new java.util.HashSet<>();
        for (StationRecipe r : all.values()) made.add(r.output());
        for (StationRecipe r : all.values()) {
            for (String item : r.inputs().keySet()) {
                if (!item.startsWith("kingdom_core:")) continue;
                // enemy drops come from the world, everything else from a station
                if (List.of("kingdom_core:blood_vial", "kingdom_core:tainted_blood").contains(item)) continue;
                assertTrue(made.contains(item), r.id() + " needs " + item + " but nothing makes it");
            }
        }
    }

    @Test
    void lockedReasonsAndCraftCounts() throws IOException {
        StationRecipe r = recipes().get("hydrafire_bronze");
        assertNotNull(r.lockedReason(2, 1, t -> "T" + t));
        assertNotNull(r.lockedReason(1, 2, t -> "T" + t));
        assertNull(r.lockedReason(2, 2, t -> "T" + t));
        Map<String, Integer> have = new HashMap<>();
        r.inputs().forEach((k, v) -> have.put(k, v * 3));
        assertEquals(3, r.maxCrafts(have));
        have.put(r.inputs().keySet().iterator().next(), 0);
        assertEquals(0, r.maxCrafts(have));
        assertEquals(r.inputs().values().iterator().next() * 4, r.inputsFor(4).values().iterator().next());
    }

    @Test
    void productionAddsWholeItemsAndKeepsFractions() {
        Map<String, Double> rates = Map.of("minecraft:wheat", 16.0, "kingdom_core:ley_crystal", 0.5);
        Map<String, Double> carry = new HashMap<>();
        Map<String, Integer> stock = new HashMap<>();
        Map<String, Integer> added = ProductionSettings.produce(rates, 1.5, 0, carry, stock, 512);
        assertEquals(24, added.get("minecraft:wheat"));
        assertFalse(added.containsKey("kingdom_core:ley_crystal"));
        assertEquals(0.75, carry.get("kingdom_core:ley_crystal"), 1e-9);
        ProductionSettings.produce(rates, 0.5, 0, carry, stock, 512);
        assertEquals(1, stock.get("kingdom_core:ley_crystal"));
        assertEquals(32, stock.get("minecraft:wheat"));
        // bonus and cap
        Map<String, Integer> capped = new HashMap<>(Map.of("minecraft:wheat", 500));
        ProductionSettings.produce(Map.of("minecraft:wheat", 16.0), 1, 0.5, new HashMap<>(), capped, 512);
        assertEquals(512, capped.get("minecraft:wheat"));
        Map<String, Integer> bonus = new HashMap<>();
        ProductionSettings.produce(Map.of("minecraft:wheat", 16.0), 1, 0.5, new HashMap<>(), bonus, 512);
        assertEquals(24, bonus.get("minecraft:wheat"));
    }

    @Test
    void productionFileMatchesModules() throws IOException {
        ProductionSettings p = ProductionSettings.fromJson("production", read(DATA.resolve("kingdom_settings/production.json")));
        assertTrue(p.modules().size() >= 5);
        for (String mod : p.modules().keySet()) {
            assertTrue(Files.exists(DATA.resolve("kingdom_modules/" + mod + ".json")), "production module " + mod);
            assertEquals(3, p.modules().get(mod).size(), mod + " has a rate per level");
        }
        assertEquals(16.0, p.rates("farm", 1).get("minecraft:wheat"));
        assertTrue(p.cap(3) > p.cap(1) && p.cap(1) > p.cap(0));
        assertEquals(p.pylonBonusMax(), p.bonus(100));
        // Farms and Lumber Yards earn coins; recipe goods are never sold
        assertTrue(p.coinsPerHour(p.rates("farm", 1)) >= 5, "farm earns");
        assertTrue(p.coinsPerHour(p.rates("lumber_yard", 1)) >= 5, "lumber yard earns");
        for (String kept : List.of("minecraft:coal", "minecraft:raw_iron", "minecraft:golden_carrot", "kingdom_core:ley_crystal", "minecraft:amethyst_shard"))
            assertFalse(p.sell().containsKey(kept), kept + " is a recipe good");
    }

    @Test
    void stewardSellsWholeCoinsOnly() {
        Map<String, Integer> stock = new HashMap<>(Map.of("minecraft:wheat", 10, "minecraft:coal", 5));
        long coins = ProductionSettings.sell(Map.of("minecraft:wheat", 0.25), stock);
        assertEquals(2, coins);
        assertEquals(2, stock.get("minecraft:wheat"));
        assertEquals(5, stock.get("minecraft:coal"));
        assertEquals(0, ProductionSettings.sell(Map.of("minecraft:wheat", 0.25), stock));
    }

    @Test
    void runesAndWardsAreAllDescribed() throws IOException {
        GearMagicSettings g = GearMagicSettings.fromJson("gear_magic", read(DATA.resolve("kingdom_settings/gear_magic.json")));
        for (String r : List.of("rune_of_vigor", "rune_of_warding", "rune_of_swiftness", "rune_of_might", "rune_of_reach", "rune_of_fortune")) {
            GearMagicSettings.Rune rune = g.runes().get(r);
            assertNotNull(rune, r);
            assertTrue(rune.gear().equals("armor") || rune.gear().equals("weapon"), r + " gear");
            assertTrue(Set.of("add_value", "add_multiplied_base", "add_multiplied_total").contains(rune.operation()), r + " operation");
        }
        for (String w : List.of("poison_ward", "blight_ward", "shadow_ward", "blood_ward", "fire_ward", "frost_ward")) {
            assertNotNull(g.wards().get(w), w);
        }
        assertTrue(g.wards().get("fire_ward").fire());
        assertTrue(g.wards().get("frost_ward").thaw());
    }
}
