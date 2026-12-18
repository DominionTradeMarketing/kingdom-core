package com.dominiontrademarketing.kingdomcore.companion;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Companions: own every one you unlock, one active at a time.
 * Knocked out companions go back to town and can be called again after a cooldown.
 */
public final class CompanionManager {
    /** Owner to the companion entity currently out. */
    private static final Map<UUID, UUID> OUT = new HashMap<>();

    private CompanionManager() {}

    public static Component unlock(ServerPlayer player, String companionId) {
        CompanionDefinition def = Definitions.companions().get(companionId);
        String name = def != null ? def.name() : companionId;
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        if (!record.companions.add(companionId)) {
            return Chat.info("You already have the " + name + ".");
        }
        if (record.activeCompanion.isEmpty()) record.activeCompanion = companionId;
        data.setDirty();
        return Component.literal("The " + name + " joins you! Press G to call or send it home. ").withStyle(ChatFormatting.AQUA)
                .append(Chat.button("Call " + name, "/kingdom companion summon " + companionId, "Call your companion", ChatFormatting.GREEN));
    }

    /** Makes {@code companionId} active (if given) and calls it out next to the player. */
    public static Component summon(ServerPlayer player, String companionId) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        String id = companionId == null || companionId.isEmpty() ? record.activeCompanion : companionId;
        if (id.isEmpty()) return Chat.error("You don't have a companion yet. Companions come from quests at the tavern.");
        if (!record.companions.contains(id)) return Chat.error("You haven't unlocked that companion.");
        CompanionDefinition def = Definitions.companions().get(id);
        if (def == null) return Chat.error("Companion " + id + " is missing its data file.");
        long now = player.server.overworld().getGameTime();
        if (now < record.companionReadyAt) {
            return Chat.error("Your " + def.name() + " is recovering in town. Ready in " + Cooldowns.ticksToSeconds(record.companionReadyAt - now) + "s.");
        }
        removeEntity(player.server, player.getUUID());
        record.activeCompanion = id;
        record.companionOut = true;
        data.setDirty();
        spawnNear(player, def);
        return Component.literal("Your " + def.name() + " is with you.").withStyle(ChatFormatting.AQUA);
    }

    public static Component dismiss(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        record.companionOut = false;
        data.setDirty();
        removeEntity(player.server, player.getUUID());
        return Chat.info("Your companion heads back to the tavern.");
    }

    /** Keybind: call the active companion if it's away, otherwise send it home. */
    public static Component toggle(ServerPlayer player) {
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        return record.companionOut ? dismiss(player) : summon(player, "");
    }

    static void onKnockedOut(CompanionEntity companion) {
        UUID ownerId = companion.ownerId();
        if (ownerId == null || !(companion.level() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        UUID current = OUT.get(ownerId);
        if (current == null || !current.equals(companion.getUUID())) return;
        OUT.remove(ownerId);
        KingdomData data = KingdomData.get(server);
        PlayerRecord record = data.player(ownerId);
        CompanionDefinition def = Definitions.companions().get(companion.companionId());
        int recall = def != null ? def.recallSeconds() : 60;
        record.companionOut = false;
        record.companionReadyAt = server.overworld().getGameTime() + recall * 20L;
        data.setDirty();
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            String name = def != null ? def.name() : "companion";
            owner.sendSystemMessage(Chat.error("Your " + name + " was knocked out and went back to town. Call again in " + recall + "s."));
        }
    }

    /** Every second: make sure each player whose companion should be out has one next to them, in their dimension. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        KingdomData data = KingdomData.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerRecord record = data.player(player.getUUID());
            if (!record.companionOut || player.isSpectator() || !player.isAlive()) continue;
            Entity existing = find(server, player.getUUID());
            if (existing != null && existing.isAlive() && existing.level() == player.level()) continue;
            CompanionDefinition def = Definitions.companions().get(record.activeCompanion);
            if (def == null) continue;
            removeEntity(server, player.getUUID());
            spawnNear(player, def);
        }
    }

    public static void onLogout(ServerPlayer player) {
        removeEntity(player.server, player.getUUID());
    }

    private static void spawnNear(ServerPlayer player, CompanionDefinition def) {
        ServerLevel level = player.serverLevel();
        CompanionEntity companion = ModEntities.COMPANION.get().create(level);
        if (companion == null) return;
        companion.moveTo(player.getX() + 1, player.getY(), player.getZ() + 1, player.getYRot(), 0);
        companion.setup(def, player);
        level.addFreshEntity(companion);
        OUT.put(player.getUUID(), companion.getUUID());
    }

    private static Entity find(MinecraftServer server, UUID owner) {
        UUID entityId = OUT.get(owner);
        if (entityId == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity e = level.getEntity(entityId);
            if (e != null) return e;
        }
        return null;
    }

    private static void removeEntity(MinecraftServer server, UUID owner) {
        Entity e = find(server, owner);
        OUT.remove(owner);
        if (e != null) e.discard();
    }
}
