package com.dominiontrademarketing.kingdomcore.shop;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.qol.Pouch;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * Selling to a town shop (the Market Trader): offload anything from the bag or the loot pouch for coins.
 *
 * <p>Built after WoW vendors (Sell Junk button, a Buyback tab for misclicks) and Hypixel SkyBlock NPCs (a fixed
 * sell price for everything, selling straight out of sacks). Prices are in the shop file's "buys" block and can be
 * fractions of a coin: common blocks are 1 coin per stack. The fraction a sale leaves over is kept as change, so
 * selling 30 cobblestone and then 34 still pays a coin.
 *
 * <p>Safety: gems, ore and ingots go to the Jeweler (it pays more), weapons to Blacksmith salvage, and named,
 * enchanted or filled items are never bought, so nothing precious goes by accident. "Sell junk" never touches the
 * hotbar. Every row carries a fingerprint, so a stale screen can never sell the wrong thing, and every sale can be
 * bought back (until the server restarts) for exactly what it paid.
 */
public final class Merchant {
    private Merchant() {}

    private static final int OFFHAND = Inventory.SLOT_OFFHAND;
    private static final double EPS = 1e-9;

    /** A coin price, or why the shop won't buy it ({@code each < 0}). */
    public record Price(double each, String why) {
        static Price no(String why) {
            return new Price(-1, why);
        }

        public boolean buys() {
            return each >= 0;
        }
    }

    /** Everything a player has of one item (same id and components), in the bag and the pouch. */
    public record Lot(int key, ItemStack sample, int bag, long pouch, Price price, boolean junk, int firstSlot) {
        public long count() {
            return bag + pouch;
        }

        public double value() {
            return price.buys() ? price.each() * count() : 0;
        }
    }

    /** One past sale that can be bought back. */
    public record Sold(ItemStack sample, long count, double value) {}

    private static final Map<UUID, Double> CHANGE = new HashMap<>();
    private static final Map<UUID, Deque<Sold>> BUYBACK = new HashMap<>();

    // ------------------------------------------------------------ prices

