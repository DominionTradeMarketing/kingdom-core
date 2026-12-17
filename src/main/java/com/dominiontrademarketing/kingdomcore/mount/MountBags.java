package com.dominiontrademarketing.kingdomcore.mount;

import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

/**
 * Saddlebags: extra storage that rides on whichever mount is out. Open them with /kingdom mount bags, the Mount
 * Journal, or by sneaking and right-clicking your mount. The items live in the player's stable data, not on the
 * mount, so a knocked-out or sent-home mount never takes anything with it.
 */
public final class MountBags {
    private MountBags() {}

    public static final int MAX_SLOTS = 27;
    /** How close the mount must be to reach into its bags. */
    static final double REACH = 6.0;

    /** A view onto the stored bag slots; everything is written back when the screen closes. */
    static final class BagContainer extends SimpleContainer {
        private final ServerPlayer owner;

        BagContainer(ServerPlayer owner, int slots) {
            super(slots);
            this.owner = owner;
            MountData.Stable s = Mounts.stable(owner);
            for (int i = 0; i < slots; i++) setItem(i, s.bags.get(i).copy());
        }

        void writeBack() {
            MountData.Stable s = Mounts.stable(owner);
            for (int i = 0; i < getContainerSize(); i++) s.bags.set(i, getItem(i).copy());
            MountData.get(owner.server).setDirty();
        }

        @Override
        public void setChanged() {
            super.setChanged();
            writeBack();
        }

        @Override
        public void stopOpen(Player player) {
            super.stopOpen(player);
            writeBack();
        }
    }

    /** Why the bags can't be opened right now, or null. */
    static String cantOpen(ServerPlayer player) {
        int rank = Mounts.stable(player).upgrade(MountUpgrade.SADDLEBAGS);
        if (rank <= 0) return "Your mount has no saddlebags yet. The Stablemaster sells them.";
        MountEntity out = Mounts.outFor(player);
        if (out == null) return "Whistle your mount first (Alt+R): the bags ride on its saddle.";
        if (player.getVehicle() != out && out.distanceTo(player) > REACH) return "Get closer to your mount to reach its bags.";
        return null;
    }

    public static Component open(ServerPlayer player) {
        String no = cantOpen(player);
        if (no != null) return Chat.error(no);
        int rows = Math.min(3, Mounts.stable(player).upgrade(MountUpgrade.SADDLEBAGS));
        BagContainer bags = new BagContainer(player, rows * 9);
        MenuType<ChestMenu> type = rows == 1 ? MenuType.GENERIC_9x1 : rows == 2 ? MenuType.GENERIC_9x2 : MenuType.GENERIC_9x3;
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new ChestMenu(type, id, inv, bags, rows),
                Component.literal("Saddlebags")));
        player.level().playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.8f, 1.0f);
        return Component.empty();
    }

    /** How many slots hold something (for menus). */
    static int used(MountData.Stable s) {
        int n = 0;
        for (ItemStack st : s.bags) if (!st.isEmpty()) n++;
        return n;
    }
}
