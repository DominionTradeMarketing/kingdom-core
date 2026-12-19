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
        // the Golden Fleece: its holder's party earns a little more
        amount += com.dominiontrademarketing.kingdomcore.relic.Relics.coinBonus(player, amount);
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        r.coins = Wallet.add(r.coins, amount);
        data.setDirty();
        if (reason != null) {
            // one small banner (or a chip on the quest banner), not a chat line: play test 2026-12-18
            com.dominiontrademarketing.kingdomcore.network.Toasts.reward(player, "+" + amount + " coin" + (amount == 1 ? "" : "s"), reason);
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

    /** Coins a kill of {@code dead} pays: hostile mobs not from a spawner pay a little (Draft, economy.json). */
    public static int killReward(net.minecraft.world.entity.LivingEntity dead, ServerPlayer killer) {
        if (!(dead instanceof Enemy)) return 0;
        // Draft: mobs from spawners (mob farms) pay nothing, so coins can't be farmed while AFK.
        if (fromSpawner(dead)) return 0;
        var economy = Definitions.economy();
        String id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString();
        return Math.max(0, economy.mobKillCoins() + com.dominiontrademarketing.kingdomcore.qol.LeanLoot.killBonus(id));
    }

    /** Hostile mobs killed by a player (or their companion) pay a little; nearby party members share it (PartyManager). */
    public static void onLivingDeath(LivingDeathEvent event) {
        ServerPlayer player = null;
        if (event.getSource().getEntity() instanceof ServerPlayer p) player = p;
        else if (event.getSource().getEntity() instanceof CompanionEntity c) player = c.owner();
        if (player == null) return;
        int amount = killReward(event.getEntity(), player);
        if (amount <= 0) return;
        give(player, amount, null);
        player.displayClientMessage(Component.literal("+" + amount + " coin" + (amount == 1 ? "" : "s")).withStyle(ChatFormatting.YELLOW), true);
    }
}
