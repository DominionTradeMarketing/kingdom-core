package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.combat.RangedFeel;
import com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Archers keep moving while drawing a bow. Vanilla cuts move input to 20% while an item is in use; for an Archer
 * drawing a bow or crossbow the input is raised first, so they keep {@link RangedFeel#DRAW_MOVE_FACTOR} x 20% = 60%.
 * Either order of the two steps gives the same result. Movement is client-driven, so this only needs the client.
 */
public final class RangedFeelClient {
    private RangedFeelClient() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(RangedFeelClient::onMovementInput);
        NeoForge.EVENT_BUS.addListener(RangedFeelClient::onClientTick);
    }

    /** Shots fired by holding the button (for the play test). */
    public static int autoShots = 0;

    /**
     * Hold to fire: once an Archer's bow is fully drawn (0.5 s) the arrow flies by itself, and because the button is
     * still down Minecraft starts the next draw on the following tick. Sneaking holds the shot (for a heavy shot or to
     * wait for the moment), the way it always worked.
     */
    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || mc.gameMode == null || !drawingBow(p) || !(p.getUseItem().getItem() instanceof BowItem)) return;
        if (p.isShiftKeyDown() || p.getTicksUsingItem() < RangedFeel.FULL_DRAW_TICKS) return;
        mc.gameMode.releaseUsingItem(p);
        autoShots++;
    }

    /** Bow pull for the held-bow animation: an Archer's bow looks fully drawn when it is (10 ticks, not 20). */
    public static float pull(Player p, int ticksUsing) {
        return ticksUsing * (ArcherAmmo.isArcher(p) ? RangedFeel.ARCHER_DRAW_SPEED : 1f) / 20f;
    }

    private static void onMovementInput(MovementInputUpdateEvent event) {
        Player p = event.getEntity();
        if (!drawingBow(p)) return;
        Input in = event.getInput();
        in.leftImpulse *= RangedFeel.DRAW_MOVE_FACTOR;
        in.forwardImpulse *= RangedFeel.DRAW_MOVE_FACTOR;
    }

    /** True while an Archer (not riding) is drawing a bow or loading a crossbow. */
    public static boolean drawingBow(Player p) {
        return p.isUsingItem() && !p.isPassenger() && p.getUseItem().getItem() instanceof ProjectileWeaponItem && ArcherAmmo.isArcher(p);
    }
}
