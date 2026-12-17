package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class TitleSettingsTest {
    private static TitleSettings shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/titles.json");
        return TitleSettings.fromJson("titles", JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    @Test
    void shippedFileParses() throws Exception {
        TitleSettings s = shipped();
        assertEquals(5, s.collections().size());
        assertTrue(s.titles().size() >= 15);
        assertNotNull(s.title("naga_slayer"));
    }

    @Test
    void idsAreUniqueAndCollectionTitlesPointAtRealTiers() throws Exception {
        TitleSettings s = shipped();
        Set<String> ids = new HashSet<>();
        for (TitleSettings.Title t : s.titles()) {
            assertTrue(ids.add(t.id()), "duplicate title " + t.id());
            assertFalse(t.name().isBlank());
            assertFalse(t.desc().isBlank(), t.id() + " has no description");
            if (t.type() == TitleSettings.Type.COLLECTION) {
                TitleSettings.Collection c = s.collection(t.target());
                assertNotNull(c, t.id());
                assertTrue(t.count() <= c.tiers().length, t.id());
            }
        }
    }

    @Test
    void tiersClimbAndPay() throws Exception {
        for (TitleSettings.Collection c : shipped().collections()) {
            for (int i = 1; i < c.tiers().length; i++) assertTrue(c.tiers()[i] > c.tiers()[i - 1], c.id() + " tiers");
            for (int coin : c.coins()) assertTrue(coin > 0, c.id() + " coins");
        }
    }

    @Test
    void tierAndNext() throws Exception {
        TitleSettings.Collection bones = shipped().collection("bones");
        assertEquals(0, bones.tier(0));
        assertEquals(32, bones.next(0));
        assertEquals(1, bones.tier(32));
        assertEquals(128, bones.next(32));
        assertEquals(3, bones.tier(5000));
        assertEquals(-1, bones.next(5000));
    }
}
