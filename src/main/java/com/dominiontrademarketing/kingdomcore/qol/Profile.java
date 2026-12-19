package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.bestiary.Bestiary;
import com.dominiontrademarketing.kingdomcore.curse.Curses;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.land.Clans;
import com.dominiontrademarketing.kingdomcore.mount.MountDefinition;
import com.dominiontrademarketing.kingdomcore.mount.Mounts;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.TitleSettings.Collection;
import com.dominiontrademarketing.kingdomcore.rules.TitleSettings.Title;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

/**
 * The Profile tab of the Kingdom menu (/kingdom profile [player]): who you are at a glance, like a character sheet in
 * WoW or a Hypixel SkyBlock /pv page. Your face, level and rank, class, worn title, clan, party, companion, mount and
 * life-time numbers (monsters slain, bosses beaten, deaths, quests, exploring). Friends' profiles open from the
 * "Players online" list, from your clan and party rows, or with /kingdom profile <name>; they don't show coins.
 */
public final class Profile {
    private Profile() {}

    /** Level ranks, the same names as the tab list badges (picked by the person 2026-12-18). */
    /** The level rank name (kingdom_settings/levels.json "ranks"), the same one shown in chat and the tab list. */
    static String rank(int level) {
        return Definitions.levels().rank(level).name();
    }

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    /** Opens {@code who}'s profile for {@code viewer} (the same player for your own). */
    public static Component open(ServerPlayer viewer, ServerPlayer who) {
        ClientSync.openDialog(viewer, build(viewer, who));
        return Component.empty();
    }

