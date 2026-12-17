package com.dominiontrademarketing.kingdomcore.qol;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Items for the quality-of-life features. */
public final class QolItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);

    /** The reward for finishing all of a day's contracts. */
    public static final DeferredItem<DailyChestItem> DAILY_CHEST = ITEMS.register("daily_chest",
            () -> new DailyChestItem(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)));

    private QolItems() {}

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }
}
