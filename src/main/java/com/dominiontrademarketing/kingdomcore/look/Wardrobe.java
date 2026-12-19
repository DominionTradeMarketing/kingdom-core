package com.dominiontrademarketing.kingdomcore.look;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.GearTiers;
import com.dominiontrademarketing.kingdomcore.look.Costumes.Costume;
import com.dominiontrademarketing.kingdomcore.mount.Mounts;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.network.Toasts;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The Wardrobe (person 2026-12-18: "Let people equip better cosmetics that show instead of their armor, make some
 * cool costumes. Also make it so that you can choose if your armor is visible").
 *
 * <p>Like the outfit tab of Guild Wars 2 and the "hide helmet" switches of most RPGs: a costume is worn over the
 * armor and only changes how you look, and each armor piece (helmet, chest, legs, boots) can be hidden on its own.
 * Costumes are not items, so they never fill the bag. A few are bought for coins right in the Wardrobe; the rest
 * come from playing every other system (person 2026-12-18: "make vanity items drop by progression too. Make all of my
 * systems work together"): gate bosses, rare world bosses, levels, titles, mining ranks, quests and bounties,
 * companions, mounts, the clan kingdom and its sieges, each announced with a banner the moment it is earned. Every
 * class armor look comes free with its gear tier, so a look you liked can stay on over stronger armor. Anything not
 * owned can be tried on for a few seconds first.
 *
 * <p>Opened from the Kingdom menu (Character, Looks) or /kingdom wardrobe. The choice is saved per player and
 * sent to every client with the HUD sync ("looks"), where {@link WardrobeClient} draws it.
 */
public final class Wardrobe {
    private static final String[] SLOT_IDS = {"head", "chest", "legs", "feet"};
    private static final String[] SLOT_NAMES = {"Helmet", "Chest", "Legs", "Boots"};
    private static final int ALL_HIDDEN = (1 << SLOT_IDS.length) - 1;
    private static final int CHECK_TICKS = 40;

    /** A costume being tried on: its id and the server tick it comes off. */
    private record Try(String id, long until) {}

    private static final Map<UUID, Try> TRYING = new HashMap<>();

    private Wardrobe() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(Wardrobe::onCommands);
        NeoForge.EVENT_BUS.addListener(Wardrobe::onTick);
    }

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    // ------------------------------------------------------------ what a player owns and shows

    /**
     * True if this player may wear the costume. A costume once bought or earned is kept for good (leaving the clan
     * doesn't take the Kingsguard look away); gear looks follow the gear tier.
     */
    public static boolean owns(ServerPlayer p, Costume c) {
        if (c.source() == Costumes.Source.GEAR) return GearTiers.allowed(p) >= c.level();
        if (record(p).costumes.contains(c.id())) return true;
        if (c.source() == Costumes.Source.SHOP) return false;
        long[] pr = progress(p, c);
        return pr[0] >= pr[1];
    }

    /**
     * How far along an earned costume is: {have, need}. Every other system feeds this: gate bosses, levels, rare
     * world bosses, titles (bestiary, world events, Daily Chests, wild sites, lore), mining ranks, quests and
     * bounties, companions, mounts, the clan kingdom and its sieges.
     */
    public static long[] progress(ServerPlayer p, Costume c) {
        PlayerRecord r = record(p);
        return switch (c.source()) {
            case SHOP -> new long[] {r.costumes.contains(c.id()) ? 1 : 0, 1};
            case BOSS -> new long[] {r.bossClears.contains(c.target()) ? 1 : 0, 1};
            case LEVEL -> new long[] {r.level, c.level()};
            case KILL -> {
                var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(c.target())).orElse(null);
                yield new long[] {type == null ? 0 : Math.min(1, p.getStats().getValue(Stats.ENTITY_KILLED.get(type))), 1};
            }
            case TITLE -> new long[] {r.titles.contains(c.target()) ? 1 : 0, 1};
            case MINING -> new long[] {r.miningRank, c.level()};
            case QUESTS -> new long[] {r.completedQuests.size(), c.level()};
            case COMPANIONS -> new long[] {r.companions.size(), c.level()};
            case MOUNTS -> new long[] {Mounts.stable(p).owned.size(), c.level()};
            case CLAN -> {
                Clan clan = KingdomData.get(p.server).clanOf(p.getUUID());
                // tier 0 is the Camp, so being in a clan with a kingdom counts from "tier + 1"
                yield new long[] {clan == null || clan.heart == null ? 0 : clan.tier + 1, c.level() + 1};
            }
            case SIEGES -> {
                Clan clan = KingdomData.get(p.server).clanOf(p.getUUID());
                yield new long[] {clan == null ? 0 : clan.raidsWon, c.level()};
            }
            case GEAR -> new long[] {GearTiers.allowed(p), c.level()};
        };
    }

    /** How a costume is got, like "300 coins", "Beat the Naga" or "Slay Grimtooth". */
    public static String how(Costume c) {
        return switch (c.source()) {
            case SHOP -> c.coins() + " coins";
            case BOSS -> {
                DungeonDefinition d = Definitions.dungeon(c.target());
                yield "Beat the " + (d == null ? c.target() : d.name());
            }
            case LEVEL -> "Reach Lv " + c.level();
            case KILL -> {
                var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(c.target())).orElse(null);
                yield "Slay " + (type == null ? c.target() : type.getDescription().getString()) + ", a rare boss";
            }
            case TITLE -> {
                var t = Definitions.titles().title(c.target());
                yield t == null ? "Earn the title " + c.target() : t.desc() + " (title: " + t.name() + ")";
            }
            case MINING -> {
                var ranks = Definitions.mining().perks().ranks();
                yield "Reach mining rank " + (c.level() < ranks.size() ? ranks.get(c.level()).name() : String.valueOf(c.level()));
            }
            case QUESTS -> "Finish " + c.level() + " different quests or bounties";
            case COMPANIONS -> "Recruit " + c.level() + " companions";
            case MOUNTS -> "Own " + c.level() + " mounts";
            case CLAN -> c.level() <= 0 ? "Found or join a clan kingdom"
                    : "Be in a clan whose kingdom is " + KingdomTiers.NAMES.get(Math.min(c.level(), KingdomTiers.NAMES.size() - 1)) + " or better";
            case SIEGES -> "Win " + c.level() + " sieges with your clan";
            case GEAR -> "Comes with gear tier " + c.level();
        };
    }

    /** {@link #how} with the count so far for the counted ones: "Own 3 mounts (1 / 3)". */
    private static String howFar(ServerPlayer p, Costume c) {
        long[] pr = progress(p, c);
        return pr[1] > 1 && c.source() != Costumes.Source.SHOP && c.source() != Costumes.Source.CLAN
                ? how(c) + " (" + Math.min(pr[0], pr[1]) + " / " + pr[1] + ")" : how(c);
    }

    /** The costume being tried on right now, or null. */
    @Nullable
    private static Costume trying(ServerPlayer p) {
        Try t = TRYING.get(p.getUUID());
        if (t == null) return null;
        if (p.server.getTickCount() >= t.until()) {
            TRYING.remove(p.getUUID());
            return null;
        }
        return Costumes.get(t.id());
    }

    /** The costume this player shows right now (tried on, or worn), or null for their armor. */
    @Nullable
    public static Costume shown(ServerPlayer p) {
        Costume tried = trying(p);
        if (tried != null) return tried;
        Costume worn = Costumes.get(record(p).costume);
        return worn != null && owns(p, worn) ? worn : null;
    }

    /** Bit i set = the piece in Costumes.SLOTS[i] is hidden. */
    public static int hidden(ServerPlayer p) {
        return record(p).hiddenArmor & ALL_HIDDEN;
    }

    /**
     * For the HUD sync: player name to "costume id|hidden bits" for everyone online who shows something other than
     * their plain armor. Every client gets everyone's entry, so costumes look the same to all.
     */
    public static JsonObject looksJson(MinecraftServer server) {
        JsonObject out = new JsonObject();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String look = lookText(p);
            if (!look.isEmpty()) out.addProperty(p.getGameProfile().getName(), look);
        }
        return out;
    }

    /** One player's entry of {@link #looksJson}: "costume id|hidden bits", or "" when they show their plain armor. */
    static String lookText(ServerPlayer p) {
        Costume c = shown(p);
        int hidden = hidden(p);
        return c == null && hidden == 0 ? "" : (c == null ? "" : c.id()) + "|" + hidden;
    }

    // ------------------------------------------------------------ actions

    private static Component done(ServerPlayer p, Component msg) {
        KingdomData.get(p.server).setDirty();
        for (ServerPlayer other : p.server.getPlayerList().getPlayers()) ClientSync.sync(other, false);
        p.level().playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.8f, 1.1f);
        return msg;
    }

    /** Wears an owned costume; "" or "none" goes back to the armor. */
    public static Component wear(ServerPlayer p, String id) {
        PlayerRecord r = record(p);
        if (id.isEmpty() || id.equals("none")) {
            r.costume = "";
            TRYING.remove(p.getUUID());
            return done(p, Chat.info("You're showing your own armor."));
        }
        Costume c = Costumes.get(id);
        if (c == null) return Chat.error("No costume called " + id + ".");
        if (!owns(p, c)) return Chat.error("You don't have " + c.name() + " yet: " + how(c) + ".");
        r.costume = c.id();
        TRYING.remove(p.getUUID());
        return done(p, Component.literal("You're wearing " + c.name() + ". Your stats stay the same.").withStyle(ChatFormatting.GREEN));
    }

    /** Shows a costume the player doesn't own for a few seconds, so they can see it before buying or earning it. */
    public static Component tryOn(ServerPlayer p, String id) {
        Costume c = Costumes.get(id);
        if (c == null) return Chat.error("No costume called " + id + ".");
        if (owns(p, c)) return wear(p, id);
        TRYING.put(p.getUUID(), new Try(c.id(), p.server.getTickCount() + Costumes.trySeconds() * 20L));
        return done(p, Chat.info("Trying on " + c.name() + " for " + Costumes.trySeconds() + " seconds. " + how(c) + " to keep it."));
    }

    /** Buys a shop costume and puts it on. */
    public static Component buy(ServerPlayer p, String id) {
        Costume c = Costumes.get(id);
        if (c == null) return Chat.error("No costume called " + id + ".");
        PlayerRecord r = record(p);
        if (owns(p, c)) return wear(p, id);
        if (c.source() != Costumes.Source.SHOP) return Chat.error(c.name() + " can't be bought: " + how(c) + ".");
        if (!Coins.spend(p, c.coins())) return Chat.error(c.name() + " costs " + c.coins() + " coins. You have " + Coins.balance(p.server, p.getUUID()) + ".");
        r.costumes.add(c.id());
        r.costume = c.id();
        TRYING.remove(p.getUUID());
        p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5f, 1.4f);
        return done(p, Component.literal("Bought " + c.name() + " for " + c.coins() + " coins. It's yours for good, and you're wearing it.")
                .withStyle(ChatFormatting.GREEN));
    }

    private static int slotIndex(String slot) {
        for (int i = 0; i < SLOT_IDS.length; i++) if (SLOT_IDS[i].equals(slot)) return i;
        return -1;
    }

    /** Hides or shows one piece ("head", "chest", "legs", "feet"), or all of them ("all" hides, "none" shows). */
    public static Component toggle(ServerPlayer p, String slot) {
        PlayerRecord r = record(p);
        if (slot.equals("all")) {
            r.hiddenArmor = ALL_HIDDEN;
            return done(p, Chat.info("All four armor pieces are hidden. They still protect you."));
        }
        if (slot.equals("none")) {
            r.hiddenArmor = 0;
            return done(p, Chat.info("All four armor pieces are showing."));
        }
        int i = slotIndex(slot);
        if (i < 0) return Chat.error("Pick head, chest, legs, feet, all or none.");
        r.hiddenArmor = (r.hiddenArmor ^ (1 << i)) & ALL_HIDDEN;
        boolean nowHidden = (r.hiddenArmor & (1 << i)) != 0;
        return done(p, Chat.info(SLOT_NAMES[i] + (nowHidden ? ": hidden. It still protects you." : ": showing.")));
    }

    // ------------------------------------------------------------ earned costumes, try-on timer

    private static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_TICKS != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) check(p);
        TRYING.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    /** Ends a finished try-on and announces boss and level costumes the moment they are earned. */
    static void check(ServerPlayer p) {
        Try t = TRYING.get(p.getUUID());
        if (t != null && p.server.getTickCount() >= t.until()) {
            TRYING.remove(p.getUUID());
            Costume c = Costumes.get(t.id());
            if (c != null) p.sendSystemMessage(Chat.info(c.name() + " is back in the Wardrobe. " + how(c) + " to keep it."));
        }
        PlayerRecord r = record(p);
        for (Costume c : Costumes.named()) {
            if (c.source() == Costumes.Source.SHOP || r.costumes.contains(c.id()) || !owns(p, c)) continue;
            r.costumes.add(c.id());
            KingdomData.get(p.server).setDirty();
            Toasts.show(p, "found", "New costume", c.name(), earnedLine(c) + " · Kingdom menu, Character, Looks", List.of());
            p.sendSystemMessage(Component.literal("New costume: " + c.name() + ". ").withStyle(ChatFormatting.GOLD)
                    .append(Chat.button("Open Wardrobe", "/kingdom wardrobe", "See it and put it on", ChatFormatting.GREEN)));
        }
    }

    // ------------------------------------------------------------ the Wardrobe page

    private static int group(Costume c) {
        return switch (c.source()) {
            case SHOP -> 0;
            case BOSS, KILL -> 1;
            case CLAN, SIEGES -> 3;
            default -> 2;
        };
    }

    private static String icon(Costume c) {
        return GearLooks.ARMOR_MOD + ":" + c.sets()[1] + "_chestplate";
    }

    public static Component open(ServerPlayer p) {
        check(p);
        PlayerRecord r = record(p);
        Costume worn = Costumes.get(r.costume);
        if (worn != null && !owns(p, worn)) worn = null;
        Costume tried = trying(p);
        int hidden = hidden(p);
        int have = 0;
        for (Costume c : Costumes.named()) if (owns(p, c)) have++;

        ClientSync.Dialog d = new ClientSync.Dialog("Wardrobe", "minecraft:leather_chestplate");
        d.tab("wardrobe");
        d.preview();
        d.subtitle("Looks only: your stats never change");
        d.chip("Wearing: " + (worn == null ? "my armor" : worn.name()), worn == null ? "info" : "good");
        d.chip("Costumes: " + have + " / " + Costumes.named().size(), have == 0 ? "info" : "good");

        if (tried != null) {
            d.section("Trying on");
            if (tried.source() == Costumes.Source.SHOP) {
                if (r.coins >= tried.coins()) d.action(icon(tried), "Buy " + tried.name(), tried.coins() + " coins · yours for good", "kingdom wardrobe buy " + tried.id());
                else d.locked(icon(tried), "Buy " + tried.name(), tried.coins() + " coins · you have " + r.coins);
            } else {
                d.info(icon(tried), tried.name(), howFar(p, tried) + " to keep it");
            }
            d.action("minecraft:barrier", "Take it off", "Back to " + (worn == null ? "my armor" : worn.name()), "kingdom wardrobe wear " + (worn == null ? "none" : worn.id()));
        }

        d.section("Armor pieces");
        for (int i = 0; i < SLOT_IDS.length; i++) {
            boolean off = (hidden & (1 << i)) != 0;
            d.action(off ? "minecraft:glass" : "minecraft:armor_stand", SLOT_NAMES[i] + ": " + (off ? "hidden" : "showing"),
                    off ? "Click to show it" : "Click to hide it · it still protects you", "kingdom wardrobe toggle " + SLOT_IDS[i]);
        }
        if (hidden != ALL_HIDDEN) d.action("minecraft:glass", "Hide all four", "Hides every piece, armor or costume, and shows your skin", "kingdom wardrobe toggle all");
        if (hidden != 0) d.action("minecraft:armor_stand", "Show all four", "", "kingdom wardrobe toggle none");

        d.section("My costumes");
        if (worn != null) d.action("minecraft:barrier", "Wear my own armor", "Take " + worn.name() + " off", "kingdom wardrobe wear none");
        boolean any = false;
        for (Costume c : Costumes.named()) {
            if (!owns(p, c)) continue;
            any = true;
            row(d, c, worn);
        }
        if (!any) d.info("minecraft:paper", "No costumes yet", "Try one on under More costumes: looking is free");

        d.section("Armor looks I unlocked");
        for (Costume c : Costumes.looks()) if (owns(p, c)) row(d, c, worn);
        d.info("minecraft:paper", "More with every gear tier", "Each class's armor look unlocks with its tier, to wear over any armor");

        // what is still to get, grouped by the part of the game that gives it
        String[] groups = {"For coins", "From bosses", "From your journey", "From your clan kingdom"};
        boolean more = false;
        for (int g = 0; g < groups.length; g++) {
            boolean head = false;
            for (Costume c : Costumes.named()) {
                if (group(c) != g || owns(p, c)) continue;
                if (!head) d.section(groups[g]);
                head = true;
                more = true;
                d.action(icon(c), c.name(), howFar(p, c) + " · click to try it on", "kingdom wardrobe try " + c.id());
            }
        }
        if (!more) {
            d.section("More costumes");
            d.info("minecraft:paper", "You have every costume", "");
        }
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** Why the player has it, in the past: "Won from the Naga", "For 3 mounts". */
    private static String earnedLine(Costume c) {
        return switch (c.source()) {
            case SHOP -> "Bought";
            case BOSS -> how(c).replace("Beat the", "Won from the");
            case LEVEL -> "For reaching Lv " + c.level();
            case KILL -> how(c).replace("Slay ", "Taken from ").replace(", a rare boss", "");
            case TITLE -> {
                var t = Definitions.titles().title(c.target());
                yield "For the title " + (t == null ? c.target() : t.name());
            }
            case MINING -> how(c).replace("Reach mining", "For mining");
            case QUESTS -> "For " + c.level() + " quests and bounties";
            case COMPANIONS -> "For " + c.level() + " companions";
            case MOUNTS -> "For " + c.level() + " mounts";
            case CLAN -> "For your clan kingdom";
            case SIEGES -> "For " + c.level() + " sieges won";
            case GEAR -> cap(c.target()) + " armor, tier " + c.level();
        };
    }

    private static void row(ClientSync.Dialog d, Costume c, @Nullable Costume worn) {
        String what = earnedLine(c);
        if (worn != null && worn.id().equals(c.id())) d.info(icon(c), c.name(), what).tag("Wearing");
        else d.action(icon(c), c.name(), what + " · click to wear", "kingdom wardrobe wear " + c.id());
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    // ------------------------------------------------------------ commands

    private static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kingdom")
                .then(Commands.literal("wardrobe")
                        .executes(c -> reply(c, Wardrobe::open))
                        .then(Commands.literal("wear").then(costumeArg(true).executes(c -> act(c, p -> wear(p, StringArgumentType.getString(c, "costume"))))))
                        .then(Commands.literal("try").then(costumeArg(false).executes(c -> act(c, p -> tryOn(p, StringArgumentType.getString(c, "costume"))))))
                        .then(Commands.literal("buy").then(costumeArg(false).executes(c -> act(c, p -> buy(p, StringArgumentType.getString(c, "costume"))))))
                        .then(Commands.literal("toggle").then(Commands.argument("piece", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("head", "chest", "legs", "feet", "all", "none"), b))
                                .executes(c -> act(c, p -> toggle(p, StringArgumentType.getString(c, "piece")))))))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("wardrobe")
                                // for the play test's costume pictures and for handing a costume out: wears it whether owned or not
                                .then(Commands.literal("show").then(Commands.argument("player", EntityArgument.player()).then(costumeArg(true).executes(c -> {
                                    ServerPlayer who = EntityArgument.getPlayer(c, "player");
                                    Component msg = adminShow(who, StringArgumentType.getString(c, "costume"));
                                    c.getSource().sendSuccess(() -> msg, false);
                                    return 1;
                                }))))
                                .then(Commands.literal("give").then(Commands.argument("player", EntityArgument.player()).then(costumeArg(false).executes(c -> {
                                    ServerPlayer who = EntityArgument.getPlayer(c, "player");
                                    Component msg = adminGive(who, StringArgumentType.getString(c, "costume"));
                                    c.getSource().sendSuccess(() -> msg, false);
                                    return 1;
                                })))))));
    }

    /** Costume ids are greedy strings because gear looks have a colon in them ("look:silver_knight"). */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> costumeArg(boolean none) {
        return Commands.argument("costume", StringArgumentType.greedyString()).suggests((c, b) -> {
            List<String> ids = new ArrayList<>();
            if (none) ids.add("none");
            for (Costume x : Costumes.named()) ids.add(x.id());
            for (Costume x : Costumes.looks()) ids.add(x.id());
            return SharedSuggestionProvider.suggest(ids, b);
        });
    }

    /** Shows a costume on a player for ten minutes whether they own it or not ("none" ends it). */
    static Component adminShow(ServerPlayer who, String id) {
        if (id.equals("none")) {
            TRYING.remove(who.getUUID());
            return done(who, Chat.info(who.getGameProfile().getName() + " shows their own look again."));
        }
        Costume c = Costumes.get(id);
        if (c == null) return Chat.error("No costume called " + id + ".");
        TRYING.put(who.getUUID(), new Try(c.id(), who.server.getTickCount() + 20L * 600));
        return done(who, Chat.info(who.getGameProfile().getName() + " shows " + c.name() + " for ten minutes."));
    }

    /** Gives a shop costume for free. */
    static Component adminGive(ServerPlayer who, String id) {
        Costume c = Costumes.get(id);
        if (c == null) return Chat.error("No costume called " + id + ".");
        if (c.source() != Costumes.Source.SHOP) return Chat.error(c.name() + " is earned, not given: " + how(c) + ".");
        record(who).costumes.add(c.id());
        return done(who, Chat.info(who.getGameProfile().getName() + " now has " + c.name() + "."));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    /** A Wardrobe button: do it, say what happened, and open the page again so the next change is one click away. */
    private static int act(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        int out = reply(c, action);
        open(c.getSource().getPlayerOrException());
        return out;
    }

    // ------------------------------------------------------------ self test

    /**
     * Boot check with a fake player: nothing shows by default, shop costumes cost exactly their price once, boss and
     * level costumes can't be worn early and can after, a try-on never stays, gear looks follow the gear tier, hiding
     * works piece by piece, and what is sent to clients matches.
     */
    public static String selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = record(hero);
        var savedCostumes = new java.util.LinkedHashSet<>(r.costumes);
        var savedClears = new java.util.LinkedHashSet<>(r.bossClears);
        String savedCostume = r.costume;
        int savedHidden = r.hiddenArmor, savedLevel = r.level;
        long savedCoins = r.coins;
        try {
            Costume shop = null, boss = null, level = null;
            for (Costume c : Costumes.named()) {
                if (c.source() == Costumes.Source.SHOP && shop == null) shop = c;
                if (c.source() == Costumes.Source.BOSS && boss == null) boss = c;
                if (c.source() == Costumes.Source.LEVEL && level == null) level = c;
            }
            if (shop == null || boss == null || level == null) return "FAIL needs a shop, a boss and a level costume";
            r.costumes.clear();
            r.bossClears.clear();
            r.costume = "";
            r.hiddenArmor = 0;
            r.level = 1;
            r.coins = 0;
            TRYING.remove(hero.getUUID());
            if (shown(hero) != null || !lookText(hero).isEmpty()) bad.add("a new player shows a costume");

            // shop: price taken once, worn at once
            buy(hero, shop.id());
            if (owns(hero, shop) || shown(hero) != null) bad.add("bought " + shop.id() + " with no coins");
            r.coins = shop.coins() + 7;
            buy(hero, shop.id());
            if (!owns(hero, shop)) bad.add(shop.id() + " not owned after buying");
            if (r.coins != 7) bad.add(shop.id() + " cost " + (shop.coins() + 7 - r.coins) + ", not " + shop.coins());
            if (shown(hero) != shop) bad.add("a bought costume isn't put on");
            buy(hero, shop.id());
            if (r.coins != 7) bad.add("buying " + shop.id() + " twice cost coins twice");
            if (!(shop.id() + "|0").equals(lookText(hero))) bad.add("clients get '" + lookText(hero) + "' for a worn " + shop.id());

            // boss and level: not before, yes after
            wear(hero, boss.id());
            if (shown(hero) == boss) bad.add(boss.id() + " worn before beating " + boss.target());
            r.bossClears.add(boss.target());
            wear(hero, boss.id());
            if (shown(hero) != boss) bad.add(boss.id() + " can't be worn after beating " + boss.target());
            wear(hero, level.id());
            if (shown(hero) == level) bad.add(level.id() + " worn at Lv 1");
            r.level = level.level();
            check(hero);
            if (!r.costumes.contains(level.id()) || !r.costumes.contains(boss.id())) bad.add("earned costumes weren't announced");
            wear(hero, level.id());
            if (shown(hero) != level) bad.add(level.id() + " can't be worn at Lv " + level.level());

            // try-on: shows, then comes off by itself and is never owned
            Costume other = null;
            for (Costume c : Costumes.named()) if (c.source() == Costumes.Source.SHOP && !owns(hero, c)) other = c;
            if (other != null) {
                tryOn(hero, other.id());
                if (shown(hero) != other) bad.add("try-on doesn't show");
                if (owns(hero, other) || r.costume.equals(other.id())) bad.add("try-on gave the costume away");
                TRYING.put(hero.getUUID(), new Try(other.id(), hero.server.getTickCount()));
                check(hero);
                if (shown(hero) != level) bad.add("after a try-on the worn costume isn't back");
                wear(hero, other.id());
                if (shown(hero) == other) bad.add("an unowned costume can be worn");
            }

            // gear looks follow the gear tier
            int tier = GearTiers.allowed(hero);
            for (Costume c : Costumes.looks()) {
                if (owns(hero, c) != (tier >= c.level())) bad.add(c.id() + " (tier " + c.level() + ") owned wrongly at gear tier " + tier);
            }

            // hiding, piece by piece
            wear(hero, "none");
            if (shown(hero) != null || !lookText(hero).isEmpty()) bad.add("'wear none' still shows a costume");
            toggle(hero, "head");
            toggle(hero, "feet");
            if (hidden(hero) != 0b1001) bad.add("hiding head and feet gave bits " + hidden(hero));
            if (!"|9".equals(lookText(hero))) bad.add("clients get '" + lookText(hero) + "' for hidden head and feet");
            toggle(hero, "head");
            if (hidden(hero) != 0b1000) bad.add("showing the head again gave bits " + hidden(hero));
            toggle(hero, "all");
            if (hidden(hero) != ALL_HIDDEN) bad.add("'hide all' left pieces showing");
            toggle(hero, "none");
            if (hidden(hero) != 0) bad.add("'show all' left pieces hidden");
        } finally {
            TRYING.remove(hero.getUUID());
            r.costumes.clear();
            r.costumes.addAll(savedCostumes);
            r.bossClears.clear();
            r.bossClears.addAll(savedClears);
            r.costume = savedCostume;
            r.hiddenArmor = savedHidden;
            r.level = savedLevel;
            r.coins = savedCoins;
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
