package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.GearMagicSettings;
import com.dominiontrademarketing.kingdomcore.rules.KingdomCosts;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ModuleShape;
import com.dominiontrademarketing.kingdomcore.rules.StationRecipe;
import com.dominiontrademarketing.kingdomcore.shop.ShopItems;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Kingdom crafting stations: the Forge (alloys), Apothecary (wards and brews), Enchanter's Altar (runes, and
 * socketing a rune into gear) and the theme workshops in signature buildings. Right-click a work block
 * (anvil, brewing stand, enchanting table...) of a built station, or use it from the Blueprint book.
 * Inputs come from the crafter's inventory and the clan stock. Recipes are in data/kingdom_core/kingdom_recipes.
 */
public final class KingdomStations {
    /** How close you must be to a station's building to use it. */
    private static final double REACH = 24;
    private static final String RUNE_TAG = "kingdom_rune";

    private static final Set<Block> WORK_BLOCKS = Set.of(Blocks.ANVIL, Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL,
            Blocks.SMITHING_TABLE, Blocks.BLAST_FURNACE, Blocks.GRINDSTONE, Blocks.BREWING_STAND, Blocks.CAULDRON,
            Blocks.WATER_CAULDRON, Blocks.LAVA_CAULDRON, Blocks.ENCHANTING_TABLE, Blocks.LECTERN);

    private KingdomStations() {}

    /** Modules where at least one recipe is made. */
    public static Set<String> stationModules() {
        Set<String> out = new LinkedHashSet<>();
        for (StationRecipe r : Definitions.recipes().values()) out.addAll(r.stations());
        return out;
    }

    public static boolean isStation(String module) {
        for (StationRecipe r : Definitions.recipes().values()) if (r.madeAt(module)) return true;
        return false;
    }

    /** True if this station can socket runes. */
    public static boolean socketsRunes(String module) {
        return module.equals("enchanters_altar") || module.equals("rune_circle");
    }

