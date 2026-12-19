package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class StoryLockTest {
    private static final List<String> NAGA = List.of("venom_tracks", "swamp_scout_recon", "the_poison_coil", "slay_the_naga");

    @Test
    void newPlayerIsSentToTheFirstStoryPart() {
        assertEquals("venom_tracks", StoryLock.blocking(NAGA, Set.of(), false));
    }

    @Test
    void halfDoneStoryNamesTheNextPart() {
        assertEquals("the_poison_coil", StoryLock.blocking(NAGA, Set.of("venom_tracks", "swamp_scout_recon"), false));
    }

    @Test
    void aSkippedPartStillBlocks() {
        assertEquals("swamp_scout_recon", StoryLock.blocking(NAGA, Set.of("venom_tracks", "the_poison_coil"), false));
    }

    @Test
    void fightOpensOnceTheLeadUpIsDone() {
        // the last part is the fight itself, so it can't be asked for
        assertNull(StoryLock.blocking(NAGA, Set.of("venom_tracks", "swamp_scout_recon", "the_poison_coil"), false));
    }

    @Test
    void aBeatenBossStaysOpen() {
        assertNull(StoryLock.blocking(NAGA, Set.of(), true));
    }

    @Test
    void aBossWithoutAStoryIsOpen() {
        assertNull(StoryLock.blocking(null, Set.of(), false));
        assertNull(StoryLock.blocking(List.of(), Set.of(), false));
        assertNull(StoryLock.blocking(List.of("slay_the_naga"), Set.of(), false));
    }
}
