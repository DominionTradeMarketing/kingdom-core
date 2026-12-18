package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.GearTiers;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.GearPath;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.GearLadder;
import com.dominiontrademarketing.kingdomcore.rules.SalvageSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Armor salvage at the town Blacksmith, next to weapon salvage (owner ask, 2026-12-18). The 10-tier ladder leaves a
 * pile of outgrown pieces, so they turn into coins, and from tier 3 also into one of the tier's part (the alloy or
 * ingot of the piece's last upgrade). That's a refund, never a profit: the piece below and the monster part it took
 * stay spent. Only armor in the bag is offered, never what you wear; "salvage outgrown" takes only pieces below what
 * you wear in the same slot; and your best piece for a slot asks first, because the next forge needs it.
 */
public final class ArmorSalvage {
    private ArmorSalvage() {}

    /** An armor piece the player could salvage. {@code part} is air when none comes back. */
    record Entry(int slot, ItemStack stack, int tier, int coins, Item part, boolean outgrown, int check) {}

    private static SalvageSettings.Armor settings() {
        return Definitions.salvage().armor();
    }

    /** The tier of the piece worn in the same slot as {@code piece} (0 = nothing or not ladder gear, -1 = nothing). */
    private static int wornTier(ServerPlayer p, ArmorItem piece) {
        ItemStack worn = p.getItemBySlot(piece.getEquipmentSlot());
        return worn.isEmpty() ? -1 : GearTiers.tierOf(worn);
    }

