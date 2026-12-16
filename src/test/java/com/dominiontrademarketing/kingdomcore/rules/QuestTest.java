package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class QuestTest {
    static final String CLERIC = """
            {
              "name": "The Wandering Cleric",
              "giver": "tavern",
              "requires_boss": "naga",
              "objectives": [
                {"type": "kill", "target": "twilightforest:redcap", "count": 2},
                {"type": "deliver", "target": "twilightforest:naga_scale", "count": 3}
              ],
              "rewards": {"companion": "cleric"}
            }
            """;

    QuestDefinition quest() {
        JsonObject json = JsonParser.parseString(CLERIC).getAsJsonObject();
        return QuestDefinition.fromJson("cleric", json);
    }

    @Test
    void parsesQuestFile() {
        QuestDefinition q = quest();
        assertEquals("naga", q.requiresBoss());
        assertEquals("cleric", q.rewardCompanion());
        assertEquals(QuestDefinition.ObjectiveType.DELIVER, q.objectives().get(1).type());
    }

    @Test
    void killsCountOnlyMatchingMobsAndStopAtTarget() {
        QuestDefinition q = quest();
        QuestProgress p = new QuestProgress(q.objectives().size());
        assertFalse(p.recordKill(q, "minecraft:zombie"));
        assertTrue(p.recordKill(q, "twilightforest:redcap"));
        assertTrue(p.recordKill(q, "twilightforest:redcap"));
        assertFalse(p.recordKill(q, "twilightforest:redcap"));
        assertEquals(2, p.count(0));
        assertTrue(p.killsDone(q));
    }

    @Test
    void turnInNeedsKillsAndItems() {
        QuestDefinition q = quest();
        QuestProgress p = new QuestProgress(q.objectives().size());
        Map<String, Integer> bag = Map.of("twilightforest:naga_scale", 3);
        assertFalse(p.canTurnIn(q, id -> bag.getOrDefault(id, 0)));
        p.recordKill(q, "twilightforest:redcap");
        p.recordKill(q, "twilightforest:redcap");
        assertTrue(p.canTurnIn(q, id -> bag.getOrDefault(id, 0)));
        assertFalse(p.canTurnIn(q, id -> 2));
    }

    @Test
    void bossOrderRule() {
        assertTrue(Progression.clearCounts("", Set.of()));
        assertFalse(Progression.clearCounts("naga", Set.of()));
        assertTrue(Progression.clearCounts("naga", Set.of("naga")));
    }

    @Test
    void parsesDungeonFile() {
        JsonObject json = JsonParser.parseString("""
                {"name": "Naga", "boss": "twilightforest:naga", "tier": 1, "arena_radius": 42}
                """).getAsJsonObject();
        DungeonDefinition d = DungeonDefinition.fromJson("naga", json);
        assertEquals(6, d.maxPlayers());
        assertEquals(60, d.lobbySeconds());
        assertEquals("", d.requires());
    }
}
