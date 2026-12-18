package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class ChatterSettingsTest {
    private static ChatterSettings shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/chatter.json");
        return ChatterSettings.fromJson("chatter", JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    @Test
    void shippedFileParsesWithEveryTimeOfDay() throws Exception {
        ChatterSettings s = shipped();
        assertTrue(s.general().size() >= 10);
        for (String t : List.of("morning", "day", "evening", "night")) assertFalse(s.times().getOrDefault(t, List.of()).isEmpty(), t);
        assertFalse(s.rain().isEmpty());
        assertFalse(s.rumors().isEmpty());
        assertTrue(s.professions().containsKey("farmer"));
    }

    @Test
    void everyLineIsShortAndFillsIn() throws Exception {
        ChatterSettings s = shipped();
        List<String> all = new ArrayList<>(s.general());
        s.times().values().forEach(all::addAll);
        all.addAll(s.rain());
        s.professions().values().forEach(all::addAll);
        all.addAll(s.rumors());
        all.addAll(s.done());
        for (String l : all) {
            assertTrue(l.length() <= 64, "too long: " + l);
            String f = ChatterSettings.fill(l, "Naga", "north-east", 412, "Steve");
            assertFalse(f.contains("{") || f.contains("}"), "unfilled: " + f);
        }
    }

    @Test
    void rumoursNameTheBossDirectionAndRoundedDistance() throws Exception {
        ChatterSettings s = shipped();
        Random r = new Random(1);
        int rumours = 0;
        for (int i = 0; i < 400; i++) {
            String line = s.pick(r, "day", false, "farmer", "Naga", "north-east", 412, "Steve", false);
            if (line.contains("Naga")) {
                rumours++;
                assertTrue(line.contains("north-east"), line);
                assertFalse(line.contains("412"), line);
            }
        }
        // rumour_chance 0.3: roughly a third of lines
        assertTrue(rumours > 80 && rumours < 160, "rumours " + rumours);
        // no boss: never a rumour
        for (int i = 0; i < 200; i++) assertFalse(s.pick(r, "day", false, null, null, null, 0, "Steve", false).contains("{boss}"));
    }

    @Test
    void timeAndCompass() {
        assertEquals("morning", ChatterSettings.timeOf(0));
        assertEquals("day", ChatterSettings.timeOf(6000));
        assertEquals("evening", ChatterSettings.timeOf(12000));
        assertEquals("night", ChatterSettings.timeOf(18000));
        assertEquals("morning", ChatterSettings.timeOf(24000 * 5 + 100));
        assertEquals("north", ChatterSettings.compass(0, 0, 0, -100));
        assertEquals("east", ChatterSettings.compass(0, 0, 100, 0));
        assertEquals("south-west", ChatterSettings.compass(0, 0, -100, 100));
        assertEquals("north-east", ChatterSettings.compass(0, 0, 70, -70));
    }

    @Test
    void distanceRoundsToFiftyAndNeverZero() {
        assertEquals("about 400", ChatterSettings.fill("about {dist}", null, null, 412, "x"));
        assertEquals("about 50", ChatterSettings.fill("about {dist}", null, null, 3, "x"));
    }
}
