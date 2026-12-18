package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.SalvageSettings;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Weapon salvage at the town Blacksmith (armor: {@link ArmorSalvage}, same list): rolls make lots of spare weapons, so unwanted ones turn into coins
 * (Diablo/Borderlands style vendoring). One click per weapon from a list, "are you sure?" for Epic and better,
 * and a "salvage all" button that only takes the lowest rarities and never the weapon in your hand.
 * Each row carries the slot and a fingerprint of the item, so a stale list can never salvage the wrong thing.
 */
public final class Salvage {
    private Salvage() {}

    /** Most rows shown at once; the rest show after the first ones go. */
    static final int MAX_ROWS = 12;
    private static final int OFFHAND = Inventory.SLOT_OFFHAND;

    /** A weapon the player could salvage. */
    record Entry(int slot, ItemStack stack, String rarity, int rank, int coins, int check) {}

    /** Inventory slots that can hold a weapon to salvage: the 36 bag slots and the offhand. */
    private static List<Integer> slots() {
        List<Integer> s = new ArrayList<>();
        for (int i = 0; i < 36; i++) s.add(i);
        s.add(OFFHAND);
        return s;
    }

    static int check(ItemStack stack) {
        return Math.floorMod(ItemStack.hashItemAndComponents(stack), 1_000_000);
    }

    @Nullable
    private static Entry entry(ServerPlayer p, int slot) {
        if (slot < 0 || (slot >= 36 && slot != OFFHAND)) return null;
        ItemStack stack = p.getInventory().getItem(slot);
        if (!WeaponRolls.isWeapon(stack)) return null;
        WeaponRollSettings.Roll roll = WeaponRolls.roll(stack);
        String rarity = roll == null ? "" : roll.rarity();
        int rank = roll == null ? -1 : Definitions.weaponRolls().rank(rarity);
        return new Entry(slot, stack, rarity, rank, Definitions.salvage().price(rarity), check(stack));
    }

    static List<Entry> entries(ServerPlayer p) {
        List<Entry> out = new ArrayList<>();
        for (int slot : slots()) {
            Entry e = entry(p, slot);
            if (e != null) out.add(e);
        }
        out.sort(Comparator.comparingInt(Entry::rank).thenComparingInt(Entry::slot));
        return out;
    }

    private static String rarityName(String rarity) {
        if (rarity.isEmpty()) return "Unrolled";
        WeaponRollSettings.Rarity r = Definitions.weaponRolls().rarity(rarity);
        return r == null ? rarity : r.name();
    }

