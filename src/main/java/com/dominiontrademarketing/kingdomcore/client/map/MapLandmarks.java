package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.client.ClientState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: the named places the server sends ("landmarks": town, buildings, boss gates, kingdoms, wild sites) and
 * how they look on the maps. Play test 2026-12-18: Xaero's letter pins were "so annoying" (big pins stacked over the
 * town, long names everywhere, letters floating in the world with distances). So, after how WoW, ESO, Breath of the
 * Wild and Wynncraft maps do it, we draw our own markers and no longer make Xaero's waypoints: one small icon per kind
 * (MapIcons), the town's buildings folded into one town icon until you zoom in, names only where they fit or on hover,
 * nothing in the world except the HUD's goal arrow, and a Map key to turn kinds off (MapPrefs). World map:
 * WorldMapLabels; minimap: LandmarkMinimapRenderer. Without Xaero's installed nothing here does anything.
 */
public final class MapLandmarks {
    /** {@code travel} is the fast travel point id this place opens on a right-click, or "". */
    public record Landmark(String id, String name, String kind, int x, int y, int z, boolean known, String travel) {
        public boolean isBuilding() {
            return kind.equals("building");
        }

        public boolean isGoal() {
            return kind.equals("goal");
        }
    }

    private static List<Landmark> list = List.of();
    private static String lastJson = "";
    private static int version;
    private static boolean xaeroBroken;

