package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Item magnet (Draft): loose loot within {@link #RANGE} blocks drifts to the player, so nobody has to walk over every
 * drop after a fight. On by default; turn it off in the pouch screen. Leaves alone items another player threw (so
 * handing a friend something still works), items that can't be picked up yet, and items that wouldn't fit anywhere.
 */
public final class Magnet {
    /** Draft: how far the magnet reaches, in blocks. */
    public static final double RANGE = 6.0;
    private static final double SPEED = 0.45;

    private Magnet() {}

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 2 != 0) return;
        KingdomData data = KingdomData.get(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            PlayerRecord r = data.player(p.getUUID());
            if (!r.magnet) continue;
            pull(p, r);
        }
    }

    /** Pulls loose items toward one player. Returns how many items it moved (the boot check uses it). */
    public static int pull(ServerPlayer p, PlayerRecord r) {
        AABB box = p.getBoundingBox().inflate(RANGE);
        List<ItemEntity> items = p.level().getEntitiesOfClass(ItemEntity.class, box, e -> attracts(p, r, e));
        Vec3 to = p.position().add(0, 0.6, 0);
        int moved = 0;
        for (ItemEntity e : items) {
            Vec3 d = to.subtract(e.position());
            double dist = d.length();
            if (dist < 0.4 || dist > RANGE + 1) continue;
            e.setDeltaMovement(d.normalize().scale(Math.min(SPEED, 0.12 + dist * 0.1)));
            e.hasImpulse = true;
            moved++;
        }
        return moved;
    }

    static boolean attracts(ServerPlayer p, PlayerRecord r, ItemEntity e) {
        if (!e.isAlive() || e.hasPickUpDelay()) return false;
        Entity thrower = e.getOwner();
        if (thrower instanceof Player && thrower != p) return false;
        if (thrower == p && e.getAge() < 20 * 60) return false; // something you just threw down stays put
        ItemStack stack = e.getItem();
        if (r.pouchAuto && Pouch.fits(stack)) return true;
        return fitsInInventory(p, stack);
    }

    private static boolean fitsInInventory(ServerPlayer p, ItemStack stack) {
        var inv = p.getInventory();
        if (inv.getFreeSlot() >= 0) return true;
        return inv.getSlotWithRemainingSpace(stack) >= 0;
    }

    /** Boot check with a fake player: pulls a nearby drop, leaves one a friend threw. */
    public static String selfTest(ServerPlayer p) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
        r.magnet = true;
        p.getInventory().clearContent();
        ItemEntity loot = new ItemEntity(p.level(), p.getX() + 4, p.getY() + 0.5, p.getZ(), new ItemStack(net.minecraft.world.item.Items.ROTTEN_FLESH, 2), 0, 0, 0);
        loot.setNoPickUpDelay();
        p.level().addFreshEntity(loot);
        ItemEntity far = new ItemEntity(p.level(), p.getX() + RANGE + 4, p.getY() + 0.5, p.getZ(), new ItemStack(net.minecraft.world.item.Items.ROTTEN_FLESH), 0, 0, 0);
        far.setNoPickUpDelay();
        p.level().addFreshEntity(far);
        double before = loot.distanceTo(p);
        int moved = pull(p, r);
        if (moved < 1) bad.add("moved no items");
        if (loot.getDeltaMovement().x >= 0) bad.add("near drop not pulled toward the player " + loot.getDeltaMovement());
        if (far.getDeltaMovement().horizontalDistanceSqr() > 1e-6) bad.add("far drop pulled");
        // a full inventory with no room: plain items stay put, pouch items still come
        for (int i = 0; i < p.getInventory().items.size(); i++) p.getInventory().items.set(i, new ItemStack(net.minecraft.world.item.Items.DIRT, 64));
        ItemEntity cobble = new ItemEntity(p.level(), p.getX() + 3, p.getY() + 0.5, p.getZ(), new ItemStack(net.minecraft.world.item.Items.COBBLESTONE), 0, 0, 0);
        cobble.setNoPickUpDelay();
        p.level().addFreshEntity(cobble);
        r.pouchAuto = true;
        if (attracts(p, r, cobble)) bad.add("pulls cobblestone into a full inventory");
        if (!attracts(p, r, loot)) bad.add("doesn't pull a pouch item when the inventory is full");
        loot.discard();
        far.discard();
        cobble.discard();
        p.getInventory().clearContent();
        if (before <= 0) bad.add("setup");
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
