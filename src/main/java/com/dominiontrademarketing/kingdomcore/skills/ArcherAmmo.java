package com.dominiontrademarketing.kingdomcore.skills;

import java.util.function.Predicate;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.neoforged.neoforge.event.entity.living.LivingGetProjectileEvent;

/**
 * Archers never run out of arrows: with any bow or crossbow and no arrows (or plain arrows) in the bag they shoot a
 * free arrow that can't be picked up (so it can't be farmed). Tipped and spectral arrows in the bag are still used
 * and used up as normal. Other classes need arrows. Runs on both sides: the client must agree the bow can be drawn.
 */
public final class ArcherAmmo {
    public static final String ARCHER = "archer";

    /** Set by the client: is the local player an Archer (from the class the server synced)? */
    public static Predicate<Player> clientIsArcher = p -> false;

    private ArcherAmmo() {}

    public static boolean isArcher(Player player) {
        if (player instanceof ServerPlayer sp) {
            return ARCHER.equals(com.dominiontrademarketing.kingdomcore.data.Definitions.family(KingdomData.get(sp.server).player(sp.getUUID()).classId));
        }
        return player.level().isClientSide() && clientIsArcher.test(player);
    }

    public static void onGetProjectile(LivingGetProjectileEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.hasInfiniteMaterials()) return;
        if (!(event.getProjectileWeaponItemStack().getItem() instanceof ProjectileWeaponItem)) return;
        ItemStack found = event.getProjectileItemStack();
        if (!found.isEmpty() && !found.is(Items.ARROW)) return; // special arrows (tipped, spectral, rockets) work as normal
        if (!isArcher(player)) return;
        event.setProjectileItemStack(freeArrow());
    }

    /** A plain arrow that isn't from the bag: shooting it costs nothing and the arrow can't be picked up. */
    public static ItemStack freeArrow() {
        ItemStack arrow = new ItemStack(Items.ARROW);
        arrow.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        return arrow;
    }
}
