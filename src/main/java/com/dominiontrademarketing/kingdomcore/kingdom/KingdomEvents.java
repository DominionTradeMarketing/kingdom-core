package com.dominiontrademarketing.kingdomcore.kingdom;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** World events for clan kingdoms: template blocks drop nothing, and a Watchtower keeps monsters from spawning. */
public final class KingdomEvents {
    private KingdomEvents() {}

    /**
     * Blocks a module placed come from the kingdom, not from a player's pocket, so breaking them gives nothing back
     * (otherwise a Forge could be built for coins and broken for its anvils).
     */
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer player) || player.isCreative()) return;
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        Clan clan = KingdomData.get(player.server).clanOf(player.getUUID());
        if (clan == null || clan.modules.isEmpty()) return;
        Area land = clan.territory();
        if (land == null || !land.contains(clan.heartDim, event.getPos().getX(), event.getPos().getZ())) return;
        if (Kingdoms.templateOwner(clan, level, event.getPos()) == null) return;
        event.setCanceled(true);
        level.destroyBlock(event.getPos(), false, player);
        player.displayClientMessage(Component.literal("Kingdom-built blocks don't drop anything.").withStyle(ChatFormatting.GRAY), true);
    }

    /** No natural monster spawns inside a kingdom that has a Watchtower. */
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getEntity() instanceof Enemy)) return;
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return;
        if (!(event.getLevel().getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        int x = (int) Math.floor(event.getX());
        int z = (int) Math.floor(event.getZ());
        for (Clan clan : KingdomData.get(level.getServer()).clans().values()) {
            Area land = clan.territory();
            if (land != null && land.contains(clan.heartDim, x, z) && clan.has("watchtower")) {
                event.setSpawnCancelled(true);
                return;
            }
        }
    }
}
