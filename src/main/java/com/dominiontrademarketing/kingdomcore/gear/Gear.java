package com.dominiontrademarketing.kingdomcore.gear;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonParser;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Class weapons and armor. To add a set: write data/kingdom_core/kingdom_gear/&lt;id&gt;.json, add the id to
 * {@link #SETS}, then run tools/gear/make_gear.py for its textures and models.
 */
public final class Gear {
    /** Set ids, in display order. Items are registered before data packs load, so the list lives here. */
    public static final List<String> SETS = List.of(
            "levy", "alley", "fletcher", "hedge", "gatekeeper",
            "trollhewn", "mirefang", "greenwood", "gloomspun", "shaleguard",
            "kingsward", "duskwoven", "starfall", "emberveil", "dawnwall",
            // the 10-tier ladder (tools/gear/make_tiers.py): tiers 2, 4, 5, 7, 8, 9 and 10
            "steel_warrior", "steel_assassin", "steel_archer", "steel_mage", "steel_bastion",
            "lichbound_warrior", "lichbound_assassin", "lichbound_archer", "lichbound_mage", "lichbound_bastion",
            "silverthorn_warrior", "silverthorn_assassin", "silverthorn_archer", "silverthorn_mage", "silverthorn_bastion",
            "deepsteel_warrior", "deepsteel_assassin", "deepsteel_archer", "deepsteel_mage", "deepsteel_bastion",
            "ghastglass_warrior", "ghastglass_assassin", "ghastglass_archer", "ghastglass_mage", "ghastglass_bastion",
            "frostforged_warrior", "frostforged_assassin", "frostforged_archer", "frostforged_mage", "frostforged_bastion",
            "crown_warrior", "crown_assassin", "crown_archer", "crown_mage", "crown_bastion");
    public static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);
    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, KingdomCore.MODID);

    private static final Map<String, GearDefinition> DEFINITIONS = new LinkedHashMap<>();
    /** Every gear item with the set it belongs to. */
    private static final Map<DeferredItem<? extends Item>, GearDefinition> REGISTERED = new LinkedHashMap<>();
    private static Map<Item, GearDefinition> byItem = Map.of();

    static {
        for (String id : SETS) add(load(id));
    }

    private Gear() {}

    /** Everything gear needs; called once from the mod's constructor. */
    public static void register(IEventBus modBus) {
        MATERIALS.register(modBus);
        ITEMS.register(modBus);
        GearUpgradeRecipe.register(modBus);
        modBus.addListener(Gear::onCreativeTabs);
        GearBonuses.register(NeoForge.EVENT_BUS);
        GearTiers.register(NeoForge.EVENT_BUS);
        WeaponRolls.register(modBus, NeoForge.EVENT_BUS);
        if (FMLEnvironment.dist == Dist.CLIENT) GearClient.init(modBus);
    }

    public static Collection<GearDefinition> definitions() {
        return Collections.unmodifiableCollection(DEFINITIONS.values());
    }

    public static List<Item> items() {
        List<Item> out = new ArrayList<>();
        REGISTERED.keySet().forEach(i -> out.add(i.get()));
        return out;
    }

    /** The set an item belongs to, or null if it isn't class gear. */
    @Nullable
    public static GearDefinition of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (byItem.isEmpty()) {
            Map<Item, GearDefinition> map = new java.util.IdentityHashMap<>();
            REGISTERED.forEach((item, def) -> map.put(item.get(), def));
            byItem = map;
        }
        return byItem.get(stack.getItem());
    }

    /** The set's weapon stats if {@code stack} is a gear weapon, otherwise null. */
    @Nullable
    public static GearDefinition.Weapon weapon(ItemStack stack) {
        GearDefinition def = stack.getItem() instanceof ArmorItem ? null : of(stack);
        return def == null ? null : def.weapon();
    }

    /** The set an entity wears all four pieces of, or null. */
    @Nullable
    public static GearDefinition fullSet(LivingEntity entity) {
        GearDefinition set = of(entity.getItemBySlot(EquipmentSlot.HEAD));
        return set != null && worn(entity, set) == ARMOR_SLOTS.length ? set : null;
    }

    /** How many armor pieces of {@code set} an entity wears. */
    public static int worn(LivingEntity entity, GearDefinition set) {
        int n = 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) if (of(entity.getItemBySlot(slot)) == set) n++;
        return n;
    }

    private static GearDefinition load(String id) {
        String path = "/data/" + KingdomCore.MODID + "/kingdom_gear/" + id + ".json";
        try (InputStream in = Gear.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("Missing gear file " + path);
            return GearDefinition.fromJson(id, JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (IOException e) {
            throw new IllegalStateException("Can't read gear file " + path, e);
        }
    }

    private static void add(GearDefinition def) {
        DEFINITIONS.put(def.id(), def);
        GearDefinition.Armor a = def.armor();
        DeferredHolder<ArmorMaterial, ArmorMaterial> material = MATERIALS.register(def.id(), () -> {
            Map<ArmorItem.Type, Integer> defense = new EnumMap<>(ArmorItem.Type.class);
            defense.put(ArmorItem.Type.HELMET, a.helmet());
            defense.put(ArmorItem.Type.CHESTPLATE, a.chestplate());
            defense.put(ArmorItem.Type.LEGGINGS, a.leggings());
            defense.put(ArmorItem.Type.BOOTS, a.boots());
            return new ArmorMaterial(defense, a.enchantability(),
                    a.sound().equals("leather") ? SoundEvents.ARMOR_EQUIP_LEATHER : SoundEvents.ARMOR_EQUIP_IRON,
                    () -> repair(def),
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, def.id()))),
                    a.toughness(), 0f);
        });
        for (ArmorItem.Type type : List.of(ArmorItem.Type.HELMET, ArmorItem.Type.CHESTPLATE, ArmorItem.Type.LEGGINGS, ArmorItem.Type.BOOTS)) {
            REGISTERED.put(ITEMS.register(def.id() + "_" + type.getName(), () -> new ArmorItem(material, type,
                    new Item.Properties().durability(type.getDurability(a.durability())))), def);
        }
        REGISTERED.put(ITEMS.register(def.weapon().id(), () -> switch (def.weapon().type()) {
            case LONGSWORD, DAGGER, HAMMER -> new GearWeapons.Melee(def);
            case BOW -> new GearWeapons.Bow(def);
            case STAFF -> new GearWeapons.Staff(def);
        }), def);
    }

    static Ingredient repair(GearDefinition def) {
        return Ingredient.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(def.armor().repair())));
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.COMBAT) items().forEach(event::accept);
    }
}
