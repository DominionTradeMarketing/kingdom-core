package com.dominiontrademarketing.kingdomcore.level;

import java.util.function.Function;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.LevelSettings;
import com.dominiontrademarketing.kingdomcore.rules.LevelSettings.Milestone;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** /kingdom level (the Level screen, also a Kingdom menu tab), its power switches, and admin level/XP commands. */
public final class LevelCommands {
    private LevelCommands() {}

    static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom")
                .then(Commands.literal("level")
                        .executes(c -> reply(c, LevelCommands::open))
                        .then(Commands.literal("aura")
                                .then(Commands.literal("on").executes(c -> reply(c, p -> toggle(p, "aura", true))))
                                .then(Commands.literal("off").executes(c -> reply(c, p -> toggle(p, "aura", false)))))
                        .then(Commands.literal("leap")
                                .then(Commands.literal("on").executes(c -> reply(c, p -> toggle(p, "heroic_leap", true))))
                                .then(Commands.literal("off").executes(c -> reply(c, p -> toggle(p, "heroic_leap", false))))))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("level")
                                .then(Commands.argument("level", IntegerArgumentType.integer(1, 500))
                                        .executes(c -> reply(c, p -> setLevel(p, IntegerArgumentType.getInteger(c, "level"))))))
                        .then(Commands.literal("xp")
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1_000_000))
                                        .executes(c -> reply(c, p -> {
                                            int n = IntegerArgumentType.getInteger(c, "amount");
                                            int gained = Levels.addXp(p, n, "admin");
                                            return Chat.info("+" + n + " XP" + (gained > 0 ? ", " + gained + " level(s) up" : "") + ". Level " + Levels.level(p) + ".");
                                        }))))));
    }

    private static int reply(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    /** Sets a level outright (testing): no rewards for the skipped levels, XP into the level reset. */
    static Component setLevel(ServerPlayer p, int level) {
        PlayerRecord r = Levels.record(p);
        r.level = level;
        r.xp = 0;
        KingdomData.get(p.server).setDirty();
        Levels.refreshStats(p);
        p.refreshDisplayName();
        p.refreshTabListName();
        ClientSync.sync(p, true);
        return Chat.info("Level set to " + level + " (no rewards given for skipped levels).");
    }

    static Component toggle(ServerPlayer p, String power, boolean on) {
        PlayerRecord r = Levels.record(p);
        if (on) r.powersOff.remove(power);
        else r.powersOff.add(power);
        KingdomData.get(p.server).setDirty();
        String name = power.equals("aura") ? "Aura" : "Heroic Leap";
        return Chat.info(name + " is " + (on ? "on" : "off") + ".");
    }

    /** The Level screen: level, XP, what levels give, every milestone, where to go and how to earn XP. */
    public static Component open(ServerPlayer p) {
        PlayerRecord r = Levels.record(p);
        LevelSettings s = Levels.settings();
        int lv = r.level;
        ClientSync.Dialog d = new ClientSync.Dialog("Level " + lv, "minecraft:experience_bottle");
        d.tab("level");
        d.subtitle("Every level makes you stronger by itself");
        d.chip("XP " + r.xp + " / " + s.need(lv), "info");
        d.chip("+" + Math.round((s.damageMultiplier(lv) - 1) * 100) + "% damage", "good");
        d.chip("+" + s.bonusHearts(lv) + " hearts", "good");
        d.chip("+" + Math.round(s.speedBonus(lv) * 100) + "% speed", "good");
        Milestone next = s.nextMilestone(lv);
        d.greet(next == null
                ? "Every reward is yours. Past level " + s.statCap() + " you get a coin purse every " + s.postCapEvery() + " levels."
                : "Next reward: " + next.name() + " at level " + next.level() + " (" + (s.total(next.level()) - s.total(lv) - r.xp) + " XP to go).");

        d.section("Where to go");
        int here = p.level().dimension() == Level.OVERWORLD ? EnemySpawns.tierAt(p.server, p.blockPosition()) : -1;
        d.info("minecraft:compass", "Best for you: " + Levels.whereToGo(lv),
                here > 0 ? "You're in tier " + here + " lands now (level " + s.ringLevel(here) + "+)."
                        : "The farther from town, the tougher the enemies and the more XP.");

        d.section("Level rewards");
        for (Milestone m : s.milestones()) {
            boolean got = lv >= m.level();
            String label = m.name();
            String icon = !m.weapon().isEmpty() ? "minecraft:diamond_sword" : !m.power().isEmpty() ? "minecraft:nether_star" : "minecraft:gold_ingot";
            String desc = m.desc() + (m.coins() > 0 ? " · +" + m.coins() + " coins" : "");
            if (got && m.power().equals("aura")) {
                boolean on = !r.powersOff.contains("aura");
                d.action(icon, label, desc + " · click to turn it " + (on ? "off" : "on"), "kingdom level aura " + (on ? "off" : "on"));
            } else if (got && m.power().equals("heroic_leap")) {
                boolean on = !r.powersOff.contains("heroic_leap");
                d.action(icon, label, desc + " · click to turn it " + (on ? "off" : "on"), "kingdom level leap " + (on ? "off" : "on"));
            } else if (got && m.power().equals("second_wind")) {
                long wait = Levels.secondWindWait(p);
                d.info(icon, label, desc + (wait > 0 ? " · ready in " + wait + "s" : " · ready")).tag("\u2714 Lv " + m.level());
            } else if (got) {
                d.info(icon, label, desc).tag("\u2714 Lv " + m.level());
            } else {
                d.locked(icon, label, desc).tag("Lv " + m.level());
            }
        }

        d.section("How to earn XP");
        d.info("minecraft:iron_sword", "Kill monsters", "Tougher ones and ones far from town give more. Party members nearby get the same.");
        d.info("minecraft:wither_skeleton_skull", "Beat bosses", Math.round(s.xp("boss_first", 600)) + " XP the first time, " + Math.round(s.xp("boss_repeat", 200)) + " after · rare world bosses " + Math.round(s.xp("rare_boss", 400)));
        d.info("minecraft:writable_book", "Quests and contracts", "Every quest, bounty and daily contract pays XP and coins");
        d.info("minecraft:filled_map", "Explore", "New biome " + Math.round(s.xp("biome_found", 40)) + " XP · boss gate found " + Math.round(s.xp("gate_found", 75)) + " XP");
        d.info("minecraft:bell", "Events and collections", "Winning an event and every collection tier pay XP");
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }
}
