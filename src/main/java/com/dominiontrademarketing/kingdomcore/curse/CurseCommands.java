package com.dominiontrademarketing.kingdomcore.curse;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** /kingdom curse (your curse) and /kingdom admin curse &lt;player&gt; werewolf|vampire|none (testing). */
public final class CurseCommands {
    private CurseCommands() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kingdom")
                .then(Commands.literal("curse").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    c.getSource().sendSuccess(() -> Curses.status(p), false);
                    return 1;
                }))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("curse").then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("curse", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[] {Curses.WEREWOLF, Curses.VAMPIRE, "none"}, b))
                                        .executes(c -> {
                                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                            String curse = StringArgumentType.getString(c, "curse");
                                            if (curse.equals("none")) {
                                                Curses.set(p, "");
                                            } else if (curse.equals(Curses.WEREWOLF) || curse.equals(Curses.VAMPIRE)) {
                                                Curses.catchCurse(p, curse);
                                            } else {
                                                c.getSource().sendFailure(Component.literal("Use werewolf, vampire or none."));
                                                return 0;
                                            }
                                            c.getSource().sendSuccess(() -> Component.literal(p.getName().getString() + ": curse "
                                                    + Curses.title(Curses.curseOf(p))), true);
                                            return 1;
                                        }))))));
    }
}
