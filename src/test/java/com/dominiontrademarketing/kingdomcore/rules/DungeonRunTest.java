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

    @Test
    void fallenFighterWaitsThenRejoins() {
        DungeonRun run = new DungeonRun(1, "naga", alex, false, 6, 0, 0);
        run.start();
        assertTrue(run.fall(alex, 100, 300));
        // Solo and down: the run waits for them instead of wiping.
        assertEquals(DungeonRun.Phase.FIGHT, run.phase());
        assertTrue(run.isDowned(alex));
        assertFalse(run.rejoin(alex, 399));
        assertEquals(1, run.rejoinTicksLeft(alex, 399));
        assertTrue(run.rejoin(alex, 400));
        assertTrue(run.isFighting(alex));
        assertEquals(DungeonRun.REJOINS - 1, run.rejoinsLeft(alex));
    }

    @Test
    void outOfRejoinsIsAWipe() {
        DungeonRun run = new DungeonRun(1, "naga", alex, false, 6, 0, 0);
        run.start();
        for (int i = 0; i < DungeonRun.REJOINS; i++) {
            assertTrue(run.fall(alex, i * 1000L, 300));
            assertTrue(run.rejoin(alex, i * 1000L + 300));
        }
        assertFalse(run.fall(alex, 9000, 300));
        assertEquals(DungeonRun.Result.WIPE, run.result());
    }

    @Test
    void leavingWhileDownIsOut() {
        DungeonRun run = publicRun(6);
        run.join(bob);
        run.start();
        run.fall(alex, 0, 300);
        run.leave(bob);
        assertEquals(DungeonRun.Phase.FIGHT, run.phase());
        run.leave(alex);
        assertEquals(DungeonRun.Result.WIPE, run.result());
    }

    @Test
    void fallenFighterStillSharesTheWin() {
        DungeonRun run = publicRun(6);
        run.join(bob);
        run.start();
        run.fall(alex, 0, 300);
        run.bossKilled(10, 600);
        assertTrue(run.fought().contains(alex));
        assertTrue(run.rejoin(alex, 300));
    }
}
