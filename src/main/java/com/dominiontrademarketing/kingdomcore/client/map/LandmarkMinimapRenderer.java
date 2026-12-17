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
 * Client only, needs Xaero's Minimap. Writes landmark names on the minimap, under their icons (Xaero's draws only a
 * letter there). Registered with the minimap's "over map" elements, the same list Xaero's waypoints use, so Xaero's
 * places each name for us, rotation and zoom included. Town buildings have no Xaero's icon on the minimap, so they
 * get a small dot. Names for places past the minimap's edge are left out (their icon at the edge shows the way),
 * and a name that would cover another is skipped, nearest and most important first.
 */
final class LandmarkMinimapRenderer extends MinimapElementRenderer<MapLandmarks.Landmark, LandmarkMinimapRenderer.Context> {
    static final class Context {
        List<MapLandmarks.Landmark> order = List.of();
        Iterator<MapLandmarks.Landmark> it;
        final List<float[]> taken = new ArrayList<>();
        boolean playerInTown;
        int drawn;
    }

    /** Names drawn on the minimap last frame, and the minimap text scale then (play test). */
    static volatile int lastDrawn;
    static volatile float lastScale;

    private LandmarkMinimapRenderer(Reader reader, Provider provider, Context context) {
        super(reader, provider, context);
    }

    static LandmarkMinimapRenderer create() {
        return new LandmarkMinimapRenderer(new Reader(), new Provider(), new Context());
    }

    @Override
    public boolean renderElement(MapLandmarks.Landmark l, boolean highlighted, boolean outOfBounds, double depth, float optionalScale,
            double partialX, double partialY, MinimapElementRenderInfo info, GuiGraphics g, MultiBufferSource.BufferSource buffers) {
        if (outOfBounds) return false;
        if (l.kind().equals("town") && context.playerInTown) return false;
        Minecraft mc = Minecraft.getInstance();
        float px = (float) partialX, py = (float) partialY;
        if (l.isBuilding()) {
            g.fill(Math.round(px) - 1, Math.round(py) - 1, Math.round(px) + 2, Math.round(py) + 2, 0xFF000000);
            g.fill(Math.round(px), Math.round(py), Math.round(px) + 1, Math.round(py) + 1, 0xFF7FE3E3);
        }
        float textScale = Math.max(0.5f, optionalScale * 0.75f);
        lastScale = textScale;
        float top = py + (l.isBuilding() ? 3 : 6) * Math.max(1f, optionalScale);
        String text = l.kind().equals("gate") && !l.known() ? l.name() + " ?" : l.name();
        if (MapLandmarks.label(g, mc.font, text, MapLandmarks.textColor(l), px, top, textScale, context.taken)) {
            context.drawn++;
            return true;
        }
        return false;
    }

    @Override
    public void preRender(MinimapElementRenderInfo info, MultiBufferSource.BufferSource buffers, MultiTextureRenderTypeRendererProvider multi) {
        context.taken.clear();
        context.drawn = 0;
        double x = info.renderPos.x, z = info.renderPos.z;
        context.order = MapLandmarks.byPriority(x, z);
        context.playerInTown = false;
        for (MapLandmarks.Landmark l : context.order) {
            if (l.kind().equals("town")) {
                double dx = l.x() - x, dz = l.z() - z;
                context.playerInTown = dx * dx + dz * dz < 200 * 200;
            }
        }
    }

    @Override
    public void postRender(MinimapElementRenderInfo info, MultiBufferSource.BufferSource buffers, MultiTextureRenderTypeRendererProvider multi) {
        lastDrawn = context.drawn;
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
