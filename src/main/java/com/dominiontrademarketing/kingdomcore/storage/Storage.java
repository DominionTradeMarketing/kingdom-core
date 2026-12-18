package com.dominiontrademarketing.kingdomcore.storage;

import java.util.function.Function;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Commands for the personal Vault and clan storage. The screens send these; players can type /vault too. */
public final class Storage {
    private Storage() {}

    public static void register(IEventBus bus) {
        bus.addListener(Storage::onCommands);
    }

    private static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        var vault = Commands.literal("vault")
                .executes(c -> reply(c, Vault::open))
                .then(Commands.literal("put").then(Commands.argument("slot", IntegerArgumentType.integer(0, 40))
                        .executes(c -> reply(c, p -> Vault.put(p, IntegerArgumentType.getInteger(c, "slot"), false)))
                        .then(Commands.argument("all", BoolArgumentType.bool())
                                .executes(c -> reply(c, p -> Vault.put(p, IntegerArgumentType.getInteger(c, "slot"), BoolArgumentType.getBool(c, "all")))))))
                .then(Commands.literal("take").then(Commands.argument("index", IntegerArgumentType.integer(0))
                        .then(Commands.argument("item", ResourceLocationArgument.id())
                                .executes(c -> reply(c, p -> Vault.take(p, IntegerArgumentType.getInteger(c, "index"),
                                        ResourceLocationArgument.getId(c, "item").toString()))))))
                .then(Commands.literal("equip").then(Commands.argument("index", IntegerArgumentType.integer(0))
                        .then(Commands.argument("item", ResourceLocationArgument.id())
                                .executes(c -> reply(c, p -> Vault.equip(p, IntegerArgumentType.getInteger(c, "index"),
                                        ResourceLocationArgument.getId(c, "item").toString()))))))
                .then(Commands.literal("storegear").executes(c -> reply(c, Vault::storeGear)))
                .then(Commands.literal("expand").executes(c -> reply(c, Vault::expand)));
        d.register(Commands.literal("kingdom").then(vault));
        d.register(Commands.literal("vault").executes(c -> reply(c, Vault::open)));

        var storage = Commands.literal("storage")
                .executes(c -> reply(c, ClanStorage::open))
                .then(Commands.literal("put").then(Commands.argument("slot", IntegerArgumentType.integer(0, 35))
                        .then(Commands.argument("all", BoolArgumentType.bool())
                                .executes(c -> reply(c, p -> ClanStorage.putSlot(p, IntegerArgumentType.getInteger(c, "slot"), BoolArgumentType.getBool(c, "all")))))))
                .then(Commands.literal("pouch").then(Commands.argument("item", ResourceLocationArgument.id())
                        .then(Commands.argument("amount", LongArgumentType.longArg(-1))
                                .executes(c -> reply(c, p -> ClanStorage.putPouch(p, ResourceLocationArgument.getId(c, "item").toString(),
                                        LongArgumentType.getLong(c, "amount")))))))
                .then(Commands.literal("take").then(Commands.argument("item", ResourceLocationArgument.id())
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[] {"stack", "all", "pouch"}, b))
                                .executes(c -> reply(c, p -> ClanStorage.take(p, ResourceLocationArgument.getId(c, "item").toString(),
                                        StringArgumentType.getString(c, "mode")))))))
                .then(Commands.literal("deposit").executes(c -> reply(c, ClanStorage::depositMaterials)));
        d.register(Commands.literal("kingdom").then(Commands.literal("clan").then(storage)));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
