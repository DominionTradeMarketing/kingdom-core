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

    /** A reforge never changes rarity, never hands back the same weapon twice, and offers something better when it can. */
    @Test
    void reforgeOffersKeepRarityAndAreWorthALook() throws IOException {
        WeaponRollSettings s = settings();
        Random random = new Random(5);
        int better = 0;
        int total = 0;
        for (int i = 0; i < 2_000; i++) {
            boolean melee = i % 2 == 0;
            Roll current = s.roll(random, null, melee);
            java.util.List<Roll> offers = s.offers(current, random, melee);
            assertEquals(s.reforge().offers(), offers.size());
            for (Roll o : offers) {
                assertEquals(current.rarity(), o.rarity(), "a reforge changed the rarity");
                assertEquals(current.title(), o.title(), "a reforge changed a legendary's title");
                assertFalse(o.prefix().isEmpty());
                if (!melee) assertFalse(o.perks().containsKey("speed") || o.perks().containsKey("reach"));
                total++;
                if (!WeaponRollSettings.noBetter(current, o)) better++;
            }
            if (!current.rarity().equals("common")) {
                assertFalse(offers.get(0).perks().equals(offers.get(1).perks()) && offers.get(0).element().equals(offers.get(1).element())
                        && offers.get(0).damage() == offers.get(1).damage(), "both offers are the same weapon");
            }
        }
        assertTrue(better > total * 0.95, "only " + better + " of " + total + " offers beat the weapon in anything");
    }

    @Test
    void noBetterMeansNothingToGain() {
        Roll mine = new Roll("rare", 0.10, Map.of("crit", 0.10), "fire", 0.20, "Searing", "");
        assertTrue(WeaponRollSettings.noBetter(mine, new Roll("rare", 0.08, Map.of("crit", 0.07), "fire", 0.15, "Searing", "")));
        assertTrue(WeaponRollSettings.noBetter(mine, new Roll("rare", 0.10, Map.of(), "", 0, "Trusty", "")));
        assertFalse(WeaponRollSettings.noBetter(mine, new Roll("rare", 0.11, Map.of(), "", 0, "Brutal", "")));
        assertFalse(WeaponRollSettings.noBetter(mine, new Roll("rare", 0.06, Map.of("leech", 0.03), "", 0, "Hungry", "")));
        assertFalse(WeaponRollSettings.noBetter(mine, new Roll("rare", 0.06, Map.of(), "frost", 0.15, "Wintry", "")));
    }

    /** Raising rarity is a sure upgrade: nothing the weapon had gets worse, and it lands inside the new rarity. */
    @Test
    void raisingRarityKeepsEverythingAndAddsTheNewRaritysExtras() throws IOException {
        WeaponRollSettings s = settings();
        Random random = new Random(9);
        for (int i = 0; i < 3_000; i++) {
            boolean melee = i % 2 == 0;
            Roll current = s.roll(random, null, melee);
            long seed = random.nextLong();
            Roll up = s.raise(current, new Random(seed), melee);
            if (current.rarity().equals("legendary")) {
                assertNull(up, "nothing is above legendary");
                continue;
            }
            assertEquals(s.nextRarity(current.rarity()), up.rarity());
            assertEquals(up, s.raise(current, new Random(seed), melee), "the preview and the result differ");
            WeaponRollSettings.Rarity to = s.rarity(up.rarity());
            assertTrue(up.damage() >= current.damage(), "damage went down");
            assertTrue(up.damage() >= to.damage()[0] - 1e-9 && up.damage() <= to.damage()[1] + 1e-9, "damage outside " + up.rarity());
            current.perks().forEach((id, v) -> assertEquals(v, up.perks().get(id), "lost or changed perk " + id));
            assertEquals(Math.min(to.perks(), melee ? 4 : 2), up.perks().size(), "perk count after raising to " + up.rarity());
            if (!melee) assertFalse(up.perks().containsKey("speed") || up.perks().containsKey("reach"));
            if (!current.element().isEmpty()) {
                assertEquals(current.element(), up.element());
                assertEquals(current.elementChance(), up.elementChance());
            }
            assertFalse(up.prefix().isEmpty());
            assertEquals(up.rarity().equals("legendary"), !up.title().isEmpty());
            if (up.rarity().equals("legendary")) assertFalse(up.element().isEmpty(), "legendaries always have an element");
        }
    }

    /** Draft prices: dearer for rarer weapons, every step above common can be bought, and levels never go down. */
    @Test
    void reforgePricesLoadAndClimb() throws IOException {
        WeaponRollSettings s = settings();
        WeaponRollSettings.Reforge f = s.reforge();
        assertEquals(2, f.offers());
        int last = 0;
        int lastCoins = 0;
        int lastLevel = 0;
        for (String id : s.rarityOrder()) {
            assertTrue(f.cost(id) > last, "reforge cost for " + id);
            last = f.cost(id);
            if (id.equals("common")) {
                assertFalse(f.raise().containsKey(id));
                continue;
            }
            WeaponRollSettings.Raise r = f.raise().get(id);
            assertNotNull(r, "no price to raise a weapon to " + id);
            assertTrue(r.coins() > lastCoins && r.level() >= lastLevel, "raise to " + id);
            assertTrue(r.coins() > f.cost(id), "raising to " + id + " should cost more than a reforge");
            lastCoins = r.coins();
            lastLevel = r.level();
        }
        JsonObject bad = JsonParser.parseString("""
                {"rarities": {"common": {"name": "C", "color": "white", "weight": 1, "damage": [0, 0.1], "perks": 0, "element_chance": 0}},
                 "reforge": {"raise": {"common": {"coins": 5}}}}""").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> WeaponRollSettings.fromJson("x", bad));
    }
}
