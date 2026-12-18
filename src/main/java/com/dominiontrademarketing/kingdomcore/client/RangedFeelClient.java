package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.combat.RangedFeel;
import com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo;

import net.minecraft.client.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ProjectileWeaponItem;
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
