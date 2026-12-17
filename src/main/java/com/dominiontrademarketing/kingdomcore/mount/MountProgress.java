package com.dominiontrademarketing.kingdomcore.mount;

import java.util.List;

import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Mount levels (from blocks ridden on that mount) and the stat bonuses from levels and Stable upgrades. Bonuses are
 * small on purpose: riding a favourite mount should feel rewarding, never required.
 */
public final class MountProgress {
    private MountProgress() {}

    /** Level 1..max for this many blocks ridden. */
    public static int level(long blocks, MountSettings s) {
        List<Integer> steps = s.levelBlocks();
        int level = 1;
        for (int i = 1; i < steps.size(); i++) if (blocks >= steps.get(i)) level = i + 1;
        return level;
    }

    /** Blocks needed for the next level, or -1 at the top level. */
    public static long nextLevelAt(long blocks, MountSettings s) {
        int level = level(blocks, s);
        return level >= s.maxLevel() ? -1 : s.levelBlocks().get(level);
    }

    public static double speed(MountDefinition def, int level, int horseshoes, MountSettings s) {
        return def.speed() * (1 + (level - 1) * s.levelSpeed() + horseshoes * s.horseshoeSpeed());
    }

    public static double health(MountDefinition def, int level, MountSettings s) {
        return def.health() + (level - 1) * s.levelHealth();
    }

    public static double armor(MountDefinition def, int barding, MountSettings s) {
        return def.armor() + barding * s.bardingArmor();
    }

    /** Sets the mount's speed, health and armor from its level and the owner's upgrades. Keeps its health fraction. */
    static void apply(MountEntity mount, MountDefinition def, MountData.Stable stable) {
        MountSettings s = Mounts.settings();
        int level = level(stable.ridden(def), s);
        float fraction = mount.getMaxHealth() > 0 ? mount.getHealth() / mount.getMaxHealth() : 1f;
        mount.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(speed(def, level, stable.upgrade(MountUpgrade.HORSESHOES), s));
        mount.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health(def, level, s));
        mount.getAttribute(Attributes.ARMOR).setBaseValue(armor(def, stable.upgrade(MountUpgrade.BARDING), s));
        mount.setHealth(Math.max(1f, fraction * mount.getMaxHealth()));
    }

    /** "Lv 3 · 820/1500 blocks" or "Lv 10 (max)". */
    public static String levelText(MountDefinition def, MountData.Stable stable) {
        MountSettings s = Mounts.settings();
        long blocks = stable.ridden(def);
        int level = level(blocks, s);
        long next = nextLevelAt(blocks, s);
        return next < 0 ? "Lv " + level + " (max)" : "Lv " + level + " · " + blocks + "/" + next + " blocks";
    }
}
