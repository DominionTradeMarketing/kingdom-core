package com.dominiontrademarketing.kingdomcore.party;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestProgress;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Parties: up to 6 friends (Draft, kingdom_settings/town.json) who see each other's health on the HUD,
 * share quest kills when close together, and can't hurt each other. Parties last until the server restarts.
 */
public final class PartyManager {
    /** How long an invite stays open, in ticks (2 minutes). */
    private static final int INVITE_TICKS = 20 * 120;

    private static final class Party {
        final Set<UUID> members = new LinkedHashSet<>();

        UUID leader() {
            return members.iterator().next();
        }
    }

    private record Invite(Party party, UUID from, long expires) {}

    private static final Map<UUID, Party> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, Invite> INVITES = new HashMap<>();

    private PartyManager() {}

    public static void reset() {
        BY_PLAYER.clear();
        INVITES.clear();
    }

    @Nullable
    private static Party partyOf(UUID player) {
        return BY_PLAYER.get(player);
    }

    /** The player's party if it has at least two members (a lone inviter waiting for answers doesn't count). */
    @Nullable
    private static Party realParty(UUID player) {
        Party p = BY_PLAYER.get(player);
        return p != null && p.members.size() > 1 ? p : null;
    }

    public static boolean inParty(ServerPlayer player) {
        return realParty(player.getUUID()) != null;
    }

    public static boolean sameParty(UUID a, UUID b) {
        Party p = partyOf(a);
        return p != null && p.members.contains(b);
    }

    /** Everyone in the player's party, including them. Just them if they have no party. */
    public static List<UUID> members(UUID player) {
        Party p = partyOf(player);
        return p == null ? List.of(player) : List.copyOf(p.members);
    }

    public static boolean isLeader(ServerPlayer player) {
        Party p = partyOf(player.getUUID());
        return p != null && p.leader().equals(player.getUUID());
    }

    @Nullable
    public static UUID pendingInviteFrom(ServerPlayer player) {
        Invite inv = INVITES.get(player.getUUID());
        if (inv == null) return null;
        if (inv.expires() < player.server.getTickCount() || inv.party().members.isEmpty()) {
            INVITES.remove(player.getUUID());
            return null;
        }
        return inv.from();
    }

    // ------------------------------------------------------------ actions

