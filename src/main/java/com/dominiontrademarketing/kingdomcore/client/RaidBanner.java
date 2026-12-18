package com.dominiontrademarketing.kingdomcore.client;

import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Client only: the painted banner across the top of the screen when a clan raid ends (art kingdoms/concept/49).
 * Victory shows the cheering walls, defeat the burning ones; the title and a line of what happened sit on top.
 * It slides down, stays a few seconds and fades. The HUD layer draws it.
 */
public final class RaidBanner {
    private static final int SHOW_TICKS = 140;
    private static final int TEX_W = 640;
    private static ResourceLocation texture;
    private static int texH;
    private static String title = "";
    private static String line = "";
    private static int titleColor;
    private static long shownAt = -1;

    private RaidBanner() {}

    /** The server's banner: {"won": bool, "title": "...", "line": "..."}. */
    public static void show(JsonObject o) {
        boolean won = ClientState.bool(o, "won");
        texture = ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID,
                "textures/gui/kingdom/raid/" + (won ? "victory" : "defeat") + ".png");
        texH = won ? 123 : 121;
        title = ClientState.str(o, "title");
        line = ClientState.str(o, "line");
        titleColor = won ? 0xFFFFD84A : 0xFFFF5A4A;
        Minecraft mc = Minecraft.getInstance();
        shownAt = mc.level == null ? -1 : mc.level.getGameTime();
    }

    /** True while a banner is up (the boot check and play test read this). */
    public static boolean showing() {
        Minecraft mc = Minecraft.getInstance();
        return shownAt >= 0 && mc.level != null && mc.level.getGameTime() - shownAt < SHOW_TICKS;
    }

    static void render(GuiGraphics g, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (texture == null || !showing()) return;
        float age = mc.level.getGameTime() - shownAt + partialTick;
        // slide down over half a second, fade out over the last second
        float in = Mth.clamp(age / 10f, 0f, 1f);
        float alpha = Mth.clamp((SHOW_TICKS - age) / 20f, 0f, 1f);
        int screenW = g.guiWidth();
        int w = Math.min(screenW - 20, 360);
        int h = Math.round(w * texH / (float) TEX_W);
        int x = (screenW - w) / 2;
        int y = Math.round(-h + (h + 6) * in);
        g.setColor(1f, 1f, 1f, alpha);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(texture, x, y, w, h, 0f, 0f, TEX_W, texH, TEX_W, texH);
        g.setColor(1f, 1f, 1f, 1f);
        int a = Math.max(4, Math.round(alpha * 255)) << 24;
        Font font = mc.font;
        // the words sit on a dark strip in the middle of the painting, so they read over the bright sky
        int stripTop = y + h / 2 - 14;
        g.fill(x + 8, stripTop, x + w - 8, stripTop + 28, (Math.round(alpha * 0x90)) << 24);
        g.pose().pushPose();
        g.pose().translate(screenW / 2f, stripTop + 3, 0);
        float ts = HudStyle.crispScale(1.5f);
        g.pose().scale(ts, ts, 1f);
        g.drawString(font, title, -font.width(title) / 2, 0, (titleColor & 0xFFFFFF) | a, true);
        g.pose().popPose();
        String shown = font.plainSubstrByWidth(line, w - 24);
        g.drawString(font, shown, (screenW - font.width(shown)) / 2, stripTop + 18, 0xFFFFFF | a, true);
    }
}
