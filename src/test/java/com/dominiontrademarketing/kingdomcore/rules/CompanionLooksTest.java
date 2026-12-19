package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

/** Companion names and looks (the Companions tab). */
class CompanionLooksTest {
    private static final Path DATA = Path.of("src/main/resources/data/kingdom_core/kingdom_companions");
    private static final Path ASSETS = Path.of("src/main/resources/assets/kingdom_core");

    private static CompanionDefinition def(String json) {
        return CompanionDefinition.fromJson("test", JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void namesAreCleaned() {
        assertEquals("Biscuit", CompanionDefinition.cleanName("  Biscuit  "));
        assertEquals("Sir Barks-a-Lot", CompanionDefinition.cleanName("Sir   Barks-a-Lot"));
        assertEquals("O'Malley", CompanionDefinition.cleanName("O'Malley"));
        assertEquals("cRed", CompanionDefinition.cleanName("\u00a7cRed"), "no colour codes on a name tag");
        assertEquals("Bob", CompanionDefinition.cleanName("<Bob>!!"));
        assertEquals("", CompanionDefinition.cleanName("   "));
        assertEquals("", CompanionDefinition.cleanName("12345"), "a name needs a letter");
        assertEquals("", CompanionDefinition.cleanName("!!!"));
        String longName = CompanionDefinition.cleanName("Bartholomew the Magnificent");
        assertTrue(longName.length() <= CompanionDefinition.NAME_MAX, longName);
        assertEquals(longName, longName.trim());
        assertEquals("Bartholomew the", longName);
    }

    @Test
    void theStartingLookComesFirst() {
        CompanionDefinition person = def("{\"skin\":\"a:b.png\",\"look_name\":\"Traveler\",\"looks\":{\"robe\":{\"name\":\"Robe\",\"texture\":\"a:c.png\"}}}");
        assertEquals(List.of("classic", "robe"), List.copyOf(person.looks().keySet()));
        assertEquals("a:b.png", person.look("").texture());
        assertEquals("Traveler", person.look(null).name());
        assertEquals("a:c.png", person.look("robe").texture());
        assertEquals("a:b.png", person.look("gone").texture(), "a look that no longer exists falls back to the first");

        CompanionDefinition animal = def("{\"kind\":\"animal\",\"model\":\"m\",\"looks\":{\"snow\":{\"name\":\"Snow\",\"texture\":\"a:s.png\"}}}");
        assertEquals("", animal.look("classic").texture(), "an animal's first look is its model's own texture");
        assertEquals("Classic", animal.look("classic").name());
        assertEquals("a:s.png", animal.look("snow").texture());

        assertEquals(1, def("{}").looks().size(), "no looks block: still one look");
    }

    /** Every companion in the game offers a choice, and every look's texture is in the jar. */
    @Test
    void everyCompanionHasLooksWithTextures() throws IOException {
        try (Stream<Path> files = Files.list(DATA)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String id = file.getFileName().toString().replace(".json", "");
                CompanionDefinition d = CompanionDefinition.fromJson(id, JsonParser.parseString(Files.readString(file)).getAsJsonObject());
                assertTrue(d.looks().size() >= 4, id + " has only " + d.looks().size() + " looks");
                assertNotEquals("Classic", d.look("classic").name(), id + " needs a look_name for its first look");
                for (CompanionDefinition.Look look : d.looks().values()) {
                    assertTrue(look.name().length() <= 16, id + " look name too long: " + look.name());
                    String tex = look.texture();
                    if (!tex.startsWith("kingdom_core:")) continue;
                    assertTrue(Files.exists(ASSETS.resolve(tex.substring("kingdom_core:".length()))), id + " look " + look.id() + " texture missing: " + tex);
                }
            }
        }
    }
}
