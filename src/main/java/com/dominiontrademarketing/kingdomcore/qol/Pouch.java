package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

/**
 * The loot pouch (after Hypixel SkyBlock's sacks): mob drops, ores and boss materials go into a bag with no size
 * limit when picked up, so the inventory doesn't fill up mid-fight. Nothing in it is lost on death. What goes in is
 * the item tag kingdom_core:pouch. Only plain stacks go in (no names, enchantments or rolls), so an item id is enough.
 * Quest hand-ins, kingdom building costs and station recipes count and take from the pouch too.
 * Open with P or the button in the inventory; take items out with a click.
 */
public final class Pouch {
    public static final TagKey<Item> POUCH = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "pouch"));

    private Pouch() {}

    /** Whether this stack can go in the pouch. */
    public static boolean fits(ItemStack stack) {
        return !stack.isEmpty() && stack.is(POUCH) && stack.getComponentsPatch().isEmpty();
    }

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /** How many of an item id the pouch holds. */
    public static long count(ServerPlayer p, String itemId) {
        return record(p).pouch.getOrDefault(itemId, 0L);
    }

    /** Puts a stack in the pouch (all of it). The caller empties the stack. */
    public static void add(ServerPlayer p, ItemStack stack) {
        PlayerRecord r = record(p);
        r.pouch.merge(id(stack.getItem()), (long) stack.getCount(), Long::sum);
        KingdomData.get(p.server).setDirty();
    }

    /** Takes up to {@code n} of an item id out of the pouch (nowhere, the caller uses them up). Returns how many came out. */
    public static long take(ServerPlayer p, String itemId, long n) {
        PlayerRecord r = record(p);
        long have = r.pouch.getOrDefault(itemId, 0L);
        long out = Math.min(have, Math.max(0, n));
        if (out <= 0) return 0;
        if (have - out <= 0) r.pouch.remove(itemId);
        else r.pouch.put(itemId, have - out);
        KingdomData.get(p.server).setDirty();
        return out;
    }

    // ------------------------------------------------------------ pick-up

    /** Picked-up pouch items skip the inventory. Runs before vanilla takes the item. */
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer p) || p.isSpectator()) return;
        ItemEntity item = event.getItemEntity();
        ItemStack stack = item.getItem();
        if (item.hasPickUpDelay() || !fits(stack) || event.canPickup().isFalse()) return;
        if (!record(p).pouchAuto) return;
        int count = stack.getCount();
        Titles.collected(p, item, stack.getItem(), count);
        add(p, stack);
        p.take(item, count);
        item.discard();
        event.setCanPickup(TriState.FALSE);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.35f,
                0.9f + p.getRandom().nextFloat() * 0.3f);
    }

    // ------------------------------------------------------------ screen and actions

    /** Opens (or refreshes) the pouch screen. */
    public static void open(ServerPlayer p) {
        KingdomPayloads.send(p, new KingdomPayloads.OpenScreen("pouch", json(p).toString()));
    }

    public static JsonObject json(ServerPlayer p) {
        PlayerRecord r = record(p);
        JsonObject o = new JsonObject();
        JsonArray items = new JsonArray();
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(r.pouch.entrySet());
        sorted.sort(Map.Entry.comparingByKey());
        long total = 0;
        for (Map.Entry<String, Long> e : sorted) {
            if (e.getValue() <= 0) continue;
            JsonObject j = new JsonObject();
            j.addProperty("id", e.getKey());
            j.addProperty("count", e.getValue());
            items.add(j);
            total += e.getValue();
        }
        o.add("items", items);
        o.addProperty("total", total);
        o.addProperty("auto", r.pouchAuto);
        o.addProperty("magnet", r.magnet);
        int canDeposit = 0;
        for (ItemStack s : p.getInventory().items) if (fits(s)) canDeposit += s.getCount();
        o.addProperty("deposit", canDeposit);
        return o;
    }

    /**
     * Takes {@code amount} of an item out into the inventory (0 = one stack, -1 = as many as fit).
     * Anything that doesn't fit stays in the pouch.
     */
    public static Component withdraw(ServerPlayer p, String itemId, int amount) {
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        Item item = rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
        long have = count(p, itemId);
        if (item == Items.AIR || have <= 0) return Chat.error("Your pouch has none of that.");
        int max = item.getDefaultMaxStackSize();
        long want = amount == 0 ? max : amount < 0 ? have : amount;
        want = Math.min(want, have);
        long moved = 0;
        while (moved < want) {
            int n = (int) Math.min(max, want - moved);
            ItemStack stack = new ItemStack(item, n);
            p.getInventory().add(stack);
            int put = n - stack.getCount();
            moved += put;
            if (!stack.isEmpty()) break; // inventory full
        }
        if (moved > 0) take(p, itemId, moved);
        open(p);
        if (moved == 0) return Chat.error("Your inventory is full.");
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BUNDLE_REMOVE_ONE, SoundSource.PLAYERS, 0.5f, 1.0f);
        return Component.empty();
    }

    /** Moves every pouch item from the inventory (hotbar too) into the pouch. */
    public static Component deposit(ServerPlayer p) {
        Inventory inv = p.getInventory();
        int moved = 0;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (!fits(s)) continue;
            moved += s.getCount();
            add(p, s);
            inv.items.set(i, ItemStack.EMPTY);
        }
        inv.setChanged();
        open(p);
        if (moved == 0) return Chat.info("Nothing in your inventory goes in the pouch.");
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.6f, 1.0f);
        return Component.empty();
    }

    public static Component setAuto(ServerPlayer p, boolean on) {
        record(p).pouchAuto = on;
        KingdomData.get(p.server).setDirty();
        open(p);
        return Component.empty();
    }

    public static Component setMagnet(ServerPlayer p, boolean on) {
        record(p).magnet = on;
        KingdomData.get(p.server).setDirty();
        open(p);
        return Component.empty();
    }

    // ------------------------------------------------------------ boot check

    /** Fake player: pick-up into the pouch, deposit, withdraw, counting for quests, and saving. */
    public static String selfTest(ServerPlayer p) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = record(p);
        r.pouch.clear();
        r.pouchAuto = true;
        p.getInventory().clearContent();
        if (!fits(new ItemStack(Items.BONE))) bad.add("bone doesn't fit");
        if (fits(new ItemStack(Items.DIAMOND_SWORD))) bad.add("a sword fits");
        ItemStack named = new ItemStack(Items.BONE);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Lucky bone"));
        if (fits(named)) bad.add("a named bone fits");
        Item troll = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "troll_hide"));
        if (!fits(new ItemStack(troll))) bad.add("troll_hide doesn't fit");

        // pick-up: an item on the ground goes straight in
        ItemEntity ground = new ItemEntity(p.level(), p.getX(), p.getY(), p.getZ(), new ItemStack(Items.BONE, 7), 0, 0, 0);
        ground.setNoPickUpDelay();
        p.level().addFreshEntity(ground);
        ItemEntityPickupEvent.Pre pre = new ItemEntityPickupEvent.Pre(p, ground);
        onPickup(pre);
        if (!pre.canPickup().isFalse() || ground.isAlive()) bad.add("pick-up not taken by the pouch");
        if (count(p, "minecraft:bone") != 7) bad.add("pouch has " + count(p, "minecraft:bone") + " bones after picking up 7");
        if (p.getInventory().countItem(Items.BONE) != 0) bad.add("bones also went in the inventory");

        // off: picked up normally
        r.pouchAuto = false;
        ItemEntity ground2 = new ItemEntity(p.level(), p.getX(), p.getY(), p.getZ(), new ItemStack(Items.BONE, 3), 0, 0, 0);
        ground2.setNoPickUpDelay();
        p.level().addFreshEntity(ground2);
        ItemEntityPickupEvent.Pre pre2 = new ItemEntityPickupEvent.Pre(p, ground2);
        onPickup(pre2);
        if (pre2.canPickup().isFalse()) bad.add("auto-collect off still took the item");
        ground2.discard();
        r.pouchAuto = true;

        // deposit and withdraw
        p.getInventory().add(new ItemStack(Items.STRING, 20));
        p.getInventory().add(new ItemStack(Items.DIRT, 5));
        deposit(p);
        if (count(p, "minecraft:string") != 20) bad.add("deposit moved " + count(p, "minecraft:string") + " string of 20");
        if (p.getInventory().countItem(Items.DIRT) != 5) bad.add("deposit took dirt");
        withdraw(p, "minecraft:string", 0);
        if (p.getInventory().countItem(Items.STRING) != 20 || count(p, "minecraft:string") != 0) bad.add("withdraw a stack: inv "
                + p.getInventory().countItem(Items.STRING) + " pouch " + count(p, "minecraft:string"));
        r.pouch.put("minecraft:bone", 200L);
        withdraw(p, "minecraft:bone", 0);
        if (count(p, "minecraft:bone") != 136) bad.add("withdraw one stack of 200 bones left " + count(p, "minecraft:bone"));
        withdraw(p, "minecraft:bone", -1);
        if (count(p, "minecraft:bone") != 0 || p.getInventory().countItem(Items.BONE) != 200) bad.add("withdraw all bones");

        // quests count and take from the pouch
        p.getInventory().clearContent();
        r.pouch.put("minecraft:spider_eye", 5L);
        p.getInventory().add(new ItemStack(Items.SPIDER_EYE, 2));
        int counted = com.dominiontrademarketing.kingdomcore.quest.QuestManager.countItem(p, "minecraft:spider_eye");
        if (counted != 7) bad.add("quest count sees " + counted + " spider eyes of 7");
        com.dominiontrademarketing.kingdomcore.quest.QuestManager.removeItem(p, "minecraft:spider_eye", 4);
        if (p.getInventory().countItem(Items.SPIDER_EYE) != 0 || count(p, "minecraft:spider_eye") != 3)
            bad.add("quest hand-in took the wrong eyes: inv " + p.getInventory().countItem(Items.SPIDER_EYE) + " pouch " + count(p, "minecraft:spider_eye"));

        // the screen data, and the screen itself for the client layout check (a full pouch)
        JsonObject j = json(p);
        for (String id : List.of("minecraft:bone", "minecraft:string", "minecraft:rotten_flesh", "minecraft:gunpowder", "minecraft:raw_iron",
                "minecraft:diamond", "minecraft:coal", "kingdom_core:troll_hide", "kingdom_core:bog_jelly", "kingdom_core:wolf_pelt"))
            r.pouch.put(id, 1234L);
        open(p);
        if (j.getAsJsonArray("items").size() != 1 || !j.get("auto").getAsBoolean()) bad.add("screen json " + j);

        p.getInventory().clearContent();
        r.pouch.clear();
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
