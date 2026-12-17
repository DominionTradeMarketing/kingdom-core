package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class ContractSettingsTest {
    private static final String JSON = """
            {"time_zone": "America/New_York", "per_day": 3, "chest_coins": 60,
             "contracts": [
               {"id": "a", "text": "Slay {n} monsters", "type": "kill", "target": "monster", "count": [15, 25], "coins": 25},
               {"id": "b", "text": "Mine {n} ores", "type": "mine", "target": "#c:ores", "count": [16, 24], "coins": 25},
               {"id": "c", "text": "Chop {n} logs", "type": "mine", "target": "#minecraft:logs", "count": [32, 48], "coins": 20},
               {"id": "d", "text": "Finish a bounty", "type": "bounty", "coins": 30},
               {"id": "e", "text": "Defeat {n} far enemies", "type": "kill_far", "target": "2", "count": [8, 12], "coins": 40}
             ]}""";

    private static ContractSettings settings() {
        return ContractSettings.fromJson("contracts", JsonParser.parseString(JSON).getAsJsonObject());
    }

    @Test
    void sameDaySamePick() {
        ContractSettings s = settings();
        assertEquals(s.pick(20_000), s.pick(20_000));
    }

    @Test
    void threeDifferentContractsInRange() {
        ContractSettings s = settings();
        for (long day = 20_000; day < 20_200; day++) {
            List<ContractSettings.Daily> d = s.pick(day);
            assertEquals(3, d.size());
            Set<String> ids = new HashSet<>();
            for (ContractSettings.Daily c : d) {
                assertTrue(ids.add(c.template().id()), "repeated contract on day " + day);
                assertTrue(c.count() >= c.template().min() && c.count() <= c.template().max());
                assertTrue(!c.text().contains("{n}"));
            }
        }
    }

    @Test
    void daysDiffer() {
        ContractSettings s = settings();
        int same = 0;
        for (long day = 20_000; day < 20_100; day++) if (s.pick(day).equals(s.pick(day + 1))) same++;
        assertTrue(same < 10, "too many repeated days: " + same);
    }

    @Test
    void resetsAtLocalMidnight() {
        ContractSettings s = settings();
        ZoneId ny = ZoneId.of("America/New_York");
        long lateEvening = ZonedDateTime.of(2026, 12, 17, 23, 30, 0, 0, ny).toInstant().toEpochMilli();
        long afterMidnight = ZonedDateTime.of(2026, 12, 18, 0, 10, 0, 0, ny).toInstant().toEpochMilli();
        assertEquals(30, s.minutesToReset(lateEvening));
        assertNotEquals(s.day(lateEvening), s.day(afterMidnight));
        assertEquals(s.day(lateEvening) + 1, s.day(afterMidnight));
    }

    @Test
    void badZoneFallsBack() {
        ContractSettings s = ContractSettings.fromJson("contracts", JsonParser.parseString("{\"time_zone\": \"Mars/Base\"}").getAsJsonObject());
        assertEquals("America/New_York", s.zone());
        assertEquals(3, s.pick(1).size());
    }
}
