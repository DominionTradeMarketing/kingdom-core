package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Monster raids and theme chronicles. */
class RaidsTest {
    private static final Path DATA = Path.of("src/main/resources/data/kingdom_core");

    private static JsonObject read(Path p) throws IOException {
        try (Reader r = new InputStreamReader(Files.newInputStream(p), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r).getAsJsonObject();
        }
    }

    private static RaidSettings raids() throws IOException {
        return RaidSettings.fromJson("raids", read(DATA.resolve("kingdom_settings/raids.json")));
    }

    private static Set<String> ids(String folder) throws IOException {
        try (Stream<Path> files = Files.list(DATA.resolve(folder))) {
            return files.map(p -> p.getFileName().toString().replace(".json", "")).collect(Collectors.toSet());
        }
    }

    @Test
    void everyThemeHasRaidersAndAChronicle() throws IOException {
        RaidSettings s = raids();
        Set<String> themes = ids("kingdom_themes");
        Set<String> chronicles = ids("kingdom_chronicles");
        Set<String> modules = ids("kingdom_modules");
        assertFalse(themes.isEmpty());
        for (String t : themes) {
            assertNotNull(s.raiders().get(t), "raiders for " + t);
            assertFalse(s.raiders().get(t).wave().isEmpty(), "wave for " + t);
            assertTrue(chronicles.contains(t), "chronicle for " + t);
            Chronicle c = Chronicle.fromJson(t, read(DATA.resolve("kingdom_chronicles/" + t + ".json")));
            assertTrue(c.steps().size() >= 3, t + " chronicle steps");
            for (Chronicle.Step step : c.steps()) {
                if (step.type() == Chronicle.Type.BUILD) assertTrue(modules.contains(step.target()), t + " builds " + step.target());
                if (step.type() == Chronicle.Type.STOCK) assertTrue(step.target().contains(":"), t + " stock " + step.target());
            }
        }
        for (RaidSettings.Raiders r : s.raiders().values()) {
            for (String mob : r.wave().keySet()) assertFalse(mob.equals("minecraft:creeper") || mob.equals("minecraft:ravager"), "raiders must not break blocks: " + mob);
        }
    }

    @Test
    void raidsGrowWithTier() throws IOException {
        RaidSettings s = raids();
        assertEquals(2, s.count(2, 1));
        assertEquals(3, s.count(2, 2));
        assertEquals(4, s.count(2, 3));
        assertTrue(s.waves(5) >= s.waves(1));
        assertTrue(s.winCoins(5) > s.winCoins(1));
        assertEquals(s.winCoins(5), s.winCoins(99));
    }

    @Test
    void raidsComeAboutTwiceAWeekButNotLikeClockwork() throws IOException {
        RaidSettings s = raids();
        long week = 7 * 86_400_000L;
        assertEquals(week / 2, s.averageGapMillis());
        assertEquals(week / 4, s.nextRaidAt(0, 0));
        assertEquals(week * 3 / 4, s.nextRaidAt(0, 1));
    }

    @Test
    void aLostRaidTakesAShareOfTheStock() throws IOException {
        RaidSettings s = raids();
        Map<String, Integer> stock = new LinkedHashMap<>();
        stock.put("minecraft:wheat", 100);
        stock.put("minecraft:stone", 5);
        Map<String, Integer> lost = s.losses(stock);
        assertEquals(10, lost.get("minecraft:wheat"));
        assertNull(lost.get("minecraft:stone"));
    }

    @Test
    void chronicleStepsAreMetInOrder() throws IOException {
        Chronicle c = Chronicle.fromJson("stone", read(DATA.resolve("kingdom_chronicles/stone.json")));
        Chronicle.Step first = c.current(0);
        assertEquals(Chronicle.Type.BUILD, first.type());
        assertFalse(Chronicle.met(first, 0, 0, 0));
        assertTrue(Chronicle.met(first, 1, 0, 0));
        Chronicle.Step stock = c.current(1);
        assertFalse(Chronicle.met(stock, 0, stock.count() - 1, 0));
        assertTrue(Chronicle.met(stock, 0, stock.count(), 0));
        assertNull(c.current(c.steps().size()));
        assertTrue(c.steps().get(c.steps().size() - 1).coins() > first.coins());
    }
}
