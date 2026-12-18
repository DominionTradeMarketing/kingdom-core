package com.dominiontrademarketing.kingdomcore.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.kingdom.Kingdoms;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.qol.Pouch;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Clan storage (person 2026-12-18: "the clan should have one too for materials, you shouldn't have to actually use
 * chests, you should just be able to transfer stuff into the clan storage and upgrade the storehouse for more space").
 * After Guild Wars 2's material storage and guild vault and the WoW guild bank: materials go in from your inventory or
 * pouch, from anywhere, with no chests; any clan member can take them out; a log shows who put in or took what. It is
 * the clan stock ({@link Clan#stock}) that production fills and stations, building and raids already use, so the
 * Storehouse's levels set how much of each item it holds (kingdom_settings/production.json, storehouse_cap).
 */
public final class ClanStorage {
    private ClanStorage() {}

    @javax.annotation.Nullable
    static Clan clanOf(ServerPlayer p) {
        return KingdomData.get(p.server).clanOf(p.getUUID());
    }

    /** How much of each item the clan's storage holds now. */
    public static int cap(Clan clan) {
        return Definitions.production().cap(clan.levelOf("storehouse"));
    }

    /** Room left for an item: the cap minus what's there (never below 0; raid loot can go over the cap). */
    public static int room(Clan clan, String itemId) {
        return Math.max(0, cap(clan) - clan.stock.getOrDefault(itemId, 0));
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static void added(ServerPlayer p, Clan clan, String itemId, int n) {
        if (n == 0) return;
        Map<String, Integer> kept = StorageData.get(p.server).kept(clan.id);
        if (n > 0) {
            clan.stock.merge(itemId, n, Integer::sum);
            kept.merge(itemId, n, Integer::sum);
        } else {
            int left = clan.stock.getOrDefault(itemId, 0) + n;
            if (left > 0) clan.stock.put(itemId, left);
            else clan.stock.remove(itemId);
            int k = Math.min(kept.getOrDefault(itemId, 0), Math.max(0, left));
            if (k > 0) kept.put(itemId, k);
            else kept.remove(itemId);
        }
        StorageData.get(p.server).addLog(clan.id, p.getGameProfile().getName(), itemId, n);
        KingdomData.get(p.server).setDirty();
    }

    private static final Component NO_CLAN = Chat.error("You're not in a clan. Join or start one to share a clan storage.");

    /**
     * The Steward's sale of produced goods (Production): sells what production.json lists, but never what members put
     * in by hand (a player storing oak logs keeps them). Returns the coins.
     */
    public static long sellProduced(Map<String, Double> sell, Clan clan, @javax.annotation.Nullable net.minecraft.server.MinecraftServer server) {
        Map<String, Integer> kept = server == null ? Map.of() : StorageData.get(server).kept(clan.id);
        Map<String, Integer> sellable = new LinkedHashMap<>();
        Map<String, Integer> hold = new LinkedHashMap<>();
        for (String id : sell.keySet()) {
            int have = clan.stock.getOrDefault(id, 0);
            if (have <= 0) continue;
            int k = Math.min(have, kept.getOrDefault(id, 0));
            hold.put(id, k);
            sellable.put(id, have - k);
        }
        long coins = com.dominiontrademarketing.kingdomcore.rules.ProductionSettings.sell(sell, sellable);
        for (Map.Entry<String, Integer> e : hold.entrySet()) {
            int n = sellable.getOrDefault(e.getKey(), 0) + e.getValue();
            if (n > 0) clan.stock.put(e.getKey(), n);
            else clan.stock.remove(e.getKey());
        }
        // things used up (stations, building, raids) come off the kept counts too
        if (server != null) {
            kept.entrySet().removeIf(e -> {
                int have = clan.stock.getOrDefault(e.getKey(), 0);
                if (have < e.getValue()) e.setValue(have);
                return e.getValue() <= 0;
            });
        }
        return coins;
    }

    // ------------------------------------------------------------ screen

    public static Component open(ServerPlayer p) {
        Clan clan = clanOf(p);
        if (clan == null) return NO_CLAN;
        send(p, clan);
        return Component.empty();
    }

    static void send(ServerPlayer p, Clan clan) {
        KingdomPayloads.send(p, new KingdomPayloads.OpenScreen("clan_storage", json(p, clan).toString()));
    }

    public static JsonObject json(ServerPlayer p, Clan clan) {
        JsonObject o = new JsonObject();
        o.addProperty("clan", clan.name);
        JsonArray stock = new JsonArray();
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(clan.stock.entrySet());
        sorted.sort(Map.Entry.comparingByKey());
        for (Map.Entry<String, Integer> e : sorted) {
            if (e.getValue() <= 0) continue;
            JsonObject j = new JsonObject();
            j.addProperty("id", e.getKey());
            j.addProperty("count", e.getValue());
            stock.add(j);
        }
        o.add("stock", stock);
        int level = clan.levelOf("storehouse");
        o.addProperty("storehouse", level);
        o.addProperty("cap", cap(clan));
        int maxLevel = Definitions.production().storehouseCap().length;
        o.addProperty("nextCap", level >= maxLevel ? -1 : Definitions.production().cap(level + 1));
        JsonArray pouch = new JsonArray();
        PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
        List<Map.Entry<String, Long>> ps = new ArrayList<>(r.pouch.entrySet());
        ps.sort(Map.Entry.comparingByKey());
        for (Map.Entry<String, Long> e : ps) {
            if (e.getValue() <= 0) continue;
            JsonObject j = new JsonObject();
            j.addProperty("id", e.getKey());
            j.addProperty("count", e.getValue());
            pouch.add(j);
        }
        o.add("pouch", pouch);
        JsonArray log = new JsonArray();
        long now = System.currentTimeMillis();
        for (StorageData.LogEntry e : StorageData.get(p.server).log(clan.id)) {
            JsonObject j = new JsonObject();
            j.addProperty("who", e.who());
            j.addProperty("id", e.item());
            j.addProperty("count", e.count());
            j.addProperty("ago", ago(now - e.at()));
            log.add(j);
        }
        o.add("log", log);
        o.addProperty("materials", carriedMaterials(p, clan));
        return o;
    }

    /** "now", "5m", "3h", "2d" */
    static String ago(long ms) {
        long m = Math.max(0, ms) / 60_000;
        if (m < 1) return "now";
        if (m < 60) return m + "m";
        if (m < 48 * 60) return (m / 60) + "h";
        return (m / (24 * 60)) + "d";
    }

    /** How many kingdom materials "Deposit materials" would move (inventory and pouch). */
    static long carriedMaterials(ServerPlayer p, Clan clan) {
        Set<String> wanted = Kingdoms.materialIds(clan);
        long n = 0;
        for (ItemStack s : p.getInventory().items) if (Pouch.fits(s) && wanted.contains(id(s.getItem()))) n += s.getCount();
        for (Map.Entry<String, Long> e : KingdomData.get(p.server).player(p.getUUID()).pouch.entrySet()) if (wanted.contains(e.getKey())) n += e.getValue();
        return n;
    }

    // ------------------------------------------------------------ putting in

    /** Inventory slot (0-35) into the storage; with {@code all}, every stack of that item. Plain stackable items only. */
    public static Component putSlot(ServerPlayer p, int slot, boolean all) {
        Clan clan = clanOf(p);
        if (clan == null) return NO_CLAN;
        Inventory inv = p.getInventory();
        if (slot < 0 || slot >= inv.items.size()) return Chat.error("No such slot.");
        ItemStack first = inv.items.get(slot);
        if (first.isEmpty()) return Component.empty();
        if (!Pouch.fits(first)) return Chat.error(first.getMaxStackSize() <= 1
                ? "Clan storage holds materials. Put gear in your Vault." : "Named or enchanted items can't go in clan storage.");
        Item item = first.getItem();
        String id = id(item);
        int room = room(clan, id);
        int moved = 0;
        for (int i = 0; i < inv.items.size() && room > 0; i++) {
            if (i != slot && !all) continue;
            ItemStack s = inv.items.get(i);
            if (!Pouch.fits(s) || s.getItem() != item) continue;
            int n = Math.min(room, s.getCount());
            s.shrink(n);
            room -= n;
            moved += n;
        }
        inv.setChanged();
        added(p, clan, id, moved);
        send(p, clan);
        if (moved > 0) sound(p, true);
        return room <= 0 && moved == 0 ? full(clan, id) : Component.empty();
    }

    /** {@code amount} of an item from the pouch into the storage ({@code -1} = all of it). */
    public static Component putPouch(ServerPlayer p, String itemId, long amount) {
        Clan clan = clanOf(p);
        if (clan == null) return NO_CLAN;
        long have = Pouch.count(p, itemId);
        if (have <= 0) return Chat.error("Your pouch has none of that.");
        long want = amount < 0 ? have : Math.min(have, amount);
        int n = (int) Math.min(want, room(clan, itemId));
        if (n <= 0) return full(clan, itemId);
        Pouch.take(p, itemId, n);
        added(p, clan, itemId, n);
        send(p, clan);
        sound(p, true);
        return Component.empty();
    }

    /**
     * "Deposit materials": every kingdom material (building and station inputs, boss materials) from the inventory
     * and the pouch, as much as the Storehouse has room for. Also what the Kingdom Book's "Deposit my materials" does.
     */
    public static Component depositMaterials(ServerPlayer p) {
        return depositMaterials(p, true);
    }

    /** {@link #depositMaterials(ServerPlayer)}; {@code screen} re-sends the storage screen (not from the Kingdom Book). */
    public static Component depositMaterials(ServerPlayer p, boolean screen) {
        Clan clan = clanOf(p);
        if (clan == null) return NO_CLAN;
        Set<String> wanted = Kingdoms.materialIds(clan);
        Map<String, Integer> moved = new LinkedHashMap<>();
        boolean capped = false;
        Inventory inv = p.getInventory();
        for (ItemStack s : inv.items) {
            if (!Pouch.fits(s)) continue;
            String id = id(s.getItem());
            if (!wanted.contains(id)) continue;
            int n = Math.min(s.getCount(), room(clan, id) - moved.getOrDefault(id, 0));
            if (n < s.getCount()) capped = true;
            if (n <= 0) continue;
            s.shrink(n);
            moved.merge(id, n, Integer::sum);
        }
        PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
        for (String id : new ArrayList<>(r.pouch.keySet())) {
            if (!wanted.contains(id)) continue;
            long have = r.pouch.getOrDefault(id, 0L);
            int n = (int) Math.min(have, room(clan, id) - moved.getOrDefault(id, 0));
            if (n < have) capped = true;
            if (n <= 0) continue;
            Pouch.take(p, id, n);
            moved.merge(id, n, Integer::sum);
        }
        inv.setChanged();
        moved.forEach((id, n) -> added(p, clan, id, n));
        if (screen) send(p, clan);
        if (moved.isEmpty()) return capped ? Chat.error("The clan storage is full for those materials. Upgrade the Storehouse for more space.")
                : Chat.info("You aren't carrying any kingdom materials.");
        sound(p, true);
        return Component.literal("Put in clan storage: " + Kingdoms.describe(moved) + "."
                + (capped ? " Some didn't fit: upgrade the Storehouse for more space." : "")).withStyle(net.minecraft.ChatFormatting.GREEN);
    }

    private static Component full(Clan clan, String itemId) {
        return Chat.error("Clan storage is full of " + name(itemId) + " (" + cap(clan) + "). Upgrade the Storehouse for more space.");
    }

    static String name(String itemId) {
        Item item = item(itemId);
        return item == null ? itemId : item.getDescription().getString();
    }

    @javax.annotation.Nullable
    static Item item(String itemId) {
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null) return null;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? null : item;
    }

    // ------------------------------------------------------------ taking out

    /**
     * Takes an item out: {@code mode} "stack" = one stack into the inventory, "all" = as much as the inventory holds,
     * "pouch" = all of it into your pouch (plain items have no size limit there).
     */
    public static Component take(ServerPlayer p, String itemId, String mode) {
        return take(p, itemId, mode, true);
    }

    /** {@link #take(ServerPlayer, String, String)}; {@code screen} re-sends the storage screen. */
    public static Component take(ServerPlayer p, String itemId, String mode, boolean screen) {
        Clan clan = clanOf(p);
        if (clan == null) return NO_CLAN;
        int have = clan.stock.getOrDefault(itemId, 0);
        Item item = item(itemId);
        if (have <= 0 || item == null) {
            if (screen) send(p, clan);
            return Chat.error("The clan storage has none of that.");
        }
        int moved;
        if (mode.equals("pouch")) {
            ItemStack probe = new ItemStack(item);
            if (!Pouch.fits(probe)) return Chat.error("That can't go in the pouch.");
            moved = have;
            probe.setCount(have);
            Pouch.add(p, probe);
        } else {
            int want = mode.equals("all") ? have : Math.min(have, item.getDefaultMaxStackSize());
            moved = 0;
            while (moved < want) {
                int n = Math.min(item.getDefaultMaxStackSize(), want - moved);
                ItemStack s = new ItemStack(item, n);
                p.getInventory().add(s);
                moved += n - s.getCount();
                if (!s.isEmpty()) break;
            }
            if (moved == 0) {
                if (screen) send(p, clan);
                return Chat.error("Your inventory is full. Shift-click to take it into your pouch.");
            }
        }
        added(p, clan, itemId, -moved);
        if (screen) send(p, clan);
        sound(p, false);
        return Component.empty();
    }

    private static void sound(ServerPlayer p, boolean in) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), in ? SoundEvents.BUNDLE_INSERT : SoundEvents.BUNDLE_REMOVE_ONE,
                SoundSource.PLAYERS, 0.5f, in ? 0.8f : 1.0f);
    }

    // ------------------------------------------------------------ boot check

    /** Two fake players in one clan: put in from inventory and pouch, the Storehouse cap, take out three ways, the log, saving. */
    public static String selfTest(ServerPlayer hero, ServerPlayer friend) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(hero.server);
        String clanId = "storage_selftest";
        Clan clan = new Clan(clanId, "Storage Test", hero.getUUID());
        clan.members.add(friend.getUUID());
        Clan oldHero = data.clanOf(hero.getUUID());
        Clan oldFriend = data.clanOf(friend.getUUID());
        if (oldHero != null) oldHero.members.remove(hero.getUUID());
        if (oldFriend != null) oldFriend.members.remove(friend.getUUID());
        data.clans().put(clanId, clan);
        PlayerRecord hr = data.player(hero.getUUID());
        Map<String, Long> heroPouch = new LinkedHashMap<>(hr.pouch);
        Inventory inv = hero.getInventory();
        inv.clearContent();
        friend.getInventory().clearContent();
        try {
            int cap = cap(clan);
            if (cap != Definitions.production().cap(0)) bad.add("cap with no Storehouse " + cap);
            // inventory: one stack, then all of an item; gear stays out
            inv.items.set(3, new ItemStack(Items.IRON_INGOT, 20));
            inv.items.set(4, new ItemStack(Items.IRON_INGOT, 30));
            inv.items.set(5, new ItemStack(Items.IRON_SWORD));
            putSlot(hero, 3, false);
            if (clan.stock.getOrDefault("minecraft:iron_ingot", 0) != 20 || inv.items.get(4).getCount() != 30) bad.add("put one stack: " + clan.stock);
            putSlot(hero, 4, true);
            if (clan.stock.getOrDefault("minecraft:iron_ingot", 0) != 50 || inv.countItem(Items.IRON_INGOT) != 0) bad.add("put all iron: " + clan.stock);
            putSlot(hero, 5, false);
            if (inv.items.get(5).isEmpty() || clan.stock.containsKey("minecraft:iron_sword")) bad.add("a sword went in clan storage");
            // pouch: some, then all
            hr.pouch.put("minecraft:string", 100L);
            putPouch(hero, "minecraft:string", 40);
            putPouch(hero, "minecraft:string", -1);
            if (clan.stock.getOrDefault("minecraft:string", 0) != 100 || Pouch.count(hero, "minecraft:string") != 0) bad.add("pouch to storage: " + clan.stock);
            // the cap: only what fits goes in, the rest stays in the pouch
            hr.pouch.put("minecraft:bone", (long) cap + 50);
            putPouch(hero, "minecraft:bone", -1);
            if (clan.stock.getOrDefault("minecraft:bone", 0) != cap || Pouch.count(hero, "minecraft:bone") != 50) bad.add("cap: stored "
                    + clan.stock.getOrDefault("minecraft:bone", 0) + " of cap " + cap + ", pouch kept " + Pouch.count(hero, "minecraft:bone"));
            // a Storehouse raises the cap
            int[] caps = Definitions.production().storehouseCap();
            if (caps.length > 0) {
                clan.modules.add(new Clan.PlacedModule(clan.nextModuleId++, "storehouse", "stone", 1, hero.blockPosition(), 0, 0));
                if (cap(clan) != Math.max(Definitions.production().cap(0), caps[0])) bad.add("Storehouse I cap " + cap(clan));
                putPouch(hero, "minecraft:bone", -1);
                if (Pouch.count(hero, "minecraft:bone") != 0) bad.add("after the Storehouse the bones still didn't fit");
            }
            // taking out: a friend takes a stack, all into the inventory, and into the pouch
            take(friend, "minecraft:iron_ingot", "stack");
            if (friend.getInventory().countItem(Items.IRON_INGOT) != 50 || clan.stock.containsKey("minecraft:iron_ingot")) bad.add("friend took "
                    + friend.getInventory().countItem(Items.IRON_INGOT) + " iron of 50");
            take(friend, "minecraft:string", "all");
            if (friend.getInventory().countItem(Items.STRING) != 100) bad.add("take all string gave " + friend.getInventory().countItem(Items.STRING));
            int bones = clan.stock.getOrDefault("minecraft:bone", 0);
            take(hero, "minecraft:bone", "pouch");
            if (Pouch.count(hero, "minecraft:bone") != bones || clan.stock.containsKey("minecraft:bone")) bad.add("take bones into the pouch");
            // log: newest first, names and signs right, bursts joined
            List<StorageData.LogEntry> log = new ArrayList<>(StorageData.get(hero.server).log(clanId));
            if (log.isEmpty() || !log.get(0).who().equals(hero.getGameProfile().getName()) || log.get(0).count() != -bones) bad.add("log top " + (log.isEmpty() ? "empty" : log.get(0)));
            boolean friendTook = false;
            for (StorageData.LogEntry e : log) if (e.who().equals(friend.getGameProfile().getName()) && e.item().equals("minecraft:iron_ingot") && e.count() == -50) friendTook = true;
            if (!friendTook) bad.add("log has no line for the friend taking 50 iron: " + log);
            // deposit materials: kingdom materials from inventory and pouch; others stay
            Set<String> mats = Kingdoms.materialIds(clan);
            String mat = mats.isEmpty() ? null : mats.iterator().next();
            Item matItem = mat == null ? null : item(mat);
            if (matItem != null && Pouch.fits(new ItemStack(matItem))) {
                inv.clearContent();
                clan.stock.remove(mat);
                inv.items.set(10, new ItemStack(matItem, 3));
                inv.items.set(11, new ItemStack(Items.DIRT, 5));
                hr.pouch.put(mat, 4L);
                depositMaterials(hero);
                if (clan.stock.getOrDefault(mat, 0) != 7 || inv.countItem(Items.DIRT) != 5) bad.add("deposit materials moved " + clan.stock.getOrDefault(mat, 0) + " " + mat + " of 7");
            }
            // the Steward sells produced logs but never the ones a member put in
            inv.clearContent();
            inv.items.set(12, new ItemStack(Items.OAK_LOG, 10));
            putSlot(hero, 12, false);
            clan.stock.merge("minecraft:oak_log", 40, Integer::sum); // 40 "produced"
            Map<String, Double> sell = Map.of("minecraft:oak_log", 0.25);
            long coins = sellProduced(sell, clan, hero.server);
            if (clan.stock.getOrDefault("minecraft:oak_log", 0) != 10 || coins != 10) bad.add("Steward sale left "
                    + clan.stock.getOrDefault("minecraft:oak_log", 0) + " logs of the 10 put in, for " + coins + " coins (want 10)");
            take(friend, "minecraft:oak_log", "stack");
            if (StorageData.get(hero.server).kept(clanId).containsKey("minecraft:oak_log")) bad.add("kept count not cleared after taking the logs");
            StorageData.get(hero.server).kept(clanId).clear();
            // the screen data, and the screen for the client layout check
            JsonObject j = json(hero, clan);
            if (!j.has("stock") || !j.has("log") || !j.has("pouch")) bad.add("screen json " + j);
            for (String id : List.of("minecraft:oak_log", "minecraft:spruce_log", "minecraft:wheat", "minecraft:carrot", "minecraft:coal",
                    "minecraft:raw_iron", "minecraft:raw_copper", "minecraft:amethyst_shard", "minecraft:leather", "minecraft:feather"))
                clan.stock.put(id, 777);
            send(hero, clan);
            return bad.isEmpty() ? "OK" : "FAIL " + bad;
        } catch (RuntimeException e) {
            return "FAIL " + e;
        } finally {
            data.clans().remove(clanId);
            if (oldHero != null) oldHero.members.add(hero.getUUID());
            if (oldFriend != null) oldFriend.members.add(friend.getUUID());
            hr.pouch.clear();
            hr.pouch.putAll(heroPouch);
            inv.clearContent();
            friend.getInventory().clearContent();
            StorageData.get(hero.server).log(clanId).clear();
            StorageData.get(hero.server).kept(clanId).clear();
            data.setDirty();
        }
    }
}
