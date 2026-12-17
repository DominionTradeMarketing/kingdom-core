package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class WeaponRollTest {
    private static WeaponRollSettings settings() throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/kingdom_core/kingdom_settings/weapon_rolls.json"))).getAsJsonObject();
        return WeaponRollSettings.fromJson("weapon_rolls", json);
    }

    @Test
    void settingsLoadWithEveryPerkAndElementTheCodeKnows() throws IOException {
        WeaponRollSettings s = settings();
        assertEquals(java.util.List.of("common", "uncommon", "rare", "epic", "legendary"), s.rarityOrder());
        assertEquals(Set.copyOf(WeaponRollSettings.PERK_IDS), s.perks().keySet());
        assertEquals(Set.copyOf(WeaponRollSettings.ELEMENT_IDS), s.elements().keySet());
        assertEquals("rare", s.bossFloor());
        assertFalse(s.legendaryTitles().isEmpty());
    }

    /** Weapons should feel one of a kind: many different names, every rarity seen, rarer ones rarer. */
    @Test
    void rollsAreVariedAndRarityIsWeighted() throws IOException {
        WeaponRollSettings s = settings();
        Random random = new Random(42);
        Map<String, Integer> counts = new HashMap<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < 20_000; i++) {
            Roll r = s.roll(random, null, true);
            counts.merge(r.rarity(), 1, Integer::sum);
            names.add(r.prefix() + "|" + r.title() + "|" + r.element() + "|" + r.perks().keySet());
        }
        for (String id : s.rarityOrder()) assertTrue(counts.getOrDefault(id, 0) > 0, "never rolled " + id);
        assertTrue(counts.get("common") > counts.get("rare"));
        assertTrue(counts.get("rare") > counts.get("legendary"));
        double legendary = counts.get("legendary") / 20_000.0;
        assertTrue(legendary > 0.008 && legendary < 0.025, "legendary share " + legendary);
        assertTrue(names.size() > 200, "only " + names.size() + " different weapons");
    }

    /** Rolls are only ever upgrades, and stay inside their rarity's ranges. */
    @Test
    void rollsStayInsideTheirRanges() throws IOException {
        WeaponRollSettings s = settings();
        Random random = new Random(7);
        for (int i = 0; i < 5_000; i++) {
            Roll r = s.roll(random, null, i % 2 == 0);
            WeaponRollSettings.Rarity rarity = s.rarity(r.rarity());
            assertTrue(r.damage() >= rarity.damage()[0] - 1e-9 && r.damage() <= rarity.damage()[1] + 1e-9);
            assertEquals(Math.min(rarity.perks(), i % 2 == 0 ? 4 : 2), r.perks().size(), "perk count for " + r.rarity());
            r.perks().forEach((id, v) -> {
                double[] range = s.perks().get(id).range();
                assertTrue(v >= range[0] - 1e-9 && v <= range[1] + 1e-9, id + " " + v);
                assertTrue(v > 0);
            });
            if (!r.element().isEmpty()) {
                double[] c = s.elements().get(r.element()).chance();
                assertTrue(r.elementChance() >= c[0] - 1e-9 && r.elementChance() <= c[1] + 1e-9);
            }
            assertFalse(r.prefix().isEmpty(), "every weapon gets a name");
            assertEquals(r.rarity().equals("legendary"), !r.title().isEmpty(), "only legendaries get a title");
            if (r.rarity().equals("legendary")) assertFalse(r.element().isEmpty(), "legendaries always have an element");
        }
    }

    @Test
    void bowsAndStaffsNeverGetMeleePerks() throws IOException {
        WeaponRollSettings s = settings();
        Random random = new Random(3);
        for (int i = 0; i < 3_000; i++) {
            Roll r = s.roll(random, null, false);
            assertFalse(r.perks().containsKey("speed"));
            assertFalse(r.perks().containsKey("reach"));
        }
    }

    @Test
    void floorNeverRollsBelowIt() throws IOException {
        WeaponRollSettings s = settings();
        Random random = new Random(11);
        for (int i = 0; i < 3_000; i++) assertTrue(s.rank(s.roll(random, "rare", true).rarity()) >= s.rank("rare"));
        for (int i = 0; i < 200; i++) assertEquals("legendary", s.roll(random, "legendary", true).rarity());
    }

    @Test
    void badFilesAreRejected() {
        JsonObject json = JsonParser.parseString("""
                {"rarities": {"common": {"name": "C", "color": "white", "weight": 1, "damage": [0, 0.1], "perks": 0, "element_chance": 0}},
                 "perks": {"lasers": {"range": [0, 1], "names": ["X"]}}}""").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> WeaponRollSettings.fromJson("x", json));
        JsonObject flipped = JsonParser.parseString("""
                {"rarities": {"common": {"name": "C", "color": "white", "weight": 1, "damage": [0.2, 0.1], "perks": 0, "element_chance": 0}}}""")
                .getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> WeaponRollSettings.fromJson("x", flipped));
    }
}
