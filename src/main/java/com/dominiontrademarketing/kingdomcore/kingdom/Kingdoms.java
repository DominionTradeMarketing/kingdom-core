package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomCosts;
import com.dominiontrademarketing.kingdomcore.rules.KingdomSettings;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ModuleShape;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Clan kingdom building: blueprints, placing, upgrading, moving, demolishing and re-theming modules,
 * the clan bank and material stock, themes and tier upgrades. Everything here runs on the server.
 */
public final class Kingdoms {
    private Kingdoms() {}

    // ------------------------------------------------------------ lookups

    @Nullable
    static Clan clanOf(ServerPlayer player) {
        return KingdomData.get(player.server).clanOf(player.getUUID());
    }

    static boolean isKing(Clan clan, ServerPlayer player) {
        return clan.king.equals(player.getUUID());
    }

    /** Why this clan can't build this module in this theme at this level yet, or null. */
    @Nullable
    public static String lockedReason(Clan clan, ModuleDefinition def, String theme, int level) {
        if (def.tier() > clan.tier) return "Unlocks at " + KingdomTiers.name(def.tier()) + ".";
        int needTier = def.isCore() ? 0 : Definitions.kingdom().tierForLevel(level);
        if (needTier > clan.tier) return "Level " + roman(level) + " unlocks at " + KingdomTiers.name(needTier) + ".";
        if (!def.themeOnly().isEmpty() && !def.themeOnly().equals(theme)) {
            ThemeDefinition t = Definitions.themes().get(def.themeOnly());
            return "Only in the " + (t == null ? def.themeOnly() : t.name()) + " theme.";
        }
        if (!clan.themes.contains(theme)) return "Your clan hasn't unlocked that theme.";
        if (def.isCore() && clan.has(def.id())) return "Your kingdom already has its " + def.name() + ".";
        if (def.id().equals("wonder") && clan.has("wonder")) return "Only one Wonder per kingdom.";
        return null;
    }

