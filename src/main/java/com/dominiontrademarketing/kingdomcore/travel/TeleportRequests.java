package com.dominiontrademarketing.kingdomcore.travel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.TravelSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Teleport requests between players, like the /tpa commands on most multiplayer servers (EssentialsX style):
 * <ul>
 * <li>/tpa &lt;player&gt;: ask to teleport to them. /tpahere &lt;player&gt;: ask them to teleport to you.</li>
 * <li>The other player gets clickable [Accept] [Deny] buttons (or types /tpaccept, /tpdeny). /tpcancel takes a request back.</li>
 * <li>On accept, whoever moves stands still for a short warm-up (moving or getting hit cancels), then lands next to the
 * other player. Free. A short cooldown per player, separate from the fast travel one.</li>
 * <li>Not into or out of a boss fight, and not in combat (the same rules as fast travel).</li>
 * </ul>
 * A non-operator's plain "/tp Name" becomes "/tpa Name". All numbers are in kingdom_settings/travel.json (Draft).
 */
public final class TeleportRequests {
    private static final ResourceKey<Level> DUNGEONS =
            ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("kingdom_core", "dungeons"));
    private static final double MOVE_LIMIT = 1.5;

    /** {@code here} false: the asker goes to the target (/tpa). True: the target comes to the asker (/tpahere). */
    public record Request(UUID asker, UUID target, boolean here, long expires) {
        UUID mover() {
            return here ? target : asker;
        }

        UUID anchor() {
            return here ? asker : target;
        }
    }

    private record Pending(UUID anchor, Vec3 start, long fireAt) {}

    /** Open requests, by target, then by asker (newest last). */
    private static final Map<UUID, LinkedHashMap<UUID, Request>> INBOX = new HashMap<>();
    /** Warm-ups after an accept, by the player who moves. */
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Long> READY_AT = new HashMap<>();
    /** Where each player's last request teleport landed them (the CI boot check reads it; fake players don't move). */
    private static final Map<UUID, GlobalPos> LAST_LANDING = new HashMap<>();

    private TeleportRequests() {}

    public static void register(IEventBus bus) {
        bus.addListener(TeleportRequests::onRegisterCommands);
        bus.addListener(TeleportRequests::onCommand);
        bus.addListener(TeleportRequests::onTick);
        bus.addListener(TeleportRequests::onLogout);
    }

    private static TravelSettings settings() {
        return Definitions.travel();
    }

    private static long now(MinecraftServer server) {
        return server.getTickCount();
    }

    private static String name(ServerPlayer p) {
        return p.getGameProfile().getName();
    }

    // ------------------------------------------------------------ rules

    private static boolean inBossFight(ServerPlayer p) {
        return p.level().dimension().equals(DUNGEONS) || DungeonManager.isInRun(p.getUUID());
    }

    /** Why {@code mover} can't be teleported to {@code anchor} right now, or null. {@code you} says who is reading it. */
    @Nullable
    static String blockedReason(ServerPlayer mover, ServerPlayer anchor, ServerPlayer you) {
        boolean moverIsYou = mover == you;
        String m = moverIsYou ? "You" : name(mover);
        if (inBossFight(anchor)) return (anchor == you ? "You're" : name(anchor) + " is") + " in a boss fight. Try again after it.";
        if (inBossFight(mover)) return (moverIsYou ? "You're" : name(mover) + " is") + " in a boss fight. Try again after it.";
        if (DungeonManager.inCombat(mover)) return m + (moverIsYou ? " can't teleport in combat. Wait a few seconds." : " is in combat. Try again in a few seconds.");
        if (!mover.isAlive() || !anchor.isAlive()) return "Wait until you're both alive.";
        long left = READY_AT.getOrDefault(mover.getUUID(), 0L) - now(mover.server);
        if (left > 0) {
            long s = Math.max(1, (left + 19) / 20);
            return moverIsYou ? "You can teleport again in " + s + "s." : name(mover) + " can teleport again in " + s + "s.";
        }
        return null;
    }

    // ------------------------------------------------------------ asking

    /** /tpa (here false) or /tpahere (here true) from {@code asker} to {@code target}. */
    public static Component request(ServerPlayer asker, ServerPlayer target, boolean here) {
        if (asker == target || asker.getUUID().equals(target.getUUID())) return Chat.error("You can't send a teleport request to yourself.");
        ServerPlayer mover = here ? target : asker;
        ServerPlayer anchor = here ? asker : target;
        String blocked = blockedReason(mover, anchor, asker);
        if (blocked != null) return Chat.error(blocked);
        // one open request per asker: a new one replaces the old
        dropOutgoing(asker.getUUID());
        long expires = now(asker.server) + settings().tpaExpireSeconds() * 20L;
        INBOX.computeIfAbsent(target.getUUID(), k -> new LinkedHashMap<>()).put(asker.getUUID(), new Request(asker.getUUID(), target.getUUID(), here, expires));
        String who = name(asker);
        target.sendSystemMessage(Component.literal(here ? who + " wants you to teleport to them. " : who + " wants to teleport to you. ")
                .withStyle(ChatFormatting.AQUA)
                .append(Chat.button("Accept", "/tpaccept " + who, here ? "Teleport to " + who : "Let " + who + " teleport to you", ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(Chat.button("Deny", "/tpdeny " + who, "Say no", ChatFormatting.RED)));
        target.serverLevel().playSound(null, target.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.7f, 1.4f);
        return Component.literal("Teleport request sent to " + name(target) + ". It lasts " + settings().tpaExpireSeconds() + "s. ")
                .withStyle(ChatFormatting.AQUA)
                .append(Chat.button("Cancel", "/tpcancel", "Take the request back", ChatFormatting.GRAY));
    }

    /** The open requests to {@code target}, oldest first (expired ones dropped). */
    public static List<Request> requestsTo(ServerPlayer target) {
        LinkedHashMap<UUID, Request> box = INBOX.get(target.getUUID());
        if (box == null) return List.of();
        long now = now(target.server);
        box.values().removeIf(r -> r.expires() < now);
        if (box.isEmpty()) INBOX.remove(target.getUUID());
        return new ArrayList<>(box.values());
    }

    @Nullable
    private static Request take(ServerPlayer target, @Nullable String fromName) {
        List<Request> open = requestsTo(target);
        if (open.isEmpty()) return null;
        Request pick = null;
        if (fromName == null) {
            pick = open.get(open.size() - 1);
        } else {
            for (Request r : open) {
                if (fromName.equalsIgnoreCase(nameOf(target.server, r.asker()))) pick = r;
            }
        }
        if (pick != null) {
            LinkedHashMap<UUID, Request> box = INBOX.get(target.getUUID());
            box.remove(pick.asker());
            if (box.isEmpty()) INBOX.remove(target.getUUID());
        }
        return pick;
    }

    private static String nameOf(MinecraftServer server, UUID id) {
        ServerPlayer p = online(server, id);
        return p != null ? name(p) : com.dominiontrademarketing.kingdomcore.party.PartyManager.nameOf(server, id);
    }

    /** /tpaccept [player]: the newest request, or the one from that player. */
    public static Component accept(ServerPlayer target, @Nullable String fromName) {
        Request r = take(target, fromName);
        if (r == null) return Chat.error(fromName == null ? "You have no teleport requests." : "No teleport request from " + fromName + ".");
        ServerPlayer asker = online(target.server, r.asker());
        if (asker == null) return Chat.error("They aren't online any more.");
        return start(asker, target, r);
    }

    /** Accepts the open request from {@code asker} (the party screen and the CI boot check, which uses fake players). */
    public static Component acceptFrom(ServerPlayer target, ServerPlayer asker) {
        LinkedHashMap<UUID, Request> box = INBOX.get(target.getUUID());
        Request r = box == null ? null : box.remove(asker.getUUID());
        if (box != null && box.isEmpty()) INBOX.remove(target.getUUID());
        if (r == null || r.expires() < now(target.server)) return Chat.error("No teleport request from " + name(asker) + ".");
        return start(asker, target, r);
    }

    /** Starts the warm-up for whoever moves (or teleports at once with no warm-up). */
    static Component start(ServerPlayer asker, ServerPlayer target, Request r) {
        ServerPlayer mover = r.here() ? target : asker;
        ServerPlayer anchor = r.here() ? asker : target;
        String blocked = blockedReason(mover, anchor, target);
        if (blocked != null) {
            asker.sendSystemMessage(Chat.error(name(target) + " accepted, but the teleport can't happen: " + blockedReason(mover, anchor, asker)));
            return Chat.error(blocked);
        }
        int warm = settings().tpaWarmupSeconds();
        if (warm <= 0) {
            Component done = arrive(mover, anchor);
            if (mover != target) mover.sendSystemMessage(done);
            return mover == target ? done : Chat.info("Accepted. " + name(mover) + " is on the way.");
        }
        if (mover.isPassenger()) mover.stopRiding();
        PENDING.put(mover.getUUID(), new Pending(anchor.getUUID(), mover.position(), now(mover.server) + warm * 20L));
        mover.serverLevel().playSound(null, mover.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.6f, 1.6f);
        if (mover == target) {
            return Component.literal("Teleporting to " + name(anchor) + " in " + warm + "s. Don't move.").withStyle(ChatFormatting.AQUA);
        }
        mover.sendSystemMessage(Component.literal(name(target) + " accepted. Teleporting in " + warm + "s. Don't move.").withStyle(ChatFormatting.AQUA));
        return Chat.info("Accepted. " + name(mover) + " arrives in " + warm + "s.");
    }

    /** /tpdeny [player]. */
    public static Component deny(ServerPlayer target, @Nullable String fromName) {
        Request r = take(target, fromName);
        if (r == null) return Chat.info(fromName == null ? "You have no teleport requests." : "No teleport request from " + fromName + ".");
        ServerPlayer asker = online(target.server, r.asker());
        if (asker != null) asker.sendSystemMessage(Chat.info(name(target) + " said no to your teleport request."));
        return Chat.info("Teleport request denied.");
    }

    /** /tpcancel: takes back your open request and stops your own warm-up. */
    public static Component cancel(ServerPlayer player) {
        boolean any = dropOutgoing(player.getUUID());
        any |= PENDING.remove(player.getUUID()) != null;
        return any ? Chat.info("Teleport request cancelled.") : Chat.info("You have no teleport request open.");
    }

    private static boolean dropOutgoing(UUID asker) {
        boolean any = false;
        for (var it = INBOX.values().iterator(); it.hasNext();) {
            var box = it.next();
            any |= box.remove(asker) != null;
            if (box.isEmpty()) it.remove();
        }
        return any;
    }

    // ------------------------------------------------------------ moving

    /** True while {@code player} is warming up for a request teleport. */
    public static boolean isWarmingUp(ServerPlayer player) {
        return PENDING.containsKey(player.getUUID());
    }

    /** Finishes a warm-up at once (CI boot check only; fake players don't tick and aren't in the player list). */
    public static Component finishNow(ServerPlayer mover, ServerPlayer anchor) {
        if (PENDING.remove(mover.getUUID()) == null) return Chat.error("Not teleporting.");
        String blocked = blockedReason(mover, anchor, mover);
        return blocked != null ? Chat.error(blocked) : arrive(mover, anchor);
    }

    @Nullable
    public static GlobalPos lastLanding(ServerPlayer player) {
        return LAST_LANDING.get(player.getUUID());
    }

    public static void resetCooldown(ServerPlayer player) {
        READY_AT.remove(player.getUUID());
    }

    /** Puts {@code mover} next to {@code anchor} (behind them, on their level), plays the effects, starts the cooldown. */
    private static Component arrive(ServerPlayer mover, ServerPlayer anchor) {
        ServerLevel to = anchor.serverLevel();
        Vec3 at = anchor.position();
        ServerLevel from = mover.serverLevel();
        from.sendParticles(ParticleTypes.PORTAL, mover.getX(), mover.getY() + 1, mover.getZ(), 40, 0.4, 0.8, 0.4, 0.2);
        from.playSound(null, mover.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.0f);
        if (mover.isPassenger()) mover.stopRiding();
        mover.teleportTo(to, at.x, at.y, at.z, anchor.getYRot(), mover.getXRot());
        mover.fallDistance = 0;
        to.sendParticles(ParticleTypes.PORTAL, at.x, at.y + 1, at.z, 40, 0.4, 0.8, 0.4, 0.2);
        to.playSound(null, anchor.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.2f);
        READY_AT.put(mover.getUUID(), now(mover.server) + settings().tpaCooldownSeconds() * 20L);
        LAST_LANDING.put(mover.getUUID(), GlobalPos.of(to.dimension(), anchor.blockPosition()));
        ClientSync.sync(mover, true);
        anchor.sendSystemMessage(Chat.info(name(mover) + " teleported to you."));
        return Component.literal("You teleported to " + name(anchor) + ".").withStyle(ChatFormatting.AQUA);
    }

    @Nullable
    private static ServerPlayer online(MinecraftServer server, UUID id) {
        return server.getPlayerList().getPlayer(id);
    }

    private static void onTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = now(server);
        for (var it = PENDING.entrySet().iterator(); it.hasNext();) {
            var e = it.next();
            ServerPlayer mover = online(server, e.getKey());
            Pending pending = e.getValue();
            ServerPlayer anchor = online(server, pending.anchor());
            if (mover == null) {
                it.remove();
                continue;
            }
            if (anchor == null) {
                it.remove();
                mover.sendSystemMessage(Chat.error("Teleport cancelled: they left the game."));
                continue;
            }
            if (mover.position().distanceTo(pending.start()) > MOVE_LIMIT || DungeonManager.inCombat(mover) || !mover.isAlive()) {
                it.remove();
                mover.sendSystemMessage(Chat.error("Teleport cancelled: you moved or were attacked."));
                anchor.sendSystemMessage(Chat.info(name(mover) + "'s teleport was cancelled."));
                continue;
            }
            long left = pending.fireAt() - now;
            if (left > 0) {
                if (left % 20 == 0) mover.displayClientMessage(Component.literal("Teleporting in " + left / 20 + "...").withStyle(ChatFormatting.AQUA), true);
                if (now % 4 == 0) mover.serverLevel().sendParticles(ParticleTypes.PORTAL, mover.getX(), mover.getY() + 1, mover.getZ(), 6, 0.4, 0.8, 0.4, 0.4);
                continue;
            }
            it.remove();
            String blocked = blockedReason(mover, anchor, mover);
            mover.sendSystemMessage(blocked != null ? Chat.error("Teleport cancelled: " + blocked) : arrive(mover, anchor));
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        PENDING.remove(id);
        LAST_LANDING.remove(id);
        INBOX.remove(id);
        dropOutgoing(id);
    }

    public static void reset() {
        INBOX.clear();
        PENDING.clear();
        READY_AT.clear();
        LAST_LANDING.clear();
    }

    // ------------------------------------------------------------ commands

    /** Turns a non-operator's "/tp Name" into "/tpa Name". Operators keep the real /tp. */
    private static void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (!(source.getEntity() instanceof ServerPlayer player) || source.hasPermission(2)) return;
        String who = TravelSettings.parsePlayerTeleport(event.getParseResults().getReader().getString());
        if (who == null) return;
        ServerPlayer target = player.server.getPlayerList().getPlayerByName(who);
        event.setCanceled(true);
        player.sendSystemMessage(target == null ? Chat.error(who + " isn't online.") : request(player, target, false));
    }

    private static final SuggestionProvider<CommandSourceStack> ASKERS = (c, b) -> {
        ServerPlayer p = c.getSource().getPlayer();
        return SharedSuggestionProvider.suggest(p == null ? List.of() : requestsTo(p).stream().map(r -> nameOf(p.server, r.asker())).toList(), b);
    };

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        var d = event.getDispatcher();
        d.register(ask("tpa", false));
        d.register(ask("tpahere", true));
        d.register(answer("tpaccept", true));
        d.register(answer("tpdeny", false));
        d.register(answer("tpyes", true));
        d.register(answer("tpno", false));
        d.register(Commands.literal("tpcancel").executes(c -> reply(c, TeleportRequests::cancel)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> ask(String cmd, boolean here) {
        return Commands.literal(cmd).then(Commands.argument("player", EntityArgument.player())
                .executes(c -> reply(c, p -> request(p, EntityArgument.getPlayer(c, "player"), here))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> answer(String cmd, boolean yes) {
        return Commands.literal(cmd)
                .executes(c -> reply(c, p -> yes ? accept(p, null) : deny(p, null)))
                .then(Commands.argument("player", StringArgumentType.word()).suggests(ASKERS)
                        .executes(c -> reply(c, p -> {
                            String n = StringArgumentType.getString(c, "player");
                            return yes ? accept(p, n) : deny(p, n);
                        })));
    }

    private interface Action {
        Component apply(ServerPlayer player) throws CommandSyntaxException;
    }

    private static int reply(CommandContext<CommandSourceStack> c, Action action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
