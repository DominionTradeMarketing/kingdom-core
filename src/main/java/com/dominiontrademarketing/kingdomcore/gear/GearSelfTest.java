package com.dominiontrademarketing.kingdomcore.gear;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomStations;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** Boot check for gear: items, recipes, art, stats and set bonuses. Not a play test. */
public final class GearSelfTest {
    private GearSelfTest() {}

    /** Starts with "OK" or "FAIL". */
    public static String run(MinecraftServer server) {
        List<String> bad = new ArrayList<>();
        for (Item item : Gear.items()) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            var recipe = server.getRecipeManager().byKey(id);
            if (recipe.isEmpty() || !recipe.get().value().getResultItem(server.registryAccess()).is(item)) bad.add(id.getPath() + " recipe");
            else if (recipe.get().value() instanceof GearUpgradeRecipe upgrade) upgrade(bad, server, upgrade, item, id.getPath());
            else if (!(recipe.get().value() instanceof CraftingRecipe)) bad.add(id.getPath() + " recipe type");
            asset(bad, "models/item/" + id.getPath() + ".json");
            asset(bad, "textures/item/" + id.getPath() + ".png");
            rune(bad, item, id.getPath());
        }
        if (Gear.items().size() != Gear.SETS.size() * 5) bad.add("item count " + Gear.items().size());

