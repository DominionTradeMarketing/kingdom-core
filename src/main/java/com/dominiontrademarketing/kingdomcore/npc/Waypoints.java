package com.dominiontrademarketing.kingdomcore.npc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * A place a player asked to be shown (by the Gate Guard or Dungeon Scout). While set, the HUD's
 * "next step" arrow points there instead. Cleared on arrival, by /kingdom waypoint clear, or on logout.
 */
public final class Waypoints {
    public record Waypoint(String label, GlobalPos pos) {}

    private static final Map<UUID, Waypoint> ACTIVE = new HashMap<>();
    private static final double ARRIVED = 8.0;

    private Waypoints() {}

    public static void set(ServerPlayer player, String label, GlobalPos pos) {
        ACTIVE.put(player.getUUID(), new Waypoint(label, pos));
    }

    public static boolean clear(ServerPlayer player) {
        return ACTIVE.remove(player.getUUID()) != null;
    }

    public static void forget(UUID player) {
        ACTIVE.remove(player);
    }

    /** The player's waypoint, or null. Clears it (and says so) once they've arrived. */
    @Nullable
    public static Waypoint get(ServerPlayer player) {
        Waypoint w = ACTIVE.get(player.getUUID());
        if (w == null) return null;
        if (w.pos().dimension().equals(player.level().dimension())
                && w.pos().pos().getCenter().distanceToSqr(player.position()) < ARRIVED * ARRIVED) {
            ACTIVE.remove(player.getUUID());
            player.displayClientMessage(Component.literal("You've arrived.").withStyle(ChatFormatting.GREEN), true);
            return null;
        }
        return w;
    }
}
