package com.dominiontrademarketing.kingdomcore.boss;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Admin tools for the rare bosses:
 * /kingdom admin rareboss spawn &lt;id&gt; (8 blocks in front of you), next (the next one comes now),
 * status, clear (forget a boss that got lost).
 */
public final class RareBossCommands {
    private static final SuggestionProvider<CommandSourceStack> IDS =
            (c, b) -> SharedSuggestionProvider.suggest(RareBosses.BOSSES.stream().map(RareBosses.Boss::id), b);

    private RareBossCommands() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kingdom")
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("rareboss")
                                .then(Commands.literal("spawn").then(Commands.argument("id", StringArgumentType.word()).suggests(IDS)
                                        .executes(c -> {
                                            ServerPlayer p = c.getSource().getPlayerOrException();
                                            RareBosses.Boss boss = RareBosses.byId(StringArgumentType.getString(c, "id"));
                                            if (boss == null) {
                                                c.getSource().sendFailure(Component.literal("Unknown rare boss."));
                                                return 0;
                                            }
                                            var look = p.getLookAngle().multiply(1, 0, 1).normalize().scale(8);
                                            int x = (int) Math.floor(p.getX() + look.x), z = (int) Math.floor(p.getZ() + look.z);
                                            BlockPos at = new BlockPos(x, p.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                                            Mob mob = RareBosses.spawn(p.serverLevel(), boss, at, false);
                                            c.getSource().sendSuccess(() -> Component.literal(mob != null
                                                    ? boss.name() + " spawned." : "Couldn't spawn it here.").withStyle(ChatFormatting.YELLOW), true);
                                            return mob != null ? 1 : 0;
                                        })))
                                .then(Commands.literal("next").executes(c -> {
                                    KingdomData data = KingdomData.get(c.getSource().getServer());
                                    if (!data.rareBoss.isEmpty()) {
                                        c.getSource().sendFailure(Component.literal(data.rareBoss + " is still out. Use /kingdom admin rareboss clear first."));
                                        return 0;
                                    }
                                    data.rareBossNextAt = c.getSource().getServer().overworld().getGameTime() + 1;
                                    data.setDirty();
                                    c.getSource().sendSuccess(() -> Component.literal("The next rare boss will try to appear within 10 seconds "
                                            + "(night bosses only at night, biome bosses need their biome nearby).").withStyle(ChatFormatting.YELLOW), true);
                                    return 1;
                                }))
                                .then(Commands.literal("status").executes(c -> {
                                    c.getSource().sendSuccess(() -> RareBosses.status(c.getSource().getServer()), false);
                                    return 1;
                                }))
                                .then(Commands.literal("clear").executes(c -> {
                                    c.getSource().sendSuccess(() -> RareBosses.clearCommand(c.getSource().getServer()), true);
                                    return 1;
                                })))));
    }
}
