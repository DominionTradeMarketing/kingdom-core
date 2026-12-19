package com.dominiontrademarketing.kingdomcore.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: the ONE small banner at the top centre for finished things and rewards (server side:
 * network/Toasts). Play test 2026-12-18, finishing a quest: "So much shit on my screen". A huge title, a subtitle,
 * three chat lines and an action bar line all said the same thing. Now it is one framed plate in the HUD style,
 * like the achievement and quest pop-ups of MMOs (WoW's "Quest complete" toast, Minecraft's own advancement toast):
 *
 * <pre>
 *        QUEST COMPLETE
 *     Swamp Scout Recon
 *   [+60 coins] [+90 XP]
 * </pre>
 *
 * Banners queue up and show one at a time; a small reward line ("+20 coins · found Old Shrine") merges into a banner
 * with the same name. It sits under any boss bars and waits while a raid banner is up.
 */
public final class RewardToasts {
    private static final int SHOW_TICKS = 80;
    private static final int REWARD_TICKS = 50;
    private static final int MAX_QUEUE = 6;
    private static final int MIN_W = 140;
    private static final int MAX_W = 260;
    private static final int PAD = 8;
    private static final int LINE_H = 10;
    private static final int MAX_LINE_ROWS = 2;
    private static final int CHIP_H = 10;
    private static final int CHIP_GAP = 4;

    /** One banner from the server. */
    record Toast(String kind, String head, String title, String line, List<String> chips) {
        boolean compact() {
            return kind.equals("reward");
        }

        int ticks() {
            return compact() ? REWARD_TICKS : SHOW_TICKS;
        }
    }

    private static final Deque<Toast> QUEUE = new ArrayDeque<>();
    private static Toast current;
    private static long shownAt = -1;
    /** Bottom of the boss bars drawn this frame (0 when none), so the banner sits under them. */
    private static int bossBottom;
    private static long bossFrameAt;

    private RewardToasts() {}

    public static void init() {
        // First in line: Twilight Forest draws its own boss bars from this event and cancels it, and a cancelled
        // event skips later listeners, so at normal priority its bars could slip past us.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, RewardToasts::onBossBar);
    }

