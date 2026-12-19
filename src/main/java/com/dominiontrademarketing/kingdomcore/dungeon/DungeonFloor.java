package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.qol.SharedLoot;
import com.dominiontrademarketing.kingdomcore.quest.QuestManager;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/**
 * Keeps dungeon floors clean (person 2026-12-18: "there's a lot of random shit that's on the floor in dungeons").
 * Like the auto pickup plugins on RPG servers:
 * <ul>
 * <li>Everything a dungeon enemy drops goes straight into the killer's bag (or the nearest fighter's, when no player
 * landed the kill), so bones, flesh, bows and loot never pile up on the floor. It is put away as if picked up
 * ({@link SharedLoot#give}): pouch items into the pouch.</li>
 * <li>Arrows that land in a wall or the floor vanish after two seconds. A player's own arrow (one they could have
 * picked up) goes back into their bag.</li>
 * <li>Anything else that ends up on the floor (drops from boss minions and boss parts, items spilled when a bag is
 * full, experience orbs) is swept to the nearest fighter after a few seconds. Only an item a player threw down on
 * purpose is left alone for a while, so friends can still hand each other things.</li>
 * </ul>
 * Boss drops are handled by {@link BossLoot} (cancelled there and rolled per player).
 */
public final class DungeonFloor {
    /** Tag on an arrow stuck in a block; the game time it landed is kept in its persistent data. */
    static final String LANDED = "kingdom_core_landed";
    private static final String LANDED_AT = "kingdom_core_landed_at";
    /** How long a stuck arrow stays before it is cleared (ticks). */
    static final long ARROW_TICKS = 40;
    /** How long loose items and orbs may lie on a dungeon floor before they're swept up (ticks). */
    static final int SWEEP_AFTER_TICKS = 60;
    /** How long an item a player threw down stays for someone to pick it up (ticks). */
    static final int THROWN_TICKS = 20 * 60;
    /** How far away the nearest fighter can be to get drops from a kill no player landed. */
    static final double NEAREST_RANGE = 48;

    private DungeonFloor() {}

    /** Lowest priority: after quest items and weapon rolls are added, and skipped when {@link BossLoot} cancelled it. */
    public static void onDrops(LivingDropsEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player || !(dead.level() instanceof ServerLevel level) || !inDungeon(level)) return;
        ServerPlayer to = recipient(level, dead, QuestManager.killer(event.getSource()));
        if (to == null) return;
        List<ItemStack> items = new ArrayList<>();
        for (ItemEntity drop : event.getDrops()) items.add(drop.getItem());
        event.setCanceled(true);
        SharedLoot.give(to, items);
    }

    /** The killer if they're fighting in the dungeon, else the nearest fighter close by, else nobody. */
    static ServerPlayer recipient(ServerLevel level, Entity dead, ServerPlayer killer) {
        if (killer != null && killer.level() == level && killer.isAlive() && !DungeonManager.isSpirit(killer)) return killer;
        ServerPlayer best = null;
        double bestDist = NEAREST_RANGE * NEAREST_RANGE;
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator() || DungeonManager.isSpirit(p)) continue;
            double d = p.distanceToSqr(dead);
            if (d <= bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    /** Marks arrows that hit a block, so {@link #tick} can clear them. */
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof AbstractArrow arrow) || arrow instanceof ThrownTrident) return;
        if (!(arrow.level() instanceof ServerLevel level) || !inDungeon(level)) return;
        if (event.getRayTraceResult().getType() != HitResult.Type.BLOCK || arrow.getTags().contains(LANDED)) return;
        arrow.addTag(LANDED);
        arrow.getPersistentData().putLong(LANDED_AT, level.getGameTime());
    }

    /** Once a second: clear arrows that have been stuck for {@link #ARROW_TICKS}. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        ServerLevel level = server.getLevel(DungeonManager.DUNGEON_DIMENSION);
        if (level == null) return;
        long now = level.getGameTime();
        List<AbstractArrow> done = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof AbstractArrow arrow && arrow.getTags().contains(LANDED)
                    && now - arrow.getPersistentData().getLong(LANDED_AT) >= ARROW_TICKS) {
                done.add(arrow);
            }
        }
        for (AbstractArrow arrow : done) clear(arrow);
        sweep(level);
    }

    /**
     * Play test 2026-12-19 ("a lot of bullshit still is on the floor of dungeons"): loose items and experience orbs
     * that no drop rule caught go to the nearest fighter, or are cleared when nobody is near (the run is over and the
     * arena is about to reset anyway).
     * @return how many were swept up
     */
    static int sweep(ServerLevel level) {
        List<Entity> loose = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ItemEntity item && item.isAlive()) {
                boolean thrown = item.getOwner() instanceof Player;
                if (item.getAge() >= (thrown ? THROWN_TICKS : SWEEP_AFTER_TICKS)) loose.add(item);
            } else if (e instanceof ExperienceOrb orb && orb.isAlive() && orb.tickCount >= SWEEP_AFTER_TICKS) {
                loose.add(orb);
            }
        }
        for (Entity e : loose) {
            ServerPlayer to = recipient(level, e, null);
            if (e instanceof ItemEntity item && to != null) SharedLoot.give(to, List.of(item.getItem().copy()));
            else if (e instanceof ExperienceOrb orb && to != null) to.giveExperiencePoints(orb.getValue());
            e.discard();
        }
        return loose.size();
    }

    /** Gives a player's pick-up-able arrow back to them, then removes it. */
    static void clear(AbstractArrow arrow) {
        if (arrow.pickup == AbstractArrow.Pickup.ALLOWED && arrow.getOwner() instanceof ServerPlayer p && !p.getAbilities().instabuild) {
            ItemStack back = arrow.getPickupItemStackOrigin().copy();
            // straight back (not a "pick-up": your own arrow shouldn't count toward collections)
            if (!back.isEmpty() && !p.getInventory().add(back) && !back.isEmpty()) p.drop(back, false);
        }
        arrow.discard();
    }

    static boolean inDungeon(ServerLevel level) {
        return level.dimension().equals(DungeonManager.DUNGEON_DIMENSION);
    }
}
