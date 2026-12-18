package com.dominiontrademarketing.kingdomcore.mount;

import java.util.function.Function;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /kingdom mount ...: whistle, journal, claim, choose, coat, buy, heal, upgrade, bags, stay on|off; /kingdom mount give &lt;player&gt; &lt;id|all&gt; for operators.
 * The keys and menu buttons run these.
 */
public final class MountCommands {
    private MountCommands() {}

    private static final SuggestionProvider<CommandSourceStack> MOUNTS =
            (c, b) -> SharedSuggestionProvider.suggest(Mounts.all().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> GIVE = (c, b) -> SharedSuggestionProvider.suggest(
            java.util.stream.Stream.concat(java.util.stream.Stream.of("all"), Mounts.all().keySet().stream()), b);
    private static final SuggestionProvider<CommandSourceStack> UPGRADES =
            (c, b) -> SharedSuggestionProvider.suggest(java.util.Arrays.stream(MountUpgrade.values()).map(MountUpgrade::id), b);
    private static final SuggestionProvider<CommandSourceStack> COATS = (c, b) -> {
        if (c.getSource().getEntity() instanceof ServerPlayer p) {
            MountDefinition def = Mounts.get(Mounts.stable(p).active);
            if (def != null) return SharedSuggestionProvider.suggest(def.coats().keySet(), b);
        }
        return b.buildFuture();
    };

    static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom").then(Commands.literal("mount")
                .executes(c -> open(c))
                .then(Commands.literal("whistle").executes(c -> reply(c, Mounts::whistle)))
                .then(Commands.literal("journal").executes(c -> open(c)))
                .then(Commands.literal("claim").executes(c -> reply(c, MountMenus::claim)))
                .then(Commands.literal("heal").executes(c -> reply(c, MountMenus::heal)))
                .then(Commands.literal("bags").executes(c -> reply(c, MountBags::open)))
                .then(Commands.literal("stay")
                        .then(Commands.literal("on").executes(c -> reply(c, p -> MountMenus.stay(p, true))))
                        .then(Commands.literal("off").executes(c -> reply(c, p -> MountMenus.stay(p, false)))))
                .then(Commands.literal("upgrade").then(Commands.argument("upgrade", StringArgumentType.word()).suggests(UPGRADES)
                        .executes(c -> reply(c, p -> MountMenus.upgrade(p, StringArgumentType.getString(c, "upgrade"))))))
                .then(Commands.literal("choose").then(Commands.argument("id", StringArgumentType.word()).suggests(MOUNTS)
                        .executes(c -> reply(c, p -> MountMenus.choose(p, StringArgumentType.getString(c, "id"))))))
                .then(Commands.literal("buy").then(Commands.argument("id", StringArgumentType.word()).suggests(MOUNTS)
                        .executes(c -> reply(c, p -> MountMenus.buy(p, StringArgumentType.getString(c, "id"))))))
                .then(Commands.literal("coat").then(Commands.argument("coat", StringArgumentType.word()).suggests(COATS)
                        .executes(c -> reply(c, p -> MountMenus.coat(p, StringArgumentType.getString(c, "coat"))))))
                .then(Commands.literal("give").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(GIVE)
                                        .executes(c -> {
                                            ServerPlayer target = EntityArgument.getPlayer(c, "player");
                                            String id = StringArgumentType.getString(c, "id");
                                            if (id.equals("all")) {
                                                int n = 0;
                                                for (String each : Mounts.all().keySet()) if (Mounts.give(target, each)) n++;
                                                int added = n;
                                                c.getSource().sendSuccess(() -> Component.literal("Gave " + target.getGameProfile().getName() + " "
                                                        + added + " mounts (all " + Mounts.all().size() + "). Pick one in the Mount Journal."), true);
                                                return Math.max(1, added);
                                            }
                                            if (Mounts.get(id) == null) {
                                                c.getSource().sendFailure(Component.literal("No mount called " + id + "."));
                                                return 0;
                                            }
                                            boolean added = Mounts.give(target, id);
                                            c.getSource().sendSuccess(() -> Component.literal(added
                                                    ? "Gave " + target.getGameProfile().getName() + " a " + Mounts.get(id).name() + "."
                                                    : target.getGameProfile().getName() + " already has that mount."), true);
                                            return added ? 1 : 0;
                                        }))))));
    }

    private static int open(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        MountMenus.open(c.getSource().getPlayerOrException());
        return 1;
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) player.sendSystemMessage(msg);
        return 1;
    }
}
