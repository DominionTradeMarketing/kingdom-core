package com.dominiontrademarketing.kingdomcore.bestiary;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.npc.TownRecords;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.Progression;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * The bestiary: every gate boss, rare boss and world enemy, whether you've beaten it, where to find it, how to fight it
 * and what it drops. Opened with N or at the Dungeon Scout.
 */
public final class Bestiary {
    public enum Status {
        BEATEN("Beaten", 0xFF7CFC7C),
        OPEN("Gate open", 0xFFFFD84A),
        LOCKED("Locked", 0xFFB0B0B0),
        COMING("Coming soon", 0xFF808080),
        SLAIN("Slain", 0xFF7CFC7C),
        UNMET("Not slain yet", 0xFFB0B0B0);

        public final String label;
        public final int color;

        Status(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private Bestiary() {}

    /** How many of this creature the player has killed (vanilla kill statistic), or 0. */
    public static int kills(ServerPlayer player, BestiaryEntry entry) {
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(
                net.minecraft.resources.ResourceLocation.tryParse(entry.entity())).orElse(null);
        return type == null ? 0 : player.getStats().getValue(net.minecraft.stats.Stats.ENTITY_KILLED.get(type));
    }

    public static Status status(ServerPlayer player, BestiaryEntry entry) {
        if (!entry.isBoss()) return kills(player, entry) > 0 ? Status.SLAIN : Status.UNMET;
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        if (!entry.dungeon().isEmpty() && r.bossClears.contains(entry.dungeon())) return Status.BEATEN;
        DungeonDefinition dungeon = entry.dungeon().isEmpty() ? null : Definitions.dungeon(entry.dungeon());
        if (dungeon == null || !KingdomData.get(player.server).gates().containsKey(dungeon.id())) return Status.COMING;
        if (!Progression.clearCounts(dungeon.requires(), r.bossClears)) return Status.LOCKED;
        return Status.OPEN;
    }

    public static void open(ServerPlayer player) {
        ClientSync.sync(player, true);
        KingdomData data = KingdomData.get(player.server);
        var claimed = TownRecords.get(player.server).bounties(player.getUUID());
        JsonObject o = new JsonObject();
        JsonArray list = new JsonArray();
        java.util.List<BestiaryEntry> all = new java.util.ArrayList<>(Definitions.bestiary().values());
        all.addAll(Definitions.creatures().values());
        for (BestiaryEntry e : all) {
            Status status = status(player, e);
            JsonObject j = new JsonObject();
            j.addProperty("id", e.id());
            j.addProperty("category", e.category());
            if (e.tier() > 0) j.addProperty("tier", e.tier());
            int kills = e.isBoss() ? 0 : kills(player, e);
            if (kills > 0) j.addProperty("kills", kills);
            j.addProperty("name", e.name());
            j.addProperty("icon", e.icon());
            j.addProperty("status", kills > 1 ? status.label + " ×" + kills : status.label);
            j.addProperty("color", status.color);
            j.addProperty("where", e.where());
            j.addProperty("description", e.description());
            JsonArray tips = new JsonArray();
            e.tips().forEach(tips::add);
            j.add("tips", tips);
            JsonArray drops = new JsonArray();
            e.drops().forEach(drops::add);
            j.add("drops", drops);
            j.addProperty("bounty", e.kingBounty());
            j.addProperty("bountyClaimed", claimed.contains(e.id()));
            DungeonDefinition dungeon = e.dungeon().isEmpty() ? null : Definitions.dungeon(e.dungeon());
            if (dungeon != null) {
                j.addProperty("coins", dungeon.coinReward());
                j.addProperty("tier", dungeon.tier());
                if (!dungeon.requires().isEmpty()) j.addProperty("requires", requiresText(dungeon.requires()));
                GlobalPos gate = data.gates().get(dungeon.id());
                if (gate != null) {
                    String away = com.dominiontrademarketing.kingdomcore.dungeon.BossGates.describe(player.server, gate);
                    j.addProperty("gate", gate.pos().getX() + ", " + gate.pos().getY() + ", " + gate.pos().getZ() + (away.isEmpty() ? "" : ", " + away));
                }
            }
            list.add(j);
        }
        o.add("bosses", list);
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("bestiary", o.toString()));
    }

    /** "naga" or "naga,lich" as boss names. */
    public static String requiresText(String requires) {
        StringBuilder sb = new StringBuilder();
        for (String id : requires.split(",")) {
            id = id.trim();
            if (id.isEmpty()) continue;
            DungeonDefinition d = Definitions.dungeon(id);
            if (sb.length() > 0) sb.append(" and ");
            sb.append(d != null ? d.name() : id);
        }
        return sb.toString();
    }
}
