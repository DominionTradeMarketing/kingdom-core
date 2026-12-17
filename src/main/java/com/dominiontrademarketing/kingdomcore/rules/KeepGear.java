package com.dominiontrademarketing.kingdomcore.rules;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Death rule (person 2026-12-17, Draft): players keep their weapons and equipment when they die (armor, offhand,
 * anything with durability (it never wears out now) like swords, bows, tools, shields, staffs, plus anything that deals extra attack damage).
 * Everything else drops as normal. Kept items wait in the player's persisted data, so a server stop while the
 * player is on the death screen loses nothing.
 */
public final class KeepGear {
    private static final String KEY = "kingdom_core_kept_gear";

    private KeepGear() {}

    /** Whether this stack is kept on death. */
    public static boolean kept(ItemStack stack, int slot) {
        if (stack.isEmpty()) return false;
        // Curse of Vanishing still vanishes
        if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) return false;
        if (slot >= Inventory.INVENTORY_SIZE) return true; // armor and offhand
        if (stack.has(DataComponents.MAX_DAMAGE)) return true;
        var mods = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,
                net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
        boolean[] weapon = {false};
        mods.forEach(net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND, (attr, mod) -> {
            if (attr.value() == Attributes.ATTACK_DAMAGE.value()) weapon[0] = true;
        });
        return weapon[0];
    }

    /** Runs last, after anything that might cancel the death, and before the items drop. */
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.serverLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        Inventory inv = player.getInventory();
        ListTag list = new ListTag();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!kept(stack, i)) continue;
            CompoundTag t = new CompoundTag();
            t.putInt("Slot", i);
            t.put("Item", stack.save(player.registryAccess()));
            list.add(t);
            inv.setItem(i, ItemStack.EMPTY);
        }
        if (list.isEmpty()) return;
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        ListTag old = persisted.getList(KEY, Tag.TAG_COMPOUND);
        old.addAll(list); // a second death before respawning keeps both
        persisted.put(KEY, old);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        KingdomCore.LOGGER.debug("{} keeps {} pieces of gear", player.getGameProfile().getName(), list.size());
    }

    /** Gives the kept gear back to the respawned player, in the same slots where possible. */
    public static void onClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || !(event.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag persisted = event.getOriginal().getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (!persisted.contains(KEY)) return;
        ListTag list = persisted.getList(KEY, Tag.TAG_COMPOUND);
        restore(player, list);
        persisted.remove(KEY);
        CompoundTag mine = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        mine.remove(KEY);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, mine);
    }

    public static int restore(ServerPlayer player, ListTag list) {
        Inventory inv = player.getInventory();
        int n = 0;
        for (int k = 0; k < list.size(); k++) {
            CompoundTag t = list.getCompound(k);
            ItemStack stack = ItemStack.parseOptional(player.registryAccess(), t.getCompound("Item"));
            if (stack.isEmpty()) continue;
            int slot = t.getInt("Slot");
            if (slot >= 0 && slot < inv.getContainerSize() && inv.getItem(slot).isEmpty()) inv.setItem(slot, stack);
            else if (!inv.add(stack)) player.drop(stack, false);
            n++;
        }
        return n;
    }

    /**
     * Boot check with a fake player: runs the death step on a filled inventory (no real death), checks only the
     * gear left it, then gives it back as a respawn would.
     */
    public static String selfTest(ServerPlayer p) {
        Inventory inv = p.getInventory();
        inv.clearContent();
        java.util.List<String> bad = new java.util.ArrayList<>();
        inv.setItem(0, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        inv.setItem(1, new ItemStack(net.minecraft.world.item.Items.BOW));
        inv.setItem(2, new ItemStack(net.minecraft.world.item.Items.DIRT, 32));
        inv.setItem(3, new ItemStack(net.minecraft.world.item.Items.BREAD, 5));
        inv.setItem(4, new ItemStack(net.minecraft.world.item.Items.ARROW, 20));
        inv.setItem(Inventory.INVENTORY_SIZE + 3, new ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
        inv.setItem(Inventory.INVENTORY_SIZE + 4, new ItemStack(net.minecraft.world.item.Items.SHIELD));
        boolean keepInv = p.serverLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        if (keepInv) bad.add("keepInventory is on");
        onDeath(new LivingDeathEvent(p, p.damageSources().generic()));
        // what's left would drop: only the plain items
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && (s.has(DataComponents.MAX_DAMAGE) || i >= Inventory.INVENTORY_SIZE)) bad.add("would drop " + s.getItem());
        }
        if (inv.getItem(2).getCount() != 32 || inv.getItem(3).isEmpty() || inv.getItem(4).isEmpty()) bad.add("plain items not left to drop");
        inv.clearContent(); // the drops
        CompoundTag persisted = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        int back = restore(p, persisted.getList(KEY, Tag.TAG_COMPOUND));
        persisted.remove(KEY);
        if (back != 4) bad.add("gave back " + back + " of 4");
        if (!inv.getItem(0).is(net.minecraft.world.item.Items.IRON_SWORD)) bad.add("sword not back in slot 0");
        if (!inv.getItem(Inventory.INVENTORY_SIZE + 3).is(net.minecraft.world.item.Items.IRON_HELMET)) bad.add("helmet not back on");
        if (!inv.getItem(Inventory.INVENTORY_SIZE + 4).is(net.minecraft.world.item.Items.SHIELD)) bad.add("shield not back in offhand");
        inv.clearContent();
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
