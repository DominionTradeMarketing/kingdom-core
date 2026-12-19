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
 * Coins: what a player carries (the purse) plus what they keep in the town bank. Earned coins land in the purse.
 * Prices are paid from the purse first and the bank covers the rest, so banked coins work anywhere like a bank card.
 * Cash-only deals (tolls, /pay, thieves) use {@link #spendCash}. Amounts are in data files.
 */
public final class Coins {
    private Coins() {}

    /** What the player can spend on a price: carried coins plus banked coins. */
    public static long balance(MinecraftServer server, java.util.UUID player) {
        PlayerRecord r = KingdomData.get(server).player(player);
        return Wallet.add(Math.max(0, r.coins), Math.max(0, r.bank));
    }

    /** Coins the player carries (the purse): the ones thieves can steal and a death can drop. */
    public static long carried(MinecraftServer server, java.util.UUID player) {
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

    /**
     * Pays a price: carried coins first, then the bank covers the rest.
     * @return true if the player had enough and the coins were taken
     */
    public static boolean spend(ServerPlayer player, long cost) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        long[] split = split(r.coins, r.bank, cost);
        if (split == null) return false;
        r.coins -= split[0];
        r.bank -= split[1];
        data.setDirty();
        if (split[1] > 0) com.dominiontrademarketing.kingdomcore.network.ClientSync.sync(player, false);
        return true;
    }

    /** How a price splits into {carried, banked}; null when both together fall short. */
    static long[] split(long carried, long bank, long cost) {
        if (cost < 0) throw new IllegalArgumentException("cost must not be negative");
        long c = Math.max(0, carried), b = Math.max(0, bank);
        if (Wallet.add(c, b) < cost) return null;
        long fromPurse = Math.min(c, cost);
        return new long[] {fromPurse, cost - fromPurse};
    }

    /** Cash-only payment (a toll, a bribe, a thief): only carried coins count. */
    public static boolean spendCash(ServerPlayer player, long cost) {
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
