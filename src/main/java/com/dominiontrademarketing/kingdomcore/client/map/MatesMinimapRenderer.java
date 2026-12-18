package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.client.MatesClient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import xaero.common.HudMod;
import xaero.common.graphics.renderer.multitexture.MultiTextureRenderTypeRendererProvider;
import xaero.hud.minimap.element.render.MinimapElementReader;
import xaero.hud.minimap.element.render.MinimapElementRenderInfo;
import xaero.hud.minimap.element.render.MinimapElementRenderLocation;
import xaero.hud.minimap.element.render.MinimapElementRenderProvider;
import xaero.hud.minimap.element.render.MinimapElementRenderer;

/**
 * Client only, needs Xaero's Minimap. Party and clan mates' faces (and names, when there's room) on the minimap, at
 * any distance, in the same "over map" list as the landmark names, so Xaero's places them for us. A mate past the
 * minimap's edge is left to the first-person edge arrow (client/MatesClient).
 */
final class MatesMinimapRenderer extends MinimapElementRenderer<MatesClient.Mate, MatesMinimapRenderer.Context> {
    static final class Context {
        List<MatesClient.Mate> order = List.of();
        Iterator<MatesClient.Mate> it;
        final List<float[]> taken = new ArrayList<>();
        int drawn;
    }

    /** Mates drawn on the minimap last frame (play test). */
    static volatile int lastDrawn;

    private MatesMinimapRenderer(Reader reader, Provider provider, Context context) {
        super(reader, provider, context);
    }

    /** Adds the renderer to Xaero's minimap once it's up; false while it isn't yet. */
    static boolean addTo() {
        if (HudMod.INSTANCE == null || HudMod.INSTANCE.getMinimap() == null) return false;
        HudMod.INSTANCE.getMinimap().getOverMapRendererHandler().add(new MatesMinimapRenderer(new Reader(), new Provider(), new Context()));
        return true;
    }

    @Override
    public boolean renderElement(MatesClient.Mate m, boolean highlighted, boolean outOfBounds, double depth, float optionalScale,
            double partialX, double partialY, MinimapElementRenderInfo info, GuiGraphics g, MultiBufferSource.BufferSource buffers) {
        if (outOfBounds) return false;
        Minecraft mc = Minecraft.getInstance();
        int size = Math.max(6, Math.round(6 * Math.max(1f, optionalScale)));
        int x = (int) Math.round(partialX) - size / 2, y = (int) Math.round(partialY) - size / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 5);
        MatesClient.face(g, m, x, y, size);
        MapLandmarks.label(g, mc.font, m.name, m.color(), (float) partialX, y + size + 3, Math.max(0.5f, optionalScale * 0.6f), context.taken);
        g.pose().popPose();
        context.drawn++;
        return true;
    }

    @Override
    public void preRender(MinimapElementRenderInfo info, MultiBufferSource.BufferSource buffers, MultiTextureRenderTypeRendererProvider multi) {
        context.taken.clear();
        context.drawn = 0;
        context.order = MatesClient.here();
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
        return 210; // over the landmark names
    }

    static final class Provider extends MinimapElementRenderProvider<MatesClient.Mate, Context> {
        @Override
        public void begin(MinimapElementRenderLocation location, Context c) {
            c.it = c.order.iterator();
        }

        @Override
        public boolean hasNext(MinimapElementRenderLocation location, Context c) {
            return c.it != null && c.it.hasNext();
        }

        @Override
        public MatesClient.Mate getNext(MinimapElementRenderLocation location, Context c) {
            return c.it.next();
        }

        @Override
        public void end(MinimapElementRenderLocation location, Context c) {
            c.it = null;
        }
    }

    static final class Reader extends MinimapElementReader<MatesClient.Mate, Context> {
        @Override
        public boolean isHidden(MatesClient.Mate l, Context c) {
            Minecraft mc = Minecraft.getInstance();
            return mc.level == null || !l.dim.equals(mc.level.dimension().location().toString());
        }

        @Override
        public double getRenderX(MatesClient.Mate l, Context c, float partial) {
            return MatesClient.position(l, partial).x;
        }

        @Override
        public double getRenderY(MatesClient.Mate l, Context c, float partial) {
            return MatesClient.position(l, partial).y;
        }

        @Override
        public double getRenderZ(MatesClient.Mate l, Context c, float partial) {
            return MatesClient.position(l, partial).z;
        }

        @Override
        public boolean isInteractable(MinimapElementRenderLocation location, MatesClient.Mate l) {
            return false;
        }

        @Override
        public int getInteractionBoxLeft(MatesClient.Mate l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxRight(MatesClient.Mate l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxTop(MatesClient.Mate l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxBottom(MatesClient.Mate l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getRenderBoxLeft(MatesClient.Mate l, Context c, float partial) {
            return -40;
        }

        @Override
        public int getRenderBoxRight(MatesClient.Mate l, Context c, float partial) {
            return 40;
        }

        @Override
        public int getRenderBoxTop(MatesClient.Mate l, Context c, float partial) {
            return -6;
        }

        @Override
        public int getRenderBoxBottom(MatesClient.Mate l, Context c, float partial) {
            return 20;
        }

        @Override
        public int getLeftSideLength(MatesClient.Mate l, Minecraft mc) {
            return 0;
        }

        @Override
        public String getMenuName(MatesClient.Mate l) {
            return l.name;
        }

        @Override
        public String getFilterName(MatesClient.Mate l) {
            return l.name;
        }

        @Override
        public int getMenuTextFillLeftPadding(MatesClient.Mate l) {
            return 0;
        }

        @Override
        public int getRightClickTitleBackgroundColor(MatesClient.Mate l) {
            return 0xFF000000;
        }

        @Override
        public boolean shouldScaleBoxWithOptionalScale() {
            return false;
        }
    }
}
