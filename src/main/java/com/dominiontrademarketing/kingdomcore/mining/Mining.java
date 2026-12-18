package com.dominiontrademarketing.kingdomcore.mining;

import java.util.function.Function;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Mining and gems (thread "Design a mining system with gems", Draft design doc in project memory mining-and-gems.md):
 * gem and metal ores in the wilds (MiningContent + worldgen), and the town Jeweler who buys them and cuts gems.
 * Every Jeweler button runs a /kingdom jeweler command that checks the player still stands next to the Jeweler.
 */
public final class Mining {
    private Mining() {}

    public static void register(IEventBus bus) {
        bus.addListener(Mining::onCommands);
        // part 2: the feel of mining (MiningPerks)
        bus.addListener(MiningPerks::onBlockDrops);
        bus.addListener(EventPriority.LOW, MiningPerks::onBreak);
        bus.addListener(MiningPerks::onRightClickItem);
        bus.addListener(Mining::onLogout);
        bus.addListener(Mining::onStopped);
        // part 3: gem sockets
        Sockets.register(bus);
        Gemforged.registerEvents(bus);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        MiningPerks.forget(event.getEntity().getUUID());
    }

    private static void onStopped(ServerStoppedEvent event) {
        MiningPerks.reset();
    }

    private static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom")
                .then(Commands.literal("jeweler")
                        .executes(c -> reply(c, Jeweler::open))
                        .then(Commands.literal("guide").executes(c -> reply(c, Jeweler::guide)))
                        .then(Commands.literal("crack").executes(c -> reply(c, Jeweler::crack)))
                        .then(Commands.literal("ring").executes(c -> reply(c, Rings::make)))
                        .then(Commands.literal("socket").then(Commands.argument("gem", ResourceLocationArgument.id())
                                .executes(c -> reply(c, p -> Jeweler.socket(p, ResourceLocationArgument.getId(c, "gem").toString())))))
                        .then(Commands.literal("unsocket").then(Commands.argument("index", IntegerArgumentType.integer(0, 8))
                                .executes(c -> reply(c, p -> Jeweler.unsocket(p, IntegerArgumentType.getInteger(c, "index"))))))
                        .then(Commands.literal("sell")
                                .then(Commands.literal("all").executes(c -> reply(c, Jeweler::sellAll)))
                                .then(Commands.argument("item", ResourceLocationArgument.id())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Definitions.mining().buys(), b))
                                        .executes(c -> reply(c, p -> Jeweler.sell(p, ResourceLocationArgument.getId(c, "item").toString())))))
                        .then(Commands.literal("cut")
                                .then(Commands.literal("all").executes(c -> reply(c, Jeweler::cutAll)))
                                .then(Commands.argument("gem", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(MiningSettings.GEMS, b))
                                        .then(Commands.argument("quality", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(MiningSettings.QUALITIES, b))
                                                .executes(c -> reply(c, p -> Jeweler.cut(p, StringArgumentType.getString(c, "gem"),
                                                        StringArgumentType.getString(c, "quality"))))))))
                .then(Commands.literal("mining")
                        .executes(c -> reply(c, MiningPerks::open))
                        .then(Commands.literal("sense").executes(c -> reply(c, MiningPerks::sense)))
                        .then(Commands.literal("frenzy").executes(c -> reply(c, MiningPerks::frenzy)))));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
