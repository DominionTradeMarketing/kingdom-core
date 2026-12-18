package com.dominiontrademarketing.kingdomcore.client.map;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.client.TravelClient;
import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: our markers on Xaero's full-screen world map (M), after how WoW, ESO, Breath of the Wild and Wynncraft
 * show places (play test 2026-12-18: the old letter pins were "so annoying"):
 * <ul>
 * <li>One small icon per kind of place (MapIcons); icons that would sit on top of each other fold into one with a
 * "+2" count, and hovering lists them all.</li>
 * <li>Zoomed out, the town is one icon; zoom in on it and its buildings appear as dots, with names once there's room.</li>
 * <li>Names only for the main places and only where they fit, at the same size whatever the GUI scale. Gates not
 * found yet have no name, just a grey "?" badge.</li>
 * <li>Hover an icon: name, kind, distance, and "Right-click: fast travel" where you can travel. Right-click opens the
 * Fast Travel map with that place picked.</li>
 * <li>The HUD goal (quest target) as a gold diamond.</li>
 * <li>A "Map key" button opens the legend, where each kind and the names can be turned off (MapPrefs).</li>
 * </ul>
 * The map's camera is read from its
 * screen (xaero.map.gui.GuiMap fields cameraX, cameraZ and scale, which is window pixels per block): a block at
 * x lands at window pixel width / 2 + (x - cameraX) * scale, the same sum GuiMap uses for the block under the mouse.
 */
public final class WorldMapLabels {
    private static Field cameraX, cameraZ, scale, mouseX, mouseZ;
    private static boolean failed;
    /** Names drawn on the last frame, and the landmarks that were on screen (play test). */
    private static int lastDrawn, lastOnScreen;
    /** Icons drawn and icons folded into another last frame (play test). */
    private static int lastIcons, lastFolded;
    private static boolean keyOpen;
    /** The fast travel point to pick when the Fast Travel map opens (right-click on an icon). */
    private static String pendingTravel;
    /** The icons drawn last frame, for hover and right-click: gui x, y, then the landmarks folded there. */
    private record Spot(float x, float y, List<MapLandmarks.Landmark> here) {}
    private static final List<Spot> SPOTS = new ArrayList<>();

