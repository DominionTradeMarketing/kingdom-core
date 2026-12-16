package com.dominiontrademarketing.kingdomcore.shop;

import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

/** Turns shop entries into item stacks. Used by the server (to hand items over) and the client (to draw them). */
public final class ShopItems {
    private ShopItems() {}

    /** The stack an entry sells, or an empty stack if the item id is unknown. */
    public static ItemStack stack(String itemId, int count, String potionId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item == Items.AIR) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item, Math.max(1, Math.min(count, item.getDefaultMaxStackSize())));
        if (!potionId.isEmpty()) {
            ResourceLocation pid = ResourceLocation.tryParse(potionId);
            if (pid != null) {
                BuiltInRegistries.POTION.getHolder(pid).ifPresent(p -> stack.set(DataComponents.POTION_CONTENTS, new PotionContents(p)));
            }
        }
        return stack;
    }

    public static ItemStack stack(ShopDefinition.Entry entry) {
        return stack(entry.item(), entry.count(), entry.potion());
    }
}
