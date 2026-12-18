package com.dominiontrademarketing.kingdomcore.accessory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.AccessorySettings;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Accessory items. Ids must match kingdom_settings/accessories.json and tools/mining/make_accessories.py.
 * Gem rings and the Valor Amulet keep their quality / tier in custom data and show their stat as lore, written by the
 * server when they are made or upgraded (see {@link Accessories#describe}).
 */
public final class AccessoryItems {
    private AccessoryItems() {}

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);

    /** Kind of accessory, for tooltips. */
    enum Kind { CLASS_RING, GEM_RING, AMULET, CHARM }

    public static final List<String> CLASS_RINGS = List.of("warlords_band", "nightglass_loop", "galeseeker_ring", "stormcore_ring", "wardens_seal");
    public static final List<String> CHARMS = List.of("misers_charm", "prospectors_charm", "herbalists_charm", "riders_charm", "hunters_charm");

    /** Every accessory item by id path. */
    public static final Map<String, DeferredItem<Item>> ALL = new LinkedHashMap<>();
    /** Gem rings by gem ("ruby" -> ruby_ring). */
    public static final Map<String, DeferredItem<Item>> GEM_RINGS = new LinkedHashMap<>();
    public static final DeferredItem<Item> VALOR_AMULET;

    static {
        for (String id : CLASS_RINGS) add(id, Kind.CLASS_RING, Rarity.RARE);
        for (String gem : MiningSettings.GEMS) GEM_RINGS.put(gem, add(gem + "_ring", Kind.GEM_RING, Rarity.UNCOMMON));
        VALOR_AMULET = add("valor_amulet", Kind.AMULET, Rarity.UNCOMMON);
        for (String id : CHARMS) add(id, Kind.CHARM, Rarity.UNCOMMON);
    }

    private static DeferredItem<Item> add(String id, Kind kind, Rarity rarity) {
        DeferredItem<Item> item = ITEMS.register(id, () -> new AccessoryItem(id, kind, rarity));
        ALL.put(id, item);
        return item;
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }

    /** One accessory: unstackable, with where it goes and (for class rings and charms) what it does. */
    static final class AccessoryItem extends Item {
        private final String id;
        private final Kind kind;

        AccessoryItem(String id, Kind kind, Rarity rarity) {
            super(new Item.Properties().stacksTo(1).rarity(rarity));
            this.id = id;
            this.kind = kind;
        }

        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            AccessorySettings s = Accessories.settings();
            switch (kind) {
                case CLASS_RING -> {
                    AccessorySettings.ClassRing r = s.classRingByItem(KingdomCore.MODID + ":" + id);
                    if (r != null) {
                        String cls = r.classId().isEmpty() ? "" : r.classId().substring(0, 1).toUpperCase() + r.classId().substring(1);
                        lines.add(Component.literal(cls + " ring · only works for a " + cls).withStyle(ChatFormatting.GRAY));
                        lines.add(Component.literal(r.text()).withStyle(ChatFormatting.GOLD));
                    }
                    lines.add(Component.literal("Ring slot").withStyle(ChatFormatting.DARK_GRAY));
                }
                case GEM_RING -> lines.add(Component.literal("Ring slot · the Jeweler upgrades its gem").withStyle(ChatFormatting.DARK_GRAY));
                case AMULET -> lines.add(Component.literal("Amulet slot · the Blacksmith raises its tier").withStyle(ChatFormatting.DARK_GRAY));
                case CHARM -> {
                    AccessorySettings.Charm c = s.charms().get(id);
                    if (c != null) lines.add(Component.literal(c.text()).withStyle(ChatFormatting.GOLD));
                    lines.add(Component.literal("Charm slot · swap charms for what you're doing").withStyle(ChatFormatting.DARK_GRAY));
                }
            }
        }
    }
}
