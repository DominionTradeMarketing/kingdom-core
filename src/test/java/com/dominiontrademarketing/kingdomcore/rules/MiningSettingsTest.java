package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class MiningSettingsTest {
    private static MiningSettings shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/mining.json");
        return MiningSettings.fromJson("mining", JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    @Test
    void shippedFileParses() throws Exception {
        MiningSettings s = shipped();
        assertEquals(6, s.basePrice("kingdom_core:rough_ruby"));
        assertEquals(260, s.basePrice("kingdom_core:royal_moonstone"));
        assertEquals(4, s.basePrice("kingdom_core:raw_silver"));
        assertEquals(0, s.basePrice("minecraft:dirt"));
        assertEquals(3, s.cutCount());
        assertEquals(2, s.wantedCount());
        assertEquals(50, s.wantedBonus());
        assertTrue(s.sellAll().contains("kingdom_core:rough_onyx"));
        assertTrue(!s.sellAll().contains("kingdom_core:silver_ingot"), "ingots sell one row at a time");
    }

    @Test
    void cuttingUpAlwaysPays() throws Exception {
        for (MiningSettings s : List.of(MiningSettings.DEFAULTS, shipped())) {
            for (String gem : MiningSettings.GEMS) {
                for (String q : MiningSettings.QUALITIES) {
                    String next = MiningSettings.nextQuality(q);
                    if (next == null) continue;
                    int three = s.cutCount() * s.basePrice(MiningSettings.gemId(gem, q));
                    int one = s.basePrice(MiningSettings.gemId(gem, next));
                    assertTrue(one > three, q + " " + gem + ": " + s.cutCount() + " sell for " + three + ", one " + next + " for " + one);
                }
            }
        }
    }

    @Test
    void gemIdsRoundTrip() {
        assertArrayEquals(new String[] {"ruby", "polished"}, MiningSettings.parseGem("kingdom_core:polished_ruby"));
        assertArrayEquals(new String[] {"moonstone", "royal"}, MiningSettings.parseGem(MiningSettings.gemId("moonstone", "royal")));
        assertNull(MiningSettings.parseGem("kingdom_core:polished_dirt"));
        assertNull(MiningSettings.parseGem("minecraft:rough_ruby"));
        assertNull(MiningSettings.parseGem(null));
        assertEquals("polished", MiningSettings.nextQuality("rough"));
        assertNull(MiningSettings.nextQuality("royal"));
        assertNull(MiningSettings.nextQuality("shiny"));
    }

    @Test
    void wantedListIsStableDistinctAndPaysTheBonus() throws Exception {
        MiningSettings s = shipped();
        HashSet<String> seen = new HashSet<>();
        for (long day = 20_000; day < 20_060; day++) {
            List<String> w = s.wanted(day);
            assertEquals(w, s.wanted(day), "same list for everyone on a day");
            assertEquals(2, w.size());
            assertEquals(2, new HashSet<>(w).size(), "no repeats");
            for (String id : w) {
                assertTrue(s.wantedPool().contains(id));
                assertEquals(s.basePrice(id) * 150 / 100, s.price(id, day));
            }
            seen.addAll(w);
        }
        assertTrue(seen.size() >= 6, "the list changes from day to day: " + seen);
        for (String id : s.buys()) {
            if (!s.wanted(20_000).contains(id)) assertEquals(s.basePrice(id), s.price(id, 20_000));
        }
    }

    @Test
    void buysListsGemsFirstAndEveryPricedItem() throws Exception {
        MiningSettings s = shipped();
        List<String> b = s.buys();
        assertEquals("kingdom_core:rough_ruby", b.get(0));
        assertEquals(24 + s.prices().size(), b.size());
    }

    @Test
    void badValuesAreClamped() {
        JsonObject json = JsonParser.parseString("{\"cut_count\": 0, \"wanted_count\": 99, \"gem_prices\": {\"rough\": -5, \"shiny\": 9},"
                + " \"wanted_pool\": [\"a\", \"a\", \"b\"]}").getAsJsonObject();
        MiningSettings s = MiningSettings.fromJson("mining", json);
        assertEquals(2, s.cutCount());
        assertEquals(2, s.wantedCount(), "no more wanted items than the pool has");
        assertEquals(0, s.basePrice("kingdom_core:rough_ruby"));
        assertEquals(List.of("a", "b"), s.wantedPool());
        assertEquals(MiningSettings.DEFAULTS.sellAll(), s.sellAll());
    }

    @Test
    void shippedPerksMatchTheDefaults() throws Exception {
        MiningSettings.Perks shipped = shipped().perks();
        assertEquals(MiningSettings.DEFAULT_PERKS, shipped, "mining.json perks and DEFAULT_PERKS should agree");
    }

    @Test
    void ranksClimbAndOnlyGetBetter() throws Exception {
        for (MiningSettings.Perks p : List.of(MiningSettings.DEFAULT_PERKS, shipped().perks())) {
            assertEquals(0, p.ranks().get(0).ores(), "the first rank needs no ores");
            for (int i = 1; i < p.ranks().size(); i++) {
                MiningSettings.Rank a = p.ranks().get(i - 1);
                MiningSettings.Rank b = p.ranks().get(i);
                assertTrue(b.ores() > a.ores(), b.id() + " needs more ores");
                assertTrue(b.coins() > 0, b.id() + " pays coins");
                assertTrue(b.senseRadius() >= a.senseRadius() && b.geodeOneIn() <= a.geodeOneIn(), b.id() + " never gets worse");
                assertTrue(!a.frenzy() || b.frenzy(), b.id() + " keeps Frenzy");
                assertTrue(!a.autoSmelt() || b.autoSmelt(), b.id() + " keeps auto-smelt");
            }
            assertEquals(0, p.rankIndex(0));
            assertEquals(0, p.rankIndex(p.ranks().get(1).ores() - 1));
            assertEquals(1, p.rankIndex(p.ranks().get(1).ores()));
            assertEquals(p.ranks().size() - 1, p.rankIndex(Long.MAX_VALUE));
            assertNull(p.next(Long.MAX_VALUE));
            assertEquals(p.ranks().get(1), p.next(0));
        }
    }

    @Test
    void geodePickFollowsWeights() {
        MiningSettings.Perks p = MiningSettings.DEFAULT_PERKS;
        int total = p.totalWeight();
        java.util.Map<String, Integer> seen = new java.util.HashMap<>();
        for (int roll = 0; roll < total; roll++) seen.merge(p.pick(roll).item(), 1, Integer::sum);
        for (MiningSettings.GeodeLoot g : p.geode()) {
            assertEquals(g.weight(), seen.get(g.item()), g.item());
            assertTrue(g.min() >= 1 && g.max() >= g.min(), g.item());
        }
        assertEquals(p.pick(0), p.pick(total), "rolls wrap around");
        assertEquals(p.pick(total - 1), p.pick(-1), "negative rolls wrap around");
    }

    @Test
    void richOreIsAboutOneInTwenty() {
        int rich = 0;
        int n = 0;
        for (int x = 0; x < 40; x++) for (int y = -64; y < 0; y++) for (int z = 0; z < 40; z++) {
            n++;
            if (MiningSettings.rich(x, y, z)) rich++;
        }
        double share = (double) rich / n;
        double want = 1.0 / MiningSettings.RICH_ONE_IN;
        assertTrue(Math.abs(share - want) < want * 0.15, "rich share " + share);
        assertEquals(MiningSettings.rich(12, -30, 7), MiningSettings.rich(12, -30, 7), "same block, same answer");
    }

    @Test
    void socketsGrowWithQualityAndShippedMatchesDefaults() throws Exception {
        MiningSettings.Sockets shipped = shipped().sockets();
        assertEquals(MiningSettings.DEFAULT_SOCKETS, shipped, "mining.json sockets and DEFAULT_SOCKETS should agree");
        for (String gem : MiningSettings.GEMS) {
            for (boolean weapon : new boolean[] {true, false}) {
                double last = 0;
                for (String q : MiningSettings.QUALITIES) {
                    double v = shipped.value(MiningSettings.gemId(gem, q), weapon);
                    assertTrue(v > last, gem + " " + q + " should beat the quality below");
                    last = v;
                }
            }
        }
        assertEquals(0.0, shipped.value("minecraft:dirt", true));
        assertTrue(shipped.bigWeaponSlots() >= shipped.weaponSlots());
    }
}
