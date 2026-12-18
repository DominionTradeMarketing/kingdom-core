package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import xaero.common.HudMod;
import xaero.common.graphics.renderer.multitexture.MultiTextureRenderTypeRendererProvider;
import xaero.hud.minimap.element.render.MinimapElementReader;
import xaero.hud.minimap.element.render.MinimapElementRenderInfo;
import xaero.hud.minimap.element.render.MinimapElementRenderLocation;
import xaero.hud.minimap.element.render.MinimapElementRenderProvider;
import xaero.hud.minimap.element.render.MinimapElementRenderer;

/**
 * Client only, needs Xaero's Minimap. Enemies around you on the minimap (person 2026-12-18: "actually show the enemy
 * that's around; don't show enemies above or below"). Only enemies near your own height count, so a cave full of
 * spiders under your feet stays off the map. Common enemies are red pips with a dark rim; big ones (bosses, rare
 * bosses, raid captains: {@link #BIG_HEALTH}+ health) get a skull. Xaero's own hostile dots are turned off
 * (RadarTidy) so nothing shows twice.
 */
final class EnemyMinimapRenderer extends MinimapElementRenderer<LivingEntity, EnemyMinimapRenderer.Context> {
    /** Draft: enemies more than this many blocks above or below you are left off, blocks. */
    static final double HEIGHT_RANGE = 8;
    /** Draft: how far out to look for enemies (the minimap shows about 64 blocks at default zoom), blocks. */
    static final double RANGE = 96;
    /** Draft: enemies with this much health or more are drawn as a skull. */
    static final float BIG_HEALTH = 100;
    private static final ResourceLocation SKULL = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/gui/hud/icon_skull.png");

    static final class Context {
        List<LivingEntity> order = List.of();
        Iterator<LivingEntity> it;
        int drawn;
    }

    /** Enemies drawn on the minimap last frame, and enemies nearby left off for height (play test). */
    static volatile int lastDrawn, lastSkippedHeight;

    private EnemyMinimapRenderer(Reader reader, Provider provider, Context context) {
        super(reader, provider, context);
    }

    static boolean addTo() {
        if (HudMod.INSTANCE == null || HudMod.INSTANCE.getMinimap() == null) return false;
        HudMod.INSTANCE.getMinimap().getOverMapRendererHandler().add(new EnemyMinimapRenderer(new Reader(), new Provider(), new Context()));
        return true;
    }

    /** True for a living enemy within range and near the player's height. */
    static boolean shows(Entity e, Entity player) {
        return e instanceof Enemy && e instanceof LivingEntity l && l.isAlive() && !l.isInvisible()
                && Math.abs(e.getY() - player.getY()) <= HEIGHT_RANGE
                && e.distanceToSqr(player.getX(), e.getY(), player.getZ()) <= RANGE * RANGE;
    }

    @Override
    public boolean renderElement(LivingEntity e, boolean highlighted, boolean outOfBounds, double depth, float optionalScale,
            double partialX, double partialY, MinimapElementRenderInfo info, GuiGraphics g, MultiBufferSource.BufferSource buffers) {
        if (outOfBounds) return false;
        int cx = (int) Math.round(partialX), cy = (int) Math.round(partialY);
        g.pose().pushPose();
        g.pose().translate(0, 0, 4);
        if (e.getMaxHealth() >= BIG_HEALTH) {
            int s = 9;
            g.blit(SKULL, cx - s / 2, cy - s / 2, s, s, 0, 0, 32, 32, 32, 32);
        } else {
            g.fill(cx - 2, cy - 2, cx + 2, cy + 2, 0xFF1A0505);
            g.fill(cx - 1, cy - 1, cx + 1, cy + 1, e.getHealth() < e.getMaxHealth() ? 0xFFFF8A3A : 0xFFFF3B3B);
        }
        g.pose().popPose();
        context.drawn++;
        return true;
    }

    @Override
    public void preRender(MinimapElementRenderInfo info, MultiBufferSource.BufferSource buffers, MultiTextureRenderTypeRendererProvider multi) {
        context.drawn = 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            context.order = List.of();
            return;
        }
        List<LivingEntity> out = new ArrayList<>();
        int skipped = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof Enemy) || !(e instanceof LivingEntity l)) continue;
            if (shows(e, mc.player)) out.add(l);
            else if (l.isAlive() && e.distanceToSqr(mc.player.getX(), e.getY(), mc.player.getZ()) <= RANGE * RANGE) skipped++;
        }
        // big ones last, so their skulls sit on top
        out.sort((a, b) -> Boolean.compare(a.getMaxHealth() >= BIG_HEALTH, b.getMaxHealth() >= BIG_HEALTH));
        context.order = out;
        lastSkippedHeight = skipped;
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
        return 150; // under landmark names and mates
    }

    static final class Provider extends MinimapElementRenderProvider<LivingEntity, Context> {
        @Override
        public void begin(MinimapElementRenderLocation location, Context c) {
            c.it = c.order.iterator();
        }

        @Override
        public boolean hasNext(MinimapElementRenderLocation location, Context c) {
            return c.it != null && c.it.hasNext();
        }

        @Override
        public LivingEntity getNext(MinimapElementRenderLocation location, Context c) {
            return c.it.next();
        }

        @Override
        public void end(MinimapElementRenderLocation location, Context c) {
            c.it = null;
        }
    }

    static final class Reader extends MinimapElementReader<LivingEntity, Context> {
        @Override
        public boolean isHidden(LivingEntity l, Context c) {
            Minecraft mc = Minecraft.getInstance();
            return mc.level == null || l.level() != mc.level || l.isRemoved();
        }

        @Override
        public double getRenderX(LivingEntity l, Context c, float partial) {
            return net.minecraft.util.Mth.lerp(partial, l.xo, l.getX());
        }

        @Override
        public double getRenderY(LivingEntity l, Context c, float partial) {
            return net.minecraft.util.Mth.lerp(partial, l.yo, l.getY());
        }

        @Override
        public double getRenderZ(LivingEntity l, Context c, float partial) {
            return net.minecraft.util.Mth.lerp(partial, l.zo, l.getZ());
        }

        @Override
        public boolean isInteractable(MinimapElementRenderLocation location, LivingEntity l) {
            return false;
        }

        @Override
        public int getInteractionBoxLeft(LivingEntity l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxRight(LivingEntity l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxTop(LivingEntity l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getInteractionBoxBottom(LivingEntity l, Context c, float partial) {
            return 0;
        }

        @Override
        public int getRenderBoxLeft(LivingEntity l, Context c, float partial) {
            return -40;
        }

        @Override
        public int getRenderBoxRight(LivingEntity l, Context c, float partial) {
            return 40;
        }

        @Override
        public int getRenderBoxTop(LivingEntity l, Context c, float partial) {
            return -6;
        }

        @Override
        public int getRenderBoxBottom(LivingEntity l, Context c, float partial) {
            return 20;
        }

        @Override
        public int getLeftSideLength(LivingEntity l, Minecraft mc) {
            return 0;
        }

        @Override
        public String getMenuName(LivingEntity l) {
            return l.getName().getString();
        }

        @Override
        public String getFilterName(LivingEntity l) {
            return l.getName().getString();
        }

        @Override
        public int getMenuTextFillLeftPadding(LivingEntity l) {
            return 0;
        }

        @Override
        public int getRightClickTitleBackgroundColor(LivingEntity l) {
            return 0xFF000000;
        }

        @Override
        public boolean shouldScaleBoxWithOptionalScale() {
            return false;
        }
    }
}
