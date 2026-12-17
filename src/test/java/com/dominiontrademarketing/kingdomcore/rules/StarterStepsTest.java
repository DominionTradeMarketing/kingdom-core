package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class StarterStepsTest {
    @Test
    void stepsAreShortUniqueAndEndAtTheNagaGate() {
        Set<String> ids = new HashSet<>();
        for (StarterSteps.Step s : StarterSteps.STEPS) {
            assertTrue(ids.add(s.id()), "duplicate step " + s.id());
            assertFalse(s.text().isBlank());
            assertTrue(s.text().length() <= 60, "HUD line too long: " + s.text());
            assertTrue(s.coins() > 0, "every step pays something: " + s.id());
        }
        assertEquals(StarterSteps.Kind.CLASS, StarterSteps.STEPS.get(0).kind(), "class comes first");
        assertEquals(StarterSteps.Kind.SCOUT_GATE, StarterSteps.STEPS.get(StarterSteps.STEPS.size() - 1).kind(), "ends at the gate");
    }

    @Test
    void rewardsStaySmall() {
        // a starter bonus, not a shortcut: under the price of a couple of bounties' worth per step
        for (StarterSteps.Step s : StarterSteps.STEPS) assertTrue(s.coins() <= 50, s.id());
        assertTrue(StarterSteps.totalCoins() <= 200);
    }

    @Test
    void advanceSkipsStepsAlreadyDoneAndStopsAtTheFirstUndone() {
        assertEquals(0, StarterSteps.advance(0, i -> false));
        assertEquals(3, StarterSteps.advance(0, i -> i < 3));
        assertEquals(StarterSteps.STEPS.size(), StarterSteps.advance(0, i -> true));
        assertEquals(StarterSteps.STEPS.size(), StarterSteps.advance(StarterSteps.STEPS.size(), i -> false));
    }

    @Test
    void titleAndRewardText() {
        assertEquals("Getting started 1/" + StarterSteps.STEPS.size(), StarterSteps.title(0));
        assertEquals("Getting started " + StarterSteps.STEPS.size() + "/" + StarterSteps.STEPS.size(), StarterSteps.title(99));
        StarterSteps.Step hunt = StarterSteps.STEPS.stream().filter(s -> s.kind() == StarterSteps.Kind.HUNT).findFirst().orElseThrow();
        assertEquals(hunt.coins() + " coins + " + hunt.itemCount() + " Cooked Beef", StarterSteps.reward(hunt, "Cooked Beef"));
        StarterSteps.Step cls = StarterSteps.STEPS.get(0);
        assertEquals(cls.coins() + " coins", StarterSteps.reward(cls, ""));
    }
}
