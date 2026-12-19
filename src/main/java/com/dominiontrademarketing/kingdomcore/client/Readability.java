package com.dominiontrademarketing.kingdomcore.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

/**
 * Client only, CI only: the readability check of the UI design system (docs/ui-design-system.md). Draws a screen for real at
 * GUI scale 2, 3 and 4 (1920x1080 window), records every string it draws (GuiGraphicsTextAuditMixin) and checks the
 * picture:
 * <ul>
 * <li>text whose font pixels don't land on whole screen pixels (0.75x at GUI scale 2 smears) or are under 2 screen px,</li>
 * <li>text whose colour is too close to what is behind it (4.5:1, or 3:1 for {@link HudStyle#DISABLED} hints), measured on
 * the real pixels, so a tooltip or panel drawn over text counts too,</li>
 * <li>two strings drawn over each other, and text running under (not inside) a button,</li>
 * <li>text outside the screen's panel.</li>
 * </ul>
 * Each picture is also saved (layout-shots/), so every screen can be looked at for each scale.
 */
public final class Readability {
    /** GUI scales checked: 2 (small), 3 and 4 (Auto at 1080p). */
    public static final int[] SCALES = {2, 3, 4};
    static final double MIN_CONTRAST = 4.5;
    static final double MIN_CONTRAST_HINT = 3.0;

    /** One string drawn: GUI rect after the pose, its scale, colour and text. */
    record Drawn(String text, float x, float y, float w, float h, float scale, int color, boolean shadow) {}

    private static final java.util.concurrent.ExecutorService WRITERS = java.util.concurrent.Executors.newFixedThreadPool(
            Math.max(1, Runtime.getRuntime().availableProcessors() - 1), r -> {
                Thread th = new Thread(r, "kingdom_core picture writer");
                th.setDaemon(true);
                return th;
            });
    private static final List<java.util.concurrent.Future<?>> PENDING = java.util.Collections.synchronizedList(new ArrayList<>());

    /** Waits until every picture {@link #check} handed off has been saved. */
    public static void awaitPictures() {
        List<java.util.concurrent.Future<?>> all;
        synchronized (PENDING) {
            all = new ArrayList<>(PENDING);
            PENDING.clear();
        }
        for (var f : all) {
            try {
                f.get();
            } catch (Exception e) {
                KingdomCore.LOGGER.error("Saving a picture failed", e);
            }
        }
    }

    private static boolean active;
    private static final List<Drawn> drawn = new ArrayList<>();

    private Readability() {}

    /**
     * Screens already rebuilt to the design system: their readability problems fail CI. The others are only reported
     * until their batch lands (then they join this list, and finally every screen is checked strictly).
     */
    public static boolean strict(Screen screen) {
        if (screen instanceof KingdomScreen || screen instanceof WorkbenchScreen || screen instanceof WardrobeScreen) return true;
        return screen instanceof DialogScreen || screen instanceof BestiaryScreen || screen instanceof TravelScreen || screen instanceof TownMapScreen
                || screen instanceof PouchScreen || screen instanceof StationScreen || screen instanceof ShopScreen
                || screen instanceof BossPathScreen || screen instanceof BountyBoardScreen;
    }

    public static boolean active() {
        return active;
    }

    /** Called by the mixin for every string a GuiGraphics draws while a check runs. */
    public static void record(GuiGraphics g, Font font, String text, int width, int x, int y, int color, boolean shadow) {
        if (text == null || text.isBlank()) return;
        Matrix4f m = g.pose().last().pose();
        float sx = m.m00(), sy = m.m11();
        float gx = m.m30() + x * sx, gy = m.m31() + y * sy;
        float w = width * sx, h = (font.lineHeight - 1) * sy;
        // text scrolled out of a list is clipped away: only count what the scissor lets through
        if (!g.containsPointInScissor((int) (gx + Math.min(w, 2)), (int) (gy + h / 2))) return;
        // Font draws colours with almost no alpha as opaque
        int c = (color & 0xFC000000) == 0 ? color | 0xFF000000 : color;
        drawn.add(new Drawn(text.strip(), gx, gy, w, h, sx, c, shadow));
    }

    /** Collects a string's characters and the colour its style gives most of them (formatting codes beat the drawn colour). */
    public static final class Sink implements net.minecraft.util.FormattedCharSink {
        private final StringBuilder text = new StringBuilder();
        private final java.util.Map<Integer, Integer> colors = new java.util.HashMap<>();
        private int plain;

        @Override
        public boolean accept(int index, net.minecraft.network.chat.Style style, int codePoint) {
            text.appendCodePoint(codePoint);
            if (Character.isWhitespace(codePoint)) return true;
            if (style.getColor() == null) plain++;
            else colors.merge(style.getColor().getValue(), 1, Integer::sum);
            return true;
        }

        public String text() {
            return text.toString();
        }

        /** {@code drawn} (with its alpha), or the style colour most characters have. */
        public int color(int drawn) {
            int best = -1, count = plain;
            for (var e : colors.entrySet()) if (e.getValue() > count) {
                best = e.getKey();
                count = e.getValue();
            }
            return best < 0 ? drawn : (drawn & 0xFF000000) | (best & 0xFFFFFF);
        }
    }

