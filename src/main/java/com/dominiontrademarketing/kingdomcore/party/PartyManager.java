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

    /** Party screen: who's in it, plus buttons to invite online players, remove members or leave. */
    public static void openScreen(ServerPlayer player, String title, String icon, List<String> intro) {
        ClientSync.Dialog d = new ClientSync.Dialog(title, icon);
        intro.forEach(d::line);
        MinecraftServer server = player.server;
        UUID inviter = pendingInviteFrom(player);
        if (inviter != null) {
            d.line("§b" + nameOf(server, inviter) + "§r invited you to their party.");
            d.button("Join " + nameOf(server, inviter) + "'s party", "kingdom party accept", "Join their party");
            d.button("Turn it down", "kingdom party decline", "");
            d.line("");
        }
        Party party = partyOf(player.getUUID());
        int max = Definitions.town().partySize();
        if (party == null || party.members.size() < 2) {
            d.line("You aren't in a party. A party sees each other's health, shares quest kills when close together, "
                    + "and can't hurt each other. Up to " + max + " players.");
        } else {
            d.line("§6Your party§r (" + party.members.size() + "/" + max + "):");
            for (UUID id : party.members) {
                ServerPlayer m = server.getPlayerList().getPlayer(id);
                d.line(" • " + nameOf(server, id) + (id.equals(party.leader()) ? " §e(leader)" : "") + (m == null ? " §7(offline)" : ""));
            }
        }
        d.line("");
        boolean canInvite = party == null || party.members.size() < max;
        int shown = 0;
        if (canInvite) {
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                if (other == player || realParty(other.getUUID()) != null || shown >= 6) continue;
                d.button("Invite " + other.getGameProfile().getName(), "kingdom party invite " + other.getGameProfile().getName(),
                        "Ask them to join your party");
                shown++;
            }
            if (shown == 0) d.line("§7Nobody else online is free to invite.");
        }
        if (party != null && party.members.size() > 1) {
            if (party.leader().equals(player.getUUID())) {
                for (UUID id : party.members) {
                    if (id.equals(player.getUUID())) continue;
                    String n = nameOf(server, id);
                    d.button("Remove " + n, "kingdom party kick " + n, "Take " + n + " out of the party");
                }
            }
            d.button("Leave party", "kingdom party leave", "");
        }
        d.close("Close");
        ClientSync.openDialog(player, d);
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
                m.addProperty("hp", Math.round(p.getHealth() * 2) / 2.0);
                m.addProperty("max", p.getMaxHealth());
                m.addProperty("dead", p.isDeadOrDying());
                m.addProperty("away", p.level() != player.level());
                m.addProperty("leader", id.equals(party.leader()));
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

    /** When a party member kills a mob, nearby party members also get credit on their kill quests. */
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer killer)) return;
        Party party = partyOf(killer.getUUID());
        if (party == null || party.members.size() < 2) return;
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()).toString();
        int range = Definitions.town().partyShareRange();
        KingdomData data = KingdomData.get(killer.server);
        for (UUID id : party.members) {
            if (id.equals(killer.getUUID())) continue;
            ServerPlayer mate = killer.server.getPlayerList().getPlayer(id);
            if (mate == null || mate.level() != killer.level() || mate.distanceTo(event.getEntity()) > range) continue;
            PlayerRecord record = data.player(id);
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
                MutableComponent msg = Component.literal("Party kill counts for " + String.join(", ", moved)).withStyle(ChatFormatting.AQUA);
                mate.displayClientMessage(msg, true);
            }
        }
    }

    public static void onLogout(ServerPlayer player) {
        INVITES.remove(player.getUUID());
    }
}
