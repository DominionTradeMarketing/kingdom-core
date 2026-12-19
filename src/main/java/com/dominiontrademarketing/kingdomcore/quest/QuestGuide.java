package com.dominiontrademarketing.kingdomcore.quest;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.rules.EnemyRings;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;

/**
 * Sorts quests for the quest log so players can tell what matters (play test 2026-12-17: "idk what's important or
 * not"). Like FFXIV's journal (Main Scenario pinned on top, then feature quests, then side and repeatable ones) and
 * WoW's log (collapsible headers, a level/area tag): each quest gets a category, a short "where" line, and one quest is
 * picked as the thing to do next.
 */
public final class QuestGuide {
    private QuestGuide() {}

    /** Categories in the order the quest log shows them. */
    public static final String STORY = "story", BOUNTY = "bounty", REQUEST = "request", COMPANION = "companion",
            MOUNT = "mount", SIDE = "side", DISCOVER = "discover";

    /** "Discover" quests (qol/Tips): hidden until a tip starts them, then a short "go see this NPC" quest. */
    public static boolean discover(QuestDefinition q) {
        return q.id().startsWith("discover_");
    }

    /** Which group a quest sits in: the main story, kill bounties, item requests from town, companions, mounts or side. */
    public static String category(QuestDefinition q) {
        if (StoryChains.place(q.id()) != null) return STORY;
        if (discover(q)) return DISCOVER;
        if (!q.rewardCompanion().isEmpty()) return COMPANION;
        if (q.id().startsWith("stable_")) return MOUNT;
        if (q.repeatable()) {
            boolean allDeliver = !q.objectives().isEmpty();
            for (QuestDefinition.Objective o : q.objectives()) {
                if (o.type() != QuestDefinition.ObjectiveType.DELIVER || !o.hunt().isEmpty()) allDeliver = false;
            }
            return allDeliver ? REQUEST : BOUNTY;
        }
        return SIDE;
    }

    /** The farthest ring the quest sends you to (1-5), 0 if it's all gathering, 9 for a boss dungeon. */
    public static int tier(QuestDefinition q) {
        int tier = 0;
        for (QuestDefinition.Objective o : q.objectives()) {
            if (o.type() == QuestDefinition.ObjectiveType.BOSS) return 9;
            EntityType<?> type = QuestHunt.type(o.hunt());
            EnemySpawns.SpawnInfo info = type == null ? null : EnemySpawns.info(type);
            if (info != null) tier = Math.max(tier, info.tier());
        }
        return tier;
    }

    /** Short "where and when" for the quest log: "600+ blocks out, at night", "Boss dungeon", "Gather or buy". */
    public static String area(QuestDefinition q) {
        int tier = tier(q);
        if (tier == 9) return "Boss dungeon (Travel menu)";
        if (discover(q)) return "In town";
        if (tier == 0) {
            // gathering or buying: where the first item comes from (shop NPC, ore, trees, grazing animals)
            for (QuestDefinition.Objective o : q.objectives()) {
                QuestWhere.Plan plan = QuestWhere.plan(o);
                if (plan != null) return plan.where();
            }
            return "Gather or buy the items";
        }
        boolean night = false, caves = false;
        String depth = "";
        int ring = tier;
        for (QuestDefinition.Objective o : q.objectives()) {
            EntityType<?> type = QuestHunt.type(o.hunt());
            EnemySpawns.SpawnInfo info = type == null ? null : EnemySpawns.info(type);
            if (info == null) continue;
            night |= info.night();
            caves |= info.caves();
            if (info.caves() && info.maxY() <= com.dominiontrademarketing.kingdomcore.rules.DepthLayers.Layer.DEEPROCK.top) {
                // the deep layers are one tier harder, so deep enemies live one ring closer to town
                depth = info.depthHint();
                ring = Math.max(1, Math.min(ring, info.tier() - 1));
            }
        }
        if (!depth.isEmpty()) return EnemyRings.start(ring) + "+ blocks from town, " + depth;
        return EnemyRings.start(tier) + "+ blocks from town" + (caves ? ", in caves" : night ? ", at night" : "");
    }

    /** True when every objective of an active quest is met (same rule as the quest log's "ready"). */
    static boolean ready(ServerPlayer player, QuestDefinition q, int[] counts) {
        if (counts == null) return false;
        for (int i = 0; i < q.objectives().size(); i++) {
            QuestDefinition.Objective o = q.objectives().get(i);
            if (QuestManager.have(player, o, i < counts.length ? counts[i] : 0) < o.count()) return false;
        }
        return true;
    }

    /** The quest to do next and why, or null when there's nothing to take. */
    public record Next(String id, String why) {}

    @Nullable
    public static Next next(ServerPlayer player, PlayerRecord r) {
        // 1. anything finished: hand it in
        for (String id : r.activeQuests.keySet()) {
            QuestDefinition q = Definitions.quests().get(id);
            if (q != null && ready(player, q, r.activeQuests.get(id))) return new Next(id, "Done! Hand it in for the reward.");
        }
        // 2. the main story leads to the big fights and the best rewards
        QuestDefinition story = StoryChains.current(r);
        if (story != null) {
            QuestDefinition.Status st = QuestManager.status(player, r, story);
            if (st == QuestDefinition.Status.ACTIVE || st == QuestDefinition.Status.AVAILABLE)
                return new Next(story.id(), "Main story: it leads to the boss fights and the best rewards.");
        }
        // 3. keep going with something already started
        for (String id : r.activeQuests.keySet()) {
            if (Definitions.quests().containsKey(id)) return new Next(id, "You're on this one already. Keep going.");
        }
        // 4. the closest, best paying quest you can take now
        QuestDefinition best = null;
        for (QuestDefinition q : Definitions.quests().values()) {
            if (QuestManager.status(player, r, q) != QuestDefinition.Status.AVAILABLE || discover(q)) continue;
            if (best == null || tier(q) < tier(best) || (tier(q) == tier(best) && q.rewardCoins() > best.rewardCoins())) best = q;
        }
        return best == null ? null : new Next(best.id(), "Quick and close to town. Good coins for the time.");
    }
}
