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
        renderSkillBar(g, mc);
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
     * Coins and class, the next step with an arrow, and ONE quest: the tracked one, or the newest.
     * Everything else lives in the quest log (J). Drawn at 80% size so it stays small.
     */
    private static void renderTracker(GuiGraphics g, Minecraft mc) {
        Font font = mc.font;
        float scale = 0.8f;
        int screenW = (int) (g.guiWidth() / scale);
        int x = screenW - TRACKER_WIDTH - 4;
        int y = (int) (56 / scale);
        int inner = TRACKER_WIDTH - 8;
        List<Runnable> draw = new ArrayList<>();
        int[] cy = {y + 4};

        JsonObject cls = ClientState.currentClass();
        String coins = ClientState.coins() + " coins";
        String clsName = cls == null ? "No class" : ClientState.str(cls, "name");
        int coinY = cy[0];
        draw.add(() -> {
            HudArt.icon(g, "coin", x + 3, coinY - 1, 10);
            g.drawString(font, coins, x + 15, coinY, 0xFFFFD84A, true);
            g.drawString(font, clsName, x + TRACKER_WIDTH - 4 - font.width(clsName), coinY, 0xFFB0B0B0, true);
        });
        cy[0] += 11;

        // Clan, if any.
        JsonObject state = ClientState.get();
        if (state.has("clan")) {
            JsonObject clan = state.getAsJsonObject("clan");
            boolean king = ClientState.bool(clan, "king");
            String left = ClientState.str(clan, "name");
            String tier = ClientState.str(clan, "tier");
            int clanY = cy[0];
            draw.add(() -> {
                HudArt.icon(g, king ? "crown" : "banner", x + 3, clanY - 1, 10);
                g.drawString(font, font.plainSubstrByWidth(left, inner - font.width(tier) - 18), x + 15, clanY, 0xFFE0B0FF, true);
                g.drawString(font, tier, x + TRACKER_WIDTH - 4 - font.width(tier), clanY, 0xFF909090, true);
            });
            cy[0] += 11;
        }

        // Next step: arrow, text, distance.
        JsonObject goal = ClientState.goal();
        // On a quest: show the next step of the quest the player tracks (J), not whichever the server picked.
        JsonObject tracked = ClientState.shownQuest();
        if (goal != null && goal.has("quest") && tracked != null && tracked.has("step")) goal = tracked.getAsJsonObject("step");
        if (goal != null && goal.has("path")) {
            // "Getting started 3/6" with a small progress bar, above the step
            cy[0] += 2;
            String path = ClientState.str(goal, "path");
            int stepNo = ClientState.integer(goal, "pathStep");
            int steps = Math.max(1, ClientState.integer(goal, "pathSteps"));
            int py = cy[0];
            draw.add(() -> {
                g.drawString(font, path, x + 4, py, 0xFFFFD84A, true);
                int bx = x + 8 + font.width(path), bw = x + TRACKER_WIDTH - 5 - bx;
                if (bw > 12) {
                    g.fill(bx, py + 3, bx + bw, py + 6, 0xFF302814);
                    g.fill(bx, py + 3, bx + bw * stepNo / steps, py + 6, 0xFFE0B040);
                }
            });
            cy[0] += 11;
        }
        if (goal != null) {
            boolean hasTarget = goal.has("x");
            List<FormattedCharSequence> lines = font.split(Component.literal(ClientState.str(goal, "text")), inner - 14);
            // up to three lines for the step (hints carry where and when); anything longer is a text bug
            if (lines.size() > 3) CLIPPED.add(ClientState.str(goal, "text"));
            int textY = cy[0];
            for (int i = 0; i < lines.size() && i < 3; i++) {
                FormattedCharSequence line = lines.get(i);
                int ly = textY + i * 10;
                draw.add(() -> g.drawString(font, line, x + 18, ly, 0xFF7FD4FF, true));
            }
            cy[0] += Math.min(3, lines.size()) * 10;
            if (hasTarget) {
                Vec3 me = mc.player.position();
                double dx = goal.get("x").getAsDouble() - me.x;
                double dz = goal.get("z").getAsDouble() - me.z;
                int dist = (int) Math.sqrt(dx * dx + dz * dz);
                float rel = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getYRot());
                String distText = dist < 4 ? "You're here" : dist + " m";
                int dy = cy[0];
                draw.add(() -> drawArrow(g, x + 9, textY + 5, rel, dist < 4 ? 0xFF7CFC7C : 0xFFFFD84A));
                draw.add(() -> g.drawString(font, distText, x + 18, dy, 0xFF909090, true));
                cy[0] += 10;
            } else {
                draw.add(() -> g.drawString(font, "»", x + 6, textY, 0xFF7FD4FF, true));
            }
            String reward = ClientState.str(goal, "reward");
            if (!reward.isEmpty()) {
                String line = font.plainSubstrByWidth("Reward: " + reward, inner - 14);
                int ry = cy[0];
                draw.add(() -> g.drawString(font, line, x + 18, ry, 0xFFC8A860, true));
                cy[0] += 10;
            }
            // A second track that is waiting its turn (the next boss while levelling, kingdom steps during the story):
            // one grey line, so no guide hides another (fix #8).
            String also = ClientState.str(goal, "also");
            if (!also.isEmpty()) {
                String line = font.plainSubstrByWidth(also, inner - 14);
                int ay = cy[0];
                draw.add(() -> g.drawString(font, line, x + 18, ay, 0xFF9A9AA8, true));
                cy[0] += 10;
            }
        }

        // Explore: the nearest watchtower to climb or marked site to visit, with its own arrow (wild/Watchtowers)
        JsonObject explore = ClientState.explore();
        if (explore != null && explore.has("x")) {
            cy[0] += 3;
            Vec3 me = mc.player.position();
            double ex = explore.get("x").getAsDouble() - me.x, ez = explore.get("z").getAsDouble() - me.z;
            int dist = (int) Math.sqrt(ex * ex + ez * ez);
            float rel = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-ex, ez)) - mc.player.getYRot());
            List<FormattedCharSequence> lines = font.split(Component.literal(ClientState.str(explore, "text") + " · " + dist + " m"), inner - 14);
            int ey = cy[0];
            draw.add(() -> drawArrow(g, x + 9, ey + 5, rel, 0xFF9FE6F0));
            for (int i = 0; i < lines.size() && i < 2; i++) {
                FormattedCharSequence line = lines.get(i);
                int ly = ey + i * 10;
                draw.add(() -> g.drawString(font, line, x + 18, ly, 0xFF9FE6F0, true));
            }
            cy[0] += Math.min(2, lines.size()) * 10;
        }

        // One quest only.
        List<JsonObject> active = ClientState.activeQuests();
        JsonObject q = ClientState.shownQuest();
        if (q != null) {
            cy[0] += 3;
            int sepY = cy[0] - 2;
            draw.add(() -> g.fill(x + 4, sepY, x + TRACKER_WIDTH - 4, sepY + 1, 0x40FFFFFF));
            boolean ready = ClientState.bool(q, "ready");
            if (q.has("story")) {
                // Main story label, like "Naga story 2/4"
                String story = font.plainSubstrByWidth("★ " + ClientState.str(q, "story") + " " + ClientState.integer(q, "part") + "/" + ClientState.integer(q, "parts"), inner);
                int sy = cy[0];
                draw.add(() -> g.drawString(font, story, x + 4, sy, 0xFFD88CFF, true));
                cy[0] += 10;
            }
            // Lines wrap (two at most) instead of being cut mid-word (play test 2026-12-18: "Done! Hand it in: quest log (").
            wrapped(font, ClientState.str(q, "name"), inner, draw, g, x + 4, cy, ready ? 0xFF7CFC7C : 0xFFFFE080);
            if (ready) {
                wrapped(font, "Done! Press " + KingdomClient.questKeyName() + " to hand in", inner - 6, draw, g, x + 8, cy, 0xFF7CFC7C);
            } else {
                for (JsonElement oe : q.getAsJsonArray("objectives")) {
                    JsonObject o = oe.getAsJsonObject();
                    int have = ClientState.integer(o, "have");
                    int count = ClientState.integer(o, "count");
                    boolean done = have >= count;
                    wrapped(font, (done ? "✔ " : "• ") + ClientState.str(o, "text") + (count > 1 ? " " + have + "/" + count : ""),
                            inner - 6, draw, g, x + 8, cy, done ? 0xFF7CFC7C : 0xFFE0E0E0);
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
            draw.add(() -> g.drawString(font, more, x + TRACKER_WIDTH - 4 - font.width(more), my, 0xFF707070, false));
            cy[0] += 10;
        }

        int bottom = cy[0] + 1;
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        HudStyle.plate(g, x, y, TRACKER_WIDTH, bottom - y); // same plate as the party frames and chips
        draw.forEach(Runnable::run);
        g.pose().popPose();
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

    /** A small arrow pointing {@code degrees} clockwise from straight up (up = the way the player faces). */
    static void drawArrow(GuiGraphics g, int cx, int cy, float degrees, int color) {
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(degrees));
        g.fill(-1, -1, 1, 5, color);
        for (int i = 0; i < 4; i++) g.fill(-i - 1, -5 + i, i + 1, -4 + i, color);
        pose.popPose();
    }
}
