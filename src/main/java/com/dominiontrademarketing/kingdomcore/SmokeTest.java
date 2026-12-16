package com.dominiontrademarketing.kingdomcore;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.skills.Passives;
import com.dominiontrademarketing.kingdomcore.skills.SkillRegistry;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Boot check used by CI (./gradlew runSmokeTestServer).
 * Only active when the JVM is started with -Dkingdom_core.smokeTest=true.
 * Once the server has fully started, it checks the mods, data files and dungeon setup,
 * logs PASS or FAIL and shuts the server down. This is not a play test.
 */
public final class SmokeTest {
    public static final String RESULT_PREFIX = "KINGDOM_CORE_SMOKE_TEST: ";

    private static final ResourceKey<Level> TWILIGHT_FOREST = ResourceKey.create(
            Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("twilightforest", "twilight_forest"));

    private SmokeTest() {}

    static boolean isEnabled() {
        return Boolean.getBoolean("kingdom_core.smokeTest");
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        List<String> failures = new ArrayList<>();

        check(failures, "kingdom_core loaded", ModList.get().isLoaded(KingdomCore.MODID));
        check(failures, "twilightforest loaded", ModList.get().isLoaded("twilightforest"));
        check(failures, "regions_unexplored loaded", ModList.get().isLoaded("regions_unexplored"));
        check(failures, "regions_unexplored biomes in overworld", server.overworld().getChunkSource().getGenerator()
                .getBiomeSource().possibleBiomes().stream()
                .anyMatch(b -> b.unwrapKey().map(k -> k.location().getNamespace().equals("regions_unexplored")).orElse(false)));
        check(failures, "twilight_forest dimension", server.levelKeys().contains(TWILIGHT_FOREST));
        check(failures, "kingdom_core:dungeons dimension", server.getLevel(DungeonManager.DUNGEON_DIMENSION) != null);
        check(failures, "naga dungeon file", Definitions.dungeon("naga") != null);
        check(failures, "cleric quest file", Definitions.quests().containsKey("cleric"));
        check(failures, "cleric companion file", Definitions.companions().containsKey("cleric"));
        check(failures, "5 classes", Definitions.classes().size() == 5);
        List<String> missing = new ArrayList<>();
        for (var cls : Definitions.classes().values()) {
            for (var skill : cls.skills()) {
                String key = skill.key(cls.id());
                boolean known = skill.active() ? SkillRegistry.active(key) != null : Passives.KNOWN.contains(key);
                if (!known) missing.add(key);
            }
        }
        KingdomCore.LOGGER.info("{}skills without code: {}", RESULT_PREFIX, missing);
        check(failures, "every skill has code", missing.isEmpty());
        check(failures, "npc entity", ModEntities.NPC.get().create(server.overworld()) != null);
        check(failures, "companion entity", ModEntities.COMPANION.get().create(server.overworld()) != null);
        check(failures, "progress_naga advancement", server.getAdvancements().get(ResourceLocation.parse("twilightforest:progress_naga")) != null);

        String arena;
        try {
            arena = DungeonManager.selfTest(server, "naga");
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Arena self test threw", e);
            arena = "FAIL " + e;
        }
        KingdomCore.LOGGER.info("{}arena: {}", RESULT_PREFIX, arena);
        check(failures, "naga arena and spawn", arena.startsWith("OK"));

        boolean pass = failures.isEmpty();
        if (!pass) KingdomCore.LOGGER.error("{}failed checks: {}", RESULT_PREFIX, failures);
        KingdomCore.LOGGER.info("{}{}", RESULT_PREFIX, pass ? "PASS" : "FAIL");

        server.halt(false);
    }

    private static void check(List<String> failures, String name, boolean ok) {
        KingdomCore.LOGGER.info("{}{}={}", RESULT_PREFIX, name, ok);
        if (!ok) failures.add(name);
    }
}
