package com.dominiontrademarketing.kingdomcore.quest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.companion.CompanionManager;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestProgress;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Quests from town NPCs: Tavern Keeper companion quests and Bounty Master bounties. Quest content is in data/kingdom_core/kingdom_quests.
 */
public final class QuestManager {
    private QuestManager() {}

    /** Most bounties a player can have at once from the Bounty Master. */
    public static final int MAX_BOUNTIES = 3;

    public static long now(ServerPlayer player) {
        return player.server.overworld().getGameTime();
    }

    public static QuestDefinition.Status status(ServerPlayer player, PlayerRecord record, QuestDefinition quest) {
        return quest.status(record.activeQuests.containsKey(quest.id()), record.completedQuests, record.bossClears,
                record.questReadyAt.getOrDefault(quest.id(), 0L), now(player));
    }

    /** Progress on one objective, capped at its count. {@code kills} is the saved count for kill objectives. */
    public static int have(ServerPlayer player, QuestDefinition.Objective o, int kills) {
        int have = switch (o.type()) {
            case KILL -> kills;
            case DELIVER -> countItem(player, o.target());
            case BOSS -> KingdomData.get(player.server).player(player.getUUID()).bossClears.contains(o.target()) ? 1 : 0;
        };
        return Math.min(have, o.count());
    }

    public static boolean canTurnIn(ServerPlayer player, QuestDefinition quest, QuestProgress progress) {
        java.util.Set<String> clears = KingdomData.get(player.server).player(player.getUUID()).bossClears;
        return progress.canTurnIn(quest, id -> countItem(player, id), clears::contains);
    }

    /** Opens an NPC's quest screen: quests to take or hand in (and, at the tavern, companions to call). */
    public static void talk(ServerPlayer player, NpcManager.Role role) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        boolean board = role == NpcManager.Role.QUEST_BOARD;
        if (board) {
            openBoard(player);
            return;
        }
        ClientSync.Dialog d = new ClientSync.Dialog(role.title(), role == NpcManager.Role.TAVERN ? "minecraft:honey_bottle" : role.icon());
        d.subtitle(role == NpcManager.Role.TAVERN ? "Story quests and companions" : role.job());
        d.greet(com.dominiontrademarketing.kingdomcore.npc.TownNpcs.greeting(role, player));
        long now = now(player);
        int ready = 0, active = 0;
        boolean sectioned = false;

        for (QuestDefinition quest : Definitions.quests().values()) {
            if (!quest.giver().equals(role.id())) continue;
            QuestDefinition.Status st = status(player, record, quest);
            if (st == QuestDefinition.Status.DONE) continue;
            if (st == QuestDefinition.Status.LOCKED && !quest.requiresQuest().isEmpty()
                    && !record.activeQuests.containsKey(quest.requiresQuest())
                    && !record.completedQuests.contains(quest.requiresQuest())) continue;
            if (!sectioned) { d.section("Quests"); sectioned = true; }
            switch (st) {
                case LOCKED -> d.locked("minecraft:book", quest.name(), capital(lockedReason(quest)));
                case COOLDOWN -> {
                    long mins = Math.max(1, (record.questReadyAt.getOrDefault(quest.id(), 0L) - now + 1199) / 1200);
                    d.locked("minecraft:clock", quest.name(), "Done. Back in " + mins + " min");
                }
                case AVAILABLE -> d.action("minecraft:writable_book", "Accept: " + quest.name(),
                        firstObjective(quest, new QuestProgress(quest.objectives().size()), player) + " · " + rewardShort(quest),
                        "kingdom quest accept " + quest.id());
                case ACTIVE -> {
                    QuestProgress progress = new QuestProgress(record.activeQuests.get(quest.id()));
                    if (canTurnIn(player, quest, progress)) {
                        ready++;
                        d.action("minecraft:emerald", "Turn in: " + quest.name(), "Ready! " + rewardShort(quest), "kingdom quest turnin " + quest.id());
                    } else {
                        active++;
                        d.info("minecraft:compass", quest.name(), firstObjective(quest, progress, player)).tag("Active");
                    }
                }
                default -> { }
            }
        }
        if (ready > 0) d.chip(ready + " ready to turn in", "good");
        if (active > 0) d.chip(active + " in progress", "info");