    static ClientSync.Dialog build(ServerPlayer viewer, ServerPlayer who) {
        boolean self = viewer.getUUID().equals(who.getUUID());
        Titles.check(who);
        PlayerRecord r = record(who);
        KingdomData data = KingdomData.get(who.server);
        String name = who.getGameProfile().getName();

        ClientSync.Dialog d = new ClientSync.Dialog(name, "minecraft:player_head");
        d.portrait("player:" + who.getUUID());
        if (self) d.tab("profile");
        ClassDefinition cls = r.classId.isEmpty() ? null : Definitions.classes().get(r.classId);
        d.subtitle("Lv " + r.level + " " + rank(r.level) + " · " + (cls == null ? "no class yet" : cls.name()));
        Title worn = r.title.isEmpty() ? null : Definitions.titles().title(r.title);
        d.greet(greeting(who, r, worn, self));

        if (self) {
            d.chip(r.coins + " coins", "info");
            if (r.bank > 0) d.chip(String.format(java.util.Locale.ROOT, "%,d", r.bank) + " banked", "good");
        }
        d.chip("Played " + playTime(who), "info");
        Clan clan = data.clanOf(who.getUUID());
        d.chip(clan == null ? "No clan" : "Clan " + clan.name, clan == null ? "info" : "good");
        if (!r.curse.isEmpty()) d.chip(Curses.title(r.curse), "warn");
        String relic = com.dominiontrademarketing.kingdomcore.relic.Relics.heldName(who);
        if (relic != null) d.chip("✦ " + relic, "good");

        // ---- titles
        d.section("Title");
        int total = Definitions.titles().titles().size();
        String earned = r.titles.size() + " of " + total + " earned";
        if (self) {
            d.action("minecraft:name_tag", worn == null ? "No title worn" : worn.name(),
                    earned + " · click to see them all and change", "kingdom titles");
        } else {
            d.info("minecraft:name_tag", worn == null ? "No title worn" : worn.name(), worn == null ? earned : worn.desc() + " · " + earned);
        }

        // ---- clan
        d.section("Clan");
        if (clan == null) {
            if (self) {
                d.info("minecraft:white_banner", "Not in a clan",
                        "Ask a King for an invite, or beat the Naga and found your own with /kingdom clan create <name>");
            } else {
                d.info("minecraft:white_banner", "Not in a clan", "Free to join one");
                Clan mine = data.clanOf(viewer.getUUID());
                if (mine != null && mine.king.equals(viewer.getUUID())) {
                    d.action("minecraft:writable_book", "Invite " + name + " to " + mine.name, "They get a message to accept",
                            "kingdom clan invite " + name);
                }
            }
        } else {
            boolean king = clan.king.equals(who.getUUID());
            String about = (king ? "King" : "Member") + " · " + KingdomTiers.name(clan.tier) + " · " + clan.members.size()
                    + (clan.members.size() == 1 ? " member" : " members") + (clan.hasHeart() ? "" : " · no Heart yet");
            if (self) d.action("minecraft:white_banner", clan.name, about + " · click for the Kingdom Book", "kingdom clan book");
            else d.info("minecraft:white_banner", clan.name, about);
            if (clan.raidsWon + clan.raidsLost > 0) {
                d.info("minecraft:shield", "Raids", clan.raidsWon + " won · " + clan.raidsLost + " lost");
            }
            mates(d, viewer, who, clan.members, "minecraft:iron_helmet", m -> m.equals(clan.king) ? "King" : "Clan mate");
        }

        // ---- party
        List<UUID> party = PartyManager.members(who.getUUID());
        if (party.size() > 1) {
            d.section("Party");
            mates(d, viewer, who, party, "minecraft:totem_of_undying", m -> "Party mate");
        } else if (!self && !PartyManager.sameParty(viewer.getUUID(), who.getUUID())) {
            d.section("Party");
            d.action("minecraft:totem_of_undying", "Invite " + name + " to your party", "Share kills, quests and XP",
                    "kingdom party invite " + name);
        }

        // ---- adventure numbers
        d.section("Adventure");
        long kills = who.getStats().getValue(Stats.CUSTOM.get(Stats.MOB_KILLS));
        long[] beast = bestiary(who);
        d.info("minecraft:iron_sword", "Monsters slain: " + kills, "Bestiary: " + beast[0] + " of " + beast[1] + " kinds found");
        long bosses = Definitions.dungeons().keySet().stream().filter(r.bossClears::contains).count();
        d.info("minecraft:wither_skeleton_skull", "Bosses beaten: " + bosses + " of " + Definitions.dungeons().size(), bossNames(r));
        int deaths = who.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS));
        d.info("minecraft:skeleton_skull", "Deaths: " + deaths, deaths == 0 ? "Not a scratch yet" : "Every hero falls sometimes");
        d.info("minecraft:writable_book", "Quests done: " + r.completedQuests.size(),
                "World events won " + r.eventsWon + " · Daily Chests " + r.chestsEarned);
        int pages = Definitions.wild().pages().size();
        long found = Definitions.wild().pages().stream().filter(pg -> r.lore.contains(pg.id())).count();
        d.info("minecraft:filled_map", "Explored: " + r.biomes.size() + " biomes",
                "Wild sites " + r.sitesFound + " · journal pages " + found + " of " + pages + " · travel points " + r.travelSpots.size());
        int tiers = 0, maxTiers = 0;
        for (Collection c : Definitions.titles().collections()) {
            tiers += c.tier(r.collected.getOrDefault(c.id(), 0L));
            maxTiers += c.tiers().length;
        }
        d.info("minecraft:chest", "Collections: " + tiers + " of " + maxTiers + " tiers", "Gather bones, ores, logs and trophies for coins");

        // ---- companions and mount
        d.section("Companions and mount");
        String skills = cls == null ? "Pick one from the Class Master in town"
                : r.skillsFor(cls.id()).size() + " of " + cls.skills().size() + " skills learned";
        d.info(cls == null ? "minecraft:iron_sword" : cls.icon(), "Class: " + (cls == null ? "none" : cls.name()), skills);
        CompanionDefinition comp = r.activeCompanion.isEmpty() ? null : Definitions.companions().get(r.activeCompanion);
        d.info("minecraft:bone", comp == null ? "No companion" : "Companion: " + com.dominiontrademarketing.kingdomcore.companion.CompanionManager.nameOf(r, comp),
                comp == null ? (r.companions.isEmpty() ? "Earn one from Tavern quests" : r.companions.size() + " earned, none chosen")
                        : "Lv " + r.companionLevel(comp.id()) + " · " + r.companions.size() + " earned");
        String mountId = Mounts.stable(who).active;
        MountDefinition mount = mountId.isEmpty() ? null : Mounts.get(mountId);
        int mounts = Mounts.stable(who).owned.size();
        d.info("minecraft:saddle", mount == null ? "No mount" : "Mount: " + mount.name(),
                mount == null ? "Get one at the Stablemaster" : mounts + (mounts == 1 ? " mount" : " mounts") + " in the stable");

        // ---- other players
        if (self) {
            List<ServerPlayer> online = new ArrayList<>(who.server.getPlayerList().getPlayers());
            online.removeIf(o -> o.getUUID().equals(who.getUUID()) || o instanceof net.neoforged.neoforge.common.util.FakePlayer);
            d.section("Players online");
            if (online.isEmpty()) d.info("minecraft:player_head", "Nobody else is on", "Friends show here when they join");
            for (ServerPlayer o : online) {
                PlayerRecord or = record(o);
                d.action("minecraft:player_head", o.getGameProfile().getName(), "Lv " + or.level + " " + rank(or.level) + " · click to see their profile",
                        "kingdom profile " + o.getGameProfile().getName());
            }
        } else {
            d.action("minecraft:player_head", "Back to my profile", "", "kingdom profile");
        }
        d.close("Done");
        return d;
    }

    /** One short line under the name: the worn title, then the closest title to earn (your own) or a note. */
    private static String greeting(ServerPlayer who, PlayerRecord r, @Nullable Title worn, boolean self) {
        String head = worn == null ? "" : worn.name() + ". ";
        if (!self) return head + "Lv " + r.level + " in the realm of Valemark.";
        Title best = null;
        double bestPart = -1;
        long[] bestPr = null;
        for (Title t : Definitions.titles().titles()) {
            if (r.titles.contains(t.id())) continue;
            long[] pr = Titles.progress(who, t);
            if (pr[1] <= 1 || pr[0] <= 0) continue;
            double part = (double) pr[0] / pr[1];
            if (part > bestPart) {
                bestPart = part;
                best = t;
                bestPr = pr;
            }
        }
        if (best == null) return head + "Your story in Valemark so far.";
        return head + "Closest title: " + best.name() + " (" + Math.min(bestPr[0], bestPr[1]) + " / " + bestPr[1] + ").";
    }

    /** Rows for clan or party mates: online ones open their profile, offline ones just show. */
    private static void mates(ClientSync.Dialog d, ServerPlayer viewer, ServerPlayer who, java.util.Collection<UUID> members, String icon,
            java.util.function.Function<UUID, String> role) {
        int shown = 0;
        for (UUID m : members) {
            if (m.equals(who.getUUID())) continue;
            if (++shown > 8) {
                d.info(icon, "And " + (members.size() - 9) + " more", "");
                break;
            }
            ServerPlayer on = who.server.getPlayerList().getPlayer(m);
            String n = Clans.nameOf(who.server, m);
            if (on != null && !m.equals(viewer.getUUID())) {
                d.action(icon, n, role.apply(m) + " · Lv " + record(on).level + " · online, click to view", "kingdom profile " + n);
            } else {
                d.info(icon, n, role.apply(m) + (on != null ? " · that's you" : " · offline"));
            }
        }
    }

    /** {kinds of world enemy killed, kinds there are}. */
    private static long[] bestiary(ServerPlayer p) {
        long have = 0, need = 0;
        for (BestiaryEntry e : Definitions.creatures().values()) {
            if (!"enemy".equals(e.category())) continue;
            need++;
            if (Bestiary.kills(p, e) > 0) have++;
        }
        return new long[] {have, need};
    }

    private static String bossNames(PlayerRecord r) {
        List<String> names = new ArrayList<>();
        Definitions.dungeons().forEach((id, def) -> {
            if (r.bossClears.contains(id)) names.add(def.name());
        });
        if (names.isEmpty()) return "The Naga is the first: ask the Tavern Keeper";
        if (names.size() > 4) return String.join(", ", names.subList(0, 4)) + " and " + (names.size() - 4) + " more";
        return String.join(", ", names);
    }

    /** Time played, like "3h 20m" or "12m". */
    static String playTime(ServerPlayer p) {
        long minutes = p.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) / 20 / 60;
        return minutes >= 60 ? (minutes / 60) + "h " + (minutes % 60) + "m" : minutes + "m";
    }

    // ------------------------------------------------------------ self test

    /** The boot check: own and friend's profile build, show the right things, and coins stay private. */
    public static String selfTest(ServerPlayer hero, ServerPlayer friend) {
        List<String> bad = new ArrayList<>();
        if (!rank(1).equals("Wanderer") || !rank(10).equals("Adventurer") || !rank(49).equals("Hero") || !rank(59).equals("Legend") || !rank(80).equals("Mythic")) {
            bad.add("ranks wrong: " + rank(1) + "/" + rank(10) + "/" + rank(49) + "/" + rank(59) + "/" + rank(80));
        }
        PlayerRecord r = record(hero);
        String savedTitle = r.title;
        var before = com.dominiontrademarketing.kingdomcore.network.KingdomPayloads.recorder;
        List<String> sent = new ArrayList<>();
        try {
            com.dominiontrademarketing.kingdomcore.network.KingdomPayloads.recorder = payload -> {
                if (payload instanceof com.dominiontrademarketing.kingdomcore.network.KingdomPayloads.OpenScreen o) sent.add(o.json());
                if (before != null) before.accept(payload);
            };
            open(hero, hero);
            open(hero, friend);
            if (sent.size() != 2) return "FAIL " + sent.size() + " screens sent, expected 2";
            String own = sent.get(0);
            if (!own.contains("\"tab\":\"profile\"")) bad.add("own profile isn't the Profile tab");
            if (!own.contains("player:" + hero.getUUID())) bad.add("no face portrait");
            if (!own.contains(r.coins + " coins")) bad.add("own coins missing");
            for (String part : new String[] {"Title", "Clan", "Adventure", "Monsters slain", "Bosses beaten", "Players online"}) {
                if (!own.contains(part)) bad.add("own profile has no '" + part + "'");
            }
            if (!own.contains("kingdom titles")) bad.add("no way to change title");
            String theirs = sent.get(1);
            if (theirs.contains("\"tab\"")) bad.add("a friend's profile claims the Profile tab");
            if (theirs.contains(record(friend).coins + " coins")) bad.add("a friend's coins are shown");
            if (!theirs.contains("kingdom profile\"")) bad.add("no way back to your own profile");
            if (!theirs.contains(friend.getGameProfile().getName())) bad.add("friend's name missing");
        } catch (RuntimeException e) {
            bad.add("crashed: " + e);
        } finally {
            com.dominiontrademarketing.kingdomcore.network.KingdomPayloads.recorder = before;
            r.title = savedTitle;
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