    private MapLandmarks() {}

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(MapLandmarks::onClientTick);
        NeoForge.EVENT_BUS.addListener(MapLandmarks::onLoggingOut);
        WorldMapLabels.init();
        RadarTidy.apply();
    }

    /** Every landmark from the last sync. */
    public static List<Landmark> all() {
        return list;
    }

    /** Goes up each time the server sends a different list (so the Xaero side knows to redo its waypoints). */
    public static int version() {
        return version;
    }

    /** Our waypoints in Xaero's waypoint list: always 0 now (we draw our own icons), -1 without Xaero's (play test). */
    public static int xaeroWaypoints() {
        if (!minimapLoaded() || xaeroBroken) return -1;
        try {
            return XaeroLandmarks.ourWaypoints();
        } catch (LinkageError | RuntimeException e) {
            return -1;
        }
    }

    /**
     * Minimap last frame: {icons drawn, names drawn, goal drawn (1/0), goal at the edge (1/0)}, or null without
     * Xaero's Minimap (play test).
     */
    public static int[] minimapMarkers() {
        return minimapLoaded() && !xaeroBroken ? new int[] {LandmarkMinimapRenderer.lastIcons, LandmarkMinimapRenderer.lastDrawn,
                LandmarkMinimapRenderer.lastGoal, LandmarkMinimapRenderer.lastGoalEdge} : null;
    }

    public static boolean minimapLoaded() {
        return ModList.get() != null && ModList.get().isLoaded("xaerominimap");
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (mc.player.tickCount % 10 == 0) refresh();
        if (!xaeroBroken && minimapLoaded() && mc.player.tickCount % 20 == 5) {
            try {
                XaeroLandmarks.tick();
            } catch (LinkageError | RuntimeException e) {
                // a Xaero's version we weren't built against: keep the game running, just without names on the map
                xaeroBroken = true;
                KingdomCore.LOGGER.warn("Kingdom Core: couldn't put landmarks on Xaero's maps", e);
            }
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        list = List.of();
        BiomeLabels.clear();
        lastJson = "";
        version++;
    }

    /** Reads the landmarks from the latest sync, if they changed. */
    static void refresh() {
        JsonObject state = ClientState.get();
        JsonElement arr = state.get("landmarks");
        String json = arr == null ? "" : arr.toString();
        if (json.equals(lastJson)) return;
        lastJson = json;
        List<Landmark> out = new ArrayList<>();
        if (arr != null && arr.isJsonArray()) {
            for (JsonElement e : arr.getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                out.add(new Landmark(o.get("id").getAsString(), o.get("name").getAsString(), o.get("kind").getAsString(),
                        o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(), o.get("known").getAsBoolean(),
                        o.has("travel") ? o.get("travel").getAsString() : ""));
            }
        }
        list = List.copyOf(out);
        version++;
    }

    // ------------------------------------------------------------ look

    /** Name text colour on the maps (RGB). Undiscovered gates are grey, so players see where they haven't been. */
    public static int textColor(Landmark l) {
        return switch (l.kind()) {
            case "town" -> 0xFFD966;
            case "building" -> 0xFFFFFF;
            case "gate" -> l.known() ? 0xFF7A6B : 0xB8B8B8;
            case "kingdom" -> 0xE29BFF;
            case "site" -> l.known() ? 0x8FE0B0 : 0xB8B8B8;
            case "tower" -> 0x9FE6F0;
            case "goal" -> 0xFFE680;
            default -> 0x8FC8FF; // other clans' kingdoms
        };
    }

    /**
     * The HUD's current goal (the quest target, a grave, a "show me the way" place) as a map marker, or null when it
     * has no place in this dimension. The only marker that also shows at the minimap's edge when it's off the map.
     */
    @javax.annotation.Nullable
    public static Landmark goal() {
        JsonObject g = ClientState.goal();
        if (g == null || !g.has("x") || !g.has("z") || ClientState.bool(g, "elsewhere")) return null;
        String text = ClientState.str(g, "text");
        return new Landmark("goal", text.isEmpty() ? "Quest target" : text, "goal", (int) Math.floor(g.get("x").getAsDouble()),
                g.has("y") ? g.get("y").getAsInt() : 64, (int) Math.floor(g.get("z").getAsDouble()), true, "");
    }

    /** Which comes first when names would overlap: town, your kingdom, gates, clans, then buildings. */
    public static int priority(Landmark l) {
        return switch (l.kind()) {
            case "goal" -> -1;
            case "town" -> 0;
            case "kingdom" -> 1;
            case "gate" -> 2;
            case "clan" -> 3;
            case "tower" -> 4;
            case "site" -> 5;
            default -> 6;
        };
    }

    /** The list in drawing order, the goal included: most important first, nearest first within a kind. */
    public static List<Landmark> byPriority(double fromX, double fromZ) {
        List<Landmark> out = new ArrayList<>(list);
        Landmark goal = goal();
        if (goal != null) out.add(goal);
        out.sort((a, b) -> {
            int c = Integer.compare(priority(a), priority(b));
            if (c != 0) return c;
            return Double.compare(dist2(a, fromX, fromZ), dist2(b, fromX, fromZ));
        });
        return out;
    }

    private static double dist2(Landmark l, double x, double z) {
        double dx = l.x() + 0.5 - x, dz = l.z() + 0.5 - z;
        return dx * dx + dz * dz;
    }

    /**
     * Draws a name with a dark backing in the current pose, centred on {@code cx} with its top at {@code top}, at
     * {@code scale}, unless it would overlap a name already drawn this frame ({@code taken} holds their boxes in
     * screen space). Returns true if it was drawn.
     */
    public static boolean label(GuiGraphics g, Font font, String text, int color, float cx, float top, float scale,
            List<float[]> taken) {
        int w = font.width(text);
        var pose = g.pose();
        pose.pushPose();
        pose.scale(scale, scale, 1);
        float lx = cx / scale - w / 2f, ly = top / scale;
        org.joml.Matrix4f m = pose.last().pose();
        org.joml.Vector3f a = m.transformPosition(lx - 2, ly - 1, 0, new org.joml.Vector3f());
        org.joml.Vector3f b = m.transformPosition(lx + w + 2, ly + font.lineHeight, 0, new org.joml.Vector3f());
        float[] box = {Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y)};
        for (float[] r : taken) {
            if (box[0] < r[2] && box[2] > r[0] && box[1] < r[3] && box[3] > r[1]) {
                pose.popPose();
                return false;
            }
        }
        taken.add(box);
        int left = Math.round(lx), t = Math.round(ly);
        g.fill(left - 2, t - 1, left + w + 2, t + font.lineHeight, 0xA0000000);
        g.drawString(font, text, left, t, 0xFF000000 | color, false);
        pose.popPose();
        return true;
    }
}
