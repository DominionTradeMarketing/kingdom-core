package com.dominiontrademarketing.kingdomcore.economy;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.rules.Wallet;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Enemy;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Coins: a simple per-player balance in the saved data. Earned from hostile mobs, boss clears and quests;
 * spent at the Class Master. Amounts are in data files.
 */
public final class Coins {
    private Coins() {}

    public static long balance(MinecraftServer server, java.util.UUID player) {
        return KingdomData.get(server).player(player).coins;
    }

    public static void give(ServerPlayer player, long amount, String reason) {
        if (amount <= 0) return;
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        r.coins = Wallet.add(r.coins, amount);
        data.setDirty();
        if (reason != null) {
            player.sendSystemMessage(Component.literal("+" + amount + " coins (" + reason + "). Balance: " + r.coins).withStyle(ChatFormatting.YELLOW));
        }
    }

    /** @return true if the player had enough and the coins were taken */
    public static boolean spend(ServerPlayer player, long cost) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        long after = Wallet.spend(r.coins, cost);
        if (after < 0) return false;
        r.coins = after;
        data.setDirty();
        return true;
    }

    /** True for mobs made by a monster spawner or trial spawner. */
    public static boolean fromSpawner(net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof net.minecraft.world.entity.Mob mob)) return false;
        var type = mob.getSpawnType();
        return type == net.minecraft.world.entity.MobSpawnType.SPAWNER || type == net.minecraft.world.entity.MobSpawnType.TRIAL_SPAWNER;
    }

    /** Hostile mobs killed by a player (or their companion) pay a little. */
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Enemy)) return;
        // Draft: mobs from spawners (mob farms) pay nothing, so coins can't be farmed while AFK.
        if (fromSpawner(event.getEntity())) return;
        ServerPlayer player = null;
        if (event.getSource().getEntity() instanceof ServerPlayer p) player = p;
        else if (event.getSource().getEntity() instanceof CompanionEntity c) player = c.owner();
        if (player == null) return;
        int amount = Definitions.economy().mobKillCoins();
        if (amount <= 0) return;
        give(player, amount, null);
        player.displayClientMessage(Component.literal("+" + amount + " coin").withStyle(ChatFormatting.YELLOW), true);
    }
}
