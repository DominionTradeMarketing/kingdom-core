package com.dominiontrademarketing.kingdomcore.relic;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.discord.DiscordBridge;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Relic;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Legendary relics (owner's card 2026-12-18): seven relics from real myths, one of each in the world, one per player.
 * <ul>
 * <li>A relic rests on a pedestal at its site until a worthy player passes its trial ({@link RelicSites}).</li>
 * <li>Clue pages from Wild Caches lead there: the legend, the region, the exact place.</li>
 * <li>Its holder is whoever {@link RelicState} says. The item can't be dropped, stored or handed over: a copy that
 * leaves the holder's bag stops being the relic and the holder gets it back.</li>
 * <li>It goes home when the holder gives it back or has not played for {@code away_days}.</li>
 * </ul>
 * Like Ashes of Creation's server-unique relics, found by a hunt and not by a drop chance. Powers are sideways
 * ({@link RelicPowers}): a new trick each, never bigger numbers than the gear ladder. Numbers in
 * kingdom_settings/relics.json (Draft).
 */
public final class Relics {
    private Relics() {}

    static final String SERIAL_TAG = "kc_relic_serial";
    private static RelicSettings settings;
    /** Coins owed from the Golden Fleece that don't make a whole coin yet, by player. */
    private static final Map<UUID, Double> COIN_CARRY = new HashMap<>();
    /** For tests: the clock. */
    static long clockOffset = 0;

    /** Relic rules (read from the mod jar, so tooltips on the client see the same text). */
    public static RelicSettings settings() {
        if (settings == null) {
            String path = "/data/" + KingdomCore.MODID + "/kingdom_settings/relics.json";
            try (InputStream in = Relics.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("Missing " + path);
                settings = RelicSettings.fromJson(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException e) {
                throw new IllegalStateException("Can't read " + path, e);
            }
        }
        return settings;
    }

    public static void register(IEventBus modBus) {
        RelicItems.register(modBus);
        NeoForge.EVENT_BUS.addListener(Relics::onCommands);
        NeoForge.EVENT_BUS.addListener(Relics::onTick);
        NeoForge.EVENT_BUS.addListener(Relics::onToss);
        NeoForge.EVENT_BUS.addListener(Relics::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(RelicPowers::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(RelicSites::onEntityJoin);
    }

    /** For tests: fake players, which the server's player list doesn't know. */
    static final java.util.List<ServerPlayer> TEST_PLAYERS = new java.util.ArrayList<>();

    /** The online player with this id, or null. */
    @Nullable
    static ServerPlayer online(MinecraftServer server, @Nullable UUID id) {
        if (id == null) return null;
        for (ServerPlayer p : TEST_PLAYERS) if (p.getUUID().equals(id)) return p;
        return server.getPlayerList().getPlayer(id);
    }

    static long now() {
        return System.currentTimeMillis() + clockOffset;
    }

    static RelicState state(MinecraftServer server) {
        return RelicState.get(server);
    }

    // ------------------------------------------------------------ who holds what

    /** The relic this player holds ("excalibur"), or null. */
    @Nullable
    public static String held(ServerPlayer p) {
        return state(p.server).heldBy(p.getUUID());
    }

    /** The name of the relic this player holds ("Excalibur"), or null. For the Profile page. */
    @Nullable
    public static String heldName(ServerPlayer p) {
        String id = held(p);
        Relic r = id == null ? null : settings().relic(id);
        return r == null ? null : r.name();
    }

    static int serial(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd == null ? -1 : cd.copyTag().getInt(SERIAL_TAG);
    }

    /** True if {@code stack} is the real relic and {@code p} its holder. */
    public static boolean isReal(ServerPlayer p, ItemStack stack) {
        String id = RelicItems.relicOf(stack);
        if (id == null) return false;
        RelicState.Entry e = state(p.server).entry(id);
        return p.getUUID().equals(e.holder) && serial(stack) == e.serial;
    }

    /** True if this player holds {@code relicId} and has it on them. */
    public static boolean carries(ServerPlayer p, String relicId) {
        RelicState.Entry e = state(p.server).relics.get(relicId);
        if (e == null || !p.getUUID().equals(e.holder)) return false;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (relicId.equals(RelicItems.relicOf(s)) && serial(s) == e.serial) return true;
        }
        return false;
    }

    static ItemStack make(String relicId, int serial) {
        ItemStack s = new ItemStack(RelicItems.item(relicId));
        CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putInt(SERIAL_TAG, serial));
        return s;
    }

    /** Puts the relic in the player's bag. A full bag gives up one slot (its item drops at their feet). */
    private static void hand(ServerPlayer p, String relicId, RelicState.Entry e) {
        e.serial++;
        ItemStack fresh = make(relicId, e.serial);
        Inventory inv = p.getInventory();
        if (inv.add(fresh)) return;
        int slot = 9; // first slot above the hotbar
        ItemStack old = inv.getItem(slot);
        inv.setItem(slot, make(relicId, e.serial));
        if (!old.isEmpty()) p.drop(old, false);
    }

    /**
     * Gives {@code relicId} to {@code p}: it must be resting and they must hold no other relic. Returns null when
     * done, otherwise why not.
     */
    @Nullable
    public static String claim(ServerPlayer p, String relicId) {
        Relic r = settings().relic(relicId);
        if (r == null) return "No such relic";
        RelicState st = state(p.server);
        RelicState.Entry e = st.entry(relicId);
        if (!e.home()) return e.holderName + " holds " + r.name();
        String other = st.heldBy(p.getUUID());
        if (other != null) return "You already carry " + name(other) + ". A traveler may hold one relic";
        e.holder = p.getUUID();
        e.holderName = p.getGameProfile().getName();
        e.heldSince = e.lastSeen = now();
        e.readyAt = 0;
        e.claims++;
        hand(p, relicId, e);
        st.setDirty();
        RelicSites.refreshDisplay(p.server, relicId);
        String who = e.holderName;
        broadcast(p.server, Component.literal("✦ " + who + " has claimed " + r.name() + ", a legendary relic! ")
                .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
                .append(Chat.button("[Relics]", "/kingdom relics", "See who holds what", ChatFormatting.AQUA)));
        for (ServerPlayer all : p.server.getPlayerList().getPlayers()) {
            all.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.7f, 1f);
        }
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(r.name()).withStyle(ChatFormatting.GOLD)));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("is yours. Only one exists.").withStyle(ChatFormatting.LIGHT_PURPLE)));
        p.sendSystemMessage(Component.literal(r.power()).withStyle(ChatFormatting.GOLD));
        DiscordBridge.announce(":sparkles: **" + who + "** has claimed **" + r.name() + "**, a legendary relic. Only one exists.");
        KingdomCore.LOGGER.info("RELIC claimed: {} by {}", relicId, who);
        ClientSync.sync(p, true);
        return null;
    }

    /** Sends a relic back to its resting place (the holder gave it back, stayed away, or an admin said so). */
    public static boolean sendHome(MinecraftServer server, String relicId, String why) {
        Relic r = settings().relic(relicId);
        RelicState st = state(server);
        RelicState.Entry e = st.relics.get(relicId);
        if (r == null || e == null || e.home()) return false;
        ServerPlayer holder = online(server, e.holder);
        String who = e.holderName;
        e.holder = null;
        e.holderName = "";
        e.serial++;
        e.readyAt = 0;
        st.setDirty();
        if (holder != null) {
            enforce(holder, true);
            RelicPowers.clear(holder);
            ClientSync.sync(holder, true);
        }
        RelicSites.refreshDisplay(server, relicId);
        broadcast(server, Component.literal("✦ " + r.name() + " has returned to " + r.site() + " (" + why + "). ")
                .withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Chat.button("[Relics]", "/kingdom relics", "See who holds what", ChatFormatting.AQUA)));
        DiscordBridge.announce(":dove: **" + r.name() + "** has returned to " + r.site() + " (" + why + "). It waits for a worthy hand.");
        KingdomCore.LOGGER.info("RELIC home: {} from {} ({})", relicId, who, why);
        return true;
    }

    static String name(String relicId) {
        Relic r = settings().relic(relicId);
        return r == null ? relicId : r.name();
    }

    static void broadcast(MinecraftServer server, Component msg) {
        server.getPlayerList().broadcastSystemMessage(msg, false);
    }

    // ------------------------------------------------------------ the item stays with its holder

    /**
     * Once a second: a relic item that isn't the real one with its holder is removed, and a holder whose relic is
     * missing from their bag (stored, lost, died) gets it back. So there is always exactly one.
     */
    static void enforce(ServerPlayer p) {
        enforce(p, false);
    }

    private static void enforce(ServerPlayer p, boolean quiet) {
        RelicState st = state(p.server);
        UUID id = p.getUUID();
        String held = st.heldBy(id);
        boolean found = false;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            String relic = RelicItems.relicOf(s);
            if (relic == null) continue;
            if (!found && relic.equals(held) && serial(s) == st.entry(relic).serial) {
                found = true;
                continue;
            }
            inv.setItem(i, ItemStack.EMPTY);
            if (!quiet) echo(p, relic);
        }
        ItemStack carried = p.containerMenu.getCarried();
        String cRelic = RelicItems.relicOf(carried);
        if (cRelic != null) {
            if (!found && cRelic.equals(held) && serial(carried) == st.entry(cRelic).serial) {
                found = true;
            } else {
                p.containerMenu.setCarried(ItemStack.EMPTY);
                if (!quiet) echo(p, cRelic);
            }
        }
        if (held == null) return;
        RelicState.Entry e = st.entry(held);
        if (!found && p.isAlive() && !p.isSpectator()) {
            hand(p, held, e);
            p.displayClientMessage(Component.literal(name(held) + " returns to your hand.").withStyle(ChatFormatting.LIGHT_PURPLE), true);
        }
        long now = now();
        if (now - e.lastSeen > 60_000) {
            e.lastSeen = now;
            st.setDirty();
        }
    }

    private static void echo(ServerPlayer p, String relic) {
        p.displayClientMessage(Component.literal("That was only an echo of " + name(relic) + ". It fades.").withStyle(ChatFormatting.GRAY), true);
    }

    private static void onToss(ItemTossEvent event) {
        if (RelicItems.relicOf(event.getEntity().getItem()) == null) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer p) {
            p.displayClientMessage(Component.literal("A relic can't be dropped. Give it back with /kingdom relics.").withStyle(ChatFormatting.GRAY), true);
        }
    }

    /** A relic never lies on the ground (death, a broken chest): the holder gets theirs back from {@link #enforce}. */
    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof ItemEntity item && RelicItems.relicOf(item.getItem()) != null) event.setCanceled(true);
    }

    private static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        int t = server.getTickCount();
        if (t % 20 == 11) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) enforce(p);
        }
        if (t % 10 == 4) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) RelicPowers.passive(p);
        }
        RelicPowers.tick(server);
        RelicSites.tick(server);
        if (t % 1200 == 600) checkAway(server);
    }

    /** A relic whose holder has not played for {@code away_days} goes home. */
    static void checkAway(MinecraftServer server) {
        RelicState st = state(server);
        long now = now();
        for (String id : Set.copyOf(st.relics.keySet())) {
            RelicState.Entry e = st.relics.get(id);
            if (e.home() || online(server, e.holder) != null) continue;
            if (now - e.lastSeen > settings().awayMillis()) {
                sendHome(server, id, e.holderName + " was away " + settings().awayDays() + " days");
            }
        }
    }

    // ------------------------------------------------------------ the Golden Fleece

    /**
     * Extra coins for {@code amount} coins earned by {@code p}: the Golden Fleece's share, when they or a party
     * mate nearby carries it. Fractions are kept until they make a whole coin.
     */
    public static long coinBonus(ServerPlayer p, long amount) {
        if (amount <= 0) return 0;
        RelicState.Entry e = state(p.server).relics.get("golden_fleece");
        if (e == null || e.home()) return 0;
        Relic r = settings().relic("golden_fleece");
        if (r == null) return 0;
        ServerPlayer holder = online(p.server, e.holder);
        if (holder == null || !carries(holder, "golden_fleece")) return 0;
        if (holder != p) {
            double range = r.num("party_range", 64);
            if (!PartyManager.sameParty(holder.getUUID(), p.getUUID()) || holder.level() != p.level()
                    || holder.distanceToSqr(p) > range * range) return 0;
        }
        double owed = COIN_CARRY.getOrDefault(p.getUUID(), 0.0) + amount * r.num("coin_share", 0.10);
        long whole = (long) Math.floor(owed + 1.0E-9);
        COIN_CARRY.put(p.getUUID(), owed - whole);
        return whole;
    }

    // ------------------------------------------------------------ clues

    /** Called when a player takes their share of a Wild Cache: maybe a clue page for the next relic they may hunt. */
    public static void onCacheOpened(ServerPlayer p) {
        RelicSettings s = settings();
        RelicState st = state(p.server);
        PlayerRecord rec = KingdomData.get(p.server).player(p.getUUID());
        Set<String> resting = new LinkedHashSet<>();
        for (String id : s.relics().keySet()) if (st.entry(id).home()) resting.add(id);
        Relic next = s.nextClue(rec.level, rec.bossClears, st.cluesOf(p.getUUID()), resting);
        if (next == null) return;
        int misses = st.misses.getOrDefault(p.getUUID(), 0);
        if (!s.clueDrops(p.getRandom().nextDouble(), misses)) {
            st.misses.put(p.getUUID(), misses + 1);
            st.setDirty();
            return;
        }
        st.misses.put(p.getUUID(), 0);
        giveClue(p, next.id());
    }

    /** Gives this player their next clue page for {@code relicId}. Returns the page number, or 0 if they had them all. */
    static int giveClue(ServerPlayer p, String relicId) {
        Relic r = settings().relic(relicId);
        RelicState st = state(p.server);
        int have = st.clues(p.getUUID(), relicId);
        if (r == null || have >= RelicSettings.CLUES) return 0;
        int page = have + 1;
        st.cluesOf(p.getUUID()).put(relicId, page);
        st.setDirty();
        p.sendSystemMessage(Component.literal("📜 Relic clue " + page + "/" + RelicSettings.CLUES + " · " + r.name() + ": ")
                .withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal(clueText(p, r, page) + " ").withStyle(ChatFormatting.WHITE))
                .append(Chat.button("[Relics]", "/kingdom relic info " + relicId, "Everything you know about " + r.name(), ChatFormatting.AQUA)));
        p.playNotifySound(SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 0.8f);
        return page;
    }

    /** What clue page {@code page} (1..3) says. Pages 2 and 3 fix where the site is, the first time anyone needs it. */
    static String clueText(ServerPlayer p, Relic r, int page) {
        if (page <= 1) return r.legend();
        BlockPos site = RelicSites.ensurePlaced(p.server, r.id());
        if (page == 2) {
            BlockPos town = EnemySpawns.center(p.server);
            double dx = site.getX() - town.getX(), dz = site.getZ() - town.getZ();
            return "It rests " + RelicSettings.roughly(Math.hypot(dx, dz)) + " " + RelicSettings.compass(dx, dz) + " of the town"
                    + (r.underground() ? ", deep under the ground." : ".");
        }
        return r.site().substring(0, 1).toUpperCase() + r.site().substring(1) + " is at X " + site.getX() + ", Z " + site.getZ() + ".";
    }

    // ------------------------------------------------------------ the Relics page

    /** /kingdom relics: every relic, where it is, and what this player knows. */
    public static Component open(ServerPlayer p) {
        RelicSettings s = settings();
        RelicState st = state(p.server);
        PlayerRecord rec = KingdomData.get(p.server).player(p.getUUID());
        String mine = st.heldBy(p.getUUID());
        ClientSync.Dialog d = new ClientSync.Dialog("Legendary Relics", "minecraft:nether_star");
        d.subtitle("Seven relics. One of each in the world.");
        d.greet(mine != null ? "You carry " + name(mine) + ". A traveler may hold one relic."
                : "Wild Caches hold clue pages. Three pages lead you to a relic's resting place.");
        int resting = 0;
        for (String id : s.relics().keySet()) if (st.entry(id).home()) resting++;
        d.chip(resting + " resting", "info");
        d.chip((s.relics().size() - resting) + " claimed", resting == s.relics().size() ? "info" : "good");
        for (Relic r : s.relics().values()) {
            RelicState.Entry e = st.entry(r.id());
            int clues = st.clues(p.getUUID(), r.id());
            String detail;
            String tag;
            if (!e.home()) {
                detail = p.getUUID().equals(e.holder) ? "Yours. " + r.power() : "Held by " + e.holderName + ". " + r.power();
                tag = p.getUUID().equals(e.holder) ? "Yours" : e.holderName;
            } else {
                String lock = r.lock(rec.level, rec.bossClears);
                detail = lock != null ? "Resting at " + r.site() + ". " + lock + "."
                        : "Resting at " + r.site() + ". Clues " + clues + "/" + RelicSettings.CLUES + (clues == 0 ? ": open Wild Caches." : ".");
                tag = lock != null ? "Locked" : clues + "/" + RelicSettings.CLUES;
            }
            d.action(RelicItems.itemId(r.id()), r.name(), detail, "kingdom relic info " + r.id());
            d.tag(tag);
        }
        d.after("## How relics work");
        d.after("Each relic gives one new trick, not bigger numbers. You can carry one. It can't be dropped, stored or traded.");
        d.after("A relic goes home if its holder gives it back or stays away " + s.awayDays() + " days.");
        d.close("Close");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** /kingdom relic info &lt;id&gt;: one relic's legend, power, how to earn it and this player's clues. */
    public static Component info(ServerPlayer p, String relicId) {
        Relic r = settings().relic(relicId);
        if (r == null) return Chat.error("No such relic.");
        RelicState st = state(p.server);
        RelicState.Entry e = st.entry(relicId);
        PlayerRecord rec = KingdomData.get(p.server).player(p.getUUID());
        boolean mine = p.getUUID().equals(e.holder);
        ClientSync.Dialog d = new ClientSync.Dialog(r.name(), RelicItems.itemId(relicId));
        d.subtitle("Legendary relic");
        d.greet(r.legend());
        if (e.home()) d.chip("Resting at " + r.site(), "info");
        else d.chip(mine ? "Yours" : "Held by " + e.holderName, mine ? "good" : "warn");
        String lock = r.lock(rec.level, rec.bossClears);
        if (e.home() && lock != null) d.chip(lock, "bad");
        d.line("§6§lWhat it does");
        d.line(r.power());
        d.line("");
        d.line("§6§lHow to earn it");
        d.line(r.how());
        d.line("");
        if (e.home()) {
            int clues = st.clues(p.getUUID(), relicId);
            d.line("§6§lYour clues (" + clues + "/" + RelicSettings.CLUES + ")");
            if (clues == 0) d.line("§8None yet. Wild Caches hold clue pages" + (lock != null ? " once you may hunt it." : "."));
            for (int page = 2; page <= clues; page++) d.line(clueText(p, r, page));
        } else {
            long days = Math.max(0, (now() - e.heldSince) / 86_400_000L);
            d.line("§8Held for " + days + (days == 1 ? " day" : " days") + ". It returns to " + r.site() + " if "
                    + (mine ? "you give it back or stay" : e.holderName + " gives it back or stays") + " away " + settings().awayDays() + " days.");
        }
        if (mine) d.action("minecraft:barrier", "Give " + r.name() + " back", "It returns to " + r.site() + " and anyone worthy may earn it. You can then earn another relic.",
                "kingdom relic return confirm");
        d.button("All relics", "kingdom relics", "Back to the list");
        d.close("Close");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    static Component giveBack(ServerPlayer p, boolean confirmed) {
        String id = held(p);
        if (id == null) return Chat.error("You don't hold a relic.");
        if (!confirmed) return info(p, id);
        sendHome(p.server, id, p.getGameProfile().getName() + " gave it back");
        return Component.empty();
    }

    // ------------------------------------------------------------ commands

    private static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom")
                .then(Commands.literal("relics").executes(c -> reply(c, Relics::open)))
                .then(Commands.literal("relic")
                        .executes(c -> reply(c, Relics::open))
                        .then(Commands.literal("info").then(relicArg().executes(c -> reply(c, p -> info(p, StringArgumentType.getString(c, "relic"))))))
                        .then(Commands.literal("return").executes(c -> reply(c, p -> giveBack(p, false)))
                                .then(Commands.literal("confirm").executes(c -> reply(c, p -> giveBack(p, true)))))
                        .then(Commands.literal("cup").then(Commands.argument("cup", IntegerArgumentType.integer(1, 3))
                                .executes(c -> reply(c, p -> RelicSites.chooseCup(p, IntegerArgumentType.getInteger(c, "cup")))))))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("relic")
                                .then(Commands.literal("status").executes(c -> reply(c, Relics::adminStatus)))
                                .then(Commands.literal("give").then(relicArg().executes(c -> reply(c, p -> adminGive(p, StringArgumentType.getString(c, "relic"))))))
                                .then(Commands.literal("home").then(relicArg().executes(c -> reply(c, p -> adminHome(p, StringArgumentType.getString(c, "relic"))))))
                                .then(Commands.literal("clue").then(relicArg().executes(c -> reply(c, p -> adminClue(p, StringArgumentType.getString(c, "relic"))))))
                                .then(Commands.literal("goto").then(relicArg().executes(c -> reply(c, p -> RelicSites.adminGoto(p, StringArgumentType.getString(c, "relic"))))))
                                .then(Commands.literal("here").then(relicArg().executes(c -> reply(c, p -> RelicSites.adminHere(p, StringArgumentType.getString(c, "relic"))))))
                                .then(Commands.literal("ready").executes(c -> reply(c, Relics::adminReady))))));
        d.register(Commands.literal("relics").executes(c -> reply(c, Relics::open)));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> relicArg() {
        return Commands.argument("relic", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(settings().relics().keySet(), b));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    private static Component adminStatus(ServerPlayer p) {
        RelicState st = state(p.server);
        StringBuilder sb = new StringBuilder("Relics:");
        for (Relic r : settings().relics().values()) {
            RelicState.Entry e = st.entry(r.id());
            sb.append("\n").append(r.name()).append(": ").append(e.home() ? "resting" : "held by " + e.holderName)
                    .append(e.placed ? " · site " + e.x + " " + e.y + " " + e.z + (e.built ? " (built)" : " (not built yet)") : " · site not chosen yet");
        }
        return Chat.info(sb.toString());
    }

    private static Component adminGive(ServerPlayer p, String relicId) {
        if (settings().relic(relicId) == null) return Chat.error("No such relic.");
        String held = held(p);
        if (held != null) sendHome(p.server, held, "an admin moved it");
        if (!state(p.server).entry(relicId).home()) sendHome(p.server, relicId, "an admin moved it");
        String why = claim(p, relicId);
        return why == null ? Component.empty() : Chat.error(why + ".");
    }

    private static Component adminHome(ServerPlayer p, String relicId) {
        return sendHome(p.server, relicId, "an admin sent it home") ? Component.empty() : Chat.error("It is already resting.");
    }

    private static Component adminClue(ServerPlayer p, String relicId) {
        if (settings().relic(relicId) == null) return Chat.error("No such relic.");
        return giveClue(p, relicId) > 0 ? Component.empty() : Chat.info("You have every clue for it.");
    }

    /** Admin: the held relic's power is ready again (for testing). */
    private static Component adminReady(ServerPlayer p) {
        String id = held(p);
        if (id == null) return Chat.error("You don't hold a relic.");
        state(p.server).entry(id).readyAt = 0;
        state(p.server).setDirty();
        p.getCooldowns().removeCooldown(RelicItems.item(id));
        return Chat.info(name(id) + " is ready.");
    }

    /** For tests: forget the fleece carry. */
    static void reset() {
        COIN_CARRY.clear();
        clockOffset = 0;
        TEST_PLAYERS.clear();
    }
}
