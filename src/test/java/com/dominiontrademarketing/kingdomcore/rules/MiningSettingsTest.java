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
}
