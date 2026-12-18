package com.dominiontrademarketing.kingdomcore.quest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The main story: chains of story quests linked by {@code requires_quest} that end in beating a boss, like
 * venom_tracks → swamp_scout_recon → the_poison_coil → slay_the_naga (play test 2026-12-17: "when is the quest to
 * fight the Naga?", "all it's doing is having me do bounty quests"). Like an RPG's main quest line: it is pinned on
 * top of the tracker and the quest log, shows "Naga story 2/4", and each part starts by itself when the one before
 * it is handed in, so nobody has to walk back to ask for the next one.
 */
public final class StoryChains {
    private StoryChains() {}

    /** One chain: the boss it leads to and its quests in order. */
    public record Chain(String boss, String title, List<String> quests) {
        public int parts() {
            return quests.size();
        }
    }

    /** Where a quest sits in its chain (part counts from 1). */
    public record Place(Chain chain, int part) {
        public String label() {
            return chain.title() + " " + part + "/" + chain.parts();
        }
    }

    private static Map<String, QuestDefinition> builtFrom;
    private static List<Chain> chains = List.of();

    /** All story chains, easiest boss first. Rebuilt when the quest files reload. */
    public static synchronized List<Chain> chains() {
        Map<String, QuestDefinition> quests = Definitions.quests();
        if (quests != builtFrom) {
            chains = build(quests);
            builtFrom = quests;
        }
        return chains;
    }

    static List<Chain> build(Map<String, QuestDefinition> quests) {
        List<Chain> out = new ArrayList<>();
        for (QuestDefinition end : quests.values()) {
            if (end.repeatable()) continue;
            String boss = null;
            for (QuestDefinition.Objective o : end.objectives()) {
                if (o.type() == QuestDefinition.ObjectiveType.BOSS) boss = o.target();
            }
            if (boss == null || end.requiresQuest().isEmpty()) continue;
            List<String> ids = new ArrayList<>();
            QuestDefinition q = end;
            while (q != null && !q.repeatable() && !ids.contains(q.id())) {
                ids.add(q.id());
                q = q.requiresQuest().isEmpty() ? null : quests.get(q.requiresQuest());
                // the boss quest before belongs to the chain before (Lich story starts after "Slay the Naga")
                if (q != null && endsInBoss(q)) break;
            }
            Collections.reverse(ids);
            DungeonDefinition dungeon = Definitions.dungeon(boss);
            String name = dungeon != null ? dungeon.name() : boss;
            out.add(new Chain(boss, name + " story", List.copyOf(ids)));
        }
        out.sort(Comparator.comparingInt((Chain c) -> {
            DungeonDefinition d = Definitions.dungeon(c.boss());
            return d != null ? d.tier() : 99;
        }).thenComparing(Chain::boss));
        return List.copyOf(out);
    }

    static boolean endsInBoss(QuestDefinition q) {
        for (QuestDefinition.Objective o : q.objectives()) {
            if (o.type() == QuestDefinition.ObjectiveType.BOSS) return true;
        }
        return false;
    }

    @Nullable
    public static Place place(String questId) {
        for (Chain c : chains()) {
            int i = c.quests().indexOf(questId);
            if (i >= 0) return new Place(c, i + 1);
        }
        return null;
    }

    /** The first part of the chain the player hasn't finished, or null when it's all done. */
    @Nullable
    public static QuestDefinition nextPart(PlayerRecord r, Chain c) {
        for (String id : c.quests()) {
            if (!r.completedQuests.contains(id)) return Definitions.quests().get(id);
        }
        return null;
    }

    /** The main story part the player should be on now (first chain not yet finished), or null. */
    @Nullable
    public static QuestDefinition current(PlayerRecord r) {
        for (Chain c : chains()) {
            QuestDefinition next = nextPart(r, c);
            if (next == null) continue;
            // a part the player is already on wins (after an admin skip, or a part taken out of order)
            for (String id : c.quests()) {
                if (r.activeQuests.containsKey(id)) return Definitions.quests().get(id);
            }
            return next;
        }
        return null;
    }

    /** The quest that comes after this one in its chain, or null. */
    @Nullable
    public static QuestDefinition after(String questId) {
        Place p = place(questId);
        if (p == null) return null;
        if (p.part() < p.chain().parts()) return Definitions.quests().get(p.chain().quests().get(p.part()));
        // the last part (the boss): the next boss's story starts right after it
        for (Chain c : chains()) {
            QuestDefinition first = Definitions.quests().get(c.quests().get(0));
            if (first != null && questId.equals(first.requiresQuest())) return first;
        }
        return null;
    }

    /**
     * Starts the next part of a chain for the player if they can take it: right after a hand-in, and for players who
     * finished a part before this existed. The first part is still taken at the Tavern (the Getting started path
     * sends players there), so this only continues a story the player has begun.
     */
    public static boolean continueStory(ServerPlayer player, String finishedId) {
        QuestDefinition next = after(finishedId);
        if (next == null) return false;
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (QuestManager.status(player, r, next) != QuestDefinition.Status.AVAILABLE) return false;
        r.activeQuests.put(next.id(), new int[next.objectives().size()]);
        data.setDirty();
        Place p = place(next.id());
        player.sendSystemMessage(Component.literal("📜 " + (p != null ? p.label() : "Story") + ": " + next.name() + " has begun. ")
                .withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal(next.description()).withStyle(ChatFormatting.GRAY)));
        player.playNotifySound(net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN, net.minecraft.sounds.SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    /** Every 2 seconds: keeps each player's story going and finishes kill/boss story parts that are done. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 40 != 13) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (DungeonManager.isInRun(player.getUUID()) || !player.isAlive()) continue;
            PlayerRecord r = KingdomData.get(server).player(player.getUUID());
            for (Chain c : chains()) {
                QuestDefinition next = nextPart(r, c);
                if (next == null || r.activeQuests.containsKey(next.id())) continue;
                int i = c.quests().indexOf(next.id());
                if (i > 0) continueStory(player, c.quests().get(i - 1));
                else if (!next.requiresQuest().isEmpty() && r.completedQuests.contains(next.requiresQuest()))
                    continueStory(player, next.requiresQuest());
            }
            QuestManager.autoComplete(player);
        }
    }
}
