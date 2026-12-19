package com.dominiontrademarketing.kingdomcore.mining;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.npc.TownNpcs;
import com.dominiontrademarketing.kingdomcore.qol.Pouch;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The town Jeweler (market house): buys ores, metals and gems for coins, and cuts 3 gems of one quality into 1 of
 * the next for free. Counts and takes from the loot pouch first, then the inventory (plain stacks only, so a renamed
 * or enchanted item is never sold). "Sell all" only takes the items in mining.json "sell_all" (rough gems and raw
 * ores); ingots and cut gems sell one row at a time, so nothing a player wants to keep goes by accident.
 * A daily wanted list (same for everyone, resets with the daily contracts) pays extra for a few items.
 */
public final class Jeweler {
    private Jeweler() {}

    /** The clock, so the boot check can move to another day. */
    static LongSupplier clock = System::currentTimeMillis;
    /** Most sell rows shown at once. */
    static final int MAX_ROWS = 10;
    /** Most geodes cracked by one button press. */
    static final int MAX_CRACK = 64;
    static final String GEODE = "kingdom_core:geode";
    private static final NpcManager.Role ROLE = NpcManager.Role.JEWELER;

    /** Where each gem is found, for the guide page (matches neoforge/biome_modifier/mining_*.json). */
    static final List<String[]> WHERE = List.of(
            new String[] {"ruby", "Deserts and badlands"},
            new String[] {"sapphire", "Snowy and icy lands"},
            new String[] {"topaz", "Plains, savannas and forests"},
            new String[] {"jade", "Jungles and swamps"},
            new String[] {"onyx", "Deep caves everywhere, below sea level"},
            new String[] {"moonstone", "Mountains and peaks"});

    static MiningSettings settings() {
        return Definitions.mining();
    }

