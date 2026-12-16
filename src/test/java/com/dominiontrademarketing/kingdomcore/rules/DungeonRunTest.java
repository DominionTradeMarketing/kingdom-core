package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class DungeonRunTest {
    final UUID alex = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    final UUID cat = UUID.randomUUID();

    DungeonRun publicRun(int max) {
        return new DungeonRun(1, "naga", alex, true, max, 0, 1200);
    }

    @Test
    void publicLobbyTakesPlayersUntilFull() {
        DungeonRun run = publicRun(2);
        assertEquals(DungeonRun.JoinResult.OK, run.join(bob));
        assertEquals(DungeonRun.JoinResult.ALREADY_IN, run.join(bob));
        assertEquals(DungeonRun.JoinResult.FULL, run.join(cat));
    }

    @Test
    void privateRunTakesNobodyElse() {
        DungeonRun run = new DungeonRun(1, "naga", alex, false, 6, 0, 0);
        assertEquals(DungeonRun.JoinResult.PRIVATE, run.join(bob));
    }

    @Test
    void lobbyClosesWhenFightStarts() {
        DungeonRun run = publicRun(6);
        assertFalse(run.lobbyExpired(1199));
        assertTrue(run.lobbyExpired(1200));
        run.start();
        assertEquals(DungeonRun.Phase.FIGHT, run.phase());
        assertEquals(DungeonRun.JoinResult.LOBBY_CLOSED, run.join(bob));
    }

    @Test
    void leaderLeavingLobbyHandsOverLead() {
        DungeonRun run = publicRun(6);
        run.join(bob);
        run.leave(alex);
        assertEquals(bob, run.leader());
        run.leave(bob);
        assertEquals(DungeonRun.Phase.ENDED, run.phase());
        assertEquals(DungeonRun.Result.CANCELLED, run.result());
    }

    @Test
    void everyoneDyingIsAWipe() {
        DungeonRun run = publicRun(6);
        run.join(bob);
        run.start();
        run.markOut(alex);
        assertEquals(DungeonRun.Phase.FIGHT, run.phase());
        run.leave(bob);
        assertEquals(DungeonRun.Phase.ENDED, run.phase());
        assertEquals(DungeonRun.Result.WIPE, run.result());
        assertEquals(2, run.fought().size());
    }

    @Test
    void winOpensLootWindowThenEnds() {
        DungeonRun run = publicRun(6);
        run.join(bob);
        run.start();
        run.markOut(bob);
        run.bossKilled(5000, 900);
        assertEquals(DungeonRun.Phase.LOOT, run.phase());
        assertFalse(run.lootExpired(5899));
        assertTrue(run.lootExpired(5900));
        // Dying during the loot window does not turn a win into a wipe.
        run.markOut(alex);
        run.end(DungeonRun.Result.NONE);
        assertEquals(DungeonRun.Result.WIN, run.result());
        assertTrue(run.fought().contains(bob));
    }
}
