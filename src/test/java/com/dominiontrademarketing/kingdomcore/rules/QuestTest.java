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
        assertEquals("naga", d.theme());
        assertEquals(1, d.bossCount());
        assertEquals(0, d.gateDistance());
    }

    @Test
    void parsesGateAndBossCount() {
        JsonObject json = JsonParser.parseString("""
                {"name": "Knight Phantoms", "boss": "twilightforest:knight_phantom", "theme": "knight_phantom", "boss_count": 6,
                 "gate_distance": 1600, "gate_bearing": 320, "gate_biome": "minecraft:is_forest"}
                """).getAsJsonObject();
        DungeonDefinition d = DungeonDefinition.fromJson("knight_phantom", json);
        assertEquals(6, d.bossCount());
        assertEquals(1600, d.gateDistance());
        assertEquals(320, d.gateBearing());
        assertEquals("minecraft:is_forest", d.gateBiome());
        JsonObject bad = JsonParser.parseString("""
                {"boss": "x:y", "boss_count": 0}
                """).getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> DungeonDefinition.fromJson("bad", bad));
    }

    @Test
    void questStatus() {
        QuestDefinition q = quest();
        assertEquals(QuestDefinition.Status.LOCKED, q.status(false, Set.of(), Set.of(), 0, 0));
        assertEquals(QuestDefinition.Status.AVAILABLE, q.status(false, Set.of(), Set.of("naga"), 0, 0));
        assertEquals(QuestDefinition.Status.ACTIVE, q.status(true, Set.of(), Set.of("naga"), 0, 0));
        assertEquals(QuestDefinition.Status.DONE, q.status(false, Set.of("cleric"), Set.of("naga"), 0, 0));
    }

    @Test
    void repeatableBountyComesBackAfterCooldown() {
        JsonObject json = JsonParser.parseString("""
                {"name": "Zombie Cull", "giver": "quest_board", "repeatable": true, "cooldown_minutes": 20,
                 "objectives": [{"type": "kill", "target": "minecraft:zombie", "count": 10}],
                 "rewards": {"coins": 30}}
                """).getAsJsonObject();
        QuestDefinition q = QuestDefinition.fromJson("zombie_cull", json);
        assertTrue(q.repeatable());
        assertEquals(20, q.cooldownMinutes());
        assertEquals(30, q.rewardCoins());
        assertEquals(QuestDefinition.Status.COOLDOWN, q.status(false, Set.of("zombie_cull"), Set.of(), 1000, 500));
        assertEquals(QuestDefinition.Status.AVAILABLE, q.status(false, Set.of("zombie_cull"), Set.of(), 1000, 1000));
    }

    @Test
    void storyChainAndBossObjective() {
        JsonObject json = JsonParser.parseString("""
                {"name": "Slay the Naga Queen", "giver": "tavern", "requires_quest": "the_poison_coil",
                 "objectives": [{"type": "boss", "target": "naga", "text": "Defeat the Naga Queen"}]}
                """).getAsJsonObject();
        QuestDefinition q = QuestDefinition.fromJson("slay_the_naga", json);
        assertEquals(QuestDefinition.Status.LOCKED, q.status(false, Set.of(), Set.of(), 0, 0));
        assertEquals(QuestDefinition.Status.AVAILABLE, q.status(false, Set.of("the_poison_coil"), Set.of(), 0, 0));
        assertEquals(1, q.objectives().get(0).count());
        QuestProgress p = new QuestProgress(1);
        assertFalse(p.canTurnIn(q, id -> 0, boss -> false));
        assertTrue(p.canTurnIn(q, id -> 0, boss -> boss.equals("naga")));
    }

    @Test
    void huntTargets() {
        QuestDefinition q = quest();
        // kill objectives hunt their target; hand-ins only hunt when they name a "from" creature
        assertEquals("twilightforest:redcap", q.objectives().get(0).hunt());
        assertEquals("", q.objectives().get(1).hunt());
        JsonObject json = JsonParser.parseString("""
                {"name": "Venom", "objectives": [
                  {"type": "deliver", "target": "minecraft:spider_eye", "count": 3, "from": "minecraft:spider"},
                  {"type": "kill", "target": "minecraft:slime", "count": 2, "from": "minecraft:ignored"}
                ]}
                """).getAsJsonObject();
        QuestDefinition venom = QuestDefinition.fromJson("venom", json);
        assertEquals("minecraft:spider", venom.objectives().get(0).hunt());
        assertEquals("minecraft:slime", venom.objectives().get(1).hunt());
        assertEquals("", venom.objectives().get(1).from());
    }
}
