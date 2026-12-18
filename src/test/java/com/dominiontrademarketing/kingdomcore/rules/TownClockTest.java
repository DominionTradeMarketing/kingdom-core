package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class TownClockTest {
    @Test
    void crossesMarksOnceAndWrapsTheDay() {
        assertTrue(TownClock.crossed(11990, 12000, 12000));
        assertFalse(TownClock.crossed(12000, 12010, 12000), "already past");
        assertTrue(TownClock.crossed(23990, 24005, 0), "dawn across the day wrap");
        assertTrue(TownClock.crossed(24000 * 5 + 17999, 24000 * 5 + 18001, 18000), "any day");
        assertFalse(TownClock.crossed(11000, 13000, 12000), "a big jump (sleep) skips");
        assertFalse(TownClock.crossed(12000, 11990, 12000), "time going back");
    }

    @Test
    void hoursAndCalls() {
        assertEquals(6, TownClock.hour(0));
        assertEquals(0, TownClock.hour(18000));
        assertEquals(20, TownClock.hour(14000));
        assertEquals("Eight o'clock, and all's well!", TownClock.watchCall(TownClock.hour(14000)));
        assertEquals("Midnight, and all's well!", TownClock.watchCall(0));
        for (int w : TownClock.WATCH) assertTrue(TownClock.watchCall(TownClock.hour(w)).length() <= 32);
    }

    @Test
    void workAndMusicHours() {
        assertTrue(TownClock.forgeHours(6000));
        assertFalse(TownClock.forgeHours(15000));
        assertTrue(TownClock.bardHours(14000));
        assertFalse(TownClock.bardHours(3000));
    }

    @Test
    void tunesAreInNoteBlockRangeAndShort() {
        assertEquals(3, TownClock.TUNES.size());
        for (List<TownClock.Note> t : TownClock.TUNES) {
            assertFalse(t.isEmpty());
            for (TownClock.Note n : t) {
                assertTrue(n.click() >= 0 && n.click() <= 24, "note block range");
                assertTrue(n.pitch() >= 0.5f && n.pitch() <= 2.0f);
            }
            int len = TownClock.length(t);
            assertTrue(len > 60 && len < 20 * 30, "between 3 and 30 seconds: " + len);
            assertTrue(t.stream().anyMatch(TownClock.Note::bass));
        }
        assertEquals(1.0f, new TownClock.Note(0, 12, false).pitch(), 1e-6);
    }
}