    public static Component invite(ServerPlayer from, ServerPlayer to) {
        if (from == to) return Chat.error("You can't invite yourself.");
        Party party = partyOf(from.getUUID());
        if (party != null && party.members.contains(to.getUUID())) return Chat.info(to.getGameProfile().getName() + " is already in your party.");
        if (realParty(to.getUUID()) != null) return Chat.error(to.getGameProfile().getName() + " is already in a party.");
        int max = Definitions.town().partySize();
        if (party != null && party.members.size() >= max) return Chat.error("Your party is full (" + max + " players).");
        if (party == null) {
            // A party starts with just the inviter; it only shows once someone joins.
            party = new Party();
            party.members.add(from.getUUID());
            BY_PLAYER.put(from.getUUID(), party);
        }
        INVITES.put(to.getUUID(), new Invite(party, from.getUUID(), from.server.getTickCount() + INVITE_TICKS));
        to.sendSystemMessage(Component.literal(from.getGameProfile().getName() + " invited you to their party. ").withStyle(ChatFormatting.AQUA)
                .append(Chat.button("Join", "/kingdom party accept", "Join their party", ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(Chat.button("No thanks", "/kingdom party decline", "Turn the invite down", ChatFormatting.RED)));
        return Chat.info("Invite sent to " + to.getGameProfile().getName() + ". It lasts 2 minutes.");
    }

    public static Component accept(ServerPlayer player) {
        Invite inv = INVITES.remove(player.getUUID());
        if (inv == null || inv.expires() < player.server.getTickCount()) return Chat.error("You have no party invite right now.");
        if (realParty(player.getUUID()) != null) return Chat.error("Leave your party first.");
        Party party = inv.party();
        Party lone = partyOf(player.getUUID());
        if (lone != null && lone != party) {
            // They had invited others themselves but nobody joined yet: drop that.
            lone.members.remove(player.getUUID());
            BY_PLAYER.remove(player.getUUID());
        }
        if (party.members.isEmpty()) return Chat.error("That party broke up.");
        if (party.members.size() >= Definitions.town().partySize()) return Chat.error("That party is full.");
        party.members.add(player.getUUID());
        BY_PLAYER.put(player.getUUID(), party);
        tell(player.server, party, Component.literal(player.getGameProfile().getName() + " joined the party.").withStyle(ChatFormatting.AQUA));
        return Component.empty();
    }

    public static Component decline(ServerPlayer player) {
        Invite inv = INVITES.remove(player.getUUID());
        if (inv == null) return Chat.info("You have no party invite.");
        ServerPlayer from = player.server.getPlayerList().getPlayer(inv.from());
        if (from != null) from.sendSystemMessage(Chat.info(player.getGameProfile().getName() + " turned down your party invite."));
        dissolveIfAlone(inv.party());
        return Chat.info("Invite declined.");
    }

    public static Component leave(ServerPlayer player) {
        Party party = realParty(player.getUUID());
        if (party == null) return Chat.info("You aren't in a party.");
        party.members.remove(player.getUUID());
        tell(player.server, party, Component.literal(player.getGameProfile().getName() + " left the party.").withStyle(ChatFormatting.AQUA));
        party.members.add(player.getUUID());
        remove(player.server, party, player.getUUID());
        return Chat.info("You left the party.");
    }

    public static Component kick(ServerPlayer leader, String name) {
        Party party = realParty(leader.getUUID());
        if (party == null) return Chat.error("You aren't in a party.");
        if (!party.leader().equals(leader.getUUID())) return Chat.error("Only the party leader can remove people.");
        UUID target = null;
        for (UUID id : party.members) {
            if (name.equalsIgnoreCase(nameOf(leader.server, id))) target = id;
        }
        if (target == null || target.equals(leader.getUUID())) return Chat.error(name + " isn't in your party.");
        remove(leader.server, party, target);
        ServerPlayer kicked = leader.server.getPlayerList().getPlayer(target);
        if (kicked != null) kicked.sendSystemMessage(Chat.info("You were removed from the party."));
        tell(leader.server, party, Component.literal(name + " was removed from the party.").withStyle(ChatFormatting.AQUA));
        return Component.empty();
    }

    private static void remove(MinecraftServer server, Party party, UUID player) {
        party.members.remove(player);
        BY_PLAYER.remove(player);
        dissolveIfAlone(party);
    }

    private static void dissolveIfAlone(Party party) {
        if (party.members.size() > 1) return;
        boolean invitesOut = INVITES.values().stream().anyMatch(i -> i.party() == party);
        if (invitesOut && !party.members.isEmpty()) return;
        for (UUID id : party.members) BY_PLAYER.remove(id);
        party.members.clear();
    }

    private static void tell(MinecraftServer server, Party party, Component msg) {
        for (UUID id : party.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.sendSystemMessage(msg);
        }
    }

    public static String nameOf(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) return p.getGameProfile().getName();
        return server.getProfileCache() == null ? "?" : server.getProfileCache().get(id).map(g -> g.getName()).orElse("?");
    }

    /** Party screen (O key, /kingdom party): who's in it, invite, remove or leave. */
    public static void openScreen(ServerPlayer player, String title, String icon, List<String> intro) {
        ClientSync.Dialog d = new ClientSync.Dialog(title, icon);
        d.tab("party");
        d.subtitle("Play together");
        d.chip("Share XP", "good").chip("Share kill coins", "good").chip("Share quest kills", "good")
                .chip("Within " + Definitions.town().partyShareRange() + " blocks", "info").chip("No friendly fire", "info");
        intro.forEach(d::line);
        partyRows(d, player);
        d.section("Companions");
        var r = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(player.server).player(player.getUUID());
        d.action("minecraft:totem_of_undying", "Companions", r.companions.isEmpty()
                ? "Allies who fight beside you. Your first: the Cleric, after the Naga"
                : "What each one does, and call one (G key)", "kingdom companion");
        d.close("Close");
        ClientSync.openDialog(player, d);
    }

    /** Clan Registrar: one short greeting, status chips, then party and clan actions. */
    public static void openRegistrar(ServerPlayer player, String greeting) {
        MinecraftServer server = player.server;
        KingdomData data = KingdomData.get(server);
        ClientSync.Dialog d = new ClientSync.Dialog("Clan Registrar", "minecraft:writable_book");
        d.subtitle("Parties and clan kingdoms");
        d.greet(greeting);
        Party party = partyOf(player.getUUID());
        boolean inParty = party != null && party.members.size() > 1;
        d.chip(inParty ? "Party: " + party.members.size() + "/" + Definitions.town().partySize() : "Party: none", inParty ? "good" : "info");
        com.dominiontrademarketing.kingdomcore.data.Clan clan = data.clanOf(player.getUUID());
        d.chip(clan == null ? "Clan: none" : "Clan: " + clan.name, clan == null ? "info" : "good");
        boolean naga = clan != null
                ? clan.members.stream().anyMatch(m -> data.player(m).bossClears.contains(com.dominiontrademarketing.kingdomcore.land.Clans.HEART_BOSS))
                : data.player(player.getUUID()).bossClears.contains(com.dominiontrademarketing.kingdomcore.land.Clans.HEART_BOSS);
        d.chip(naga ? "Naga: beaten" : "Naga: not beaten", naga ? "good" : "warn");

        partyRows(d, player);

        d.section("Clan kingdom");
        if (clan == null) {
            String invite = com.dominiontrademarketing.kingdomcore.land.Clans.pendingInvite(player.getUUID());
            if (invite != null && data.clans().containsKey(invite)) {
                d.action("minecraft:white_banner", "Join clan " + data.clans().get(invite).name, "You were invited", "kingdom clan join " + invite);
            }
            d.action("minecraft:writable_book", "Start a clan", "Type a name in chat (3-16 letters). Free", "kingdom clan create ");
            d.locked("minecraft:lodestone", "Found a kingdom", "Start a clan first");
        } else {
            boolean king = clan.king.equals(player.getUUID());
            d.action("minecraft:white_banner", "Clan info", clan.members.size() + " member" + (clan.members.size() == 1 ? "" : "s")
                    + ", " + com.dominiontrademarketing.kingdomcore.rules.KingdomTiers.name(clan.tier), "kingdom clan");
            if (clan.hasHeart()) {
                d.action("minecraft:book", "Open the Kingdom Book", "Build, upgrade and manage (I key)", "kingdom clan book");
            } else if (!naga) {
                d.locked("minecraft:lodestone", "Found a kingdom", "Beat the Naga first (any clan member)");
            } else if (!king) {
                d.locked("minecraft:lodestone", "Found a kingdom", "Only your King can plant the Heart");
            } else {
                d.action("minecraft:lodestone", "Found a kingdom here", "Plants your Heart where you stand. Not in town", "kingdom clan heart");
            }
            if (king) {
                int shown = 0;
                for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                    if (other == player || data.clanOf(other.getUUID()) != null || shown >= 4) continue;
                    String n = other.getGameProfile().getName();
                    d.action("minecraft:paper", "Invite " + n + " to the clan", "They get a Join button in chat", "kingdom clan invite " + n);
                    shown++;
                }
            } else {
                d.action("minecraft:barrier", "Leave clan", "You can join another later", "kingdom clan leave");
            }
        }
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    /** Party section: pending invite, members, invite buttons, leave. */
    private static void partyRows(ClientSync.Dialog d, ServerPlayer player) {
        MinecraftServer server = player.server;
        d.section("Party");
        for (var req : com.dominiontrademarketing.kingdomcore.travel.TeleportRequests.requestsTo(player)) {
            String n = nameOf(server, req.asker());
            d.action("minecraft:ender_pearl", req.here() ? "Teleport to " + n : "Let " + n + " teleport to you",
                    n + " asked. Accept", "tpaccept " + n);
            d.action("minecraft:barrier", "Say no to " + n, "", "tpdeny " + n);
        }
        UUID inviter = pendingInviteFrom(player);
        if (inviter != null) {
            d.action("minecraft:emerald", "Join " + nameOf(server, inviter) + "'s party", "They invited you", "kingdom party accept");
            d.action("minecraft:barrier", "Turn it down", "", "kingdom party decline");
        }
        Party party = partyOf(player.getUUID());
        int max = Definitions.town().partySize();
        if (party != null && party.members.size() > 1) {
            List<String> names = new ArrayList<>();
            for (UUID id : party.members) {
                ServerPlayer m = server.getPlayerList().getPlayer(id);
                names.add(nameOf(server, id) + (id.equals(party.leader()) ? " (leader)" : "") + (m == null ? " (offline)" : ""));
            }
            d.line("In your party: " + String.join(", ", names));
            for (UUID id : party.members) {
                ServerPlayer m = server.getPlayerList().getPlayer(id);
                if (m == null || id.equals(player.getUUID())) continue;
                d.action("minecraft:ender_pearl", "Teleport to " + nameOf(server, id), "They get Accept/Deny in chat. Free", "tpa " + nameOf(server, id));
            }
        }
        boolean canInvite = party == null || party.members.size() < max;
        int shown = 0;
        if (canInvite) {
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                if (other == player || realParty(other.getUUID()) != null || shown >= 6) continue;
                String n = other.getGameProfile().getName();
                d.action("minecraft:totem_of_undying", "Invite " + n + " to a party", "Shared health bars and quest kills", "kingdom party invite " + n);
                shown++;
            }
            if (shown == 0 && (party == null || party.members.size() < 2)) {
                d.locked("minecraft:totem_of_undying", "Create a party", "Nobody else online is free to invite");
            }
        }
        if (party != null && party.members.size() > 1) {
            if (party.leader().equals(player.getUUID())) {
                for (UUID id : party.members) {
                    if (id.equals(player.getUUID())) continue;
                    String n = nameOf(server, id);
                    d.action("minecraft:iron_sword", "Remove " + n, "Take them out of the party", "kingdom party kick " + n);
                }
            }
            d.action("minecraft:barrier", "Leave party", "", "kingdom party leave");
        }
    }

