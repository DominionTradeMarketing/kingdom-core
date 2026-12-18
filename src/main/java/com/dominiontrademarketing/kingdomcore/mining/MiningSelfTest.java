package com.dominiontrademarketing.kingdomcore.mining;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.storage.loot.LootTable;

/** Boot check for mining: every ore and item is real, has a loot table, and spawns in the lands it should. */
public final class MiningSelfTest {
    private MiningSelfTest() {}

    /** Ore feature to a biome it must spawn in, and one it must not (null: spawns everywhere). */
    private static final Map<String, String[]> WHERE = Map.of(
            "ruby", new String[] {"minecraft:desert", "minecraft:plains"},
            "sapphire", new String[] {"minecraft:snowy_plains", "minecraft:desert"},
            "topaz", new String[] {"minecraft:plains", "minecraft:jungle"},
            "jade", new String[] {"minecraft:jungle", "minecraft:desert"},
            "onyx", new String[] {"minecraft:plains", null},
            "moonstone", new String[] {"minecraft:jagged_peaks", "minecraft:plains"},
            "silver", new String[] {"minecraft:plains", null},
            "deepsteel", new String[] {"minecraft:desert", null});

    /** Returns problems, empty when fine. */
    public static List<String> check(MinecraftServer server) {
        List<String> bad = new ArrayList<>();
        if (MiningContent.ORES.size() != 15) bad.add(MiningContent.ORES.size() + " ore blocks, expected 15");
        if (MiningContent.GEMS.size() != 24) bad.add(MiningContent.GEMS.size() + " gem items, expected 24");
        for (var e : MiningContent.ORES.entrySet()) {
            Block b = e.getValue().get();
            if (b == Blocks.AIR) bad.add("ore " + e.getKey() + " isn't registered");
            if (b.asItem() == Items.AIR) bad.add("ore " + e.getKey() + " has no item");
            ResourceKey<LootTable> key = b.getLootTable();
            if (server.reloadableRegistries().getLootTable(key) == LootTable.EMPTY) bad.add("ore " + e.getKey() + " has no loot table");
            if (!b.defaultBlockState().is(net.minecraft.tags.BlockTags.MINEABLE_WITH_PICKAXE)) bad.add("ore " + e.getKey() + " can't be mined with a pickaxe");
        }
        for (var e : MiningContent.GEMS.entrySet()) {
            Item i = e.getValue().get();
            if (!i.getDefaultInstance().is(com.dominiontrademarketing.kingdomcore.qol.Pouch.POUCH)) bad.add(e.getKey() + " doesn't go in the pouch");
        }
        Registry<PlacedFeature> placed = server.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        int step = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
        for (var e : WHERE.entrySet()) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "ore_" + e.getKey());
            Holder<PlacedFeature> feature = placed.getHolder(ResourceKey.create(Registries.PLACED_FEATURE, id)).orElse(null);
            if (feature == null) {
                bad.add("no placed feature " + id);
                continue;
            }
            String yes = e.getValue()[0], no = e.getValue()[1];
            if (!spawnsIn(biomes, yes, feature, step)) bad.add(e.getKey() + " ore doesn't spawn in " + yes);
            if (no != null && spawnsIn(biomes, no, feature, step)) bad.add(e.getKey() + " ore spawns in " + no + " too");
        }
        return bad;
    }

    private static boolean spawnsIn(Registry<Biome> biomes, String biome, Holder<PlacedFeature> feature, int step) {
        Biome b = biomes.get(ResourceLocation.parse(biome));
        if (b == null) return false;
        List<HolderSet<PlacedFeature>> steps = b.getGenerationSettings().features();
        return steps.size() > step && steps.get(step).contains(feature);
    }
}
