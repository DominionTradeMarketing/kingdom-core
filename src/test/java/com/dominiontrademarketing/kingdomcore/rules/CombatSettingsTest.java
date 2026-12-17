package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class CombatSettingsTest {
    private static CombatSettings shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/combat.json");
        JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        return CombatSettings.fromJson("combat", json);
    }

    @Test
    void shippedFileMatchesDefaults() throws Exception {
        assertEquals(CombatSettings.DEFAULTS, shipped());
    }

    @Test
    void bossesHaveABiggerShareButSmallerBar() {
        CombatSettings s = CombatSettings.DEFAULTS;
        assertFalse(s.isBoss(20));
        assertTrue(s.isBoss(300));
        assertEquals(8.0, s.staggerBar(20), 1e-9);
        assertEquals(45.0, s.staggerBar(300), 1e-9);
        assertEquals(6.0, s.staggerBar(4), 1e-9, "tiny mobs still need a few hits");
        assertTrue(s.immuneTicks(300) > s.immuneTicks(20));
    }

    @Test
    void heavyHitsFillTheBarFaster() {
        CombatSettings s = CombatSettings.DEFAULTS;
        assertTrue(s.staggerFill("heavy", 6, false) > s.staggerFill("light", 6, false));
        assertEquals(s.staggerFill("blade", 6, false) * 2.5, s.staggerFill("blade", 6, true), 1e-9);
        assertEquals(6.0, s.staggerFill("unknown", 6, false), 1e-9);
        assertEquals(0.0, s.staggerFill("blade", -3, false), 1e-9);
    }

    @Test
    void barHoldsThenDrains() {
        CombatSettings s = CombatSettings.DEFAULTS;
        assertEquals(5.0, s.decayed(5, 8, 40), 1e-9);
        assertEquals(5.0, s.decayed(5, 8, 60), 1e-9);
        assertEquals(3.0, s.decayed(5, 8, 80), 1e-9);
        assertEquals(0.0, s.decayed(5, 8, 400), 1e-9);
    }

    @Test
    void skillListsAndHeavyBonus() {
        CombatSettings s = CombatSettings.DEFAULTS;
        assertTrue(s.heavySkill("ground_slam"));
        assertFalse(s.heavySkill(null));
        assertTrue(s.burstSkill("meteor"));
        assertTrue(s.exposeSkill("backstab"));
        assertEquals(0.0, s.heavyBonus("fists"), 1e-9);
        assertTrue(s.heavyBonus("blade") > 0);
    }

    @Test
    void missingFieldsKeepDefaultsAndBadNumbersAreClamped() {
        JsonObject json = JsonParser.parseString("{\"dodge\": {\"cooldown_ticks\": -5}, \"stagger\": {\"weight\": {\"heavy\": 3}}, \"damage_numbers\": false}")
                .getAsJsonObject();
        CombatSettings s = CombatSettings.fromJson("combat", json);
        assertEquals(0, s.dodge().cooldownTicks());
        assertEquals(10, s.dodge().safeTicks());
        assertEquals(3.0, s.stagger().weight().get("heavy"), 1e-9);
        assertEquals(1.2, s.stagger().weight().get("blade"), 1e-9);
        assertFalse(s.damageNumbers());
    }
}
