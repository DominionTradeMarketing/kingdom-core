package com.dominiontrademarketing.kingdomcore.mining;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;

import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Mining blocks and items: six gem ores (stone and deepslate), Silver and Deepsteel ores, the four gem qualities and
 * the raw and smelted metals. Ore textures are an overlay on the stone or deepslate of the active resource pack, so
 * they match whatever texture pack the server sends (models/block/ore_overlay.json).
 * Where ores spawn: worldgen/ and neoforge/biome_modifier/mining_*.json. Prices: kingdom_settings/mining.json.
 */
public final class MiningContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(KingdomCore.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);

    /** Every ore block (stone and deepslate kinds), in display order. */
    public static final Map<String, DeferredBlock<Block>> ORES = new LinkedHashMap<>();
    /** Every gem item, by item id path ("rough_ruby"). */
    public static final Map<String, DeferredItem<Item>> GEMS = new LinkedHashMap<>();
    /** Raw and smelted metals. */
    public static final DeferredItem<Item> RAW_SILVER = ITEMS.registerSimpleItem("raw_silver");
    public static final DeferredItem<Item> SILVER_INGOT = ITEMS.registerSimpleItem("silver_ingot");
    public static final DeferredItem<Item> RAW_DEEPSTEEL = ITEMS.registerSimpleItem("raw_deepsteel");
    public static final DeferredItem<Item> DEEPSTEEL_INGOT = ITEMS.registerSimpleItem("deepsteel_ingot",
            new Item.Properties().rarity(Rarity.UNCOMMON));

    /** A rock with a hollow full of crystals: the Jeweler cracks it for a surprise (mining/MiningPerks drops it). */
    public static final DeferredItem<Item> GEODE = ITEMS.registerSimpleItem("geode", new Item.Properties().rarity(Rarity.UNCOMMON));

    private static final List<DeferredItem<? extends Item>> BLOCK_ITEMS = new ArrayList<>();

    static {
        for (String gem : MiningSettings.GEMS) {
            ore(gem + "_ore", false, true);
            ore("deepslate_" + gem + "_ore", true, true);
        }
        ore("silver_ore", false, false);
        ore("deepslate_silver_ore", true, false);
        ore("deepsteel_ore", true, false);
        for (String gem : MiningSettings.GEMS) {
            for (String q : MiningSettings.QUALITIES) {
                Rarity rarity = switch (q) {
                    case "polished" -> Rarity.UNCOMMON;
                    case "flawless" -> Rarity.RARE;
                    case "royal" -> Rarity.EPIC;
                    default -> Rarity.COMMON;
                };
                GEMS.put(q + "_" + gem, ITEMS.registerSimpleItem(q + "_" + gem, new Item.Properties().rarity(rarity)));
            }
        }
    }

    private static void ore(String id, boolean deepslate, boolean gem) {
        BlockBehaviour.Properties props = BlockBehaviour.Properties.ofFullCopy(deepslate ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE);
        if (deepslate) props = props.sound(SoundType.DEEPSLATE);
        // gem ores give experience like diamond ore; metal ores give none (they smelt for it, like iron)
        BlockBehaviour.Properties p = props;
        DeferredBlock<Block> block = BLOCKS.register(id, () -> new DropExperienceBlock(gem ? UniformInt.of(3, 7) : ConstantInt.of(0), p));
        ORES.put(id, block);
        BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem(block));
    }

    private MiningContent() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(MiningContent::onCreativeTabs);
        Gemforged.registerContent(modBus);
        com.dominiontrademarketing.kingdomcore.accessory.Accessories.register(modBus);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS) BLOCK_ITEMS.forEach(b -> event.accept(b.get()));
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            GEMS.values().forEach(g -> event.accept(g.get()));
            event.accept(RAW_SILVER.get());
            event.accept(SILVER_INGOT.get());
            event.accept(RAW_DEEPSTEEL.get());
            event.accept(DEEPSTEEL_INGOT.get());
            event.accept(GEODE.get());
        }
    }
}
