package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.client.MatesClient;
import com.dominiontrademarketing.kingdomcore.client.TravelClient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: party and clan mates' faces and names on Xaero's maps, at any distance (Xaero's own radar only knows
 * players inside render distance). On the full-screen world map (M) we draw them ourselves, over everything; on the
 * minimap through MatesMinimapRenderer, added to Xaero's "over map" elements like the landmark names. Also adds the
 * minimap's enemy markers (EnemyMinimapRenderer).
 */
public final class MapMates {
    private static boolean rendererAdded, xaeroBroken;
    /** Mates drawn on the world map last frame (play test). */
    private static int lastWorldMap;

    private MapMates() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(MapMates::onRender);
        NeoForge.EVENT_BUS.addListener(MapMates::onClientTick);
    }

    /**
     * Play test: mates on the world map last frame, mates on the minimap, enemies on the minimap and nearby enemies
     * left off for height (the last three -1 without Xaero's Minimap).
     */
    public static int[] counts() {
        boolean on = MapLandmarks.minimapLoaded() && !xaeroBroken;
        return new int[] {lastWorldMap, on ? MatesMinimapRenderer.lastDrawn : -1, on ? EnemyMinimapRenderer.lastDrawn : -1,
                on ? EnemyMinimapRenderer.lastSkippedHeight : -1};
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (rendererAdded || xaeroBroken || !MapLandmarks.minimapLoaded()) return;
        try {
            rendererAdded = MatesMinimapRenderer.addTo() && EnemyMinimapRenderer.addTo();
        } catch (LinkageError | RuntimeException e) {
            xaeroBroken = true;
            KingdomCore.LOGGER.warn("Kingdom Core: couldn't put party and clan mates on Xaero's minimap", e);
        }
    }

    private static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        Minecraft mc = Minecraft.getInstance();
        if (!TravelClient.isXaeroWorldMap(screen) || mc.level == null) return;
        List<MatesClient.Mate> here = MatesClient.here();
        lastWorldMap = 0;
        if (here.isEmpty()) return;
        double[] cam = WorldMapLabels.camera(screen);
        if (cam == null || cam[2] <= 0) return;
        GuiGraphics g = event.getGuiGraphics();
        float partial = event.getPartialTick();
        List<float[]> taken = new ArrayList<>();
        g.pose().pushPose();
        g.pose().translate(0, 0, 950); // above the map, its icons and the landmark names
        for (MatesClient.Mate m : here) {
            Vec3 p = MatesClient.position(m, partial);
            double[] at = WorldMapLabels.toGui(cam, p.x, p.z);
            if (at[0] < -10 || at[1] < -10 || at[0] > screen.width + 10 || at[1] > screen.height + 10) continue;
            int size = 10;
            int x = (int) Math.round(at[0]) - size / 2, y = (int) Math.round(at[1]) - size / 2;
            MatesClient.face(g, m, x, y, size);
            MapLandmarks.label(g, mc.font, (m.leader ? "★ " : "") + m.name, m.color(), (float) at[0], y + size + 4, 0.8f, taken);
            lastWorldMap++;
        }
        g.pose().popPose();
    }
}
