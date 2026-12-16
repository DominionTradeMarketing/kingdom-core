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

    /** A 32x32 icon drawn at {@code size x size}. */
    public static void icon(GuiGraphics g, String name, int x, int y, int size) {
        draw(g, "icon_" + name, x, y, size, size, 32, 32);
    }

    /** Multiplies the colour of what is drawn next (1,1,1 to reset). */
    public static void tint(float r, float gr, float b, float a) {
        RenderSystem.setShaderColor(r, gr, b, a);
    }
}