    // ------------------------------------------------------------ events

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isShiftKeyDown()) return; // sneak-click keeps the vanilla anvil, brewing stand and so on
        if (!WORK_BLOCKS.contains(player.serverLevel().getBlockState(event.getPos()).getBlock())) return;
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return;
        Clan.PlacedModule m = Kingdoms.templateOwner(clan, player.serverLevel(), event.getPos());
        if (m == null || !isStation(m.module)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        open(player, m.uid);
    }

    /** Wards stop the effects they block from landing at all. */
    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        Holder<MobEffect> incoming = event.getEffectInstance().getEffect();
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(incoming.value());
        if (id == null) return;
        String key = id.toString();
        for (Map.Entry<String, GearMagicSettings.Ward> w : Definitions.gearMagic().wards().entrySet()) {
            if (!w.getValue().blocks().contains(key)) continue;
            var effect = KingdomItems.WARD_EFFECTS.get(w.getKey());
            if (effect != null && event.getEntity().hasEffect(effect)) {
                event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
                return;
            }
        }
    }

    // ------------------------------------------------------------ using a station

    @Nullable
    private static Clan.PlacedModule station(ServerPlayer player, Clan clan, int uid, StringBuilder problem) {
        Clan.PlacedModule m = clan.module(uid);
        if (m == null) {
            problem.append("That building isn't in your kingdom.");
            return null;
        }
        if (!isStation(m.module)) {
            problem.append("That building isn't a crafting station.");
            return null;
        }
        ModuleDefinition def = Definitions.modules().get(m.module);
        if (def == null || !player.level().dimension().location().toString().equals(clan.heartDim)) {
            problem.append("Go to your kingdom to use it.");
            return null;
        }
        double cx = m.origin.getX() + ModuleShape.width(def.sizeX(), def.sizeZ(), m.rot) / 2.0;
        double cz = m.origin.getZ() + ModuleShape.depth(def.sizeX(), def.sizeZ(), m.rot) / 2.0;
        double dx = player.getX() - cx, dz = player.getZ() - cz;
        if (dx * dx + dz * dz > REACH * REACH) {
            problem.append("Walk over to the " + def.nameIn(m.theme) + " to use it.");
            return null;
        }
        return m;
    }

    public static void open(ServerPlayer player, int uid) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) {
            player.sendSystemMessage(Chat.error("You're not in a clan."));
            return;
        }
        Clan.PlacedModule yard = clan.module(uid);
        if (yard != null && (yard.module.equals("barracks") || yard.module.equals("training_grounds"))) {
            if (ClanNpcs.trainingYard(player, clan) == null) player.sendSystemMessage(Chat.error("Walk over to the building to train companions."));
            else ClanNpcs.openTraining(player);
            return;
        }
        StringBuilder problem = new StringBuilder();
        Clan.PlacedModule m = station(player, clan, uid, problem);
        if (m == null) {
            player.sendSystemMessage(Chat.error(problem.toString()));
            return;
        }
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("station", json(player, clan, m).toString()));
    }

    /** Supplies a crafter can draw on: the clan stock plus what they carry. */
    private static Map<String, Integer> supplies(ServerPlayer player, Clan clan) {
        Map<String, Integer> have = new HashMap<>(Kingdoms.carried(player));
        clan.stock.forEach((k, v) -> have.merge(k, v, Integer::sum));
        return have;
    }

    static JsonObject json(ServerPlayer player, Clan clan, Clan.PlacedModule m) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        JsonObject o = new JsonObject();
        o.addProperty("uid", m.uid);
        o.addProperty("title", def.nameIn(m.theme) + " " + Kingdoms.roman(m.level));
        o.addProperty("coins", com.dominiontrademarketing.kingdomcore.economy.Coins.balance(player.server, player.getUUID()));
        Map<String, Integer> have = supplies(player, clan);
        JsonArray recipes = new JsonArray();
        for (StationRecipe r : Definitions.recipes().values()) {
            if (!r.madeAt(m.module)) continue;
            JsonObject j = new JsonObject();
            j.addProperty("id", r.id());
            j.addProperty("item", r.output());
            j.addProperty("count", r.count());
            j.addProperty("potion", r.potion());
            j.addProperty("category", r.category());
            j.addProperty("about", r.about());
            j.addProperty("coins", r.coins());
            JsonArray in = new JsonArray();
            r.inputs().forEach((item, n) -> {
                JsonObject x = new JsonObject();
                x.addProperty("item", item);
                x.addProperty("count", n);
                x.addProperty("have", have.getOrDefault(item, 0));
                in.add(x);
            });
            j.add("inputs", in);
            String locked = r.lockedReason(m.level, clan.tier, KingdomTiers::name);
            if (locked != null) j.addProperty("locked", locked);
            j.addProperty("max", r.maxCrafts(have));
            recipes.add(j);
        }
        o.add("recipes", recipes);
        if (socketsRunes(m.module)) {
            ItemStack held = player.getMainHandItem();
            o.addProperty("held", held.isEmpty() ? "" : held.getHoverName().getString());
            String socketed = socketedRune(held);
            if (socketed != null) o.addProperty("heldRune", ModuleBlocks.itemName("kingdom_core:" + socketed));
            JsonArray runes = new JsonArray();
            for (String rune : KingdomItems.RUNES) {
                int n = Kingdoms.carried(player).getOrDefault("kingdom_core:" + rune, 0);
                if (n <= 0) continue;
                JsonObject j = new JsonObject();
                j.addProperty("id", rune);
                j.addProperty("item", "kingdom_core:" + rune);
                j.addProperty("count", n);
                GearMagicSettings.Rune r = Definitions.gearMagic().runes().get(rune);
                j.addProperty("about", r == null ? "" : r.about());
                String why = socketProblem(held, rune);
                if (why != null) j.addProperty("problem", why);
                runes.add(j);
            }
            o.add("runes", runes);
        }
        return o;
    }

    /** Makes a recipe {@code times} times. */
    public static Component craft(ServerPlayer player, int uid, String recipeId, int times) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        StringBuilder problem = new StringBuilder();
        Clan.PlacedModule m = station(player, clan, uid, problem);
        if (m == null) return Chat.error(problem.toString());
        StationRecipe r = Definitions.recipes().get(recipeId);
        if (r == null || !r.madeAt(m.module)) return Chat.error("That isn't made here.");
        String locked = r.lockedReason(m.level, clan.tier, KingdomTiers::name);
        if (locked != null) return Chat.error(locked);
        times = Math.max(1, Math.min(times, 64));
        Map<String, Integer> need = r.inputsFor(times);
        Map<String, Integer> missing = KingdomCosts.missing(need, clan.stock, Kingdoms.carried(player));
        if (!missing.isEmpty()) return Chat.error("Still needed: " + Kingdoms.describe(missing) + ".");
        long coins = r.coins() * times;
        if (coins > 0 && !Coins.spend(player, coins)) return Chat.error("You need " + coins + " coins.");
        Kingdoms.takeFromInventory(player, KingdomCosts.take(need, clan.stock));
        // the Alchemist brews one extra of everything at the Apothecary
        int made = r.count() * times + (m.module.equals("apothecary") && ClanNpcs.hasWorking(clan, "alchemist") ? times : 0);
        give(player, r.output(), r.potion(), made);
        KingdomData.get(player.server).setDirty();
        player.serverLevel().playSound(null, player.blockPosition(), m.module.equals("forge") ? SoundEvents.ANVIL_USE
                : m.module.equals("apothecary") ? SoundEvents.BREWING_STAND_BREW : SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.8f, 1f);
        return Component.literal("Made " + made + " " + ShopItems.stack(r.output(), 1, r.potion()).getHoverName().getString() + ".").withStyle(ChatFormatting.GREEN);
    }

    static void give(ServerPlayer player, String itemId, String potion, int count) {
        int left = count;
        while (left > 0) {
            ItemStack s = ShopItems.stack(itemId, left, potion);
            if (s.isEmpty()) return;
            left -= s.getCount();
            com.dominiontrademarketing.kingdomcore.qol.Pouch.give(player, s);
        }
        player.getInventory().setChanged();
    }

    // ------------------------------------------------------------ runes

    /** The rune socketed into a stack, or null. */
    @Nullable
    public static String socketedRune(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        return tag.contains(RUNE_TAG) ? tag.getString(RUNE_TAG) : null;
    }

    /** Why this rune can't go into this item, or null when it can. */
    @Nullable
    public static String socketProblem(ItemStack gear, String rune) {
        GearMagicSettings.Rune r = Definitions.gearMagic().runes().get(rune);
        if (r == null) return "Unknown rune.";
        if (gear.isEmpty()) return "Hold the gear in your main hand.";
        if (socketedRune(gear) != null) return "That item already has a rune.";
        boolean armor = gear.getItem() instanceof ArmorItem;
        if (r.gear().equals("armor") && !armor) return "This rune goes on armor.";
        if (!r.gear().equals("armor") && (armor || !gear.has(net.minecraft.core.component.DataComponents.MAX_DAMAGE))) return "This rune goes on weapons and tools.";
        if (gear.getCount() != 1) return "Hold a single item.";
        return null;
    }

    /** Puts a rune from the player's inventory into the gear in their main hand. */
    public static Component socket(ServerPlayer player, int uid, String rune) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        StringBuilder problem = new StringBuilder();
        Clan.PlacedModule m = station(player, clan, uid, problem);
        if (m == null) return Chat.error(problem.toString());
        if (!socketsRunes(m.module)) return Chat.error("Runes are socketed at an Enchanter's Altar.");
        ItemStack gear = player.getMainHandItem();
        String why = socketProblem(gear, rune);
        if (why != null) return Chat.error(why);
        String runeItem = "kingdom_core:" + rune;
        if (Kingdoms.carried(player).getOrDefault(runeItem, 0) < 1) return Chat.error("You aren't carrying that rune.");
        String err = applyRune(gear, rune);
        if (err != null) return Chat.error(err);
        Kingdoms.takeFromInventory(player, Map.of(runeItem, 1));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 1f, 0.8f);
        return Component.literal("Socketed " + ModuleBlocks.itemName(runeItem) + " into " + gear.getHoverName().getString() + ".").withStyle(ChatFormatting.LIGHT_PURPLE);
    }

    /** Adds the rune's attribute to the gear and marks it. Returns a problem, or null when done. */
    @Nullable
    public static String applyRune(ItemStack gear, String rune) {
        GearMagicSettings.Rune r = Definitions.gearMagic().runes().get(rune);
        if (r == null) return "Unknown rune.";
        ResourceLocation attrId = ResourceLocation.tryParse(r.attribute());
        var attr = attrId == null ? java.util.Optional.<Holder.Reference<Attribute>>empty() : BuiltInRegistries.ATTRIBUTE.getHolder(attrId);
        if (attr.isEmpty()) return "That rune's attribute (" + r.attribute() + ") doesn't exist.";
        AttributeModifier.Operation op = switch (r.operation()) {
            case "add_multiplied_base" -> AttributeModifier.Operation.ADD_MULTIPLIED_BASE;
            case "add_multiplied_total" -> AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
            default -> AttributeModifier.Operation.ADD_VALUE;
        };
        EquipmentSlotGroup slot = gear.getItem() instanceof ArmorItem a ? EquipmentSlotGroup.bySlot(a.getEquipmentSlot()) : EquipmentSlotGroup.MAINHAND;
        ItemAttributeModifiers base = gear.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        // armor keeps its armor values in the item, not in the component, so start from those
        if (base.modifiers().isEmpty()) base = defaultModifiers(gear);
        AttributeModifier mod = new AttributeModifier(ResourceLocation.fromNamespaceAndPath("kingdom_core", "rune_" + slot.getSerializedName()), r.amount(), op);
        gear.set(DataComponents.ATTRIBUTE_MODIFIERS, base.withModifierAdded(attr.get(), mod, slot));
        CustomData.update(DataComponents.CUSTOM_DATA, gear, tag -> tag.putString(RUNE_TAG, rune));
        return null;
    }

    @SuppressWarnings("deprecation")
    private static ItemAttributeModifiers defaultModifiers(ItemStack gear) {
        return gear.getItem().getDefaultAttributeModifiers();
    }

    /** Clan stock items for reference in messages. */
    static List<String> stationIds() {
        return List.copyOf(stationModules());
    }

    static BlockPos center(Clan.PlacedModule m) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        return m.origin.offset(ModuleShape.width(def.sizeX(), def.sizeZ(), m.rot) / 2, 1, ModuleShape.depth(def.sizeX(), def.sizeZ(), m.rot) / 2);
    }
}
