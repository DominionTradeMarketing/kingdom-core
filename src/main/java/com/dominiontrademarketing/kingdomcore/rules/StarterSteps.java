package com.dominiontrademarketing.kingdomcore.rules;

import java.util.List;

/**
 * The "Getting started" path a new player follows in their first hour (Draft numbers): short steps that finish on
 * their own the moment the player does the thing (no running back to hand in), each with an arrow on the HUD and a
 * small reward, ending at the Naga's gate so players see the first boss but are pointed to the story that readies
 * them for it. Like the guided first quests of WoW, Guild Wars 2 or Hypixel SkyBlock's objectives.
 */
public final class StarterSteps {
    private StarterSteps() {}

    /** What finishes a step. */
    public enum Kind { CLASS, SKILL, HUNT, BOUNTY, STORY, SCOUT_GATE }

    /**
     * @param text the HUD line, an instruction ("Pick a class at the Class Master")
     * @param done what the chat says when it finishes
     * @param coins reward coins
     * @param item reward item id, or "" for none
     */
    public record Step(String id, Kind kind, String text, String done, int coins, String item, int itemCount) {}

    /** Monsters to hunt for the HUNT step. */
    public static final int HUNT_KILLS = 5;
    /** How close (blocks) the player has to get to the Naga's gate to scout it. */
    public static final int SCOUT_RADIUS = 14;
    /** The boss whose gate the path ends at, and the story quest that leads to it. */
    public static final String FIRST_BOSS = "naga";
    public static final String FIRST_STORY = "venom_tracks";

    public static final List<Step> STEPS = List.of(
            new Step("class", Kind.CLASS, "Pick a class at the Class Master",
                    "You picked a class", 15, "", 0),
            new Step("skill", Kind.SKILL, "Learn your first skill (free) at the Class Master",
                    "First skill learned. Use it with Z", 15, "", 0),
            new Step("hunt", Kind.HUNT, "Hunt " + HUNT_KILLS + " monsters outside the town walls",
                    "Monsters hunted", 25, "minecraft:cooked_beef", 8),
            new Step("bounty", Kind.BOUNTY, "Take a bounty from the Bounty Master in the market",
                    "Bounty taken. Bounties pay coins again and again", 15, "", 0),
            new Step("story", Kind.STORY, "Ask the Tavern Keeper for the story quest",
                    "Story started. It leads to the Naga, step by step", 15, "", 0),
            new Step("scout", Kind.SCOUT_GATE, "Scout the Naga's gate (look, don't go in yet)",
                    "You found the Naga's gate. Fast travel there is unlocked", 40, "minecraft:golden_apple", 1));

    /** "Getting started 3/6". */
    public static String title(int step) {
        return "Getting started " + Math.min(step + 1, STEPS.size()) + "/" + STEPS.size();
    }

    /** "25 coins + 8 Cooked Beef" style reward line; {@code itemName} is the item's display name. */
    public static String reward(Step s, String itemName) {
        StringBuilder sb = new StringBuilder();
        if (s.coins() > 0) sb.append(s.coins()).append(" coins");
        if (!s.item().isEmpty() && s.itemCount() > 0) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(s.itemCount() > 1 ? s.itemCount() + " " : "").append(itemName);
        }
        return sb.toString();
    }

    /** Total coins the whole path pays. */
    public static int totalCoins() {
        return STEPS.stream().mapToInt(Step::coins).sum();
    }

    /**
     * The step a player is on after finishing every step that is already done, starting at {@code step}.
     * {@code done} says whether step i's condition holds right now.
     */
    public static int advance(int step, java.util.function.IntPredicate done) {
        while (step < STEPS.size() && done.test(step)) step++;
        return step;
    }
}