    static TagKey<Item> tag(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id);
        return rl == null ? null : TagKey.create(Registries.ITEM, rl);
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Whether a list of item ids and #tags holds this stack. */
    static boolean listed(List<String> list, ItemStack stack) {
        String id = id(stack);
        for (String s : list) {
            if (s.startsWith("#")) {
                TagKey<Item> t = tag(s);
                if (t != null && stack.is(t)) return true;
            } else if (s.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** The cheapest price per item any town shop sells this stack for, or -1 if none sells it. */
    static double shopPrice(ItemStack stack) {
        double best = -1;
        for (ShopDefinition shop : Definitions.shops().values()) {
            for (ShopDefinition.Entry e : shop.entries()) {
                ItemStack sold = ShopItems.stack(e);
                if (sold.isEmpty() || !ItemStack.isSameItemSameComponents(sold, stack)) continue;
                double each = (double) e.price() / Math.max(1, e.count());
                if (best < 0 || each < best) best = each;
            }
        }
        return best;
    }

    private static boolean gear(ItemStack stack) {
        Item item = stack.getItem();
        return item instanceof ArmorItem || item instanceof DiggerItem || item == Items.SHEARS || item == Items.SHIELD
                || item == Items.FISHING_ROD || item == Items.FLINT_AND_STEEL;
    }

    private static boolean filled(ItemStack stack) {
        ItemContainerContents c = stack.get(DataComponents.CONTAINER);
        if (c != null && c.nonEmptyStream().findAny().isPresent()) return true;
        BundleContents b = stack.get(DataComponents.BUNDLE_CONTENTS);
        return b != null && !b.isEmpty();
    }

    /** What this shop pays for one of this stack. */
    public static Price price(ShopDefinition.Buying b, ItemStack stack) {
        if (stack.isEmpty()) return Price.no("Nothing there");
        if (listed(b.never(), stack)) return Price.no("The trader won't buy this. Too precious.");
        if (stack.has(DataComponents.CUSTOM_NAME)) return Price.no("Named items are kept safe");
        if (stack.isEnchanted() || stack.has(DataComponents.STORED_ENCHANTMENTS)) return Price.no("Enchanted items are kept safe");
        if (filled(stack)) return Price.no("Empty it first");
        if (stack.getItem() instanceof net.minecraft.world.item.BlockItem bi && bi.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock) {
            return Price.no("The trader won't buy this. Too precious.");
        }
        if (WeaponRolls.isWeapon(stack)) return Price.no("Salvage weapons at the Blacksmith");
        String id = id(stack);
        if (Definitions.mining().basePrice(id) > 0) return Price.no("Sell at the Jeweler: he pays more");

        double each = -1;
        Double exact = b.prices().get(id);
        if (exact != null) each = exact;
        if (each < 0) {
            for (Map.Entry<String, Double> e : b.tagPrices().entrySet()) {
                TagKey<Item> t = tag(e.getKey());
                if (t != null && stack.is(t)) {
                    each = e.getValue();
                    break;
                }
            }
        }
        boolean vanilla = id.startsWith("minecraft:");
        if (each < 0 && vanilla && gear(stack)) {
            String path = id.substring("minecraft:".length());
            for (Map.Entry<String, Double> e : b.gear().entrySet()) {
                if (path.startsWith(e.getKey())) {
                    each = e.getValue();
                    break;
                }
            }
        }
        double shop = shopPrice(stack);
        double cap = shop < 0 ? -1 : shop * b.shopPercent() / 100.0;
        if (each < 0 && cap >= 0) each = cap;
        if (each < 0 && vanilla && b.otherVanilla() > 0) each = b.otherVanilla();
        if (each < 0) return Price.no("The trader doesn't buy this");
        if (cap >= 0 && each > cap) each = cap; // never pays more than a slice of what the shops charge
        return new Price(each, "");
    }

    // ------------------------------------------------------------ what the player has

    /** Bag slots in selling order: main bag first, hotbar last, then the offhand. Armor slots are never touched. */
    static int[] slots() {
        int[] s = new int[37];
        int n = 0;
        for (int i = 9; i < 36; i++) s[n++] = i;
        for (int i = 0; i < 9; i++) s[n++] = i;
        s[n] = OFFHAND;
        return s;
    }

    static int key(ItemStack stack) {
        return Math.floorMod(ItemStack.hashItemAndComponents(stack), 1_000_000_000);
    }

    @Nullable
    static ShopDefinition.Buying buying(ShopDefinition shop) {
        return shop == null ? null : shop.buying();
    }

    /** Everything the player could offer, best paying first; things the shop won't buy come last. */
    public static List<Lot> lots(ServerPlayer p, ShopDefinition.Buying b) {
        Map<Integer, Lot> byKey = new LinkedHashMap<>();
        Inventory inv = p.getInventory();
        for (int slot : slots()) {
            ItemStack s = inv.getItem(slot);
            if (s.isEmpty()) continue;
            int k = key(s);
            Lot old = byKey.get(k);
            if (old == null) byKey.put(k, new Lot(k, s.copyWithCount(1), s.getCount(), 0, price(b, s), listed(b.junk(), s) && s.getComponentsPatch().isEmpty(), slot));
            else byKey.put(k, new Lot(k, old.sample(), old.bag() + s.getCount(), 0, old.price(), old.junk(), old.firstSlot()));
        }
        for (Map.Entry<String, Long> e : KingdomData.get(p.server).player(p.getUUID()).pouch.entrySet()) {
            if (e.getValue() <= 0) continue;
            ItemStack s = ShopItems.stack(e.getKey(), 1, "");
            if (s.isEmpty()) continue;
            int k = key(s);
            Lot old = byKey.get(k);
            if (old == null) byKey.put(k, new Lot(k, s, 0, e.getValue(), price(b, s), listed(b.junk(), s), -1));
            else byKey.put(k, new Lot(k, old.sample(), old.bag(), e.getValue(), old.price(), old.junk(), old.firstSlot()));
        }
        List<Lot> out = new ArrayList<>(byKey.values());
        out.sort(Comparator.comparing((Lot l) -> !l.price().buys()).thenComparing(Comparator.comparingDouble(Lot::value).reversed()));
        return out;
    }

    /** Junk the "Sell junk" button would take: {items, value}. The hotbar is never touched. */
    public static double[] junk(ServerPlayer p, ShopDefinition.Buying b) {
        long items = 0;
        double value = 0;
        for (Lot l : lots(p, b)) {
            if (!l.junk() || !l.price().buys()) continue;
            long n = l.pouch() + bagOutsideHotbar(p, l.key());
            items += n;
            value += n * l.price().each();
        }
        return new double[] {items, value};
    }

    private static int bagOutsideHotbar(ServerPlayer p, int key) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int slot : slots()) {
            if (slot < 9) continue;
            ItemStack s = inv.getItem(slot);
            if (!s.isEmpty() && key(s) == key) n += s.getCount();
        }
        return n;
    }

    // ------------------------------------------------------------ change and buyback

    /** Coins a player's change (fractions of a coin left from sales) holds. */
    public static double change(ServerPlayer p) {
        return CHANGE.getOrDefault(p.getUUID(), 0.0);
    }

    /** Pays out a sale's value: whole coins now, the fraction kept as change. Returns the coins paid. */
    static long pay(ServerPlayer p, double value) {
        double total = change(p) + value;
        long whole = (long) Math.floor(total + EPS);
        CHANGE.put(p.getUUID(), Math.max(0, total - whole));
        if (whole > 0) Coins.give(p, whole, null);
        return whole;
    }

    public static List<Sold> buyback(ServerPlayer p) {
        Deque<Sold> d = BUYBACK.get(p.getUUID());
        return d == null ? List.of() : List.copyOf(d);
    }

    private static void remember(ServerPlayer p, ShopDefinition.Buying b, ItemStack sample, long count, double value) {
        if (b.buyback() <= 0 || count <= 0) return;
        Deque<Sold> d = BUYBACK.computeIfAbsent(p.getUUID(), u -> new ArrayDeque<>());
        d.addFirst(new Sold(sample.copyWithCount(1), count, value));
        while (d.size() > b.buyback()) d.removeLast();
    }

    /** Coins buying back a sale costs right now (its value, less any change). */
    public static long buybackCost(ServerPlayer p, Sold s) {
        double need = s.value() - change(p);
        return need <= EPS ? 0 : (long) Math.ceil(need - EPS);
    }

    // ------------------------------------------------------------ actions

    @Nullable
    private static Component refuse(ServerPlayer p, ShopDefinition shop) {
        if (shop == null) return Chat.error("No shop like that.");
        if (shop.buying() == null) return Chat.error("The " + shop.title() + " doesn't buy anything.");
        NpcManager.Role role = NpcManager.Role.byId(shop.npc());
        if (role != null && !NpcManager.isNear(p, role)) return Chat.error("Stand next to the " + role.title() + " to sell.");
        return null;
    }

    /** Takes up to {@code n} of the lot: bag (main bag, then hotbar, then offhand) first, then the pouch. */
    private static long take(ServerPlayer p, Lot lot, long n, boolean hotbar, boolean pouch) {
        long got = 0;
        Inventory inv = p.getInventory();
        for (int slot : slots()) {
            if (got >= n) break;
            if (!hotbar && slot < 9) continue;
            ItemStack s = inv.getItem(slot);
            if (s.isEmpty() || key(s) != lot.key()) continue;
            int t = (int) Math.min(s.getCount(), n - got);
            s.shrink(t);
            if (s.isEmpty()) inv.setItem(slot, ItemStack.EMPTY);
            got += t;
        }
        if (pouch && got < n && lot.pouch() > 0) got += Pouch.take(p, id(lot.sample()), n - got);
        inv.setChanged();
        return got;
    }

    /**
     * Sells one row: {@code all} = every one in the bag and pouch, otherwise one stack (the first bag stack, or a
     * stack's worth from the pouch). {@code key} is the row's fingerprint.
     */
    public static Component sell(ServerPlayer p, String shopId, int key, boolean all) {
        ShopDefinition shop = Definitions.shops().get(shopId);
        Component no = refuse(p, shop);
        if (no != null) return no;
        ShopDefinition.Buying b = shop.buying();
        Lot lot = null;
        for (Lot l : lots(p, b)) if (l.key() == key) lot = l;
        if (lot == null) return Chat.error("You don't have that any more.");
        if (!lot.price().buys()) return Chat.error(lot.price().why() + ".");
        long n;
        if (all) {
            n = lot.count();
        } else if (lot.bag() > 0) {
            n = lot.firstSlot() >= 0 ? p.getInventory().getItem(lot.firstSlot()).getCount() : lot.bag();
        } else {
            n = Math.min(lot.pouch(), lot.sample().getMaxStackSize());
        }
        long got = take(p, lot, n, true, true);
        if (got <= 0) return Chat.error("You don't have that any more.");
        double value = got * lot.price().each();
        long coins = pay(p, value);
        remember(p, b, lot.sample(), got, value);
        sold(p, shop, "sell", key);
        return Component.literal("Sold " + got + "x " + lot.sample().getHoverName().getString() + " for " + coinsText(coins, value) + ".")
                .withStyle(ChatFormatting.GREEN);
    }

    /** Sells every junk item in the bag (not the hotbar) and the pouch. */
    public static Component sellJunk(ServerPlayer p, String shopId) {
        ShopDefinition shop = Definitions.shops().get(shopId);
        Component no = refuse(p, shop);
        if (no != null) return no;
        ShopDefinition.Buying b = shop.buying();
        long items = 0;
        double value = 0;
        for (Lot l : lots(p, b)) {
            if (!l.junk() || !l.price().buys()) continue;
            long got = take(p, l, Long.MAX_VALUE, false, true);
            if (got <= 0) continue;
            items += got;
            value += got * l.price().each();
            remember(p, b, l.sample(), got, got * l.price().each());
        }
        if (items == 0) return Chat.info("No junk to sell. (Your hotbar is never sold as junk.)");
        long coins = pay(p, value);
        sold(p, shop, "sell", 0);
        return Component.literal("Sold " + items + " junk items for " + coinsText(coins, value) + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Buys back sale {@code index} (0 = the latest) for what it paid. */
    public static Component buyBack(ServerPlayer p, String shopId, int index) {
        ShopDefinition shop = Definitions.shops().get(shopId);
        Component no = refuse(p, shop);
        if (no != null) return no;
        Deque<Sold> d = BUYBACK.get(p.getUUID());
        List<Sold> list = d == null ? List.of() : new ArrayList<>(d);
        if (index < 0 || index >= list.size()) return Chat.error("That isn't on the buyback list any more.");
        Sold s = list.get(index);
        long cost = buybackCost(p, s);
        if (cost > 0 && !Coins.spend(p, cost)) {
            return Chat.error("Buying that back costs " + cost + " coins. You have " + Coins.balance(p.server, p.getUUID()) + ".");
        }
        // what's left of the change after paying the value
        CHANGE.put(p.getUUID(), Math.max(0, change(p) + cost - s.value()));
        d.remove(s);
        give(p, s.sample(), s.count());
        sold(p, shop, "buyback", 0);
        return Component.literal("Bought back " + s.count() + "x " + s.sample().getHoverName().getString() + " for " + cost + " coins.")
                .withStyle(ChatFormatting.GREEN);
    }

    /** Hands items back: loot and junk into the pouch (where they usually come from), else the bag (dropped at the feet if it's full). */
    private static void give(ServerPlayer p, ItemStack sample, long count) {
        if (Pouch.stashable(sample)) {
            while (count > 0) {
                int n = (int) Math.min(count, Integer.MAX_VALUE);
                Pouch.add(p, sample.copyWithCount(n));
                count -= n;
            }
            return;
        }
        int max = Math.max(1, sample.getMaxStackSize());
        while (count > 0) {
            int n = (int) Math.min(count, max);
            p.getInventory().placeItemBackInInventory(sample.copyWithCount(n));
            count -= n;
        }
    }

    private static void sold(ServerPlayer p, ShopDefinition shop, String mode, int select) {
        p.level().playSound(null, p.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.6f, 1.1f);
        ClientSync.sync(p, true);
        ShopManager.open(p, shop, mode, select);
    }

    static String coinsText(long coins, double value) {
        if (coins == 0 && value > 0) return "less than a coin (kept as change)";
        return coins + (coins == 1 ? " coin" : " coins");
    }

    // ------------------------------------------------------------ self test (CI boot check)

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
        return n;
    }

    /**
     * Plays the Sell and Buyback tabs with a fake player: refused away from the trader, prices (stack of cobblestone =
     * 1 coin), nothing precious bought, no shop item sells back for more than it costs, Sell junk keeps the hotbar,
     * change carries over, stale rows sell nothing, buyback returns exactly what was sold.
     */
    public static List<String> selfTest(ServerPlayer hero, ShopDefinition shop, java.util.function.Supplier<net.minecraft.world.entity.Entity> spawnTrader) {
        List<String> bad = new ArrayList<>();
        ShopDefinition.Buying b = shop.buying();
        com.dominiontrademarketing.kingdomcore.data.PlayerRecord r = KingdomData.get(hero.server).player(hero.getUUID());
        Inventory inv = hero.getInventory();
        String id = shop.id();
        UUID u = hero.getUUID();
        CHANGE.remove(u);
        BUYBACK.remove(u);
        r.pouch.clear();
        inv.clearContent();

        // no shop item sells back for more than a slice of its price (no buy-sell loops)
        for (ShopDefinition s : Definitions.shops().values()) {
            for (ShopDefinition.Entry e : s.entries()) {
                ItemStack st = ShopItems.stack(e);
                Price pr = price(b, st);
                if (pr.buys() && pr.each() * e.count() > e.price() * b.shopPercent() / 100.0 + EPS) {
                    bad.add(id + " buys " + e.item() + " back for " + pr.each() * e.count() + ", shop sells it for " + e.price());
                }
            }
        }
        // prices and refusals
        if (Math.abs(price(b, new ItemStack(Items.COBBLESTONE)).each() - 1.0 / 64) > EPS) bad.add("cobblestone isn't 1 coin per stack");
        ItemStack named = new ItemStack(Items.DIRT);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky Dirt"));
        if (price(b, named).buys()) bad.add("buys a named item");
        if (price(b, new ItemStack(Items.IRON_SWORD)).buys()) bad.add("buys a weapon (salvage is at the Blacksmith)");
        if (price(b, new ItemStack(Items.ENCHANTED_BOOK)).buys()) bad.add("buys enchanted books");
        if (price(b, new ItemStack(Items.SHULKER_BOX)).buys()) bad.add("buys shulker boxes");
        for (String jewel : Definitions.mining().sellAll()) {
            ItemStack st = ShopItems.stack(jewel, 1, "");
            if (!st.isEmpty() && price(b, st).buys()) bad.add("buys " + jewel + " (the Jeweler's)");
        }
        for (Map.Entry<String, Double> e : b.prices().entrySet()) {
            if (ShopItems.stack(e.getKey(), 1, "").isEmpty() && e.getKey().startsWith("minecraft:")) bad.add("price for unknown item " + e.getKey());
        }

        // away from the trader: refused, nothing taken
        inv.setItem(9, new ItemStack(Items.COBBLESTONE, 64));
        r.coins = 0;
        sellJunk(hero, id);
        if (inv.getItem(9).getCount() != 64 || r.coins != 0) bad.add("sold junk away from the trader");

        net.minecraft.world.entity.Entity trader = spawnTrader.get();
        try {
            inv.setItem(0, new ItemStack(Items.COBBLESTONE, 10)); // hotbar: building blocks stay
            inv.setItem(10, new ItemStack(Items.IRON_SWORD));
            inv.setItem(11, named.copy());
            inv.setItem(12, new ItemStack(Items.BREAD, 8));
            r.pouch.put("minecraft:rotten_flesh", 100L);
            double fleshEach = price(b, new ItemStack(Items.ROTTEN_FLESH)).each();
            double junkValue = 64 / 64.0 + 100 * fleshEach;

            sellJunk(hero, id);
            if (!inv.getItem(9).isEmpty()) bad.add("Sell junk left the cobblestone in the bag");
            if (inv.getItem(0).getCount() != 10) bad.add("Sell junk sold from the hotbar");
            if (r.pouch.getOrDefault("minecraft:rotten_flesh", 0L) != 0) bad.add("Sell junk left rotten flesh in the pouch");
            if (r.coins != (long) Math.floor(junkValue + EPS)) bad.add("Sell junk paid " + r.coins + ", expected " + (long) Math.floor(junkValue + EPS));
            if (Math.abs(change(hero) - (junkValue - Math.floor(junkValue + EPS))) > 1e-6) bad.add("Sell junk change is " + change(hero));
            if (inv.getItem(10).isEmpty() || inv.getItem(11).isEmpty() || inv.getItem(12).getCount() != 8) bad.add("Sell junk took something that isn't junk");

            // the rows: weapon and named item can't be sold, bread can
            List<Lot> lots = lots(hero, b);
            Lot bread = null, sword = null, dirt = null;
            for (Lot l : lots) {
                if (l.sample().is(Items.BREAD)) bread = l;
                if (l.sample().is(Items.IRON_SWORD)) sword = l;
                if (l.sample().is(Items.DIRT)) dirt = l;
            }
            if (bread == null || sword == null || dirt == null) {
                bad.add("sell list is missing bread, the sword or the named dirt");
                return bad;
            }
            if (lots.get(lots.size() - 1).price().buys()) bad.add("things the trader won't buy aren't listed last");
            long before = r.coins;
            sell(hero, id, sword.key(), true);
            sell(hero, id, dirt.key(), true);
            if (inv.getItem(10).isEmpty() || inv.getItem(11).isEmpty() || r.coins != before) bad.add("sold a weapon or a named item");
            sell(hero, id, 123_456_789, true);
            if (r.coins != before) bad.add("a stale row sold something");

            double changeBefore = change(hero);
            sell(hero, id, bread.key(), false);
            double total = changeBefore + 8 * bread.price().each();
            if (count(hero, Items.BREAD) != 0) bad.add("Sell stack left bread");
            if (r.coins != before + (long) Math.floor(total + EPS)) bad.add("selling bread paid " + (r.coins - before));

            // buyback: the latest sale comes back for what it paid, change can't go negative
            List<Sold> list = buyback(hero);
            if (list.isEmpty() || !list.get(0).sample().is(Items.BREAD)) {
                bad.add("bread isn't first on the buyback list");
            } else {
                long cost = buybackCost(hero, list.get(0));
                long coins = r.coins;
                buyBack(hero, id, 0);
                if (count(hero, Items.BREAD) != 8) bad.add("buyback gave " + count(hero, Items.BREAD) + " bread");
                if (r.coins != coins - cost) bad.add("buyback charged " + (coins - r.coins) + ", expected " + cost);
                if (change(hero) < -EPS) bad.add("buyback left negative change");
                if (Math.abs((r.coins + change(hero)) - (before + changeBefore)) > 1e-6) bad.add("sell + buyback didn't come out even");
            }
            // buyback list is capped
            for (int i = 0; i < b.buyback() + 3; i++) {
                inv.setItem(13, new ItemStack(Items.STICK, 1));
                sell(hero, id, key(inv.getItem(13)), true);
            }
            if (buyback(hero).size() > b.buyback()) bad.add("buyback list grew past " + b.buyback());
            // rotten flesh came back to the pouch (it belongs there)
            int fleshAt = -1;
            List<Sold> now = buyback(hero);
            for (int i = 0; i < now.size(); i++) if (now.get(i).sample().is(Items.ROTTEN_FLESH)) fleshAt = i;
            if (fleshAt >= 0) {
                r.coins = 1000;
                buyBack(hero, id, fleshAt);
                if (r.pouch.getOrDefault("minecraft:rotten_flesh", 0L) != 100) bad.add("bought-back rotten flesh didn't go back to the pouch");
            }
        } finally {
            trader.discard();
            CHANGE.remove(u);
            BUYBACK.remove(u);
            r.pouch.clear();
            r.coins = 0;
            inv.clearContent();
        }
        return bad;
    }
}