    static long day() {
        return Definitions.contracts().day(clock.getAsLong());
    }

    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
    }

    public static String name(String id) {
        Item item = item(id);
        return item == Items.AIR ? id : new ItemStack(item).getHoverName().getString();
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static boolean plain(ItemStack stack, String id) {
        return !stack.isEmpty() && stack.getComponentsPatch().isEmpty() && id(stack.getItem()).equals(id);
    }

    /** Inventory slots that may hold items to sell: the 36 bag slots and the offhand. */
    private static int[] slots() {
        int[] s = new int[37];
        for (int i = 0; i < 36; i++) s[i] = i;
        s[36] = Inventory.SLOT_OFFHAND;
        return s;
    }

    /** How many of an item the player has in the pouch and in the inventory (plain stacks). */
    public static long count(ServerPlayer p, String id) {
        long n = Pouch.count(p, id);
        Inventory inv = p.getInventory();
        for (int slot : slots()) {
            ItemStack s = inv.getItem(slot);
            if (plain(s, id)) n += s.getCount();
        }
        return n;
    }

    /** Takes up to {@code n}: pouch first, then the inventory. Returns how many were taken. */
    public static long take(ServerPlayer p, String id, long n) {
        long got = Pouch.take(p, id, n);
        Inventory inv = p.getInventory();
        for (int slot : slots()) {
            if (got >= n) break;
            ItemStack s = inv.getItem(slot);
            if (!plain(s, id)) continue;
            int t = (int) Math.min(s.getCount(), n - got);
            s.shrink(t);
            if (s.isEmpty()) inv.setItem(slot, ItemStack.EMPTY);
            got += t;
        }
        return got;
    }

    /** Gives items to the pouch (if the player uses it and they fit) or the inventory (dropped if it's full). */
    static void give(ServerPlayer p, Item item, int count) {
        if (count <= 0) return;
        ItemStack stack = new ItemStack(item, count);
        if (Pouch.fits(stack) && KingdomData.get(p.server).player(p.getUUID()).pouchAuto) {
            Pouch.add(p, stack);
            return;
        }
        while (count > 0) {
            int n = Math.min(count, item.getDefaultMaxStackSize());
            p.getInventory().placeItemBackInInventory(new ItemStack(item, n));
            count -= n;
        }
    }

    private static Component tooFar() {
        return Chat.error("Stand next to the " + ROLE.title() + ".");
    }

    // ------------------------------------------------------------ dialog

    /** The Jeweler's dialog. */
    public static Component open(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        MiningSettings s = settings();
        long day = day();
        ClientSync.Dialog d = new ClientSync.Dialog(ROLE.title(), "minecraft:amethyst_shard");
        d.subtitle("Ores and gems for coins");
        String hello = TownNpcs.greeting(ROLE, p);
        if (!hello.isEmpty()) d.greet(hello);
        for (String w : s.wanted(day)) d.chip("Wanted: " + name(w) + " +" + s.wantedBonus() + "%", "good");

        int bulkItems = 0;
        long bulkCoins = 0;
        for (String id : s.sellAll()) {
            long n = count(p, id);
            bulkItems += (int) Math.min(Integer.MAX_VALUE, n);
            bulkCoins += n * s.price(id, day);
        }
        if (bulkItems > 0) {
            d.action("minecraft:emerald", "Sell all ore and rough gems (" + bulkItems + ")",
                    bulkCoins + " coins · keeps ingots and cut gems", "kingdom jeweler sell all");
        }

        socketRows(p, d);

        long geodes = count(p, GEODE);
        if (geodes > 0) {
            int cost = s.perks().crackCost();
            d.action(GEODE, "Crack " + Math.min(geodes, MAX_CRACK) + " geode" + (geodes == 1 ? "" : "s"),
                    (cost > 0 ? cost + " coins each · " : "Free · ") + "gems, silver, deepsteel or diamonds inside", "kingdom jeweler crack");
        }

        List<String[]> cuts = cuts(p);
        if (!cuts.isEmpty()) {
            d.section("Cut gems (" + s.cutCount() + " make 1 better gem, free)");
            if (cuts.size() > 1) d.action("minecraft:grindstone", "Cut every gem as far as it goes", cuts.size() + " kinds ready",
                    "kingdom jeweler cut all");
            for (String[] c : cuts) {
                String from = MiningSettings.gemId(c[0], c[1]);
                String to = MiningSettings.gemId(c[0], MiningSettings.nextQuality(c[1]));
                long have = count(p, from);
                d.action(to, "Cut " + name(from) + " into " + name(to),
                        "You have " + have + " · " + s.cutCount() + " x " + s.price(from, day) + " coins become " + s.price(to, day),
                        "kingdom jeweler cut " + c[0] + " " + c[1]);
            }
        }

        int shown = 0;
        int more = 0;
        for (String id : s.buys()) {
            long n = count(p, id);
            if (n <= 0) continue;
            if (shown == 0) d.section("Sell");
            if (shown >= MAX_ROWS) {
                more++;
                continue;
            }
            shown++;
            int each = s.price(id, day);
            boolean wanted = s.wanted(day).contains(id);
            d.action(id, "Sell " + n + " " + name(id), each + " coins each · " + (n * each) + " coins" + (wanted ? " · wanted today" : ""),
                    "kingdom jeweler sell " + id);
        }
        if (more > 0) d.line(more + " more kinds after these.");
        if (shown == 0 && cuts.isEmpty()) {
            d.line("Bring me ores and gems from the caves. Each gem grows in its own kind of land.");
        }
        d.line(whereToDig(p));
        d.action("minecraft:compass", "Where are gems found?", "Which land each gem grows in", "kingdom jeweler guide");
        d.action("minecraft:iron_pickaxe", "My mining rank", "Ore Sense, vein mining, rich ore and perks", "kingdom mining");
        com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.jewelerRows(p, d);
        d.close("Goodbye");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** The sockets of the item in the player's main hand: gems in it (take out) and gems to set. */
    static void socketRows(ServerPlayer p, ClientSync.Dialog d) {
        ItemStack held = p.getMainHandItem();
        int slots = Sockets.slots(held);
        if (slots <= 0) return;
        boolean weapon = !Sockets.isArmor(held);
        List<String> in = Sockets.gems(held);
        d.section("Sockets: " + held.getHoverName().getString() + " (" + in.size() + "/" + slots + ")");
        for (int i = 0; i < in.size(); i++) {
            String g = in.get(i);
            d.action(g, "Take out " + name(g), Sockets.effect(g, weapon) + " · free, you keep the gem", "kingdom jeweler unsocket " + i);
        }
        if (in.size() >= slots) return;
        var owned = Sockets.owned(p);
        if (owned.isEmpty()) {
            d.line("Bring gems to set in it. Better cut gems are stronger.");
            return;
        }
        for (var e : owned.entrySet()) {
            d.action(e.getKey(), "Set " + name(e.getKey()), Sockets.effect(e.getKey(), weapon) + " · you have " + e.getValue(),
                    "kingdom jeweler socket " + e.getKey());
        }
    }

    /** Sets one gem from the player's stock into the held item. */
    public static Component socket(ServerPlayer p, String gem) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        ItemStack held = p.getMainHandItem();
        if (Sockets.slots(held) <= 0) return Chat.error("Hold the weapon or armor piece you want a gem in.");
        if (MiningSettings.parseGem(gem) == null) return Chat.error("That isn't a gem.");
        if (Sockets.gems(held).size() >= Sockets.slots(held)) return Chat.error("Every socket is full. Take a gem out first.");
        if (take(p, gem, 1) < 1) return Chat.error("You have no " + name(gem) + ".");
        Sockets.add(held, gem);
        p.level().playSound(null, p.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.PLAYERS, 0.8f, 1.3f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.2f);
        open(p);
        return Component.literal("Set " + name(gem) + ": " + Sockets.effect(gem, !Sockets.isArmor(held)) + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Takes a gem out of the held item and gives it back. */
    public static Component unsocket(ServerPlayer p, int index) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        String gem = Sockets.remove(p.getMainHandItem(), index);
        if (gem == null) return Chat.error("There's no gem there.");
        give(p, item(gem), 1);
        p.level().playSound(null, p.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.5f, 1.6f);
        open(p);
        return Component.literal("Took out " + name(gem) + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Gems the player has at least cut_count of (and that can go up a quality): {gem, quality}. */
    static List<String[]> cuts(ServerPlayer p) {
        List<String[]> out = new ArrayList<>();
        int need = settings().cutCount();
        for (String gem : MiningSettings.GEMS) {
            for (String q : MiningSettings.QUALITIES) {
                if (MiningSettings.nextQuality(q) == null) continue;
                if (count(p, MiningSettings.gemId(gem, q)) >= need) out.add(new String[] {gem, q});
            }
        }
        return out;
    }

    /**
     * Where to go mining from here (person 2026-12-18: "Where am i supposed to go mining?"): the nearest marked cave
     * entrance, with its direction and distance, and what is found how deep.
     */
    public static String whereToDig(ServerPlayer p) {
        BlockPos e = com.dominiontrademarketing.kingdomcore.world.EntranceBook.nearest(p.server, p.blockPosition());
        String depth = "Silver is in caves everywhere; Deepsteel and Onyx below Y 0.";
        if (e == null) {
            return "Where to dig: head 300+ blocks out of town and look for two lamp posts by stone stairs going down. That's a cave entrance. " + depth;
        }
        int dist = (int) Math.round(Math.sqrt(Math.pow(e.getX() - p.getX(), 2) + Math.pow(e.getZ() - p.getZ(), 2)));
        String dir = com.dominiontrademarketing.kingdomcore.rules.ChatterSettings.compass(p.getX(), p.getZ(), e.getX(), e.getZ());
        return "Where to dig: the nearest cave entrance is " + dist + " blocks " + dir + " (x " + e.getX() + ", z " + e.getZ()
                + "). Look for two lamp posts by stone stairs going down. " + depth;
    }

    /** The guide page: where each gem grows. */
    public static Component guide(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        ClientSync.Dialog d = new ClientSync.Dialog(ROLE.title(), "minecraft:compass");
        d.subtitle("Where gems are found");
        d.greet("Gems grow in veins underground, each in its own kind of land. Silver is in caves everywhere; Deepsteel only deep down, in the dark stone.");
        d.line(whereToDig(p));
        for (String[] w : WHERE) {
            String rough = MiningSettings.gemId(w[0], "rough");
            d.action(rough, name(rough).replace("Rough ", ""), w[1], "kingdom jeweler");
        }
        d.section("What gems are for");
        d.line("Set gems into weapons and armor here: hold the item and talk to me. Better cut gems are stronger, and I take them out for free.");
        d.line("Gemforged gear: craft it from Deepsteel ingots and a polished gem. Made for mining, with a crystal punch in a fight.");
        d.action("minecraft:arrow", "Back", "Sell and cut gems", "kingdom jeweler");
        d.close("Goodbye");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    // ------------------------------------------------------------ actions

    /** Sells every one of an item the Jeweler buys. */
    public static Component sell(ServerPlayer p, String id) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        int each = settings().price(id, day());
        if (each <= 0) return Chat.error("The " + ROLE.title() + " doesn't buy that.");
        long n = take(p, id, count(p, id));
        if (n <= 0) return Chat.info("You have none of those.");
        Coins.give(p, n * each, "sold " + n + " " + name(id));
        sold(p);
        open(p);
        return Component.empty();
    }

    /** Sells everything on the "sell all" list. */
    public static Component sellAll(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        MiningSettings s = settings();
        long day = day();
        long items = 0;
        long coins = 0;
        for (String id : s.sellAll()) {
            int each = s.price(id, day);
            if (each <= 0) continue;
            long n = take(p, id, count(p, id));
            items += n;
            coins += n * each;
        }
        if (items == 0) return Chat.info("Nothing to sell.");
        Coins.give(p, coins, "sold " + items + " ore and gems");
        sold(p);
        open(p);
        return Component.empty();
    }

    /** Cuts as many of one gem and quality as possible into the next quality. */
    public static Component cut(ServerPlayer p, String gem, String quality) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        int made = cutOne(p, gem, quality);
        if (made < 0) return Chat.error("That isn't a gem I can cut.");
        if (made == 0) return Chat.info("You need " + settings().cutCount() + " of those to cut one.");
        String to = MiningSettings.gemId(gem, MiningSettings.nextQuality(quality));
        cutEffects(p);
        open(p);
        return Component.literal("Cut " + made + " " + name(to) + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Cuts every gem up as far as it goes (rough to polished first, so the new ones can go on up). */
    public static Component cutAll(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        int total = 0;
        for (String q : MiningSettings.QUALITIES) {
            if (MiningSettings.nextQuality(q) == null) continue;
            for (String gem : MiningSettings.GEMS) total += Math.max(0, cutOne(p, gem, q));
        }
        if (total == 0) return Chat.info("Nothing to cut yet.");
        cutEffects(p);
        open(p);
        return Component.literal("Cut " + total + " better gem" + (total == 1 ? "" : "s") + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Cracks up to {@value #MAX_CRACK} geodes and gives what was inside. */
    public static Component crack(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        MiningSettings.Perks perks = settings().perks();
        long have = count(p, GEODE);
        if (have <= 0) return Chat.info("You have no geodes. Ore sometimes drops one, rich ore more often.");
        int cost = perks.crackCost();
        long n = Math.min(have, MAX_CRACK);
        if (cost > 0) {
            long afford = com.dominiontrademarketing.kingdomcore.economy.Coins.balance(p.server, p.getUUID()) / cost;
            n = Math.min(n, afford);
            if (n <= 0) return Chat.error("Cracking a geode costs " + cost + " coins.");
        }
        n = take(p, GEODE, n);
        if (n <= 0) return Chat.info("You have no geodes.");
        if (cost > 0) Coins.spend(p, n * cost);
        java.util.Map<Item, Integer> got = new java.util.LinkedHashMap<>();
        for (long i = 0; i < n; i++) {
            MiningSettings.GeodeLoot loot = perks.pick(p.getRandom().nextInt(Math.max(1, perks.totalWeight())));
            Item item = item(lootItem(loot.item(), p.getRandom().nextInt(MiningSettings.GEMS.size())));
            if (item == Items.AIR) continue;
            int amount = loot.min() + (loot.max() > loot.min() ? p.getRandom().nextInt(loot.max() - loot.min() + 1) : 0);
            got.merge(item, amount, Integer::sum);
        }
        List<String> parts = new ArrayList<>();
        for (var e : got.entrySet()) {
            give(p, e.getKey(), e.getValue());
            parts.add(e.getValue() + " " + new ItemStack(e.getKey()).getHoverName().getString());
        }
        var r = KingdomData.get(p.server).player(p.getUUID());
        r.geodesCracked += (int) n;
        KingdomData.get(p.server).setDirty();
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 1.0f, 0.8f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.4f);
        open(p);
        return Component.literal("Cracked " + n + " geode" + (n == 1 ? "" : "s") + ": " + String.join(", ", parts) + ".")
                .withStyle(ChatFormatting.LIGHT_PURPLE);
    }

    /** A geode loot item: "gem:quality" becomes one gem (picked by {@code gemRoll}) of that quality. */
    static String lootItem(String item, int gemRoll) {
        if (!item.startsWith("gem:")) return item;
        String q = item.substring(4);
        return MiningSettings.gemId(MiningSettings.GEMS.get(Math.floorMod(gemRoll, MiningSettings.GEMS.size())), q);
    }

    /** Returns how many better gems were made, or -1 if that isn't a gem that can be cut. */
    static int cutOne(ServerPlayer p, String gem, String quality) {
        String next = MiningSettings.nextQuality(quality);
        if (!MiningSettings.GEMS.contains(gem) || !MiningSettings.QUALITIES.contains(quality) || next == null) return -1;
        int need = settings().cutCount();
        String from = MiningSettings.gemId(gem, quality);
        long made = count(p, from) / need;
        if (made <= 0) return 0;
        long took = take(p, from, made * need);
        made = took / need;
        long spare = took - made * need;
        if (spare > 0) give(p, item(from), (int) spare);
        give(p, item(MiningSettings.gemId(gem, next)), (int) made);
        return (int) made;
    }

    private static void sold(ServerPlayer p) {
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.2f);
    }

    private static void cutEffects(ServerPlayer p) {
        p.level().playSound(null, p.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.6f, 1.4f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 0.8f, 1.2f);
    }

    // ------------------------------------------------------------ self test

    /** {@code hero} must stand next to a Jeweler. Returns problems, empty when fine. */
    public static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(hero.server);
        var r = data.player(hero.getUUID());
        LongSupplier was = clock;
        boolean auto = r.pouchAuto;
        try {
            // a fixed day, so the wanted list is known
            clock = () -> 1_765_000_000_000L;
            MiningSettings s = settings();
            long day = day();
            Inventory inv = hero.getInventory();
            inv.clearContent();
            r.pouch.clear();
            r.pouchAuto = true;
            String rough = MiningSettings.gemId("ruby", "rough");
            String polished = MiningSettings.gemId("ruby", "polished");
            String flawless = MiningSettings.gemId("ruby", "flawless");
            // 7 in the pouch, 3 in the bag, and one renamed stone that must never be cut or sold
            r.pouch.put(rough, 7L);
            inv.setItem(3, new ItemStack(item(rough), 3));
            ItemStack named = new ItemStack(item(rough), 1);
            named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Lucky Stone"));
            inv.setItem(5, named);
            if (count(hero, rough) != 10) bad.add("counted " + count(hero, rough) + " rough rubies, expected 10 (renamed one left out)");
            if (cuts(hero).size() != 1) bad.add("cut list has " + cuts(hero).size() + " rows, expected 1");

            cut(hero, "ruby", "rough");
            if (count(hero, polished) != 3) bad.add("cutting 10 rough rubies made " + count(hero, polished) + " polished, expected 3");
            if (count(hero, rough) != 1) bad.add("cutting left " + count(hero, rough) + " rough rubies, expected 1");
            if (inv.getItem(5).getCount() != 1 || !inv.getItem(5).has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)) bad.add("cutting took the renamed stone");

            cutAll(hero);
            if (count(hero, flawless) != 1 || count(hero, polished) != 0) bad.add("cut all made " + count(hero, flawless) + " flawless and left "
                    + count(hero, polished) + " polished, expected 1 and 0");
            if (cutOne(hero, "ruby", "royal") != -1 || cutOne(hero, "dirt", "rough") != -1) bad.add("cut accepted a royal or unknown gem");

            // sell all: rough gems and raw ore only; the silver ingots and the flawless ruby stay
            String raw = "kingdom_core:raw_silver";
            String ingot = "kingdom_core:silver_ingot";
            inv.setItem(7, new ItemStack(item(raw), 5));
            inv.setItem(8, new ItemStack(item(ingot), 4));
            long before = r.coins;
            long expect = 5L * s.price(raw, day) + 1L * s.price(rough, day);
            sellAll(hero);
            if (r.coins - before != expect) bad.add("sell all paid " + (r.coins - before) + ", expected " + expect);
            if (count(hero, raw) != 0 || count(hero, rough) != 0) bad.add("sell all left raw silver or rough rubies");
            if (count(hero, ingot) != 4 || count(hero, flawless) != 1) bad.add("sell all took ingots or a cut gem");
            if (inv.getItem(5).isEmpty()) bad.add("sell all took the renamed stone");

            // one row: every silver ingot, at today's price
            before = r.coins;
            sell(hero, ingot);
            if (count(hero, ingot) != 0 || r.coins - before != 4L * s.price(ingot, day)) bad.add("selling silver ingots paid " + (r.coins - before));
            // things the Jeweler doesn't buy, or that the player has none of
            before = r.coins;
            inv.setItem(9, new ItemStack(Items.DIRT, 8));
            sell(hero, "minecraft:dirt");
            sell(hero, "kingdom_core:raw_deepsteel");
            if (r.coins != before || inv.getItem(9).getCount() != 8) bad.add("the Jeweler bought dirt or paid for nothing");

            // wanted items pay the bonus
            for (String w : s.wanted(day)) {
                if (s.price(w, day) <= s.basePrice(w)) bad.add("wanted " + w + " pays no bonus");
            }
            // every item the Jeweler buys or lists is a real item
            for (String id : s.buys()) if (item(id) == Items.AIR) bad.add("the Jeweler buys a missing item " + id);
            for (String id : s.wantedPool()) if (item(id) == Items.AIR) bad.add("wanted list has a missing item " + id);
            for (String id : s.sellAll()) if (s.basePrice(id) <= 0) bad.add("sell all lists " + id + " with no price");

            // geodes: cracking takes them all, counts them and gives something for each
            inv.clearContent();
            r.pouch.keySet().removeIf(key -> key.startsWith("kingdom_core:"));
            r.pouchAuto = false;
            int cracked = r.geodesCracked;
            inv.setItem(2, new ItemStack(item(GEODE), 5));
            crack(hero);
            if (count(hero, GEODE) != 0 || r.geodesCracked - cracked != 5) bad.add("cracking 5 geodes left " + count(hero, GEODE)
                    + " and counted " + (r.geodesCracked - cracked));
            int got = 0;
            for (int i = 0; i < 36; i++) got += inv.getItem(i).getCount();
            if (got < 5) bad.add("5 geodes gave only " + got + " items");
            r.geodesCracked = cracked;
            for (MiningSettings.GeodeLoot g : s.perks().geode()) {
                for (int gem = 0; gem < MiningSettings.GEMS.size(); gem++) {
                    if (item(lootItem(g.item(), gem)) == Items.AIR) bad.add("geode loot has a missing item " + lootItem(g.item(), gem));
                }
            }

            // sockets: set a gem in a weapon, the second won't fit (1 socket), take it out and get it back
            inv.clearContent();
            r.pouch.keySet().removeIf(key -> key.startsWith("kingdom_core:"));
            String fRuby = MiningSettings.gemId("ruby", "flawless");
            String rJade = MiningSettings.gemId("jade", "rough");
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            hero.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sword);
            inv.setItem(4, new ItemStack(item(fRuby), 1));
            inv.setItem(6, new ItemStack(item(rJade), 2));
            int swordSlots = Sockets.slots(hero.getMainHandItem());
            socket(hero, fRuby);
            ItemStack held = hero.getMainHandItem();
            if (!Sockets.gems(held).equals(List.of(fRuby)) || count(hero, fRuby) != 0) bad.add("socketing a flawless ruby left gems "
                    + Sockets.gems(held) + " and " + count(hero, fRuby) + " in the bag");
            if (Math.abs(Sockets.sum(held, "ruby", true) - s.sockets().value(fRuby, true)) > 1e-9) bad.add("socketed ruby gives the wrong damage");
            if (swordSlots == 1) {
                socket(hero, rJade);
                if (Sockets.gems(held).size() != 1 || count(hero, rJade) != 2) bad.add("a second gem went into a 1-socket weapon");
            }
            unsocket(hero, 0);
            if (!Sockets.gems(held).isEmpty() || count(hero, fRuby) != 1) bad.add("taking the ruby out didn't give it back");
            unsocket(hero, 3);
            // armor: one socket per piece; dirt has none
            ItemStack helmet = new ItemStack(Items.IRON_HELMET);
            if (Sockets.slots(helmet) != s.sockets().armorSlots() || Sockets.slots(new ItemStack(Items.DIRT)) != 0) bad.add("wrong socket counts");
            if (!Sockets.add(helmet, rJade) || Sockets.add(helmet, rJade) == (s.sockets().armorSlots() < 2)) bad.add("helmet socket count not kept");
            for (String gem : MiningSettings.GEMS) {
                for (boolean w : new boolean[] {true, false}) {
                    if (Sockets.effect(MiningSettings.gemId(gem, "royal"), w).isEmpty()) bad.add(gem + " has no " + (w ? "weapon" : "armor") + " effect");
                }
            }
            hero.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            open(hero);
            guide(hero);
        } finally {
            clock = was;
            r.pouchAuto = auto;
            r.pouch.keySet().removeIf(k -> k.startsWith("kingdom_core:"));
            hero.getInventory().clearContent();
            data.setDirty();
        }
        return bad;
    }
}
