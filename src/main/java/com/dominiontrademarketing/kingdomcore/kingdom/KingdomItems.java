package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.GearMagicSettings;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Items made at kingdom stations: alloys (Forge), wards (Apothecary), ley crystals and runes (Enchanter's Altar)
 * and theme components (theme workshops). What runes and wards do is in kingdom_settings/gear_magic.json.
 * Textures: textures/item/&lt;id&gt;.png from tools/kingdom/make_items.py.
 */
public final class KingdomItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, KingdomCore.MODID);

    /** One alloy per clan tier, Camp to Crown. */
    public static final List<String> ALLOYS = List.of("naga_steel", "lichbound_silver", "hydrafire_bronze",
            "ghastglass_steel", "frostforged_steel", "crownmetal");
    /** Theme components, in theme order: Stone, Dread, Sylvan, Dwarven, Arcane. */
    public static final List<String> COMPONENTS = List.of("royal_seal", "soul_ash", "moonpetal", "brass_gear", "mana_crystal");
    public static final List<String> WARDS = List.of("poison_ward", "blight_ward", "shadow_ward", "blood_ward", "fire_ward", "frost_ward");
    public static final List<String> RUNES = List.of("rune_of_vigor", "rune_of_warding", "rune_of_swiftness",
            "rune_of_might", "rune_of_reach", "rune_of_fortune");

    private static final Map<String, String> MATERIAL_LORE = new LinkedHashMap<>();
    static {
        String[] tiers = {"Camp", "Outpost", "Keep", "Castle", "Citadel", "Crown"};
        for (int i = 0; i < ALLOYS.size(); i++) MATERIAL_LORE.put(ALLOYS.get(i), tiers[i] + " alloy: a clan Forge makes it, or the Blacksmith for a fee");
        String[] themes = {"Stone Castle", "Dread", "Sylvan", "Dwarven Forge", "Arcane"};
        for (int i = 0; i < COMPONENTS.size(); i++) MATERIAL_LORE.put(COMPONENTS.get(i), themes[i] + " component, made at the theme workshop");
        MATERIAL_LORE.put("ley_crystal", "Raw magic. Enchanter's Altars turn it into runes");
    }

    private static final List<DeferredItem<? extends Item>> ALL = new ArrayList<>();
    /** Ward id to its effect (the effect shows the ward's time left and does the blocking). */
    public static final Map<String, DeferredHolder<MobEffect, MobEffect>> WARD_EFFECTS = new LinkedHashMap<>();

    static {
        for (String id : MATERIAL_LORE.keySet()) {
            String lore = MATERIAL_LORE.get(id);
            Rarity rarity = id.equals("crownmetal") ? Rarity.EPIC : ALLOYS.contains(id) || COMPONENTS.contains(id) ? Rarity.UNCOMMON : Rarity.COMMON;
            ALL.add(ITEMS.register(id, () -> new LoreItem(new Item.Properties().rarity(rarity), lore)));
        }
        for (String id : WARDS) {
            WARD_EFFECTS.put(id, EFFECTS.register(id, () -> (MobEffect) new WardEffect(id)));
            ALL.add(ITEMS.register(id, () -> new WardItem(new Item.Properties().stacksTo(16), id)));
        }
        for (String id : RUNES) ALL.add(ITEMS.register(id, () -> new RuneItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE), id)));
    }

    /** Theme order for the per-theme looks of blueprints and Hearts (custom model data = index + 1). */
    public static final List<String> THEME_LOOKS = List.of("stone", "dread", "sylvan", "dwarven", "arcane");
    /** A building's blueprint scroll, dressed in its theme's colours (art kingdoms/concept/42). */
    public static final DeferredItem<Item> BLUEPRINT = ITEMS.register("blueprint", () -> new Item(new Item.Properties().stacksTo(1)));
    /** The Kingdom Heart's crystal: floats over the Heart block, in the Keep's theme (art kingdoms/concept/42). */
    public static final DeferredItem<Item> KINGDOM_HEART = ITEMS.register("kingdom_heart", () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    /** A clan's crest as a banner on its gates and Keep (shown by an item display; nobody holds one). Model number = the crest's place in Kingdoms.CRESTS + 1. */
    public static final DeferredItem<Item> CREST = ITEMS.register("crest", () -> new Item(new Item.Properties().stacksTo(1)));

    /** Model number for a theme's look (1-5; 1 for an unknown theme). */
    public static int look(String theme) {
        return Math.max(0, THEME_LOOKS.indexOf(theme)) + 1;
    }

    private KingdomItems() {}

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        EFFECTS.register(modBus);
        modBus.addListener(KingdomItems::onCreativeTabs);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) ALL.forEach(e -> event.accept(e.get()));
    }

    /** Every item id this class registers (kingdom_core:...). */
    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        ALL.forEach(e -> out.add(e.getId().toString()));
        return out;
    }

    // ------------------------------------------------------------ items

    static class LoreItem extends Item {
        private final String lore;

        LoreItem(Properties props, String lore) {
            super(props);
            this.lore = lore;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.literal(lore).withStyle(ChatFormatting.GRAY));
        }
    }

    /** A boss counter-potion. Drink it to get the ward effect for a few minutes. */
    static class WardItem extends Item {
        private final String ward;

        WardItem(Properties props, String ward) {
            super(props);
            this.ward = ward;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            return ItemUtils.startUsingInstantly(level, player, hand);
        }

        @Override
        public UseAnim getUseAnimation(ItemStack stack) {
            return UseAnim.DRINK;
        }

        @Override
        public int getUseDuration(ItemStack stack, LivingEntity entity) {
            return 32;
        }

        @Override
        public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            if (!level.isClientSide) drink(entity, ward);
            if (entity instanceof Player p && !p.getAbilities().instabuild) {
                stack.shrink(1);
                ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
                if (stack.isEmpty()) return bottle;
                if (!p.getInventory().add(bottle)) p.drop(bottle, false);
            }
            return stack;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            GearMagicSettings.Ward w = Definitions.gearMagic().wards().get(ward);
            if (w != null) tooltip.add(Component.literal(w.about() + " for " + w.minutes() + " minutes").withStyle(ChatFormatting.BLUE));
            tooltip.add(Component.literal("Kingdom Apothecary brew").withStyle(ChatFormatting.GRAY));
        }
    }

    /** Gives a ward: its effect, fire resistance for the fire ward, and clears what it blocks. */
    public static void drink(LivingEntity entity, String ward) {
        GearMagicSettings.Ward w = Definitions.gearMagic().wards().get(ward);
        int ticks = (w == null ? 8 : w.minutes()) * 60 * 20;
        DeferredHolder<MobEffect, MobEffect> effect = WARD_EFFECTS.get(ward);
        if (effect != null) entity.addEffect(new MobEffectInstance(effect, ticks, 0));
        if (w == null) return;
        if (w.fire()) entity.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, ticks, 0));
        for (String blocked : w.blocks()) {
            net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(blocked);
            if (id == null) continue;
            net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getHolder(id).ifPresent(entity::removeEffect);
        }
        if (w.thaw()) entity.setTicksFrozen(0);
        if (entity instanceof ServerPlayer sp) sp.displayClientMessage(Component.literal("Warded: " + (w.about().isEmpty() ? ward : w.about())).withStyle(ChatFormatting.AQUA), true);
    }

    /** A rune. Socket it into gear at an Enchanter's Altar. */
    static class RuneItem extends Item {
        private final String rune;

        RuneItem(Properties props, String rune) {
            super(props);
            this.rune = rune;
        }

        @Override
        public boolean isFoil(ItemStack stack) {
            return true;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            GearMagicSettings.Rune r = Definitions.gearMagic().runes().get(rune);
            if (r != null) {
                tooltip.add(Component.literal(r.about()).withStyle(ChatFormatting.BLUE));
                tooltip.add(Component.literal("For " + (r.gear().equals("armor") ? "armor" : "weapons and tools") + ". One rune per item.").withStyle(ChatFormatting.GRAY));
            }
            tooltip.add(Component.literal("Socket it at a kingdom Enchanter's Altar").withStyle(ChatFormatting.GRAY));
        }
    }

    // ------------------------------------------------------------ ward effect

    /** Shows the ward's time left. Blocking happens in KingdomStations.onEffectApplicable; frost wards also thaw. */
    static final class WardEffect extends MobEffect {
        private final String ward;

        WardEffect(String ward) {
            super(MobEffectCategory.BENEFICIAL, switch (ward) {
                case "poison_ward" -> 0x6abf3a;
                case "blight_ward" -> 0x3a3a3a;
                case "shadow_ward" -> 0x5a3a8a;
                case "blood_ward" -> 0xb02030;
                case "fire_ward" -> 0xe07a20;
                default -> 0x8ad0f0;
            });
            this.ward = ward;
        }

        @Override
        public boolean applyEffectTick(LivingEntity entity, int amplifier) {
            if (ward.equals("frost_ward") && entity.getTicksFrozen() > 0) entity.setTicksFrozen(0);
            return true;
        }

        @Override
        public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
            return ward.equals("frost_ward") && duration % 5 == 0;
        }
    }
}
