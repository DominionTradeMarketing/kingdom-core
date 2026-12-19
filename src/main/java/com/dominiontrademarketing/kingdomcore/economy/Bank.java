package com.dominiontrademarketing.kingdomcore.economy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.npc.TownNpcs;
import com.dominiontrademarketing.kingdomcore.rules.BankSettings;
import com.dominiontrademarketing.kingdomcore.rules.Wallet;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The town bank. Coins a player carries (the HUD purse) can be lost on death: a small share, capped, never below the
 * safe level and never in a dungeon. Coins in the bank are always safe and earn a little interest once a day (the
 * daily reset of contracts.json; missed days catch up when the player next logs in, up to a limit). Deposit and
 * withdraw at the Banker in the market house. Every price in the game is paid from carried coins first and then the bank
 * (Coins.spend), so banked coins are the everyday money. Walking into the town or your own kingdom banks carried coins
 * above your pocket money (picked at the Banker). Cash (carried coins) is for cash-only deals: /pay from anywhere,
 * Grimtooth's toll, and it's what thieves steal and deaths drop. Coins go to other players with /pay or from the Banker's
 * menu (from the bank), and to the clan bank from the Banker's menu. Numbers: kingdom_settings/bank.json.
 */
public final class Bank {
    private Bank() {}

    private static final NpcManager.Role ROLE = NpcManager.Role.BANKER;
    /** The clock, so the boot check can move to another day. */
    static LongSupplier clock = System::currentTimeMillis;
    private static int tick;

    static BankSettings settings() {
        return Definitions.bank();
    }

    static long today() {
        return Definitions.contracts().day(clock.getAsLong());
    }

    static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    public static long balance(MinecraftServer server, UUID player) {
        return KingdomData.get(server).player(player).bank;
    }

    public static void register(IEventBus bus) {
        bus.addListener(EventPriority.LOWEST, Bank::onDeath);
        bus.addListener(Bank::onLogin);
        bus.addListener(Bank::onTick);
        bus.addListener(Bank::onCommands);
    }

    // ------------------------------------------------------------ dying

