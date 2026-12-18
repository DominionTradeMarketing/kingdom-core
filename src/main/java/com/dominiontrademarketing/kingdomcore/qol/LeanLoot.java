package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Lean loot (person 2026-12-18: "a lot of stuff I pick up literally has no use"). Every pickup should craft gear, feed a
 * quest or kingdom, heal, or be coins. The cuts themselves are data: enemy, Wild Cache, Daily Chest and world event loot
 * tables no longer hold the items in {@link #CUT}, and enemies whose trophy was cut pay economy.json kill_coin_bonus
 * instead. Code here covers what data can't:
 * <ul>
 * <li>No vanilla XP orbs anywhere: enchanting is gone and the player Level has its own XP, so the green number did
 * nothing. Experience a player already has still goes into their grave and back (Graves gives it directly).</li>
 * <li>Chickens don't lay eggs on the ground (kingdom farms still produce eggs into the clan stores).</li>
 * <li>Twilight Forest critter blocks (fireflies, cicadas, moonworms; fireflies light the dungeon arena walls) drop
 * nothing when broken: data/twilightforest/loot_table/blocks/{firefly,cicada,moonworm}.json.</li>
 * <li>Decorative plants and crystals (flowers, Regions Unexplored shrubs, branches, vines, grasses, leaf litter,
 * prismarite...) drop nothing unless broken with shears (card 2026-12-18 09:10 UTC): block tag
 * #kingdom_core:shears_only_decor. Vanilla short/tall grass and ferns are left alone: they are where seeds come from.</li>
 * </ul>
 * Items already in bags keep working and still sell to the Market Trader. See docs/lean-loot.md.
 */
public final class LeanLoot {
    /** Items no kingdom_core loot table may drop any more (boot check). */
    public static final Set<String> CUT = Set.of(
            // trophies with no recipe, quest or kingdom use
            "kingdom_core:banshee_veil", "kingdom_core:burrower_fang", "kingdom_core:crone_brew", "kingdom_core:cursed_wrap",
            "kingdom_core:goblin_trinket", "kingdom_core:harpy_feather", "kingdom_core:sand_gel", "kingdom_core:scorpion_stinger",
            "kingdom_core:thorn_hide", "kingdom_core:wisp_essence", "kingdom_core:troll_tooth", "kingdom_core:manor_key",
            // filler enemies used to drop
            "minecraft:snowball", "minecraft:sand", "minecraft:cobblestone", "minecraft:mud", "minecraft:clay_ball",
            "minecraft:moss_block", "minecraft:stick", "minecraft:red_mushroom", "minecraft:packed_ice",
            "minecraft:rotten_flesh", "minecraft:glass_bottle",
            // chest junk
            "minecraft:torch", "minecraft:map", "minecraft:compass", "minecraft:spyglass", "minecraft:cobweb", "minecraft:candle",
            "minecraft:lead", "minecraft:name_tag", "minecraft:leather_boots", "minecraft:bow", "minecraft:iron_sword",
            "minecraft:diamond_sword", "minecraft:iron_horse_armor", "minecraft:saddle", "minecraft:book",
            "minecraft:honey_bottle", "minecraft:experience_bottle", "minecraft:emerald", "minecraft:rabbit_hide");

    /** Ticks a chicken waits before laying, put back whenever it gets close (vanilla lays at 0). */
    private static final int NO_EGG = 6000;

    private LeanLoot() {}

    /** Decorative plants and crystals that only drop with shears. */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> SHEARS_ONLY =
            net.minecraft.tags.TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "shears_only_decor"));

    /** economy.json "kill_coin_bonus": entity id -> extra kill coins (enemies whose trophy drop was cut). */
    private static volatile Map<String, Integer> killBonus = Map.of();

    /** Extra coins a kill of this entity id pays (0 if none). */
    public static int killBonus(String entityId) {
        return killBonus.getOrDefault(entityId, 0);
    }

    /** Reads kill_coin_bonus from kingdom_settings/economy.json (kept out of EconomySettings so other PRs can change that freely). */
    static void onReload(net.neoforged.neoforge.event.AddReloadListenerEvent event) {
        event.addListener(new net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener(new com.google.gson.Gson(), "kingdom_settings") {
            @Override
            protected void apply(Map<ResourceLocation, com.google.gson.JsonElement> files,
                    net.minecraft.server.packs.resources.ResourceManager manager, net.minecraft.util.profiling.ProfilerFiller profiler) {
                Map<String, Integer> out = new HashMap<>();
                files.forEach((id, json) -> {
                    if (!id.getPath().equals("economy") || !json.isJsonObject()) return;
                    var o = json.getAsJsonObject();
                    if (!o.has("kill_coin_bonus") || !o.get("kill_coin_bonus").isJsonObject()) return;
                    for (var e : o.getAsJsonObject("kill_coin_bonus").entrySet()) {
                        if (e.getKey().startsWith("_") || !e.getValue().isJsonPrimitive()) continue;
                        try {
                            out.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
                        } catch (RuntimeException ex) {
                            KingdomCore.LOGGER.error("Bad kill_coin_bonus entry {}: {}", e.getKey(), ex.getMessage());
                        }
                    }
                });
                killBonus = Map.copyOf(out);
            }
        });
    }

    public static void register(IEventBus bus) {
        bus.addListener(LeanLoot::onReload);
        bus.addListener(LeanLoot::onJoin);
        bus.addListener(LeanLoot::onEntityTick);
        bus.addListener(LeanLoot::onBlockDrops);
    }

    static void onBlockDrops(net.neoforged.neoforge.event.level.BlockDropsEvent event) {
        if (!keepsDrops(event.getState(), event.getTool())) event.getDrops().clear();
    }

    /** False for a decorative plant or crystal broken without shears. */
    public static boolean keepsDrops(net.minecraft.world.level.block.state.BlockState state, ItemStack tool) {
        return !state.is(SHEARS_ONLY) || (tool != null && tool.is(net.minecraft.world.item.Items.SHEARS));
    }

    /** Vanilla XP orbs never enter a world (kills, ores, furnaces, breeding, fishing, thrown bottles). */
    static void onJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ExperienceOrb && !event.getLevel().isClientSide()) event.setCanceled(true);
    }

    static void onEntityTick(EntityTickEvent.Pre event) {
        if (event.getEntity() instanceof Chicken chicken && !chicken.level().isClientSide()) holdEgg(chicken);
    }

    static void holdEgg(Chicken chicken) {
        if (chicken.eggTime < 100) chicken.eggTime = NO_EGG;
    }

    private static final List<String> GEMS = List.of("ruby", "sapphire", "topaz", "jade", "onyx", "moonstone");

    /**
     * The Daily Chest's loot with every {@link #CUT} item turned into 1-2 rough gems. Done in code, not in the loot table,
     * because the vanilla-cuts PR rewrites the same file.
     */
    public static List<ItemStack> swap(List<ItemStack> loot, net.minecraft.util.RandomSource random) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : loot) {
            if (s.isEmpty()) continue;
            if (!CUT.contains(BuiltInRegistries.ITEM.getKey(s.getItem()).toString())) {
                out.add(s);
                continue;
            }
            var gem = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "rough_" + GEMS.get(random.nextInt(GEMS.size()))));
            out.add(new ItemStack(gem, 1 + random.nextInt(2)));
        }
        return out;
    }

    /** Boot check: no orbs, no eggs, and no kingdom_core loot table rolls a cut item. */
    public static String selfTest(ServerLevel level, ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        ExperienceOrb orb = new ExperienceOrb(level, hero.getX(), hero.getY(), hero.getZ(), 7);
        EntityJoinLevelEvent join = new EntityJoinLevelEvent(orb, level, false);
        onJoin(join);
        if (!join.isCanceled()) bad.add("an XP orb was let into the world");

        Chicken chicken = EntityType.CHICKEN.create(level);
        if (chicken == null) {
            bad.add("no chicken");
        } else {
            chicken.eggTime = 1;
            holdEgg(chicken);
            if (chicken.eggTime < 100) bad.add("chicken still about to lay an egg");
            chicken.discard();
        }

        for (String id : CUT) {
            if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id))) bad.add("cut item " + id + " isn't a real item (typo?)");
        }

        int tables = 0, rolls = 0;
        var registry = level.getServer().reloadableRegistries();
        for (ResourceLocation id : registry.getKeys(Registries.LOOT_TABLE)) {
            if (!id.getNamespace().equals(KingdomCore.MODID)) continue;
            String path = id.getPath();
            boolean entity = path.startsWith("entities/");
            if (!entity && !path.startsWith("wild/") && !path.startsWith("gameplay/")) continue;
            LootTable table = registry.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
            tables++;
            for (int i = 0; i < 40; i++) {
                List<ItemStack> got;
                try {
                    got = table.getRandomItems(params(level, hero, entity));
                    if (path.equals("gameplay/daily_chest")) got = swap(got, hero.getRandom());
                } catch (RuntimeException e) {
                    bad.add(path + " can't roll: " + e.getMessage());
                    break;
                }
                rolls++;
                for (ItemStack s : got) {
                    String item = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
                    if (CUT.contains(item)) {
                        bad.add(path + " still drops " + item);
                        i = 40;
                        break;
                    }
                }
            }
        }
        if (tables < 50) bad.add("only " + tables + " kingdom_core loot tables checked");

        // decorative plants and crystals: nothing by hand, the block itself with shears
        var poppy = net.minecraft.world.level.block.Blocks.POPPY.defaultBlockState();
        if (!poppy.is(SHEARS_ONLY)) bad.add("poppy isn't in #kingdom_core:shears_only_decor");
        if (keepsDrops(poppy, ItemStack.EMPTY)) bad.add("a poppy broken by hand still drops");
        if (!keepsDrops(poppy, new ItemStack(net.minecraft.world.item.Items.SHEARS))) bad.add("shears don't collect a poppy");
        if (!keepsDrops(net.minecraft.world.level.block.Blocks.SHORT_GRASS.defaultBlockState(), ItemStack.EMPTY)) bad.add("grass lost its seeds");
        if (!keepsDrops(net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState(), ItemStack.EMPTY)) bad.add("logs stopped dropping");
        if (net.neoforged.fml.ModList.get().isLoaded("regions_unexplored")) {
            for (String id : List.of("hanging_prismarite", "oak_shrub", "maple_leaf_litter", "aster")) {
                var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("regions_unexplored", id));
                if (block.isEmpty()) bad.add("Regions Unexplored has no " + id);
                else if (!block.get().defaultBlockState().is(SHEARS_ONLY)) bad.add("regions_unexplored:" + id + " isn't shears-only");
            }
        }

        // Twilight Forest critter blocks (arena wall lights) drop nothing
        if (net.neoforged.fml.ModList.get().isLoaded("twilightforest")) {
            for (String critter : List.of("firefly", "cicada", "moonworm")) {
                LootTable table = registry.getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                        ResourceLocation.fromNamespaceAndPath("twilightforest", "blocks/" + critter)));
                try {
                    if (!table.getRandomItems(params(level, hero, false)).isEmpty()) bad.add("twilightforest " + critter + " still drops itself");
                } catch (RuntimeException e) {
                    bad.add("twilightforest " + critter + " loot not overridden (" + e.getMessage() + ")");
                }
            }
        }

        // enemies that lost their trophy pay its worth as coins
        for (String e : List.of("kingdom_core:wailing_banshee", "kingdom_core:thornling", "kingdom_core:sand_slime")) {
            if (killBonus(e) <= 0) bad.add(e + " has no kill coin bonus");
        }
        return bad.isEmpty() ? "OK " + tables + " tables, " + rolls + " rolls" : "FAIL " + bad.subList(0, Math.min(20, bad.size()));
    }

    private static LootParams params(ServerLevel level, ServerPlayer hero, boolean entity) {
        if (!entity) {
            return new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, hero.position())
                    .withParameter(LootContextParams.THIS_ENTITY, hero)
                    .create(LootContextParamSets.GIFT);
        }
        LivingEntity victim = hero;
        DamageSource source = level.damageSources().playerAttack(hero);
        return new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, victim)
                .withParameter(LootContextParams.ORIGIN, hero.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, source)
                .withOptionalParameter(LootContextParams.ATTACKING_ENTITY, hero)
                .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, hero)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, hero)
                .create(LootContextParamSets.ENTITY);
    }
}
