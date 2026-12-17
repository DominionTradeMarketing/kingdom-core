package com.dominiontrademarketing.kingdomcore.client.map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import xaero.common.HudMod;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.common.minimap.waypoints.WaypointVisibilityType;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.waypoint.WaypointColor;
import xaero.hud.minimap.waypoint.WaypointPurpose;
import xaero.hud.minimap.waypoint.thirdparty.ThirdPartyWaypoints;
import xaero.hud.minimap.world.container.MinimapWorldContainer;
import xaero.hud.minimap.world.container.MinimapWorldRootContainer;

/**
 * Client only, needs Xaero's Minimap (only loaded when it's installed; built against 26.6.0, the pack's version).
 * Puts the landmarks on Xaero's maps through its third-party waypoint API, the same way Xaero's own Waystones
 * support does (xaero.hud.compat.mods.SupportWaystones): one "kingdom_core:landmarks" group in the overworld's
 * waypoint container. These waypoints aren't saved to the player's waypoint files and can't be edited away, and
 * they come back on every join. Also adds the renderer that writes the names on the minimap.
 */
final class XaeroLandmarks {
    static final ResourceLocation ORIGIN = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "landmarks");

    private static boolean rendererAdded;
    private static int appliedVersion = -1;
    private static Object appliedTo;
    private static int count;

    private XaeroLandmarks() {}

    /** Waypoints in our group right now (play test). */
    static int count() {
        return count;
    }

    /** Once a second: adds the minimap name renderer once, and redoes the waypoints when the list or world changed. */
    static void tick() {
        if (HudMod.INSTANCE == null) return;
        if (!rendererAdded) {
            HudMod.INSTANCE.getMinimap().getOverMapRendererHandler().add(LandmarkMinimapRenderer.create());
            rendererAdded = true;
        }
        MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
        if (session == null) return;
        MinimapWorldRootContainer root = session.getWorldManager().getAutoRootContainer();
        if (root == null) return;
        String dim = session.getDimensionHelper().getDimensionDirectoryName(Level.OVERWORLD);
        MinimapWorldContainer container = root.addSubContainer(root.getPath().resolve(dim));
        if (appliedVersion == MapLandmarks.version() && appliedTo == container) return;
        ThirdPartyWaypoints group = container.getThirdPartyWaypointManager().get(ORIGIN);
        if (!group.hasEnabledStateGetter()) group.setEnabledStateGetter(() -> true);
        group.clear();
        int n = 0;
        for (MapLandmarks.Landmark l : MapLandmarks.all()) {
            Waypoint w = new Waypoint(l.x(), l.y(), l.z(), l.name(), MapLandmarks.symbol(l), color(l), WaypointPurpose.NORMAL);
            // buildings only on the world map (the minimap gets their names from our renderer, and in town the
            // floating names already say it); the big places everywhere, so the minimap edge points to them
            w.setVisibility(l.isBuilding() ? WaypointVisibilityType.WORLD_MAP_LOCAL : WaypointVisibilityType.GLOBAL);
            group.add(l.id(), w);
            n++;
        }
        count = n;
        appliedVersion = MapLandmarks.version();
        appliedTo = container;
        KingdomCore.LOGGER.info("Kingdom Core: {} landmarks on Xaero's maps", n);
    }

    private static WaypointColor color(MapLandmarks.Landmark l) {
        return switch (l.kind()) {
            case "town" -> WaypointColor.GOLD;
            case "building" -> WaypointColor.DARK_AQUA;
            case "gate" -> l.known() ? WaypointColor.RED : WaypointColor.DARK_GRAY;
            case "kingdom" -> WaypointColor.PURPLE;
            default -> WaypointColor.BLUE;
        };
    }
}
