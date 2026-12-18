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
 * Client only: the named places the server sends ("landmarks": town, buildings, boss gates, kingdoms) and how they
 * look on the maps. They go on Xaero's minimap and world map as waypoints (XaeroLandmarks) and get their names
 * written on both maps (LandmarkMinimapRenderer, WorldMapLabels), the way Xaero's own Waystones support and the
 * Open Parties and Claims mod add their places. Without Xaero's installed nothing here does anything.
 */
public final class MapLandmarks {
    public record Landmark(String id, String name, String kind, int x, int y, int z, boolean known) {
        public boolean isBuilding() {
            return kind.equals("building");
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

    /** Our waypoints on Xaero's maps right now, -1 without Xaero's Minimap (play test). */
    public static int xaeroWaypoints() {
        return minimapLoaded() && !xaeroBroken ? XaeroLandmarks.count() : -1;
    }

    /** Names written on the minimap last frame and their text scale, or null without Xaero's Minimap (play test). */
    public static float[] minimapNames() {
        return minimapLoaded() && !xaeroBroken ? new float[] {LandmarkMinimapRenderer.lastDrawn, LandmarkMinimapRenderer.lastScale} : null;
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
                        o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(), o.get("known").getAsBoolean()));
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
            default -> 0x8FC8FF; // other clans' kingdoms
        };
    }

    /** One or two letters on the Xaero's waypoint icon. */
    public static String symbol(Landmark l) {
        return switch (l.kind()) {
            case "town" -> "T";
            case "kingdom" -> "K";
            default -> l.name().isEmpty() ? "?" : l.name().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
        };
    }

    /** Which comes first when names would overlap: town, your kingdom, gates, clans, then buildings. */
    public static int priority(Landmark l) {
        return switch (l.kind()) {
            case "town" -> 0;
            case "kingdom" -> 1;
            case "gate" -> 2;
            case "clan" -> 3;
            default -> 4;
        };
    }

    /** The list in drawing order: most important first, nearest first within a kind. */
    public static List<Landmark> byPriority(double fromX, double fromZ) {
        List<Landmark> out = new ArrayList<>(list);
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