    private static String icon(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static boolean bulkable(ServerPlayer p, Entry e) {
        SalvageSettings s = Definitions.salvage();
        return e.slot() != p.getInventory().selected && e.rank() <= Definitions.weaponRolls().rank(s.bulkUpTo());
    }

    private static boolean needsConfirm(Entry e) {
        int from = Definitions.weaponRolls().rank(Definitions.salvage().confirmFrom());
        return from >= 0 && e.rank() >= from;
    }

    private static Component tooFar() {
        return Chat.error("Stand next to the " + NpcManager.Role.BLACKSMITH.title() + " to salvage weapons.");
    }

    /** The salvage list, from the Blacksmith's dialog. */
    public static Component open(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) return tooFar();
        List<Entry> list = entries(p);
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.BLACKSMITH.title(), "minecraft:grindstone");
        d.subtitle("Salvage weapons and armor for coins");
        if (list.isEmpty() && !ArmorSalvage.any(p)) {
            d.greet("You've no spare weapons or armor on you. Bring me the ones you don't want.");
            d.action("minecraft:iron_sword", "Buy gear", "Class weapons and armor sets", "kingdom shop open blacksmith");
            d.close("Goodbye");
            ClientSync.openDialog(p, d);
            return Component.empty();
        }
        d.greet("I'll melt down whatever you don't need and pay you for the steel.");
        int bulk = 0;
        int bulkCoins = 0;
        for (Entry e : list) {
            if (bulkable(p, e)) {
                bulk++;
                bulkCoins += e.coins();
            }
        }
        if (bulk > 0) {
            d.action("minecraft:grindstone", "Salvage all " + rarityName(Definitions.salvage().bulkUpTo()) + " (" + bulk + ")",
                    bulkCoins + " coins · keeps the weapon in your hand", "kingdom town salvage all");
        }
        if (!list.isEmpty()) d.section("Your weapons");
        int shown = 0;
        for (Entry e : list) {
            if (shown++ >= MAX_ROWS) break;
            String where = e.slot() == p.getInventory().selected ? " · in your hand" : e.slot() == OFFHAND ? " · off hand" : "";
            d.action(icon(e.stack()), e.stack().getHoverName().getString(),
                    rarityName(e.rarity()) + " · " + e.coins() + " coins" + where,
                    "kingdom town salvage " + e.slot() + " " + e.check());
        }
        if (list.size() > MAX_ROWS) d.line((list.size() - MAX_ROWS) + " more after these.");
        ArmorSalvage.rows(p, d);
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** Salvages one weapon from a list row. Epic and better ask first unless {@code confirmed}. */
    public static Component salvage(ServerPlayer p, int slot, int check, boolean confirmed) {
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) return tooFar();
        Entry e = entry(p, slot);
        if (e == null || e.check() != check) {
            open(p);
            return Chat.error("That weapon moved or changed. Here's your list again.");
        }
        if (!confirmed && needsConfirm(e)) {
            ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.BLACKSMITH.title(), "minecraft:grindstone");
            d.subtitle("Salvage weapons for coins");
            d.greet("That's a fine piece. Melt it down for good?");
            d.chip(rarityName(e.rarity()), "warn");
            d.action(icon(e.stack()), "Yes, salvage " + e.stack().getHoverName().getString(),
                    e.coins() + " coins · this can't be undone", "kingdom town salvage " + slot + " " + check + " confirm");
            d.action("minecraft:arrow", "No, keep it", "Back to the list", "kingdom town salvage");
            d.close("Goodbye");
            ClientSync.openDialog(p, d);
            return Component.empty();
        }
        String name = e.stack().getHoverName().getString();
        p.getInventory().setItem(slot, ItemStack.EMPTY);
        Coins.give(p, e.coins(), "salvaged " + name);
        effects(p);
        if (anything(p)) open(p);
        return Component.literal("Salvaged " + name + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Salvages every low-rarity weapon except the one in hand. */
    public static Component salvageAll(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) return tooFar();
        int count = 0;
        long coins = 0;
        for (Entry e : entries(p)) {
            if (!bulkable(p, e)) continue;
            p.getInventory().setItem(e.slot(), ItemStack.EMPTY);
            count++;
            coins += e.coins();
        }
        if (count == 0) return Chat.info("Nothing to salvage.");
        Coins.give(p, coins, "salvaged " + count + " weapon" + (count == 1 ? "" : "s"));
        effects(p);
        if (anything(p)) open(p);
        return Component.literal("Salvaged " + count + " weapon" + (count == 1 ? "" : "s") + ".").withStyle(ChatFormatting.GREEN);
    }

    /** True while the player still carries a weapon or armor piece the Blacksmith would take. */
    static boolean anything(ServerPlayer p) {
        return !entries(p).isEmpty() || ArmorSalvage.any(p);
    }

    private static void effects(ServerPlayer p) {
        p.level().playSound(null, p.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.8f, 1.0f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.2f);
    }

    // ------------------------------------------------------------ self test

    /** {@code hero} must stand next to a Blacksmith. Returns problems, empty when fine. */
    public static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        var data = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(hero.server);
        var r = data.player(hero.getUUID());
        Inventory inv = hero.getInventory();
        inv.clearContent();
        inv.selected = 0;
        SalvageSettings s = Definitions.salvage();
        java.util.Random rnd = new java.util.Random(7);
        ItemStack held = new ItemStack(net.minecraft.world.item.Items.IRON_SWORD);
        WeaponRolls.write(held, Definitions.weaponRolls().roll(rnd, "common", true));
        ItemStack common = new ItemStack(net.minecraft.world.item.Items.STONE_SWORD);
        ItemStack epic = new ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
        ItemStack bow = new ItemStack(net.minecraft.world.item.Items.BOW);
        ItemStack dirt = new ItemStack(net.minecraft.world.item.Items.DIRT, 5);
        inv.setItem(0, held);
        inv.setItem(3, common);
        inv.setItem(5, epic);
        inv.setItem(7, bow);
        inv.setItem(8, dirt);
        // Rolls are written after the stacks sit in the inventory, the same object
        forceRarity(common, "common", rnd);
        forceRarity(epic, "epic", rnd);
        forceRarity(bow, "uncommon", rnd);
        if (entries(hero).size() != 4) bad.add("salvage list has " + entries(hero).size() + " weapons, expected 4");
        if (!entries(hero).isEmpty() && entries(hero).get(0).rank() != 0) bad.add("salvage list not sorted lowest rarity first");

        long before = r.coins;
        salvageAll(hero);
        if (!inv.getItem(3).isEmpty()) bad.add("salvage all left the common weapon");
        if (inv.getItem(0).isEmpty()) bad.add("salvage all took the weapon in hand");
        if (inv.getItem(5).isEmpty() || inv.getItem(7).isEmpty()) bad.add("salvage all took a weapon above " + s.bulkUpTo());
        if (inv.getItem(8).getCount() != 5) bad.add("salvage touched a non-weapon");
        if (r.coins - before != s.price("common")) bad.add("salvage all paid " + (r.coins - before) + ", expected " + s.price("common"));

        // stale fingerprint: refused
        before = r.coins;
        salvage(hero, 7, check(bow) + 1, false);
        if (inv.getItem(7).isEmpty() || r.coins != before) bad.add("salvage with a stale fingerprint went through");
        // uncommon: one click
        salvage(hero, 7, check(bow), false);
        if (!inv.getItem(7).isEmpty() || r.coins - before != s.price("uncommon")) bad.add("single salvage of an uncommon bow failed");
        // epic: asks first, then pays on confirm
        before = r.coins;
        salvage(hero, 5, check(epic), false);
        if (inv.getItem(5).isEmpty() || r.coins != before) bad.add("epic salvage didn't ask first");
        salvage(hero, 5, check(epic), true);
        if (!inv.getItem(5).isEmpty() || r.coins - before != s.price("epic")) bad.add("confirmed epic salvage failed");
        // not a weapon slot
        salvage(hero, 8, check(dirt), true);
        if (inv.getItem(8).getCount() != 5) bad.add("salvaged dirt");
        data.setDirty();
        inv.clearContent();
        bad.addAll(ArmorSalvage.selfTest(hero));
        data.setDirty();
        return bad;
    }

    private static void forceRarity(ItemStack stack, String rarity, java.util.Random rnd) {
        WeaponRollSettings w = Definitions.weaponRolls();
        WeaponRollSettings.Roll roll = w.roll(rnd, rarity, !(stack.getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem));
        // the floor can roll higher, so pin the rarity to the one asked for
        WeaponRolls.write(stack, new WeaponRollSettings.Roll(rarity, roll.damage(), roll.perks(), roll.element(), roll.elementChance(),
                roll.prefix(), roll.title()));
    }
}
