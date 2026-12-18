package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.mixin.client.GuiTitleAccessor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: titles ("Hall cleared", "Wave 2", "Raid!") as a small banner near the top of the screen instead of
 * vanilla's giant letters across the middle, which hid the fight for seconds. Like WoW's and FFXIV's "Duty complete":
 * a short line at 2x size with the subtitle under it, on a thin dark strip, gone in about two seconds.
 */
public final class TitleBanner {
    /** The most a title stays on screen, in ticks, whatever the server asked for (fade in + stay + fade out). */
    private static final int MAX_TICKS = 45;

    private TitleBanner() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(TitleBanner::onLayer);
    }

    private static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.TITLE)) return;
        event.setCanceled(true);
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;
        render(event.getGuiGraphics(), mc, event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    private static void render(GuiGraphics g, Minecraft mc, float partial) {
        GuiTitleAccessor gui = (GuiTitleAccessor) mc.gui;
        Component title = gui.kingdom_core$title();
        int time = gui.kingdom_core$titleTime();
        if (title == null || time <= 0) return;
        int in = Math.min(gui.kingdom_core$fadeIn(), 6);
        int out = Math.min(gui.kingdom_core$fadeOut(), 10);
        int total = gui.kingdom_core$fadeIn() + gui.kingdom_core$stay() + gui.kingdom_core$fadeOut();
        float age = total - time + partial; // ticks since it came in
        float left = Math.min(time - partial, MAX_TICKS - age); // ticks until it is gone
        if (left <= 0) return;
        float alpha = Math.min(1f, Math.min(age / Math.max(1, in), left / Math.max(1, out)));
        if (alpha <= 0.05f) return;
        int a = (int) (alpha * 255) << 24;

        Font font = mc.font;
        int w = g.guiWidth();
        float big = HudStyle.crispScale(2f);
        String t = title.getString();
        Component sub = gui.kingdom_core$subtitle();
        String s = sub == null ? "" : sub.getString();
        int tw = (int) Math.ceil(font.width(t) * big);
        int sw = font.width(s);
        int boxW = Math.max(tw, sw) + 24;
        int boxH = (int) Math.ceil(9 * big) + (s.isEmpty() ? 0 : 11) + 8;
        int y = g.guiHeight() / 6;
        int x = (w - boxW) / 2;
        int fill = (int) (alpha * 0xB0) << 24 | 0x100E14;
        g.fill(x, y, x + boxW, y + boxH, fill);
        g.fill(x, y, x + boxW, y + 1, a | (HudStyle.TRIM & 0xFFFFFF));
        g.fill(x, y + boxH - 1, x + boxW, y + boxH, a | (HudStyle.TRIM & 0xFFFFFF));

        int color = title.getStyle().getColor() == null ? HudStyle.GOLD : light(0xFF000000 | title.getStyle().getColor().getValue());
        g.pose().pushPose();
        g.pose().translate((w - tw) / 2f, y + 5, 0);
        g.pose().scale(big, big, 1);
        g.drawString(font, t, 0, 0, a | (color & 0xFFFFFF), false);
        g.pose().popPose();
        if (!s.isEmpty()) {
            int sc = sub.getStyle().getColor() == null ? HudStyle.TEXT : light(0xFF000000 | sub.getStyle().getColor().getValue());
            g.drawString(font, s, (w - sw) / 2, y + 5 + (int) Math.ceil(9 * big) + 2, a | (sc & 0xFFFFFF), false);
        }
    }

    /** A server colour lightened toward white until it reads on the dark strip (dark grey and dark blue would not). */
    private static int light(int color) {
        int c = color & 0xFFFFFF;
        for (int i = 0; i < 10 && Readability.luminance(c) < 0.2; i++) {
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            c = ((r + (255 - r) / 5) << 16) | ((g + (255 - g) / 5) << 8) | (b + (255 - b) / 5);
        }
        return 0xFF000000 | c;
    }
}
