package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition.BonusType;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition.WeaponType;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class GearTest {
    private static final Path DIR = Path.of("src/main/resources/data/kingdom_core/kingdom_gear");

    private static JsonObject json(String id) throws IOException {
        return JsonParser.parseString(Files.readString(DIR.resolve(id + ".json"))).getAsJsonObject();
    }

    @Test
    void everyGearFileLoadsAndEachClassHasOneSetPerTier() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(DIR)) {
            files = s.toList();
        }
        Set<String> seen = new HashSet<>();
        Set<String> weapons = new HashSet<>();
        for (Path p : files) {
            String id = p.getFileName().toString().replace(".json", "");
            GearDefinition g = GearDefinition.fromJson(id, json(id));
            assertTrue(seen.add(g.classId() + g.tier()), "two sets for " + g.classId() + " tier " + g.tier());
            assertTrue(weapons.add(g.weapon().id()), "weapon id used twice: " + g.weapon().id());
        }
        for (String c : List.of("warrior", "assassin", "archer", "bastion", "mage")) assertTrue(seen.contains(c + "1"), c);
    }

    @Test
    void readsStats() throws IOException {
        GearDefinition g = GearDefinition.fromJson("levy", json("levy"));
        assertEquals("warrior", g.classId());
        assertEquals(WeaponType.LONGSWORD, g.weapon().type());
        assertEquals(BonusType.KILL_HEAL, g.bonus().type());
        assertEquals(g.armor().helmet() + g.armor().chestplate() + g.armor().leggings() + g.armor().boots(), g.armor().total());
    }

    @Test
    void rejectsBadFiles() throws IOException {
        JsonObject tier = json("levy");
        tier.addProperty("tier", 4);
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", tier));
        JsonObject share = json("hedge");
        share.getAsJsonObject("set_bonus").addProperty("amount", 1.5);
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", share));
        JsonObject type = json("hedge");
        type.getAsJsonObject("set_bonus").addProperty("type", "fly");
        assertThrows(IllegalArgumentException.class, () -> GearDefinition.fromJson("x", type));
    }
}
