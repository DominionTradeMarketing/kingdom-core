package com.dominiontrademarketing.kingdomcore.quest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestProgress;
import com.dominiontrademarketing.kingdomcore.travel.FastTravel;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * The boss path screen: every boss in order, which ones you've beaten, the one you're working towards, and the steps to
 * reach it (play test 2026-12-18: "It should be really clear what boss you're working towards and the progression").
 * Modeled on Terraria's Boss Checklist (bosses in order, checked off, next one highlighted, how to reach it) and
 * FFXIV's main scenario (one clear line to follow). The Tavern Keeper, the main quest giver, opens it too.
 */
public final class BossPath {
    private BossPath() {}

    /** Bosses in the order they're fought (by tier). */
    public static List<DungeonDefinition> order() {
        List<DungeonDefinition> out = new ArrayList<>(Definitions.dungeons().values());
        out.sort(Comparator.comparingInt(DungeonDefinition::tier).thenComparing(DungeonDefinition::id));
        return out;
    }

    /** The first boss the player hasn't beaten whose boss before it is beaten, or null when all are done. */
    @Nullable
    public static DungeonDefinition current(PlayerRecord r) {
        for (DungeonDefinition d : order()) {
            if (r.bossClears.contains(d.id())) continue;
            if (d.requires().isEmpty() || r.bossClears.contains(d.requires())) return d;
        }
        return null;
    }

    /**
     * The level a boss is meant for: the level of the gear tier that beating it opens (gear_tiers.json), so "ready"
     * means the same thing to the boss path, the HUD and the Blacksmith (Naga 10, Lich 15 ... Snow Queen 45). 0 when no
     * tier names the boss (Act 2 gates: 30 + 2 x tier until their gear exists). A warning, never a lock (person 2026-12-18, fix #10).
     */
    public static int readyLevel(String dungeonId) {
        var ladder = com.dominiontrademarketing.kingdomcore.gear.GearTiers.ladder();
        for (int t = 1; t <= ladder.top(); t++) {
            var tier = ladder.tier(t);
            if (tier != null && tier.boss().equals(dungeonId)) return tier.level();
        }
        // Act 2 gates (tier 9+) until their gear tiers exist: Lv 48, 50 ... 60 (endgame Draft doc; same rule as boss power).
        DungeonDefinition d = Definitions.dungeon(dungeonId);
        if (d != null && d.tier() > 8) return 30 + 2 * d.tier();
        return 0;
    }

    /** The gear tier beating this boss opens, or null. */
    @Nullable
    static com.dominiontrademarketing.kingdomcore.rules.GearLadder.Tier gearTier(String dungeonId) {
        var ladder = com.dominiontrademarketing.kingdomcore.gear.GearTiers.ladder();
        for (int t = 1; t <= ladder.top(); t++) {
            var tier = ladder.tier(t);
            if (tier != null && tier.boss().equals(dungeonId)) return tier;
        }
        return null;
    }