    // ------------------------------------------------------------ HUD

    /** Other party members' health for the HUD. Empty if not in a party. */
    public static JsonArray hud(ServerPlayer player) {
        JsonArray out = new JsonArray();
        Party party = partyOf(player.getUUID());
        if (party == null || party.members.size() < 2) return out;
        for (UUID id : party.members) {
            if (id.equals(player.getUUID())) continue;
            JsonObject m = new JsonObject();
            m.addProperty("name", nameOf(player.server, id));
            ServerPlayer p = player.server.getPlayerList().getPlayer(id);
            if (p == null) {
                m.addProperty("offline", true);
            } else {
                m.addProperty("hp", Math.min(p.getMaxHealth(), Math.round(p.getHealth() * 2) / 2.0));
                m.addProperty("max", p.getMaxHealth());
                // a fallen fighter watching their raid as a spirit is down too, not at full health
                m.addProperty("dead", p.isDeadOrDying() || com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager.isSpirit(p));
                m.addProperty("away", p.level() != player.level());
                m.addProperty("leader", id.equals(party.leader()));
                m.addProperty("lv", com.dominiontrademarketing.kingdomcore.level.Levels.level(p));
            }
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------ events

    /** Party members can't hurt each other (melee, arrows or spells). */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer target)) return;
        UUID attacker = null;
        if (event.getSource().getEntity() instanceof ServerPlayer p) attacker = p.getUUID();
        else if (event.getSource().getEntity() instanceof CompanionEntity c && c.owner() != null) attacker = c.owner().getUUID();
        if (attacker != null && !attacker.equals(target.getUUID()) && sameParty(attacker, target.getUUID())) event.setCanceled(true);
    }

    /**
     * When a party member (or their companion) kills a mob, party members near it share the kill: it counts for their
     * kill quests, and they get XP and kill coins (town.json party_xp_share / party_coin_share; the killer keeps theirs).
     */
    public static void onLivingDeath(LivingDeathEvent event) {
        ServerPlayer killer = null;
        if (event.getSource().getEntity() instanceof ServerPlayer p) killer = p;
        else if (event.getSource().getEntity() instanceof CompanionEntity c) killer = c.owner();
        if (killer == null || event.getEntity() instanceof net.minecraft.world.entity.player.Player) return;
        Party party = partyOf(killer.getUUID());
        if (party == null || party.members.size() < 2) return;
        LivingEntity dead = event.getEntity();
        int range = Definitions.town().partyShareRange();
        for (UUID id : party.members) {
            if (id.equals(killer.getUUID())) continue;
            ServerPlayer mate = killer.server.getPlayerList().getPlayer(id);
            if (mate == null || mate.isDeadOrDying() || mate.level() != dead.level() || mate.distanceTo(dead) > range) continue;
            shareKill(killer, dead, mate);
        }
    }

    /** Gives {@code mate} their share of {@code killer}'s kill: quest kill credit, XP and coins, with one action bar line. */
    public static void shareKill(ServerPlayer killer, LivingEntity dead, ServerPlayer mate) {
        var town = Definitions.town();
        int baseXp = dead.level() instanceof net.minecraft.server.level.ServerLevel sl ? dead.getExperienceReward(sl, killer) : 0;
        int xp = (int) Math.round(baseXp * town.partyXpShare());
        int coins = (int) Math.round(com.dominiontrademarketing.kingdomcore.economy.Coins.killReward(dead, killer) * town.partyCoinShare());
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString();
        KingdomData data = KingdomData.get(killer.server);
        PlayerRecord record = data.player(mate.getUUID());
        List<String> moved = new ArrayList<>();
        for (Map.Entry<String, int[]> e : record.activeQuests.entrySet()) {
            QuestDefinition quest = Definitions.quests().get(e.getKey());
            if (quest == null) continue;
            QuestProgress progress = new QuestProgress(e.getValue());
            if (progress.recordKill(quest, entityId)) {
                e.setValue(progress.counts());
                moved.add(quest.name());
            }
        }
        if (!moved.isEmpty()) {
            data.setDirty();
            com.dominiontrademarketing.kingdomcore.quest.QuestManager.autoComplete(mate);
        }
        if (xp > 0) mate.giveExperiencePoints(xp);
        if (coins > 0) com.dominiontrademarketing.kingdomcore.economy.Coins.give(mate, coins, null);
        List<String> got = new ArrayList<>();
        if (xp > 0) got.add("+" + xp + " XP");
        if (coins > 0) got.add("+" + coins + " coin" + (coins == 1 ? "" : "s"));
        if (!moved.isEmpty()) got.add("counts for " + String.join(", ", moved));
        if (!got.isEmpty()) {
            MutableComponent msg = Component.literal("Party kill (" + killer.getGameProfile().getName() + "): " + String.join(" · ", got))
                    .withStyle(ChatFormatting.AQUA);
            mate.displayClientMessage(msg, true);
        }
    }

    /** On login with friends online: one line on how to team up, for both sides. */
    public static void onLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || realParty(player.getUUID()) != null) return;
        List<ServerPlayer> free = new ArrayList<>();
        for (ServerPlayer other : player.server.getPlayerList().getPlayers()) {
            if (other != player && realParty(other.getUUID()) == null) free.add(other);
        }
        if (free.isEmpty()) return;
        player.sendSystemMessage(Component.literal("Friends online? Team up to share XP, coins and quest kills: ").withStyle(ChatFormatting.AQUA)
                .append(Chat.button("Party (O)", "/kingdom party", "Open the party screen", ChatFormatting.GREEN)));
        for (ServerPlayer other : free) {
            other.sendSystemMessage(Component.literal(player.getGameProfile().getName() + " joined. ").withStyle(ChatFormatting.AQUA)
                    .append(Chat.button("Invite to party", "/kingdom party invite " + player.getGameProfile().getName(), "Share XP, coins and quest kills", ChatFormatting.GREEN))
                    .append(Component.literal(" "))
                    .append(Chat.button("Teleport to them", "/tpa " + player.getGameProfile().getName(), "Ask to teleport to them (/tpa). Free", ChatFormatting.LIGHT_PURPLE)));
        }
    }

    public static void onLogout(ServerPlayer player) {
        INVITES.remove(player.getUUID());
    }
}
