package com.dominiontrademarketing.kingdomcore.npc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.quest.QuestHunt;
import com.dominiontrademarketing.kingdomcore.quest.QuestWhere;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.gear.GearTiers;
import com.dominiontrademarketing.kingdomcore.rules.GearLadder;
import com.dominiontrademarketing.kingdomcore.gear.GearUpgradeRecipe;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomItems;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

/**
 * A player's class gear path at the Blacksmith: the ten tiers of their class (tier 1 bought, every later tier forged
 * from the piece below plus that tier's parts, once the player has its level and boss, see gear/GearTiers), which pieces they have, and the next piece for
 * each slot with what it needs and where that drops. Like an MMO's "next upgrade" list: one place that answers
 * "how do I get stronger gear?". The Blacksmith also makes crafted pieces for you, so nobody needs to know the
 * crafting table or smithing table recipes.
 */
public final class GearPath {
    /** The five pieces of a set, in display order. Index 0 is the weapon. */
    public static final String[] PIECES = {"weapon", "helmet", "chestplate", "leggings", "boots"};
    static final String SHOP = "blacksmith";

    private GearPath() {}

    /** One thing a piece needs: an item, how many, how many the player has, and where it comes from ("" = common). */
    public record Need(Item item, int need, int have, String where) {
        public boolean met() {
            return have >= need;
        }
    }

    /**
     * The next piece for one slot.
     * @param price coins at the Blacksmith's racks, or -1 when it is crafted
     * @param shopIndex its index in the Blacksmith shop, or -1
     * @param lock why the player can't use this tier yet (level or boss, see gear/GearTiers), or null
     */
    public record Step(GearDefinition set, int piece, Item item, int price, int shopIndex, List<Need> needs, @Nullable String lock) {
        public boolean bought() {
            return price >= 0;
        }

        public boolean ready() {
            return lock == null && !needs.isEmpty() && needs.stream().allMatch(Need::met);
        }

        public String name() {
            return GearPath.name(item);
        }
    }

    /** The player's class sets, lowest tier first. Empty without a class. */
    public static List<GearDefinition> sets(String classId) {
        List<GearDefinition> out = new ArrayList<>();
        String family = com.dominiontrademarketing.kingdomcore.data.Definitions.family(classId); // spin-offs use their base class's gear
        for (GearDefinition d : Gear.definitions()) if (d.classId().equals(family)) out.add(d);
        out.sort(Comparator.comparingInt(GearDefinition::tier));
        return out;
    }

    public static Item item(GearDefinition set, int piece) {
        String id = piece == 0 ? set.weapon().id() : set.id() + "_" + PIECES[piece];
        ResourceLocation rl = ResourceLocation.fromNamespaceAndPath("kingdom_core", id);
        return BuiltInRegistries.ITEM.containsKey(rl) ? BuiltInRegistries.ITEM.get(rl) : Items.AIR;
    }

    /** How many of an item the player carries or wears. */
    public static int count(ServerPlayer player, Item item) {
        return item == Items.AIR ? 0 : player.getInventory().countItem(item);
    }

    /** Pieces of {@code set} the player has (0 to 5). */
    public static int owned(ServerPlayer player, GearDefinition set) {
        int n = 0;
        for (int i = 0; i < PIECES.length; i++) if (count(player, item(set, i)) > 0) n++;
        return n;
    }

    /** For each slot, the tier of the best piece the player has (0 = none). */
    static int[] bestTiers(ServerPlayer player, List<GearDefinition> sets) {
        int[] best = new int[PIECES.length];
        for (GearDefinition set : sets) {
            for (int i = 0; i < PIECES.length; i++) {
                if (count(player, item(set, i)) > 0) best[i] = Math.max(best[i], set.tier());
            }
        }
        return best;
    }

    /** The tier the player is working on: the lowest tier among their slots, plus one. 0 = all done. */
    public static int goalTier(ServerPlayer player, List<GearDefinition> sets) {
        if (sets.isEmpty()) return 0;
        int min = Integer.MAX_VALUE;
        for (int t : bestTiers(player, sets)) min = Math.min(min, t);
        int top = sets.get(sets.size() - 1).tier();
        return min >= top ? 0 : min + 1;
    }

