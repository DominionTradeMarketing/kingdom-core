package com.dominiontrademarketing.kingdomcore.party;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Where your party and clan mates are, sent to each player twice a second (its own small packet, so the HUD sync
 * doesn't resend everything whenever someone walks). Any distance, so the client can show far-away mates on the
 * minimap, the world map and as markers in first person. Only online mates; a party mate who is also in your clan
 * counts as party. Only sent when something changed.
 */
public final class MatesSync {
    /** Ticks between updates (0.5 s). */
    static final int EVERY = 10;

    private static final Map<UUID, String> LAST_SENT = new HashMap<>();
    /** Play test only (op command): made-up mates added to a player's list, by player. */
    private static final Map<UUID, List<JsonObject>> DEMO = new HashMap<>();

    private MatesSync() {}

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % EVERY != 3) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            String json = json(player, server.getPlayerList()::getPlayer).toString();
            if (json.equals(LAST_SENT.get(player.getUUID()))) continue;
            LAST_SENT.put(player.getUUID(), json);
            KingdomPayloads.send(player, new KingdomPayloads.Mates(json));
        }
    }

    public static void forget(UUID player) {
        LAST_SENT.remove(player);
        DEMO.remove(player);
    }

    public static void reset() {
        LAST_SENT.clear();
        DEMO.clear();
    }

    /**
     * The mates list for a player: [{id, name, kind: "party"|"clan", leader, x, y, z, dim, hp (0..1), dead}].
     * {@code online} finds a player by id (the boot check passes its fake players).
     */
    public static JsonArray json(ServerPlayer player, Function<UUID, ServerPlayer> online) {
        Map<UUID, String> kinds = new LinkedHashMap<>();
        UUID self = player.getUUID();
        List<UUID> party = PartyManager.members(self);
        if (party.size() > 1) {
            for (UUID id : party) if (!id.equals(self)) kinds.put(id, "party");
        }
        Clan clan = KingdomData.get(player.server).clanOf(self);
        if (clan != null) {
            for (UUID id : clan.members) if (!id.equals(self)) kinds.putIfAbsent(id, "clan");
        }
        JsonArray out = new JsonArray();
        UUID leader = party.size() > 1 ? party.get(0) : null;
        for (Map.Entry<UUID, String> e : kinds.entrySet()) {
            ServerPlayer p = online.apply(e.getKey());
            if (p == null || p.isSpectator()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("id", p.getUUID().toString());
            o.addProperty("name", p.getGameProfile().getName());
            o.addProperty("kind", e.getValue());
            if (p.getUUID().equals(leader)) o.addProperty("leader", true);
            o.addProperty("x", round(p.getX()));
            o.addProperty("y", round(p.getY()));
            o.addProperty("z", round(p.getZ()));
            o.addProperty("dim", p.level().dimension().location().toString());
            o.addProperty("hp", Math.round(p.getHealth() / Math.max(1f, p.getMaxHealth()) * 20) / 20.0);
            if (p.isDeadOrDying()) o.addProperty("dead", true);
            out.add(o);
        }
        List<JsonObject> demo = DEMO.get(self);
        if (demo != null) demo.forEach(out::add);
        return out;
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    // ------------------------------------------------------------ play test

    /** Adds a made-up mate to a player's list (op command, for the play test, which has one real player). */
    public static void addDemo(ServerPlayer player, String kind, String name, double x, double y, double z, @Nullable UUID entity) {
        JsonObject o = new JsonObject();
        o.addProperty("id", (entity != null ? entity : UUID.nameUUIDFromBytes(("demo-" + name).getBytes())).toString());
        o.addProperty("name", name);
        o.addProperty("kind", "clan".equals(kind) ? "clan" : "party");
        o.addProperty("x", round(x));
        o.addProperty("y", round(y));
        o.addProperty("z", round(z));
        o.addProperty("dim", player.level().dimension().location().toString());
        o.addProperty("hp", 0.75);
        DEMO.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(o);
    }

    public static void clearDemo(ServerPlayer player) {
        DEMO.remove(player.getUUID());
    }
}
