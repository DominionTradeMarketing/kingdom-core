package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Set;

/**
 * Skill tree rules (Draft):
 * a tier opens once you own {@code skillsPerTier} skills from the tiers below it;
 * each tier has a coin cost; your very first skill (tier 1) is free.
 */
public final class SkillTree {
    public enum BuyCheck { OK, UNKNOWN, OWNED, TIER_LOCKED }

    /** Number of active slots (keys Z, X, C, V). */
    public static final int SLOTS = 4;

    private SkillTree() {}

    public static int ownedBelow(ClassDefinition def, Set<String> owned, int tier) {
        int n = 0;
        for (ClassDefinition.Skill s : def.skills()) {
            if (s.tier() < tier && owned.contains(s.id())) n++;
        }
        return n;
    }

    public static boolean tierOpen(ClassDefinition def, Set<String> owned, int tier, int skillsPerTier) {
        return ownedBelow(def, owned, tier) >= (tier - 1) * skillsPerTier;
    }

    public static BuyCheck check(ClassDefinition def, Set<String> owned, String skillId, int skillsPerTier) {
        ClassDefinition.Skill s = def.skill(skillId);
        if (s == null) return BuyCheck.UNKNOWN;
        if (owned.contains(skillId)) return BuyCheck.OWNED;
        if (!tierOpen(def, owned, s.tier(), skillsPerTier)) return BuyCheck.TIER_LOCKED;
        return BuyCheck.OK;
    }

    /** Coin cost of {@code skillId}. The first skill in a class's tree is free when it is tier 1. */
    public static int cost(ClassDefinition def, Set<String> owned, String skillId, int[] tierCosts) {
        ClassDefinition.Skill s = def.skill(skillId);
        if (s == null) return 0;
        if (owned.isEmpty() && s.tier() == 1) return 0;
        int i = Math.min(s.tier(), tierCosts.length) - 1;
        return i < 0 ? 0 : tierCosts[i];
    }

    /**
     * Puts an owned active skill in a slot. If it was already in another slot, the two swap.
     * @return true if it was equipped
     */
    public static boolean equip(ClassDefinition def, Set<String> owned, String[] slots, int slot, String skillId) {
        ClassDefinition.Skill s = def.skill(skillId);
        if (s == null || !s.active() || !owned.contains(skillId) || slot < 0 || slot >= slots.length) return false;
        for (int i = 0; i < slots.length; i++) {
            if (skillId.equals(slots[i])) slots[i] = slots[slot];
        }
        slots[slot] = skillId;
        return true;
    }

    /** Fills the first empty slot with a newly bought active skill. */
    public static void autoEquip(String[] slots, ClassDefinition.Skill skill) {
        if (!skill.active()) return;
        for (String s : slots) if (skill.id().equals(s)) return;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null || slots[i].isEmpty()) {
                slots[i] = skill.id();
                return;
            }
        }
    }
}
