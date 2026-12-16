package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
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
            for (int tier = 1; tier <= 3; tier++) assertTrue(seen.contains(c + tier), c + " tier " + tier);
        }
    }

    /** Owner's rule: gear past tier 1 needs a clan Forge alloy, and tier 1 must not. */
    @Test
    void onlyHigherTiersNeedAForgeAlloy() throws IOException {
        Path recipes = Path.of("src/main/resources/data/kingdom_core/recipe");
        JsonObject forge = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/kingdom_core/kingdom_recipes/forge.json"))).getAsJsonObject();
        Set<String> alloys = new HashSet<>();
        forge.getAsJsonArray("recipes").forEach(r -> alloys.add(r.getAsJsonObject().get("output").getAsString()));
        List<Path> files;
        try (Stream<Path> s = Files.list(DIR)) {
            files = s.toList();
        }
        for (Path p : files) {
            String id = p.getFileName().toString().replace(".json", "");
            GearDefinition g = GearDefinition.fromJson(id, json(id));
            for (String item : List.of(id + "_helmet", id + "_chestplate", id + "_leggings", id + "_boots", g.weapon().id())) {
                String recipe = Files.readString(recipes.resolve(item + ".json"));
                assertEquals(g.tier() > 1, alloys.stream().anyMatch(a -> recipe.contains('"' + a + '"')), item);
            }
        }
    }

    /** A higher tier is never worse than the one below it for the same class. */
    @Test
    void higherTiersAreBetter() throws IOException {
        for (String[] pair : new String[][] {{"levy", "trollhewn"}, {"alley", "mirefang"}, {"fletcher", "greenwood"},
                {"gatekeeper", "shaleguard"}, {"hedge", "gloomspun"},
                {"trollhewn", "kingsward"}, {"mirefang", "duskwoven"}, {"greenwood", "starfall"},
                {"shaleguard", "dawnwall"}, {"gloomspun", "emberveil"}}) {
            GearDefinition low = GearDefinition.fromJson(pair[0], json(pair[0]));
            GearDefinition high = GearDefinition.fromJson(pair[1], json(pair[1]));
            assertEquals(low.classId(), high.classId());
            assertEquals(low.weapon().type(), high.weapon().type());
            assertEquals(low.bonus().type(), high.bonus().type());
            assertTrue(high.armor().total() > low.armor().total(), pair[1] + " armor");
            assertTrue(high.bonus().amount() > low.bonus().amount(), pair[1] + " set bonus");
            assertTrue(high.weapon().durability() > low.weapon().durability(), pair[1] + " durability");
            assertTrue(high.weapon().damage() > low.weapon().damage() || high.weapon().arrowBonus() > low.weapon().arrowBonus(), pair[1] + " damage");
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
        tier.addProperty("tier", 4);
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", tier));
        JsonObject share = json("hedge");
        share.getAsJsonObject("set_bonus").addProperty("amount", 1.5);
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", share));
        JsonObject type = json("hedge");
        type.getAsJsonObject("set_bonus").addProperty("type", "fly");
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", type));
    }
}
