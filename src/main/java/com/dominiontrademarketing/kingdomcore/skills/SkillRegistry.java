package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.server.level.ServerPlayer;

/**
 * Code behind each active skill, keyed "class:skill" (such as "warrior:charge"). Passives are in {@link Passives}.
 * The skill files in data/kingdom_core/kingdom_classes say which skills exist; this says what they do.
 */
public final class SkillRegistry {
    /** Runs a skill. Returns false if it couldn't be used (no target, for example), so no cooldown starts. */
    @FunctionalInterface
    public interface Active {
        boolean use(ServerPlayer player);
    }

    private static final Map<String, Active> ACTIVES = new HashMap<>();

    private SkillRegistry() {}

    public static void register(String key, Active active) {
        ACTIVES.put(key, active);
    }

    @Nullable
    public static Active active(String key) {
        return ACTIVES.get(key);
    }

    public static Set<String> activeKeys() {
        return ACTIVES.keySet();
    }

    public static void init() {
        WarriorSkills.register();
        AssassinSkills.register();
        ArcherSkills.register();
        BastionSkills.register();
        MageSkills.register();
        SpinOffSkills.register();
    }
}
