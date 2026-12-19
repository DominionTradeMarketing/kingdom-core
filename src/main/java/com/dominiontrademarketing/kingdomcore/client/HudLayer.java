package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Client only: the Kingdom Core HUD. A skill bar with cooldowns next to the hotbar, and a tracker in the
 * right edge with coins, the next step (with an arrow pointing the way) and the tracked quest.
 */
public final class HudLayer {
    private static final int SLOT = 20;
    private static final int GAP = 3;
    private static final int TRACKER_WIDTH = 150;
    private static final ItemStack COIN = new ItemStack(Items.GOLD_NUGGET);

    private HudLayer() {}

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen() || !ClientState.hasData()) return;
        Nav.pushBottom(g);
        renderSkillBar(g, mc);
        g.pose().popPose();
        renderTracker(g, mc);
        RaidBanner.render(g, delta.getGameTimeDeltaPartialTick(false));
        RewardToasts.render(g, delta.getGameTimeDeltaPartialTick(false));
    }

    // ------------------------------------------------------------ skill bar

    private static void renderSkillBar(GuiGraphics g, Minecraft mc) {
        JsonObject cls = ClientState.currentClass();
        if (cls == null) return;
        int w = g.guiWidth();
        int h = g.guiHeight();
        int barWidth = 4 * SLOT + 3 * GAP;
        int x0 = w / 2 + 91 + 8;
        int y0 = h - SLOT - 1;
        if (x0 + barWidth > w - 2) {
            // Narrow window: sit above the hotbar on the right instead.
            x0 = w - barWidth - 4;
            y0 = h - SLOT - 64;
        }
        Font font = mc.font;
        JsonArray slots = cls.getAsJsonArray("slots");
        for (int i = 0; i < 4; i++) {
            int x = x0 + i * (SLOT + GAP);
            String skillId = i < slots.size() ? slots.get(i).getAsString() : "";
            JsonObject skill = ClientState.skill(cls, skillId);
            long[] cd = skill == null ? null : ClientState.cooldown(skillId);
            // Painted slot: gold-lit when the skill is ready, plain when empty or cooling down.
            if (skill == null) HudArt.tint(0.6f, 0.6f, 0.6f, 1f);
            HudArt.draw(g, skill != null && cd == null ? "slot_ready" : "slot", x - 2, y0 - 2, SLOT + 4, SLOT + 4, 32, 32);
            HudArt.tint(1f, 1f, 1f, 1f);
            if (skill != null) {
                ClientState.drawSkillIcon(g, skill, x + 2, y0 + 2);
                if (cd != null) {
                    int shade = (int) Math.ceil(SLOT * (double) cd[0] / cd[1]);
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);
                    g.fill(x, y0 + SLOT - shade, x + SLOT, y0 + SLOT, 0xB0000000);
                    String secs = String.valueOf((cd[0] + 19) / 20);
                    g.drawString(font, secs, x + (SLOT - font.width(secs)) / 2 + 1, y0 + 6, 0xFFFFFFFF, true);
                    g.pose().popPose();
                }
            }
            String key = KingdomClient.keyName(i);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, key, x + SLOT - font.width(key), y0 - 9, skill == null ? 0xFF808080 : 0xFFFFE080, true);
            g.pose().popPose();
        }
    }

    // ------------------------------------------------------------ tracker

    /**
     * The tracker, on the right edge below the potion icons (the top left is the minimap's).
     * The next step with an arrow, and ONE quest: the tracked one, or the newest. Everything else lives in the quest
     * log (J). Drawn at full size (never a fractional scale, which smears the letters); the HUD's own GUI scale keeps
     * it small (docs/ui-design-system.md).
     */
    private static void renderTracker(GuiGraphics g, Minecraft mc) {
        Font font = mc.font;
        float scale = 1f;
        int screenW = (int) (g.guiWidth() / scale);
        int x = screenW - TRACKER_WIDTH - 4;
        int y = (int) (56 / scale);
        int inner = TRACKER_WIDTH - 8;
        List<Runnable> draw = new ArrayList<>();
        int[] cy = {y + 4};

        // No coins / class / clan rows: coins sit in the chip over the hotbar, class and clan in the menu (Character,
        // Kingdom). The tracker only says what to do next, like WoW's and FFXIV's quest trackers.

        // Like WoW's objective tracker and FFXIV's duty list: the quest's name, then ONE guidance row (a proper arrow,
        // what you're heading for, distance and compass direction, like GW2's content guide or Wynncraft's compass),
        // then the objectives with their counts first. Any other next step (getting started, bosses) is the same row.
        JsonObject goal = ClientState.goal();
        JsonObject tracked = ClientState.shownQuest();
        List<JsonObject> active = ClientState.activeQuests();
        JsonObject q = tracked;
        // The tracked quest always shows its own next step under its name; a step that isn't a quest's (getting
        // started, the next boss) sits above it.
        JsonObject questStep = q != null && q.has("step") ? q.getAsJsonObject("step") : null;
        JsonObject top = goal != null && !(goal.has("quest") && questStep != null) ? goal : null;

        if (goal != null && goal.has("path")) {
            // "Getting started 3/6" with a small progress bar, above the step
            cy[0] += 2;
            String path = ClientState.str(goal, "path");
            int stepNo = ClientState.integer(goal, "pathStep");
            int steps = Math.max(1, ClientState.integer(goal, "pathSteps"));
            int py = cy[0];
            draw.add(() -> {
                g.drawString(font, path, x + 4, py, HudStyle.GOLD, true);
                int bx = x + 8 + font.width(path), bw = x + TRACKER_WIDTH - 5 - bx;
                if (bw > 12) {
                    g.fill(bx, py + 3, bx + bw, py + 6, 0xFF302814);
                    g.fill(bx, py + 3, bx + bw * stepNo / steps, py + 6, 0xFFE0B040);
                }
            });
            cy[0] += 11;
        }
        if (top != null) guidance(g, font, mc, top, x, inner, cy, draw);

        // Explore: the nearest watchtower to climb or marked site to visit, with its own arrow (wild/Watchtowers)
        JsonObject explore = ClientState.explore();
        if (explore != null && explore.has("x")) {
            cy[0] += 3;
            Vec3 me = mc.player.position();
            double ex = explore.get("x").getAsDouble() - me.x, ez = explore.get("z").getAsDouble() - me.z;
            int dist = (int) Math.sqrt(ex * ex + ez * ez);
            float rel = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-ex, ez)) - mc.player.getYRot());
            // the whole line shows, wrapped: two lines cut "... and ring its bell ·" short of the distance (person's
            // screenshots 2026-12-18). The tracker's left edge is x + 18 here, so the width is inner - 18.
            List<FormattedCharSequence> lines = font.split(Component.literal(ClientState.str(explore, "text") + " · " + dist + " m"), inner - 18);
            int ey = cy[0];
            draw.add(() -> drawArrow(g, x + 9, ey + 5, rel, 0xFF9FE6F0));
            for (int i = 0; i < lines.size() && i < 3; i++) {
                FormattedCharSequence line = lines.get(i);
                int ly = ey + i * 10;
                draw.add(() -> g.drawString(font, line, x + 18, ly, 0xFF9FE6F0, true));
            }
            cy[0] += Math.min(3, lines.size()) * 10;
        }

        // One quest only.
        if (q != null) {
            cy[0] += 3;
            int sepY = cy[0] - 2;
            draw.add(() -> g.fill(x + 4, sepY, x + TRACKER_WIDTH - 4, sepY + 1, 0x30FFFFFF));
            boolean ready = ClientState.bool(q, "ready");
            if (q.has("story")) {
                // Main story label, like "Naga story 2/4"
                String story = font.plainSubstrByWidth("★ " + ClientState.str(q, "story") + " " + ClientState.integer(q, "part") + "/" + ClientState.integer(q, "parts"), inner);
                int sy = cy[0];
                draw.add(() -> g.drawString(font, story, x + 4, sy, 0xFFE0A8FF, true));
                cy[0] += 10;
            }
            String name = HudStyle.fit(font, ClientState.str(q, "name"), inner);
            int ny = cy[0];
            draw.add(() -> g.drawString(font, name, x + 4, ny, ready ? HudStyle.GOOD : HudStyle.HEADER, true));
            cy[0] += 11;
            if (questStep != null && !ready) guidance(g, font, mc, questStep, x, inner, cy, draw);
            if (ready) {
                String back = HudStyle.fit(font, "Done! Press " + KingdomClient.questKeyName() + " to hand in", inner - 6);
                int ly = cy[0];
                draw.add(() -> g.drawString(font, back, x + 8, ly, HudStyle.GOOD, true));
                cy[0] += 10;
            } else {
                // WoW style: the count first ("0/8 Road bandits"), so the numbers line up and the name never wraps.
                int countW = 0;
                for (JsonElement oe : q.getAsJsonArray("objectives")) {
                    JsonObject o = oe.getAsJsonObject();
                    countW = Math.max(countW, font.width(ClientState.integer(o, "count") + "/" + ClientState.integer(o, "count")));
                }
                int cw = countW;
                for (JsonElement oe : q.getAsJsonArray("objectives")) {
                    JsonObject o = oe.getAsJsonObject();
                    int have = ClientState.integer(o, "have");
                    int count = ClientState.integer(o, "count");
                    boolean done = have >= count;
                    String num = done ? "✔" : have + "/" + count;
                    String text = HudStyle.fit(font, ClientState.str(o, "text"), inner - 10 - cw);
                    int ly = cy[0];
                    draw.add(() -> {
                        g.drawString(font, num, x + 8 + cw - font.width(num), ly, done ? HudStyle.GOOD : HudStyle.MUTED, true);
                        g.drawString(font, text, x + 12 + cw, ly, done ? HudStyle.GOOD : HudStyle.TEXT, true);
                    });
                    cy[0] += 10;
                }
            }
        }
        // Daily contracts, one short line while some are left.
        JsonObject daily = ClientState.contracts();
        if (daily != null && daily.has("list")) {
            int done = 0;
            int total = daily.getAsJsonArray("list").size();
            for (JsonElement e : daily.getAsJsonArray("list")) if (ClientState.bool(e.getAsJsonObject(), "done")) done++;
            if (total > 0 && done < total) {
                String line = font.plainSubstrByWidth("Daily contracts " + done + "/" + total, inner);
                int dy = cy[0] + 2;
                draw.add(() -> g.drawString(font, line, x + 4, dy, 0xFFFFB040, true));
                cy[0] += 12;
            }
        }
        String more = (active.size() > 1 ? "+" + (active.size() - 1) + " more quests · " : "") + KingdomClient.menuKeyName() + ": menu";
        if (!more.isEmpty()) {
            int my = cy[0];
            draw.add(() -> g.drawString(font, more, x + TRACKER_WIDTH - 4 - font.width(more), my, HudStyle.MUTED, true));
            cy[0] += 10;
        }

        int bottom = cy[0] + 1;
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        trackerBack(g, x, y, TRACKER_WIDTH, bottom - y);
        draw.forEach(Runnable::run);
        g.pose().popPose();
    }

    /**
     * The tracker's backing: a soft dark strip with a thin gold edge on the left, no heavy frame, so it reads as part of
     * the world view (WoW draws no box at all; FFXIV a faint shade). Text keeps its shadow for bright skies.
     */
    private static void trackerBack(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w, y + h, 0x8C0E0C12);
        g.fill(x, y + 1, x + 1, y + h - 1, 0x8C0E0C12);
        g.fill(x, y + 2, x + 1, y + h - 2, 0xC0C9A04A);
    }

    /** Tracker text that needed more than two lines since the last check (the play test fails on any). */
    public static final java.util.Set<String> CLIPPED = new java.util.LinkedHashSet<>();

    /** Draws {@code text} wrapped to {@code width}, two lines at most (noted in {@link #CLIPPED} if it needed more). */
    private static void wrapped(net.minecraft.client.gui.Font font, String text, int width, List<Runnable> draw, GuiGraphics g,
            int x, int[] cy, int color) {
        List<FormattedCharSequence> lines = font.split(Component.literal(text), width);
        if (lines.size() > 2) CLIPPED.add(text);
        for (int i = 0; i < lines.size() && i < 2; i++) {
            FormattedCharSequence line = lines.get(i);
            int ly = cy[0];
            int lx = i == 0 ? x : x + 4; // a wrapped second line sits indented under the first
            draw.add(() -> g.drawString(font, line, lx, ly, color, true));
            cy[0] += 10;
        }
    }

    /**
     * The guidance row: a clean arrow, the target ("Road Bandit", "The Naga's gate", "Market Trader"), the distance and
     * compass direction on the right, and a short muted note under it ("Head out of town", "12 blocks down"). Steps
     * without a target (older goals) show their text instead.
     */
    private static void guidance(GuiGraphics g, Font font, Minecraft mc, JsonObject goal, int x, int inner, int[] cy, List<Runnable> draw) {
        boolean hasTarget = goal.has("x");
        String target = ClientState.str(goal, "target");
        String note = ClientState.str(goal, "note");
        int rowY = cy[0];
        String right = "";
        int color = HudStyle.WHERE;
        float rel = 0;
        if (hasTarget) {
            Vec3 me = mc.player.position();
            double dx = goal.get("x").getAsDouble() - me.x;
            double dz = goal.get("z").getAsDouble() - me.z;
            int dist = (int) Math.sqrt(dx * dx + dz * dz);
            rel = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getYRot());
            right = dist < 4 ? "Here" : dist + " m " + compass(dx, dz);
            if (dist < 4) color = HudStyle.GOOD;
        }
        float arrowRel = rel;
        int arrowColor = color;
        if (target.isEmpty()) {
            // free text (getting started, idle goals): up to three lines
            List<FormattedCharSequence> lines = font.split(Component.literal(ClientState.str(goal, "text")), inner - 14);
            if (lines.size() > 3) CLIPPED.add(ClientState.str(goal, "text"));
            for (int i = 0; i < lines.size() && i < 3; i++) {
                FormattedCharSequence line = lines.get(i);
                int ly = rowY + i * 10;
                draw.add(() -> g.drawString(font, line, x + 18, ly, HudStyle.WHERE, true));
            }
            cy[0] += Math.max(1, Math.min(3, lines.size())) * 10;
            if (hasTarget) {
                String r = right;
                int dy = cy[0];
                draw.add(() -> drawArrow(g, x + 9, rowY + 4, arrowRel, arrowColor == HudStyle.GOOD ? HudStyle.GOOD : HudStyle.GOLD));
                draw.add(() -> g.drawString(font, r, x + 18, dy, HudStyle.MUTED, true));
                cy[0] += 10;
            } else {
                draw.add(() -> g.drawString(font, "»", x + 6, rowY, HudStyle.WHERE, true));
            }
        } else {
            String r = right;
            int rw = r.isEmpty() ? 0 : font.width(r) + 6;
            String t = HudStyle.fit(font, target, inner - 16 - rw);
            draw.add(() -> {
                if (hasTarget) drawArrow(g, x + 9, rowY + 4, arrowRel, arrowColor == HudStyle.GOOD ? HudStyle.GOOD : HudStyle.GOLD);
                else g.drawString(font, "»", x + 6, rowY, HudStyle.WHERE, true);
                g.drawString(font, t, x + 18, rowY, arrowColor, true);
                if (!r.isEmpty()) g.drawString(font, r, x + TRACKER_WIDTH - 4 - font.width(r), rowY, HudStyle.MUTED, true);
            });
            cy[0] += 11;
        }
        // The short note; with no arrow and no note, where to go instead (the quest's map area).
        String sub = !note.isEmpty() ? note : hasTarget ? "" : ClientState.str(goal, "where");
        if (!sub.isEmpty()) {
            List<FormattedCharSequence> wl = font.split(Component.literal(sub), inner - 18);
            for (int i = 0; i < wl.size() && i < 2; i++) {
                FormattedCharSequence line = wl.get(i);
                int wy = cy[0];
                draw.add(() -> g.drawString(font, line, x + 18, wy, HudStyle.WHERE, true));
                cy[0] += 10;
            }
        }
        String reward = ClientState.str(goal, "reward");
        if (!reward.isEmpty()) {
            String line = HudStyle.fit(font, "Reward: " + reward, inner - 18);
            int ry = cy[0];
            draw.add(() -> g.drawString(font, line, x + 18, ry, 0xFFC8A860, true));
            cy[0] += 10;
        }
        // A second track that is waiting its turn (the next boss while levelling, kingdom steps during the story):
        // one grey line, so no guide hides another (fix #8).
        String also = ClientState.str(goal, "also");
        if (!also.isEmpty()) {
            String line = HudStyle.fit(font, also, inner - 18);
            int ay = cy[0];
            draw.add(() -> g.drawString(font, line, x + 18, ay, HudStyle.MUTED, true));
            cy[0] += 10;
        }
        cy[0] += 1;
    }

    /** "N", "NE", ... for a direction in the world (north is -Z). */
    static String compass(double dx, double dz) {
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        double deg = (Math.toDegrees(Math.atan2(dx, -dz)) + 360 + 22.5) % 360;
        return dirs[(int) (deg / 45) % 8];
    }

    /** A small arrow pointing {@code degrees} clockwise from straight up (up = the way the player faces). */
    static void drawArrow(GuiGraphics g, int cx, int cy, float degrees, int color) {
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(degrees));
        // dark outline first, then a filled head (wide triangle) and a short shaft: reads as an arrow at any angle
        for (int i = 0; i < 5; i++) g.fill(-i - 2, -6 + i, i + 2, -3 + i, 0xFF000000);
        g.fill(-2, -2, 2, 6, 0xFF000000);
        for (int i = 0; i < 4; i++) g.fill(-i - 1, -5 + i, i + 1, -4 + i, color);
        g.fill(-1, -1, 1, 5, color);
        pose.popPose();
    }
}