    /** The next pieces to get: every slot still below the goal tier, with what each needs. */
    public static List<Step> next(ServerPlayer player, ClassDefinition cls) {
        List<GearDefinition> sets = sets(cls.id());
        int goal = goalTier(player, sets);
        List<Step> out = new ArrayList<>();
        if (goal == 0) return out;
        GearDefinition target = sets.stream().filter(s -> s.tier() == goal).findFirst().orElse(null);
        if (target == null) return out;
        int[] best = bestTiers(player, sets);
        String lock = GearTiers.lock(player, goal);
        ShopDefinition shop = Definitions.shops().get(SHOP);
        for (int i = 0; i < PIECES.length; i++) {
            if (best[i] >= goal) continue;
            Item item = item(target, i);
            if (item == Items.AIR) continue;
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            int price = -1;
            int index = -1;
            if (shop != null) {
                for (int e = 0; e < shop.entries().size(); e++) {
                    if (shop.entries().get(e).item().equals(id)) {
                        price = shop.entries().get(e).price();
                        index = e;
                        break;
                    }
                }
            }
            out.add(new Step(target, i, item, price, index, price >= 0 ? List.of() : needs(player, item), lock));
        }
        return out;
    }

    /** What the crafting or smithing recipe for {@code result} takes, counted against the player's bag. */
    static List<Need> needs(ServerPlayer player, Item result) {
        Map<Item, Integer> want = new LinkedHashMap<>();
        Recipe<?> recipe = recipeFor(player, result);
        if (recipe instanceof GearUpgradeRecipe up) {
            add(want, up.base());
            add(want, up.addition());
            add(want, up.template());
        } else if (recipe != null) {
            for (Ingredient ing : recipe.getIngredients()) add(want, ing);
        }
        List<Need> out = new ArrayList<>();
        // Rarest first: boss parts and alloys before iron and leather.
        want.forEach((item, n) -> out.add(new Need(item, n, count(player, item), where(item))));
        out.sort(Comparator.comparing((Need n) -> n.where().isEmpty()));
        return out;
    }

    private static void add(Map<Item, Integer> want, Ingredient ing) {
        if (ing.isEmpty()) return;
        ItemStack[] options = ing.getItems();
        if (options.length == 0) return;
        want.merge(options[0].getItem(), 1, Integer::sum);
    }

    static Recipe<?> recipeFor(ServerPlayer player, Item result) {
        Recipe<?> fallback = null;
        for (RecipeHolder<?> holder : player.server.getRecipeManager().getRecipes()) {
            Recipe<?> r = holder.value();
            if (r.getResultItem(player.server.registryAccess()).getItem() != result) continue;
            if (r instanceof GearUpgradeRecipe || r instanceof CraftingRecipe) return r;
            fallback = r;
        }
        return fallback;
    }