    /** Runs last, so a death that Second Wind (or anything else) stopped costs nothing. */
    private static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer) return;
        loseOnDeath(p);
    }

    /** Takes the death share of the coins the player carries. Returns how many were lost. */
    static long loseOnDeath(ServerPlayer p) {
        if (p.serverLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return 0;
        // boss fights and dungeon raids are hard enough: no coin loss in there
        if (p.level().dimension() == com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager.DUNGEON_DIMENSION) return 0;
        PlayerRecord r = record(p);
        long loss = Math.round(settings().deathLoss(r.coins, r.level)
                * com.dominiontrademarketing.kingdomcore.accessory.Accessories.charmValue(p, "misers_charm", "miser_loss", 1.0));
        if (loss <= 0) return 0;
        r.coins -= loss;
        KingdomData.get(p.server).setDirty();
        KingdomCore.LOGGER.info("{} died carrying coins and lost {}", p.getGameProfile().getName(), loss);
        p.sendSystemMessage(Component.literal("You dropped " + loss + " coins when you fell. ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("Coins in the bank are always safe: ").withStyle(ChatFormatting.GRAY))
                .append(Chat.button("Go to the Banker", "/bank", "Takes you to the Banker in the market house", ChatFormatting.YELLOW)));
        ClientSync.sync(p, false);
        return loss;
    }

    // ------------------------------------------------------------ interest

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer)) payInterest(p);
    }

    /**
     * Every few seconds banks carried coins above the pocket money of players in the town or their own kingdom; once a
     * minute pays the new day's interest to players who are online when the day turns.
     */
    private static void onTick(ServerTickEvent.Post event) {
        ++tick;
        if (tick % 100 == 0) {
            for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
                if (!(p instanceof FakePlayer) && p.isAlive() && safeHome(p)) autoBank(p);
            }
        }
        if (tick % 1200 != 0) return;
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) payInterest(p);
    }

    /** True in the town (and spawn) or inside the walls of the player's own kingdom: where coins get banked by themselves. */
    static boolean safeHome(ServerPlayer p) {
        var o = com.dominiontrademarketing.kingdomcore.land.Land.ownerAt(p.server, p.level().dimension(), p.blockPosition());
        if (o == null) return false;
        if (o.clan() != null) return o.clan().members.contains(p.getUUID());
        return o.label().equals("the town") || o.label().equals("the spawn");
    }

    /** Banks carried coins above the player's pocket money. Returns how many were banked. */
    static long autoBank(ServerPlayer p) {
        PlayerRecord r = record(p);
        long n = BankSettings.autoDeposit(r.coins, settings().pocket(r.pocket));
        if (n <= 0) return 0;
        open(r, p);
        r.coins -= n;
        r.bank = Wallet.add(r.bank, n);
        KingdomData.get(p.server).setDirty();
        com.dominiontrademarketing.kingdomcore.network.Toasts.reward(p, "Banked " + coins(n), "safe in the bank, still spendable");
        p.level().playSound(null, p.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.5f, 1.6f);
        ClientSync.sync(p, false);
        return n;
    }

    private static String pocketName(long pocket) {
        return pocket == BankSettings.KEEP_ALL ? "keep everything" : pocket == 0 ? "no cash" : coins(pocket);
    }

    /** Pays the interest due since it was last paid. Returns the coins paid. */
    static long payInterest(ServerPlayer p) {
        PlayerRecord r = record(p);
        if (r.bankDay < 0) return 0;
        long today = today();
        if (r.bankDay >= today) return 0;
        long paid = settings().interestSince(r.bank, r.bankDay, today);
        r.bankDay = today;
        KingdomData.get(p.server).setDirty();
        if (paid > 0) {
            r.bank = Wallet.add(r.bank, paid);
            p.sendSystemMessage(Component.literal("The bank paid you " + paid + " coins interest. Bank: " + r.bank + " coins.")
                    .withStyle(ChatFormatting.YELLOW));
            ClientSync.sync(p, false);
        }
        return paid;
    }

    /** Starts the interest clock on a first visit, and pays anything due before the balance changes. */
    private static void open(PlayerRecord r, ServerPlayer p) {
        if (r.bankDay < 0) {
            r.bankDay = today();
            KingdomData.get(p.server).setDirty();
        } else {
            payInterest(p);
        }
    }

    // ------------------------------------------------------------ Banker

    private static Component tooFar() {
        return Component.literal("Talk to the " + ROLE.title() + " in the market house. ").withStyle(ChatFormatting.RED)
                .append(Chat.button("Go there", "/bank", "Takes you to the Banker", ChatFormatting.YELLOW));
    }

    private static String coins(long n) {
        return String.format(java.util.Locale.ROOT, "%,d", n) + " coin" + (n == 1 ? "" : "s");
    }

    /** The Banker's menu. */
    public static Component menu(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        PlayerRecord r = record(p);
        open(r, p);
        BankSettings s = settings();
        ClientSync.Dialog d = new ClientSync.Dialog(ROLE.title(), "minecraft:gold_ingot");
        d.subtitle("Keep your coins safe");
        String hello = TownNpcs.greeting(ROLE, p);
        if (!hello.isEmpty()) d.greet(hello);
        d.chip("Carrying " + coins(r.coins), r.coins > 0 ? "warn" : "info");
        d.chip("Bank " + coins(r.bank), "good");
        long next = s.dailyInterest(r.bank);
        if (next > 0) d.chip("+" + next + " interest tomorrow", "good");
        long pocket = s.pocket(r.pocket);

        if (r.coins > 0) {
            d.section("Deposit");
            d.action("minecraft:chest", "Deposit everything (" + coins(r.coins) + ")", "Safe from death, earns interest",
                    "kingdom banker deposit all");
            for (long a : s.quickAmounts()) {
                if (a < r.coins) d.action("minecraft:gold_nugget", "Deposit " + coins(a), "Keep the rest with you", "kingdom banker deposit " + a);
            }
        }
        if (r.bank > 0) {
            d.section("Withdraw");
            for (long a : s.quickAmounts()) {
                if (a < r.bank) d.action("minecraft:gold_nugget", "Withdraw " + coins(a), "Carried coins can be lost on death", "kingdom banker withdraw " + a);
            }
            d.action("minecraft:raw_gold", "Withdraw everything (" + coins(r.bank) + ")", "Carried coins can be lost on death",
                    "kingdom banker withdraw all");
        }
        if (r.coins > 0 || r.bank > 0) {
            d.section("Send coins");
            Clan clan = KingdomData.get(p.server).clanOf(p.getUUID());
            if (clan != null) d.action("minecraft:white_banner", "Send to the clan bank", clan.name + " · pays for buildings, NPCs and themes",
                    "kingdom banker clan");
            else d.locked("minecraft:white_banner", "Send to the clan bank", "Join or found a clan first");
            d.action("minecraft:player_head", "Send to a player", "Any player online, no fee", "kingdom banker send");
        } else {
            d.line("You have no coins yet. Bounties, contracts and monsters pay coins; bring them here to keep them safe.");
        }
        d.section("Pocket money: " + pocketName(pocket));
        d.info("minecraft:chest", "Auto-banking", "In town or your own kingdom, carried coins above your pocket money go into the bank by themselves.");
        for (long c : s.pocketChoices()) {
            if (c != pocket) d.action("minecraft:bundle", "Carry " + pocketName(c), c == 0 ? "Bank every coin" : "Cash for tolls and /pay", "kingdom banker pocket " + c);
        }
        if (pocket != BankSettings.KEEP_ALL) d.action("minecraft:barrier", "Keep everything I carry", "Turns auto-banking off", "kingdom banker pocket all");
        com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.charmRow(p, ROLE, d);
        d.after("## How the bank works");
        d.after("Your bank pays for everything: shops, the Blacksmith, Wardrobe, mounts, travel and your kingdom take carried coins first, "
                + "then the rest from the bank. You never need to withdraw to buy things.");
        d.after("Cash (carried coins) is for cash-only deals: /pay a friend from anywhere and Grimtooth's bridge toll. Thieves can only steal "
                + "cash, and deaths only drop cash.");
        d.after("When you die you drop " + pct(s.deathLossPercent()) + " of the coins you carry (at most " + s.deathLossMax()
                + ")" + (s.safeBelowLevel() > 1 ? ", from level " + s.safeBelowLevel() : "") + ". Banked coins are always safe.");
        d.after("Banked coins earn " + pct(s.interestPercent()) + " a day (at most " + s.interestMax() + " a day), even while you're away (up to "
                + s.catchUpDays() + " days).");
        d.after("/bank brings you here. /pay <player> <amount> sends cash from anywhere.");
        d.close("Goodbye");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    private static String pct(double v) {
        return (v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v)) + "%";
    }

    /** Amount buttons for sending to the clan bank or a player, from the bank and from what the player carries. */
    private static void amounts(ClientSync.Dialog d, PlayerRecord r, String command) {
        BankSettings s = settings();
        boolean any = false;
        for (String from : new String[] {"bank", "carried"}) {
            long have = from.equals("bank") ? r.bank : r.coins;
            if (have <= 0) continue;
            any = true;
            d.section(from.equals("bank") ? "From your bank (" + coins(have) + ")" : "From what you carry (" + coins(have) + ")");
            for (long a : s.quickAmounts()) {
                if (a < have) d.action("minecraft:gold_nugget", "Send " + coins(a), "", command + " " + from + " " + a);
            }
            d.action("minecraft:gold_ingot", "Send all " + coins(have), "", command + " " + from + " " + have);
        }
        if (!any) d.line("You have no coins to send.");
        d.action("minecraft:arrow", "Back", "", "kingdom banker");
        d.close("Goodbye");
    }

    /** The clan bank page. */
    public static Component clanMenu(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        Clan clan = KingdomData.get(p.server).clanOf(p.getUUID());
        if (clan == null) return Chat.error("You're not in a clan.");
        ClientSync.Dialog d = new ClientSync.Dialog(ROLE.title(), "minecraft:white_banner");
        d.subtitle("Send to the " + clan.name + " clan bank");
        d.chip("Clan bank " + coins(clan.bank), "good");
        d.greet("Clan coins pay for buildings, hired NPCs, their wages and new themes. Coins sent to the clan can't be taken back out.");
        amounts(d, record(p), "kingdom banker clan");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** Pick a player to send coins to. */
    public static Component sendMenu(ServerPlayer p) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        ClientSync.Dialog d = new ClientSync.Dialog(ROLE.title(), "minecraft:player_head");
        d.subtitle("Send coins to a player");
        int n = 0;
        for (ServerPlayer o : p.server.getPlayerList().getPlayers()) {
            if (o == p || o instanceof FakePlayer) continue;
            String name = o.getGameProfile().getName();
            d.action("minecraft:player_head", name, "Choose how much", "kingdom banker send " + name);
            n++;
        }
        if (n == 0) d.line("Nobody else is online right now.");
        d.action("minecraft:arrow", "Back", "", "kingdom banker");
        d.close("Goodbye");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** How much to send to one player. */
    public static Component sendAmounts(ServerPlayer p, ServerPlayer to) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        if (to == p) return Chat.error("You can't send coins to yourself.");
        ClientSync.Dialog d = new ClientSync.Dialog(ROLE.title(), "minecraft:player_head");
        d.subtitle("Send coins to " + to.getGameProfile().getName());
        d.greet("They get the coins in their purse right away.");
        amounts(d, record(p), "kingdom banker send " + to.getGameProfile().getName());
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    // ------------------------------------------------------------ actions

    /** Moves carried coins into the bank ({@code amount} -1 = all). */
    public static Component deposit(ServerPlayer p, long amount) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        PlayerRecord r = record(p);
        open(r, p);
        long n = amount < 0 ? r.coins : amount;
        if (n <= 0) return Chat.info("You aren't carrying any coins.");
        if (n > r.coins) return Chat.error("You only carry " + coins(r.coins) + ".");
        r.coins -= n;
        r.bank = Wallet.add(r.bank, n);
        done(p, "Deposited " + coins(n) + ". Bank: " + coins(r.bank) + ".");
        return Component.empty();
    }

    /** Moves banked coins into the purse ({@code amount} -1 = all). */
    public static Component withdraw(ServerPlayer p, long amount) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        PlayerRecord r = record(p);
        open(r, p);
        long n = amount < 0 ? r.bank : amount;
        if (n <= 0) return Chat.info("Your bank is empty.");
        if (n > r.bank) return Chat.error("Your bank only has " + coins(r.bank) + ".");
        r.bank -= n;
        r.coins = Wallet.add(r.coins, n);
        done(p, "Withdrew " + coins(n) + ". You carry " + coins(r.coins) + ".");
        return Component.empty();
    }

    /** Sets the pocket money ({@code amount} {@link BankSettings#KEEP_ALL} = keep everything). */
    public static Component setPocket(ServerPlayer p, long amount) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        PlayerRecord r = record(p);
        r.pocket = Math.max(0, amount);
        done(p, "Pocket money: " + pocketName(r.pocket) + ".");
        return Component.empty();
    }

    /** Takes {@code n} coins from the bank or the purse. False if there aren't enough. */
    private static boolean take(PlayerRecord r, String from, long n) {
        if (n <= 0) return false;
        if (from.equals("bank")) {
            if (r.bank < n) return false;
            r.bank -= n;
        } else {
            if (r.coins < n) return false;
            r.coins -= n;
        }
        return true;
    }

    /** Sends coins to the player's clan bank, from their bank or what they carry. */
    public static Component toClan(ServerPlayer p, String from, long n) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        KingdomData data = KingdomData.get(p.server);
        Clan clan = data.clanOf(p.getUUID());
        if (clan == null) return Chat.error("You're not in a clan.");
        PlayerRecord r = record(p);
        open(r, p);
        if (!take(r, from, n)) return Chat.error("You don't have " + coins(n) + (from.equals("bank") ? " in the bank." : " with you."));
        clan.bank = Wallet.add(clan.bank, n);
        String who = p.getGameProfile().getName();
        for (UUID m : clan.members) {
            ServerPlayer o = p.server.getPlayerList().getPlayer(m);
            if (o != null && o != p) o.sendSystemMessage(Chat.info(who + " put " + coins(n) + " in the clan bank. Clan bank: " + coins(clan.bank) + "."));
        }
        done(p, "Sent " + coins(n) + " to the clan bank. Clan bank: " + coins(clan.bank) + ".");
        return Component.empty();
    }

    /** Sends coins from the bank or the purse to another player's purse (at the Banker). */
    public static Component toPlayer(ServerPlayer p, ServerPlayer to, String from, long n) {
        if (!NpcManager.isNear(p, ROLE)) return tooFar();
        PlayerRecord r = record(p);
        open(r, p);
        Component err = transfer(p, to, r, from, n);
        if (err != null) return err;
        done(p, "Sent " + coins(n) + " to " + to.getGameProfile().getName() + ".");
        return Component.empty();
    }

    /** /pay: carried coins to another player, from anywhere. */
    public static Component pay(ServerPlayer p, ServerPlayer to, long n) {
        Component err = transfer(p, to, record(p), "carried", n);
        if (err != null) return err;
        ClientSync.sync(p, false);
        return Component.literal("Sent " + coins(n) + " to " + to.getGameProfile().getName() + ". You carry " + coins(record(p).coins) + ".")
                .withStyle(ChatFormatting.GREEN);
    }

    /** Moves coins between players. Null when done, else what went wrong. */
    private static Component transfer(ServerPlayer p, ServerPlayer to, PlayerRecord r, String from, long n) {
        if (to == p || to.getUUID().equals(p.getUUID())) return Chat.error("You can't send coins to yourself.");
        if (to instanceof FakePlayer && !(p instanceof FakePlayer)) return Chat.error("That isn't a player.");
        if (n <= 0) return Chat.error("Send at least 1 coin.");
        if (!take(r, from, n)) return Chat.error("You don't have " + coins(n) + (from.equals("bank") ? " in the bank." : " with you."));
        PlayerRecord t = record(to);
        t.coins = Wallet.add(t.coins, n);
        KingdomData.get(p.server).setDirty();
        KingdomCore.LOGGER.info("{} sent {} coins to {}", p.getGameProfile().getName(), n, to.getGameProfile().getName());
        to.sendSystemMessage(Component.literal(p.getGameProfile().getName() + " sent you " + coins(n) + ". You carry " + coins(t.coins) + ".")
                .withStyle(ChatFormatting.YELLOW));
        to.level().playSound(null, to.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.2f);
        ClientSync.sync(to, false);
        return null;
    }

    /** Saves, plays the coin sound, says what happened and shows the menu again. */
    private static void done(ServerPlayer p, String text) {
        KingdomData.get(p.server).setDirty();
        p.level().playSound(null, p.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.8f, 1.6f);
        p.level().playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.0f);
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GREEN));
        ClientSync.sync(p, false);
        menu(p);
    }

    // ------------------------------------------------------------ commands

    private static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("pay")
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(c -> reply(c, p -> pay(p, EntityArgument.getPlayer(c, "player"), LongArgumentType.getLong(c, "amount")))))));
        d.register(Commands.literal("kingdom").then(Commands.literal("banker")
                .executes(c -> reply(c, Bank::menu))
                .then(Commands.literal("deposit")
                        .then(Commands.literal("all").executes(c -> reply(c, p -> deposit(p, -1))))
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(c -> reply(c, p -> deposit(p, LongArgumentType.getLong(c, "amount"))))))
                .then(Commands.literal("withdraw")
                        .then(Commands.literal("all").executes(c -> reply(c, p -> withdraw(p, -1))))
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(c -> reply(c, p -> withdraw(p, LongArgumentType.getLong(c, "amount"))))))
                .then(Commands.literal("pocket")
                        .then(Commands.literal("all").executes(c -> reply(c, p -> setPocket(p, BankSettings.KEEP_ALL))))
                        .then(Commands.argument("amount", LongArgumentType.longArg(0))
                                .executes(c -> reply(c, p -> setPocket(p, LongArgumentType.getLong(c, "amount"))))))
                .then(Commands.literal("clan")
                        .executes(c -> reply(c, Bank::clanMenu))
                        .then(Commands.argument("from", StringArgumentType.word()).suggests((c, b) -> b.suggest("bank").suggest("carried").buildFuture())
                                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                        .executes(c -> reply(c, p -> fromArg(c) == null ? badFrom()
                                                : toClan(p, fromArg(c), LongArgumentType.getLong(c, "amount")))))))
                .then(Commands.literal("send")
                        .executes(c -> reply(c, Bank::sendMenu))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(c -> reply(c, p -> sendAmounts(p, EntityArgument.getPlayer(c, "player"))))
                                .then(Commands.argument("from", StringArgumentType.word()).suggests((c, b) -> b.suggest("bank").suggest("carried").buildFuture())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                                .executes(c -> reply(c, p -> fromArg(c) == null ? badFrom()
                                                        : toPlayer(p, EntityArgument.getPlayer(c, "player"), fromArg(c), LongArgumentType.getLong(c, "amount"))))))))));
    }

    private static String fromArg(CommandContext<CommandSourceStack> c) {
        String f = StringArgumentType.getString(c, "from");
        return f.equals("bank") || f.equals("carried") ? f : null;
    }

    private static Component badFrom() {
        return Chat.error("Send from \"bank\" or \"carried\".");
    }

    @FunctionalInterface
    private interface Action {
        Component apply(ServerPlayer p) throws CommandSyntaxException;
    }

    private static int reply(CommandContext<CommandSourceStack> c, Action action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    // ------------------------------------------------------------ self test

    /** {@code hero} must stand next to a Banker; {@code friend} is another (fake) player. Returns problems, empty when fine. */
    public static List<String> selfTest(ServerPlayer hero, ServerPlayer friend) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(hero.server);
        PlayerRecord r = record(hero);
        PlayerRecord f = record(friend);
        LongSupplier was = clock;
        long coins0 = r.coins, bank0 = r.bank, day0 = r.bankDay, fCoins0 = f.coins;
        long pocket0 = r.pocket;
        int level0 = r.level;
        BankSettings s = settings();
        try {
            clock = () -> 1_765_000_000_000L;
            long today = today();
            r.coins = 1000;
            r.bank = 0;
            r.bankDay = -1;
            // deposit and withdraw
            deposit(hero, 300);
            if (r.coins != 700 || r.bank != 300) bad.add("deposit 300: carry " + r.coins + ", bank " + r.bank);
            if (r.bankDay != today) bad.add("first visit didn't start the interest clock");
            deposit(hero, 5000);
            if (r.coins != 700 || r.bank != 300) bad.add("deposited more than carried");
            deposit(hero, -1);
            if (r.coins != 0 || r.bank != 1000) bad.add("deposit all: carry " + r.coins + ", bank " + r.bank);
            withdraw(hero, 100);
            if (r.coins != 100 || r.bank != 900) bad.add("withdraw 100: carry " + r.coins + ", bank " + r.bank);
            withdraw(hero, 901);
            if (r.coins != 100 || r.bank != 900) bad.add("withdrew more than banked");
            withdraw(hero, -1);
            if (r.coins != 1000 || r.bank != 0) bad.add("withdraw all: carry " + r.coins + ", bank " + r.bank);

            // death: a small share of carried coins, never banked ones, nothing for new players
            r.bank = 400;
            r.coins = 500;
            r.level = Math.max(s.safeBelowLevel(), 1) + 5;
            long lost = loseOnDeath(hero);
            if (lost != s.deathLoss(500, r.level) || r.coins != 500 - lost || r.bank != 400) bad.add("death lost " + lost + ", carry " + r.coins + ", bank " + r.bank);
            if (s.deathLossPercent() > 0 && lost <= 0) bad.add("death lost nothing");
            if (s.safeBelowLevel() > 1) {
                r.level = s.safeBelowLevel() - 1;
                r.coins = 500;
                if (loseOnDeath(hero) != 0 || r.coins != 500) bad.add("a new player lost coins on death");
            }
            r.level = level0;

            // interest: two missed days, paid once
            r.bank = 1000;
            r.bankDay = today - 2;
            long expect = s.interestSince(1000, today - 2, today);
            long paid = payInterest(hero);
            if (paid != expect || r.bank != 1000 + expect || r.bankDay != today) bad.add("interest paid " + paid + " (bank " + r.bank + "), expected " + expect);
            if (payInterest(hero) != 0) bad.add("interest paid twice in a day");

            // sending to a player: /pay from the purse, the Banker from the bank
            r.coins = 200;
            long fc = f.coins;
            pay(hero, friend, 50);
            if (r.coins != 150 || f.coins != fc + 50) bad.add("/pay 50: carry " + r.coins + ", friend got " + (f.coins - fc));
            pay(hero, friend, 151);
            pay(hero, hero, 10);
            if (r.coins != 150 || f.coins != fc + 50) bad.add("/pay sent more than carried, or to themselves");
            long bk = r.bank;
            toPlayer(hero, friend, "bank", 100);
            if (r.bank != bk - 100 || f.coins != fc + 150) bad.add("bank send 100: bank " + r.bank + ", friend got " + (f.coins - fc));

            // the clan bank
            if (data.clanOf(hero.getUUID()) == null) {
                Clan clan = new Clan("smokebank", "SmokeBank", hero.getUUID());
                clan.members.add(hero.getUUID());
                data.clans().put(clan.id, clan);
                try {
                    long cb = clan.bank;
                    r.coins = 80;
                    r.bank = 500;
                    toClan(hero, "bank", 200);
                    toClan(hero, "carried", 30);
                    toClan(hero, "carried", 999);
                    if (clan.bank != cb + 230 || r.bank != 300 || r.coins != 50) bad.add("clan bank got " + (clan.bank - cb) + ", bank " + r.bank + ", carry " + r.coins);
                    clanMenu(hero);
                } finally {
                    data.clans().remove(clan.id);
                }
            }
            // pocket money: auto-banking keeps the pick, banks the rest
            r.coins = 340;
            r.bank = 0;
            r.pocket = -1;
            long keep = s.pocket(-1);
            long banked = autoBank(hero);
            if (banked != Math.max(0, 340 - keep) || r.coins != Math.min(340, keep) || r.bank != banked) bad.add("auto-bank: banked " + banked + ", carry " + r.coins);
            setPocket(hero, 0);
            if (r.pocket != 0) bad.add("pocket money not saved");
            autoBank(hero);
            if (r.coins != 0 || r.bank != 340) bad.add("pocket 0 left " + r.coins + " carried");
            setPocket(hero, BankSettings.KEEP_ALL);
            r.coins = 999;
            if (autoBank(hero) != 0 || r.coins != 999) bad.add("keep everything still banked coins");
            r.pocket = -1;
            menu(hero);
            sendMenu(hero);
            sendAmounts(hero, friend);
        } finally {
            clock = was;
            r.coins = coins0;
            r.bank = bank0;
            r.bankDay = day0;
            r.pocket = pocket0;
            r.level = level0;
            f.coins = fCoins0;
            data.setDirty();
        }
        return bad;
    }
}
