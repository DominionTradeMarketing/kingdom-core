package com.dominiontrademarketing.kingdomcore.qol;

import java.util.function.Function;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Quality-of-life features picked from other RPG servers (person 2026-12-17): the loot pouch, the item magnet,
 * death graves, daily contracts, weapon salvage, optional world events, titles and collections. Loot beams are client side (client/LootBeams).
 */
public final class Qol {
    private Qol() {}

    /** Game events. Graves' death step is registered by KingdomCore right after KeepGear, so it runs after it. */
    public static void register(IEventBus bus) {
        bus.addListener(Qol::onCommands);
        bus.addListener(Pouch::onPickup);
        bus.addListener(Graves::onExperienceDrop);
        bus.addListener(Graves::onRespawn);
        bus.addListener(EventPriority.HIGHEST, Graves::onRightClickBlock);
        bus.addListener(EventPriority.HIGH, Graves::onBreak);
        bus.addListener(Contracts::onLivingDeath);
        bus.addListener(EventPriority.LOWEST, Contracts::onBreak);
        bus.addListener(WorldEvents::onChangeTarget);
        bus.addListener(WorldEvents::onIncomingDamage);
        bus.addListener(WorldEvents::onJoin);
        bus.addListener(EventPriority.HIGH, KillCredit::onIncomingDamage);
        bus.addListener(KillCredit::onDamaged);
        bus.addListener(EventPriority.LOW, KillCredit::onDrops);
        bus.addListener(KillCredit::onTick);
        bus.addListener(Titles::onPickup);
        bus.addListener(LootNotes::onPickup);
        bus.addListener(Titles::onNameFormat);
        bus.addListener(Titles::onTabListName);
        bus.addListener(Qol::onTick);
        bus.addListener(Tips::onPlayerTick);
        NoHunger.register(bus);
        Swimming.register(bus);
        LeanLoot.register(bus);
        bus.addListener(Qol::onStopped);
    }

    private static void onTick(ServerTickEvent.Post event) {
        Magnet.tick(event.getServer());
        WorldEvents.tick(event.getServer());
        Titles.tick(event.getServer());
        LootNotes.tick(event.getServer());
    }

    private static void onStopped(ServerStoppedEvent event) {
        Graves.reset();
        WorldEvents.reset();
        KillCredit.reset();
        LootNotes.clear();
    }

    private static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom")
                .then(Commands.literal("pouch")
                        .executes(c -> reply(c, p -> { Pouch.open(p); return Component.empty(); }))
                        .then(Commands.literal("take").then(Commands.argument("item", ResourceLocationArgument.id())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(-1))
                                        .executes(c -> reply(c, p -> Pouch.withdraw(p, ResourceLocationArgument.getId(c, "item").toString(),
                                                IntegerArgumentType.getInteger(c, "amount")))))))
                        .then(Commands.literal("deposit").executes(c -> reply(c, Pouch::deposit))
                                .then(Commands.literal("quiet").executes(c -> reply(c, p -> Pouch.deposit(p, false)))))
                        .then(Commands.literal("put").then(Commands.argument("slot", IntegerArgumentType.integer(0, 35))
                                .executes(c -> reply(c, p -> Pouch.put(p, IntegerArgumentType.getInteger(c, "slot"), false, true)))
                                .then(Commands.argument("all", BoolArgumentType.bool())
                                        .executes(c -> reply(c, p -> Pouch.put(p, IntegerArgumentType.getInteger(c, "slot"),
                                                BoolArgumentType.getBool(c, "all"), true)))
                                        .then(Commands.literal("quiet")
                                                .executes(c -> reply(c, p -> Pouch.put(p, IntegerArgumentType.getInteger(c, "slot"),
                                                        BoolArgumentType.getBool(c, "all"), false)))))))
                        .then(Commands.literal("junk").then(Commands.argument("on", BoolArgumentType.bool())
                                .executes(c -> reply(c, p -> Pouch.setJunk(p, BoolArgumentType.getBool(c, "on"))))))
                        .then(Commands.literal("auto").then(Commands.argument("on", BoolArgumentType.bool())
                                .executes(c -> reply(c, p -> Pouch.setAuto(p, BoolArgumentType.getBool(c, "on")))))))
                .then(Commands.literal("magnet").then(Commands.argument("on", BoolArgumentType.bool())
                        .executes(c -> reply(c, p -> Pouch.setMagnet(p, BoolArgumentType.getBool(c, "on"))))))
                .then(Commands.literal("grave")
                        .executes(c -> reply(c, p -> Graves.list(p, false)))
                        .then(Commands.literal("compass").executes(c -> reply(c, Graves::compass))))
                .then(Commands.literal("titles")
                        .executes(c -> reply(c, Titles::open))
                        .then(Commands.literal("wear").then(Commands.argument("title", StringArgumentType.word())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        java.util.stream.Stream.concat(java.util.stream.Stream.of("none"),
                                                com.dominiontrademarketing.kingdomcore.data.Definitions.titles().titles().stream().map(t -> t.id())), b))
                                .executes(c -> reply(c, p -> {
                                    String id = StringArgumentType.getString(c, "title");
                                    return Titles.wear(p, id.equals("none") ? "" : id);
                                })))))
                .then(Commands.literal("profile")
                        .executes(c -> reply(c, p -> Profile.open(p, p)))
                        .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(c -> {
                                    ServerPlayer who = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "player");
                                    return reply(c, p -> Profile.open(p, who));
                                })))
                .then(Commands.literal("events")
                        .executes(c -> reply(c, WorldEvents::status))
                        .then(Commands.literal("on").executes(c -> reply(c, p -> WorldEvents.setOptIn(p, true))))
                        .then(Commands.literal("off").executes(c -> reply(c, p -> WorldEvents.setOptIn(p, false)))))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("graves").executes(c -> reply(c, p -> Graves.list(p, true))))
                        .then(Commands.literal("event")
                                .then(Commands.literal("start")
                                        .executes(c -> reply(c, p -> WorldEvents.adminStart(p, null)))
                                        .then(Commands.argument("kind", StringArgumentType.word())
                                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                        com.dominiontrademarketing.kingdomcore.data.Definitions.worldEvents().events().stream()
                                                                .map(k -> k.id()), b))
                                                .executes(c -> reply(c, p -> WorldEvents.adminStart(p, StringArgumentType.getString(c, "kind"))))))
                                .then(Commands.literal("stop").executes(c -> reply(c, p -> WorldEvents.adminStop())))
                                .then(Commands.literal("next").executes(c -> reply(c, p -> WorldEvents.adminNext())))
                                .then(Commands.literal("status").executes(c -> reply(c, p -> WorldEvents.adminStatus()))))));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
