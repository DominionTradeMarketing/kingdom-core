package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition.BonusType;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition.WeaponType;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class GearTest {
    private static final Path DIR = Path.of("src/main/resources/data/kingdom_core/kingdom_gear");
    private static final List<String> CLASSES = List.of("warrior", "assassin", "archer", "bastion", "mage");

    private static JsonObject json(String id) throws IOException {
        return JsonParser.parseString(Files.readString(DIR.resolve(id + ".json"))).getAsJsonObject();
    }

    @Test
    void everyGearFileLoadsAndEachClassHasOneSetPerTier() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(DIR)) {
            files = s.toList();
        }
        Set<String> seen = new HashSet<>();
        Set<String> weapons = new HashSet<>();
        for (Path p : files) {
            String id = p.getFileName().toString().replace(".json", "");
            GearDefinition g = GearDefinition.fromJson(id, json(id));
            assertTrue(seen.add(g.classId() + g.tier()), "two sets for " + g.classId() + " tier " + g.tier());
            assertTrue(weapons.add(g.weapon().id()), "weapon id used twice: " + g.weapon().id());
        }
        for (String c : CLASSES) {
            for (int tier = 1; tier <= GearDefinition.MAX_TIER; tier++) assertTrue(seen.contains(c + tier), c + " tier " + tier);
        }
    }

    /**
     * Owner's rule, widened for the 10-tier ladder (2026-12-18): tier 1 is bought, and every later tier is an upgrade of
     * the same class's piece one tier below that takes that tier's part from gear_tiers.json (a clan Forge alloy for
     * the boss tiers, iron or a mining ingot for the others). Tier 3 still needs Naga Steel, tier 6 Hydrafire Bronze.
     */
    @Test
    void everyTierUpgradesTheTierBelowWithItsPart() throws IOException {
        Path recipes = Path.of("src/main/resources/data/kingdom_core/recipe");
        GearLadder ladder = GearLadder.fromJson(JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/kingdom_core/kingdom_settings/gear_tiers.json"))).getAsJsonObject());
        assertEquals(GearDefinition.MAX_TIER, ladder.top());
        assertEquals("kingdom_core:naga_steel", ladder.tier(3).part());
        assertEquals("kingdom_core:hydrafire_bronze", ladder.tier(6).part());
        Map<String, GearDefinition> byClassTier = new HashMap<>();
        Map<String, String> setOf = new HashMap<>();
        for (Path p : files()) {
            String id = p.getFileName().toString().replace(".json", "");
            GearDefinition g = GearDefinition.fromJson(id, json(id));
            byClassTier.put(g.classId() + g.tier(), g);
            setOf.put(g.classId() + g.tier(), id);
        }
        for (String c : CLASSES) {
            for (int tier = 2; tier <= GearDefinition.MAX_TIER; tier++) {
                String id = setOf.get(c + tier);
                String below = setOf.get(c + (tier - 1));
                GearDefinition g = byClassTier.get(c + tier);
                String[][] pairs = {{id + "_helmet", below + "_helmet"}, {id + "_chestplate", below + "_chestplate"},
                        {id + "_leggings", below + "_leggings"}, {id + "_boots", below + "_boots"},
                        {g.weapon().id(), byClassTier.get(c + (tier - 1)).weapon().id()}};
                for (String[] pair : pairs) {
                    JsonObject r = JsonParser.parseString(Files.readString(recipes.resolve(pair[0] + ".json"))).getAsJsonObject();
                    assertEquals("kingdom_core:gear_upgrade", r.get("type").getAsString(), pair[0]);
                    assertEquals("kingdom_core:" + pair[1], r.getAsJsonObject("base").get("item").getAsString(), pair[0] + " base");
                    assertEquals(ladder.tier(tier).part(), r.getAsJsonObject("addition").get("item").getAsString(), pair[0] + " part");
                }
            }
            String t1 = setOf.get(c + 1);
            assertFalse(Files.readString(recipes.resolve(t1 + "_helmet.json")).contains("gear_upgrade"), t1 + " is bought, not upgraded");
        }
    }

    /**
     * A higher tier is never worse than the one below it for the same class, and the weapon always hits harder by
     * about the same step, so no single tier is a jump that makes a player overpowered.
     */
    @Test
    void higherTiersAreBetterInEvenSteps() throws IOException {
        Map<String, GearDefinition> byClassTier = new HashMap<>();
        for (Path p : files()) {
            String id = p.getFileName().toString().replace(".json", "");
            GearDefinition g = GearDefinition.fromJson(id, json(id));
            byClassTier.put(g.classId() + g.tier(), g);
        }
        for (String c : CLASSES) {
            for (int tier = 2; tier <= GearDefinition.MAX_TIER; tier++) {
                GearDefinition low = byClassTier.get(c + (tier - 1));
                GearDefinition high = byClassTier.get(c + tier);
                String name = c + " tier " + tier;
                assertEquals(low.weapon().type(), high.weapon().type(), name);
                assertEquals(low.bonus().type(), high.bonus().type(), name);
                double lowDef = low.armor().total() + low.armor().toughness() + low.armor().health();
                double highDef = high.armor().total() + high.armor().toughness() + high.armor().health();
                assertTrue(highDef >= lowDef, name + " defence " + lowDef + " -> " + highDef);
                assertTrue(high.armor().total() <= 20, name + " armor past Minecraft's useful cap");
                assertTrue(high.bonus().amount() > low.bonus().amount(), name + " set bonus");
                assertTrue(high.weapon().durability() > low.weapon().durability(), name + " durability");
                double step = high.weapon().power() / low.weapon().power();
                assertTrue(step > 1.0, name + " weapon not stronger");
                assertTrue(step < 1.25, name + " weapon jumps " + step + "x in one tier");
            }
            double whole = byClassTier.get(c + GearDefinition.MAX_TIER).weapon().power() / byClassTier.get(c + 1).weapon().power();
            assertTrue(whole > 2.0 && whole < 2.7, c + " tier 10 is " + whole + "x tier 1");
        }
    }

    private static List<Path> files() throws IOException {
        try (Stream<Path> s = Files.list(DIR)) {
            return s.toList();
        }
    }

    @Test
    void readsStats() throws IOException {
        GearDefinition g = GearDefinition.fromJson("levy", json("levy"));
        assertEquals("warrior", g.classId());
        assertEquals(WeaponType.LONGSWORD, g.weapon().type());
        assertEquals(BonusType.KILL_HEAL, g.bonus().type());
        assertEquals(g.armor().helmet() + g.armor().chestplate() + g.armor().leggings() + g.armor().boots(), g.armor().total());
    }

    @Test
    void rejectsBadFiles() throws IOException {
        JsonObject tier = json("levy");
        tier.addProperty("tier", 11);
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", tier));
        JsonObject share = json("hedge");
        share.getAsJsonObject("set_bonus").addProperty("amount", 1.5);
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", share));
        JsonObject type = json("hedge");
        type.getAsJsonObject("set_bonus").addProperty("type", "fly");
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", type));
    }
}
