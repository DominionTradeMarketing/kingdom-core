package com.dominiontrademarketing.kingdomcore.gear;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Boot check for weapon rolls and unbreakable weapons (called from {@link GearSelfTest}). Not a play test. */
final class WeaponRollSelfTest {
    private WeaponRollSelfTest() {}

    static void run(List<String> bad, MinecraftServer server, FakePlayer player) {
        unbreakable(bad, player);
        enchantTag(bad);
        rolls(bad);
        upgradeKeepsRoll(bad, server);
        hits(bad, server, player);
    }

    /** Every weapon ignores wear; armor and tools still wear. */
    private static void unbreakable(List<String> bad, FakePlayer player) {
        List<Item> weapons = new java.util.ArrayList<>(List.of(Items.WOODEN_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_AXE, Items.BOW,
                Items.CROSSBOW, Items.TRIDENT, Items.MACE));
        for (Item i : Gear.items()) if (!(i instanceof ArmorItem)) weapons.add(i);
        for (String id : List.of("tollbreaker_maul", "crimson_kiss", "hollowhorn")) {
            weapons.add(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kingdom_core", id)));
        }
        for (Item i : weapons) {
            String name = BuiltInRegistries.ITEM.getKey(i).toString();
            if (!WeaponRolls.isWeapon(i)) bad.add(name + " not seen as a weapon");
            ItemStack stack = new ItemStack(i);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            stack.hurtAndBreak(50, player, EquipmentSlot.MAINHAND);
            if (stack.isDamageableItem() || stack.getDamageValue() != 0 || player.getMainHandItem().isEmpty()) bad.add(name + " still wears out");
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        if (!new ItemStack(Items.DIAMOND_PICKAXE).isDamageableItem()) bad.add("pickaxes stopped wearing out");
        for (Item i : Gear.items()) {
            if (i instanceof ArmorItem && !new ItemStack(i).isDamageableItem()) bad.add(BuiltInRegistries.ITEM.getKey(i) + " armor stopped wearing out");
        }
    }

    /** Unbreaking and Mending are wasted on weapons, so the enchanting table must not offer them. */
    @SuppressWarnings("deprecation")
    private static void enchantTag(List<String> bad) {
        for (Item i : List.of(Items.DIAMOND_SWORD, Items.IRON_AXE, Items.BOW, Items.TRIDENT)) {
            if (i.builtInRegistryHolder().is(ItemTags.DURABILITY_ENCHANTABLE)) bad.add(BuiltInRegistries.ITEM.getKey(i) + " can still get Unbreaking");
        }
        for (Item i : Gear.items()) {
            if (!(i instanceof ArmorItem) && i.builtInRegistryHolder().is(ItemTags.DURABILITY_ENCHANTABLE)) bad.add(BuiltInRegistries.ITEM.getKey(i) + " can still get Unbreaking");
        }
        if (!Items.DIAMOND_PICKAXE.builtInRegistryHolder().is(ItemTags.DURABILITY_ENCHANTABLE)
                || !Items.DIAMOND_CHESTPLATE.builtInRegistryHolder().is(ItemTags.DURABILITY_ENCHANTABLE)) bad.add("tools or armor lost Unbreaking");
    }

    /** Rolls change the weapon's numbers and name, and lots of weapons all come out different. */
    private static void rolls(List<String> bad) {
        WeaponRollSettings s = Definitions.weaponRolls();
        if (s == WeaponRollSettings.DEFAULTS) bad.add("weapon_rolls.json not loaded");
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Roll r = WeaponRolls.rollIfNew(sword, new Random(1), "legendary");
        if (r == null || !"legendary".equals(r.rarity()) || r.title().isEmpty()) bad.add("legendary roll " + r);
        else {
            double[] dmg = {0};
            sword.forEachModifier(EquipmentSlot.MAINHAND, (a, m) -> {
                if (a.is(Attributes.ATTACK_DAMAGE) && m.id().equals(Item.BASE_ATTACK_DAMAGE_ID)) dmg[0] = m.amount();
            });
            double want = 7 * (1 + r.damage()) - 1;
            if (Math.abs(dmg[0] - want) > 1e-6) bad.add("rolled damage " + dmg[0] + " want " + want);
            String name = sword.getHoverName().getString();
            if (!name.contains("Diamond Sword") || !name.contains(r.title())) bad.add("rolled name " + name);
            if (WeaponRolls.rollIfNew(sword, new Random(2), null) != null) bad.add("a weapon rolled twice");
        }
        Set<String> names = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            ItemStack s2 = new ItemStack(Items.IRON_SWORD);
            WeaponRolls.rollIfNew(s2, new Random(i * 31L), null);
            names.add(s2.getHoverName().getString() + s2.get(net.minecraft.core.component.DataComponents.LORE));
        }
        if (names.size() < 40) bad.add("only " + names.size() + " different swords in 100");
        ItemStack secret = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kingdom_core", "crimson_kiss")));
        Roll sr = WeaponRolls.rollIfNew(secret, new Random(5), null);
        if (sr == null || s.rank(sr.rarity()) < s.rank("epic")) bad.add("secret item rolled below epic: " + sr);
        if (WeaponRolls.rollIfNew(new ItemStack(Items.DIAMOND_PICKAXE), new Random(1), null) != null) bad.add("a pickaxe rolled");
    }

    /** A smithing upgrade keeps the roll and renames the weapon after the new item. */
    private static void upgradeKeepsRoll(List<String> bad, MinecraftServer server) {
        for (var holder : server.getRecipeManager().getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.SMITHING)) {
            if (!(holder.value() instanceof GearUpgradeRecipe up) || up.result().getItem() instanceof ArmorItem) continue;
            ItemStack old = up.base().getItems()[0].copy();
            Roll r = WeaponRolls.rollIfNew(old, new Random(9), "epic");
            ItemStack got = up.assemble(new SmithingRecipeInput(up.template().getItems()[0], old, up.addition().getItems()[0]), server.registryAccess());
            Roll after = WeaponRolls.roll(got);
            String want = up.result().getItem().getName(up.result()).getString();
            if (after == null || !after.equals(r)) bad.add("upgrade lost the roll");
            else if (!got.getHoverName().getString().contains(want)) bad.add("upgraded weapon still named " + got.getHoverName().getString());
            return;
        }
        bad.add("no weapon upgrade recipe found");
    }