    private static void onBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        // A beaten raid boss keeps its bar, empty, for as long as it takes to die (the Hydra: 10 seconds, play test
        // 2026-12-18). In a dungeon an empty bar is a dead boss or a cleared room: don't draw it.
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (event.getBossEvent().getProgress() <= 0.001f && mc.level != null
                && mc.level.dimension().location().toString().equals("kingdom_core:dungeons")) {
            event.setCanceled(true);
            event.setIncrement(0);
            return;
        }
        bossBottom = Math.max(event.getY() + event.getIncrement(), bossBottom);
        bossFrameAt = System.nanoTime();
    }

    /** True if a boss bar was drawn in the last half second (the play test checks a dead boss leaves none). */
    public static boolean bossBarShowing() {
        return System.nanoTime() - bossFrameAt < 500_000_000L;
    }

    static Toast parse(JsonObject o) {
        List<String> chips = new ArrayList<>();
        if (o.has("chips") && o.get("chips").isJsonArray()) {
            JsonArray a = o.getAsJsonArray("chips");
            for (JsonElement e : a) chips.add(e.getAsString());
        }
        return new Toast(ClientState.str(o, "kind"), ClientState.str(o, "head"), ClientState.str(o, "title"),
                ClientState.str(o, "line"), chips);
    }

    /** Recent banners as "head: title", newest last (the play test checks these instead of chat). */
    private static final Deque<String> SEEN = new ArrayDeque<>();

    /** True if a recent banner's "head: title" contains {@code text}. */
    public static boolean seen(String text) {
        return SEEN.stream().anyMatch(s -> s.contains(text));
    }

    /** A banner from the server: merges into one already up or waiting with the same name, else joins the queue. */
    public static void show(JsonObject o) {
        Toast t = parse(o);
        SEEN.addLast(t.head() + ": " + t.title() + " " + String.join(" ", t.chips()));
        while (SEEN.size() > 30) SEEN.pollFirst();
        if (t.compact()) {
            if (current != null && current.title().equals(t.title()) && !expired()) {
                current = merge(current, t);
                return;
            }
            for (Toast q : List.copyOf(QUEUE)) {
                if (q.title().equals(t.title())) {
                    replace(q, merge(q, t));
                    return;
                }
            }
        }
        if (QUEUE.size() >= MAX_QUEUE) QUEUE.pollFirst();
        QUEUE.addLast(t);
    }

    private static Toast merge(Toast into, Toast extra) {
        List<String> chips = new ArrayList<>(into.chips());
        chips.addAll(extra.chips());
        return new Toast(into.kind(), into.head(), into.title(), into.line(), chips);
    }

    private static void replace(Toast old, Toast now) {
        List<Toast> all = new ArrayList<>(QUEUE);
        all.set(all.indexOf(old), now);
        QUEUE.clear();
        QUEUE.addAll(all);
    }

    private static long now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime();
    }

    private static boolean expired() {
        return current == null || now() - shownAt >= current.ticks() || now() < shownAt;
    }

    /** True while a banner is up (the play test reads this). */
    public static boolean showing() {
        return current != null && !expired();
    }

    // ------------------------------------------------------------ layout

    /** Where everything of one banner goes, for drawing and for the CI layout check. */
    record Layout(int w, int h, String head, List<FormattedCharSequence> title, float titleScale, List<FormattedCharSequence> lines,
                  List<String> chips, int chipsW, List<String> problems) {
    }

    static Layout layout(Font font, Toast t, int screenW) {
        List<String> problems = new ArrayList<>();
        int maxW = Math.min(MAX_W, screenW - 16);
        int inner = maxW - 2 * PAD;
        List<String> chips = new ArrayList<>();
        int chipsW = 0;
        for (String c : t.chips()) {
            int cw = font.width(c) + 6;
            if (chipsW + cw + (chips.isEmpty() ? 0 : CHIP_GAP) > inner) {
                problems.add("chips don't fit: " + t.chips());
                break;
            }
            chipsW += cw + (chips.isEmpty() ? 0 : CHIP_GAP);
            chips.add(c);
        }
        if (t.compact()) {
            String name = t.title().isEmpty() ? "" : "· " + t.title();
            int room = inner - chipsW - (name.isEmpty() ? 0 : 4);
            String shown = HudStyle.fit(font, name, Math.max(0, room));
            if (!shown.equals(name)) problems.add("reason cut: " + t.title());
            int w = Math.max(80, chipsW + (shown.isEmpty() ? 0 : 4 + font.width(shown)) + 2 * PAD);
            return new Layout(w, 14, "", List.of(Component.literal(shown).getVisualOrderText()), 1f, List.of(), chips, chipsW, problems);
        }
        String head = t.head().toUpperCase(java.util.Locale.ROOT);
        int titleW = font.width(t.title());
        float big = HudStyle.crispScale(1.25f);
        float scale = titleW * big <= inner ? big : 1f;
        // a long name wraps onto a second row at normal size; more than that is a problem
        List<FormattedCharSequence> title = new ArrayList<>(font.split(Component.literal(t.title()), inner));
        if (title.size() > MAX_LINE_ROWS) {
            problems.add("title over " + MAX_LINE_ROWS + " rows: " + t.title());
            title = new ArrayList<>(title.subList(0, MAX_LINE_ROWS));
        }
        if (title.size() > 1) scale = 1f;
        List<FormattedCharSequence> lines = new ArrayList<>();
        if (!t.line().isEmpty()) {
            List<FormattedCharSequence> all = font.split(Component.literal(t.line()), inner);
            lines.addAll(all.subList(0, Math.min(MAX_LINE_ROWS, all.size())));
            if (all.size() > MAX_LINE_ROWS) problems.add("line over " + MAX_LINE_ROWS + " rows: " + t.line());
        }
        int textW = font.width(head) + 24;
        for (FormattedCharSequence l : title) textW = Math.max(textW, Math.round(font.width(l) * scale));
        for (FormattedCharSequence l : lines) textW = Math.max(textW, font.width(l));
        int w = Mth.clamp(Math.max(textW, chipsW) + 2 * PAD, Math.min(MIN_W, maxW), maxW);
        int h = 5 + LINE_H + title.size() * Math.round(LINE_H * scale) + 1 + lines.size() * LINE_H + (chips.isEmpty() ? 0 : CHIP_H + 4) + 4;
        return new Layout(w, h, head, title, scale, lines, chips, chipsW, problems);
    }

    /** Text that would be cut or not fit at this screen width (the CI layout check fails on any). */
    public static List<String> problems(JsonObject o, int screenW) {
        Minecraft mc = Minecraft.getInstance();
        return layout(mc.font, parse(o), screenW).problems();
    }

    // ------------------------------------------------------------ drawing

    static void render(GuiGraphics g, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            current = null;
            QUEUE.clear();
            return;
        }
        if (RaidBanner.showing()) return;
        if (expired()) {
            current = QUEUE.pollFirst();
            shownAt = now();
            if (current == null) return;
        }
        int top = System.nanoTime() - bossFrameAt < 200_000_000L ? bossBottom + 2 : 6;
        bossBottom = 0;
        draw(g, mc.font, current, top, now() - shownAt + partialTick);
    }

    /** Draws one banner at {@code top}, {@code age} ticks after it came up (slides in, fades out). */
    static void draw(GuiGraphics g, Font font, Toast t, int top, float age) {
        Layout l = layout(font, t, g.guiWidth());
        float in = Mth.clamp(age / 6f, 0f, 1f);
        float alpha = Mth.clamp((t.ticks() - age) / 12f, 0f, 1f);
        if (alpha <= 0.02f) return;
        int x = (g.guiWidth() - l.w()) / 2;
        int y = Math.round(top - (1f - in) * (l.h() + 8));
        int a = Math.max(8, Math.round(alpha * 255)) << 24;
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.setColor(1f, 1f, 1f, alpha);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        HudStyle.plate(g, x, y, l.w(), l.h());
        g.setColor(1f, 1f, 1f, 1f);
        if (t.compact()) {
            int cx = x + PAD;
            for (String c : l.chips()) cx += chip(g, font, c, cx, y + 2, a) + CHIP_GAP;
            g.drawString(font, l.title().get(0), cx, y + 3, (HudStyle.MUTED & 0xFFFFFF) | a, true);
            g.pose().popPose();
            return;
        }
        int accent = accent(t.kind());
        int cy = y + 5;
        // heading with a short rule each side, like the menus' section heads
        int hw = font.width(l.head());
        int hx = (g.guiWidth() - hw) / 2;
        g.drawString(font, l.head(), hx, cy, (accent & 0xFFFFFF) | a, true);
        int ruleA = Math.round(alpha * 0x70) << 24;
        g.fill(x + PAD, cy + 4, hx - 4, cy + 5, (HudStyle.TRIM_LIGHT & 0xFFFFFF) | ruleA);
        g.fill(hx + hw + 4, cy + 4, x + l.w() - PAD, cy + 5, (HudStyle.TRIM_LIGHT & 0xFFFFFF) | ruleA);
        cy += LINE_H + 1;
        for (FormattedCharSequence line : l.title()) {
            g.pose().pushPose();
            g.pose().translate(g.guiWidth() / 2f, cy, 0);
            g.pose().scale(l.titleScale(), l.titleScale(), 1f);
            g.drawString(font, line, -font.width(line) / 2, 0, (HudStyle.TEXT & 0xFFFFFF) | a, true);
            g.pose().popPose();
            cy += Math.round(LINE_H * l.titleScale());
        }
        cy += 1;
        for (FormattedCharSequence line : l.lines()) {
            g.drawString(font, line, (g.guiWidth() - font.width(line)) / 2, cy, (HudStyle.MUTED & 0xFFFFFF) | a, true);
            cy += LINE_H;
        }
        if (!l.chips().isEmpty()) {
            int cx = (g.guiWidth() - l.chipsW()) / 2;
            cy += 2;
            for (String c : l.chips()) cx += chip(g, font, c, cx, cy, a) + CHIP_GAP;
        }
        g.pose().popPose();
    }

    /** A reward chip: coins in gold, XP in green, items in white. Returns its width. */
    private static int chip(GuiGraphics g, Font font, String text, int x, int y, int alphaBits) {
        int w = font.width(text) + 6;
        g.fill(x, y, x + w, y + CHIP_H, (Math.round((alphaBits >>> 24) * 0.55f)) << 24);
        g.fill(x, y + CHIP_H, x + w, y + CHIP_H + 1, (HudStyle.TRIM & 0xFFFFFF) | alphaBits);
        int color = text.contains("coin") ? HudStyle.GOLD : text.endsWith("XP") ? HudStyle.GOOD : HudStyle.TEXT;
        g.drawString(font, text, x + 3, y + 1, (color & 0xFFFFFF) | alphaBits, true);
        return w;
    }

    private static int accent(String kind) {
        return switch (kind) {
            case "level" -> 0xFFE0A8FF;
            case "found" -> 0xFF8FD8E8;
            case "starter" -> HudStyle.GOOD;
            default -> HudStyle.HEADER;
        };
    }
}
