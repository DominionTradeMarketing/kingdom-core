package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import xaero.common.HudMod;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.waypoint.set.WaypointSet;
import xaero.hud.minimap.waypoint.thirdparty.ThirdPartyWaypoints;
import xaero.hud.minimap.world.MinimapWorld;
import xaero.hud.minimap.world.container.MinimapWorldContainer;
import xaero.hud.minimap.world.container.MinimapWorldRootContainer;

/**
 * Client only, needs Xaero's Minimap (only loaded when it's installed; built against 26.6.0, the pack's version).
 * Adds our minimap marker renderer (LandmarkMinimapRenderer) to Xaero's minimap.
 * <p>
 * Until 2026-12-18 every landmark was also a Xaero's waypoint: a big letter pin on both maps and, for the town, gates
 * and kingdom, a letter with a distance floating in the world. Play test: "these markers are so annoying". Now we draw
 * our own small icons instead, so this empties our old waypoint group, and once per world removes the town building
 * and wild site waypoints players added from our old "xaero-waypoint" chat lines (only waypoints whose name and spot
 * match one of our places, so the player's own waypoints are never touched).
 */
final class XaeroLandmarks {
    static final ResourceLocation ORIGIN = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "landmarks");

    private static boolean rendererAdded;
    private static Object clearedIn;
    private static int cleanedVersion = -1;
    private static Object cleanedWorld;
    private static int removed;

    private XaeroLandmarks() {}

    /** Waypoints left in our old group (should be 0), or -1 before the minimap has a world (play test). */
    static int ourWaypoints() {
        MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
        if (session == null || !(clearedIn instanceof MinimapWorldContainer c)) return -1;
        return c.getThirdPartyWaypointManager().get(ORIGIN).getCount();
    }

    /** Old chat-added waypoints removed this session (play test). */
    static int removedOld() {
        return removed;
    }

    /** Once a second: adds the minimap renderer once, empties our old waypoint group, tidies old chat waypoints. */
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
        if (clearedIn != container) {
            ThirdPartyWaypoints group = container.getThirdPartyWaypointManager().get(ORIGIN);
            group.clear();
            clearedIn = container;
        }
        MinimapWorld world = session.getWorldManager().getCurrentWorld();
        if (world == null || MapLandmarks.all().isEmpty()) return;
        if (cleanedVersion == MapLandmarks.version() && cleanedWorld == world) return;
        cleanedVersion = MapLandmarks.version();
        cleanedWorld = world;
        int n = removeOldChatWaypoints(world);
        if (n > 0) {
            removed += n;
            try {
                session.getWorldManagerIO().saveWorld(world);
            } catch (java.io.IOException e) {
                KingdomCore.LOGGER.warn("Kingdom Core: couldn't save Xaero's waypoints after tidying them", e);
            }
            KingdomCore.LOGGER.info("Kingdom Core: removed {} old town/site waypoints from Xaero's (now shown as map icons)", n);
        }
    }

    /** Removes waypoints named like one of our buildings or wild sites, within 12 blocks of it. */
    private static int removeOldChatWaypoints(MinimapWorld world) {
        int n = 0;
        for (WaypointSet set : world.getIterableWaypointSets()) {
            List<Waypoint> drop = new ArrayList<>();
            for (Waypoint w : set.getWaypoints()) {
                if (w.isTemporary() || w.getName() == null) continue;
                String name = w.getName().toLowerCase(Locale.ROOT);
                for (MapLandmarks.Landmark l : MapLandmarks.all()) {
                    if (!l.isBuilding() && !l.kind().equals("site")) continue;
                    if (!l.name().toLowerCase(Locale.ROOT).equals(name)) continue;
                    if (Math.abs(w.getX() - l.x()) <= 12 && Math.abs(w.getZ() - l.z()) <= 12) {
                        drop.add(w);
                        break;
                    }
                }
            }
            if (!drop.isEmpty()) {
                set.removeAll(drop);
                n += drop.size();
            }
        }
        return n;
    }
}
