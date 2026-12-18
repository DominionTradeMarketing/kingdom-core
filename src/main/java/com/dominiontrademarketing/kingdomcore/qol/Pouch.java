package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo;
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
 * Open with Alt+P or the button in the inventory; take items out with a click.
 */
public final class Pouch {
    /** Loot: mob drops, ores, boss materials. Picked up into the pouch and stashed by "Stash". */
    public static final TagKey<Item> POUCH = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "pouch"));
    /** Clutter: cobblestone, dirt, gravel, seeds... Picked up into the pouch when "Junk" is on, and stashed by "Stash". */
    public static final TagKey<Item> JUNK = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "pouch_junk"));
    /** Never goes in the pouch, even by hand. */
    public static final TagKey<Item> NEVER = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "pouch_never"));

    private Pouch() {}

    /**
     * Whether this stack can go in the pouch by hand: any plain stackable item (no names, enchantments or rolls,
     * so the item id says everything). Tools, armour and weapons don't stack, so they stay in the inventory.
     */
    public static boolean fits(ItemStack stack) {
        return !stack.isEmpty() && stack.getMaxStackSize() > 1 && stack.getComponentsPatch().isEmpty() && !stack.is(NEVER);
    }

    /** Whether "Stash" moves this stack: loot and junk. */
    public static boolean stashable(ItemStack stack) {
        return fits(stack) && (stack.is(POUCH) || stack.is(JUNK));
    }

    /** Whether picking this up puts it straight in the pouch for this player. */
    public static boolean collects(PlayerRecord r, ItemStack stack) {
        if (!r.pouchAuto) return false;
        if (spareArrows(r, stack)) return true;
        if (!fits(stack)) return false;
        return stack.is(POUCH) || (r.pouchJunk && stack.is(JUNK));
    }

    /**
     * Plain arrows an Archer carries: Archers shoot free arrows (skills/ArcherAmmo), so the ones they pick up only
     * fill slots. They go in the pouch (to sell, or for a friend); every other class keeps arrows in the bag.
     */
    public static boolean spareArrows(PlayerRecord r, ItemStack stack) {
        return stack.is(Items.ARROW) && stack.getComponentsPatch().isEmpty()
                && ArcherAmmo.ARCHER.equals(Definitions.family(r.classId));
    }

    /**
     * Hands a player loot the game gives them without a pick-up (shared party loot, boss loot, chests that open into
     * the bag, raid supplies, station recipes): pouch items go to the pouch like a pick-up would, the rest goes in
     * the bag, and what doesn't fit drops at their feet. The stack passed in is left alone. True if it went in the pouch.
     */
    public static boolean give(ServerPlayer p, ItemStack stack) {
        if (stack.isEmpty()) return false;
        ItemStack copy = stack.copy();
        if (collects(p, copy)) {
            add(p, copy);
            return true;
        }
        if (!p.getInventory().add(copy) && !copy.isEmpty()) p.drop(copy, false);
        return false;
    }

    /** {@link #collects} for a player. */
    public static boolean collects(ServerPlayer p, ItemStack stack) {
        return collects(record(p), stack);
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
        if (item.hasPickUpDelay() || event.canPickup().isFalse() || !collects(p, stack)) return;
        int count = stack.getCount();
        Titles.collected(p, item, stack.getItem(), count);
        LootNotes.picked(p, item, stack, count);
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
        o.addProperty("junk", r.pouchJunk);
        o.addProperty("magnet", r.magnet);
        int canDeposit = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (stashes(inv, i) || spareArrows(r, inv.items.get(i))) canDeposit += inv.items.get(i).getCount();
        }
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

    /**
     * Whether "Stash" takes inventory slot {@code i}: loot anywhere, junk only from the main inventory (the hotbar
     * keeps the cobblestone or dirt you're building or bridging with).
     */
    public static boolean stashes(Inventory inv, int i) {
        ItemStack s = inv.items.get(i);
        if (!stashable(s)) return false;
        return s.is(POUCH) || i >= Inventory.getSelectionSize();
    }

    /** "Stash": moves all loot (and junk outside the hotbar) from the inventory into the pouch. */
    public static Component deposit(ServerPlayer p) {
        return deposit(p, true);
    }

    /** {@link #deposit(ServerPlayer)}; {@code refresh} re-sends the pouch screen (not when stashing from the inventory). */
    public static Component deposit(ServerPlayer p, boolean refresh) {
        Inventory inv = p.getInventory();
        PlayerRecord r = record(p);
        int moved = 0;
        for (int i = 0; i < inv.items.size(); i++) {
            if (!stashes(inv, i) && !spareArrows(r, inv.items.get(i))) continue;
            ItemStack s = inv.items.get(i);
            moved += s.getCount();
            add(p, s);
            inv.items.set(i, ItemStack.EMPTY);
        }
        inv.setChanged();
        if (refresh) open(p);
        if (moved == 0) return Chat.info("No loot or junk to stash.");
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.6f, 1.0f);
        if (!refresh) p.displayClientMessage(Component.literal("§6Stashed " + moved + " item" + (moved == 1 ? "" : "s") + " in your pouch"), true);
        return Component.empty();
    }

    /**
     * Puts inventory slot {@code slot} (0-35, hotbar first) in the pouch; with {@code all}, every stack of that item.
     * {@code refresh} re-sends the pouch screen (not when it comes from another screen).
     */
    public static Component put(ServerPlayer p, int slot, boolean all, boolean refresh) {
        Inventory inv = p.getInventory();
        if (slot < 0 || slot >= inv.items.size()) return Chat.error("No such slot.");
        ItemStack s = inv.items.get(slot);
        if (s.isEmpty()) return Component.empty();
        if (!fits(s)) {
            return Chat.error(s.getMaxStackSize() <= 1 ? "Tools, weapons and armour stay in your inventory."
                    : "Named or enchanted items stay in your inventory.");
        }
        Item item = s.getItem();
        int moved = 0;
        for (int i = 0; i < inv.items.size(); i++) {
            if (i != slot && !all) continue;
            ItemStack t = inv.items.get(i);
            if (!fits(t) || t.getItem() != item) continue;
            moved += t.getCount();
            add(p, t);
            inv.items.set(i, ItemStack.EMPTY);
        }
        inv.setChanged();
        if (refresh) open(p);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.5f, 1.0f);
        if (!refresh && moved > 0) {
            p.displayClientMessage(Component.literal("§6" + moved + " " + item.getDescription().getString() + " → pouch"), true);
        }
        return Component.empty();
    }

    public static Component setJunk(ServerPlayer p, boolean on) {
        record(p).pouchJunk = on;
        KingdomData.get(p.server).setDirty();
        open(p);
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
        if (!fits(new ItemStack(Items.OAK_PLANKS))) bad.add("planks don't fit by hand");
        if (stashable(new ItemStack(Items.OAK_PLANKS))) bad.add("Stash would take planks");
        if (!stashable(new ItemStack(Items.COBBLESTONE))) bad.add("Stash wouldn't take cobblestone");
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

        // junk: cobblestone goes in while Junk is on, stays out when off
        r.pouchJunk = true;
        if (!collects(r, new ItemStack(Items.COBBLESTONE))) bad.add("junk on: cobblestone not collected");
        if (collects(r, new ItemStack(Items.OAK_PLANKS))) bad.add("planks collected");
        r.pouchJunk = false;
        if (collects(r, new ItemStack(Items.COBBLESTONE))) bad.add("junk off: cobblestone still collected");
        if (!collects(r, new ItemStack(Items.BONE))) bad.add("junk off: bones not collected");
        r.pouchJunk = true;

        // Stash: loot anywhere, junk only outside the hotbar, building blocks never
        Inventory inv = p.getInventory();
        inv.items.set(0, new ItemStack(Items.COBBLESTONE, 32));
        inv.items.set(1, new ItemStack(Items.STRING, 4));
        inv.items.set(10, new ItemStack(Items.STRING, 16));
        inv.items.set(11, new ItemStack(Items.COBBLESTONE, 10));
        inv.items.set(12, new ItemStack(Items.OAK_PLANKS, 5));
        deposit(p);
        if (count(p, "minecraft:string") != 20) bad.add("stash moved " + count(p, "minecraft:string") + " string of 20");
        if (count(p, "minecraft:cobblestone") != 10) bad.add("stash moved " + count(p, "minecraft:cobblestone") + " cobblestone of 10 (hotbar's 32 stay)");
        if (inv.items.get(0).getCount() != 32) bad.add("stash took the hotbar's cobblestone");
        if (inv.countItem(Items.OAK_PLANKS) != 5) bad.add("stash took planks");

        // put one slot, then all of an item, by hand; tools stay
        put(p, 12, false, true);
        if (count(p, "minecraft:oak_planks") != 5 || inv.countItem(Items.OAK_PLANKS) != 0) bad.add("put planks slot");
        inv.items.set(3, new ItemStack(Items.COBBLESTONE, 8));
        inv.items.set(20, new ItemStack(Items.COBBLESTONE, 8));
        put(p, 3, false, true);
        if (inv.items.get(20).getCount() != 8 || !inv.items.get(3).isEmpty()) bad.add("put one slot moved the wrong stacks");
        put(p, 0, true, false);
        if (inv.countItem(Items.COBBLESTONE) != 0 || count(p, "minecraft:cobblestone") != 58) bad.add("put all cobblestone: inv "
                + inv.countItem(Items.COBBLESTONE) + " pouch " + count(p, "minecraft:cobblestone"));
        inv.items.set(5, new ItemStack(Items.IRON_PICKAXE));
        put(p, 5, false, true);
        if (inv.items.get(5).getItem() != Items.IRON_PICKAXE) bad.add("a pickaxe went in the pouch");
        inv.clearContent();
        r.pouch.remove("minecraft:cobblestone");
        r.pouch.remove("minecraft:oak_planks");
        withdraw(p, "minecraft:string", 0);
        if (p.getInventory().countItem(Items.STRING) != 20 || count(p, "minecraft:string") != 0) bad.add("withdraw a stack: inv "
                + p.getInventory().countItem(Items.STRING) + " pouch " + count(p, "minecraft:string"));
        r.pouch.put("minecraft:bone", 200L);
        withdraw(p, "minecraft:bone", 0);
        if (count(p, "minecraft:bone") != 136) bad.add("withdraw one stack of 200 bones left " + count(p, "minecraft:bone"));
        withdraw(p, "minecraft:bone", -1);
        if (count(p, "minecraft:bone") != 0 || p.getInventory().countItem(Items.BONE) != 200) bad.add("withdraw all bones");

        // loot handed over without a pick-up: pouch items to the pouch, the rest to the bag
        inv.clearContent();
        r.pouch.clear();
        ItemStack handed = new ItemStack(Items.BONE, 6);
        if (!give(p, handed) || count(p, "minecraft:bone") != 6 || inv.countItem(Items.BONE) != 0) bad.add("handed bones didn't go to the pouch");
        if (handed.getCount() != 6) bad.add("give changed the stack it was handed");
        if (give(p, new ItemStack(Items.COOKED_BEEF, 4)) || inv.countItem(Items.COOKED_BEEF) != 4) bad.add("handed food didn't go to the bag");
        if (give(p, new ItemStack(Items.IRON_SWORD)) || inv.countItem(Items.IRON_SWORD) != 1) bad.add("handed sword didn't go to the bag");
        r.pouchAuto = false;
        if (give(p, new ItemStack(Items.BONE, 2)) || inv.countItem(Items.BONE) != 2) bad.add("auto-collect off: handed bones didn't go to the bag");
        r.pouchAuto = true;

        // an Archer's plain arrows go in the pouch (they shoot free ones); every other class keeps them
        inv.clearContent();
        r.pouch.clear();
        String wasClass = r.classId;
        r.classId = "warrior";
        if (give(p, new ItemStack(Items.ARROW, 16)) || inv.countItem(Items.ARROW) != 16) bad.add("a warrior's arrows went in the pouch");
        deposit(p);
        if (inv.countItem(Items.ARROW) != 16) bad.add("Stash took a warrior's arrows");
        r.classId = "archer";
        if (!give(p, new ItemStack(Items.ARROW, 8)) || count(p, "minecraft:arrow") != 8) bad.add("an archer's arrows didn't go to the pouch");
        if (collects(r, new ItemStack(Items.SPECTRAL_ARROW))) bad.add("an archer's spectral arrows went in the pouch");
        deposit(p);
        if (inv.countItem(Items.ARROW) != 0 || count(p, "minecraft:arrow") != 24) bad.add("Stash left an archer's arrows: inv "
                + inv.countItem(Items.ARROW) + " pouch " + count(p, "minecraft:arrow"));
        r.classId = wasClass;
        inv.clearContent();
        r.pouch.clear();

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
