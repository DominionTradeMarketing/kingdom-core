package com.dominiontrademarketing.kingdomcore.command;

import java.util.function.Function;

import com.dominiontrademarketing.kingdomcore.companion.CompanionManager;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.BossGates;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.kingdom.Blueprints;
import com.dominiontrademarketing.kingdomcore.kingdom.Chronicles;
import com.dominiontrademarketing.kingdomcore.kingdom.ClanNpcs;
import com.dominiontrademarketing.kingdomcore.kingdom.Raids;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomBook;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomPlots;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomStations;
import com.dominiontrademarketing.kingdomcore.kingdom.Kingdoms;
import com.dominiontrademarketing.kingdomcore.land.Clans;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.land.ZoneAdmin;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.quest.QuestManager;
import com.dominiontrademarketing.kingdomcore.town.TownBuilder;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /kingdom: everything players click in chat runs through here, so it can also be typed.
 * Admin parts (gates, NPCs, test helpers) need operator level 2.
 */
public final class KingdomCommand {
    private static final SuggestionProvider<CommandSourceStack> DUNGEONS =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.dungeons().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> QUESTS =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.quests().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> CLASSES =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.classes().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> SKILLS = (c, b) -> {
        ServerPlayer p = c.getSource().getPlayer();
        ClassDefinition def = p != null ? Skills.classOf(p) : null;
        return SharedSuggestionProvider.suggest(def == null ? java.util.List.of() : def.skills().stream().map(ClassDefinition.Skill::id).toList(), b);
    };
    private static final SuggestionProvider<CommandSourceStack> CLANS =
            (c, b) -> SharedSuggestionProvider.suggest(KingdomData.get(c.getSource().getServer()).clans().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> ZONES =
            (c, b) -> SharedSuggestionProvider.suggest(KingdomData.get(c.getSource().getServer()).zones().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> MODULES =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.modules().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> THEMES =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.themes().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> BOOK_TABS =
            (c, b) -> SharedSuggestionProvider.suggest(java.util.List.of("build", "buildings", "treasury", "kingdom"), b);
    private static final SuggestionProvider<CommandSourceStack> COMPANIONS =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.companions().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> CLAN_NPCS =
            (c, b) -> SharedSuggestionProvider.suggest(Definitions.clanNpcs().roles().keySet(), b);

    private KingdomCommand() {}

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom")
                .then(Commands.literal("status").executes(c -> reply(c, KingdomCommand::status)))
                .then(classes())
                .then(Commands.literal("coins").executes(c -> reply(c, p -> Chat.info("You have " + KingdomData.get(p.server).player(p.getUUID()).coins + " coins."))))
                .then(Commands.literal("skills")
                        .executes(c -> reply(c, p -> { ClientSync.openSkills(p, true); return Component.empty(); }))
                        .then(Commands.literal("list").executes(c -> reply(c, Skills::tree)))
                        .then(Commands.literal("buy").then(Commands.argument("skill", StringArgumentType.word()).suggests(SKILLS)
                                .executes(c -> reply(c, p -> Skills.buy(p, StringArgumentType.getString(c, "skill"))))))
                        .then(Commands.literal("equip").then(Commands.argument("skill", StringArgumentType.word()).suggests(SKILLS)
                                .then(Commands.argument("key", IntegerArgumentType.integer(1, 4))
                                        .executes(c -> reply(c, p -> Skills.equip(p, StringArgumentType.getString(c, "skill"), IntegerArgumentType.getInteger(c, "key") - 1)))))))
                .then(Commands.literal("guide").executes(c -> reply(c, p -> { ClientSync.openGuide(p); return Component.empty(); })))
                .then(Commands.literal("stronger").executes(c -> reply(c, p -> { com.dominiontrademarketing.kingdomcore.npc.GetStronger.open(p); return Component.empty(); })))
                .then(Commands.literal("starter")
                        .then(Commands.literal("skip").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.quest.StarterPath::skip)))
                        .then(Commands.literal("restart").executes(c -> reply(c, com.dominiontrademarketing.kingdomcore.quest.StarterPath::restart))))
                .then(dungeon())
                .then(clan())
                .then(Commands.literal("land").executes(c -> reply(c, ZoneAdmin::here)))
                .then(Commands.literal("bosses").executes(c -> reply(c, p -> {
                    com.dominiontrademarketing.kingdomcore.quest.BossPath.open(p);
                    return net.minecraft.network.chat.Component.empty();
                })))
                .then(Commands.literal("quest")
                        .then(Commands.literal("accept").then(Commands.argument("id", StringArgumentType.word()).suggests(QUESTS)
                                .executes(c -> reply(c, p -> QuestManager.accept(p, StringArgumentType.getString(c, "id"))))))
                        .then(Commands.literal("turnin").then(Commands.argument("id", StringArgumentType.word()).suggests(QUESTS)
                                .executes(c -> reply(c, p -> QuestManager.turnIn(p, StringArgumentType.getString(c, "id"))))))
                        .then(Commands.literal("abandon").then(Commands.argument("id", StringArgumentType.word()).suggests(QUESTS)
                                .executes(c -> reply(c, p -> QuestManager.abandon(p, StringArgumentType.getString(c, "id")))))))
                .then(Commands.literal("companion")
                        .executes(c -> reply(c, p -> { CompanionManager.openScreen(p); return Component.empty(); }))
                        .then(Commands.literal("summon")
                                .executes(c -> reply(c, p -> CompanionManager.summon(p, "")))
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                        .executes(c -> reply(c, p -> CompanionManager.summon(p, StringArgumentType.getString(c, "id"))))))
                        .then(Commands.literal("dismiss").executes(c -> reply(c, CompanionManager::dismiss)))
                        // the Companions tab: one companion's page, its name and its look
                        .then(Commands.literal("page").then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                .executes(c -> reply(c, p -> { CompanionManager.openPage(p, StringArgumentType.getString(c, "id")); return Component.empty(); }))))
                        .then(Commands.literal("name").then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                .executes(c -> reply(c, p -> Chat.error("Type a name after it, like /kingdom companion name "
                                        + StringArgumentType.getString(c, "id") + " Biscuit")))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(c -> reply(c, p -> CompanionManager.rename(p, StringArgumentType.getString(c, "id"), StringArgumentType.getString(c, "name")))))))
                        .then(Commands.literal("unname").then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                .executes(c -> reply(c, p -> CompanionManager.resetName(p, StringArgumentType.getString(c, "id"))))))
                        .then(Commands.literal("look").then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                .then(Commands.argument("look", StringArgumentType.word())
                                        .suggests((c, b) -> {
                                            var def = Definitions.companions().get(StringArgumentType.getString(c, "id"));
                                            return SharedSuggestionProvider.suggest(def == null ? java.util.List.<String>of() : def.looks().keySet(), b);
                                        })
                                        .executes(c -> reply(c, p -> CompanionManager.look(p, StringArgumentType.getString(c, "id"), StringArgumentType.getString(c, "look"))))))))
                .then(admin()));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> classes() {
        return Commands.literal("class")
                .executes(c -> reply(c, p -> { ClientSync.openSkills(p, true); return Component.empty(); }))
                .then(Commands.literal("choose").then(Commands.argument("id", StringArgumentType.word()).suggests(CLASSES)
                        .executes(c -> reply(c, p -> Skills.choose(p, StringArgumentType.getString(c, "id"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> dungeon() {
        return Commands.literal("dungeon")
                .executes(c -> {
                    var lines = DungeonManager.describeRuns(c.getSource().getServer());
                    if (lines.isEmpty()) c.getSource().sendSuccess(() -> Chat.info("No dungeon fights right now."), false);
                    lines.forEach(l -> c.getSource().sendSuccess(() -> l, false));
                    return lines.size();
                })
                .then(Commands.literal("enter").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                        .then(Commands.literal("public").executes(c -> reply(c, p -> DungeonManager.enter(p, StringArgumentType.getString(c, "id"), true))))
                        .then(Commands.literal("private").executes(c -> reply(c, p -> DungeonManager.enter(p, StringArgumentType.getString(c, "id"), false))))))
                .then(Commands.literal("join").then(Commands.argument("run", IntegerArgumentType.integer(1))
                        .executes(c -> reply(c, p -> DungeonManager.join(p, IntegerArgumentType.getInteger(c, "run"))))))
                .then(Commands.literal("start").executes(c -> reply(c, DungeonManager::startNow)))
                .then(Commands.literal("leave").executes(c -> reply(c, DungeonManager::leave)))
                .then(Commands.literal("rejoin").executes(c -> reply(c, DungeonManager::rejoin)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> clan() {
        return Commands.literal("clan")
                .executes(c -> reply(c, Clans::info))
                .then(Commands.literal("list").executes(c -> server(c, Clans::list)))
                .then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> reply(c, p -> Clans.create(p, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> {
                            ServerPlayer target = EntityArgument.getPlayer(c, "player");
                            return reply(c, p -> Clans.invite(p, target));
                        })))
                .then(Commands.literal("join").then(Commands.argument("clan", StringArgumentType.word()).suggests(CLANS)
                        .executes(c -> reply(c, p -> Clans.join(p, StringArgumentType.getString(c, "clan"))))))
                .then(Commands.literal("leave").executes(c -> reply(c, Clans::leave)))
                .then(Commands.literal("kick").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> reply(c, p -> Clans.kick(p, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("disband").then(Commands.literal("confirm").executes(c -> reply(c, Clans::disband))))
                .then(Commands.literal("start").executes(c -> reply(c, p -> {
                    com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuide.open(p);
                    return Component.empty();
                })))
                .then(Commands.literal("heart")
                        .executes(c -> reply(c, Clans::plantHeart))
                        .then(Commands.literal("pickup").then(Commands.literal("confirm").executes(c -> reply(c, Clans::removeHeart)))))
                .then(Commands.literal("book")
                        .executes(c -> reply(c, p -> { KingdomBook.open(p, "build"); return Component.empty(); }))
                        .then(Commands.argument("tab", StringArgumentType.word()).suggests(BOOK_TABS)
                                .executes(c -> reply(c, p -> { KingdomBook.open(p, StringArgumentType.getString(c, "tab")); return Component.empty(); }))))
                .then(blueprintCommand())
                .then(plotCommand())
                .then(moduleCommand())
                .then(Commands.literal("bank").then(Commands.literal("deposit").then(Commands.argument("amount", IntegerArgumentType.integer(1))
                        .executes(c -> reply(c, p -> Kingdoms.deposit(p, IntegerArgumentType.getInteger(c, "amount")))))))
                .then(stockCommand())
                .then(Commands.literal("theme").then(Commands.argument("theme", StringArgumentType.word()).suggests(THEMES)
                        .executes(c -> reply(c, p -> Kingdoms.unlockTheme(p, StringArgumentType.getString(c, "theme"))))))
                .then(Commands.literal("tierup").executes(c -> reply(c, Kingdoms::tierUp)))
                .then(Commands.literal("crest").then(Commands.argument("crest", StringArgumentType.word())
                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(Kingdoms.CRESTS, b))
                        .executes(c -> reply(c, p -> Kingdoms.setCrest(p, StringArgumentType.getString(c, "crest"))))))
                .then(npcCommand())
                .then(Commands.literal("raid").executes(c -> reply(c, Raids::info)))
                .then(Commands.literal("chronicle")
                        .executes(c -> reply(c, p -> { Chronicles.open(p); return Component.empty(); }))
                        .then(Commands.argument("theme", StringArgumentType.word()).suggests(THEMES)
                                .executes(c -> reply(c, p -> Chronicles.complete(p, StringArgumentType.getString(c, "theme"))))))
                .then(Commands.literal("expedition").then(Commands.argument("boss", StringArgumentType.word()).suggests(DUNGEONS)
                        .executes(c -> reply(c, p -> ClanNpcs.expedition(p, StringArgumentType.getString(c, "boss"))))))
                .then(Commands.literal("drill").executes(c -> reply(c, ClanNpcs::drill)))
                .then(Commands.literal("train")
                        .executes(c -> reply(c, p -> { ClanNpcs.openTraining(p); return Component.empty(); }))
                        .then(Commands.argument("companion", StringArgumentType.word()).suggests(COMPANIONS)
                                .executes(c -> reply(c, p -> ClanNpcs.train(p, StringArgumentType.getString(c, "companion"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> npcCommand() {
        return Commands.literal("npc")
                .executes(c -> reply(c, ClanNpcs::list))
                .then(Commands.literal("hire").then(Commands.argument("role", StringArgumentType.word()).suggests(CLAN_NPCS)
                        .executes(c -> reply(c, p -> ClanNpcs.hire(p, StringArgumentType.getString(c, "role"))))))
                .then(Commands.literal("fire").then(Commands.argument("role", StringArgumentType.word()).suggests(CLAN_NPCS)
                        .executes(c -> reply(c, p -> ClanNpcs.fire(p, StringArgumentType.getString(c, "role"))))))
                .then(Commands.literal("reforge").executes(c -> reply(c, ClanNpcs::reforge)))
                .then(Commands.literal("sell").executes(c -> reply(c, ClanNpcs::sell)))
                .then(Commands.literal("bless").executes(c -> reply(c, ClanNpcs::bless)))
                .then(Commands.literal("travel").then(Commands.argument("where", StringArgumentType.word())
                        .executes(c -> reply(c, p -> ClanNpcs.travel(p, StringArgumentType.getString(c, "where"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> blueprintCommand() {
        return Commands.literal("blueprint").then(Commands.argument("module", StringArgumentType.word()).suggests(MODULES)
                .then(Commands.argument("theme", StringArgumentType.word()).suggests(THEMES)
                        .executes(c -> reply(c, p -> Blueprints.give(p, StringArgumentType.getString(c, "module"), StringArgumentType.getString(c, "theme"))))));
    }

    /** Build or move a building onto a plot of the land, from the Kingdom Book's plot map: plot <i> <j> <rot> build <module> <theme> | move <uid>. */
    private static LiteralArgumentBuilder<CommandSourceStack> plotCommand() {
        return Commands.literal("plot").then(Commands.argument("i", IntegerArgumentType.integer(0, 64))
                .then(Commands.argument("j", IntegerArgumentType.integer(0, 64))
                        .then(Commands.argument("rot", IntegerArgumentType.integer(0, 3))
                                .then(Commands.literal("build").then(Commands.argument("module", StringArgumentType.word()).suggests(MODULES)
                                        .then(Commands.argument("theme", StringArgumentType.word()).suggests(THEMES)
                                                .executes(c -> reply(c, p -> KingdomPlots.build(p, IntegerArgumentType.getInteger(c, "i"),
                                                        IntegerArgumentType.getInteger(c, "j"), IntegerArgumentType.getInteger(c, "rot"),
                                                        StringArgumentType.getString(c, "module"), StringArgumentType.getString(c, "theme"), 0))))))
                                .then(Commands.literal("move").then(Commands.argument("uid", IntegerArgumentType.integer(1))
                                        .executes(c -> reply(c, p -> KingdomPlots.move(p, IntegerArgumentType.getInteger(c, "i"),
                                                IntegerArgumentType.getInteger(c, "j"), IntegerArgumentType.getInteger(c, "rot"),
                                                IntegerArgumentType.getInteger(c, "uid")))))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> moduleCommand() {
        return Commands.literal("module").then(Commands.argument("uid", IntegerArgumentType.integer(1))
                .then(Commands.literal("upgrade").executes(c -> reply(c, p -> Kingdoms.upgrade(p, IntegerArgumentType.getInteger(c, "uid")))))
                .then(Commands.literal("move").executes(c -> reply(c, p -> Blueprints.giveMove(p, IntegerArgumentType.getInteger(c, "uid")))))
                .then(Commands.literal("repair").executes(c -> reply(c, p -> Kingdoms.repair(p, IntegerArgumentType.getInteger(c, "uid")))))
                .then(Commands.literal("demolish").then(Commands.literal("confirm")
                        .executes(c -> reply(c, p -> Kingdoms.demolish(p, IntegerArgumentType.getInteger(c, "uid"))))))
                .then(Commands.literal("theme").then(Commands.argument("theme", StringArgumentType.word()).suggests(THEMES)
                        .executes(c -> reply(c, p -> Kingdoms.retheme(p, IntegerArgumentType.getInteger(c, "uid"), StringArgumentType.getString(c, "theme"))))))
                // crafting stations
                .then(Commands.literal("use").executes(c -> reply(c, p -> {
                    KingdomStations.open(p, IntegerArgumentType.getInteger(c, "uid"));
                    return Component.empty();
                })))
                .then(Commands.literal("craft").then(Commands.argument("recipe", StringArgumentType.word())
                        .executes(c -> reply(c, p -> KingdomStations.craft(p, IntegerArgumentType.getInteger(c, "uid"), StringArgumentType.getString(c, "recipe"), 1)))
                        .then(Commands.argument("times", IntegerArgumentType.integer(1, 64))
                                .executes(c -> reply(c, p -> KingdomStations.craft(p, IntegerArgumentType.getInteger(c, "uid"),
                                        StringArgumentType.getString(c, "recipe"), IntegerArgumentType.getInteger(c, "times")))))))
                .then(Commands.literal("socket").then(Commands.argument("rune", StringArgumentType.word())
                        .executes(c -> reply(c, p -> KingdomStations.socket(p, IntegerArgumentType.getInteger(c, "uid"), StringArgumentType.getString(c, "rune")))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> stockCommand() {
        return Commands.literal("stock")
                .then(Commands.literal("deposit").executes(c -> reply(c, Kingdoms::depositMaterials)))
                .then(Commands.literal("take").then(Commands.argument("item", StringArgumentType.greedyString())
                        .executes(c -> {
                            String[] parts = StringArgumentType.getString(c, "item").trim().split(" ");
                            int count = parts.length > 1 ? parseIntOr(parts[1], 64) : 64;
                            return reply(c, p -> Kingdoms.takeMaterials(p, parts[0], count));
                        })));
    }

    private static int parseIntOr(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** /kingdom admin protect: protected zones nobody can build in or claim. */
    private static LiteralArgumentBuilder<CommandSourceStack> protect() {
        return Commands.literal("protect")
                .executes(c -> server(c, ZoneAdmin::list))
                .then(Commands.literal("list").executes(c -> server(c, ZoneAdmin::list)))
                .then(Commands.literal("here").executes(c -> reply(c, ZoneAdmin::here)))
                .then(Commands.literal("bypass").executes(c -> reply(c, p -> Land.toggleBypass(p)
                        ? Component.literal("Bypass ON: you can edit protected land and kingdoms. Run it again to turn it off.").withStyle(ChatFormatting.YELLOW)
                        : Chat.info("Bypass off."))))
                // Centers on x z like /kingdom admin town placeat.
                .then(Commands.literal("town").then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> server(c, s ->
                                ZoneAdmin.town(s, IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z")))))))
                .then(Commands.literal("add").then(Commands.argument("name", StringArgumentType.word())
                        .then(Commands.literal("radius").then(Commands.argument("blocks", IntegerArgumentType.integer(1, 2000))
                                .executes(c -> {
                                    var src = c.getSource();
                                    var pos = net.minecraft.core.BlockPos.containing(src.getPosition());
                                    String dim = src.getLevel().dimension().location().toString();
                                    Area area = Area.around(dim, pos.getX(), pos.getZ(), IntegerArgumentType.getInteger(c, "blocks"));
                                    return server(c, s -> ZoneAdmin.add(s, dim, StringArgumentType.getString(c, "name"), area));
                                })))
                        .then(Commands.argument("x1", IntegerArgumentType.integer()).then(Commands.argument("z1", IntegerArgumentType.integer())
                                .then(Commands.argument("x2", IntegerArgumentType.integer()).then(Commands.argument("z2", IntegerArgumentType.integer())
                                        .executes(c -> {
                                            String dim = c.getSource().getLevel().dimension().location().toString();
                                            Area area = Area.box(dim, IntegerArgumentType.getInteger(c, "x1"), IntegerArgumentType.getInteger(c, "z1"),
                                                    IntegerArgumentType.getInteger(c, "x2"), IntegerArgumentType.getInteger(c, "z2"));
                                            return server(c, s -> ZoneAdmin.add(s, dim, StringArgumentType.getString(c, "name"), area));
                                        })))))))
                .then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.word()).suggests(ZONES)
                        .executes(c -> server(c, s -> ZoneAdmin.remove(s, StringArgumentType.getString(c, "name"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("admin").requires(s -> s.hasPermission(2))
                .then(protect())
                .then(matesDemo())
                // spin-off classes: unlock or lock one for yourself (testing, or making up for a lost unlock)
                .then(Commands.literal("class")
                        .then(Commands.literal("unlock").then(Commands.argument("id", StringArgumentType.word()).suggests(CLASSES)
                                .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.skills.SpinOffs.adminSet(p, StringArgumentType.getString(c, "id"), true)))))
                        .then(Commands.literal("lock").then(Commands.argument("id", StringArgumentType.word()).suggests(CLASSES)
                                .executes(c -> reply(c, p -> com.dominiontrademarketing.kingdomcore.skills.SpinOffs.adminSet(p, StringArgumentType.getString(c, "id"), false))))))
                .then(Commands.literal("clan").then(Commands.literal("bank").then(Commands.argument("clan", StringArgumentType.word()).suggests(CLANS)
                        .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                .executes(c -> server(c, s -> {
                                    var clan = KingdomData.get(s).clans().get(StringArgumentType.getString(c, "clan").toLowerCase());
                                    if (clan == null) return Chat.error("No such clan.");
                                    clan.bank += IntegerArgumentType.getInteger(c, "amount");
                                    KingdomData.get(s).setDirty();
                                    return Chat.info(clan.name + " bank: " + clan.bank);
                                }))))))
                .then(Commands.literal("clan").then(Commands.literal("settier").then(Commands.argument("clan", StringArgumentType.word()).suggests(CLANS)
                        .then(Commands.argument("tier", IntegerArgumentType.integer(0, KingdomTiers.MAX_TIER))
                                .executes(c -> server(c, s -> Clans.setTier(s, StringArgumentType.getString(c, "clan"), IntegerArgumentType.getInteger(c, "tier"))))))))
                .then(Commands.literal("raid").then(Commands.argument("clan", StringArgumentType.word()).suggests(CLANS)
                        .executes(c -> server(c, s -> Raids.adminStart(s, StringArgumentType.getString(c, "clan"))))))
                .then(Commands.literal("raidstop").executes(c -> server(c, Raids::adminStop)))
                .then(Commands.literal("town")
                        .then(Commands.literal("place")
                                .executes(c -> reply(c, TownBuilder::preview))
                                .then(Commands.literal("confirm").executes(c -> reply(c, TownBuilder::start))))
                        // Works from the server console too: centers the town on x z in the overworld.
                        .then(Commands.literal("placeat").then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> {
                                    Component msg = TownBuilder.startAt(c.getSource(),
                                            IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z"));
                                    c.getSource().sendSuccess(() -> msg, true);
                                    return 1;
                                }))))
                        // Lays the roads, signposts and outskirts places around the placed town again; console too.
                        .then(Commands.literal("outskirts").executes(c -> {
                            Component msg = com.dominiontrademarketing.kingdomcore.town.OutskirtsBuilder.rebuild(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> msg, true);
                            return 1;
                        }))
                        // Re-places one part of the placed town (e.g. "market") from the current tiles; console too.
                        .then(Commands.literal("redo").then(Commands.argument("part", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    TownBuilder.Meta meta = TownBuilder.loadMeta(c.getSource().getServer());
                                    return net.minecraft.commands.SharedSuggestionProvider.suggest(
                                            meta == null ? java.util.List.of() : meta.regions().keySet(), b);
                                })
                                .executes(c -> {
                                    Component msg = TownBuilder.redo(c.getSource().getServer(), StringArgumentType.getString(c, "part"));
                                    c.getSource().sendSuccess(() -> msg, true);
                                    return 1;
                                }))))
                // Biome map around town from the world generator (no chunks generated); tools/worldgen/biomemap.py draws it.
                .then(Commands.literal("biomemap")
                        .executes(c -> server(c, s -> com.dominiontrademarketing.kingdomcore.world.BiomeMap.command(s, 4096, 8)))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(256, 16384))
                                .then(Commands.argument("step", IntegerArgumentType.integer(4, 64))
                                        .executes(c -> server(c, s -> com.dominiontrademarketing.kingdomcore.world.BiomeMap.command(s,
                                                IntegerArgumentType.getInteger(c, "radius"), IntegerArgumentType.getInteger(c, "step")))))))
                // Old land's ravines: how many chunks were checked and holes filled (world/RavineFill).
                .then(Commands.literal("ravines").executes(c -> server(c, s -> com.dominiontrademarketing.kingdomcore.world.RavineFill.status())))
                // Marked cave entrances: the nearest one ("CAVE_ENTRANCE x y z dx dz steps"), built near you if there is none.
                .then(Commands.literal("caves").then(Commands.literal("find").executes(c -> server(c, s -> com.dominiontrademarketing.kingdomcore.world.RavineFill.findEntrance(
                        c.getSource().getLevel(), net.minecraft.core.BlockPos.containing(c.getSource().getPosition())))))
                        // Lights the caves around you now and lays the nearest entrance's lantern trail ("CAVE_LIGHT ...").
                        .then(Commands.literal("light").executes(c -> server(c, s -> net.minecraft.network.chat.Component.literal(
                                com.dominiontrademarketing.kingdomcore.world.CaveLight.lightNear(c.getSource().getLevel(),
                                        net.minecraft.core.BlockPos.containing(c.getSource().getPosition())))))
                                // ... and lay the trail of the entrance whose outside spot is x y z
                                .then(Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> server(c, s -> net.minecraft.network.chat.Component.literal(
                                                com.dominiontrademarketing.kingdomcore.world.CaveLight.lightNow(c.getSource().getLevel(),
                                                        net.minecraft.core.BlockPos.containing(c.getSource().getPosition()),
                                                        new net.minecraft.core.BlockPos(IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "y"),
                                                                IntegerArgumentType.getInteger(c, "z"))))))))))
                        // Closes up the entrance whose outside spot is x y z, as an unwanted old one is ("CAVE_CLOSED ...").
                        .then(Commands.literal("close").then(Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> server(c, s -> net.minecraft.network.chat.Component.literal(
                                        com.dominiontrademarketing.kingdomcore.world.EntranceRestyle.closeAt(c.getSource().getLevel(),
                                                new net.minecraft.core.BlockPos(IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "y"),
                                                        IntegerArgumentType.getInteger(c, "z")))))))))))
                // Boss gate sites: build all missing ones (works from the console), move one, or build one where you stand.
                .then(Commands.literal("gates")
                        .executes(c -> server(c, BossGates::list))
                        .then(Commands.literal("list").executes(c -> server(c, BossGates::list)))
                        .then(Commands.literal("build").executes(c -> server(c, s -> BossGates.buildMissing(s, c.getSource().getPlayer()))))
                        .then(Commands.literal("rebuild").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                                .executes(c -> server(c, s -> BossGates.rebuild(s, StringArgumentType.getString(c, "id"), c.getSource().getPlayer())))))
                        .then(Commands.literal("restyle").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                                .executes(c -> server(c, s -> BossGates.restyle(s, StringArgumentType.getString(c, "id"))))))
                        .then(Commands.literal("here").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                                .executes(c -> reply(c, p -> BossGates.buildHere(p, StringArgumentType.getString(c, "id")))))))
                // Dungeon raids: wake or clear the next hall of your run; "all" clears every hall and puts you in the arena.
                .then(Commands.literal("dungeon").then(Commands.literal("skip")
                        .executes(c -> reply(c, p -> DungeonManager.adminSkip(p, false)))
                        .then(Commands.literal("all").executes(c -> reply(c, p -> DungeonManager.adminSkip(p, true)))))
                        // Give a player a boss clear they missed (works from the server console too).
                        .then(Commands.literal("credit").then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                                        .executes(c -> {
                                            var target = EntityArgument.getPlayer(c, "player");
                                            Component msg = DungeonManager.adminCredit(c.getSource().getServer(), target, StringArgumentType.getString(c, "id"));
                                            c.getSource().sendSuccess(() -> msg, true);
                                            return 1;
                                        })))))
                // Story lock: open a boss fight for a player by skipping its lead-up story parts (console too); "all" = every boss.
                .then(Commands.literal("story").then(Commands.literal("unlock").then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                                .executes(c -> {
                                    var target = EntityArgument.getPlayer(c, "player");
                                    Component msg = com.dominiontrademarketing.kingdomcore.quest.StoryChains.adminUnlock(target, StringArgumentType.getString(c, "id"));
                                    c.getSource().sendSuccess(() -> msg, true);
                                    return 1;
                                })))))
                .then(Commands.literal("setgate").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                        .executes(c -> reply(c, p -> DungeonManager.setGate(p, StringArgumentType.getString(c, "id"))))))
                .then(Commands.literal("removegate").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                        .executes(c -> reply(c, p -> DungeonManager.removeGate(p, StringArgumentType.getString(c, "id"))))))
                .then(Commands.literal("npc")
                        .then(npcSpawn())
                        .then(Commands.literal("remove").executes(c -> reply(c, p ->
                                NpcManager.removeNearest(p) ? Chat.info("NPC removed.") : Chat.error("No NPC within 5 blocks.")))))
                .then(Commands.literal("coins").then(Commands.argument("amount", IntegerArgumentType.integer(1))
                        .executes(c -> reply(c, p -> {
                            com.dominiontrademarketing.kingdomcore.economy.Coins.give(p, IntegerArgumentType.getInteger(c, "amount"), "admin");
                            return Component.empty();
                        }))))
                .then(Commands.literal("class").then(Commands.argument("id", StringArgumentType.word()).suggests(CLASSES)
                        .executes(c -> reply(c, p -> Skills.adminSetClass(p, StringArgumentType.getString(c, "id"))))))
                // Test helper for the Companions tab: give or take a companion without doing its quest.
                .then(Commands.literal("companion")
                        .then(Commands.literal("give").then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                .executes(c -> reply(c, p -> Definitions.companions().containsKey(StringArgumentType.getString(c, "id"))
                                        ? CompanionManager.unlock(p, StringArgumentType.getString(c, "id")) : Chat.error("No such companion.")))))
                        .then(Commands.literal("take").then(Commands.argument("id", StringArgumentType.word()).suggests(COMPANIONS)
                                .executes(c -> reply(c, p -> {
                                    String id = StringArgumentType.getString(c, "id");
                                    CompanionManager.dismiss(p);
                                    return editRecord(p, r -> {
                                        r.companions.remove(id);
                                        r.companionNames.remove(id);
                                        r.companionLooks.remove(id);
                                        if (r.activeCompanion.equals(id)) r.activeCompanion = "";
                                        return true;
                                    }, "Companion taken.");
                                })))))
                // Test helpers for play testing the quest without fighting the boss again.
                .then(Commands.literal("grantclear").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                        .executes(c -> reply(c, p -> editRecord(p, r -> r.bossClears.add(StringArgumentType.getString(c, "id")), "Clear granted.")))))
                .then(Commands.literal("revokeclear").then(Commands.argument("id", StringArgumentType.word()).suggests(DUNGEONS)
                        .executes(c -> reply(c, p -> editRecord(p, r -> r.bossClears.remove(StringArgumentType.getString(c, "id")), "Clear taken away.")))))
                // Forget a fast travel point you found ("gate_hydra"), so it can be found again.
                .then(Commands.literal("forgetspot").then(Commands.argument("id", StringArgumentType.word())
                        .executes(c -> reply(c, p -> editRecord(p, r -> r.travelSpots.remove(StringArgumentType.getString(c, "id")), "Fast travel point forgotten.")))))
                .then(Commands.literal("resetplayer").executes(c -> reply(c, p -> editRecord(p, r -> {
                    r.bossClears.clear();
                    r.companions.clear();
                    r.activeCompanion = "";
                    r.companionOut = false;
                    r.companionReadyAt = 0;
                    r.companionNames.clear();
                    r.companionLooks.clear();
                    r.activeQuests.clear();
                    r.completedQuests.clear();
                    return true;
                }, "Your Kingdom Core progress was reset (class kept)."))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> npcSpawn() {
        LiteralArgumentBuilder<CommandSourceStack> spawn = Commands.literal("spawn");
        for (NpcManager.Role role : NpcManager.Role.values()) {
            spawn.then(Commands.literal(role.id()).executes(c -> reply(c, p -> {
                NpcManager.spawn(p.serverLevel(), p.getX(), p.getY(), p.getZ(), p.getYRot() + 180f, role);
                return Component.literal(role.title() + " placed.").withStyle(ChatFormatting.GREEN);
            })));
        }
        return spawn;
    }

    private static Component editRecord(ServerPlayer player, Function<PlayerRecord, Boolean> edit, String done) {
        KingdomData data = KingdomData.get(player.server);
        edit.apply(data.player(player.getUUID()));
        data.setDirty();
        return Chat.info(done);
    }

    private static Component status(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        ClassDefinition kc = Definitions.classes().get(r.classId);
        MutableComponent msg = Component.literal("Kingdom Core\n").withStyle(ChatFormatting.GOLD);
        msg.append(Chat.info("Class: " + (kc != null ? kc.name() + " (" + r.skillsFor(kc.id()).size() + "/" + kc.skills().size() + " skills)" : "none") + "\n"));
        msg.append(Chat.info("Coins: " + r.coins + "\n"));
        msg.append(Chat.info("Bosses beaten: " + (r.bossClears.isEmpty() ? "none" : String.join(", ", r.bossClears)) + "\n"));
        msg.append(Chat.info("Companions: " + (r.companions.isEmpty() ? "none" : String.join(", ", r.companions))
                + (r.activeCompanion.isEmpty() ? "" : " (active: " + r.activeCompanion + (r.companionOut ? ", out" : "") + ")") + "\n"));
        msg.append(Chat.info("Quests: " + (r.activeQuests.isEmpty() ? "none active" : String.join(", ", r.activeQuests.keySet()))));
        return msg;
    }

    /** Runs {@code action} for any sender, the server console included, and shows its message. */
    /** Play test only: made-up party/clan mates on your own map and HUD (the play test has one real player). */
    private static LiteralArgumentBuilder<CommandSourceStack> matesDemo() {
        return Commands.literal("mates")
                .then(Commands.literal("clear").executes(c -> reply(c, p -> {
                    com.dominiontrademarketing.kingdomcore.party.MatesSync.clearDemo(p);
                    return Chat.info("Made-up mates cleared.");
                })))
                .then(Commands.literal("demo").then(Commands.argument("kind", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(java.util.List.of("party", "clan"), b))
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(c -> matesDemo(c, null))
                                                // the id of an entity that stands in for the mate's body (no lookup: it may not be loaded yet)
                                                .then(Commands.argument("entity", StringArgumentType.word())
                                                        .executes(c -> {
                                                            java.util.UUID id;
                                                            try {
                                                                id = java.util.UUID.fromString(StringArgumentType.getString(c, "entity"));
                                                            } catch (IllegalArgumentException e) {
                                                                c.getSource().sendFailure(Chat.error("Not an entity id (UUID)."));
                                                                return 0;
                                                            }
                                                            return matesDemo(c, id);
                                                        }))))))));
    }

    private static int matesDemo(CommandContext<CommandSourceStack> c, java.util.UUID entity) throws CommandSyntaxException {
        return reply(c, p -> {
            String name = StringArgumentType.getString(c, "name");
            com.dominiontrademarketing.kingdomcore.party.MatesSync.addDemo(p, StringArgumentType.getString(c, "kind"), name,
                    IntegerArgumentType.getInteger(c, "x") + 0.5, IntegerArgumentType.getInteger(c, "y"), IntegerArgumentType.getInteger(c, "z") + 0.5, entity);
            return Chat.info("Made-up mate " + name + " added.");
        });
    }

    private static int server(CommandContext<CommandSourceStack> c, Function<MinecraftServer, Component> action) {
        Component msg = action.apply(c.getSource().getServer());
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    /** Runs {@code action} for the player who sent the command and shows its message. */
    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
