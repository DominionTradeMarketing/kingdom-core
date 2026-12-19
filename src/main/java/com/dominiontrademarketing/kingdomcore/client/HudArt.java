package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Client only: the painted HUD textures in textures/gui/hud (cut from the Gemini HUD sheets by
 * tools/hud/cut_hud.py). Each texture is drawn stretched to the size asked for.
 */
public final class HudArt {
    private HudArt() {}

    public static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/gui/hud/" + name + ".png");
    }

    /** Draws a whole texture of {@code texW x texH} pixels into the box x, y, w, h. */
    public static void draw(GuiGraphics g, String name, int x, int y, int w, int h, int texW, int texH) {
        part(g, name, x, y, w, h, texW, texH, 1f);
    }

    /** Draws the left {@code fraction} of a texture, cut at the same place on screen (for bar fills). */
    public static void part(GuiGraphics g, String name, int x, int y, int w, int h, int texW, int texH, float fraction) {
        int sw = Math.round(w * Math.max(0, Math.min(1, fraction)));
        if (sw <= 0) return;
        int uw = Math.max(1, Math.round(texW * (float) sw / w));
        RenderSystem.enableBlend();
        g.blit(tex(name), x, y, sw, h, 0f, 0f, uw, texH, texW, texH);
        RenderSystem.disableBlend();
    }

    /**
     * Draws a texture as a stretchable bar: the left {@code capL} and right {@code capR} texture pixels keep their shape
     * (scaled to the box height), only the middle stretches. Only the screen part left of {@code fraction} is drawn.
     */
    public static void bar(GuiGraphics g, String name, int x, int y, int w, int h, int texW, int texH, int capL, int capR, float fraction) {
        int sw = Math.round(w * Math.max(0, Math.min(1, fraction)));
        if (sw <= 0) return;
        int left = Math.round(capL * (float) h / texH);
        int right = Math.round(capR * (float) h / texH);
        int mid = Math.max(1, w - left - right);
        scissor(g, x, y, x + sw, y + h);
        RenderSystem.enableBlend();
        g.blit(tex(name), x, y, left, h, 0f, 0f, capL, texH, texW, texH);
        g.blit(tex(name), x + left, y, mid, h, (float) capL, 0f, texW - capL - capR, texH, texW, texH);
        g.blit(tex(name), x + left + mid, y, right, h, (float) (texW - capR), 0f, capR, texH, texW, texH);
        RenderSystem.disableBlend();
        g.disableScissor();
    }

    /**
     * enableScissor takes screen-space GUI coordinates and ignores the pose, but the bottom HUD is drawn scaled
     * (Nav.pushBottom), so the box is moved through the pose first. Without this the clip sat where the unscaled bar
     * would be and cut the whole health bar away (person, 2026-12-19: "Healthbar glitched").
     */
    static void scissor(GuiGraphics g, int x0, int y0, int x1, int y1) {
        org.joml.Matrix4f m = g.pose().last().pose();
        org.joml.Vector4f a = m.transform(new org.joml.Vector4f(x0, y0, 0, 1));
        org.joml.Vector4f b = m.transform(new org.joml.Vector4f(x1, y1, 0, 1));
        g.enableScissor((int) Math.floor(Math.min(a.x, b.x)), (int) Math.floor(Math.min(a.y, b.y)),
                (int) Math.ceil(Math.max(a.x, b.x)), (int) Math.ceil(Math.max(a.y, b.y)));
    }

    /** A 32x32 icon drawn at {@code size x size}. */
    public static void icon(GuiGraphics g, String name, int x, int y, int size) {
        draw(g, "icon_" + name, x, y, size, size, 32, 32);
    }

    /** Multiplies the colour of what is drawn next (1,1,1 to reset). */
    public static void tint(float r, float gr, float b, float a) {
        RenderSystem.setShaderColor(r, gr, b, a);
    }
}
