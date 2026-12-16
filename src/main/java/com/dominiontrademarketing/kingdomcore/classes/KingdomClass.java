package com.dominiontrademarketing.kingdomcore.classes;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

/**
 * The five classes. Only movesets and abilities are class exclusive; there are no gear restrictions.
 * Step 2 builds the Warrior. The others are listed so players can see what's coming.
 */
public enum KingdomClass {
    WARRIOR("Warrior", "Melee damage", true, List.of(
            new Ability("charge", "Charge", 8),
            new Ability("cleave", "Cleave", 6),
            new Ability("war_cry", "War Cry", 30),
            new Ability("rage", "Rage", 45))),
    ASSASSIN("Assassin", "Burst, mobility", false, List.of()),
    ARCHER("Archer", "Ranged", false, List.of()),
    BASTION("Bastion", "Tank, support", false, List.of()),
    MAGE("Mage", "Area damage", false, List.of());

    /** One ability: its key for cooldowns, display name, and cooldown in seconds. */
    public record Ability(String id, String name, int cooldownSeconds) {}

    private final String displayName;
    private final String role;
    private final boolean available;
    private final List<Ability> abilities;

    KingdomClass(String displayName, String role, boolean available, List<Ability> abilities) {
        this.displayName = displayName;
        this.role = role;
        this.available = available;
        this.abilities = abilities;
    }

    public String id() { return name().toLowerCase(Locale.ROOT); }
    public String displayName() { return displayName; }
    public String role() { return role; }
    /** False for classes that are not built yet. */
    public boolean available() { return available; }
    public List<Ability> abilities() { return abilities; }

    @Nullable
    public static KingdomClass byId(String id) {
        for (KingdomClass c : values()) {
            if (c.id().equals(id)) return c;
        }
        return null;
    }
}
