package com.dominiontrademarketing.kingdomcore.land;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/**
 * Protection gaps that don't come from a player's hand:
 * <ul>
 * <li>Pistons can't push or pull blocks across a land border (into or out of the town, spawn, a gate or a kingdom).</li>
 * <li>Monsters can't grief protected or kingdom land (endermen taking blocks, ravagers, withers, zombies breaking doors).</li>
 * </ul>
 */
public final class LandGuards {
    private LandGuards() {}

    /** Who owns a spot, as a short key: "" for wild land. */
    static String ownerKey(ServerLevel level, BlockPos pos) {
        Land.Owner o = Land.ownerAt(level.getServer(), level.dimension(), pos);
        return o == null ? "" : o.clan() != null ? "clan:" + o.clan().id : "zone:" + o.label();
    }

    public static void onPiston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (crossesBorder(level, event.getPos(), event.getStructureHelper())) event.setCanceled(true);
    }

    /** True if this piston move would carry or break a block on land owned by someone other than the piston's land. */
    public static boolean crossesBorder(ServerLevel level, BlockPos piston, @Nullable PistonStructureResolver move) {
        if (move == null || !move.resolve()) return false;
        String home = ownerKey(level, piston);
        Direction dir = move.getPushDirection();
        for (BlockPos p : move.getToPush()) {
            if (!home.equals(ownerKey(level, p)) || !home.equals(ownerKey(level, p.relative(dir)))) return true;
        }
        for (BlockPos p : move.getToDestroy()) {
            if (!home.equals(ownerKey(level, p))) return true;
        }
        return false;
    }

    /**
     * Monsters (and fireballs thrown by them) can't change blocks on owned land. Villagers, sheep and other friendly
     * mobs still farm and graze, and boss arenas in the dungeon dimension are left alone (they are rebuilt every run).
     */
    public static void onMobGriefing(EntityMobGriefingEvent event) {
        if (!(event.getEntity() instanceof Enemy) || !(event.getEntity().level() instanceof ServerLevel level)) return;
        if (level.dimension().equals(DungeonManager.DUNGEON_DIMENSION)) return;
        if (!ownerKey(level, event.getEntity().blockPosition()).isEmpty()) event.setCanGrief(false);
    }
}
