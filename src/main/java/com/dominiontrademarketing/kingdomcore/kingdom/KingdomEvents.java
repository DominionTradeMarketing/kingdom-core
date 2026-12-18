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

/** World events for clan kingdoms: template blocks drop nothing, and kingdom land stays free of wild monsters. */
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
        Area land = clan.walledLand();
        if (land == null || !land.contains(clan.heartDim, event.getPos().getX(), event.getPos().getZ())) return;
        if (Kingdoms.templateOwner(clan, level, event.getPos()) == null) return;
        event.setCanceled(true);
        level.destroyBlock(event.getPos(), false, player);
        player.displayClientMessage(Component.literal("Kingdom-built blocks don't drop anything.").withStyle(ChatFormatting.GRAY), true);
    }

    /** Monsters don't spawn this far beyond a kingdom's land (a Watchtower pushes them back further). */
    public static final int SAFE_MARGIN = 24;
    public static final int WATCHTOWER_MARGIN = 80;

    /**
     * No wild monster spawns on kingdom land or just outside it (play test 2026-12-18: the person's plot was crawling
     * with mobs). A Watchtower keeps them back much further. Raiders, bosses and spawner mobs are not affected.
     */
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getLevel().getLevel() instanceof ServerLevel level)) return;
        if (blocksSpawn(level, event.getEntity(), event.getSpawnType(), event.getX(), event.getZ())) event.setSpawnCancelled(true);
    }

    /** Whether kingdom land keeps this spawn out (also used by the boot check). */
    public static boolean blocksSpawn(ServerLevel level, net.minecraft.world.entity.Entity e, MobSpawnType type, double x, double z) {
        if (!(e instanceof Enemy) || e.getTags().contains(Raids.TAG)) return false;
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION && type != MobSpawnType.PATROL && type != MobSpawnType.EVENT) return false;
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        return safeClan(level, (int) Math.floor(x), (int) Math.floor(z)) != null;
    }

    /** The clan whose monster-free area covers x z (its land plus a margin), or null. */
    @javax.annotation.Nullable
    static Clan safeClan(ServerLevel level, int x, int z) {
        for (Clan clan : KingdomData.get(level.getServer()).clans().values()) {
            Area land = clan.territory();
            if (land == null) continue;
            Area safe = land.grow(clan.has("watchtower") ? WATCHTOWER_MARGIN : SAFE_MARGIN);
            if (safe.contains(clan.heartDim, x, z)) return clan;
        }
        return null;
    }

    /**
     * Every few seconds: wild monsters that wandered onto kingdom land anyway (chasing someone, or spawned before the
     * Heart was planted) are sent away. Raiders, named and persistent mobs stay.
     */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (server.getTickCount() % 100 != 37) return;
        clearLand(server.overworld());
        // one kind of builder work at a time, in order: blueprint catch-ups, the wall ring, then ground and roads
        if (Kingdoms.refreshOutdated(server) != null) return;
        if (KingdomWalls.tick(server)) return;
        KingdomRoads.tick(server);
    }

    /** Removes wild monsters standing on any kingdom's land. Returns how many went. */
    public static int clearLand(ServerLevel level) {
        int removed = 0;
        for (Clan clan : KingdomData.get(level.getServer()).clans().values()) {
            if (clan.heart == null || !clan.heartDim.equals(Area.OVERWORLD)) continue;
            Area land = clan.walledLand();
            if (land == null || !level.hasChunkAt(clan.heart)) continue;
            Area near = land.grow(8);
            var box = new net.minecraft.world.phys.AABB(near.minX(), level.getMinBuildHeight(), near.minZ(),
                    near.maxX() + 1, level.getMaxBuildHeight(), near.maxZ() + 1);
            for (net.minecraft.world.entity.Mob m : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box,
                    m -> com.dominiontrademarketing.kingdomcore.town.TownMobs.wildMonster(m) && !m.getTags().contains(Raids.TAG))) {
                m.discard();
                removed++;
            }
        }
        return removed;
    }
}