    /** Crits, every element and life steal fire on a real hit. */
    private static void hits(List<String> bad, MinecraftServer server, FakePlayer player) {
        ServerLevel level = server.overworld();
        BlockPos at = level.getSharedSpawnPos().above(60);
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        Monster target = spawn(level, at.offset(1, 0, 0));
        Monster near1 = spawn(level, at.offset(2, 0, 1));
        Monster near2 = spawn(level, at.offset(2, 0, -1));
        try {
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            for (String element : List.of("fire", "frost", "venom", "shock")) {
                target.setHealth(target.getMaxHealth());
                near1.setHealth(near1.getMaxHealth());
                WeaponRolls.write(sword, new Roll("epic", 0, Map.of("crit", 1.0, "leech", 0.5), element, 1.0, "Test", ""));
                player.setItemInHand(InteractionHand.MAIN_HAND, sword);
                player.setHealth(10);
                float before = target.getHealth();
                target.invulnerableTime = 0;
                target.hurt(player.damageSources().playerAttack(player), 4);
                float dealt = before - target.getHealth();
                if (dealt < 5.5f) bad.add(element + ": crit didn't land (dealt " + dealt + ")");
                if (player.getHealth() <= 10) bad.add(element + ": no life steal");
                switch (element) {
                    case "fire" -> { if (!target.isOnFire()) bad.add("fire didn't burn"); }
                    case "frost" -> { if (!target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) bad.add("frost didn't slow"); }
                    case "venom" -> { if (!target.hasEffect(MobEffects.POISON)) bad.add("venom didn't poison"); }
                    case "shock" -> {
                        if (near1.getHealth() >= near1.getMaxHealth() || near2.getHealth() >= near2.getMaxHealth()) bad.add("shock didn't arc");
                    }
                    default -> {}
                }
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            float before = target.getHealth();
            target.invulnerableTime = 0;
            target.hurt(player.damageSources().playerAttack(player), 4);
            if (before - target.getHealth() > 4.01f) bad.add("bare hands got roll effects");
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            target.discard();
            near1.discard();
            near2.discard();
        }
    }

    private static Monster spawn(ServerLevel level, BlockPos pos) {
        Monster m = EntityType.HUSK.create(level);
        m.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        m.setNoAi(true);
        m.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        level.addFreshEntity(m);
        return m;
    }

}
