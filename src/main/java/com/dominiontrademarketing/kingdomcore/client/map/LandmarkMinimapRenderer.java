package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.Level;
import xaero.common.graphics.renderer.multitexture.MultiTextureRenderTypeRendererProvider;
import xaero.hud.minimap.element.render.MinimapElementReader;
import xaero.hud.minimap.element.render.MinimapElementRenderInfo;
import xaero.hud.minimap.element.render.MinimapElementRenderLocation;
import xaero.hud.minimap.element.render.MinimapElementRenderProvider;
import xaero.hud.minimap.element.render.MinimapElementRenderer;

/**
 * Client only, needs Xaero's Minimap. Our markers on the minimap (we no longer make Xaero's waypoints): one small icon
 * per place inside the minimap, no names, except the town's building names while you're in town (Place names on).
 * Places past the minimap's edge are left off, like WoW's minimap, except the HUD goal (quest target), which sits on
 * the edge to show the way. Registered with the minimap's "over map" elements, so Xaero's places each one for us,
 * rotation and zoom included. Types turned off in the world map's Map key (MapPrefs) are skipped here too.
 */
final class LandmarkMinimapRenderer extends MinimapElementRenderer<MapLandmarks.Landmark, LandmarkMinimapRenderer.Context> {
    static final class Context {
        List<MapLandmarks.Landmark> order = List.of();
        Iterator<MapLandmarks.Landmark> it;
        final List<float[]> taken = new ArrayList<>();
        boolean playerInTown;
        int drawn, icons, goal, goalEdge;
    }

    /** Names and icons drawn on the minimap last frame, and whether the goal was drawn / on the edge (play test). */
    static volatile int lastDrawn, lastIcons, lastGoal, lastGoalEdge;

    private LandmarkMinimapRenderer(Reader reader, Provider provider, Context context) {
        super(reader, provider, context);
    }

    static LandmarkMinimapRenderer create() {
        return new LandmarkMinimapRenderer(new Reader(), new Provider(), new Context());
    }

    @Override
    public boolean renderElement(MapLandmarks.Landmark l, boolean highlighted, boolean outOfBounds, double depth, float optionalScale,
            double partialX, double partialY, MinimapElementRenderInfo info, GuiGraphics g, MultiBufferSource.BufferSource buffers) {
        if (outOfBounds && !l.isGoal()) return false;
        if (l.kind().equals("town") && context.playerInTown) return false; // in town its buildings show instead
        if (l.isBuilding() && !context.playerInTown) return false;
        float px = (float) partialX, py = (float) partialY;
        float unit = 0.5f * Math.max(1f, optionalScale);
        g.pose().pushPose();
        g.pose().translate(0, 0, l.isGoal() ? 2 : 1); // the goal on top of the place icons
        String crest = l.kind().equals("kingdom") || l.kind().equals("clan") ? com.dominiontrademarketing.kingdomcore.client.Crest.ofClan(l.name()) : "";
        if (!crest.isEmpty()) com.dominiontrademarketing.kingdomcore.client.Crest.drawCentered(g, crest, px, py, 14 * unit);
        else MapIcons.draw(g, l.kind(), l.known(), px, py, l.isBuilding() ? unit * 0.8f : unit, 255);
        g.pose().popPose();
        context.icons++;
        if (l.isGoal()) {
            context.goal = 1;
            if (outOfBounds) context.goalEdge = 1;
            return true;
        }
        if (!l.isBuilding() || !MapPrefs.shown("names")) return true;
        Minecraft mc = Minecraft.getInstance();
        float textScale = Math.max(0.5f, optionalScale * 0.6f);
        if (MapLandmarks.label(g, mc.font, l.name(), MapLandmarks.textColor(l), px, py + 3 * Math.max(1f, optionalScale), textScale, context.taken)) {
            context.drawn++;
        }
        return true;
    }

