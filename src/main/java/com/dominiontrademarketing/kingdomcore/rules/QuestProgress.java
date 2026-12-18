package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Arrays;
import java.util.function.ToIntFunction;

/**
 * Progress on one quest: a counter per objective. Kill objectives count up as mobs die.
 * Deliver objectives are checked against the player's inventory when they turn in.
 */
public final class QuestProgress {
    private final int[] counts;

    public QuestProgress(int objectiveCount) {
        this.counts = new int[objectiveCount];
    }

    public QuestProgress(int[] counts) {
        this.counts = counts.clone();
    }

    public int[] counts() {
        return counts.clone();
    }

    public int count(int index) {
        return index < counts.length ? counts[index] : 0;
    }

    /**
     * Records a kill of {@code entityId}.
     * @return true if it moved any objective forward
     */
    public boolean recordKill(QuestDefinition quest, String entityId) {
        boolean changed = false;
        for (int i = 0; i < quest.objectives().size() && i < counts.length; i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            if (o.type() == QuestDefinition.ObjectiveType.KILL && o.target().equals(entityId) && counts[i] < o.count()) {
                counts[i]++;
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Records talking to the town NPC {@code roleId}.
     * @return true if it moved any objective forward
     */
    public boolean recordVisit(QuestDefinition quest, String roleId) {
        boolean changed = false;
        for (int i = 0; i < quest.objectives().size() && i < counts.length; i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            if (o.type() == QuestDefinition.ObjectiveType.VISIT && o.target().equals(roleId) && counts[i] < o.count()) {
                counts[i] = o.count();
                changed = true;
            }
        }
        return changed;
    }

    public boolean killsDone(QuestDefinition quest) {
        for (int i = 0; i < quest.objectives().size(); i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            if ((o.type() == QuestDefinition.ObjectiveType.KILL || o.type() == QuestDefinition.ObjectiveType.VISIT) && count(i) < o.count()) return false;
        }
        return true;
    }

    /**
     * @param itemsHeld how many of an item id the player carries
     * @return true if every objective is met and the quest can be turned in
     */
    public boolean canTurnIn(QuestDefinition quest, ToIntFunction<String> itemsHeld) {
        return canTurnIn(quest, itemsHeld, boss -> false);
    }

    /**
     * @param itemsHeld how many of an item id the player carries
     * @param bossCleared whether the player has cleared a boss dungeon id
     * @return true if every objective is met and the quest can be turned in
     */
    public boolean canTurnIn(QuestDefinition quest, ToIntFunction<String> itemsHeld, java.util.function.Predicate<String> bossCleared) {
        if (!killsDone(quest)) return false;
        for (QuestDefinition.Objective o : quest.objectives()) {
            if (o.type() == QuestDefinition.ObjectiveType.DELIVER && itemsHeld.applyAsInt(o.target()) < o.count()) return false;
            if (o.type() == QuestDefinition.ObjectiveType.BOSS && !bossCleared.test(o.target())) return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return Arrays.toString(counts);
    }
}
