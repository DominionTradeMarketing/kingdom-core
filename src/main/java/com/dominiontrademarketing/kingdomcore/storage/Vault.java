package com.dominiontrademarketing.kingdomcore.storage;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.GearTiers;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * The personal Vault (person 2026-12-18: "a personal storage system ... easier to store and compare all the items you
 * have, like normal RPGs"). After Diablo 4 / Path of Exile stashes and the WoW and Guild Wars 2 banks: a store for
 * gear and anything else, opened from the menu anywhere out of combat (card 2026-12-18 09:25 UTC), with search,
 * filters and sorting, and a compare pane against what you're wearing (client/VaultScreen). Nothing in it is lost on
 * death. Plain materials belong in the pouch; the Vault takes them too, but stacks them.
 * Starts at {@link #START} slots; each expansion adds {@link #STEP} for coins (Draft numbers), up to 180: a full Vault of rolled weapons is about 190 KB, well under the 256 KB screen packet.
 */
public final class Vault {
    /** Slots to start with, slots each expansion adds, and what each expansion costs (Draft). */
    public static final int START = 45;
    public static final int STEP = 45;
    public static final long[] EXPAND_COSTS = {300, 1000, 3000};

    private Vault() {}

    static StorageData.VaultBox box(ServerPlayer p) {
        return StorageData.get(p.server).vault(p.getUUID());
    }

    public static int size(StorageData.VaultBox box) {
        return START + STEP * Math.min(box.expansions, EXPAND_COSTS.length);
    }

    /** Coins the next expansion costs, or -1 at the largest size. */
    public static long nextCost(StorageData.VaultBox box) {
        return box.expansions >= EXPAND_COSTS.length ? -1 : EXPAND_COSTS[box.expansions];
    }

    /** Items that can't go in: bags and boxes with things inside (their contents would hide in the Vault). */
    public static boolean fits(ItemStack s) {
        if (s.isEmpty()) return false;
        ItemContainerContents c = s.get(DataComponents.CONTAINER);
        if (c != null && c.nonEmptyStream().findAny().isPresent()) return false;
        BundleContents b = s.get(DataComponents.BUNDLE_CONTENTS);
        return b == null || b.isEmpty();
    }

    /** "weapon", "armor", "tool" or "other": the screen's filter tabs. */
    public static String category(ItemStack s) {
        if (WeaponRolls.isWeapon(s)) return "weapon";
        if (s.getItem() instanceof ArmorItem || s.getItem() instanceof ShieldItem) return "armor";
        if (s.getItem() instanceof DiggerItem || s.has(DataComponents.TOOL)) return "tool";
        return "other";
    }

    /** Rarity rank for sorting: the weapon roll's rarity, else the item's own rarity. */
    static int rank(ItemStack s) {
        com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll r = WeaponRolls.roll(s);
        if (r != null) {
            int k = Definitions.weaponRolls().rank(r.rarity());
            if (k >= 0) return k;
        }
        return s.getRarity().ordinal();
    }

    private static Component busy(ServerPlayer p) {
        return DungeonManager.inCombat(p) ? Chat.error("You can't use your Vault mid-fight. Get clear for a few seconds.") : null;
    }

    // ------------------------------------------------------------ screen

    public static Component open(ServerPlayer p) {
        Component b = busy(p);
        if (b != null) return b;
        send(p);
        return Component.empty();
    }

    static void send(ServerPlayer p) {
        KingdomPayloads.send(p, new KingdomPayloads.OpenScreen("vault", json(p).toString()));
    }

    public static JsonObject json(ServerPlayer p) {
        StorageData.VaultBox box = box(p);
        JsonObject o = new JsonObject();
        JsonArray items = new JsonArray();
        for (int i = 0; i < box.items.size(); i++) {
            ItemStack s = box.items.get(i);
            JsonObject j = new JsonObject();
            j.addProperty("i", i);
            j.addProperty("id", BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
            j.addProperty("nbt", s.save(p.registryAccess()).toString());
            j.addProperty("cat", category(s));
            j.addProperty("rank", rank(s));
            int tier = GearTiers.tierOf(s);
            j.addProperty("tier", tier);
            if (tier > 0) {
                String lock = GearTiers.lock(p, tier);
                if (lock != null) j.addProperty("lock", lock);
            }
            items.add(j);
        }
        o.add("items", items);
        o.addProperty("size", size(box));
        o.addProperty("nextCost", nextCost(box));
        o.addProperty("coins", com.dominiontrademarketing.kingdomcore.economy.Coins.balance(p.server, p.getUUID()));
        // inventory items' tiers and locks, so the compare pane can show them for hovered inventory gear too
        JsonObject inv = new JsonObject();
        Inventory in = p.getInventory();
        for (int i = 0; i < in.getContainerSize(); i++) {
            ItemStack s = in.getItem(i);
            int tier = GearTiers.tierOf(s);
            if (tier <= 0) continue;
            JsonObject j = new JsonObject();
            j.addProperty("tier", tier);
            String lock = GearTiers.lock(p, tier);
            if (lock != null) j.addProperty("lock", lock);
            inv.add(Integer.toString(i), j);
        }
        o.add("inv", inv);
        return o;
    }

    // ------------------------------------------------------------ actions

    /**
     * Puts a stack into the vault, merging with equal stacks first. Returns what didn't fit (empty if all went in).
     */
    static ItemStack insert(StorageData.VaultBox box, ItemStack stack) {
        ItemStack s = stack.copy();
        if (s.isStackable()) {
            for (ItemStack t : box.items) {
                if (s.isEmpty()) break;
                if (!ItemStack.isSameItemSameComponents(t, s) || t.getCount() >= t.getMaxStackSize()) continue;
                int n = Math.min(s.getCount(), t.getMaxStackSize() - t.getCount());
                t.grow(n);
                s.shrink(n);
            }
        }
        while (!s.isEmpty() && box.items.size() < size(box)) {
            int n = Math.min(s.getCount(), s.getMaxStackSize());
            box.items.add(s.split(n));
        }
        return s;
    }

    private static Component full(StorageData.VaultBox box) {
        long cost = nextCost(box);
        return Chat.error("Your Vault is full (" + box.items.size() + "/" + size(box) + ")."
                + (cost > 0 ? " Expand it for " + cost + " coins." : ""));
    }

    /** Inventory slot (0-35 main, 36-39 armor, 40 off hand) into the vault; with {@code all}, every stack of that item. */
    public static Component put(ServerPlayer p, int slot, boolean all) {
        Component b = busy(p);
        if (b != null) return b;
        Inventory inv = p.getInventory();
        if (slot < 0 || slot >= inv.getContainerSize()) return Chat.error("No such slot.");
        ItemStack first = inv.getItem(slot);
        if (first.isEmpty()) return Component.empty();
        if (!fits(first)) return Chat.error("Empty the bag or box first.");
        StorageData.VaultBox box = box(p);
        int moved = 0;
        boolean stuck = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (i != slot && (!all || i >= 36 || !ItemStack.isSameItemSameComponents(inv.getItem(i), first))) continue;
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            ItemStack left = insert(box, s);
            moved += s.getCount() - left.getCount();
            inv.setItem(i, left);
            if (!left.isEmpty()) {
                stuck = true;
                break;
            }
        }
        inv.setChanged();
        StorageData.get(p.server).setDirty();
        send(p);
        if (moved > 0) p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.PLAYERS, 0.5f, 1.2f);
        return stuck ? full(box) : Component.empty();
    }

    /**
     * "Store gear": every weapon, armour piece, shield and tool in the main inventory (not the hotbar, not what you're
     * wearing) goes in the vault.
     */
    public static Component storeGear(ServerPlayer p) {
        Component b = busy(p);
        if (b != null) return b;
        Inventory inv = p.getInventory();
        StorageData.VaultBox box = box(p);
        int moved = 0;
        boolean stuck = false;
        for (int i = Inventory.getSelectionSize(); i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || category(s).equals("other") || !fits(s)) continue;
            ItemStack left = insert(box, s);
            moved += s.getCount() - left.getCount();
            inv.setItem(i, left);
            if (!left.isEmpty()) {
                stuck = true;
                break;
            }
        }
        inv.setChanged();
        StorageData.get(p.server).setDirty();
        send(p);
        if (stuck) return full(box);
        if (moved == 0) return Chat.info("No spare gear in your bag (the hotbar and what you wear stay put).");
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.PLAYERS, 0.6f, 1.0f);
        return Component.empty();
    }

    /** The vault stack at {@code index}, if it's still the item the screen showed; else null. */
    private static ItemStack at(StorageData.VaultBox box, int index, String itemId) {
        if (index < 0 || index >= box.items.size()) return null;
        ItemStack s = box.items.get(index);
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(itemId) ? s : null;
    }

    /** Takes the stack at {@code index} into the inventory. */
    public static Component take(ServerPlayer p, int index, String itemId) {
        Component b = busy(p);
        if (b != null) return b;
        StorageData.VaultBox box = box(p);
        ItemStack s = at(box, index, itemId);
        if (s == null) {
            send(p);
            return Component.empty();
        }
        ItemStack copy = s.copy();
        p.getInventory().add(copy);
        if (copy.getCount() == s.getCount()) {
            send(p);
            return Chat.error("Your inventory is full.");
        }
        if (copy.isEmpty()) box.items.remove(index);
        else s.setCount(copy.getCount());
        StorageData.get(p.server).setDirty();
        send(p);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.PLAYERS, 0.5f, 0.9f);
        return Component.empty();
    }

    /**
     * Equips the stack at {@code index}: armour and shields go on (what you wore goes in its place in the vault);
     * weapons and tools go in an empty hotbar slot and are selected, or swap with what's in your hand.
     */
    public static Component equip(ServerPlayer p, int index, String itemId) {
        Component b = busy(p);
        if (b != null) return b;
        StorageData.VaultBox box = box(p);
        ItemStack s = at(box, index, itemId);
        if (s == null) {
            send(p);
            return Component.empty();
        }
        int tier = GearTiers.tierOf(s);
        String lock = tier > 0 ? GearTiers.lock(p, tier) : null;
        if (lock != null) return Chat.error(lock + " to use this.");
        EquipmentSlot slot = p.getEquipmentSlotForItem(s);
        Inventory inv = p.getInventory();
        if (slot.isArmor() || slot == EquipmentSlot.OFFHAND) {
            if (slot == EquipmentSlot.OFFHAND && !(s.getItem() instanceof ShieldItem)) return take(p, index, itemId);
            ItemStack old = p.getItemBySlot(slot);
            p.setItemSlot(slot, s.copy());
            if (old.isEmpty()) box.items.remove(index);
            else box.items.set(index, old.copy());
        } else {
            if (category(s).equals("other")) return take(p, index, itemId);
            int empty = -1;
            for (int i = 0; i < Inventory.getSelectionSize(); i++) {
                if (inv.getItem(i).isEmpty()) {
                    empty = i;
                    break;
                }
            }
            if (empty >= 0 && !inv.getSelected().isEmpty()) {
                inv.setItem(empty, s.copy());
                inv.selected = empty;
                p.connection.send(new ClientboundSetCarriedItemPacket(empty));
                box.items.remove(index);
            } else {
                ItemStack old = inv.getSelected();
                inv.setItem(inv.selected, s.copy());
                if (old.isEmpty()) box.items.remove(index);
                else box.items.set(index, old.copy());
            }
        }
        inv.setChanged();
        StorageData.get(p.server).setDirty();
        send(p);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.7f, 1.0f);
        return Component.empty();
    }

    /** Buys the next expansion with carried coins. */
    public static Component expand(ServerPlayer p) {
        StorageData.VaultBox box = box(p);
        long cost = nextCost(box);
        if (cost < 0) return Chat.info("Your Vault is as big as it gets (" + size(box) + " slots).");
        if (!Coins.spend(p, cost)) return Chat.error("Expanding costs " + cost + " coins. You have "
                + com.dominiontrademarketing.kingdomcore.economy.Coins.balance(p.server, p.getUUID()) + ".");
        box.expansions++;
        StorageData.get(p.server).setDirty();
        send(p);
        com.dominiontrademarketing.kingdomcore.network.Toasts.show(p, "found", "Vault expanded", size(box) + " slots", "", List.of());
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5f, 1.4f);
        return Component.empty();
    }

    // ------------------------------------------------------------ boot check

    /** Fake player: put in, stacking, store gear, take out, equip armour and weapons, full vault, expand, saving, screen size. */
    public static String selfTest(ServerPlayer p) {
        List<String> bad = new ArrayList<>();
        StorageData data = StorageData.get(p.server);
        StorageData.VaultBox box = box(p);
        box.items.clear();
        box.expansions = 0;
        DungeonManager.forgetCombat(p.getUUID());
        Inventory inv = p.getInventory();
        inv.clearContent();
        long coins = KingdomData.get(p.server).player(p.getUUID()).coins;
        try {
            // put one slot; a stackable item merges into the stack already there
            inv.setItem(9, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
            inv.setItem(10, new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 3));
            inv.setItem(11, new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 2));
            put(p, 9, false);
            if (box.items.size() != 1 || !inv.getItem(9).isEmpty()) bad.add("put a sword: vault " + box.items.size() + ", slot " + inv.getItem(9));
            put(p, 10, true);
            if (box.items.size() != 2 || box.items.get(1).getCount() != 5 || !inv.getItem(11).isEmpty()) bad.add("put all apples merged to " + box.items);
            // store gear: bag gear goes, hotbar and worn gear stay, food stays
            inv.setItem(0, new ItemStack(net.minecraft.world.item.Items.STONE_SWORD));
            inv.setItem(12, new ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
            inv.setItem(13, new ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
            inv.setItem(14, new ItemStack(net.minecraft.world.item.Items.BREAD, 4));
            storeGear(p);
            if (box.items.size() != 4 || !inv.getItem(12).isEmpty() || !inv.getItem(13).isEmpty()) bad.add("store gear: vault " + box.items.size());
            if (inv.getItem(0).isEmpty() || inv.getItem(14).isEmpty()) bad.add("store gear took the hotbar or bread");
            // equip armour from the vault: the old helmet goes in its place
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.LEATHER_HELMET));
            int helm = indexOf(box, net.minecraft.world.item.Items.IRON_HELMET);
            equip(p, helm, "minecraft:iron_helmet");
            if (p.getItemBySlot(EquipmentSlot.HEAD).getItem() != net.minecraft.world.item.Items.IRON_HELMET) bad.add("equip helmet: wearing " + p.getItemBySlot(EquipmentSlot.HEAD));
            if (indexOf(box, net.minecraft.world.item.Items.LEATHER_HELMET) < 0) bad.add("the old helmet didn't go in the vault");
            // equip a weapon: goes to an empty hotbar slot and is selected
            inv.selected = 0;
            int sword = indexOf(box, net.minecraft.world.item.Items.IRON_SWORD);
            equip(p, sword, "minecraft:iron_sword");
            if (inv.getSelected().getItem() != net.minecraft.world.item.Items.IRON_SWORD || inv.getItem(0).getItem() != net.minecraft.world.item.Items.STONE_SWORD)
                bad.add("equip sword: holding " + inv.getSelected() + ", slot 0 " + inv.getItem(0));
            // a stale index (screen out of date) does nothing
            int before = box.items.size();
            take(p, 0, "minecraft:diamond");
            if (box.items.size() != before) bad.add("take with a stale id took something");
            // take out
            int pick = indexOf(box, net.minecraft.world.item.Items.IRON_PICKAXE);
            take(p, pick, "minecraft:iron_pickaxe");
            if (indexOf(box, net.minecraft.world.item.Items.IRON_PICKAXE) >= 0 || inv.countItem(net.minecraft.world.item.Items.IRON_PICKAXE) != 1) bad.add("take pickaxe");
            // a rolled weapon keeps its roll through a save and load
            ItemStack rolled = new ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
            WeaponRolls.rollIfNew(rolled, new java.util.Random(7), "epic");
            inv.setItem(20, rolled.copy());
            put(p, 20, false);
            StorageData copy = StorageData.load(data.save(new net.minecraft.nbt.CompoundTag(), p.registryAccess()), p.registryAccess());
            StorageData.VaultBox loaded = copy.vault(p.getUUID());
            boolean kept = false;
            for (ItemStack s : loaded.items) if (ItemStack.isSameItemSameComponents(s, rolled)) kept = true;
            if (!kept || loaded.items.size() != box.items.size()) bad.add("save/load lost items or the roll (" + loaded.items.size() + " of " + box.items.size() + ")");
            // full: what doesn't fit stays in the inventory; expanding needs coins and adds slots
            while (box.items.size() < size(box)) box.items.add(new ItemStack(net.minecraft.world.item.Items.SHIELD));
            inv.setItem(21, new ItemStack(net.minecraft.world.item.Items.BOW));
            put(p, 21, false);
            if (inv.getItem(21).isEmpty()) bad.add("a full vault still took a bow");
            KingdomData.get(p.server).player(p.getUUID()).coins = 0;
            expand(p);
            if (size(box) != START) bad.add("expanded with no coins");
            KingdomData.get(p.server).player(p.getUUID()).coins = EXPAND_COSTS[0];
            expand(p);
            if (size(box) != START + STEP || KingdomData.get(p.server).player(p.getUUID()).coins != 0) bad.add("expand: size " + size(box));
            put(p, 21, false);
            if (!inv.getItem(21).isEmpty()) bad.add("the bow didn't go in after expanding");
            // in combat: nothing works
            DungeonManager.markCombat(p);
            int n = box.items.size();
            inv.setItem(22, new ItemStack(net.minecraft.world.item.Items.CROSSBOW));
            put(p, 22, false);
            if (box.items.size() != n) bad.add("put worked mid-fight");
            DungeonManager.forgetCombat(p.getUUID());
            // the biggest vault full of rolled weapons still fits in one screen packet
            box.expansions = EXPAND_COSTS.length;
            box.items.clear();
            java.util.Random rnd = new java.util.Random(3);
            while (box.items.size() < size(box)) {
                ItemStack w = new ItemStack(net.minecraft.world.item.Items.NETHERITE_SWORD);
                WeaponRolls.rollIfNew(w, rnd, "legendary");
                box.items.add(w);
            }
            int len = json(p).toString().length();
            if (len > (1 << 18) - 4096) bad.add("a full vault's screen is " + len + " bytes (limit " + (1 << 18) + ")");
            send(p); // for the client layout check: the biggest vault
            return bad.isEmpty() ? "OK bytes=" + len : "FAIL " + bad;
        } catch (RuntimeException e) {
            return "FAIL " + e;
        } finally {
            box.items.clear();
            box.expansions = 0;
            inv.clearContent();
            p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            KingdomData.get(p.server).player(p.getUUID()).coins = coins;
            DungeonManager.forgetCombat(p.getUUID());
        }
    }

    private static int indexOf(StorageData.VaultBox box, net.minecraft.world.item.Item item) {
        for (int i = 0; i < box.items.size(); i++) if (box.items.get(i).is(item)) return i;
        return -1;
    }
}
