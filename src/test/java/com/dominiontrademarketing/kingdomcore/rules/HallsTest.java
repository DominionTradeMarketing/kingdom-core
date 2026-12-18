package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.dominiontrademarketing.kingdomcore.rules.HallLayout.Kind;
import com.dominiontrademarketing.kingdomcore.rules.HallLayout.Rect;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class HallsTest {
    private static HallRoom room(String json) {
        return HallRoom.fromJson("t", JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void parsesRoomsWithWavesKindsAndPool() {
        JsonObject json = JsonParser.parseString("""
                {"name": "Naga", "boss": "twilightforest:naga", "arena_radius": 42, "pool_picks": 1, "halls": [
                  {"name": "A", "enemies": {"x:a": 3, "x:b": 1}},
                  {"name": "P1", "kind": "ambush", "pool": true, "waves": [{"enemies": {"x:a": 2}}, {"enemies": {"x:b": 2}, "elites": {"x:a": 1}}]},
                  {"name": "P2", "kind": "flooded", "pool": true, "enemies": {"x:a": 2}},
                  {"name": "B", "guardian": "x:g", "guardian_name": "Big", "enemies": {"x:a": 2}, "supplies": true, "coin_reward": 20}
                ]}
                """).getAsJsonObject();
        DungeonDefinition d = DungeonDefinition.fromJson("naga", json);
        assertTrue(d.hasHalls());
        assertEquals(4, d.halls().size());
        HallRoom a = d.halls().get(0);
        assertEquals(Kind.HALL, a.kind());
        assertEquals(1, a.waveCount());
        assertEquals(2, a.perExtraPlayer());
        HallRoom p1 = d.halls().get(1);
        assertEquals(Kind.AMBUSH, p1.kind());
        assertEquals(2, p1.waveCount());
        assertEquals(List.of("x:a"), p1.eliteList(1));
        HallRoom b = d.halls().get(3);
        assertEquals(Kind.GUARDIAN, b.kind());
        assertTrue(b.hasGuardian());
        assertTrue(b.supplies());
        assertEquals(20, b.coinReward());

        // A run: the fixed room, one pool room, then the fixed guardian room. Both pool rooms come up over many runs.
        Set<String> middles = new HashSet<>();
        for (int seed = 0; seed < 40; seed++) {
            List<HallRoom> run = d.pickHalls(new Random(seed * 0x9E3779B97F4A7C15L));
            assertEquals(3, run.size());
            assertEquals("A", run.get(0).name());
            assertEquals("B", run.get(2).name());
            middles.add(run.get(1).name());
        }
        assertEquals(Set.of("P1", "P2"), middles);
        assertFalse(DungeonDefinition.fromJson("x", JsonParser.parseString("{\"boss\": \"x:y\"}").getAsJsonObject()).hasHalls());
    }

    @Test
    void rejectsEmptyOrSillyRooms() {
        assertThrows(IllegalArgumentException.class, () -> room("{\"name\": \"Empty\"}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"enemies\": {\"x:a\": 1}, \"per_extra_player\": 9}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"guardian\": \"x:g\", \"guardian_health\": 0.5}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"enemies\": {\"x:a\": 1}, \"kind\": \"entry\"}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"enemies\": {\"x:a\": 1}, \"kind\": \"castle\"}"));
        assertThrows(IllegalArgumentException.class, () -> room("{\"waves\": [{\"enemies\": {\"x:a\": 1}}, {\"enemies\": {\"x:a\": 1}}, "
                + "{\"enemies\": {\"x:a\": 1}}, {\"enemies\": {\"x:a\": 1}}, {\"enemies\": {\"x:a\": 1}}]}"));
    }

    @Test
    void wavesGrowWithPartySizeAndAreCapped() {
        HallRoom r = room("{\"waves\": [{\"enemies\": {\"x:a\": 3, \"x:b\": 1}}, {\"enemies\": {\"x:b\": 2}, \"elites\": {\"x:a\": 1}}], \"per_extra_player\": 1}");
        assertEquals(List.of("x:a", "x:a", "x:a", "x:b"), r.spawnList(0, 1));
        assertEquals(List.of("x:a", "x:a", "x:a", "x:b", "x:a", "x:b"), r.spawnList(0, 3));
        assertEquals(List.of("x:b", "x:b", "x:b", "x:b"), r.spawnList(1, 3));
        assertEquals(List.of("x:a"), r.eliteList(1));
        assertEquals(List.of(), r.spawnList(2, 1));
        assertEquals(HallRoom.MAX_PER_WAVE, room("{\"enemies\": {\"x:a\": 10}, \"per_extra_player\": 4}").spawnList(0, 6).size());
        HallRoom g = room("{\"guardian\": \"x:g\", \"enemies\": {\"x:a\": 16}, \"elites\": {\"x:b\": 2}}");
        assertEquals(HallRoom.MAX_PER_WAVE - 3, g.spawnList(0, 1).size());
        assertEquals(3.0, g.guardianHealthFor(1));
        assertEquals(4.0, g.guardianHealthFor(3));
    }

    private static HallLayout layout(int radius, Kind... kinds) {
        return new HallLayout(radius, List.of(kinds), HallLayout.randomShifts(kinds.length, new Random(7)));
    }

    @Test
    void layoutRunsFromEntryThroughRoomsToArena() {
        HallLayout l = layout(42, Kind.HALL, Kind.GREAT_HALL, Kind.AMBUSH, Kind.PIT, Kind.GUARDIAN);
        assertEquals(5, l.rooms());
        // The party starts in the entry room, and walking north goes entry, rooms 0..4, the tunnel, the arena.
        assertEquals(HallLayout.ENTRY, l.hallAt(l.startX() + 0.5, l.startZ() + 0.5));
        int prevNorth = l.entry().z0();
        for (int i = 0; i < l.rooms(); i++) {
            Rect r = l.room(i);
            assertTrue(r.z1() < prevNorth, "room " + i + " is north of the one before");
            assertEquals(i, l.hallAt(r.cx() + 0.5, r.cz() + 0.5));
            int[] cp = l.checkpoint(i);
            assertEquals(i, l.hallAt(cp[0] + 0.5, cp[1] + 0.5));
            // The exit doorway row counts as the room; its walls don't.
            assertEquals(i, l.hallAt(r.cx() + 0.5, l.exitZ(i) + 0.5));
            assertEquals(HallLayout.OUTSIDE, l.hallAt(r.x1() + 1.5, r.cz() + 0.5));
            prevNorth = r.z0();
        }
        assertEquals(HallLayout.TUNNEL, l.hallAt(0.5, l.bossDoorZ() - 2 + 0.5));
        assertTrue(l.inArena(0, 0));
        assertTrue(l.inside(0.5, l.bossDoorZ() - 2 + 0.5));
        assertEquals(0, l.room(l.rooms() - 1).cx(), "the last room lines up with the tunnel");
        assertTrue(l.backWall() <= HallLayout.maxBackWall(42, 5));
        for (Rect r : l.all()) {
            assertTrue(Math.abs(r.x0()) <= HallLayout.maxHalfWidth() && Math.abs(r.x1()) <= HallLayout.maxHalfWidth());
        }
    }

    @Test
    void passagesAndTunnelOnlyCrossWallsThroughTheDoorway() {
        // A passage or tunnel wider than the 3 wide doorway would carve the wall beside the lintel, and its lid would
        // land in the taller room wall above the gate (the slot open to the sky, 2026-12-18).
        for (int seed = 0; seed < 30; seed++) {
            HallLayout l = new HallLayout(36, List.of(Kind.HALL, Kind.FLOODED, Kind.GREAT_HALL, Kind.PIT, Kind.GUARDIAN),
                    HallLayout.randomShifts(5, new Random(seed)));
            List<Rect> ways = new java.util.ArrayList<>(l.passages());
            ways.add(l.tunnel());
            for (int i = 0; i < l.rooms(); i++) {
                Rect r = l.room(i);
                for (int row : new int[] {l.exitZ(i), l.entranceZ(i)}) {
                    for (Rect w : ways) {
                        if (row < w.z0() || row > w.z1()) continue;
                        for (int x = w.x0(); x <= w.x1(); x++) {
                            if (x >= r.x0() - 1 && x <= r.x1() + 1) {
                                assertTrue(Math.abs(x - r.cx()) <= 1, "seed " + seed + " room " + i + " wall row " + row + " cut at x " + x);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void everyRoomIsJoinedToTheNextByPassages() {
        for (int seed = 0; seed < 30; seed++) {
            HallLayout l = new HallLayout(36, List.of(Kind.HALL, Kind.FLOODED, Kind.GREAT_HALL, Kind.PIT, Kind.GUARDIAN),
                    HallLayout.randomShifts(5, new Random(seed)));
            // Walk from each room's exit doorway north: every step stays inside some part until the next room.
            for (int i = 0; i + 1 < l.rooms(); i++) {
                assertTrue(connected(l, l.room(i).cx(), l.exitZ(i), l.room(i + 1)), "seed " + seed + " room " + i);
            }
            assertTrue(connected(l, l.entry().cx(), l.entry().z0() - 1, l.room(0)), "seed " + seed + " entry");
        }
    }

    /** Flood fill over walkable spots (anything that isn't OUTSIDE) from a start until the target room is reached. */
    private static boolean connected(HallLayout l, int x, int z, Rect target) {
        Set<Long> seen = new HashSet<>();
        List<int[]> todo = new ArrayList<>();
        todo.add(new int[] {x, z});
        while (!todo.isEmpty() && seen.size() < 20_000) {
            int[] p = todo.remove(todo.size() - 1);
            if (!seen.add(((long) p[0] << 32) ^ (p[1] & 0xffffffffL))) continue;
            if (l.hallAt(p[0] + 0.5, p[1] + 0.5) == HallLayout.OUTSIDE) continue;
            if (target.contains(p[0] + 0.5, p[1] + 0.5)) return true;
            todo.add(new int[] {p[0] + 1, p[1]});
            todo.add(new int[] {p[0] - 1, p[1]});
            todo.add(new int[] {p[0], p[1] + 1});
            todo.add(new int[] {p[0], p[1] - 1});
        }
        return false;
    }

    @Test
    void roomsWakeWhenYouWalkInAndAmbushesWaitUntilHalfway() {
        HallLayout l = layout(42, Kind.HALL, Kind.AMBUSH, Kind.GUARDIAN);
        Rect hall = l.room(0);
        assertFalse(l.triggers(0, hall.cx() + 0.5, hall.z1() + 0.5));
        assertTrue(l.triggers(0, hall.cx() + 0.5, hall.z1() - HallLayout.TRIGGER_DEPTH + 0.5));
        Rect amb = l.room(1);
        assertFalse(l.triggers(1, amb.cx() + 0.5, amb.z1() - 5 + 0.5));
        assertTrue(l.triggers(1, amb.cx() + 0.5, amb.cz() - 1 + 0.5));
    }

    @Test
    void runsSpreadDifferently() {
        int[] a = HallLayout.randomShifts(5, new Random(1));
        int[] b = HallLayout.randomShifts(5, new Random(2));
        assertNotEquals(List.of(a), List.of(b));
        for (int s : a) assertTrue(Math.abs(s) >= 5 && Math.abs(s) <= HallLayout.MAX_SHIFT);
    }

    @Test
    void everyDungeonFileHasAProperRaid() throws Exception {
        for (String id : List.of("naga", "lich", "minoshroom", "hydra", "knight_phantom", "ur_ghast", "alpha_yeti", "snow_queen")) {
            var in = HallsTest.class.getResourceAsStream("/data/kingdom_core/kingdom_dungeons/" + id + ".json");
            assertTrue(in != null, id);
            DungeonDefinition d = DungeonDefinition.fromJson(id, JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            List<HallRoom> run = d.pickHalls(new Random(3));
            assertEquals(5, run.size(), id + " runs have 5 rooms");
            assertEquals(Kind.PIT, run.get(3).kind(), id);
            assertEquals(Kind.GUARDIAN, run.get(4).kind(), id);
            for (HallRoom r : d.halls()) {
                assertEquals(2, r.waveCount(), id + " " + r.name());
                assertTrue(r.spawnList(0, 1).size() + r.eliteList(0).size() >= 2, id + " " + r.name());
            }
            assertTrue(run.get(4).hasGuardian() && run.get(4).supplies(), id);
        }
    }
}
