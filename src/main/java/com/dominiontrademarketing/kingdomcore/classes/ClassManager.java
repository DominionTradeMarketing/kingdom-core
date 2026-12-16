package com.dominiontrademarketing.kingdomcore.classes;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Picking a class and using its abilities. Cooldowns live in memory and reset on restart.
 */
public final class ClassManager {
    private static final Map<UUID, Cooldowns> COOLDOWNS = new HashMap<>();

    private ClassManager() {}

    public static KingdomClass classOf(ServerPlayer player) {
        return KingdomClass.byId(KingdomData.get(player.server).player(player.getUUID()).classId);
    }

    /**
     * Sets the player's class. Free for now (the cost is an open question). Not allowed in a dungeon or lobby.
     * @return a message for the player
     */
    public static Component choose(ServerPlayer player, KingdomClass chosen) {
        if (!chosen.available()) {
            return Component.literal(chosen.displayName() + " isn't built yet. Coming in step 3.").withStyle(ChatFormatting.YELLOW);
        }
        if (DungeonManager.isInRun(player.getUUID())) {
            return Component.literal("You can't switch class during a dungeon.").withStyle(ChatFormatting.RED);
        }
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        if (chosen.id().equals(record.classId)) {
            return Component.literal("You are already a " + chosen.displayName() + ".").withStyle(ChatFormatting.GRAY);
        }
        record.classId = chosen.id();
        data.setDirty();
        COOLDOWNS.remove(player.getUUID());
        return Component.literal("You are now a " + chosen.displayName() + ". Abilities: Z, X, C, V (change in Controls).")
                .withStyle(ChatFormatting.GOLD);
    }

    /** Called when the player presses ability key {@code slot} (0 to 3). */
    public static void useAbility(ServerPlayer player, int slot) {
        if (player.isSpectator() || !player.isAlive()) return;
        KingdomClass kc = classOf(player);
        if (kc == null) {
            player.displayClientMessage(Component.literal("Pick a class first: /kingdom class").withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        if (slot < 0 || slot >= kc.abilities().size()) return;
        KingdomClass.Ability ability = kc.abilities().get(slot);
        Cooldowns cooldowns = COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new Cooldowns());
        long now = player.server.overworld().getGameTime();
        if (!cooldowns.tryUse(ability.id(), now, ability.cooldownSeconds() * 20L)) {
            long secs = Cooldowns.ticksToSeconds(cooldowns.remaining(ability.id(), now));
            player.displayClientMessage(Component.literal(ability.name() + " ready in " + secs + "s").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (kc == KingdomClass.WARRIOR) {
            WarriorAbilities.use(player, ability.id());
        }
        player.displayClientMessage(Component.literal(ability.name() + "!").withStyle(ChatFormatting.GOLD), true);
    }

    public static void forget(UUID player) {
        COOLDOWNS.remove(player);
    }
}
