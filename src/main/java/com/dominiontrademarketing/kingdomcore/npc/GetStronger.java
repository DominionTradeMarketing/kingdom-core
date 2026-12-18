package com.dominiontrademarketing.kingdomcore.npc;

import java.util.Set;

import com.dominiontrademarketing.kingdomcore.bestiary.Bestiary;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.SkillTree;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * "Get stronger": one page (a Kingdom menu tab) that lists every way to grow, who in town does it and where you
 * stand, each row pointing the HUD arrow at that NPC. Like the "ways to get stronger" page of gacha RPGs and the
 * Adventure Guide's suggested content in MMOs: the player never has to guess which system makes them stronger.
 * Order = how much it helps: gear and skills first, then bosses (gear parts), then the rest.
 */
public final class GetStronger {
    private GetStronger() {}

    public static void open(ServerPlayer player) {
        PlayerRecord r = GearPath.record(player);
        ClassDefinition cls = Skills.classOf(player);
        long coins = Coins.balance(player.server, player.getUUID());
        ClientSync.Dialog d = new ClientSync.Dialog("Get stronger", "minecraft:anvil");
        d.tab("stronger");
        d.subtitle("Every way to grow, and who helps");
        d.chip(coins + " coins", "info");
        if (cls != null) d.chip(cls.name(), "info");
        d.line("Earn coins (bounties, mining, bosses), then spend them on gear and skills. Bosses drop the parts for the best gear.");

        d.section("Biggest boosts");
        if (cls == null) {
            d.action("minecraft:iron_sword", "Pick a class · Class Master", "Your class decides your skills and your gear", "kingdom town track npc class_master");
            d.tag("First");
        } else {
            String gear = GearPath.summary(player, cls);
            d.action("minecraft:anvil", "Class gear · Blacksmith", gear + ". Full sets give a bonus", "kingdom town track npc blacksmith");
            if (!GearPath.next(player, cls).isEmpty()) d.tag("Next");
            Set<String> owned = r.skills.getOrDefault(cls.id(), Set.of());
            int cheapest = cheapestSkill(cls, owned);
            String skills = owned.size() + " of " + cls.skills().size() + " skills learned"
                    + (cheapest < 0 ? "" : cheapest == 0 ? " · next one is free" : " · next from " + cheapest + " coins");
            d.action("minecraft:enchanted_book", "Skills · Class Master", skills, "kingdom town track npc class_master");
            if (cheapest >= 0 && cheapest <= coins) d.tag("Ready");
        }
        BestiaryEntry boss = nextBoss(player);
        if (boss != null) {
            d.action("minecraft:dragon_head", "Next boss: " + boss.name(), "Drops gear parts, rolled weapons and a royal bounty from the King",
                    "kingdom town track gate " + boss.dungeon());
        } else {
            d.action("minecraft:dragon_head", "Bosses · Dungeon Scout", "Boss gates, what each drops, and the way there", "kingdom town track npc dungeon_scout");
        }

        d.section("Coins and extras");
        d.action("minecraft:writable_book", "Bounties · Bounty Master", "Repeat hunts for XP and coins", "kingdom town track npc quest_board");
        d.action("minecraft:amethyst_shard", "Mining · Jeweler", "Ores and gems sell for the most coins", "kingdom town track npc jeweler");
        d.action("minecraft:honey_bottle", "Story · Tavern Keeper", "Main quests. They unlock companions who fight beside you ("
                + r.companions.size() + " so far)", "kingdom town track npc tavern");
        d.action("minecraft:experience_bottle", "Level " + r.level, "Levels come from XP and give rewards at milestones", "kingdom level");
        d.action("minecraft:saddle", "Mounts · Stablemaster", "Faster travel. Whistle with Alt+R", "kingdom town track npc stablemaster");
        d.action("minecraft:white_banner", "Clan kingdom · Clan Registrar", "Its Forge makes Naga Steel and other alloys for tier 2 and 3 gear",
                "kingdom town track npc clan_registrar");
        d.after("§8Click a row: the arrow on the right leads you there.");
        d.close("Got it");
        ClientSync.openDialog(player, d);
    }

    /** The cheapest skill the player can learn right now, or -1 if none is open. */
    static int cheapestSkill(ClassDefinition cls, Set<String> owned) {
        var eco = Definitions.economy();
        int best = -1;
        for (ClassDefinition.Skill s : cls.skills()) {
            if (SkillTree.check(cls, owned, s.id(), eco.skillsPerTier()) != SkillTree.BuyCheck.OK) continue;
            int c = SkillTree.cost(cls, owned, s.id(), eco.tierCosts());
            if (best < 0 || c < best) best = c;
        }
        return best;
    }

    /** The first boss gate the player can take on now (open, not beaten), or null. */
    static BestiaryEntry nextBoss(ServerPlayer player) {
        BestiaryEntry best = null;
        for (BestiaryEntry e : Definitions.bestiary().values()) {
            if (!e.isBoss() || Bestiary.status(player, e) != Bestiary.Status.OPEN) continue;
            if (best == null || e.order() < best.order()) best = e;
        }
        return best;
    }

    /** Chat tip after picking a class: where that class's gear is. */
    public static Component classTip(ServerPlayer player, ClassDefinition cls) {
        return Component.literal("Get stronger: the Blacksmith has your " + cls.name() + " gear. ").withStyle(ChatFormatting.YELLOW)
                .append(com.dominiontrademarketing.kingdomcore.util.Chat.button("Show the way", "/kingdom town track npc blacksmith",
                        "Point the arrow at the Blacksmith", ChatFormatting.GOLD));
    }
}