    public static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            default -> String.valueOf(level);
        };
    }

    // ------------------------------------------------------------ paying

    /** Counts of item ids in the player's main inventory. */
    static Map<String, Integer> carried(ServerPlayer player) {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack s : player.getInventory().items) {
            if (s.isEmpty() || s.isDamaged()) continue;
            out.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
        }
        // the loot pouch counts as carried
        KingdomData.get(player.server).player(player.getUUID()).pouch.forEach((id, n) ->
                out.merge(id, (int) Math.min(Integer.MAX_VALUE, n), (a, b) -> (int) Math.min(Integer.MAX_VALUE, (long) a + b)));
        return out;
    }

    static void takeFromInventory(ServerPlayer player, Map<String, Integer> take) {
        for (Map.Entry<String, Integer> e : take.entrySet()) {
            int left = e.getValue();
            for (ItemStack s : player.getInventory().items) {
                if (left <= 0) break;
                if (s.isEmpty() || s.isDamaged() || !BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(e.getKey())) continue;
                int n = Math.min(left, s.getCount());
                s.shrink(n);
                left -= n;
            }
            if (left > 0) com.dominiontrademarketing.kingdomcore.qol.Pouch.take(player, e.getKey(), left);
        }
        player.getInventory().setChanged();
    }

    /** A readable list like "64 Stone Bricks, 4 Naga Scale". */
    public static String describe(Map<String, Integer> mats) {
        List<String> parts = new ArrayList<>();
        mats.forEach((k, v) -> parts.add(v + " " + ModuleBlocks.itemName(k)));
        return String.join(", ", parts);
    }

    /**
     * Tries to pay coins from the clan bank, topping up from the builder's own coins when the bank is short,
     * plus any materials from the stock, then the player's inventory.
     * Kingdom prices ship coins only; the materials map stays for an optional later item cost (gems, Draft).
     * Returns null when paid, or what is missing.
     */
    @Nullable
    static String pay(ServerPlayer player, Clan clan, long coins, Map<String, Integer> materials) {
        KingdomData data = KingdomData.get(player.server);
        long purse = data.player(player.getUUID()).coins;
        long[] split = KingdomCosts.splitCoins(coins, clan.bank, purse);
        if (split == null) {
            return "It costs " + coins + " coins: the clan bank has " + clan.bank + " and you have " + purse + ", "
                    + (coins - clan.bank - purse) + " short. Clan mates can chip in from the Kingdom Book (I), Treasury tab.";
        }
        Map<String, Integer> missing = KingdomCosts.missing(materials, clan.stock, carried(player));
        if (!missing.isEmpty()) return "Still needed: " + describe(missing) + ". Bring them or put them in the clan stock.";
        if (split[1] > 0 && !Coins.spend(player, split[1])) return "You don't have " + split[1] + " coins.";
        clan.bank -= split[0];
        if (split[1] > 0) {
            player.sendSystemMessage(Chat.info("The clan bank had " + split[0] + " coins, so you paid the other " + split[1] + " yourself."));
        }
        takeFromInventory(player, KingdomCosts.take(materials, clan.stock));
        KingdomData.get(player.server).setDirty();
        return null;
    }

    // ------------------------------------------------------------ bank and stock

    public static Component deposit(ServerPlayer player, long amount) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (amount <= 0) return Chat.error("Deposit at least 1 coin.");
        if (!Coins.spend(player, amount)) return Chat.error("You don't have " + amount + " coins.");
        clan.bank += amount;
        KingdomData.get(player.server).setDirty();
        tell(player.server, clan, Chat.info(player.getGameProfile().getName() + " put " + amount + " coins in the clan bank. Bank: " + clan.bank + "."));
        return Component.empty();
    }

    /** Every item a kingdom cost can ask for, in the clan's themes. */
    static Set<String> materialIds(Clan clan) {
        Set<String> out = new LinkedHashSet<>();
        Set<String> themes = clan.themes.isEmpty() ? Definitions.themes().keySet() : clan.themes;
        for (ModuleDefinition def : Definitions.modules().values()) {
            for (ModuleDefinition.Cost c : def.costs()) {
                for (String t : themes) out.addAll(ModuleBlocks.materials(c.materials(), Definitions.themes().get(t)).keySet());
            }
        }
        for (Map<String, Integer> m : Definitions.kingdom().tierMaterials()) out.addAll(ModuleBlocks.materials(m, null).keySet());
        // boss materials and kingdom items used at crafting stations (not everyday vanilla items like apples)
        for (com.dominiontrademarketing.kingdomcore.rules.StationRecipe r : Definitions.recipes().values()) {
            for (String id : r.inputs().keySet()) if (!id.startsWith("minecraft:")) out.add(id);
        }
        return out;
    }

    /** Moves every building material in the player's inventory into the clan stock. */
    public static Component depositMaterials(ServerPlayer player) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        Set<String> wanted = materialIds(clan);
        Map<String, Integer> moved = new LinkedHashMap<>();
        for (ItemStack s : player.getInventory().items) {
            if (s.isEmpty() || s.isDamaged()) continue;
            String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
            if (!wanted.contains(id)) continue;
            moved.merge(id, s.getCount(), Integer::sum);
            s.setCount(0);
        }
        if (moved.isEmpty()) return Chat.info("You aren't carrying any building materials.");
        moved.forEach((k, v) -> clan.stock.merge(k, v, Integer::sum));
        player.getInventory().setChanged();
        KingdomData.get(player.server).setDirty();
        return Component.literal("Put in the clan stock: " + describe(moved) + ".").withStyle(ChatFormatting.GREEN);
    }

    /** Takes items back out of the clan stock. */
    public static Component takeMaterials(ServerPlayer player, String itemId, int count) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        int have = clan.stock.getOrDefault(itemId, 0);
        int n = Math.min(have, Math.max(1, count));
        Item item = ModuleBlocks.itemOf(itemId);
        if (n <= 0 || item == null) return Chat.error("The clan stock has no " + ModuleBlocks.itemName(itemId) + ".");
        if (have - n == 0) clan.stock.remove(itemId);
        else clan.stock.put(itemId, have - n);
        int left = n;
        while (left > 0) {
            int stack = Math.min(left, item.getDefaultMaxStackSize());
            ItemStack s = new ItemStack(item, stack);
            if (!player.getInventory().add(s)) player.drop(s, false);
            left -= stack;
        }
        KingdomData.get(player.server).setDirty();
        return Chat.info("Took " + n + " " + ModuleBlocks.itemName(itemId) + " from the clan stock.");
    }

    // ------------------------------------------------------------ themes and tiers

    /** Crests a clan can fly (art kingdoms/concept/47; textures/gui/kingdom/crest/<id>.png). */
    public static final List<String> CRESTS = List.of("lion", "wolf", "dragon", "griffin", "eagle", "stag", "bear", "serpent",
            "raven", "tower", "swords", "anvil", "tree", "sun", "moon", "skull");

    /** The King picks the clan's crest. Free, and it can be changed any time. */
    public static Component setCrest(ServerPlayer player, String crest) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!isKing(clan, player)) return Chat.error("Only the King can pick the clan's crest.");
        if (!CRESTS.contains(crest)) return Chat.error("No crest called " + crest + ". Crests: " + String.join(", ", CRESTS) + ".");
        clan.crest = crest;
        KingdomData.get(player.server).setDirty();
        // the banners on the gates and the Keep change at once
        KingdomCrests.refresh(player.server.overworld(), clan);
        return Chat.info(clan.name + " now flies the " + crest + " crest.");
    }

    public static Component unlockTheme(ServerPlayer player, String themeId) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!isKing(clan, player)) return Chat.error("Only the King can pick themes.");
        ThemeDefinition theme = Definitions.themes().get(themeId);
        if (theme == null) return Chat.error("No theme called " + themeId + ".");
        if (clan.themes.contains(themeId)) return Chat.info("Your clan already builds in " + theme.name() + ".");
        KingdomSettings k = Definitions.kingdom();
        if (!clan.themes.isEmpty()) {
            if (clan.tier < k.themeUnlockTier()) return Chat.error("More themes unlock at " + KingdomTiers.name(k.themeUnlockTier()) + ".");
            if (clan.bank < k.themeCost()) return Chat.error(theme.name() + " costs " + k.themeCost() + " clan coins. The bank has " + clan.bank + ".");
            clan.bank -= k.themeCost();
        }
        boolean free = clan.themes.isEmpty();
        clan.themes.add(themeId);
        KingdomData.get(player.server).setDirty();
        tell(player.server, clan, Component.literal("Clan " + clan.name + " can now build in the " + theme.name() + " theme"
                + (free ? " (your free starting theme)." : ".")).withStyle(ChatFormatting.GREEN));
        return Component.empty();
    }

    /** Why the clan can't rise to the next tier, or null if it can. */
    @Nullable
    public static String tierUpProblem(MinecraftServer server, Clan clan) {
        if (clan.tier >= KingdomTiers.MAX_TIER) return "Your kingdom is already a Crown.";
        if (!clan.hasHeart()) return "Plant the Kingdom Heart first.";
        int next = clan.tier + 1;
        KingdomSettings k = Definitions.kingdom();
        String boss = k.bossFor(next);
        if (isAllGates(boss)) {
            List<String> left = gatesLeft(server, clan);
            if (!left.isEmpty()) return "Clan members must beat every boss gate first. Still to go: " + String.join(", ", left) + ".";
        } else if (!boss.isEmpty() && !bossBeaten(server, clan, boss)) return "A clan member must beat the " + bossName(boss) + " first.";
        if (!clan.has("keep")) return "Build your Keep first.";
        return null;
    }

    /**
     * The Crown's requirement: every boss gate beaten by some clan member. Also stands in for "final_boss" until a final
     * boss exists (2026-12-18: Crown and the Wonder were unreachable because it didn't).
     */
    static boolean isAllGates(String boss) {
        return boss.equals("all_gates") || (boss.equals("final_boss") && Definitions.dungeon("final_boss") == null
                && Definitions.bestiary().get("final_boss") == null);
    }

    /** Names of the boss gates no clan member has beaten yet. */
    static List<String> gatesLeft(MinecraftServer server, Clan clan) {
        List<String> left = new ArrayList<>();
        for (String id : Definitions.dungeons().keySet()) if (!bossBeaten(server, clan, id)) left.add(bossName(id));
        return left;
    }

    public static boolean bossBeaten(MinecraftServer server, Clan clan, String boss) {
        if (isAllGates(boss)) return !Definitions.dungeons().isEmpty() && gatesLeft(server, clan).isEmpty();
        KingdomData data = KingdomData.get(server);
        for (UUID m : clan.members) if (data.player(m).bossClears.contains(boss)) return true;
        return false;
    }

    public static String bossName(String boss) {
        var b = Definitions.bestiary().get(boss);
        if (b != null) return b.name();
        var d = Definitions.dungeon(boss);
        if (d != null) return d.name();
        if (isAllGates(boss)) return "every boss gate";
        if (boss.equals("final_boss")) return "final boss";
        return boss.replace('_', ' ');
    }

    public static Component tierUp(ServerPlayer player) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!isKing(clan, player)) return Chat.error("Only the King can raise the kingdom's tier.");
        String problem = tierUpProblem(player.server, clan);
        if (problem != null) return Chat.error(problem);
        int next = clan.tier + 1;
        KingdomSettings k = Definitions.kingdom();
        Map<String, Integer> mats = ModuleBlocks.materials(k.materialsFor(next), null);
        String unpaid = pay(player, clan, k.coinsFor(next), mats);
        if (unpaid != null) return Chat.error(unpaid);
        clan.tier = next;
        KingdomData.get(player.server).setDirty();
        tell(player.server, clan, Component.literal("The kingdom of " + clan.name + " is now a " + KingdomTiers.name(next) + "! ").withStyle(ChatFormatting.GOLD)
                .append(Chat.info("Its land grows to " + clan.territory().describe() + ". Builders are raising your Keep to match and moving the walls out.")));
        KingdomCore.LOGGER.info("Clan {} rose to tier {}", clan.name, next);
        growKeep(player.server, clan);
        return Component.empty();
    }

    /** The Keep's level follows the kingdom's tier. */
    public static void growKeep(MinecraftServer server, Clan clan) {
        Clan.PlacedModule keep = clan.firstOf("keep");
        if (keep == null) return;
        int want = Definitions.kingdom().keepLevel(clan.tier);
        ModuleDefinition keepDef = Definitions.modules().get("keep");
        if (keep.level >= want) {
            // same level: still bring it up to date with its blueprint, so every tier-up leaves a finished Keep
            if (keepDef != null) rebuild(server, clan, keep, keepDef, List.of());
            return;
        }
        ServerLevel level = server.overworld();
        Map<BlockPos, BlockState> before = ModuleBlocks.blocks(keep);
        keep.level = want;
        Map<BlockPos, BlockState> after = ModuleBlocks.blocks(keep);
        int[] kept = {0};
        List<ModuleBuilder.Op> ops = ModuleBuilder.changeOps(level, before, after, kept);
        ModuleDefinition def = Definitions.modules().get("keep");
        if (def == null) ModuleBuilder.queue(level, ops, () -> afterBuild(server, clan, keep));
        else rebuild(server, clan, keep, def, ops);
        KingdomData.get(server).setDirty();
    }

    /**
     * Rebuilds a building after its level or theme changed: first the plain template swap, then a finishing pass that
     * brings it fully to the new blueprint, so the change shows at once, even on buildings put up with an older version
     * of their blueprint (play test 2026-12-18: a Keep only looked upgraded after its owner pressed Repair).
     */
    static void rebuild(MinecraftServer server, Clan clan, Clan.PlacedModule m, ModuleDefinition def, List<ModuleBuilder.Op> swap) {
        ServerLevel level = server.overworld();
        if (swap.isEmpty()) {
            ThemeDefinition theme = Definitions.themes().get(m.theme);
            List<ModuleBuilder.Op> finish = theme == null ? List.of() : repairOps(level, m, def, theme, Fix.CHANGE);
            if (finish.isEmpty()) afterBuild(server, clan, m);
            else ModuleBuilder.queue(level, finish, () -> afterBuild(server, clan, m), clearOut(level, m, def));
            return;
        }
        BlockPos exit = clearOut(level, m, def);
        ModuleBuilder.queue(level, swap, () -> {
            ThemeDefinition theme = Definitions.themes().get(m.theme);
            List<ModuleBuilder.Op> finish = theme == null ? List.of() : repairOps(level, m, def, theme, Fix.CHANGE);
            if (finish.isEmpty()) {
                afterBuild(server, clan, m);
                return;
            }
            KingdomCore.LOGGER.info("Clan {} {}: finishing pass, {} blocks", clan.name, m.module, finish.size());
            ModuleBuilder.queue(level, finish, () -> afterBuild(server, clan, m), exit);
        }, exit);
    }

    /** The stamp of the blueprint a placed building should match right now (0 if its files are missing). */
    static int stampOf(Clan.PlacedModule m) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = Definitions.themes().get(m.theme);
        if (def == null || theme == null) return 0;
        return def.level(m.level).shape(theme.roof()).stamp() * 31 + m.theme.hashCode();
    }

    /**
     * Called every few seconds. When an update changed a building's blueprint (fixed windows, bigger halls), the first
     * time its whole footprint is loaded it is quietly brought up to the new blueprint, one building at a time.
     * Uses {@link Fix#AUTO}: things players built or placed inside are never touched, filled chests never.
     * Returns the building it started on, or null.
     */
    @Nullable
    public static Clan.PlacedModule refreshOutdated(MinecraftServer server) {
        if (ModuleBuilder.busy()) return null;
        ServerLevel level = server.overworld();
        for (Clan clan : KingdomData.get(server).clans().values()) {
            if (clan.heart == null || !Area.OVERWORLD.equals(clan.heartDim)) continue;
            List<Clan.PlacedModule> all = new ArrayList<>(clan.modules);
            all.addAll(clan.walls);
            for (Clan.PlacedModule m : all) {
                if (m.module.equals("keep")) {
                    // Keeps saved when it had three levels: move them to their tier's level (it only ever grows)
                    ModuleDefinition keepDef = Definitions.modules().get("keep");
                    int lv = keepDef == null ? m.level : Math.min(keepDef.maxLevel(), Definitions.kingdom().keepLevel(clan.tier));
                    if (lv > m.level) m.level = lv;
                }
                int want = stampOf(m);
                if (want == 0 || m.blueprint == want) continue;
                ModuleDefinition def = Definitions.modules().get(m.module);
                ThemeDefinition theme = Definitions.themes().get(m.theme);
                Area box = Planner.footprint(m, def, clan.heartDim).grow(1);
                if (!level.hasChunksAt(box.minX(), box.minZ(), box.maxX(), box.maxZ())) continue;
                m.blueprint = want;
                KingdomData.get(server).setDirty();
                List<ModuleBuilder.Op> ops = repairOps(level, m, def, theme, Fix.AUTO);
                if (ops.isEmpty()) continue;
                KingdomCore.LOGGER.info("Clan {}: bringing {} up to its updated blueprint ({} blocks)", clan.name, m.module, ops.size());
                ModuleBuilder.queue(level, ops, () -> afterBuild(server, clan, m), clearOut(level, m, def));
                return m;
            }
        }
        return null;
    }

    /** Moves everyone inside a building's box out of its front door before the builders start. Returns that spot. */
    static BlockPos clearOut(ServerLevel level, Clan.PlacedModule m, ModuleDefinition def) {
        BlockPos exit = ModuleBuilder.exitSpot(level, def, m.level, m.origin, m.rot);
        Area box = Planner.footprint(m, def, level.dimension().location().toString());
        ModuleBuilder.evacuate(level, box.minX(), box.minZ(), box.maxX(), box.maxZ(), m.origin.getY() - 2,
                m.origin.getY() + Planner.height(def, m.level) + 6, exit);
        return exit;
    }

    /**
     * Puts a building back the way its blueprint has it: missing or broken walls, floors and roofs come back, terrain or
     * plants that grew or fell into it are cleared and the foundation is filled. Free. Furniture and chests players
     * added in its open spaces stay, and chests with items in them are never touched.
     */
    public static Component repair(ServerPlayer player, int uid) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        Clan.PlacedModule m = clan.module(uid);
        if (m == null) return Chat.error("That building isn't in your kingdom.");
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = Definitions.themes().get(m.theme);
        if (def == null || theme == null) return Chat.error("That building's files are missing.");
        if (ModuleBuilder.busy()) return Chat.error("Builders are busy. Try again in a few seconds.");
        ServerLevel level = player.server.overworld();
        List<ModuleBuilder.Op> ops = new ArrayList<>(repairOps(level, m, def, theme));
        // the Keep's Repair button looks after the kingdom's walls too
        if (def.isCore()) ops.addAll(KingdomWalls.repairOps(level, clan));
        String name = def.nameIn(m.theme);
        if (ops.isEmpty()) {
            afterBuild(player.server, clan, m);
            return Chat.info("The " + name + " is already in perfect shape.");
        }
        BlockPos exit = clearOut(level, m, def);
        ModuleBuilder.queue(level, ops, () -> afterBuild(player.server, clan, m), exit);
        KingdomCore.LOGGER.info("Clan {} repaired {} ({} blocks)", clan.name, m.module, ops.size());
        return Component.literal("Repairing the " + name + ": " + ops.size() + " blocks to fix. Your chests and furniture stay.")
                .withStyle(ChatFormatting.GREEN);
    }

    /** The block changes that bring a building back to its blueprint (see {@link #repair}). */
    static List<ModuleBuilder.Op> repairOps(ServerLevel level, Clan.PlacedModule m, ModuleDefinition def, ThemeDefinition theme) {
        return repairOps(level, m, def, theme, Fix.REPAIR);
    }

    /** How hard a repair pass may push. */
    enum Fix {
        /** The Repair button: every wall spot is rebuilt, open spots lose nature and the building's own blocks. */
        REPAIR,
        /** After an upgrade, tier-up or re-theme: like REPAIR, but wall spots holding a player's own block stay. */
        CHANGE,
        /**
         * Nobody pressed anything (a blueprint changed in an update): like CHANGE, but open spots only lose nature and
         * blocks some level of this blueprint has at that very spot, so things players built inside are never touched.
         */
        AUTO
    }

    /**
     * Like {@link #repairOps(ServerLevel, Clan.PlacedModule, ModuleDefinition, ThemeDefinition)}. With {@code gentle} a wall
     * spot is only rebuilt when it is empty, natural, or holds one of the building's own blocks (from any level or theme,
     * e.g. left over from an older version of its blueprint), so blocks players swapped into the walls stay. Used for the
     * finishing pass after an upgrade, tier-up or re-theme.
     */
    static List<ModuleBuilder.Op> repairOps(ServerLevel level, Clan.PlacedModule m, ModuleDefinition def, ThemeDefinition theme, Fix fix) {
        boolean gentle = fix != Fix.REPAIR;
        Map<BlockPos, BlockState> blocks = ModuleBlocks.blocks(m);
        Area box = Planner.footprint(m, def, level.dimension().location().toString());
        int width = box.maxX() - box.minX() + 1;
        int depth = box.maxZ() - box.minZ() + 1;
        boolean pad = def.snap() != ModuleDefinition.Snap.FREE;
        List<ModuleBuilder.Op> all = ModuleBuilder.placeOps(level, blocks, m.origin, width, depth, Planner.height(def, m.level), pad,
                ModuleBlocks.state(theme, "FOUNDATION", 0), Definitions.kingdom().maxFoundation());
        // blocks this building uses at any level: left over from an older version of its blueprint, they may be cleared
        Set<net.minecraft.world.level.block.Block> own = new java.util.HashSet<>();
        for (int lv = 1; lv <= def.maxLevel(); lv++) {
            for (BlockState b : ModuleBlocks.blocks(def, theme, lv, m.origin, m.rot).values()) {
                if (!b.isAir() && !b.hasBlockEntity()) own.add(b.getBlock());
            }
        }
        // gentle: wall spots may also be rebuilt over this building's blocks from any other theme (after a re-theme)
        Set<net.minecraft.world.level.block.Block> anyTheme = new java.util.HashSet<>(own);
        // AUTO: which of the building's blocks each spot has at some level in some theme
        Map<BlockPos, Set<net.minecraft.world.level.block.Block>> at = new HashMap<>();
        if (gentle) {
            for (ThemeDefinition t : Definitions.themes().values()) {
                for (int lv = 1; lv <= def.maxLevel(); lv++) {
                    for (Map.Entry<BlockPos, BlockState> e : ModuleBlocks.blocks(def, t, lv, m.origin, m.rot).entrySet()) {
                        BlockState b = e.getValue();
                        if (b.isAir() || b.hasBlockEntity()) continue;
                        anyTheme.add(b.getBlock());
                        if (fix == Fix.AUTO) at.computeIfAbsent(e.getKey(), k -> new java.util.HashSet<>()).add(b.getBlock());
                    }
                }
            }
        }
        List<ModuleBuilder.Op> ops = new ArrayList<>();
        List<ModuleBuilder.Op> clears = new ArrayList<>();
        for (ModuleBuilder.Op op : all) {
            BlockState world = level.getBlockState(op.pos());
            if (ModuleBuilder.same(world, op.state())) continue;
            if (ModuleBuilder.hasFilledContainer(level, op.pos())) continue;
            // roads and lamp posts the builders laid across a yard stay
            if (KingdomRoads.laid(level, op.pos())) continue;
            if (op.state().isAir()) {
                // the blueprint's open spaces: clear what nature put there and the building's own old blocks,
                // never what players placed (torches, beds, chests, their own decorations)
                if (world.isAir()) continue;
                boolean mine = fix == Fix.AUTO ? at.getOrDefault(op.pos(), Set.of()).contains(world.getBlock()) : own.contains(world.getBlock());
                if (!(ModuleBuilder.natural(world) || mine)) continue;
                clears.add(op);
                continue;
            }
            if (gentle && !(ModuleBuilder.natural(world) || anyTheme.contains(world.getBlock()))) continue;
            ops.add(op);
        }
        // top down, so nothing is left floating, then the blueprint's blocks bottom up
        clears.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        clears.addAll(ops);
        return clears;
    }

    // ------------------------------------------------------------ placing

    /**
     * Places (or moves) a module where the plan says. Takes the cost, records it and queues the build.
     *
     * @param moveUid a module being moved, or 0 to build a new one
     */
    /** What happened when placing: ok is true once the build is queued and paid for. */
    public record Placed(boolean ok, Component message) {}

    public static Component place(ServerPlayer player, String moduleId, String themeId, BlockPos target, int rot, int moveUid) {
        return placeResult(player, moduleId, themeId, target, rot, moveUid).message();
    }

    public static Placed placeResult(ServerPlayer player, String moduleId, String themeId, BlockPos target, int rot, int moveUid) {
        return placeResult(player, moduleId, themeId, target, rot, moveUid, 0);
    }

    public static Placed placeResult(ServerPlayer player, String moduleId, String themeId, BlockPos target, int rot, int moveUid, int lift) {
        Component msg = placeInner(player, moduleId, themeId, target, rot, moveUid, lift);
        return new Placed(msg.getStyle().getColor() != null && msg.getStyle().getColor().equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.GREEN)), msg);
    }

    private static Component placeInner(ServerPlayer player, String moduleId, String themeId, BlockPos target, int rot, int moveUid, int lift) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        ModuleDefinition def = Definitions.modules().get(moduleId);
        ThemeDefinition theme = Definitions.themes().get(themeId);
        if (def == null || theme == null) return Chat.error("That blueprint is out of date.");
        if (!player.level().dimension().equals(Level.OVERWORLD)) return Chat.error("Kingdoms are in the overworld.");
        ServerLevel level = player.serverLevel();
        Clan.PlacedModule moving = moveUid > 0 ? clan.module(moveUid) : null;
        if (moveUid > 0 && moving == null) return Chat.error("That building isn't in your kingdom any more.");
        if (moving != null && !isKing(clan, player)) return Chat.error("Only the King can move buildings.");
        int buildLevel = moving != null ? moving.level : (def.isCore() ? Definitions.kingdom().keepLevel(clan.tier) : 1);
        if (moving == null) {
            String locked = lockedReason(clan, def, themeId, 1);
            if (locked != null) return Chat.error(locked);
        }
        if (ModuleBuilder.busy()) return Chat.error("Builders are busy with another building. Try again in a few seconds.");
        Planner.Plan plan = Planner.plan(level, clan, def, buildLevel, target, rot, moving, lift);
        if (!plan.ok()) return Chat.error(plan.problem());

        Clan.PlacedModule placed;
        if (moving != null) {
            // take the old one down first (kept player blocks stay), then build at the new spot
            Map<BlockPos, BlockState> old = ModuleBlocks.blocks(moving);
            ModuleBuilder.queue(level, ModuleBuilder.removeOps(level, old, moving.origin.getY()), null);
            moving.origin = plan.origin();
            moving.rot = plan.rot();
            placed = moving;
        } else {
            ModuleDefinition.Cost cost = def.cost(1);
            Map<String, Integer> mats = ModuleBlocks.materials(cost.materials(), theme);
            String unpaid = pay(player, clan, cost.coins(), mats);
            if (unpaid != null) return Chat.error(unpaid);
            placed = new Clan.PlacedModule(clan.nextModuleId++, def.id(), themeId, buildLevel, plan.origin(), plan.rot(), level.getGameTime());
            placed.paidCoins = cost.coins();
            mats.forEach((k, v) -> placed.paidMaterials.merge(k, v, Integer::sum));
            clan.modules.add(placed);
        }
        KingdomData.get(player.server).setDirty();
        Map<BlockPos, BlockState> blocks = ModuleBlocks.blocks(placed);
        BlockState foundation = ModuleBlocks.state(theme, "FOUNDATION", 0);
        boolean pad = def.snap() != ModuleDefinition.Snap.FREE;
        List<ModuleBuilder.Op> ops = ModuleBuilder.placeOps(level, blocks, plan.origin(), plan.width(), plan.depth(), plan.height(), pad,
                foundation, Definitions.kingdom().maxFoundation());
        // the old road and lamps under the new spot go first; the roads are laid again round it once it stands
        List<ModuleBuilder.Op> clearRoad = KingdomRoads.clearFor(level, clan, plan.area(clan.heartDim));
        if (!clearRoad.isEmpty()) ops.addAll(0, clearRoad);
        placed.blended = false;
        BlockPos exit = clearOut(level, placed, def);
        ModuleBuilder.queue(level, ops, () -> afterBuild(player.server, clan, placed), exit);
        KingdomCore.LOGGER.info("Clan {} {} {} ({}) at {}", clan.name, moving != null ? "moved" : "placed", def.id(), themeId, plan.origin());
        String verb = moving != null ? "Moving" : "Building";
        return Component.literal(verb + " the " + def.nameIn(themeId) + "...").withStyle(ChatFormatting.GREEN);
    }

    /** Runs after a module's blocks are all set: the Keep takes the Heart in. */
    static void afterBuild(MinecraftServer server, Clan clan, Clan.PlacedModule m) {
        m.blueprint = stampOf(m);
        KingdomData.get(server).setDirty();
        KingdomRoads.markDirty(clan);
        if (!m.module.equals("keep")) return;
        ModuleDefinition def = Definitions.modules().get("keep");
        int[] h = def == null ? null : def.level(m.level).marks().get("heart");
        if (h == null || clan.heart == null) return;
        BlockPos heart = ModuleBlocks.toWorld(def, m.origin, m.rot, h[0], h[1], h[2]);
        if (heart.equals(clan.heart)) return;
        ServerLevel level = server.overworld();
        if (HeartPedestal.isHeart(level.getBlockState(clan.heart))) {
            level.setBlockAndUpdate(clan.heart, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }
        HeartCrystals.remove(level, clan.heart);
        clan.heart = heart;
        KingdomData.get(server).setDirty();
    }

    public static Component upgrade(ServerPlayer player, int uid) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        Clan.PlacedModule m = clan.module(uid);
        if (m == null) return Chat.error("That building isn't in your kingdom.");
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = Definitions.themes().get(m.theme);
        if (def == null || theme == null) return Chat.error("That building's files are missing.");
        if (def.isCore()) return Chat.error("The Keep grows by itself when the kingdom's tier rises.");
        if (m.level >= def.maxLevel()) return Chat.error("It's already at level " + roman(def.maxLevel()) + ".");
        int next = m.level + 1;
        int needTier = Definitions.kingdom().tierForLevel(next);
        if (clan.tier < needTier) return Chat.error("Level " + roman(next) + " unlocks at " + KingdomTiers.name(needTier) + ".");
        if (ModuleBuilder.busy()) return Chat.error("Builders are busy. Try again in a few seconds.");
        ModuleDefinition.Cost cost = def.cost(next);
        Map<String, Integer> mats = ModuleBlocks.materials(cost.materials(), theme);
        String unpaid = pay(player, clan, cost.coins(), mats);
        if (unpaid != null) return Chat.error(unpaid);
        m.paidCoins += cost.coins();
        mats.forEach((k, v) -> m.paidMaterials.merge(k, v, Integer::sum));
        ServerLevel level = player.server.overworld();
        Map<BlockPos, BlockState> before = ModuleBlocks.blocks(m);
        m.level = next;
        Map<BlockPos, BlockState> after = ModuleBlocks.blocks(m);
        int[] kept = {0};
        List<ModuleBuilder.Op> ops = ModuleBuilder.changeOps(level, before, after, kept);
        // new top floors may rise over trees: clear natural blocks in the way
        KingdomData.get(player.server).setDirty();
        rebuild(player.server, clan, m, def, ops);
        return Component.literal("Upgrading the " + def.nameIn(m.theme) + " to level " + roman(next) + "."
                + " Your own blocks and chests stay.").withStyle(ChatFormatting.GREEN);
    }

    public static Component retheme(ServerPlayer player, int uid, String themeId) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        Clan.PlacedModule m = clan.module(uid);
        if (m == null) return Chat.error("That building isn't in your kingdom.");
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = Definitions.themes().get(themeId);
        if (def == null || theme == null) return Chat.error("Unknown building or theme.");
        if (m.theme.equals(themeId)) return Chat.info("It's already " + theme.name() + ".");
        if (!clan.themes.contains(themeId)) return Chat.error("Your clan hasn't unlocked " + theme.name() + ".");
        if (!def.themeOnly().isEmpty()) return Chat.error("A signature building keeps its own theme.");
        if (ModuleBuilder.busy()) return Chat.error("Builders are busy. Try again in a few seconds.");
        double share = Definitions.kingdom().rethemeShare();
        long coins = (long) Math.ceil(m.paidCoins * share);
        if (clan.bank < coins) return Chat.error("Re-theming costs " + coins + " clan coins. The bank has " + clan.bank + ".");
        clan.bank -= coins;
        ServerLevel level = player.server.overworld();
        Map<BlockPos, BlockState> before = ModuleBlocks.blocks(m);
        m.theme = themeId;
        Map<BlockPos, BlockState> after = ModuleBlocks.blocks(m);
        int[] kept = {0};
        List<ModuleBuilder.Op> ops = ModuleBuilder.changeOps(level, before, after, kept);
        rebuild(player.server, clan, m, def, ops);
        KingdomData.get(player.server).setDirty();
        return Component.literal("Turning the " + def.name() + " into a " + def.nameIn(themeId) + " for " + coins + " coins.").withStyle(ChatFormatting.GREEN);
    }

    public static Component demolish(ServerPlayer player, int uid) {
        Clan clan = clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!isKing(clan, player)) return Chat.error("Only the King can demolish buildings.");
        Clan.PlacedModule m = clan.module(uid);
        if (m == null) return Chat.error("That building isn't in your kingdom.");
        ModuleDefinition def = Definitions.modules().get(m.module);
        if (def != null && def.isCore()) return Chat.error("The Keep holds the Heart and can't be demolished.");
        if (ModuleBuilder.busy()) return Chat.error("Builders are busy. Try again in a few seconds.");
        ServerLevel level = player.server.overworld();
        long minutes = (level.getGameTime() - m.placedAt) / 1200L;
        double share = Definitions.kingdom().refundShare(minutes);
        long coins = (long) Math.floor(m.paidCoins * share);
        clan.bank += coins;
        KingdomCosts.refund(m.paidMaterials, clan.stock, share);
        Map<BlockPos, BlockState> blocks = ModuleBlocks.blocks(m);
        clan.modules.remove(m);
        KingdomData.get(player.server).setDirty();
        ModuleBuilder.queue(level, ModuleBuilder.removeOps(level, blocks, m.origin.getY()), () -> KingdomRoads.markDirty(clan));
        String name = def == null ? m.module : def.nameIn(m.theme);
        return Component.literal("Demolishing the " + name + ". Refunded " + (int) Math.round(share * 100) + "%: "
                + coins + " coins" + (m.paidMaterials.isEmpty() ? "" : " and materials to the clan stock") + ".").withStyle(ChatFormatting.YELLOW);
    }

    // ------------------------------------------------------------ template blocks

    /** The placed module whose template owns this block (unchanged since it was placed), or null. */
    @Nullable
    public static Clan.PlacedModule templateOwner(Clan clan, ServerLevel level, BlockPos pos) {
        List<Clan.PlacedModule> all = new ArrayList<>(clan.modules);
        all.addAll(clan.walls);
        for (Clan.PlacedModule m : all) {
            ModuleDefinition def = Definitions.modules().get(m.module);
            if (def == null) continue;
            if (!Planner.footprint(m, def, clan.heartDim).contains(clan.heartDim, pos.getX(), pos.getZ())) continue;
            BlockState t = ModuleBlocks.templateAt(m, pos);
            if (t != null && !t.isAir() && ModuleBuilder.same(level.getBlockState(pos), t)) return m;
        }
        return null;
    }

    /** True if a module of this kind is built anywhere in the clan's kingdom. */
    public static boolean built(Clan clan, String moduleId) {
        return clan.has(moduleId);
    }

    // ------------------------------------------------------------ helpers

    static void tell(MinecraftServer server, Clan clan, Component msg) {
        for (UUID m : clan.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(m);
            if (p != null) p.sendSystemMessage(msg);
        }
    }

    public static MutableComponent costText(long coins, Map<String, Integer> mats) {
        String m = describe(mats);
        return Component.literal(coins + " clan coins" + (m.isEmpty() ? "" : " + " + m));
    }

    /** Footprint size in blocks after rotation, as "16x16". */
    public static String sizeText(ModuleDefinition def) {
        return ModuleShape.width(def.sizeX(), def.sizeZ(), 0) + "x" + ModuleShape.depth(def.sizeX(), def.sizeZ(), 0);
    }
}
