package com.dominiontrademarketing.kingdomcore.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.item.SecretItems;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Enemy drops (crafting materials for the later gear pass) and a spawn egg for every enemy, for testing. */
public final class ModItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);

    /** Drop ids. Textures: textures/item/&lt;id&gt;.png (tools/enemies/make_enemies.py). */
    public static final List<String> DROPS = List.of(
            "elven_fletching", "warden_bark", "troll_hide", "troll_tooth", "bog_jelly", "shale_gel", "gloom_gel",
            "tainted_blood", "manor_key", "blood_vial", "nobles_signet", "wolf_pelt", "moonfang", "dusk_silk");

    /** Secret items from the rare bosses (not craftable, not in the creative tabs). */
    public static final List<String> SECRETS = List.of("tollbreaker_maul", "gelheart_chestplate", "crimson_kiss", "moonhide_hood");

    private static final List<DeferredItem<Item>> DROP_ITEMS = new ArrayList<>();
    private static final List<DeferredItem<DeferredSpawnEggItem>> EGGS = new ArrayList<>();

    static {
        for (String id : DROPS) DROP_ITEMS.add(ITEMS.registerSimpleItem(id));
        egg("greenwood_archer", ModEnemies.GREENWOOD_ARCHER, 0x3f6a2a, 0xe8d070);
        egg("greenwood_warden", ModEnemies.GREENWOOD_WARDEN, 0x6a4a2a, 0xc8a040);
        egg("mossback_troll", ModEnemies.MOSSBACK_TROLL, 0x7a8070, 0x4a7a2a);
        egg("bog_slime", ModEnemies.BOG_SLIME, 0x5a7a2a, 0x22300e);
        egg("gloom_slime", ModEnemies.GLOOM_SLIME, 0x141018, 0xb040f0);
        egg("shale_slime", ModEnemies.SHALE_SLIME, 0x8a8a8a, 0x4a4a4a);
        egg("duskblade", ModEnemies.DUSKBLADE, 0x4a2a5e, 0x7af07a);
        egg("vampire_noble", ModEnemies.VAMPIRE_NOBLE, 0x8a1a22, 0xece4e0);
        egg("bloodthrall", ModEnemies.BLOODTHRALL, 0x7a7a72, 0xd02020);
        egg("werewolf", ModEnemies.WEREWOLF, 0x6a4a2a, 0x7a7a7a);
        egg("grimtooth", ModBosses.GRIMTOOTH, 0x5a6a50, 0x8a6a3a);
        egg("mother_gloam", ModBosses.MOTHER_GLOAM, 0x4a6a2a, 0x9ad060);
        egg("crimson_countess", ModBosses.CRIMSON_COUNTESS, 0x6a0a14, 0xf0e8e0);
        egg("pale_alpha", ModBosses.PALE_ALPHA, 0xd8dce0, 0x60d0f8);
        ITEMS.register("tollbreaker_maul", SecretItems.TollbreakerMaul::new);
        ITEMS.register("crimson_kiss", SecretItems.CrimsonKiss::new);
        ITEMS.register("gelheart_chestplate", SecretItems::gelheart);
        ITEMS.register("moonhide_hood", SecretItems::moonhide);
    }

    private ModItems() {}

    private static void egg(String id, Supplier<? extends EntityType<? extends Mob>> type, int base, int spots) {
        EGGS.add(ITEMS.register(id + "_spawn_egg", () -> new DeferredSpawnEggItem(type, base, spots, new Item.Properties())));
    }

    public static Item drop(String id) {
        return BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, id));
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        SecretItems.register(modBus);
        modBus.addListener(ModItems::onCreativeTabs);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) EGGS.forEach(e -> event.accept(e.get()));
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) DROP_ITEMS.forEach(e -> event.accept(e.get()));
    }
}
