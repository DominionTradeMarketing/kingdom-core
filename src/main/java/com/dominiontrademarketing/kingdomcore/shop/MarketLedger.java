package com.dominiontrademarketing.kingdomcore.shop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Keeps bounties honest now that the market sells basics (wood, food, leather...). Repeatable bounties ask for some of
 * those same things (Timber Order: 32 spruce logs for 25 coins), so buying them and handing them straight in would be
 * free coins. Instead, for a while after a purchase, a repeatable bounty pays back what the market goods cost you plus
 * the full pay for the share you gathered yourself: buying to skip the grind still works, it just never profits.
 *
 * <p>Invisible to anyone who gathers: nothing is tagged, so bought and gathered stacks still stack together. Kept in
 * memory (a restart forgets it), like the Market Trader's buyback list.
 */
public final class MarketLedger {
    private MarketLedger() {}

    /** How long a purchase counts against bounty pay. */
    public static final long KEEP_MS = 2L * 60 * 60 * 1000;

    /**
     * Bounty items crafted from market goods: target -> (bought item or #tag -> how many make one). A barrel is 7
     * planks, which is 1.75 logs.
     */
    static final Map<String, Map<String, Double>> MADE_FROM = Map.of(
            "minecraft:barrel", Map.of("#minecraft:logs", 1.75));

    /** One purchase: {@code left} of an item still unaccounted for, at {@code each} coins apiece. */
    static final class Buy {
        final Item item;
        double left;
        final double each;
        final long at;

        Buy(Item item, double left, double each, long at) {
            this.item = item;
            this.left = left;
            this.each = each;
            this.at = at;
        }
    }

    private static final Map<UUID, List<Buy>> BOUGHT = new HashMap<>();
    /** Test hook: the clock. */
    static java.util.function.LongSupplier clock = System::currentTimeMillis;

    /** A purchase from any town shop: {@code count} items for {@code coins} in all. */
    public static void record(ServerPlayer player, ItemStack sample, int count, long coins) {
        if (sample.isEmpty() || count <= 0) return;
        BOUGHT.computeIfAbsent(player.getUUID(), u -> new ArrayList<>())
                .add(new Buy(sample.getItem(), count, coins / (double) count, clock.getAsLong()));
    }

    public static void clear(ServerPlayer player) {
        BOUGHT.remove(player.getUUID());
    }

    /** What a turn-in pays and why. {@code spent} = coins the player paid the market for goods handed in. */
    public record Pay(int coins, int full, long spent) {
        public boolean reduced() {
            return coins < full;
        }
    }

    /** Pay for a bounty turn-in, without changing anything. */
    public static Pay preview(ServerPlayer player, QuestDefinition quest) {
        return settle(player, quest, false);
    }

    /** Pay for a bounty turn-in; the purchases it used are crossed off. Call before the items are taken. */
    public static Pay settle(ServerPlayer player, QuestDefinition quest) {
        return settle(player, quest, true);
    }

