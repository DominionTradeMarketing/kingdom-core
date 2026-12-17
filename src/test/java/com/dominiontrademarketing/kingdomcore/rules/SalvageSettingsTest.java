package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class SalvageSettingsTest {
    @Test
    void shippedFileParses() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/salvage.json");
        JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        SalvageSettings s = SalvageSettings.fromJson("salvage", json);
        assertEquals(8, s.price("common"));
        assertEquals(200, s.price("legendary"));
        assertEquals(4, s.price(""));
        assertEquals(4, s.price(null));
        assertEquals("epic", s.confirmFrom());
        assertEquals("common", s.bulkUpTo());
    }

    @Test
    void higherRarityPaysMore() {
        SalvageSettings s = SalvageSettings.DEFAULTS;
        String[] order = {"common", "uncommon", "rare", "epic", "legendary"};
        for (int i = 1; i < order.length; i++) {
            if (s.price(order[i]) <= s.price(order[i - 1])) throw new AssertionError(order[i] + " pays no more than " + order[i - 1]);
        }
    }

    @Test
    void missingFieldsKeepDefaults() {
        JsonObject json = JsonParser.parseString("{\"coins\": {\"rare\": 50}}").getAsJsonObject();
        SalvageSettings s = SalvageSettings.fromJson("salvage", json);
        assertEquals(50, s.price("rare"));
        assertEquals(8, s.price("common"));
        assertEquals("epic", s.confirmFrom());
        assertEquals(4, s.price("unknown"));
    }
}