    /** Where an item comes from, for the "Need" lines: the clan Forge for alloys, else the monsters that drop it. */
    public static String where(Item item) {
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("kingdom_core")) return "";
        if (KingdomItems.ALLOYS.contains(path)) return "Blacksmith or clan Forge";
        if (Gear.of(new ItemStack(item)) != null) return "";
        if (path.endsWith("_ingot")) return "mining · ore guide at the Jeweler";
        if (path.startsWith("royal_")) return "mining · Jeweler";
        String name = name(item);
        // Common world enemies first (easiest to farm), then rare bosses, then gate bosses.
        List<BestiaryEntry> all = new ArrayList<>();
        Definitions.creatures().values().stream().filter(e -> BestiaryEntry.ENEMY.equals(e.category())).forEach(all::add);
        Definitions.creatures().values().stream().filter(e -> !BestiaryEntry.ENEMY.equals(e.category())).forEach(all::add);
        all.addAll(Definitions.bestiary().values());
        for (BestiaryEntry e : all) {
            for (String drop : e.drops()) {
                if (!drop.startsWith(name)) continue;
                String who = e.name().replaceFirst("^The ", "").replaceFirst(",.*$", "");
                // World enemies: say where they live too ("Gloom Slime: 600+ blocks from town, in any cave, or
                // anywhere at night"). A mage spent an hour looking with only the name to go on (2026-12-18).
                EntityType<?> type = BestiaryEntry.ENEMY.equals(e.category()) ? QuestHunt.type(e.entity()) : null;
                return type != null && EnemySpawns.info(type) != null ? who + ": " + QuestWhere.creatureWhere(type) : who;
            }
        }
        return "";
    }

    /**
     * The world enemies that drop a part the player's next gear pieces still need (and may use: not level or boss
     * locked). The hunt helper brings these near like quest prey, so nobody wanders for an hour for a gear part.
     */
    public static java.util.Set<EntityType<?>> prey(ServerPlayer player) {
        java.util.Set<EntityType<?>> out = new java.util.LinkedHashSet<>();
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        ClassDefinition cls = record.classId == null ? null : Definitions.classes().get(record.classId);
        if (cls == null) return out;
        for (Step s : next(player, cls)) {
            if (s.lock() != null) continue;
            for (Need n : s.needs()) {
                if (n.met()) continue;
                EntityType<?> type = dropper(n.item());
                if (type != null) out.add(type);
            }
        }
        return out;
    }

    /** The common world enemy that drops {@code item} (by the bestiary's drop lines), or null. */
    @Nullable
    public static EntityType<?> dropper(Item item) {
        if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("kingdom_core")) return null;
        String name = name(item);
        for (BestiaryEntry e : Definitions.creatures().values()) {
            if (!BestiaryEntry.ENEMY.equals(e.category())) continue;
            for (String drop : e.drops()) {
                if (!drop.startsWith(name)) continue;
                EntityType<?> type = QuestHunt.type(e.entity());
                if (type != null && EnemySpawns.info(type) != null) return type;
            }
        }
        return null;
    }

    /** "Naga Steel 0/1 (clan Forge) · Troll Hide 2/2 ✔ · Iron Ingot 1/4". */
    public static String needText(List<Need> needs) {
        List<String> parts = new ArrayList<>();
        for (Need n : needs) {
            String name = name(n.item());
            String s = (n.met() ? "§a" : "§c") + name + " " + Math.min(n.have(), n.need()) + "/" + n.need() + "§r";
            if (!n.met() && !n.where().isEmpty()) s += " §7(" + n.where() + ")§r";
            parts.add(s);
        }
        return String.join(" · ", parts);
    }

    /** A one-line summary for the Get Stronger page and the class pick tip, like "Levy set 2/5 · next: Levy Helmet, 30 coins". */
    public static String summary(ServerPlayer player, ClassDefinition cls) {
        List<GearDefinition> sets = sets(cls.id());
        if (sets.isEmpty()) return "";
        List<Step> next = next(player, cls);
        if (next.isEmpty()) return "Your best " + cls.name() + " gear is complete";
        Step s = next.get(0);
        int have = owned(player, s.set());
        String head = "Tier " + s.set().tier() + " " + s.set().name() + " set " + have + "/" + PIECES.length;
        if (s.bought()) return head + " · next: " + s.name() + ", " + s.price() + " coins";
        if (s.lock() != null) return "Tier " + s.set().tier() + " " + s.set().name() + " " + s.lock();
        return head + " · next: " + s.name() + (s.ready() ? ", ready to upgrade" : "");
    }

    /** How a tier is reached, for ladder rows: "Lv 15 · beat the Twilight Lich · Lichbound Silver (clan Forge)". */
    public static String howTo(GearDefinition set) {
        GearLadder.Tier t = GearTiers.ladder().tier(set.tier());
        if (t == null) return "";
        List<String> parts = new ArrayList<>();
        parts.add("Lv " + t.level());
        if (!t.bossName().isEmpty()) parts.add("beat " + t.bossName());
        if (set.tier() == 1) parts.add("buy here");
        else if (!t.part().isEmpty()) {
            Item part = BuiltInRegistries.ITEM.get(ResourceLocation.parse(t.part()));
            String where = where(part);
            parts.add(name(part) + (where.isEmpty() ? "" : " (" + where + ")"));
        }
        return String.join(" · ", parts);
    }

    /** "✔" for a finished set, "Now" for the tier being worked on, "Locked" for one the player can't use yet. */
    public static String tag(ServerPlayer player, GearDefinition set, int goal) {
        if (owned(player, set) == PIECES.length) return "\u2714";
        if (set.tier() == goal) return GearTiers.lock(player, goal) == null ? "Now" : "Locked";
        if (set.tier() < goal) return "";
        return GearTiers.lock(player, set.tier()) == null ? "Later" : "Locked";
    }

    // ------------------------------------------------------------ the Blacksmith makes it

    /** The Blacksmith makes the next crafted piece from what the player carries (same cost as the recipe, no fee). */
    public static Component forge(ServerPlayer player, String itemId) {
        if (!NpcManager.isNear(player, NpcManager.Role.BLACKSMITH)) return Chat.error("Stand next to the Blacksmith.");
        ClassDefinition cls = com.dominiontrademarketing.kingdomcore.skills.Skills.classOf(player);
        if (cls == null) return Chat.error("Pick a class at the Class Master first.");
        Step step = null;
        for (Step s : next(player, cls)) {
            if (BuiltInRegistries.ITEM.getKey(s.item()).toString().equals(itemId)) step = s;
        }
        if (step == null || step.bought()) return Chat.error("That isn't your next piece.");
        if (step.lock() != null) return Chat.error("Tier " + step.set().tier() + " " + step.lock() + ". Level up and beat the bosses on the way.");
        if (!step.ready()) return Chat.error("Still missing: " + strip(needText(step.needs())));
        Recipe<?> recipe = recipeFor(player, step.item());
        ItemStack made;
        if (recipe instanceof GearUpgradeRecipe up) {
            // The old piece goes in, so its rolls and rune carry over like at a smithing table.
            ItemStack base = take(player, up.base().getItems()[0].getItem(), 1);
            ItemStack template = take(player, up.template().getItems()[0].getItem(), 1);
            ItemStack addition = take(player, up.addition().getItems()[0].getItem(), 1);
            made = up.assemble(new SmithingRecipeInput(template, base, addition), player.server.registryAccess());
        } else {
            for (Need n : step.needs()) take(player, n.item(), n.need());
            made = new ItemStack(step.item());
        }
        String name = made.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME) ? made.getHoverName().getString() : name(made.getItem());
        if (!player.getInventory().add(made)) player.drop(made, false);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.7f, 1.0f);
        player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.5f, 1.4f);
        player.sendSystemMessage(Component.literal("The Blacksmith upgrades it: you get " + name + ". Equip it to feel the difference.")
                .withStyle(ChatFormatting.GOLD));
        ClientSync.sync(player, true);
        TownNpcs.talk(player, NpcManager.Role.BLACKSMITH);
        return Component.empty();
    }

    // ------------------------------------------------------------ alloys at the Blacksmith

    /**
     * Coins the Blacksmith charges to make one alloy, in {@link KingdomItems#ALLOYS} order (Draft). A clan's own Forge
     * makes the same alloy from the same parts with no fee and two at a time, so a kingdom stays the better route
     * but never the only one (person 2026-12-18: "fix all 17", conflict #1).
     */
    static final int[] ALLOY_FEES = {40, 80, 120, 160, 200, 300};

    /** The kingdom Forge recipe that makes {@code alloy}, or null when it isn't an alloy. */
    @Nullable
    public static com.dominiontrademarketing.kingdomcore.rules.StationRecipe alloyRecipe(Item alloy) {
        String id = BuiltInRegistries.ITEM.getKey(alloy).toString();
        for (var r : Definitions.recipes().values()) {
            if (r.output().equals(id) && r.madeAt("forge")) return r;
        }
        return null;
    }

    /** The Blacksmith's fee for one {@code alloy}, or -1 when it isn't an alloy. */
    public static int alloyFee(Item alloy) {
        var key = BuiltInRegistries.ITEM.getKey(alloy);
        if (!key.getNamespace().equals("kingdom_core")) return -1;
        int i = KingdomItems.ALLOYS.indexOf(key.getPath());
        return i < 0 ? -1 : ALLOY_FEES[Math.min(i, ALLOY_FEES.length - 1)];
    }

    /** The gear tier whose upgrade uses {@code alloy} (gear_tiers.json "part"), or 0 if none. */
    static int tierUsing(Item alloy) {
        String id = BuiltInRegistries.ITEM.getKey(alloy).toString();
        for (int t = 1; t <= 10; t++) {
            GearLadder.Tier tier = GearTiers.ladder().tier(t);
            if (tier != null && tier.part().equals(id)) return t;
        }
        return 0;
    }

    /** What making one alloy takes at the Blacksmith, counted against the bag. Empty when it isn't an alloy. */
    public static List<Need> alloyNeeds(ServerPlayer player, Item alloy) {
        var recipe = alloyRecipe(alloy);
        List<Need> out = new ArrayList<>();
        if (recipe == null) return out;
        for (var e : recipe.inputs().entrySet()) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(e.getKey()));
            if (item == Items.AIR) continue;
            out.add(new Need(item, e.getValue(), count(player, item) + clanStock(player, item), where(item)));
        }
        return out;
    }

    /**
     * How many of {@code item} the player's clan stock holds. The Blacksmith draws alloy parts from it too, so what
     * Guards bring home from expeditions feeds every member's gear, kingdom Forge or not (fix #15).
     */
    public static int clanStock(ServerPlayer player, Item item) {
        var clan = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(player.server).clanOf(player.getUUID());
        if (clan == null || item == Items.AIR) return 0;
        return clan.stock.getOrDefault(BuiltInRegistries.ITEM.getKey(item).toString(), 0);
    }

    /**
     * Why the player can't have the Blacksmith make {@code alloy} yet (the same level and boss as the gear tier that
     * uses it), or null when they can. Parts and coins are checked when it's made.
     */
    @Nullable
    public static String alloyLock(ServerPlayer player, Item alloy) {
        if (alloyRecipe(alloy) == null) return "isn't an alloy";
        int tier = tierUsing(alloy);
        return tier == 0 ? null : GearTiers.lock(player, tier);
    }

    /** The Blacksmith makes one alloy from the same parts as a kingdom Forge, plus a coin fee. */
    public static Component makeAlloy(ServerPlayer player, String itemId) {
        if (!NpcManager.isNear(player, NpcManager.Role.BLACKSMITH)) return Chat.error("Stand next to the Blacksmith.");
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        Item alloy = rl == null || !BuiltInRegistries.ITEM.containsKey(rl) ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
        int fee = alloy == Items.AIR ? -1 : alloyFee(alloy);
        if (fee < 0 || alloyRecipe(alloy) == null) return Chat.error("The Blacksmith only makes gear alloys.");
        String lock = alloyLock(player, alloy);
        if (lock != null) return Chat.error(name(alloy) + ": the gear that uses it " + lock + ".");
        List<Need> needs = alloyNeeds(player, alloy);
        if (!needs.stream().allMatch(Need::met)) return Chat.error("Still missing: " + strip(needText(needs)));
        if (Coins.balance(player.server, player.getUUID()) < fee) return Chat.error("The Blacksmith charges " + fee + " coins for " + name(alloy) + ".");
        if (!Coins.spend(player, fee)) return Chat.error("The Blacksmith charges " + fee + " coins for " + name(alloy) + ".");
        int fromStock = 0;
        for (Need n : needs) {
            int bag = Math.min(n.need(), count(player, n.item()));
            if (bag > 0) take(player, n.item(), bag);
            int rest = n.need() - bag;
            if (rest > 0) {
                var clan = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(player.server).clanOf(player.getUUID());
                String id = BuiltInRegistries.ITEM.getKey(n.item()).toString();
                clan.stock.put(id, clan.stock.getOrDefault(id, 0) - rest);
                if (clan.stock.get(id) <= 0) clan.stock.remove(id);
                fromStock += rest;
                com.dominiontrademarketing.kingdomcore.data.KingdomData.get(player.server).setDirty();
            }
        }
        if (fromStock > 0) player.sendSystemMessage(Component.literal(fromStock + " of the parts came from your clan stock.").withStyle(ChatFormatting.GRAY));
        ItemStack made = new ItemStack(alloy);
        if (!player.getInventory().add(made)) player.drop(made, false);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.6f, 0.8f);
        player.sendSystemMessage(Component.literal("The Blacksmith smelts you a " + name(alloy) + " for " + fee
                + " coins. (A clan Forge makes two, with no fee.)").withStyle(ChatFormatting.GOLD));
        ClientSync.sync(player, true);
        TownNpcs.talk(player, NpcManager.Role.BLACKSMITH);
        return Component.empty();
    }

    /** Takes {@code n} of an item from the bag, then armor and offhand; returns one of the stacks taken (count 1). */
    private static ItemStack take(ServerPlayer player, Item item, int n) {
        Inventory inv = player.getInventory();
        ItemStack first = ItemStack.EMPTY;
        for (int slot = 0; slot < inv.getContainerSize() && n > 0; slot++) {
            ItemStack s = inv.getItem(slot);
            if (s.is(item)) {
                if (first.isEmpty()) first = s.copyWithCount(1);
                int t = Math.min(n, s.getCount());
                s.shrink(t);
                n -= t;
            }
        }
        inv.setChanged();
        return first.isEmpty() ? new ItemStack(item) : first;
    }

    private static com.google.gson.JsonObject lang;

    /**
     * An item's English name. A dedicated server only knows vanilla's names, so kingdom_core items are read from
     * the mod's own en_us.json (the same text players see).
     */
    public static String name(Item item) {
        String key = item.getDescriptionId();
        String vanilla = net.minecraft.locale.Language.getInstance().getOrDefault(key);
        if (!vanilla.equals(key)) return vanilla;
        if (lang == null) {
            try (var in = GearPath.class.getResourceAsStream("/assets/kingdom_core/lang/en_us.json")) {
                lang = in == null ? new com.google.gson.JsonObject()
                        : com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (java.io.IOException | RuntimeException e) {
                lang = new com.google.gson.JsonObject();
            }
        }
        return lang.has(key) ? lang.get(key).getAsString() : key;
    }

    public static String strip(String s) {
        return s.replaceAll("§.", "");
    }

    static PlayerRecord record(ServerPlayer player) {
        return KingdomData.get(player.server).player(player.getUUID());
    }
}
