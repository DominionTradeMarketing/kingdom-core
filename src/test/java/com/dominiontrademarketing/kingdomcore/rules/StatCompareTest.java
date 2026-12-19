package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.dominiontrademarketing.kingdomcore.rules.StatCompare.Stat;
import com.dominiontrademarketing.kingdomcore.rules.StatCompare.Unit;
import com.dominiontrademarketing.kingdomcore.rules.StatCompare.Verdict;

class StatCompareTest {
    private static List<Stat> bow(double dps, double arrow, double draw) {
        return List.of(new Stat("dps", "Damage per second", dps, Unit.NUMBER).asMain(),
                new Stat("arrow", "Arrow damage", arrow, Unit.NUMBER),
                new Stat("draw", "Full draw", draw, Unit.SECONDS).lowerBetter());
    }

    @Test
    void higherMainNumberIsAnUpgrade() {
        StatCompare.Result r = StatCompare.compare(bow(16, 8, 0.5), bow(12, 6, 0.5));
        assertEquals(Verdict.UPGRADE, r.verdict());
        assertEquals(1 / 3.0, r.mainShare(), 1e-9);
        assertEquals("\u25B2 Upgrade: +33% damage per second vs your Old Bow", StatCompare.verdictText(r, "Old Bow"));
        assertEquals("\u25B2 +4", StatCompare.arrow(r.lines().get(0)));
        assertTrue(r.lines().get(1).better());
    }

    @Test
    void lowerIsBetterStatsGetTheirArrowTheRightWayRound() {
        StatCompare.Result r = StatCompare.compare(bow(12, 6, 0.5), bow(6, 6, 1.0));
        StatCompare.Line draw = r.lines().get(2);
        assertTrue(draw.better(), "a shorter draw is better");
        assertEquals("\u25B2 -0.5s", StatCompare.arrow(draw));
    }

    @Test
    void weakerAndAboutTheSame() {
        assertEquals(Verdict.DOWNGRADE, StatCompare.compare(bow(9, 6, 0.5), bow(12, 6, 0.5)).verdict());
        assertEquals(Verdict.SAME, StatCompare.compare(bow(12.2, 6, 0.5), bow(12, 6, 0.5)).verdict());
        StatCompare.Result same = StatCompare.compare(bow(12, 6, 0.5), bow(12, 6, 0.5));
        assertEquals("", StatCompare.arrow(same.lines().get(1)), "no arrow for no change");
    }

    @Test
    void nothingToCompareHasNoArrows() {
        StatCompare.Result r = StatCompare.compare(bow(12, 6, 0.5), null);
        assertEquals(Verdict.NOTHING_TO_COMPARE, r.verdict());
        assertEquals("", StatCompare.verdictText(r, "x"));
        for (StatCompare.Line l : r.lines()) assertEquals("", StatCompare.arrow(l));
    }

    @Test
    void statsOnlyTheOldItemHasShowAsLosses() {
        List<Stat> old = List.of(new Stat("dps", "Damage per second", 10, Unit.NUMBER).asMain(),
                new Stat("leech", "Life steal", 0.05, Unit.PERCENT));
        List<Stat> mine = List.of(new Stat("dps", "Damage per second", 11, Unit.NUMBER).asMain());
        StatCompare.Result r = StatCompare.compare(mine, old);
        assertEquals(2, r.lines().size());
        StatCompare.Line lost = r.lines().get(1);
        assertTrue(lost.worse());
        assertEquals("\u25BC -5%", StatCompare.arrow(lost));
    }

    @Test
    void formatting() {
        assertEquals("7", StatCompare.number(7.0));
        assertEquals("7.5", StatCompare.number(7.46));
        assertEquals("12%", StatCompare.format(0.12, Unit.PERCENT));
        assertEquals("0.5s", StatCompare.format(0.5, Unit.SECONDS));
        assertEquals("+0.5", StatCompare.delta(0.5, Unit.BLOCKS));
        assertEquals("6-10", new Stat("arrow", "Arrow damage", 8, Unit.NUMBER).withText("6-10").shown());
    }
}
