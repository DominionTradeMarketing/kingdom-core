package com.dominiontrademarketing.kingdomcore.command;

import java.util.List;
import java.util.function.Function;

import com.dominiontrademarketing.kingdomcore.bestiary.Bestiary;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.npc.TownNpcs;
import com.dominiontrademarketing.kingdomcore.npc.Waypoints;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.shop.Merchant;
import com.dominiontrademarketing.kingdomcore.shop.ShopManager;
import com.dominiontrademarketing.kingdomcore.town.TownNpcSpots;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
 * /kingdom commands for shops, town NPC services, parties and the bestiary. Brigadier merges these into
 * the same /kingdom command as {@link KingdomCommand}. Buttons in NPC screens run these.
 */
public final class TownCommands {
    private static final SuggestionProvider<CommandSourceStack> SHOPS =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.shops().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> BOSSES =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.bestiary().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> DUNGEONS =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.dungeons().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> ROLES = (c, b) -> SharedSuggestionProvider.suggest(
            java.util.Arrays.stream(NpcManager.Role.values()).map(NpcManager.Role::id).toList(), b);

    private TownCommands() {}

    /** The party commands, under /kingdom party and as the short /party. */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> party(String name) {
        return Commands.literal(name)
                        .executes(c -> reply(c, p -> { PartyManager.openScreen(p, "Party", "minecraft:totem_of_undying", List.of()); return Component.empty(); }))
                        .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                                .executes(c -> {
                                    ServerPlayer target = EntityArgument.getPlayer(c, "player");
                                    return reply(c, p -> PartyManager.invite(p, target));
                                })))
                        .then(Commands.literal("accept").executes(c -> reply(c, PartyManager::accept)))
                        .then(Commands.literal("decline").executes(c -> reply(c, PartyManager::decline)))
                        .then(Commands.literal("leave").executes(c -> reply(c, PartyManager::leave)))
                        .then(Commands.literal("kick").then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> reply(c, p -> PartyManager.kick(p, StringArgumentType.getString(c, "name"))))));
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(party("party"));
        d.register(Commands.literal("kingdom")
                .then(Commands.literal("shop")
                        .then(Commands.literal("open").then(Commands.argument("shop", StringArgumentType.word()).suggests(SHOPS)
                                .executes(c -> reply(c, p -> ShopManager.open(p, StringArgumentType.getString(c, "shop"))))
                                .then(Commands.literal("sell").executes(c -> reply(c, p -> ShopManager.open(p, StringArgumentType.getString(c, "shop"), "sell"))))
                                .then(Commands.literal("buyback").executes(c -> reply(c, p -> ShopManager.open(p, StringArgumentType.getString(c, "shop"), "buyback"))))))
                        .then(Commands.literal("sell").then(Commands.argument("shop", StringArgumentType.word()).suggests(SHOPS)
                                .then(Commands.literal("junk").executes(c -> reply(c, p -> Merchant.sellJunk(p, StringArgumentType.getString(c, "shop")))))
                                .then(Commands.argument("key", IntegerArgumentType.integer(0))
                                        .executes(c -> reply(c, p -> Merchant.sell(p, StringArgumentType.getString(c, "shop"), IntegerArgumentType.getInteger(c, "key"), false)))
                                        .then(Commands.literal("all").executes(c -> reply(c, p -> Merchant.sell(p, StringArgumentType.getString(c, "shop"),
                                                IntegerArgumentType.getInteger(c, "key"), true)))))))
                        .then(Commands.literal("buyback").then(Commands.argument("shop", StringArgumentType.word()).suggests(SHOPS)
                                .then(Commands.argument("index", IntegerArgumentType.integer(0, 99))
                                        .executes(c -> reply(c, p -> Merchant.buyBack(p, StringArgumentType.getString(c, "shop"), IntegerArgumentType.getInteger(c, "index")))))))
                        .then(Commands.literal("buy").then(Commands.argument("shop", StringArgumentType.word()).suggests(SHOPS)
                                .then(Commands.argument("item", IntegerArgumentType.integer(0))
                                        .executes(c -> reply(c, p -> ShopManager.buy(p, StringArgumentType.getString(c, "shop"),
                                                IntegerArgumentType.getInteger(c, "item"), 1)))
                                        .then(Commands.argument("times", IntegerArgumentType.integer(1, 64))
                                                .executes(c -> reply(c, p -> ShopManager.buy(p, StringArgumentType.getString(c, "shop"),
                                                        IntegerArgumentType.getInteger(c, "item"), IntegerArgumentType.getInteger(c, "times")))))))))
                .then(Commands.literal("town")
                        .then(Commands.literal("map").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.town.TownLabels::shareWaypoints)))
                        .then(Commands.literal("gear")
                                .then(Commands.literal("buy").then(Commands.argument("index", IntegerArgumentType.integer(0))
                                        .executes(c -> reply(c, p -> TownNpcs.buyGear(p, IntegerArgumentType.getInteger(c, "index"))))))
                                .then(Commands.literal("forge").then(Commands.argument("item", StringArgumentType.greedyString())
                                        .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.GearPath.forge(p, StringArgumentType.getString(c, "item"))))))
                                .then(Commands.literal("alloy").then(Commands.argument("item", StringArgumentType.greedyString())
                                        .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.GearPath.makeAlloy(p, StringArgumentType.getString(c, "item")))))))
                        .then(Commands.literal("cleanse").executes(c -> reply(c, TownNpcs::cleanse)))
                        .then(Commands.literal("curecurse").executes(c -> reply(c, TownNpcs::cureCurse)))
                        .then(Commands.literal("silver").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.enemy.SilverBane::info))
                                .then(Commands.literal("buy").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.enemy.SilverBane::buy))))
                        .then(Commands.literal("reforge").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.npc.Reforge::open))
                                .then(Commands.argument("slot", IntegerArgumentType.integer(0, 40))
                                        .then(Commands.argument("check", IntegerArgumentType.integer(0))
                                                .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.Reforge.page(p, IntegerArgumentType.getInteger(c, "slot"),
                                                        IntegerArgumentType.getInteger(c, "check"))))
                                                .then(Commands.literal("roll").executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.Reforge.roll(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                IntegerArgumentType.getInteger(c, "check")))))
                                                .then(Commands.literal("keep").executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.Reforge.keep(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                IntegerArgumentType.getInteger(c, "check")))))
                                                .then(Commands.literal("raise").executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.Reforge.raise(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                IntegerArgumentType.getInteger(c, "check")))))
                                                .then(Commands.literal("take").then(Commands.argument("offer", IntegerArgumentType.integer(0, 3))
                                                        .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.npc.Reforge.take(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                IntegerArgumentType.getInteger(c, "check"), IntegerArgumentType.getInteger(c, "offer")))))))))
                        .then(Commands.literal("salvage").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.qol.Salvage::open))
                                .then(Commands.literal("all").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.qol.Salvage::salvageAll)))
                                .then(Commands.literal("armor")
                                        .then(Commands.literal("all").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.qol.ArmorSalvage::salvageOutgrown)))
                                        .then(Commands.argument("slot", IntegerArgumentType.integer(0, 35))
                                                .then(Commands.argument("check", IntegerArgumentType.integer(0))
                                                        .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.qol.ArmorSalvage.salvage(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                IntegerArgumentType.getInteger(c, "check"), false)))
                                                        .then(Commands.literal("confirm")
                                                                .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.qol.ArmorSalvage.salvage(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                        IntegerArgumentType.getInteger(c, "check"), true)))))))
                                .then(Commands.argument("slot", IntegerArgumentType.integer(0, 40))
                                        .then(Commands.argument("check", IntegerArgumentType.integer(0))
                                                .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.qol.Salvage.salvage(p, IntegerArgumentType.getInteger(c, "slot"),
                                                        IntegerArgumentType.getInteger(c, "check"), false)))
                                                .then(Commands.literal("confirm")
                                                        .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.qol.Salvage.salvage(p, IntegerArgumentType.getInteger(c, "slot"),
                                                                IntegerArgumentType.getInteger(c, "check"), true)))))))
                        .then(Commands.literal("repair")
                                .then(Commands.literal("hand").executes(c -> reply(c, p -> TownNpcs.repair(p, false))))
                                .then(Commands.literal("armor").executes(c -> reply(c, p -> TownNpcs.repair(p, true)))))
                        .then(Commands.literal("bounty").then(Commands.argument("boss", StringArgumentType.word()).suggests(BOSSES)
                                .executes(c -> reply(c, p -> TownNpcs.claimBounty(p, StringArgumentType.getString(c, "boss"))))))
                        .then(Commands.literal("track")
                                .then(Commands.literal("npc").then(Commands.argument("role", StringArgumentType.word()).suggests(ROLES)
                                        .executes(c -> reply(c, p -> TownNpcs.trackNpc(p, StringArgumentType.getString(c, "role"))))))
                                .then(Commands.literal("place").then(Commands.argument("index", IntegerArgumentType.integer(0, 99))
                                        .executes(c -> reply(c, p -> TownNpcs.trackPlace(p, IntegerArgumentType.getInteger(c, "index"))))))
                                .then(Commands.literal("gate").then(Commands.argument("boss", StringArgumentType.word()).suggests(DUNGEONS)
                                        .executes(c -> reply(c, p -> TownNpcs.trackGate(p, StringArgumentType.getString(c, "boss"))))))))
                .then(Commands.literal("waypoint").then(Commands.literal("clear").executes(c -> reply(c, p -> {
                    boolean had = Waypoints.clear(p);
                    ClientSync.sync(p, true);
                    return Chat.info(had ? "Waypoint cleared." : "You have no waypoint.");
                }))))
                .then(Commands.literal("bestiary").executes(c -> reply(c, p -> { Bestiary.open(p); return Component.empty(); })))
                .then(party("party"))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("town").then(Commands.literal("npcs").executes(c -> {
                            Component msg = TownNpcSpots.placeMissing(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> msg, true);
                            return 1;
                        })))));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
