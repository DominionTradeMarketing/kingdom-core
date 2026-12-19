package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * Potions stack (person 2026-12-18: "look how crowded my inventory gets from normal gameplay": five healing potions
 * took five slots). The same potion stacks to {@link #STACK}, drinkable, splash and lingering. The empty bottle of a
 * drunk potion goes to the loot pouch (the Apothecary's recipes take bottles from there) instead of a bag slot.
 */
public final class PotionStacks {
    /** Draft: how many of the same potion share a slot. */
    public static final int STACK = 16;

    private PotionStacks() {}

    public static void register(IEventBus modBus, IEventBus bus) {
        modBus.addListener(PotionStacks::onDefaultComponents);
        bus.addListener(PotionStacks::onFinishUsing);
    }

    private static void onDefaultComponents(ModifyDefaultComponentsEvent event) {
        for (var item : List.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION)) {
            event.modify(item, patch -> patch.set(DataComponents.MAX_STACK_SIZE, STACK));
        }
    }

    /**
     * Vanilla hands back a glass bottle: in the potion's slot if that was the last one, else added to the bag.
     * Either way it goes to the pouch when the pouch collects bottles for this player.
     */
    private static void onFinishUsing(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getItem().getItem() instanceof PotionItem)) return;
        if (p.hasInfiniteMaterials()) return;
        if (event.getResultStack().is(Items.GLASS_BOTTLE)) {
            if (Pouch.collects(p, event.getResultStack())) {
                Pouch.add(p, event.getResultStack());
                event.setResultStack(ItemStack.EMPTY);
            }
        } else {
            pouchOneBottle(p);
        }
        // the client guessed a bottle in the bag; show it what the server has
        p.inventoryMenu.sendAllDataToRemote();
    }

    /** Moves one plain glass bottle from the bag to the pouch. True if one moved. */
    static boolean pouchOneBottle(ServerPlayer p) {
        ItemStack one = new ItemStack(Items.GLASS_BOTTLE);
        if (!Pouch.collects(p, one)) return false;
        Inventory inv = p.getInventory();
        for (int i = inv.items.size() - 1; i >= 0; i--) {
            ItemStack s = inv.items.get(i);
            if (!s.is(Items.GLASS_BOTTLE) || !Pouch.fits(s)) continue;
            s.shrink(1);
            Pouch.add(p, one);
            inv.setChanged();
            return true;
        }
        return false;
    }

    /** Boot check with a fake player: potions stack, different potions don't, a drunk potion's bottle goes to the pouch. */
    public static String selfTest(ServerPlayer p) {
        List<String> bad = new ArrayList<>();
        Inventory inv = p.getInventory();
        inv.clearContent();
        Pouch.take(p, "minecraft:glass_bottle", Long.MAX_VALUE);
        for (var item : List.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION)) {
            int max = PotionContents.createItemStack(item, Potions.HEALING).getMaxStackSize();
            if (max != STACK) bad.add(item + " stacks to " + max);
        }
        for (int i = 0; i < 5; i++) inv.add(PotionContents.createItemStack(Items.POTION, Potions.HEALING));
        inv.add(PotionContents.createItemStack(Items.POTION, Potions.SWIFTNESS));
        inv.add(PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        int slots = 0;
        for (ItemStack s : inv.items) if (!s.isEmpty()) slots++;
        if (slots != 3) bad.add("5 healing + 1 swiftness + 1 splash healing took " + slots + " slots, not 3");
        if (inv.items.get(0).getCount() != 5) bad.add("healing potions didn't stack: " + inv.items.get(0).getCount());

        // drinking one of a stack: vanilla adds a bottle to the bag, it ends in the pouch
        inv.add(new ItemStack(Items.GLASS_BOTTLE));
        if (!pouchOneBottle(p) || inv.countItem(Items.GLASS_BOTTLE) != 0 || Pouch.count(p, "minecraft:glass_bottle") != 1) {
            bad.add("empty bottle stayed in the bag: bag " + inv.countItem(Items.GLASS_BOTTLE) + " pouch " + Pouch.count(p, "minecraft:glass_bottle"));
        }
        // the real thing: finish drinking the last potion in hand
        inv.clearContent();
        ItemStack last = PotionContents.createItemStack(Items.POTION, Potions.SWIFTNESS);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, last);
        ItemStack result = net.neoforged.neoforge.event.EventHooks.onItemUseFinish(p, last.copy(), 0, new ItemStack(Items.GLASS_BOTTLE));
        if (!result.isEmpty() || Pouch.count(p, "minecraft:glass_bottle") != 2) {
            bad.add("last potion's bottle: hand " + result + " pouch " + Pouch.count(p, "minecraft:glass_bottle"));
        }
        p.removeAllEffects();
        inv.clearContent();
        Pouch.take(p, "minecraft:glass_bottle", Long.MAX_VALUE);
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
