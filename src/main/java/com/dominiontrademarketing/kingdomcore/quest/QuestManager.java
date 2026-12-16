package com.dominiontrademarketing.kingdomcore.quest;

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
 * Companion quests, given by the Tavern Keeper. Quest content is in data/kingdom_core/kingdom_quests.
 */
public final class QuestManager {
    private QuestManager() {}

    /** Opens the Tavern Keeper's screen: quests to take or hand in, and companions to call. */
    public static void talkToTavern(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.TAVERN.title(), "minecraft:honey_bottle");
        boolean saidSomething = false;

        for (QuestDefinition quest : Definitions.quests().values()) {
            if (!quest.giver().equals(NpcManager.Role.TAVERN.id())) continue;
            if (record.completedQuests.contains(quest.id())) continue;
            int[] counts = record.activeQuests.get(quest.id());
            if (counts == null) {
                if (!quest.requiresBoss().isEmpty() && !record.bossClears.contains(quest.requiresBoss())) {
                    DungeonDefinition boss = Definitions.dungeon(quest.requiresBoss());
                    String bossName = boss != null ? boss.name() : quest.requiresBoss();
                    d.line("\"There's talk of a healer lost in the woods. Come back once you've beaten the " + bossName + ".\"");
                    d.line("");
                    saidSomething = true;
                    continue;
                }
                d.line("§6" + quest.name());
                d.line("\"" + quest.description() + "\"");
                objectiveLines(d, quest, new QuestProgress(quest.objectives().size()), player);
                d.line(rewardLine(quest));
                d.line("");
                d.button("Accept: " + quest.name(), "kingdom quest accept " + quest.id(), "Start this quest");
            } else {
                QuestProgress progress = new QuestProgress(counts);
                boolean ready = progress.canTurnIn(quest, id -> countItem(player, id));
                d.line("§6" + quest.name() + (ready ? " §a(ready to turn in)" : " §7(in progress)"));
                d.line(ready ? "\"You did it! Hand it over.\"" : "\"How goes it?\"");
                objectiveLines(d, quest, progress, player);
                d.line("");
                if (ready) d.button("Turn in: " + quest.name(), "kingdom quest turnin " + quest.id(), "Hand in and get your reward");
            }
            saidSomething = true;
        }

        if (!record.companions.isEmpty()) {
            saidSomething = true;
            d.line("§6Your companions§r: call one to fight beside you. Press §eG§r anywhere to call or dismiss.");
            for (String id : record.companions) {
                CompanionDefinition def = Definitions.companions().get(id);
                String name = def != null ? def.name() : id;
                d.button("Call " + name, "kingdom companion summon " + id, "Make " + name + " your active companion and call them");
            }
            d.button("Dismiss companion", "kingdom companion dismiss", "Send your companion back to the tavern");
        }

        if (!saidSomething) d.line("\"Pull up a chair. No work for you today.\"");
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    private static void objectiveLines(ClientSync.Dialog d, QuestDefinition quest, QuestProgress progress, ServerPlayer player) {
        for (int i = 0; i < quest.objectives().size(); i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            int have = o.type() == QuestDefinition.ObjectiveType.KILL ? progress.count(i) : Math.min(o.count(), countItem(player, o.target()));
            boolean done = have >= o.count();
            d.line((done ? "§a ✔ " : "§f • ") + o.text() + " " + Math.min(have, o.count()) + "/" + o.count());
        }
    }

    private static String rewardLine(QuestDefinition quest) {
        StringBuilder sb = new StringBuilder("§7Reward:");
        if (quest.rewardCoins() > 0) sb.append(" §e").append(quest.rewardCoins()).append(" coins");
        if (!quest.rewardCompanion().isEmpty()) {
            CompanionDefinition c = Definitions.companions().get(quest.rewardCompanion());
            sb.append(quest.rewardCoins() > 0 ? "§7," : "").append(" §b").append(c != null ? c.name() : quest.rewardCompanion()).append(" joins you");
        }
        return sb.toString();
    }

    private static MutableComponent questSummary(QuestDefinition quest, QuestProgress progress, ServerPlayer player) {
        MutableComponent text = Component.literal(quest.name() + ": ").withStyle(ChatFormatting.YELLOW);
        for (int i = 0; i < quest.objectives().size(); i++) {
            QuestDefinition.Objective o = quest.objectives().get(i);
            int have = o.type() == QuestDefinition.ObjectiveType.KILL ? progress.count(i) : Math.min(o.count(), countItem(player, o.target()));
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
        if (record.completedQuests.contains(questId)) return Chat.info("You've already finished " + quest.name() + ".");
        if (record.activeQuests.containsKey(questId)) return Chat.info("You're already on " + quest.name() + ".");
        if (!quest.requiresBoss().isEmpty() && !record.bossClears.contains(quest.requiresBoss())) {
            return Chat.error("You need to beat the " + quest.requiresBoss() + " first.");
        }
        record.activeQuests.put(questId, new int[quest.objectives().size()]);
        data.setDirty();
        return Component.literal("Quest started: " + quest.name()).withStyle(ChatFormatting.GREEN);
    }

    public static Component turnIn(ServerPlayer player, String questId) {
        QuestDefinition quest = Definitions.quests().get(questId);
        if (quest == null) return Chat.error("No quest called " + questId + ".");
        if (!NpcManager.isNear(player, giverRole(quest))) {
            return Chat.error("Bring this to the " + giverTitle(quest) + ".");
        }
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        int[] counts = record.activeQuests.get(questId);
        if (counts == null) return Chat.error("You aren't on " + quest.name() + ".");
        QuestProgress progress = new QuestProgress(counts);
        if (!progress.canTurnIn(quest, id -> countItem(player, id))) {
            return Chat.error("Not done yet. ").append(questSummary(quest, progress, player));
        }
        for (QuestDefinition.Objective o : quest.objectives()) {
            if (o.type() == QuestDefinition.ObjectiveType.DELIVER) removeItem(player, o.target(), o.count());
        }
        record.activeQuests.remove(questId);
        record.completedQuests.add(questId);
        data.setDirty();
        MutableComponent msg = Component.literal("Quest complete: " + quest.name() + "!").withStyle(ChatFormatting.GOLD);
        com.dominiontrademarketing.kingdomcore.economy.Coins.give(player, quest.rewardCoins(), quest.name());
        if (!quest.rewardCompanion().isEmpty()) {
            msg.append(Component.literal(" ")).append(CompanionManager.unlock(player, quest.rewardCompanion()));
        }
        return msg;
    }

    /** Counts kills toward active kill objectives. */
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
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
            }
        }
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

    public static int countItem(ServerPlayer player, String id) {
        Item item = item(id);
        if (item == Items.AIR) return 0;
        Inventory inv = player.getInventory();
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    static void removeItem(ServerPlayer player, String id, int count) {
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
    }
}