        FakePlayer player = FakePlayerFactory.getMinecraft(server.overworld());
        var record = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(server).player(player.getUUID());
        String classBefore = record.classId;
        for (GearDefinition def : Gear.definitions()) {
            asset(bad, "textures/models/armor/" + def.id() + "_layer_1.png");
            asset(bad, "textures/models/armor/" + def.id() + "_layer_2.png");
            if (!Definitions.classes().containsKey(def.classId())) bad.add(def.id() + " class " + def.classId());
            if (!GearBonuses.loaded().containsKey(def.id())) bad.add(def.id() + " set bonus not loaded");

            ArmorStand stand = EntityType.ARMOR_STAND.create(server.overworld());
            wear(stand, player, def);
            if (Gear.fullSet(stand) != def) bad.add(def.id() + " full set not seen");
            double armor = 0;
            for (EquipmentSlot slot : Gear.ARMOR_SLOTS) {
                double[] sum = {0};
                stand.getItemBySlot(slot).forEachModifier(slot, (attribute, modifier) -> {
                    if (attribute.is(Attributes.ARMOR)) sum[0] += modifier.amount();
                });
                armor += sum[0];
            }
            if (armor != def.armor().total()) bad.add(def.id() + " armor " + armor);

            record.classId = def.classId();
            GearBonuses.refresh(player);
            if (GearBonuses.active(player) == null) bad.add(def.id() + " bonus missing for its class");
            if (def.bonus().type() == GearDefinition.BonusType.HEALTH
                    && !player.getAttribute(Attributes.MAX_HEALTH).save().contains("modifiers")) bad.add(def.id() + " extra hearts not saved");
            record.classId = "";
            GearBonuses.refresh(player);
            if (GearBonuses.active(player) != null) bad.add(def.id() + " bonus given to another class");
        }
        record.classId = classBefore;
        tiers(bad, player, record);
        WeaponRollSelfTest.run(bad, server, player);
        for (EquipmentSlot slot : Gear.ARMOR_SLOTS) player.setItemSlot(slot, ItemStack.EMPTY);
        return (bad.isEmpty() ? "OK" : "FAIL") + " sets=" + Gear.SETS.size() + " items=" + Gear.items().size() + " problems=" + bad;
    }

    /**
     * The ladder's gate: a level 1 player with no bosses can't wear tier 6 armor (it goes back to the bag), a tier 10
     * sword hits like their tier 1 one, and once they have every level and boss both work and the top tiers' extra
     * hearts show up.
     */
    private static void tiers(List<String> bad, FakePlayer player, com.dominiontrademarketing.kingdomcore.data.PlayerRecord record) {
        int levelBefore = record.level;
        java.util.Set<String> clearsBefore = new java.util.LinkedHashSet<>(record.bossClears);
        try {
            record.level = 1;
            record.bossClears.clear();
            if (GearTiers.allowed(player) != 1) bad.add("fresh player may use tier " + GearTiers.allowed(player));
            GearDefinition six = null, ten = null, one = null;
            for (GearDefinition d : Gear.definitions()) {
                if (!d.classId().equals("warrior")) continue;
                if (d.tier() == 1) one = d;
                if (d.tier() == 6) six = d;
                if (d.tier() == GearDefinition.MAX_TIER) ten = d;
            }
            if (one == null || six == null || ten == null) {
                bad.add("warrior ladder incomplete");
                return;
            }
            player.getInventory().clearContent();
            Item chest = item(six.id() + "_chestplate");
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(chest));
            GearTiers.refresh(player);
            if (!player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) bad.add("tier 6 armor stayed on a level 1 player");
            if (player.getInventory().countItem(chest) != 1) bad.add("too-high armor wasn't put back in the bag");
            ItemStack sword = new ItemStack(item(ten.weapon().id()));
            double want = one.weapon().damage() / ten.weapon().damage();
            if (Math.abs(GearTiers.scale(player, sword) - want) > 1e-6) bad.add("tier 10 sword at level 1 scales " + GearTiers.scale(player, sword) + ", want " + want);
            if (GearTiers.scale(player, new ItemStack(item(one.weapon().id()))) != 1) bad.add("tier 1 sword scaled down");

            record.level = 50;
            for (var t : GearTiers.ladder().tiers()) if (!t.boss().isEmpty()) record.bossClears.add(t.boss());
            if (GearTiers.allowed(player) != GearDefinition.MAX_TIER) bad.add("every boss and level 50 allow tier " + GearTiers.allowed(player));
            if (GearTiers.scale(player, sword) != 1) bad.add("tier 10 sword still scaled at level 50");
            for (EquipmentSlot slot : Gear.ARMOR_SLOTS) {
                String name = switch (slot) {
                    case HEAD -> "_helmet";
                    case CHEST -> "_chestplate";
                    case LEGS -> "_leggings";
                    default -> "_boots";
                };
                player.setItemSlot(slot, new ItemStack(item(ten.id() + name)));
            }
            double before = player.getMaxHealth();
            GearTiers.refresh(player);
            if (player.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) bad.add("tier 10 armor taken off a player who may wear it");
            if (Math.abs(player.getMaxHealth() - before - ten.armor().health()) > 1e-6 && ten.armor().health() > 0) {
                bad.add("tier 10 set gives " + (player.getMaxHealth() - before) + " extra health, want " + ten.armor().health());
            }
            if (GearTiers.lock(player, GearDefinition.MAX_TIER) != null) bad.add("tier 10 still locked: " + GearTiers.lock(player, GearDefinition.MAX_TIER));
        } finally {
            for (EquipmentSlot slot : Gear.ARMOR_SLOTS) player.setItemSlot(slot, ItemStack.EMPTY);
            GearTiers.refresh(player);
            GearTiers.resetSeen(player);
            player.getInventory().clearContent();
            record.level = levelBefore;
            record.bossClears.clear();
            record.bossClears.addAll(clearsBefore);
        }
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, path));
    }

    /** A kingdom rune must add to the piece's own stats, not replace them. */
    private static void rune(List<String> bad, Item item, String name) {
        boolean armor = item instanceof ArmorItem;
        ItemStack stack = new ItemStack(item);
        String rune = armor ? "rune_of_vigor" : "rune_of_reach";
        EquipmentSlot slot = armor ? ((ArmorItem) item).getEquipmentSlot() : EquipmentSlot.MAINHAND;
        int before = modifiers(stack, slot);
        String problem = KingdomStations.socketProblem(stack, rune);
        if (problem == null) problem = KingdomStations.applyRune(stack, rune);
        if (problem != null) bad.add(name + " rune: " + problem);
        else if (modifiers(stack, slot) != before + 1) bad.add(name + " lost stats to a rune");
    }

    /** Upgrading a worn, runed piece must give exactly the new item's stats plus the rune, and keep the wear. */
    private static void upgrade(List<String> bad, MinecraftServer server, GearUpgradeRecipe recipe, Item item, String name) {
        boolean armor = item instanceof ArmorItem;
        String rune = armor ? "rune_of_vigor" : "rune_of_reach";
        ItemStack old = recipe.base().getItems()[0].copy();
        KingdomStations.applyRune(old, rune);
        old.setDamageValue(5);
        SmithingRecipeInput input = new SmithingRecipeInput(recipe.template().getItems()[0], old, recipe.addition().getItems()[0]);
        if (!recipe.matches(input, server.overworld())) bad.add(name + " upgrade doesn't match its own items");
        ItemStack got = recipe.assemble(input, server.registryAccess());
        ItemStack want = new ItemStack(item);
        KingdomStations.applyRune(want, rune);
        want.setDamageValue(5);
        if (!ItemStack.matches(got, want)) bad.add(name + " upgrade has the wrong stats or lost something");
        GearDefinition from = Gear.of(old);
        GearDefinition to = Gear.of(got);
        if (from == null || to == null || from.tier() + 1 != to.tier() || !from.classId().equals(to.classId())) bad.add(name + " upgrades from the wrong item");
    }

    private static int modifiers(ItemStack stack, EquipmentSlot slot) {
        int[] count = {0};
        stack.forEachModifier(slot, (attribute, modifier) -> count[0]++);
        return count[0];
    }

    private static void wear(ArmorStand stand, FakePlayer player, GearDefinition def) {
        for (Item item : Gear.items()) {
            if (item instanceof ArmorItem armor && Gear.of(new ItemStack(item)) == def) {
                stand.setItemSlot(armor.getEquipmentSlot(), new ItemStack(item));
                player.setItemSlot(armor.getEquipmentSlot(), new ItemStack(item));
            }
        }
    }

    private static void asset(List<String> bad, String path) {
        if (KingdomCore.class.getResource("/assets/" + KingdomCore.MODID + "/" + path) == null) bad.add(path);
    }
}