    /** The result of drawing one screen at one GUI scale. */
    public record Result(List<String> problems, List<String> notes) {}

    /**
     * Draws {@code screen} at GUI scale {@code scale} into the main window, checks it and saves the picture as
     * {@code shots/<name>@<scale>x.png} when {@code shots} isn't null. Problems fail CI; notes are only reported.
     */
    public static Result check(Minecraft mc, Screen screen, String name, int scale, Path shots) {
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Window win = mc.getWindow();
        double oldScale = win.getGuiScale();
        int w = (int) Math.ceil(win.getWidth() / (double) scale);
        int h = (int) Math.ceil(win.getHeight() / (double) scale);
        String at = name + " @scale " + scale + " (" + w + "x" + h + "): ";
        NativeImage img = null;
        RenderSystem.backupProjectionMatrix();
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        try {
            win.setGuiScale(scale);
            screen.init(mc, w, h);
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.clearColor(0.16f, 0.2f, 0.14f, 1f);
            RenderSystem.clear(0x4100, Minecraft.ON_OSX);
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0f, w, h, 0f, 1000f, 21000f), VertexSorting.ORTHOGRAPHIC_Z);
            mv.translation(0f, 0f, -11000f);
            RenderSystem.applyModelViewMatrix();
            drawn.clear();
            active = true;
            GuiGraphics g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
            screen.render(g, -100, -100, 0f);
            g.flush();
            active = false;
            img = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            audit(screen, img, scale, at, problems, notes);
            if (shots != null) {
                Files.createDirectories(shots);
                // PNG encoding of a full-window picture is the slow part: do it on other cores, the image is closed there
                NativeImage pic = img;
                Path to = shots.resolve(name.replaceAll("[^A-Za-z0-9_.-]", "_") + "@" + scale + "x.png");
                img = null;
                PENDING.add(WRITERS.submit(() -> {
                    try (pic) {
                        pic.writeToFile(to);
                    } catch (Exception e) {
                        KingdomCore.LOGGER.error("Saving {} failed", to, e);
                    }
                }));
            }
        } catch (Exception e) {
            KingdomCore.LOGGER.error("Readability check of {} threw", at, e);
            problems.add(at + "drawing threw " + e);
        } finally {
            active = false;
            drawn.clear();
            if (img != null) img.close();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
            win.setGuiScale(oldScale);
        }
        return new Result(problems, notes);
    }

    private static void audit(Screen screen, NativeImage img, int scale, String at, List<String> problems, List<String> notes) {
        int[] panel = screen instanceof LayoutCheck lc ? lc.layoutPanel() : null;
        List<int[]> buttons = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget wd && wd.visible && !KingdomMenu.isTab(wd)) {
                buttons.add(new int[] {wd.getX(), wd.getY(), wd.getWidth(), wd.getHeight()});
            }
        }
        List<Drawn> list = new ArrayList<>(drawn);
        for (int i = 0; i < list.size(); i++) {
            Drawn d = list.get(i);
            String t = "'" + cut(d.text()) + "'";
            // each font pixel must cover a whole number of screen pixels (else it smears), and at least 2
            float px = d.scale() * scale;
            if (Math.abs(px - Math.round(px)) > 0.05f || px < 1.95f) {
                problems.add(at + "text " + t + " is drawn at " + String.format(Locale.ROOT, "%.2f", d.scale()) + "x = "
                        + String.format(Locale.ROOT, "%.2f", px) + " screen px per font px (needs a whole number, 2 or more)");
            }
            double c = outlinePass(list, i) ? -1 : contrast(img, d, scale);
            boolean hint = (d.color() & 0xFFFFFF) == (HudStyle.DISABLED & 0xFFFFFF);
            double min = hint ? MIN_CONTRAST_HINT : MIN_CONTRAST;
            if (c >= 0 && c < min) {
                problems.add(at + "text " + t + " has contrast " + String.format(Locale.ROOT, "%.1f", c) + ":1 (needs " + min + ")");
            }
            for (int j = i + 1; j < list.size(); j++) {
                Drawn o = list.get(j);
                if (overlapArea(d, o) >= 4 && !sameText(d, o)) {
                    problems.add(at + "text " + t + " and '" + cut(o.text()) + "' are drawn over each other");
                }
            }
            for (int[] b : buttons) {
                if (partlyUnder(d, b)) problems.add(at + "text " + t + " runs under a button at " + b[0] + "," + b[1]);
            }
            if (panel != null && d.y() > panel[1] && outside(d, panel)) {
                notes.add(at + "text " + t + " leaves the panel");
            }
        }
    }

    /** A black copy of a string drawn just around itself, as the outline of {@link HudStyle#outlined}. */
    private static boolean outlinePass(List<Drawn> list, int i) {
        Drawn d = list.get(i);
        if ((d.color() & 0xFFFFFF) != 0) return false;
        for (Drawn o : list) if (o != d && sameText(d, o) && (o.color() & 0xFFFFFF) != 0) return true;
        return false;
    }

    /** The same string drawn twice in one place (a shadow or a bold pass) isn't an overlap. */
    private static boolean sameText(Drawn a, Drawn b) {
        // a black outline (HudStyle.outlined) is drawn 1 px left, right, up and down: its passes are 2 px apart
        float near = (a.color() & 0xFFFFFF) == 0 || (b.color() & 0xFFFFFF) == 0 ? 2.5f : 1.5f;
        return a.text().equals(b.text()) && Math.abs(a.x() - b.x()) <= near && Math.abs(a.y() - b.y()) <= near;
    }

    private static float overlapArea(Drawn a, Drawn b) {
        float ox = Math.min(a.x() + a.w(), b.x() + b.w()) - Math.max(a.x(), b.x());
        float oy = Math.min(a.y() + a.h(), b.y() + b.h()) - Math.max(a.y(), b.y());
        return ox > 0 && oy > 0 ? ox * oy : 0;
    }

    /** True when the text is partly inside a button: a label fully inside it is the button's own. */
    private static boolean partlyUnder(Drawn d, int[] b) {
        float ox = Math.min(d.x() + d.w(), b[0] + b[2]) - Math.max(d.x(), b[0]);
        float oy = Math.min(d.y() + d.h(), b[1] + b[3]) - Math.max(d.y(), b[1]);
        if (ox <= 1 || oy <= 1) return false;
        boolean inside = d.x() >= b[0] - 0.5f && d.y() >= b[1] - 0.5f && d.x() + d.w() <= b[0] + b[2] + 0.5f && d.y() + d.h() <= b[1] + b[3] + 0.5f;
        return !inside;
    }

    private static boolean outside(Drawn d, int[] p) {
        return d.x() < p[0] - 1 || d.x() + d.w() > p[0] + p[2] + 1 || d.y() + d.h() > p[1] + p[3] + 1;
    }

    private static String cut(String s) {
        return s.length() > 40 ? s.substring(0, 37) + "..." : s;
    }

    // ------------------------------------------------------------ contrast on the real pixels

    /**
     * Contrast between the text colour and what is behind it, from the drawn picture: the background is the median
     * brightness of the pixels in the text's box that aren't the text or its shadow. -1 when it can't be measured.
     */
    static double contrast(NativeImage img, Drawn d, int scale) {
        int x0 = Math.max(0, (int) Math.floor(d.x() * scale));
        int y0 = Math.max(0, (int) Math.floor(d.y() * scale));
        int x1 = Math.min(img.getWidth(), (int) Math.ceil((d.x() + d.w()) * scale));
        int y1 = Math.min(img.getHeight(), (int) Math.ceil((d.y() + d.h()) * scale));
        if (x1 - x0 < 2 || y1 - y0 < 2) return -1;
        int text = d.color() & 0xFFFFFF;
        int shadow = d.shadow() ? shadowOf(text) : -1;
        List<Double> bg = background(img, x0, y0, x1, y1, text, shadow);
        // a shadow as dark as the panel itself would take the whole background with it: then only leave out the text
        if (shadow >= 0 && bg.size() < (x1 - x0) * (y1 - y0) / 4) bg = background(img, x0, y0, x1, y1, text, -1);
        if (bg.size() < 6) return -1;
        bg.sort(null);
        double back = bg.get(bg.size() / 2);
        double fore = luminance(blend(text, (d.color() >>> 24) / 255.0, back));
        double hi = Math.max(fore, back), lo = Math.min(fore, back);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static List<Double> background(NativeImage img, int x0, int y0, int x1, int y1, int text, int shadow) {
        List<Double> bg = new ArrayList<>();
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int abgr = img.getPixelRGBA(x, y);
                int rgb = ((abgr & 0xFF) << 16) | (abgr & 0xFF00) | ((abgr >> 16) & 0xFF);
                if (dist(rgb, text) < 48 || (shadow >= 0 && dist(rgb, shadow) < 24)) continue;
                bg.add(luminance(rgb));
            }
        }
        return bg;
    }

    /** Text colour with alpha over a background of luminance {@code back} (as grey), as RGB. */
    private static int blend(int rgb, double alpha, double back) {
        if (alpha >= 0.99) return rgb;
        int g = (int) Math.round(Math.pow(back, 1 / 2.2) * 255);
        int r = (int) Math.round(((rgb >> 16) & 255) * alpha + g * (1 - alpha));
        int gg = (int) Math.round(((rgb >> 8) & 255) * alpha + g * (1 - alpha));
        int b = (int) Math.round((rgb & 255) * alpha + g * (1 - alpha));
        return (r << 16) | (gg << 8) | b;
    }

    static int shadowOf(int rgb) {
        return (((rgb >> 16) & 255) / 4 << 16) | (((rgb >> 8) & 255) / 4 << 8) | ((rgb & 255) / 4);
    }

    private static int dist(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) + Math.abs((a & 255) - (b & 255));
    }

    /** WCAG relative luminance. */
    public static double luminance(int rgb) {
        return 0.2126 * channel((rgb >> 16) & 255) + 0.7152 * channel((rgb >> 8) & 255) + 0.0722 * channel(rgb & 255);
    }

    private static double channel(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
