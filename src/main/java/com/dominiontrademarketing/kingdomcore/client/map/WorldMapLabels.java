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
 * Client only: writes landmark names on Xaero's full-screen world map (M). Xaero's shows a waypoint's name only
 * while the mouse is on it, so we draw the names ourselves, under each icon. The map's camera is read from its
 * screen (xaero.map.gui.GuiMap fields cameraX, cameraZ and scale, which is window pixels per block): a block at
 * x lands at window pixel width / 2 + (x - cameraX) * scale, the same sum GuiMap uses for the block under the mouse.
 */
public final class WorldMapLabels {
    private static Field cameraX, cameraZ, scale, mouseX, mouseZ;
    private static boolean failed;
    /** Names drawn on the last frame, and the landmarks that were on screen (play test). */
    private static int lastDrawn, lastOnScreen;

    private WorldMapLabels() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(WorldMapLabels::onRender);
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

    private static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        Minecraft mc = Minecraft.getInstance();
        if (!TravelClient.isXaeroWorldMap(screen) || mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) return;
        double[] cam = camera(screen);
        if (cam == null || cam[2] <= 0) return;
        GuiGraphics g = event.getGuiGraphics();
        List<float[]> taken = new ArrayList<>();
        int drawn = 0, onScreen = 0;
        g.pose().pushPose();
        g.pose().translate(0, 0, 900); // above the map and its icons
        for (MapLandmarks.Landmark l : MapLandmarks.byPriority(cam[0], cam[1])) {
            // zoomed in on the town the building names say it all; zoomed out only the big places fit
            if (l.kind().equals("town") && cam[2] >= 1.0) continue;
            if (l.isBuilding() && cam[2] < 0.6) continue;
            double[] p = toGui(cam, l.x() + 0.5, l.z() + 0.5);
            if (p[0] < -40 || p[1] < -20 || p[0] > screen.width + 40 || p[1] > screen.height + 20) continue;
            onScreen++;
            String text = l.kind().equals("gate") && !l.known() ? l.name() + " (not found yet)" : l.name();
            if (MapLandmarks.label(g, mc.font, text, MapLandmarks.textColor(l), (float) p[0], (float) p[1] + 6, 1f, taken)) drawn++;
        }
        // biome region names go in the space the landmark names left, then the biome under the mouse
        BiomeLabels.draw(g, mc.font, cam, screen.width, screen.height, mc.getWindow().getGuiScale(), taken);
        BiomeLabels.drawHover(g, mc.font, cam, mc.mouseHandler.xpos(), mc.mouseHandler.ypos(), screen.width, screen.height);
        g.pose().popPose();
        lastDrawn = drawn;
        lastOnScreen = onScreen;
    }
}
