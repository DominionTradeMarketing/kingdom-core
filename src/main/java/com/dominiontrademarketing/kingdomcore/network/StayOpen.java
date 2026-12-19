package com.dominiontrademarketing.kingdomcore.network;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Menus stay open after an action (person, 2026-12-19: "I hate how a menu closes everytime you do an action").
 *
 * <p>Every NPC dialog remembers what opened it: the command, or the NPC that was clicked. A dialog button that does
 * something (buy, equip, claim, upgrade ...) is sent as {@code /kingdom ui stay <command>}: the server runs the
 * command and, unless the command opened some other screen itself, opens the same dialog again with the new state.
 * Buttons that take you somewhere (track, travel, whistle, leave) still close the dialog, client side.
 */
public final class StayOpen {
    /** What each player's open dialog was opened by: a command, or "@npc &lt;role&gt;". */
    private static final Map<UUID, String> REFRESH = new HashMap<>();
    /** The title of each player's open dialog. */
    private static final Map<UUID, String> TITLE = new HashMap<>();
    /** The command each player is running right now, and the tick it started. */
    private static final Map<UUID, String> OPENER = new HashMap<>();
    private static final Map<UUID, Integer> OPENER_TICK = new HashMap<>();
    /** Screens sent to each player, so "the command opened something else" can be told. */
    private static final Map<UUID, Integer> SCREENS = new HashMap<>();
    private static final Set<UUID> IN_STAY = new HashSet<>();
    /** The button command running inside {@code ui stay} right now. */
    private static final Map<UUID, String> ACTION = new HashMap<>();
    /** Commands that only show something (safe to run again to refresh what they opened). */
    private static final java.util.regex.Pattern NAVIGATION = java.util.regex.Pattern.compile("\\b(page|open|show|view|list|info)\\b");

    private StayOpen() {}

    public static void register(IEventBus bus) {
        bus.addListener(StayOpen::onCommand);
        bus.addListener(StayOpen::onRegisterCommands);
        bus.addListener(StayOpen::onLogout);
    }

    private static void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (event.isCanceled() || !(source.getEntity() instanceof ServerPlayer player)) return;
        String cmd = event.getParseResults().getReader().getString();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        if (cmd.startsWith("kingdom ui ")) return;
        OPENER.put(player.getUUID(), cmd);
        OPENER_TICK.put(player.getUUID(), player.server.getTickCount());
    }

    /** A player clicked an NPC: its dialog refreshes by talking to the NPC again. */
    public static void talking(ServerPlayer player, NpcManager.Role role) {
        OPENER.put(player.getUUID(), "@npc " + role.id());
        OPENER_TICK.put(player.getUUID(), player.server.getTickCount());
    }

    /** Called for every screen sent to a player (overlays like toasts don't count). */
    static void sent(ServerPlayer player, String screen) {
        if (screen.equals("toast") || screen.equals("raid_banner") || screen.equals("biome_regions")) return;
        SCREENS.merge(player.getUUID(), 1, Integer::sum);
        if (!screen.equals("dialog")) {
            REFRESH.remove(player.getUUID());
            TITLE.remove(player.getUUID());
        }
    }

    /**
     * A dialog is being opened: works out how it refreshes and marks it ("refresh": true) so its action buttons stay
     * open. Opened by an action inside {@code ui stay}, the same dialog keeps what opened it the first time (the action
     * itself must not run again); a different dialog opened that way can't refresh, so its buttons close as before.
     */
    static void dialog(ServerPlayer player, com.google.gson.JsonObject json) {
        UUID id = player.getUUID();
        String title = json.has("title") ? json.get("title").getAsString() : "";
        String refresh;
        if (IN_STAY.contains(id)) {
            // the same dialog keeps its opener; a page that a button opened ("kingdom companion page wolfhound")
            // refreshes by opening that page again, so its own buttons stay open too. Other actions that opened
            // a different dialog may not be safe to run twice: those dialogs close after an action, as before.
            String action = ACTION.get(id);
            refresh = title.equals(TITLE.get(id)) ? REFRESH.get(id)
                    : action != null && NAVIGATION.matcher(action).find() ? action : null;
        }
        else refresh = Integer.valueOf(player.server.getTickCount()).equals(OPENER_TICK.get(id)) ? OPENER.get(id) : null;
        if (refresh == null) REFRESH.remove(id);
        else REFRESH.put(id, refresh);
        TITLE.put(id, title);
        json.addProperty("refresh", refresh != null);
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kingdom").then(Commands.literal("ui").then(Commands.literal("stay")
                .then(Commands.argument("command", StringArgumentType.greedyString()).executes(c -> {
                    ServerPlayer player = c.getSource().getPlayerOrException();
                    stay(player, StringArgumentType.getString(c, "command"));
                    return 1;
                })))));
    }

    /** Runs a dialog button's command, then opens the dialog again unless the command opened another screen. */
    static void stay(ServerPlayer player, String command) {
        UUID id = player.getUUID();
        if (IN_STAY.contains(id) || command.startsWith("kingdom ui ")) return;
        String refresh = REFRESH.get(id);
        int before = SCREENS.getOrDefault(id, 0);
        AbstractContainerMenu menu = player.containerMenu;
        IN_STAY.add(id);
        ACTION.put(id, command);
        try {
            run(player, command);
        } finally {
            IN_STAY.remove(id);
            ACTION.remove(id);
        }
        if (SCREENS.getOrDefault(id, 0) != before || player.containerMenu != menu) return;
        if (refresh != null) reopen(player, refresh);
        // nothing to show again (or it couldn't be shown): close the dialog, as buttons used to
        if (SCREENS.getOrDefault(id, 0) == before) KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("close", "{}"));
    }

    private static void reopen(ServerPlayer player, String refresh) {
        if (refresh.startsWith("@npc ")) {
            NpcManager.Role role = role(refresh.substring(5));
            if (role != null && NpcManager.isNear(player, role)) {
                talking(player, role);
                NpcManager.talk(player, role);
            }
            return;
        }
        run(player, refresh);
    }

    /**
     * Runs a command right now. Not performPrefixedCommand: run from inside a command (this one runs inside
     * /kingdom ui stay), that only queues it until this command is done, so "did it open a screen?" would always be
     * no, and the refresh would land after the action's own screen (play test: a companion's page came up and the
     * Companions list straight back over it).
     */
    private static void run(ServerPlayer player, String command) {
        try {
            player.server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(e.getMessage())
                    .withStyle(net.minecraft.ChatFormatting.RED));
        }
    }

    @Nullable
    private static NpcManager.Role role(String id) {
        for (NpcManager.Role r : NpcManager.Role.values()) if (r.id().equals(id)) return r;
        return null;
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        REFRESH.remove(id);
        TITLE.remove(id);
        OPENER.remove(id);
        OPENER_TICK.remove(id);
        SCREENS.remove(id);
    }
}
