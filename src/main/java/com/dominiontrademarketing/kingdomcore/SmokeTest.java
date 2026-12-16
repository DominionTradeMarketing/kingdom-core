package com.dominiontrademarketing.kingdomcore;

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
 * Once the server has fully started, it logs PASS or FAIL and shuts the server down.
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

        boolean coreLoaded = ModList.get().isLoaded(KingdomCore.MODID);
        boolean tfLoaded = ModList.get().isLoaded("twilightforest");
        boolean tfDimension = server.levelKeys().contains(TWILIGHT_FOREST);

        KingdomCore.LOGGER.info("{}kingdom_core loaded={}, twilightforest loaded={}, twilight_forest dimension={}",
                RESULT_PREFIX, coreLoaded, tfLoaded, tfDimension);

        boolean pass = coreLoaded && tfLoaded && tfDimension;
        KingdomCore.LOGGER.info("{}{}", RESULT_PREFIX, pass ? "PASS" : "FAIL");

        server.halt(false);
    }
}
