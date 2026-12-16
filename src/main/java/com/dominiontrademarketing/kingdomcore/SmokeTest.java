package com.dominiontrademarketing.kingdomcore;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.town.TownBuilder;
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
        check(failures, "tectonic loaded", ModList.get().isLoaded("tectonic"));
        check(failures, "regions_unexplored biomes in overworld", server.overworld().getChunkSource().getGenerator()
                .getBiomeSource().possibleBiomes().stream()
                .anyMatch(b -> b.unwrapKey().map(k -> k.location().getNamespace().equals("regions_unexplored")).orElse(false)));
        check(failures, "twilight_forest dimension", server.levelKeys().contains(TWILIGHT_FOREST));
        check(failures, "kingdom_core:dungeons dimension", server.getLevel(DungeonManager.DUNGEON_DIMENSION) != null);
        check(failures, "naga dungeon file", Definitions.dungeon("naga") != null);
        check(failures, "cleric quest file", Definitions.quests().containsKey("cleric"));
        check(failures, "bounties for the Bounty Master", Definitions.quests().values().stream().filter(q -> q.repeatable() && q.giver().equals("quest_board")).count() >= 5);
        check(failures, "cleric companion file", Definitions.companions().containsKey("cleric"));
        check(failures, "discord config template", java.nio.file.Files.exists(
                net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("kingdom_core-discord.json")));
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
        // Shops, bestiary and town NPC spots: every item, potion and icon must exist.
        check(failures, "market and alchemist shops", Definitions.shops().containsKey("market") && Definitions.shops().containsKey("alchemist"));
        List<String> badShop = new ArrayList<>();
        for (var shop : Definitions.shops().values()) {
            if (com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.byId(shop.npc()) == null) badShop.add(shop.id() + " npc " + shop.npc());
            for (var e : shop.entries()) {
                var stack = com.dominiontrademarketing.kingdomcore.shop.ShopItems.stack(e);
                if (stack.isEmpty()) badShop.add(shop.id() + " " + e.item());
                if (!e.potion().isEmpty() && net.minecraft.core.registries.BuiltInRegistries.POTION.getHolder(ResourceLocation.parse(e.potion())).isEmpty()) {
                    badShop.add(shop.id() + " " + e.potion());
                }
            }
        }
        KingdomCore.LOGGER.info("{}bad shop entries: {}", RESULT_PREFIX, badShop);
        check(failures, "every shop item exists", badShop.isEmpty());
        List<String> badBoss = new ArrayList<>();
        for (var b : Definitions.bestiary().values()) {
            if (!net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(b.icon()))) badBoss.add(b.id() + " icon " + b.icon());
            if (!net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(b.entity()))) badBoss.add(b.id() + " entity " + b.entity());
        }
        KingdomCore.LOGGER.info("{}bad bestiary entries: {}", RESULT_PREFIX, badBoss);
        check(failures, "8 bestiary bosses with real icons and entities", Definitions.bestiary().size() == 8 && badBoss.isEmpty());
        var spots = TownBuilder.loadMeta(server);
        List<String> noRole = new ArrayList<>();
        if (spots != null) {
            for (String spot : spots.npcs().keySet()) {
                if (com.dominiontrademarketing.kingdomcore.town.TownNpcSpots.roleForSpot(spot) == null) noRole.add(spot);
            }
        }
        check(failures, "every town NPC spot has a role " + noRole, spots != null && noRole.isEmpty());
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

        String town;
        try {
            town = townSelfTest(server);
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Town self test threw", e);
            town = "FAIL " + e;
        }
        KingdomCore.LOGGER.info("{}town: {}", RESULT_PREFIX, town);
        check(failures, "town tiles load and place", town.startsWith("OK"));
        var townMeta = com.dominiontrademarketing.kingdomcore.town.TownBuilder.loadMeta(server);
        java.util.List<String> badMobs = townMeta == null ? java.util.List.of("no town.json") : townMeta.mobs().stream()
                .map(com.dominiontrademarketing.kingdomcore.town.TownBuilder.MobSpot::type)
                .filter(t -> net.minecraft.world.entity.EntityType.byString(t).isEmpty()).distinct().toList();
        KingdomCore.LOGGER.info("{}town mobs={} unknown types={}", RESULT_PREFIX, townMeta == null ? 0 : townMeta.mobs().size(), badMobs);
        check(failures, "town townsfolk and animals", townMeta != null && townMeta.mobs().size() > 40 && badMobs.isEmpty());
        String full;
        try {
            full = com.dominiontrademarketing.kingdomcore.town.TownCheck.run(server, new net.minecraft.core.BlockPos(-300_000, 230, -300_000));
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Town check threw", e);
            full = "FAIL " + e;
        }
        KingdomCore.LOGGER.info("{}town check: {}", RESULT_PREFIX, full);
        check(failures, "every town block placed and supported", full.startsWith("OK"));

        boolean pass = failures.isEmpty();
        if (!pass) KingdomCore.LOGGER.error("{}failed checks: {}", RESULT_PREFIX, failures);
        KingdomCore.LOGGER.info("{}{}", RESULT_PREFIX, pass ? "PASS" : "FAIL");

        server.halt(false);
    }

    /** Loads every town tile and places the gate tile far away in the overworld, then looks for its blocks. */
    private static String townSelfTest(MinecraftServer server) {
        TownBuilder.Meta meta = TownBuilder.loadMeta(server);
        if (meta == null) return "FAIL no town.json";
        var level = server.overworld();
        int blocks = 0;
        for (TownBuilder.Tile t : meta.tiles()) {
            var tpl = TownBuilder.tile(level, t);
            if (tpl.isEmpty() || tpl.get().getSize().getX() == 0) return "FAIL tile " + t.name();
        }
        TownBuilder.Tile gate = meta.tiles().stream().filter(t -> t.name().equals("tile_3_5")).findFirst().orElse(null);
        if (gate == null) return "FAIL no gate tile";
        net.minecraft.core.BlockPos origin = new net.minecraft.core.BlockPos(200_000, 80, 200_000);
        if (!TownBuilder.placeTile(level, meta, gate, origin)) return "FAIL place";
        net.minecraft.core.BlockPos.MutableBlockPos m = new net.minecraft.core.BlockPos.MutableBlockPos();
        java.util.Map<String, Integer> seen = new java.util.TreeMap<>();
        for (int x = 0; x < 50; x++) {
            for (int z = 0; z < 50; z++) {
                for (int y = 0; y < 40; y++) {
                    m.set(origin.getX() + gate.x() + x, origin.getY() + y, origin.getZ() + gate.z() + z);
                    var s = level.getBlockState(m);
                    if (!s.isAir()) {
                        blocks++;
                        seen.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath(), 1, Integer::sum);
                    }
                }
            }
        }
        boolean ok = blocks > 12_000 && seen.getOrDefault("deepslate_bricks", 0) > 300 && seen.containsKey("dark_oak_stairs");
        return (ok ? "OK" : "FAIL") + " tiles=" + meta.tiles().size() + " npcs=" + meta.npcs().keySet() + " gateBlocks=" + blocks
                + " deepslate_bricks=" + seen.getOrDefault("deepslate_bricks", 0) + " kinds=" + seen.size();
    }

    private static void check(List<String> failures, String name, boolean ok) {
        KingdomCore.LOGGER.info("{}{}={}", RESULT_PREFIX, name, ok);
        if (!ok) failures.add(name);
    }
}