    @Override
    public void preRender(MinimapElementRenderInfo info, MultiBufferSource.BufferSource buffers, MultiTextureRenderTypeRendererProvider multi) {
        context.taken.clear();
        context.drawn = 0;
        context.icons = 0;
        context.goal = 0;
        context.goalEdge = 0;
        double x = info.renderPos.x, z = info.renderPos.z;
        List<MapLandmarks.Landmark> order = new ArrayList<>();
        context.playerInTown = false;
        for (MapLandmarks.Landmark l : MapLandmarks.byPriority(x, z)) {
            if (l.kind().equals("town")) {
                double dx = l.x() - x, dz = l.z() - z;
                context.playerInTown = dx * dx + dz * dz < 200 * 200;
            }
            if (MapPrefs.shown(l.kind())) order.add(l);
        }
        // Xaero's draws in list order, so the most important go last (on top)
        java.util.Collections.reverse(order);
        context.order = order;
    }

    @Override
    public void postRender(MinimapElementRenderInfo info, MultiBufferSource.BufferSource buffers, MultiTextureRenderTypeRendererProvider multi) {
        lastDrawn = context.drawn;
        lastIcons = context.icons;
        lastGoal = context.goal;
        lastGoalEdge = context.goalEdge;
    }

    @Override
    public boolean shouldRender(MinimapElementRenderLocation location) {
        return location == MinimapElementRenderLocation.OVER_MINIMAP || location == MinimapElementRenderLocation.IN_MINIMAP;
    }

    @Override
    public int getOrder() {
        return 200; // after Xaero's own waypoints, so names sit on top of the map and icons
    }

    static final class Provider extends MinimapElementRenderProvider<MapLandmarks.Landmark, Context> {
        @Override
        public void begin(MinimapElementRenderLocation location, Context c) {
            c.it = c.order.iterator();
        }

        @Override
        public boolean hasNext(MinimapElementRenderLocation location, Context c) {
            return c.it != null && c.it.hasNext();
        }

        @Override
        public MapLandmarks.Landmark getNext(MinimapElementRenderLocation location, Context c) {
            return c.it.next();
        }

        @Override
        public void end(MinimapElementRenderLocation location, Context c) {
            c.it = null;
        }
    }

    static final class Reader extends MinimapElementReader<MapLandmarks.Landmark, Context> {
        @Override
        public boolean isHidden(MapLandmarks.Landmark l, Context c) {
            Minecraft mc = Minecraft.getInstance();
            return mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD);
        }

        @Override
        public double getRenderX(MapLandmarks.Landmark l, Context c, float partial) {
            return l.x() + 0.5;
        }

        @Override
        public double getRenderY(MapLandmarks.Landmark l, Context c, float partial) {
            return l.y() + 1;
        }

        @Override
        public double getRenderZ(MapLandmarks.Landmark l, Context c, float partial) {
            return l.z() + 0.5;
        }

        @Override
        public boolean isInteractable(MinimapElementRenderLocation location, MapLandmarks.Landmark l) {
            return false;
        }

        @Override
        public int getInteractionBoxLeft(MapLandmarks.Landmark l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxRight(MapLandmarks.Landmark l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxTop(MapLandmarks.Landmark l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxBottom(MapLandmarks.Landmark l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getRenderBoxLeft(MapLandmarks.Landmark l, Context c, float partial) {
            return -40;
        }

        @Override
        public int getRenderBoxRight(MapLandmarks.Landmark l, Context c, float partial) {
            return 40;
        }

        @Override
        public int getRenderBoxTop(MapLandmarks.Landmark l, Context c, float partial) {
            return -6;
        }

        @Override
        public int getRenderBoxBottom(MapLandmarks.Landmark l, Context c, float partial) {
            return 20;
        }

        @Override
        public int getLeftSideLength(MapLandmarks.Landmark l, Minecraft mc) {
            return 0;
        }

        @Override
        public String getMenuName(MapLandmarks.Landmark l) {
            return l.name();
        }

        @Override
        public String getFilterName(MapLandmarks.Landmark l) {
            return l.name();
        }

        @Override
        public int getMenuTextFillLeftPadding(MapLandmarks.Landmark l) {
            return 0;
        }

        @Override
        public int getRightClickTitleBackgroundColor(MapLandmarks.Landmark l) {
            return 0xFF000000;
        }

        @Override
        public boolean shouldScaleBoxWithOptionalScale() {
            return false;
        }
    }
}
