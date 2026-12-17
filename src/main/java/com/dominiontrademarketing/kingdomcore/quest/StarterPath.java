package com.dominiontrademarketing.kingdomcore.quest;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.StarterSteps;
import com.dominiontrademarketing.kingdomcore.rules.StarterSteps.Step;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * The "Getting started" path (steps in {@link StarterSteps}): checked twice a second, each step finishes by itself the
 * moment the player has done it, pays its small reward and moves the HUD arrow to the next one. Players who already
 * beat the Naga skip it; anyone can skip it with /kingdom starter skip.
 */
public final class StarterPath {
    private StarterPath() {}

    public static boolean finished(PlayerRecord r) {
        return r.starterStep >= StarterSteps.STEPS.size();
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 5) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) check(player);
    }

    /** Finishes every step the player has already done, paying each one's reward. */
    public static void check(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (finished(r)) return;
        if (r.bossClears.contains(StarterSteps.FIRST_BOSS)) {
            // Already beat the first boss: nothing here to teach.
            r.starterStep = StarterSteps.STEPS.size();
            data.setDirty();
            return;
        }
        int before = r.starterStep;
        while (!finished(r) && isDone(player, r, data, StarterSteps.STEPS.get(r.starterStep))) {
            Step step = StarterSteps.STEPS.get(r.starterStep);
            r.starterStep++;
            data.setDirty();
            reward(player, step, r);
        }
        if (r.starterStep != before) ClientSync.sync(player, true);
    }

    private static boolean isDone(ServerPlayer player, PlayerRecord r, KingdomData data, Step step) {
        return switch (step.kind()) {
            case CLASS -> !r.classId.isEmpty() && Definitions.classes().containsKey(r.classId);
            case SKILL -> !r.classId.isEmpty() && !r.skillsFor(r.classId).isEmpty();
            case HUNT -> r.starterKills >= StarterSteps.HUNT_KILLS;
            case BOUNTY -> tookBounty(r);
            case STORY -> {
                QuestDefinition story = Definitions.quests().get(StarterSteps.FIRST_STORY);
                // No story quest on this server: nothing to send them to.
                yield story == null || r.activeQuests.containsKey(story.id()) || r.completedQuests.contains(story.id());
            }
            case SCOUT_GATE -> {
                GlobalPos gate = data.gates().get(StarterSteps.FIRST_BOSS);
                if (gate == null) yield true; // no gate built: skip rather than send them nowhere
                yield gate.dimension().equals(player.level().dimension())
                        && player.blockPosition().distSqr(gate.pos()) <= (double) StarterSteps.SCOUT_RADIUS * StarterSteps.SCOUT_RADIUS;
            }
        };
    }

    private static boolean tookBounty(PlayerRecord r) {
        for (String id : r.activeQuests.keySet()) {
            QuestDefinition q = Definitions.quests().get(id);
            if (q != null && q.repeatable()) return true;
        }
        for (String id : r.completedQuests) {
            QuestDefinition q = Definitions.quests().get(id);
            if (q != null && q.repeatable()) return true;
        }
        return false;
    }

    private static void reward(ServerPlayer player, Step step, PlayerRecord r) {
        boolean last = finished(r);
        player.sendSystemMessage(Component.literal("✔ " + step.done() + "!").withStyle(ChatFormatting.GREEN)
                .append(Component.literal("  (" + StarterSteps.title(r.starterStep - 1) + ")").withStyle(ChatFormatting.GRAY)));
        Coins.give(player, step.coins(), "Getting started");
        com.dominiontrademarketing.kingdomcore.level.Levels.onStarterStep(player);
        Item item = item(step.item());
        if (item != Items.AIR && step.itemCount() > 0) {
            ItemStack stack = new ItemStack(item, step.itemCount());
            if (!player.getInventory().add(stack)) player.drop(stack, false);
        }
        player.playNotifySound(last ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, last ? 1.0f : 1.3f);
        if (last) {
            title(player, "You're ready for adventure", "Finish the Tavern Keeper's story, then face the Naga");
            player.sendSystemMessage(Component.literal("Getting started complete! The Tavern Keeper's story gets you ready for the Naga. "
                    + "Bounties, the bestiary and your skills are all in the Kingdom menu.").withStyle(ChatFormatting.GOLD));
        } else {
            Step next = StarterSteps.STEPS.get(r.starterStep);
            title(player, "", "Next: " + next.text());
        }
    }

    private static void title(ServerPlayer player, String title, String subtitle) {
        if (player.connection == null) return;
        player.connection.send(new ClientboundSetTitlesAnimationPacket(8, 50, 12));
        player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle).withStyle(ChatFormatting.AQUA)));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title).withStyle(ChatFormatting.GOLD)));
    }

    /** Counts monsters the player (or their companion) kills while on the hunt step. */
    public static void onLivingDeath(LivingDeathEvent event) {
        ServerPlayer player = null;
        if (event.getSource().getEntity() instanceof ServerPlayer p) player = p;
        else if (event.getSource().getEntity() instanceof com.dominiontrademarketing.kingdomcore.companion.CompanionEntity c) player = c.owner();
        if (player == null || !(event.getEntity() instanceof Enemy)) return;
        countKill(player);
    }

    /** One monster hunted (also used by the boot check). */
    public static void countKill(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (finished(r) || StarterSteps.STEPS.get(r.starterStep).kind() != StarterSteps.Kind.HUNT) return;
        if (r.starterKills >= StarterSteps.HUNT_KILLS) return;
        r.starterKills++;
        data.setDirty();
        player.displayClientMessage(Component.literal("Monsters hunted " + r.starterKills + "/" + StarterSteps.HUNT_KILLS)
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** Skips the rest of the path (veterans). */
    public static Component skip(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (finished(r)) return Component.literal("You've already finished Getting started.").withStyle(ChatFormatting.GRAY);
        r.starterStep = StarterSteps.STEPS.size();
        data.setDirty();
        ClientSync.sync(player, true);
        return Component.literal("Getting started skipped. /kingdom starter restart brings it back.").withStyle(ChatFormatting.YELLOW);
    }

    /** Starts the path again from the first step not yet done. Rewards already paid aren't paid twice. */
    public static Component restart(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (r.bossClears.contains(StarterSteps.FIRST_BOSS)) return Component.literal("You've beaten the Naga already: no need!").withStyle(ChatFormatting.GRAY);
        if (!finished(r)) return Component.literal("You're on Getting started already: follow the arrow.").withStyle(ChatFormatting.GRAY);
        // back to the first step the player hasn't done, without paying for the ones in between again
        r.starterStep = StarterSteps.advance(0, i -> isDone(player, r, data, StarterSteps.STEPS.get(i)));
        data.setDirty();
        ClientSync.sync(player, true);
        return finished(r) ? Component.literal("You've done every step already.").withStyle(ChatFormatting.GRAY)
                : Component.literal("Getting started is back on your HUD.").withStyle(ChatFormatting.GREEN);
    }

    /**
     * The HUD's next step while on the path: the step text with an arrow (Class Master, the market's Bounty Master,
     * the Tavern Keeper, the town gate while hunting from inside town, the Naga's gate), the path title and the reward.
     * Null once the path is done.
     */
    @Nullable
    public static JsonObject goal(ServerPlayer player, PlayerRecord r, KingdomData data) {
        if (finished(r)) return null;
        Step step = StarterSteps.STEPS.get(r.starterStep);
        String text = step.text();
        GlobalPos where = switch (step.kind()) {
            case CLASS, SKILL -> data.npcs().get(NpcManager.Role.CLASS_MASTER.id());
            case BOUNTY -> data.npcs().get(NpcManager.Role.QUEST_BOARD.id());
            case STORY -> data.npcs().get(NpcManager.Role.TAVERN.id());
            case SCOUT_GATE -> data.gates().get(StarterSteps.FIRST_BOSS);
            case HUNT -> insideTown(player, data) ? data.npcs().get(NpcManager.Role.GATE_GUARD.id()) : null;
        };
        if (step.kind() == StarterSteps.Kind.HUNT) {
            text = text + " " + r.starterKills + "/" + StarterSteps.HUNT_KILLS;
            if (where == null) text = text + ". Spiders and slimes roam the fields";
        }
        JsonObject g = ClientSync.goalJson(text, where, player);
        g.addProperty("path", StarterSteps.title(r.starterStep));
        g.addProperty("pathStep", r.starterStep);
        g.addProperty("pathSteps", StarterSteps.STEPS.size());
        Item item = item(step.item());
        g.addProperty("reward", StarterSteps.reward(step, item == Items.AIR ? "" : item.getDescription().getString()));
        return g;
    }

    /**
     * True while the player is nearer the town's middle (the Class Master) than the main gate is, so the hunt step's
     * arrow leads them out through the gate and then lets them roam.
     */
    private static boolean insideTown(ServerPlayer player, KingdomData data) {
        GlobalPos gate = data.npcs().get(NpcManager.Role.GATE_GUARD.id());
        GlobalPos middle = data.npcs().get(NpcManager.Role.CLASS_MASTER.id());
        if (gate == null || middle == null || !gate.dimension().equals(player.level().dimension())) return false;
        double gateDist = gate.pos().distSqr(middle.pos());
        return player.blockPosition().distSqr(middle.pos()) < gateDist;
    }

    private static Item item(String id) {
        if (id.isEmpty()) return Items.AIR;
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
    }
}