    public static void open(ServerPlayer player) {
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("bosses", json(player).toString()));
    }

    public static JsonObject json(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        DungeonDefinition now = current(r);
        JsonObject o = new JsonObject();
        JsonArray list = new JsonArray();
        List<DungeonDefinition> order = order();
        int beaten = 0;
        for (int i = 0; i < order.size(); i++) {
            DungeonDefinition d = order.get(i);
            boolean done = r.bossClears.contains(d.id());
            if (done) beaten++;
            String state = done ? "beaten" : d == now ? "current" : "locked";
            JsonObject b = new JsonObject();
            b.addProperty("id", d.id());
            b.addProperty("name", d.name());
            b.addProperty("number", i + 1);
            b.addProperty("state", state);
            b.addProperty("icon", icon(d));
            b.addProperty("coins", d.coinReward());
            int ready = readyLevel(d.id());
            if (ready > 0) b.addProperty("ready", ready);
            DungeonDefinition before = d.requires().isEmpty() ? null : Definitions.dungeon(d.requires());
            if (before != null && !done) b.addProperty("needs", "Beat the " + before.name() + " first");
            b.addProperty("where", where(player, data.gates().get(d.id()), d));
            b.add("unlocks", unlocks(d));
            b.add("steps", steps(player, r, d, state));
            JsonObject action = action(player, r, d, state);
            if (action != null) b.add("action", action);
            list.add(b);
        }
        o.addProperty("level", r.level);
        o.add("bosses", list);
        o.addProperty("beaten", beaten);
        if (now != null) o.addProperty("current", now.id());
        return o;
    }

    /** The boss's Twilight Forest trophy, or its bestiary icon. */
    private static String icon(DungeonDefinition d) {
        var b = Definitions.bestiary().values().stream().filter(x -> x.dungeon().equals(d.id())).findFirst();
        if (b.isPresent() && !b.get().icon().isEmpty()) return b.get().icon();
        return "minecraft:wither_skeleton_skull";
    }

    /** "About 400 blocks north-west of town" from the player, or where the gate isn't set up. */
    private static String where(ServerPlayer player, @Nullable GlobalPos gate, DungeonDefinition d) {
        if (gate == null) return "About " + d.gateDistance() + " blocks from town";
        double dx = gate.pos().getX() - player.getX(), dz = gate.pos().getZ() - player.getZ();
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz) / 50.0) * 50;
        String[] dirs = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
        double deg = Math.toDegrees(Math.atan2(-dx, dz)); // 0 = south, 90 = west (Minecraft yaw)
        String dir = dirs[Math.floorMod(Math.round(deg / 45.0), 8)];
        return dist < 60 ? "Right here" : "About " + dist + " blocks " + dir + " of you";
    }

    /** Plain lines of what beating {@code dungeonId} opens up, for the "Unlocked" message on a first clear. */
    public static List<String> unlockLines(String dungeonId) {
        List<String> out = new java.util.ArrayList<>();
        DungeonDefinition d = Definitions.dungeons().get(dungeonId);
        if (d == null) return out;
        for (var e : unlocks(d)) out.add(e.getAsString());
        // also the smaller things (the Bosses tab has no room for them at small screen sizes)
        for (QuestDefinition q : Definitions.quests().values()) {
            if (d.id().equals(q.requiresBoss()) && q.rewardCompanion().isEmpty() && q.giver().equals("quest_board"))
                out.add("New bounty at the Bounty Master: " + q.name().replaceFirst("^[A-Za-z]+: ", ""));
        }
        for (var c : com.dominiontrademarketing.kingdomcore.look.Costumes.named()) {
            if (c.source() == com.dominiontrademarketing.kingdomcore.look.Costumes.Source.BOSS && c.target().equals(d.id()))
                out.add("New costume in your Wardrobe: " + c.name());
        }
        var trip = Definitions.clanNpcs().expedition(d.id());
        if (trip != null) out.add("Clan Guards can go on the " + trip.name() + " expedition");
        return out;
    }

    /** What beating this boss opens up: companions, clan kingdom tiers, the next boss. */
    private static JsonArray unlocks(DungeonDefinition d) {
        JsonArray out = new JsonArray();
        var gear = gearTier(d.id());
        if (gear != null) out.add("Tier " + gear.tier() + " gear (" + gear.name() + ") at the Blacksmith, from Lv " + gear.level());
        for (QuestDefinition q : Definitions.quests().values()) {
            if (!d.id().equals(q.requiresBoss()) || q.rewardCompanion().isEmpty()) continue;
            var c = Definitions.companions().get(q.rewardCompanion());
            out.add((c != null ? c.name() : q.rewardCompanion()) + " can join you (Tavern quest)");
        }
        List<String> tierBosses = Definitions.kingdom().tierBosses();
        for (int t = 0; t < tierBosses.size(); t++) {
            if (!tierBosses.get(t).equals(d.id())) continue;
            out.add(t == 0 ? "Found your clan kingdom"
                    : "Clan kingdom can grow to " + com.dominiontrademarketing.kingdomcore.rules.KingdomTiers.name(t));
        }
        for (DungeonDefinition next : Definitions.dungeons().values()) {
            if (d.id().equals(next.requires())) out.add("The " + next.name() + "'s gate shows on your map");
        }
        return out;
    }

    /** The road to the fight: the story quests leading to it (with progress), then the fight itself. */
    private static JsonArray steps(ServerPlayer player, PlayerRecord r, DungeonDefinition d, String state) {
        JsonArray out = new JsonArray();
        int ready = readyLevel(d.id());
        boolean beaten0 = state.equals("beaten");
        if (ready > 0 && !beaten0) {
            boolean lvlDone = r.level >= ready;
            out.add(step(lvlDone ? "Ready: Lv " + ready + " or higher" : "Get to Lv " + ready + " (you're Lv " + r.level + "): bounties, hunting, mining",
                    lvlDone ? "done" : state.equals("current") ? "now" : "later"));
        }
        StoryChains.Chain chain = null;
        for (StoryChains.Chain c : StoryChains.chains()) if (c.boss().equals(d.id())) chain = c;
        boolean beaten = state.equals("beaten");
        if (chain != null) {
            boolean nowSeen = false;
            for (String id : chain.quests()) {
                QuestDefinition q = Definitions.quests().get(id);
                if (q == null) continue;
                boolean done = beaten || r.completedQuests.contains(id);
                String s = done ? "done" : !nowSeen && state.equals("current") ? "now" : "later";
                if (s.equals("now")) nowSeen = true;
                String text = q.name();
                if (s.equals("now")) text += ": " + progress(player, r, q);
                out.add(step(text, s));
            }
            return out;
        }
        boolean found = r.travelSpots.contains(FastTravel.GATE_PREFIX + d.id());
        out.add(step("Find the " + d.name() + "'s gate (unlocks fast travel)", beaten || found ? "done" : state.equals("current") ? "now" : "later"));
        out.add(step("Defeat the " + d.name() + ". Bring friends!", beaten ? "done" : state.equals("current") && found ? "now" : "later"));
        return out;
    }

    private static JsonObject step(String text, String state) {
        JsonObject s = new JsonObject();
        s.addProperty("text", text);
        s.addProperty("state", state);
        return s;
    }

    /** "Cave spiders slain 2/4", "Not started", "Done! Hand it in". */
    private static String progress(ServerPlayer player, PlayerRecord r, QuestDefinition q) {
        int[] counts = r.activeQuests.get(q.id());
        if (counts == null) return "not started yet";
        if (QuestGuide.ready(player, q, counts)) return "done! Hand it in";
        for (int i = 0; i < q.objectives().size(); i++) {
            QuestDefinition.Objective o = q.objectives().get(i);
            int have = QuestManager.have(player, o, i < counts.length ? counts[i] : 0);
            if (have < o.count()) return o.text() + " " + have + "/" + o.count();
        }
        return "in progress";
    }

    /** The one button for the boss you're working towards: accept the next part, hand it in, or head to the gate. */
    @Nullable
    private static JsonObject action(ServerPlayer player, PlayerRecord r, DungeonDefinition d, String state) {
        if (!state.equals("current")) return null;
        QuestDefinition story = StoryChains.current(r);
        var place = story == null ? null : StoryChains.place(story.id());
        if (place != null && place.chain().boss().equals(d.id())) {
            QuestDefinition.Status st = QuestManager.status(player, r, story);
            if (st == QuestDefinition.Status.AVAILABLE) return action("Start: " + story.name(), "kingdom quest accept " + story.id());
            int[] counts = r.activeQuests.get(story.id());
            if (st == QuestDefinition.Status.ACTIVE && counts != null
                    && QuestManager.canTurnIn(player, story, new QuestProgress(counts)))
                return action("Hand in: " + story.name(), "kingdom quest turnin " + story.id());
            boolean fight = story.objectives().stream().anyMatch(o -> o.type() == QuestDefinition.ObjectiveType.BOSS);
            if (!fight) return action("Track: " + story.name(), "@track " + story.id());
        }
        if (r.travelSpots.contains(FastTravel.GATE_PREFIX + d.id()))
            return action("Fast travel to the gate", "kingdom travel to " + FastTravel.GATE_PREFIX + d.id());
        return action("Show the way to the gate", "kingdom town track gate " + d.id());
    }

    private static JsonObject action(String label, String command) {
        JsonObject a = new JsonObject();
        a.addProperty("label", label);
        a.addProperty("command", command);
        return a;
    }
}
