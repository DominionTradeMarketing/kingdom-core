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
        WeaponRollSelfTest.run(bad, server, player);
        for (EquipmentSlot slot : Gear.ARMOR_SLOTS) player.setItemSlot(slot, ItemStack.EMPTY);
        return (bad.isEmpty() ? "OK" : "FAIL") + " sets=" + Gear.SETS.size() + " items=" + Gear.items().size() + " problems=" + bad;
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