        if (role == NpcManager.Role.TAVERN && !record.companions.isEmpty()) {
            d.section("Companions (G to call)");
            for (String id : record.companions) {
                CompanionDefinition def = Definitions.companions().get(id);
                String name = def != null ? def.name() : id;
                d.action("minecraft:lead", "Call " + name, "Fights beside you", "kingdom companion summon " + id);
            }
            d.action("minecraft:barrier", "Dismiss companion", "Sends them back to the tavern", "kingdom companion dismiss");
        }
        if (!sectioned && record.companions.isEmpty()) d.line("No work for you today. Check the Bounty Board in the market.");
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    /** The first unfinished objective with its count, like "Kill Naga scouts 2/5". */
    private static String firstObjective(QuestDefinition quest, QuestProgress progress, ServerPlayer player) {
        for (int i = 0; i < quest.objectives().size(); i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            int have = have(player, o, progress.count(i));
            if (have < o.count()) return o.text() + " " + have + "/" + o.count();
        }
        return quest.objectives().isEmpty() ? "" : "All done";
    }

    /** "40 coins + Brann joins you". */
    private static String rewardShort(QuestDefinition quest) {
        StringBuilder sb = new StringBuilder();
        if (quest.rewardCoins() > 0) sb.append(quest.rewardCoins()).append(" coins");
        if (!quest.rewardCompanion().isEmpty()) {
            CompanionDefinition c = Definitions.companions().get(quest.rewardCompanion());
            if (sb.length() > 0) sb.append(" + ");
            sb.append(c != null ? c.name() : quest.rewardCompanion()).append(" joins you");
        }
        return sb.toString();
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * The Bounty Board screen: one card per bounty with its status and a single action
     * (Accept, Turn in, or why it can't be taken). Ready to hand in first, then active, open, resting, locked.
     */
    public static void openBoard(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        long now = now(player);
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        long held = record.activeQuests.keySet().stream()
                .map(id -> Definitions.quests().get(id)).filter(q -> q != null && q.repeatable()).count();
        o.addProperty("held", held);
        o.addProperty("max", MAX_BOUNTIES);
        java.util.List<com.google.gson.JsonObject> cards = new java.util.ArrayList<>();
        for (QuestDefinition quest : Definitions.quests().values()) {
            if (!quest.giver().equals(NpcManager.Role.QUEST_BOARD.id())) continue;
            QuestDefinition.Status st = status(player, record, quest);
            if (st == QuestDefinition.Status.DONE) continue;
            if (st == QuestDefinition.Status.LOCKED && !quest.requiresQuest().isEmpty()
                    && !record.completedQuests.contains(quest.requiresQuest()) && !record.activeQuests.containsKey(quest.requiresQuest())) continue;
            com.google.gson.JsonObject c = new com.google.gson.JsonObject();
            c.addProperty("id", quest.id());
            c.addProperty("name", quest.name());
            c.addProperty("description", quest.description());
            c.addProperty("coins", quest.rewardCoins());
            if (!quest.rewardCompanion().isEmpty()) {
                CompanionDefinition comp = Definitions.companions().get(quest.rewardCompanion());
                c.addProperty("companion", comp != null ? comp.name() : quest.rewardCompanion());
            }
            QuestProgress progress = new QuestProgress(st == QuestDefinition.Status.ACTIVE
                    ? record.activeQuests.get(quest.id()) : new int[quest.objectives().size()]);
            com.google.gson.JsonArray objs = new com.google.gson.JsonArray();
            for (int i = 0; i < quest.objectives().size(); i++) {
                QuestDefinition.Objective ob = quest.objectives().get(i);
                com.google.gson.JsonObject j = new com.google.gson.JsonObject();
                j.addProperty("text", ob.text());
                j.addProperty("have", st == QuestDefinition.Status.ACTIVE ? Math.min(have(player, ob, progress.count(i)), ob.count()) : 0);
                j.addProperty("count", ob.count());
                objs.add(j);
            }
            c.add("objectives", objs);
            String state;
            int order;
            switch (st) {
                case ACTIVE -> {
                    boolean ready = canTurnIn(player, quest, progress);
                    state = ready ? "ready" : "active";
                    order = ready ? 0 : 1;
                }
                case AVAILABLE -> {
                    state = quest.repeatable() && held >= MAX_BOUNTIES ? "full" : "open";
                    order = 2;
                }
                case COOLDOWN -> {
                    state = "resting";
                    order = 3;
                    c.addProperty("minutes", Math.max(1, (record.questReadyAt.getOrDefault(quest.id(), 0L) - now + 1199) / 1200));
                }
                default -> {
                    state = "locked";
                    order = 4;
                    c.addProperty("locked", lockedReason(quest));
                }
            }
            c.addProperty("state", state);
            c.addProperty("order", order);
            cards.add(c);
        }
        cards.sort(java.util.Comparator.comparingInt(c -> c.get("order").getAsInt()));
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        cards.forEach(arr::add);
        o.add("bounties", arr);
        com.dominiontrademarketing.kingdomcore.network.KingdomPayloads.send(player,
                new com.dominiontrademarketing.kingdomcore.network.KingdomPayloads.OpenScreen("board", o.toString()));
    }

    /** After a board action, show the board again so the player sees what changed. */
    private static void refreshBoard(ServerPlayer player, QuestDefinition quest) {
        if (giverRole(quest) == NpcManager.Role.QUEST_BOARD && NpcManager.isNear(player, NpcManager.Role.QUEST_BOARD)) openBoard(player);
    }

    /** Why a locked quest can't be taken yet, like "beat the Naga first". */
    public static String lockedReason(QuestDefinition quest) {
        if (!quest.requiresQuest().isEmpty()) {
            QuestDefinition before = Definitions.quests().get(quest.requiresQuest());
            return "finish " + (before != null ? before.name() : quest.requiresQuest()) + " first";
        }
        DungeonDefinition boss = Definitions.dungeon(quest.requiresBoss());
        return "beat the " + (boss != null ? boss.name() : quest.requiresBoss()) + " first";
    }

    private static MutableComponent questSummary(QuestDefinition quest, QuestProgress progress, ServerPlayer player) {
        MutableComponent text = Component.literal(quest.name() + ": ").withStyle(ChatFormatting.YELLOW);
        for (int i = 0; i < quest.objectives().size(); i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            int have = have(player, o, progress.count(i));
            boolean done = have >= o.count();
            if (i > 0) text.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
            text.append(Component.literal(o.text() + " " + have + "/" + o.count())
                    .withStyle(done ? ChatFormatting.GREEN : ChatFormatting.WHITE));
        }
        return text;
    }

    public static Component accept(ServerPlayer player, String questId) {
        QuestDefinition quest = Definitions.quests().get(questId);
        if (quest == null) return Chat.error("No quest called " + questId + ".");
        if (!NpcManager.isNear(player, giverRole(quest))) {
            return Chat.error("Talk to the " + giverTitle(quest) + " to accept this quest.");
        }
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        switch (status(player, record, quest)) {
            case DONE -> { return Chat.info("You've already finished " + quest.name() + "."); }
            case ACTIVE -> { return Chat.info("You're already on " + quest.name() + "."); }
            case LOCKED -> { return Chat.error(quest.name() + ": " + lockedReason(quest) + "."); }
            case COOLDOWN -> { return Chat.info(quest.name() + " isn't available again yet."); }
            case AVAILABLE -> { }
        }
        if (quest.repeatable()) {
            long held = record.activeQuests.keySet().stream()
                    .map(id -> Definitions.quests().get(id)).filter(q -> q != null && q.repeatable()).count();
            if (held >= MAX_BOUNTIES) return Chat.error("You already have " + MAX_BOUNTIES + " bounties. Finish or drop one first (J).");
        }
        record.activeQuests.put(questId, new int[quest.objectives().size()]);
        data.setDirty();
        refreshBoard(player, quest);
        return Component.literal("Quest started: " + quest.name()).withStyle(ChatFormatting.GREEN);
    }

    /**
     * Bounties from the Bounty Board can be handed in from anywhere (quest log J, "Hand in now"); kill-only ones finish
     * by themselves the moment the last kill lands. Story quests are still handed in to their NPC.
     */
    public static boolean fieldTurnIn(QuestDefinition quest) {
        return quest.repeatable() && NpcManager.Role.QUEST_BOARD.id().equals(quest.giver());
    }

    public static boolean autoFinishes(QuestDefinition quest) {
        return fieldTurnIn(quest) && !quest.objectives().isEmpty()
                && quest.objectives().stream().allMatch(o -> o.type() == QuestDefinition.ObjectiveType.KILL);
    }

    /** Finishes every kill-only bounty the player has completed, right where they stand. */
    public static void autoComplete(ServerPlayer player) {
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        for (String id : java.util.List.copyOf(record.activeQuests.keySet())) {
            QuestDefinition quest = Definitions.quests().get(id);
            if (quest == null || !autoFinishes(quest)) continue;
            if (!canTurnIn(player, quest, new QuestProgress(record.activeQuests.get(id)))) continue;
            player.sendSystemMessage(turnIn(player, id));
        }
    }

    public static Component turnIn(ServerPlayer player, String questId) {
        QuestDefinition quest = Definitions.quests().get(questId);
        if (quest == null) return Chat.error("No quest called " + questId + ".");
        if (!fieldTurnIn(quest) && !NpcManager.isNear(player, giverRole(quest))) {
            return Chat.error("Bring this to the " + giverTitle(quest) + ".");
        }
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        int[] counts = record.activeQuests.get(questId);
        if (counts == null) return Chat.error("You aren't on " + quest.name() + ".");
        QuestProgress progress = new QuestProgress(counts);
        if (!canTurnIn(player, quest, progress)) {
            return Chat.error("Not done yet. ").append(questSummary(quest, progress, player));
        }
        for (QuestDefinition.Objective o : quest.objectives()) {
            if (o.type() == QuestDefinition.ObjectiveType.DELIVER) removeItem(player, o.target(), o.count());
        }
        record.activeQuests.remove(questId);
        record.completedQuests.add(questId);
        if (quest.repeatable()) record.questReadyAt.put(questId, now(player) + quest.cooldownMinutes() * 1200L);
        if (quest.repeatable() && NpcManager.Role.QUEST_BOARD.id().equals(quest.giver())) {
            com.dominiontrademarketing.kingdomcore.qol.Contracts.onBounty(player);
        }
        data.setDirty();
        MutableComponent msg = Component.literal("Quest complete: " + quest.name() + "!").withStyle(ChatFormatting.GOLD);
        com.dominiontrademarketing.kingdomcore.economy.Coins.give(player, quest.rewardCoins(), quest.name());
        com.dominiontrademarketing.kingdomcore.level.Levels.onQuest(player, quest.name(), quest.rewardCoins());
        if (!quest.rewardCompanion().isEmpty()) {
            msg.append(Component.literal(" ")).append(CompanionManager.unlock(player, quest.rewardCompanion()));
        }
        celebrate(player, quest);
        refreshBoard(player, quest);
        return msg;
    }

    /** The finish moment: a big title with the reward, a fanfare and a burst of light around the player. */
    static void celebrate(ServerPlayer player, QuestDefinition quest) {
        String head = fieldTurnIn(quest) ? "Bounty complete!" : "Quest complete!";
        StringBuilder sub = new StringBuilder(quest.name());
        String reward = rewardShort(quest);
        if (!reward.isEmpty()) sub.append("  +").append(reward);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(5, 45, 15));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                Component.literal(sub.toString()).withStyle(ChatFormatting.YELLOW)));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(
                Component.literal(head).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
        player.playNotifySound(net.minecraft.sounds.SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, net.minecraft.sounds.SoundSource.PLAYERS, 0.7f, 1.0f);
        player.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING,
                player.getX(), player.getY() + 1.0, player.getZ(), 60, 0.6, 0.9, 0.6, 0.35);
        player.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                player.getX(), player.getY() + 1.0, player.getZ(), 20, 0.8, 0.8, 0.8, 0.1);
    }

    /** Drops an active quest. Kill progress is lost; nothing else changes. */
    public static Component abandon(ServerPlayer player, String questId) {
        QuestDefinition quest = Definitions.quests().get(questId);
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        if (record.activeQuests.remove(questId) == null) return Chat.error("You aren't on that quest.");
        data.setDirty();
        return Chat.info("Dropped " + (quest != null ? quest.name() : questId) + ".");
    }

    /**
     * Quest items a mob always drops while the killer still needs them for a hand-in quest (person 2026-12-17: hard
     * to get spider eyes). Vanilla's 1 in 3 still applies to everyone else.
     */
    static final Map<String, String> QUEST_DROPS = Map.of(
            "minecraft:spider", "minecraft:spider_eye",
            "minecraft:cave_spider", "minecraft:spider_eye");

    public static void onLivingDrops(net.neoforged.neoforge.event.entity.living.LivingDropsEvent event) {
        ServerPlayer player = killer(event.getSource());
        if (player == null) return;
        var e = event.getEntity();
        for (Item item : questDrops(player, e)) {
            if (event.getDrops().stream().anyMatch(d -> d.getItem().is(item))) continue;
            event.getDrops().add(new net.minecraft.world.entity.item.ItemEntity(e.level(), e.getX(), e.getY() + 0.3, e.getZ(), new ItemStack(item)));
        }
    }

    /** Quest items {@code player} still needs that a kill of {@code dead} gives them (also for shared party loot). */
    public static List<Item> questDrops(ServerPlayer player, net.minecraft.world.entity.Entity dead) {
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString();
        java.util.Set<String> drops = new java.util.LinkedHashSet<>();
        String fixed = QUEST_DROPS.get(entityId);
        if (fixed != null) drops.add(fixed);
        // Hand-in objectives that name the creature the item comes from ("from" in the quest file).
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        for (String id : record.activeQuests.keySet()) {
            QuestDefinition quest = Definitions.quests().get(id);
            if (quest == null) continue;
            for (QuestDefinition.Objective o : quest.objectives()) {
                if (o.type() == QuestDefinition.ObjectiveType.DELIVER && o.from().equals(entityId)) drops.add(o.target());
            }
        }
        List<Item> out = new ArrayList<>();
        for (String drop : drops) {
            if (!needs(player, drop)) continue;
            Item item = item(drop);
            if (item != Items.AIR) out.add(item);
        }
        return out;
    }

    /** The player behind a kill: the player themself, or the owner of the companion that landed it. */
    @javax.annotation.Nullable
    public static ServerPlayer killer(net.minecraft.world.damagesource.DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) return p;
        if (source.getEntity() instanceof com.dominiontrademarketing.kingdomcore.companion.CompanionEntity c) return c.owner();
        return null;
    }

    /** Whether the player still needs more of this item for an active quest's hand-in. */
    public static boolean needs(ServerPlayer player, String itemId) {
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        for (String id : record.activeQuests.keySet()) {
            QuestDefinition quest = Definitions.quests().get(id);
            if (quest == null) continue;
            for (QuestDefinition.Objective o : quest.objectives()) {
                if (o.type() == QuestDefinition.ObjectiveType.DELIVER && o.target().equals(itemId) && countItem(player, itemId) < o.count()) return true;
            }
        }
        return false;
    }

    /** Counts kills toward active kill objectives. */
    public static void onLivingDeath(LivingDeathEvent event) {
        ServerPlayer player = killer(event.getSource());
        if (player == null) return;
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        if (record.activeQuests.isEmpty()) return;
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()).toString();
        for (Map.Entry<String, int[]> e : record.activeQuests.entrySet()) {
            QuestDefinition quest = Definitions.quests().get(e.getKey());
            if (quest == null) continue;
            QuestProgress progress = new QuestProgress(e.getValue());
            if (progress.recordKill(quest, entityId)) {
                e.setValue(progress.counts());
                data.setDirty();
                player.displayClientMessage(questSummary(quest, progress, player), true);
                // A short chime on progress, a brighter one when the quest is ready to hand in.
                boolean ready = canTurnIn(player, quest, progress);
                player.playNotifySound(ready ? net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP : net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP,
                        net.minecraft.sounds.SoundSource.PLAYERS, ready ? 0.6f : 0.4f, ready ? 1.4f : 1.1f);
            }
        }
        autoComplete(player);
    }

    private static NpcManager.Role giverRole(QuestDefinition quest) {
        NpcManager.Role role = NpcManager.Role.byId(quest.giver());
        return role != null ? role : NpcManager.Role.TAVERN;
    }

    private static String giverTitle(QuestDefinition quest) {
        return giverRole(quest).title();
    }

    static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
    }

    /** How many of an item the player carries, counting the loot pouch. */
    public static int countItem(ServerPlayer player, String id) {
        Item item = item(id);
        if (item == Items.AIR) return 0;
        long pouched = com.dominiontrademarketing.kingdomcore.qol.Pouch.count(player, id);
        Inventory inv = player.getInventory();
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(item)) total += stack.getCount();
        }
        return (int) Math.min(Integer.MAX_VALUE, total + pouched);
    }

    /** Takes items for a hand-in: from the inventory first, then the loot pouch. */
    public static void removeItem(ServerPlayer player, String id, int count) {
        Item item = item(id);
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && count > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(item)) {
                int take = Math.min(count, stack.getCount());
                stack.shrink(take);
                count -= take;
            }
        }
        inv.setChanged();
        if (count > 0) com.dominiontrademarketing.kingdomcore.qol.Pouch.take(player, id, count);
    }
}
