package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import com.dominiontrademarketing.kingdomcore.rules.ClassStats.Stat;

class ClassStatsTest {
    private static ClassStats shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/class_stats.json");
        return ClassStats.fromJson(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    /** Every class file in the game, by id. */
    private static List<String> classIds() throws Exception {
        List<String> ids = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of("src/main/resources/data/kingdom_core/kingdom_classes"))) {
            files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".json")).sorted()
                    .forEach(n -> ids.add(n.substring(0, n.length() - 5)));
        }
        return ids;
    }

    @Test
    void noClassIsLeftOut() throws Exception {
        List<String> ids = classIds();
        assertTrue(ids.size() >= 5, "class files: " + ids);
        assertEquals(List.of(), shipped().problems(ids));
    }

    @Test
    void spinOffsThatAreNotInTheGameYetAlreadyHaveStats() throws Exception {
        assertEquals(List.of(), shipped().problems(List.of("berserker", "werewolf", "vampire", "hexblade")));
    }

    @Test
    void noTwoClassesShareAProfile() throws Exception {
        Set<Object> seen = new HashSet<>();
        for (var e : shipped().classes().entrySet()) {
            assertTrue(seen.add(e.getValue().values()), e.getKey() + " has the same stats as another class");
        }
    }

    @Test
    void statsPlayToEachClass() throws Exception {
        ClassStats s = shipped();
        // the tank has the most health and takes the least; the casters and the sneak have the least health
        double bastion = s.of("bastion").get(Stat.HEALTH);
        for (String id : s.classes().keySet()) {
            if (!id.equals("bastion")) assertTrue(s.of(id).get(Stat.HEALTH) < bastion, id + " has as much health as the Bastion");
        }
        assertTrue(s.of("bastion").get(Stat.DEFENSE) > 0);
        assertTrue(s.of("bastion").get(Stat.SPEED) < 0);
        assertTrue(s.of("warrior").get(Stat.MELEE) > 0 && s.of("warrior").get(Stat.RANGED) < 0);
        assertTrue(s.of("assassin").get(Stat.SPEED) > 0 && s.of("assassin").get(Stat.HEALTH) < 0);
        assertTrue(s.of("archer").get(Stat.SPEED) > 0 && s.of("archer").get(Stat.MELEE) < 0);
        assertTrue(s.of("mage").get(Stat.COOLDOWN) > 0 && s.of("mage").get(Stat.HEALTH) < 0 && s.of("mage").get(Stat.MELEE) < 0);
        // bow and spell damage per hit stay as they are (the person's rule)
        assertEquals(0, s.of("archer").get(Stat.RANGED));
        assertEquals(0, s.of("mage").get(Stat.RANGED));
    }

    @Test
    void linesReadLikeSentences() {
        assertEquals("+2 hearts", Stat.HEALTH.text(4));
        assertEquals("-1 heart", Stat.HEALTH.text(-2));
        assertEquals("+1.5 hearts", Stat.HEALTH.text(3));
        assertEquals("+10% melee damage", Stat.MELEE.text(0.10));
        assertEquals("-25% bow damage", Stat.RANGED.text(-0.25));
        assertEquals("Enemy hits hurt 8% less", Stat.DEFENSE.text(0.08));
        assertEquals("Enemy hits hurt 10% more", Stat.DEFENSE.text(-0.10));
        assertEquals("Fire and magic hurt 20% less", Stat.MAGIC_RESIST.text(0.2));
        assertEquals("Skill cooldowns 10% shorter", Stat.COOLDOWN.text(0.1));
        assertEquals("Dodge cooldown 20% longer", Stat.DODGE.text(-0.2));
        assertEquals("Shrugs off 25% of knockback", Stat.KNOCKBACK.text(0.25));
        assertEquals("+12.5% movement speed", Stat.SPEED.text(0.125));
    }

    @Test
    void strengthsComeFirst() throws Exception {
        List<ClassStats.Line> lines = shipped().of("warrior").lines();
        assertEquals(5, lines.size());
        assertTrue(lines.get(0).good() && lines.get(2).good());
        assertFalse(lines.get(3).good() || lines.get(4).good());
        assertTrue(shipped().of("").lines().isEmpty());
        assertTrue(shipped().of("nobody").lines().isEmpty());
    }

    @Test
    void badFilesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> parse("{\"classes\":{\"x\":{\"mana\":1}}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"classes\":{\"x\":{\"health\":40}}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"classes\":{\"x\":{\"knockback\":-0.5}}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{}"));
    }

    @Test
    void aClassWithoutAWeaknessIsAProblem() {
        ClassStats s = parse("{\"classes\":{\"hero\":{\"summary\":\"Too good\",\"health\":4},\"husk\":{\"summary\":\"Too bad\",\"health\":-4}}}");
        assertEquals(List.of("hero has no weakness", "husk has no strength", "ghost has no stats in class_stats.json"),
                s.problems(List.of("hero", "husk", "ghost")));
    }

    private static ClassStats parse(String json) {
        return ClassStats.fromJson(JsonParser.parseString(json).getAsJsonObject());
    }
}