    private static Pay settle(ServerPlayer player, QuestDefinition quest, boolean commit) {
        int full = quest.rewardCoins();
        List<Buy> list = BOUGHT.get(player.getUUID());
        if (!quest.repeatable() || full <= 0 || list == null) return new Pay(full, full, 0);
        long now = clock.getAsLong();
        list.removeIf(b -> now - b.at > KEEP_MS || b.left <= 1e-9);
        if (list.isEmpty()) {
            BOUGHT.remove(player.getUUID());
            return new Pay(full, full, 0);
        }
        // work on copies so a preview changes nothing
        Map<Buy, Double> left = new HashMap<>();
        for (Buy b : list) left.put(b, b.left);
        double spent = 0;
        double units = 0;
        double boughtUnits = 0;
        for (QuestDefinition.Objective o : quest.objectives()) {
            if (o.type() != QuestDefinition.ObjectiveType.DELIVER || o.count() <= 0) continue;
            units += o.count();
            Item target = item(o.target());
            double need = o.count();
            // the item itself, newest purchase first
            for (int i = list.size() - 1; i >= 0 && need > 1e-9; i--) {
                Buy b = list.get(i);
                if (b.item != target) continue;
                double take = Math.min(need, left.get(b));
                left.put(b, left.get(b) - take);
                need -= take;
                spent += take * b.each;
                boughtUnits += take;
            }
            // or what it is made from
            Map<String, Double> from = MADE_FROM.get(o.target());
            if (from != null && need > 1e-9) {
                for (Map.Entry<String, Double> src : from.entrySet()) {
                    double perUnit = src.getValue();
                    for (int i = list.size() - 1; i >= 0 && need > 1e-9; i--) {
                        Buy b = list.get(i);
                        if (!matches(b.item, src.getKey())) continue;
                        double take = Math.min(need * perUnit, left.get(b));
                        left.put(b, left.get(b) - take);
                        need -= take / perUnit;
                        spent += take * b.each;
                        boughtUnits += take / perUnit;
                    }
                }
            }
        }
        if (boughtUnits <= 1e-9) return new Pay(full, full, 0);
        if (commit) {
            for (Map.Entry<Buy, Double> e : left.entrySet()) e.getKey().left = e.getValue();
            list.removeIf(b -> b.left <= 1e-9);
            if (list.isEmpty()) BOUGHT.remove(player.getUUID());
        }
        double gathered = units <= 0 ? 0 : Math.max(0, 1 - boughtUnits / units);
        long spentCoins = (long) Math.ceil(spent - 1e-9);
        // bought share: paid back at cost (never more than the bounty); gathered share: full pay
        int pay = (int) Math.min(full, Math.floor(spent + full * gathered + 1e-9));
        return new Pay(Math.max(0, pay), full, spentCoins);
    }

    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? null : BuiltInRegistries.ITEM.get(rl);
    }

    private static boolean matches(Item item, String idOrTag) {
        if (idOrTag.startsWith("#")) {
            ResourceLocation rl = ResourceLocation.tryParse(idOrTag.substring(1));
            return rl != null && new ItemStack(item).is(TagKey.create(Registries.ITEM, rl));
        }
        return item == item(idOrTag);
    }

    // ------------------------------------------------------------ self test

    /**
     * No coin loops between the shops and everything else that pays coins for items: a shop never sells anything for
     * less than the Market Trader, the Jeweler or a clan Steward pays for it, and buying a repeatable bounty's items
     * never pays more than they cost. Gatherers still get full pay; purchases stop counting after {@link #KEEP_MS}.
     */
    public static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        var shops = com.dominiontrademarketing.kingdomcore.data.Definitions.shops();
        var mining = com.dominiontrademarketing.kingdomcore.data.Definitions.mining();
        Map<String, Double> steward = com.dominiontrademarketing.kingdomcore.data.Definitions.production().sell();
        for (var shop : shops.values()) {
            for (ShopDefinition.Entry e : shop.entries()) {
                ItemStack st = ShopItems.stack(e);
                if (st.isEmpty()) continue;
                double each = e.price() / (double) e.count();
                String id = e.item();
                for (var other : shops.values()) {
                    if (other.buying() == null) continue;
                    Merchant.Price p = Merchant.price(other.buying(), st);
                    if (p.buys() && p.each() >= each - 1e-9) bad.add(shop.id() + " sells " + id + " at " + each + " each, " + other.id() + " buys it for " + p.each());
                }
                Integer jeweler = mining.prices().get(id);
                if (jeweler != null && jeweler >= each) bad.add(shop.id() + " sells " + id + " below the Jeweler's price " + jeweler);
                Double s = steward.get(id);
                if (s != null && s >= each) bad.add(shop.id() + " sells " + id + " at " + each + ", the Steward sells it for " + s);
            }
        }
        // every repeatable bounty: buying all of it pays back at most what it cost
        var quests = com.dominiontrademarketing.kingdomcore.data.Definitions.quests().values();
        for (QuestDefinition q : quests) {
            if (!q.repeatable()) continue;
            for (QuestDefinition.Objective o : q.objectives()) {
                if (o.type() != QuestDefinition.ObjectiveType.DELIVER) continue;
                for (var shop : shops.values()) {
                    for (ShopDefinition.Entry e : shop.entries()) {
                        boolean direct = e.item().equals(o.target());
                        Map<String, Double> from = MADE_FROM.get(o.target());
                        ItemStack st = ShopItems.stack(e);
                        boolean source = from != null && !st.isEmpty() && from.keySet().stream().anyMatch(k -> matches(st.getItem(), k));
                        if (!direct && !source) continue;
                        clear(hero);
                        double per = direct ? 1 : from.entrySet().stream().filter(k -> matches(st.getItem(), k.getKey())).findFirst().get().getValue();
                        int need = (int) Math.ceil(o.count() * per);
                        int packs = (need + e.count() - 1) / e.count();
                        record(hero, st, packs * e.count(), (long) packs * e.price());
                        Pay pay = preview(hero, q);
                        long cost = (long) packs * e.price();
                        if (q.objectives().size() == 1 && pay.coins() > cost) {
                            bad.add(q.id() + ": buying " + e.item() + " for " + cost + " coins pays " + pay.coins());
                        }
                    }
                }
            }
        }
        clear(hero);

        // the rules on one bounty, with made-up purchases
        QuestDefinition timber = com.dominiontrademarketing.kingdomcore.data.Definitions.quests().get("timber_order");
        if (timber != null) {
            ItemStack spruce = new ItemStack(net.minecraft.world.item.Items.SPRUCE_LOG);
            long realNow = System.currentTimeMillis();
            clock = () -> realNow;
            try {
                if (preview(hero, timber).coins() != timber.rewardCoins()) bad.add("gathered timber isn't full pay");
                record(hero, spruce, 32, 10);
                Pay p = preview(hero, timber);
                if (p.coins() != Math.min(10, timber.rewardCoins())) bad.add("bought timber pays " + p.coins() + ", expected 10");
                if (preview(hero, timber).coins() != p.coins()) bad.add("preview crossed purchases off");
                clear(hero);
                record(hero, spruce, 16, 5);
                Pay half = preview(hero, timber);
                int want = (int) Math.min(timber.rewardCoins(), Math.floor(5 + timber.rewardCoins() / 2.0));
                if (half.coins() != want) bad.add("half-bought timber pays " + half.coins() + ", expected " + want);
                settle(hero, timber);
                if (preview(hero, timber).coins() != timber.rewardCoins()) bad.add("a settled purchase still counts");
                record(hero, spruce, 32, 10);
                clock = () -> realNow + KEEP_MS + 1000;
                if (preview(hero, timber).coins() != timber.rewardCoins()) bad.add("an old purchase still counts");
            } finally {
                clock = System::currentTimeMillis;
                clear(hero);
            }
        } else {
            bad.add("no timber_order bounty to test with");
        }
        QuestDefinition kegs = com.dominiontrademarketing.kingdomcore.data.Definitions.quests().get("stolen_kegs");
        if (kegs != null) {
            record(hero, new ItemStack(net.minecraft.world.item.Items.OAK_LOG), 32, 10);
            if (!preview(hero, kegs).reduced()) bad.add("barrels made from bought logs still get full pay");
            clear(hero);
        }
        return bad;
    }

    /** Debug: how many purchases this player still has counting. */
    public static int open(ServerPlayer player) {
        List<Buy> list = BOUGHT.get(player.getUUID());
        if (list == null) return 0;
        int n = 0;
        for (Iterator<Buy> it = list.iterator(); it.hasNext();) if (it.next().left > 1e-9) n++;
        return n;
    }
}