    private WorldMapLabels() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(WorldMapLabels::onRender);
        NeoForge.EVENT_BUS.addListener(WorldMapLabels::onInit);
        NeoForge.EVENT_BUS.addListener(WorldMapLabels::onMouse);
    }

    public static int lastIcons() {
        return lastIcons;
    }

    public static int lastFolded() {
        return lastFolded;
    }

    /** Opens or closes the Map key (play test does what a click on the button does). */
    public static void setKeyOpen(boolean open) {
        keyOpen = open;
    }

    public static int lastDrawn() {
        return lastDrawn;
    }

    public static int lastOnScreen() {
        return lastOnScreen;
    }

    /** cameraX, cameraZ and window pixels per block of an open Xaero's world map, or null. */
    @Nullable
    public static double[] camera(Screen screen) {
        if (failed || !TravelClient.isXaeroWorldMap(screen)) return null;
        try {
            if (cameraX == null) {
                Class<?> c = screen.getClass();
                cameraX = field(c, "cameraX");
                cameraZ = field(c, "cameraZ");
                scale = field(c, "scale");
                mouseX = field(c, "mouseBlockPosX");
                mouseZ = field(c, "mouseBlockPosZ");
            }
            return new double[] {cameraX.getDouble(screen), cameraZ.getDouble(screen), scale.getDouble(screen)};
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            KingdomCore.LOGGER.warn("Kingdom Core: can't read Xaero's world map camera, no names on it", e);
            return null;
        }
    }

    /** The block Xaero's says is under the mouse, {x, z} (play test: checks our sum matches Xaero's). */
    @Nullable
    public static int[] xaeroMouseBlock(Screen screen) {
        if (camera(screen) == null) return null;
        try {
            return new int[] {mouseX.getInt(screen), mouseZ.getInt(screen)};
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** Block x/z to GUI x/y on the open world map. */
    public static double[] toGui(double[] cam, double x, double z) {
        Window w = Minecraft.getInstance().getWindow();
        double gs = w.getGuiScale();
        return new double[] {(w.getWidth() / 2.0 + (x - cam[0]) * cam[2]) / gs, (w.getHeight() / 2.0 + (z - cam[1]) * cam[2]) / gs};
    }

    /** Window pixel to the block under it, by the same sum Xaero's GuiMap uses. */
    public static double[] toBlock(double[] cam, double windowX, double windowY) {
        Window w = Minecraft.getInstance().getWindow();
        return new double[] {cam[0] + (windowX - w.getWidth() / 2) / cam[2], cam[1] + (windowY - w.getHeight() / 2) / cam[2]};
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    // ------------------------------------------------------------ drawing

    /**
     * Gui units per icon pixel and the name text scale: 2 window pixels per icon/font pixel at any GUI scale, so they
     * are the same size everywhere and every font pixel is a whole number of screen pixels (the UI design system's rule).
     */
    private static float iconUnit(double gs) {
        return (float) (2.0 / gs);
    }

    private static float textScale(double gs) {
        return (float) (2.0 / gs);
    }

    /** Whether a landmark shows at this zoom (window pixels per block): the town folds its buildings away zoomed out. */
    public static boolean visibleAt(MapLandmarks.Landmark l, double zoom) {
        if (!MapPrefs.shown(l.kind())) return false;
        if (l.isBuilding()) return zoom >= 1.5;
        if (l.kind().equals("town")) return zoom < 1.5;
        return true;
    }

    /** Whether its name is written (not only on hover). */
    static boolean namedAt(MapLandmarks.Landmark l, double zoom) {
        if (!MapPrefs.shown("names") || l.isGoal()) return false;
        if ((l.kind().equals("gate") || l.kind().equals("site")) && !l.known()) return false;
        if (l.isBuilding()) return zoom >= 2.5;
        return zoom >= 0.3;
    }

    private static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        Minecraft mc = Minecraft.getInstance();
        if (!TravelClient.isXaeroWorldMap(screen) || mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) return;
        double[] cam = camera(screen);
        if (cam == null || cam[2] <= 0) return;
        GuiGraphics g = event.getGuiGraphics();
        double gs = mc.getWindow().getGuiScale();
        float unit = iconUnit(gs), ts = textScale(gs);
        float half = MapIcons.SIZE * unit / 2f;
        List<float[]> taken = new ArrayList<>();
        int drawn = 0, onScreen = 0, icons = 0, folded = 0;
        SPOTS.clear();
        g.pose().pushPose();
        g.pose().translate(0, 0, 900); // above the map and its icons
        // pass 1: place icons, most important first; one that would cover a placed icon folds into it
        List<MapLandmarks.Landmark> order = MapLandmarks.byPriority(cam[0], cam[1]);
        for (MapLandmarks.Landmark l : order) {
            if (!visibleAt(l, cam[2])) continue;
            double[] p = toGui(cam, l.x() + 0.5, l.z() + 0.5);
            if (p[0] < -20 || p[1] < -20 || p[0] > screen.width + 20 || p[1] > screen.height + 20) continue;
            onScreen++;
            Spot into = null;
            float near = l.isBuilding() ? half * 0.9f : half * 1.6f;
            for (Spot sp : SPOTS) {
                if (Math.abs(sp.x() - p[0]) < near && Math.abs(sp.y() - p[1]) < near && !sp.here().get(0).isGoal()) {
                    into = sp;
                    break;
                }
            }
            if (into != null) {
                into.here().add(l);
                folded++;
                continue;
            }
            List<MapLandmarks.Landmark> here = new ArrayList<>();
            here.add(l);
            SPOTS.add(new Spot((float) p[0], (float) p[1], here));
        }
        // pass 2: draw from least to most important, so the important ones are on top; names after all icons
        for (int i = SPOTS.size() - 1; i >= 0; i--) {
            Spot sp = SPOTS.get(i);
            MapLandmarks.Landmark l = sp.here().get(0);
            String crest = l.kind().equals("kingdom") || l.kind().equals("clan") ? com.dominiontrademarketing.kingdomcore.client.Crest.ofClan(l.name()) : "";
            if (!crest.isEmpty()) com.dominiontrademarketing.kingdomcore.client.Crest.drawCentered(g, crest, sp.x(), sp.y(), 14 * unit);
            else MapIcons.draw(g, l.kind(), l.known(), sp.x(), sp.y(), l.isBuilding() ? unit * 0.8f : unit, 255);
            icons++;
            if (sp.here().size() > 1) {
                String more = "+" + (sp.here().size() - 1);
                g.pose().pushPose();
                g.pose().translate(sp.x() + half - 1, sp.y() - half - 2, 0);
                g.pose().scale(ts, ts, 1);
                g.fill(-1, -1, mc.font.width(more) + 1, mc.font.lineHeight - 1, 0xC0000000);
                g.drawString(mc.font, more, 0, 0, 0xFFFFFFFF, false);
                g.pose().popPose();
            }
            if (!l.isBuilding()) taken.add(new float[] {sp.x() - half, sp.y() - half, sp.x() + half, sp.y() + half});
        }
        for (Spot sp : SPOTS) {
            MapLandmarks.Landmark l = sp.here().get(0);
            if (!namedAt(l, cam[2])) continue;
            float top = sp.y() + (l.isBuilding() ? 3 * unit : half + 1);
            if (MapLandmarks.label(g, mc.font, l.name(), MapLandmarks.textColor(l), sp.x(), top, ts, taken)) drawn++;
        }
        // biome region names go in the space the markers left, then the biome under the mouse
        BiomeLabels.draw(g, mc.font, cam, screen.width, screen.height, gs, taken);
        BiomeLabels.drawHover(g, mc.font, cam, mc.mouseHandler.xpos(), mc.mouseHandler.ypos(), screen.width, screen.height);
        g.pose().translate(0, 0, 50);
        Spot hover = spotAt(event.getMouseX(), event.getMouseY(), gs);
        if (hover != null && !overKey(screen, event.getMouseX(), event.getMouseY())) tooltip(g, mc, hover, event.getMouseX(), event.getMouseY(), screen);
        if (keyOpen) drawKey(g, mc, screen, event.getMouseX(), event.getMouseY());
        g.pose().popPose();
        lastDrawn = drawn;
        lastOnScreen = onScreen;
        lastIcons = icons;
        lastFolded = folded;
    }

    @Nullable
    private static Spot spotAt(double mx, double my, double gs) {
        float r = MapIcons.SIZE * iconUnit(gs) / 2f + 2;
        Spot best = null;
        double bestD = Double.MAX_VALUE;
        for (Spot sp : SPOTS) {
            double dx = sp.x() - mx, dy = sp.y() - my;
            if (Math.abs(dx) <= r && Math.abs(dy) <= r && dx * dx + dy * dy < bestD) {
                bestD = dx * dx + dy * dy;
                best = sp;
            }
        }
        return best;
    }

    private static void tooltip(GuiGraphics g, Minecraft mc, Spot sp, int mx, int my, Screen screen) {
        // each row: left text and colour, then an optional distance in the design system's "where" blue
        List<String[]> rows = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        boolean travel = false;
        for (MapLandmarks.Landmark l : sp.here()) {
            String name = l.kind().equals("gate") && !l.known() ? "Unexplored boss gate" : l.name();
            rows.add(new String[] {name, ""});
            colors.add(0xFF000000 | MapLandmarks.textColor(l));
            String dist = "";
            if (mc.player != null) {
                double dx = l.x() + 0.5 - mc.player.getX(), dz = l.z() + 0.5 - mc.player.getZ();
                dist = String.format(java.util.Locale.ROOT, "%,d", Math.round(Math.sqrt(dx * dx + dz * dz))) + " m";
            }
            rows.add(new String[] {MapIcons.kindName(l.kind(), l.known()), dist});
            colors.add(com.dominiontrademarketing.kingdomcore.client.HudStyle.MUTED);
            if (!l.travel().isEmpty()) travel = true;
            if (rows.size() >= 10) break;
        }
        if (travel) {
            rows.add(new String[] {"Right-click: fast travel", ""});
            colors.add(com.dominiontrademarketing.kingdomcore.client.HudStyle.GOOD);
        }
        int w = 0;
        for (String[] r : rows) w = Math.max(w, mc.font.width(r[0]) + (r[1].isEmpty() ? 0 : 8 + mc.font.width(r[1])));
        int h = rows.size() * 10;
        int x = Math.min(mx + 10, screen.width - w - 8), y = Math.min(my + 10, screen.height - h - 8);
        com.dominiontrademarketing.kingdomcore.client.HudStyle.plate(g, x - 3, y - 3, w + 6, h + 4);
        for (int i = 0; i < rows.size(); i++) {
            g.drawString(mc.font, rows.get(i)[0], x, y + i * 10, colors.get(i), true);
            if (!rows.get(i)[1].isEmpty()) {
                g.drawString(mc.font, rows.get(i)[1], x + w - mc.font.width(rows.get(i)[1]), y + i * 10, 0xFF8CC8FF, true);
            }
        }
    }

    // ------------------------------------------------------------ Map key

    private static final int KEY_W = 132, ROW = 13;

    private static int[] keyBox(Screen screen) {
        int h = 16 + MapPrefs.ROWS.length * ROW + 12;
        return new int[] {6, screen.height - 34 - h, KEY_W, h};
    }

    private static boolean overKey(Screen screen, double mx, double my) {
        if (!keyOpen) return false;
        int[] b = keyBox(screen);
        return mx >= b[0] - 2 && mx < b[0] + b[2] + 2 && my >= b[1] - 2 && my < b[1] + b[3] + 2;
    }

    private static void drawKey(GuiGraphics g, Minecraft mc, Screen screen, int mx, int my) {
        int[] b = keyBox(screen);
        com.dominiontrademarketing.kingdomcore.client.HudStyle.plate(g, b[0], b[1], b[2], b[3]);
        com.dominiontrademarketing.kingdomcore.client.HudStyle.header(g, mc.font, "Map key", b[0] + 5, b[1] + 4, b[0] + b[2] - 5);
        for (int i = 0; i < MapPrefs.ROWS.length; i++) {
            String id = MapPrefs.ROWS[i][0];
            boolean on = MapPrefs.shown(id);
            int y = b[1] + 16 + i * ROW;
            if (mx >= b[0] && mx < b[0] + b[2] && my >= y && my < y + ROW) g.fill(b[0] + 1, y, b[0] + b[2] - 1, y + ROW, 0x30FFFFFF);
            int alpha = on ? 255 : 90;
            if (id.equals("names")) {
                g.drawString(mc.font, "Aa", b[0] + 5, y + 3, on ? 0xFFF0ECE4 : 0x60F0ECE4, false);
            } else {
                MapIcons.draw(g, id, true, b[0] + 11, y + 6.5f, 1f, alpha);
            }
            g.drawString(mc.font, MapPrefs.ROWS[i][1], b[0] + 22, y + 3, on ? 0xFFF0ECE4 : 0xFF6E6A64, false);
            String state = on ? "On" : "Off";
            g.drawString(mc.font, state, b[0] + b[2] - 5 - mc.font.width(state), y + 3,
                    on ? com.dominiontrademarketing.kingdomcore.client.HudStyle.GOOD : 0xFF8A8580, false);
        }
        g.drawString(mc.font, "Click to show or hide", b[0] + 5, b[1] + b[3] - 11, com.dominiontrademarketing.kingdomcore.client.HudStyle.MUTED, false);
    }

    /** A "Map key" button beside the Fast Travel button. */
    private static void onInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (screen instanceof com.dominiontrademarketing.kingdomcore.client.TravelScreen ts && pendingTravel != null) {
            ts.select(pendingTravel);
            pendingTravel = null;
            return;
        }
        if (!TravelClient.isXaeroWorldMap(screen)) return;
        event.addListener(net.minecraft.client.gui.components.Button.builder(net.minecraft.network.chat.Component.literal("Map key"),
                b -> keyOpen = !keyOpen).bounds(86, screen.height - 26, 60, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(net.minecraft.network.chat.Component.literal(
                        "What each icon means, and which kinds to show")))
                .build());
    }

    /** Clicks on the Map key toggle a row; a right-click on a place you can travel to opens Fast Travel with it picked. */
    private static void onMouse(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!TravelClient.isXaeroWorldMap(screen)) return;
        double mx = event.getMouseX(), my = event.getMouseY();
        if (overKey(screen, mx, my)) {
            int[] b = keyBox(screen);
            int row = (int) Math.floor((my - b[1] - 16) / ROW);
            if (event.getButton() == 0 && row >= 0 && row < MapPrefs.ROWS.length) {
                MapPrefs.toggle(MapPrefs.ROWS[row][0]);
                Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            }
            event.setCanceled(true);
            return;
        }
        if (event.getButton() != 1) return;
        Spot sp = spotAt(mx, my, Minecraft.getInstance().getWindow().getGuiScale());
        if (sp == null) return;
        for (MapLandmarks.Landmark l : sp.here()) {
            if (l.travel().isEmpty()) continue;
            openTravel(l.travel());
            event.setCanceled(true);
            return;
        }
    }

    /** Opens the Fast Travel map with point {@code id} picked (what a right-click on its icon does). */
    public static void openTravel(String id) {
        pendingTravel = id;
        Minecraft.getInstance().setScreen(null);
        TravelClient.open();
    }
}
