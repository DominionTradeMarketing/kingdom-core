package com.dominiontrademarketing.kingdomcore.rules;

import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

/**
 * The story lock on boss fights (person 2026-12-18: "you have to do the story quest attached to each boss before
 * being able to fight the boss"). A boss's story chain is its lead-up quests and then the fight itself as the last
 * part ("Slay the Naga Queen"), so the fight opens once every part before the last is handed in. A boss you have
 * already beaten stays open, so you can always go back to help friends or farm it.
 */
public final class StoryLock {
    private StoryLock() {}

    /**
     * @param chain the boss's story quests in order, the fight last (empty or null when it has no story)
     * @param completed the quests this player has handed in
     * @param beaten whether this player has already beaten the boss
     * @return the first lead-up quest still to do, or null when the player may fight
     */
    @Nullable
    public static String blocking(@Nullable List<String> chain, Set<String> completed, boolean beaten) {
        if (beaten || chain == null) return null;
        for (int i = 0; i < chain.size() - 1; i++) {
            if (!completed.contains(chain.get(i))) return chain.get(i);
        }
        return null;
    }
}
