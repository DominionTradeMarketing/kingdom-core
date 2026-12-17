package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class HallsTest {
    private static HallRoom room(String json) {
        return HallRoom.fromJson("t", JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void parsesHallsInDungeonFile() {
        JsonObject json = JsonParser.parseString("""
                {"name": "Naga", "boss": "twilightforest:naga", "arena_radius": 42, "halls": [
                  {"name": "A", "enemies": {"x:a": 3, "x:b": 1}},
                  {"name": "B", "guardian": "x:g", "guardian_name": "Big", "enemies": {"x:a": 2}, "supplies": true, "coin_reward": 20}
                ]}
                """).getAsJsonObject();
        DungeonDefinition d = DungeonDefinition.fromJson("naga", json);
        assertTrue(d.hasHalls());
        assertEquals(2, d.halls().size());
        HallRoom b = d.halls().get(1);
        assertTrue(b.hasGuardian());
        assertTrue(b.supplies());
        assertEquals(20, b.coinReward());
        assertEquals(1, b.perExtraPlayer());
        assertFalse(DungeonDefinition.fromJson("x", JsonParser.parseString("{\"boss\": \"x:y\"}").getAsJsonObject()).hasHalls());
    }

    @Test
    void rejectsEmptyOrSillyHalls() {
        assertThrows(IllegalArgumentException.class, () -> room("{\"name\": \"Empty\"}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"enemies\": {\"x:a\": 1}, \"per_extra_player\": 9}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"guardian\": \"x:g\", \"guardian_health\": 0.5}"));
    }

    @Test
    void enemiesScaleWithPartySizeAndAreCapped() {
        HallRoom r = room("{\"enemies\": {\"x:a\": 3, \"x:b\": 1}, \"per_extra_player\": 1}");
        assertEquals(List.of("x:a", "x:a", "x:a", "x:b"), r.spawnList(1));
        assertEquals(List.of("x:a", "x:a", "x:a", "x:b", "x:a", "x:b"), r.spawnList(3));
        assertEquals(HallRoom.MAX_ENEMIES, room("{\"enemies\": {\"x:a\": 10}, \"per_extra_player\": 4}").spawnList(6).size());
        HallRoom g = room("{\"guardian\": \"x:g\", \"enemies\": {\"x:a\": 13}}");
        assertEquals(HallRoom.MAX_ENEMIES - 1, g.spawnList(1).size());
        assertEquals(2.0, g.guardianHealthFor(1));
        assertEquals(2.5, g.guardianHealthFor(3));
    }

    @Test
    void layoutRunsFromEntryToArena() {
        HallLayout l = new HallLayout(42, 3);
        // North to south: arena, corridor, boss door = hall 3's north wall, hall 3, hall 2, hall 1, entry room.
        assertEquals(l.bossDoorZ(), l.northWall(2));
        assertEquals(l.southWall(2), l.northWall(1));
        assertEquals(l.southWall(1), l.northWall(0));
        assertTrue(l.bossDoorZ() > 42 + HallLayout.SCENERY, "halls start past the arena's scenery");
        assertEquals(HallLayout.ENTRY, l.hallAt(0, l.startZ()));
        assertEquals(0, l.hallAt(0, l.checkpointZ(0)));
        assertEquals(2, l.hallAt(5, l.middle(2)));
        assertEquals(HallLayout.CORRIDOR, l.hallAt(0, l.bossDoorZ() - 3));
        assertEquals(HallLayout.OUTSIDE, l.hallAt(15, l.middle(1)));
        // A doorway belongs to the room south of it.
        assertEquals(0, l.hallAt(0, l.northWall(0) + 0.5));
        assertEquals(HallLayout.ENTRY, l.hallAt(0, l.southWall(0) + 1.5));
        // Walking a few steps into a hall wakes it; standing in its doorway doesn't.
        assertFalse(l.triggers(0, 0, l.southWall(0) + 0.5));
        assertTrue(l.triggers(0, 0, l.southWall(0) - HallLayout.TRIGGER_DEPTH));
        assertFalse(l.triggers(1, 0, l.southWall(0) - HallLayout.TRIGGER_DEPTH));
        assertTrue(l.inArena(0, 38));
        assertFalse(l.inArena(0, 43));
        assertTrue(l.inside(0, l.startZ()));
        assertFalse(l.inside(40, l.startZ()));
    }
}