    @Nullable
    private static Entry entry(ServerPlayer p, int slot) {
        if (slot < 0 || slot >= 36) return null;
        ItemStack stack = p.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof ArmorItem armor)) return null;
        int tier = GearTiers.tierOf(stack);
        Item part = Items.AIR;
        if (settings().givesPart(tier)) {
            GearLadder.Tier t = GearTiers.ladder().tier(tier);
            ResourceLocation id = t == null || t.part().isEmpty() ? null : ResourceLocation.tryParse(t.part());
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) part = BuiltInRegistries.ITEM.get(id);
        }
        boolean outgrown = wornTier(p, armor) > tier;
        return new Entry(slot, stack, tier, settings().price(tier), part, outgrown, Salvage.check(stack));
    }

    static List<Entry> entries(ServerPlayer p) {
        List<Entry> out = new ArrayList<>();
        for (int slot = 0; slot < 36; slot++) {
            Entry e = entry(p, slot);
            if (e != null) out.add(e);
        }
        out.sort(Comparator.comparing((Entry e) -> !e.outgrown()).thenComparingInt(Entry::tier).thenComparingInt(Entry::slot));
        return out;
    }

    /** True if a single salvage of this piece asks "are you sure?" first. */
    static boolean needsConfirm(ServerPlayer p, Entry e) {
        return !e.outgrown() || e.tier() >= settings().confirmFrom();
    }

    private static String reward(Entry e) {
        String coins = e.coins() + " coins";
        return e.part() == Items.AIR ? coins : coins + " + 1 " + GearPath.name(e.part());
    }

    private static String tierText(Entry e) {
        return e.tier() > 0 ? "Tier " + e.tier() : "Plain armor";
    }

    /** Adds the armor rows to the Blacksmith's salvage list. */
    static void rows(ServerPlayer p, ClientSync.Dialog d) {
        List<Entry> list = entries(p);
        if (list.isEmpty()) return;
        int bulk = 0;
        int bulkCoins = 0;
        for (Entry e : list) {
            if (!e.outgrown()) continue;
            bulk++;
            bulkCoins += e.coins();
        }
        d.section("Your spare armor");
        if (bulk > 0) {
            d.action("minecraft:grindstone", "Salvage outgrown armor (" + bulk + ")",
                    bulkCoins + " coins and any parts · only pieces below what you wear", "kingdom town salvage armor all");
        }
        int shown = 0;
        for (Entry e : list) {
            if (shown++ >= Salvage.MAX_ROWS) break;
            d.action(BuiltInRegistries.ITEM.getKey(e.stack().getItem()).toString(), e.stack().getHoverName().getString(),
                    tierText(e) + " · " + reward(e) + (e.outgrown() ? " · outgrown" : " · your best for that slot"),
                    "kingdom town salvage armor " + e.slot() + " " + e.check());
        }
        if (list.size() > Salvage.MAX_ROWS) d.line((list.size() - Salvage.MAX_ROWS) + " more pieces after these.");
    }

    static boolean any(ServerPlayer p) {
        return !entries(p).isEmpty();
    }

    /** Salvages one piece from a list row. The best piece for a slot and high tiers ask first unless {@code confirmed}. */
    public static Component salvage(ServerPlayer p, int slot, int check, boolean confirmed) {
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) return Chat.error("Stand next to the " + NpcManager.Role.BLACKSMITH.title() + " to salvage armor.");
        Entry e = entry(p, slot);
        if (e == null || e.check() != check) {
            Salvage.open(p);
            return Chat.error("That piece moved or changed. Here's your list again.");
        }
        if (!confirmed && needsConfirm(p, e)) {
            ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.BLACKSMITH.title(), "minecraft:grindstone");
            d.subtitle("Salvage armor");
            d.greet(e.outgrown() ? "Good steel, that. Melt it down for good?"
                    : "That's the best you've got for that slot. You'll need it to forge the next tier. Melt it anyway?");
            d.chip(tierText(e), "warn");
            d.action(BuiltInRegistries.ITEM.getKey(e.stack().getItem()).toString(), "Yes, salvage " + e.stack().getHoverName().getString(),
                    reward(e) + " · this can't be undone", "kingdom town salvage armor " + slot + " " + check + " confirm");
            d.action("minecraft:arrow", "No, keep it", "Back to the list", "kingdom town salvage");
            d.close("Goodbye");
            ClientSync.openDialog(p, d);
            return Component.empty();
        }
        String name = e.stack().getHoverName().getString();
        pay(p, List.of(e), "salvaged " + name);
        if (Salvage.anything(p)) Salvage.open(p);
        return Component.literal("Salvaged " + name + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Salvages every outgrown piece in the bag. */
    public static Component salvageOutgrown(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) return Chat.error("Stand next to the " + NpcManager.Role.BLACKSMITH.title() + " to salvage armor.");
        List<Entry> take = entries(p).stream().filter(Entry::outgrown).toList();
        if (take.isEmpty()) return Chat.info("No outgrown armor in your bag.");
        pay(p, take, "salvaged " + take.size() + " armor piece" + (take.size() == 1 ? "" : "s"));
        if (Salvage.anything(p)) Salvage.open(p);
        return Component.literal("Salvaged " + take.size() + " armor piece" + (take.size() == 1 ? "" : "s") + ".").withStyle(ChatFormatting.GREEN);
    }

    private static void pay(ServerPlayer p, List<Entry> take, String why) {
        Inventory inv = p.getInventory();
        long coins = 0;
        List<ItemStack> parts = new ArrayList<>();
        for (Entry e : take) {
            inv.setItem(e.slot(), ItemStack.EMPTY);
            coins += e.coins();
            if (e.part() != Items.AIR) parts.add(new ItemStack(e.part()));
        }
        Coins.give(p, coins, why);
        for (ItemStack part : parts) {
            if (!inv.add(part)) p.drop(part, false);
        }
        p.level().playSound(null, p.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.8f, 0.9f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.2f);
    }

    // ------------------------------------------------------------ self test

    /** {@code hero} must stand next to a Blacksmith. Returns problems, empty when fine. */
    static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        var r = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(hero.server).player(hero.getUUID());
        Inventory inv = hero.getInventory();
        inv.clearContent();
        for (EquipmentSlot s : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) hero.setItemSlot(s, ItemStack.EMPTY);
        SalvageSettings.Armor a = settings();
        Item t1 = item("levy_helmet");
        Item t3 = item("trollhewn_helmet");
        Item t6 = item("kingsward_helmet");
        Item naga = item("naga_steel");
        if (t1 == Items.AIR || t3 == Items.AIR || t6 == Items.AIR || naga == Items.AIR) {
            bad.add("armor salvage test items missing");
            return bad;
        }
        // wearing tier 3: the tier 1 helmet and a vanilla one are outgrown; a spare tier 6 one is not
        hero.setItemSlot(EquipmentSlot.HEAD, new ItemStack(t3));
        inv.setItem(1, new ItemStack(t1));
        inv.setItem(2, new ItemStack(Items.IRON_HELMET));
        inv.setItem(3, new ItemStack(t6));
        inv.setItem(4, new ItemStack(t3));
        inv.setItem(5, new ItemStack(Items.DIRT, 4));
        List<Entry> list = entries(hero);
        if (list.size() != 4) bad.add("armor salvage list has " + list.size() + " pieces, expected 4 (worn armor and dirt excluded)");
        if (list.stream().filter(Entry::outgrown).count() != 2) bad.add("expected 2 outgrown pieces, got " + list.stream().filter(Entry::outgrown).count());

        long before = r.coins;
        salvageOutgrown(hero);
        if (!inv.getItem(1).isEmpty() || !inv.getItem(2).isEmpty()) bad.add("salvage outgrown left a lower piece");
        if (inv.getItem(3).isEmpty() || inv.getItem(4).isEmpty()) bad.add("salvage outgrown took a piece that isn't below what's worn");
        if (r.coins - before != a.price(1) + a.price(0)) bad.add("salvage outgrown paid " + (r.coins - before) + ", expected " + (a.price(1) + a.price(0)));
        if (hero.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) bad.add("salvage took the worn helmet");
        if (inv.getItem(5).getCount() != 4) bad.add("armor salvage touched dirt");

        // a same-tier spare: asks first, then pays coins and one Naga Steel back
        before = r.coins;
        int check = Salvage.check(inv.getItem(4));
        salvage(hero, 4, check + 1, true);
        if (inv.getItem(4).isEmpty()) bad.add("armor salvage with a stale fingerprint went through");
        salvage(hero, 4, check, false);
        if (inv.getItem(4).isEmpty() || r.coins != before) bad.add("salvaging your best piece didn't ask first");
        salvage(hero, 4, check, true);
        if (!inv.getItem(4).isEmpty()) bad.add("confirmed armor salvage failed");
        if (r.coins - before != a.price(3)) bad.add("tier 3 piece paid " + (r.coins - before) + ", expected " + a.price(3));
        if (a.givesPart(3) && inv.countItem(naga) != 1) bad.add("tier 3 piece didn't give back a Naga Steel");
        inv.clearContent();
        hero.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        return bad;
    }

    private static Item item(String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("kingdom_core", path);
        return BuiltInRegistries.ITEM.containsKey(id) ? BuiltInRegistries.ITEM.get(id) : Items.AIR;
    }
}
