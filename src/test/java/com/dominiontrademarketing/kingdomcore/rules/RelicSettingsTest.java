package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Relic;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.TrialType;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class RelicSettingsTest {
    private static RelicSettings real() throws Exception {
        try (var in = RelicSettingsTest.class.getResourceAsStream("/data/kingdom_core/kingdom_settings/relics.json")) {
            assertNotNull(in, "relics.json is in the jar");
            return RelicSettings.fromJson(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        }
    }

    private static JsonObject json(String relics) {
        return JsonParser.parseString("{\"relics\": [" + relics + "]}").getAsJsonObject();
    }

    private static String relic(String id, String extra) {
        return "{\"id\": \"" + id + "\", \"name\": \"N\", \"boss\": \"naga\", \"boss_name\": \"the Naga\", \"site\": \"a place\", \"ring\": [100, 200],"
                + " \"biomes\": [], \"legend\": \"l\", \"power\": \"p\", \"how\": \"h\", \"trial\": {\"type\": \"worthy\"}" + extra + "}";
    }

    @Test
    void theShippedFileHasSevenRelicsInBossOrder() throws Exception {
        RelicSettings s = real();
        assertEquals(7, s.relics().size());
        assertEquals("[golden_fleece, excalibur, holy_grail, mjolnir, pandoras_box, philosophers_stone, gjallarhorn]", s.relics().keySet().toString());
        assertEquals(14, s.awayDays());
        assertEquals(14L * 24 * 60 * 60 * 1000, s.awayMillis());
        for (Relic r : s.relics().values()) {
            assertFalse(r.boss().isEmpty(), r.id() + " opens after a boss");
            assertTrue(r.ringMax() > r.ringMin(), r.id() + " ring");
            assertEquals("kingdom_core:" + r.id(), r.item());
        }
        assertEquals(TrialType.WORTHY, s.relic("excalibur").trial().type());
        assertEquals(TrialType.OFFERING, s.relic("philosophers_stone").trial().type());
        assertTrue(s.relic("holy_grail").trial().choice(), "the Grail asks you to choose a cup");
        assertTrue(s.relic("mjolnir").trial().storm());
        assertTrue(s.relic("pandoras_box").underground());
    }

    @Test
    void relicsRestFurtherOutAsTheirBossesGetHarder() throws Exception {
        int last = 0;
        for (Relic r : real().relics().values()) {
            assertTrue(r.ringMin() > last, r.id() + " starts further out than the one before");
            last = r.ringMin();
        }
    }

    @Test
    void lockSaysWhatIsMissing() throws Exception {
        Relic excalibur = real().relic("excalibur");
        String lich = excalibur.bossName();
        assertEquals("Beat " + lich + " and reach level 15 first", excalibur.lock(1, Set.of()));
        assertEquals("Beat " + lich + " first", excalibur.lock(20, Set.of("naga")));
        assertEquals("Reach level 15 first", excalibur.lock(14, Set.of("lich")));
        assertNull(excalibur.lock(15, Set.of("lich")));
        assertNull(real().relic("golden_fleece").lock(1, Set.of("naga")), "no level asked where none is set");
    }

    @Test
    void cluesComeByChanceWithAPityCount() throws Exception {
        RelicSettings s = real();
        assertTrue(s.clueDrops(0.0, 0));
        assertTrue(s.clueDrops(s.clueChance() - 0.001, 0));
        assertFalse(s.clueDrops(s.clueChance(), 0));
        assertFalse(s.clueDrops(0.99, s.cluePity() - 2));
        assertTrue(s.clueDrops(0.99, s.cluePity() - 1), "the pity cache always pays");
    }

    @Test
    void nextClueFollowsTheBossesYouBeat() throws Exception {
        RelicSettings s = real();
        Set<String> all = s.relics().keySet();
        assertNull(s.nextClue(60, Set.of(), Map.of(), all), "no boss, no hunt");
        assertEquals("golden_fleece", s.nextClue(1, Set.of("naga"), Map.of(), all).id());
        assertEquals("golden_fleece", s.nextClue(1, Set.of("naga", "lich"), Map.of("golden_fleece", 2), all).id(), "finish one hunt first");
        assertEquals("excalibur", s.nextClue(1, Set.of("naga", "lich"), Map.of("golden_fleece", 3), all).id(),
                "clues for Excalibur come before you reach its level, so you know what to aim for");
        assertNull(s.nextClue(1, Set.of("naga"), Map.of("golden_fleece", 3), all));
        assertEquals("excalibur", s.nextClue(1, Set.of("naga", "lich"), Map.of(), Set.of("excalibur")).id(), "a held relic gives no clues");
        assertNull(s.nextClue(1, Set.of("naga"), Map.of(), Set.of("excalibur")));
    }

    @Test
    void compassNamesEightWays() {
        assertEquals("north", RelicSettings.compass(0, -100));
        assertEquals("south", RelicSettings.compass(0, 100));
        assertEquals("east", RelicSettings.compass(100, 0));
        assertEquals("west", RelicSettings.compass(-100, 0));
        assertEquals("north-east", RelicSettings.compass(100, -100));
        assertEquals("south-west", RelicSettings.compass(-100, 100));
        assertEquals("north", RelicSettings.compass(10, -100));
        assertEquals("right here", RelicSettings.compass(0, 0));
    }

    @Test
    void roughDistancesStayRough() {
        assertEquals("about 1,200 blocks", RelicSettings.roughly(1234));
        assertEquals("about 100 blocks", RelicSettings.roughly(20));
        assertEquals("about 2,500 blocks", RelicSettings.roughly(2450));
    }

    @Test
    void numbersFallBack() throws Exception {
        Relic fleece = real().relic("golden_fleece");
        assertEquals(0.10, fleece.num("coin_share", 0), 1e-9);
        assertEquals(7, fleece.num("not_there", 7), 1e-9);
    }

    @Test
    void badFilesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(json("")), "no relics");
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(json(relic("a", "") + "," + relic("a", ""))), "listed twice");
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(json(relic("Bad Id", ""))));
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(json(relic("a", "").replace("[100, 200]", "[300, 200]"))), "ring backwards");
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(json(relic("a", "").replace("\"worthy\"", "\"waves\""))), "waves trial with no waves");
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(json(relic("a", "").replace("\"worthy\"", "\"offering\""))), "offering trial with no items");
        assertThrows(IllegalArgumentException.class,
                () -> RelicSettings.fromJson(json(relic("a", "").replace("{\"type\": \"worthy\"}", "{\"type\": \"waves\", \"waves\": [[{\"id\": \"x:y\", \"count\": 9}]]}"))),
                "too many of one guardian");
        JsonObject away = json(relic("a", ""));
        away.addProperty("away_days", 0);
        assertThrows(IllegalArgumentException.class, () -> RelicSettings.fromJson(away));
        assertEquals(1, RelicSettings.fromJson(json(relic("a", ""))).relics().size());
    }
}
