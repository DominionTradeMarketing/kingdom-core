package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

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
        int x = g.guiWidth() - TRACKER_WIDTH - 4;
        int y = 56;
        int inner = TRACKER_WIDTH - 10;
        List<Runnable> draw = new ArrayList<>();
        List<int[]> cards = new ArrayList<>();
        int[] cy = {y};

        // No coins / class / clan rows: coins sit in the chip over the hotbar, class and clan in the menu (Character,
        // Kingdom). The tracker only says what to do next, like WoW's and FFXIV's quest trackers.
        //
        // Each thing to do is its own card (person 2026-12-19: "it kinda all feels merged together. Flesh it out"),
        // like WoW's objective tracker sections, GW2's content guide and Wynncraft's quest panel: a coloured stripe and
        // icon for the kind, a small capital header ("STORY", "EXPLORE", "GRAVE"), the distance on the header's right,
        // then the step and the objectives as progress bars.
        JsonObject goal = ClientState.goal();
        JsonObject q = ClientState.shownQuest();
        List<JsonObject> active = ClientState.activeQuests();
        JsonObject questStep = q != null && q.has("step") ? q.getAsJsonObject("step") : null;
        JsonObject top = goal != null && !(goal.has("quest") && questStep != null) ? goal : null;

        // 1. The next step that isn't the tracked quest's: getting started, grave, event, boss, kingdom
        if (top != null) {
            Kind kind = Kind.of(top);
            int y0 = cy[0];
            String head = kind.label;
            String rightHead = null;
            if (top.has("path")) {
                // the step count beside the name, so the right side keeps the distance
                head = ClientState.str(top, "path").toUpperCase(java.util.Locale.ROOT) + " " + (ClientState.integer(top, "pathStep") + 1)
                        + "/" + Math.max(1, ClientState.integer(top, "pathSteps"));
            }
            cardHeader(g, font, mc, x, cy, kind, head, rightHead, top, draw);
            if (top.has("path")) {
                int stepNo = ClientState.integer(top, "pathStep");
                int steps = Math.max(1, ClientState.integer(top, "pathSteps"));
                int by = cy[0] + 3;
                draw.add(() -> progressBar(g, x + 24, by, TRACKER_WIDTH - 30, stepNo / (float) steps, kind.color));
                cy[0] += 8;
            }
            guidance(g, font, mc, top, x + 24, x + TRACKER_WIDTH - 5, cy, draw);
            endCard(cards, cy, y0, kind.color);
        }

        // 2. Explore: the nearest watchtower to climb or marked site to visit (wild/Watchtowers)
        JsonObject explore = ClientState.explore();
        if (explore != null && explore.has("x")) {
            int y0 = cy[0];
            cardHeader(g, font, mc, x, cy, Kind.EXPLORE, Kind.EXPLORE.label, null, explore, draw);
            String text = ClientState.str(explore, "text").replaceFirst("^Explore: ", "");
            wrapped(font, text, TRACKER_WIDTH - 29, draw, g, x + 24, cy, HudStyle.TEXT);
            endCard(cards, cy, y0, Kind.EXPLORE.color);
        }

        // 3. The tracked quest (or the newest): one only; the rest live in the quest log
        if (q != null) {
            boolean ready = ClientState.bool(q, "ready");
            Kind kind = q.has("story") ? Kind.STORY : ClientState.bool(q, "repeatable") ? Kind.BOUNTY : Kind.QUEST;
            // "STORY 1/3 · KNIGHT PHANTOMS": the part first, so a long chain name is what gets cut, never the count
            String head = q.has("story") ? "STORY " + ClientState.integer(q, "part") + "/" + ClientState.integer(q, "parts") + " · "
                    + ClientState.str(q, "story").toUpperCase(java.util.Locale.ROOT) : kind.label;
            String part = null;
            int y0 = cy[0];
            cardHeader(g, font, mc, x, cy, kind, head, part, questStep != null && !ready ? questStep : null, draw);
            String name = HudStyle.fit(font, ClientState.str(q, "name"), TRACKER_WIDTH - 29);
            int ny = cy[0]; // the name sits on the header's second line, right of the icon
            draw.add(() -> g.drawString(font, name, x + 24, ny, ready ? HudStyle.GOOD : HudStyle.TEXT, true));
            cy[0] = Math.max(cy[0] + 10, y0 + CARD_PAD + 19);
            if (ready) {
                String back = HudStyle.fit(font, "Done! Press " + KingdomClient.questKeyName() + " to hand in", inner - 4);
                int ly = cy[0] + 1;
                draw.add(() -> g.drawString(font, back, x + 8, ly, HudStyle.GOOD, true));
                cy[0] += 11;
            } else {
                if (questStep != null) guidance(g, font, mc, questStep, x + 8, x + TRACKER_WIDTH - 5, cy, draw);
                // objectives as bars: the text, the count on the right, a thin bar under it (WoW / GW2 progress bars)
                for (JsonElement oe : q.getAsJsonArray("objectives")) {
                    JsonObject o = oe.getAsJsonObject();
                    int have = ClientState.integer(o, "have");
                    int count = Math.max(1, ClientState.integer(o, "count"));
                    boolean done = have >= count;
                    String num = done ? "✔" : have + "/" + count;
                    String text = HudStyle.fit(font, ClientState.str(o, "text"), inner - 8 - font.width(num));
                    int ly = cy[0] + 1;
                    float f = Math.min(1f, have / (float) count);
                    draw.add(() -> {
                        g.drawString(font, text, x + 8, ly, done ? HudStyle.GOOD : HudStyle.TEXT, true);
                        g.drawString(font, num, x + TRACKER_WIDTH - 5 - font.width(num), ly, done ? HudStyle.GOOD : HudStyle.GOLD, true);
                        if (count > 1 && !done) progressBar(g, x + 8, ly + 9, TRACKER_WIDTH - 13, f, kind.color);
                    });
                    cy[0] += count > 1 && !done ? 14 : 10;
                }
            }
            endCard(cards, cy, y0, kind.color);
        }

        // 4. Daily contracts while some are left: header with the count and one pip per contract
        JsonObject daily = ClientState.contracts();
        if (daily != null && daily.has("list")) {
            int done = 0;
            int total = daily.getAsJsonArray("list").size();
            for (JsonElement e : daily.getAsJsonArray("list")) if (ClientState.bool(e.getAsJsonObject(), "done")) done++;
            if (total > 0 && done < total) {
                int y0 = cy[0];
                int dn = done;
                cardHeader(g, font, mc, x, cy, Kind.DAILY, Kind.DAILY.label, dn + "/" + total, null, draw);
                int py = cy[0] + 3;
                draw.add(() -> {
                    int pw = Math.min(16, (TRACKER_WIDTH - 30 - (total - 1) * 2) / total);
                    for (int i = 0; i < total; i++) {
                        int px = x + 24 + i * (pw + 2);
                        g.fill(px - 1, py - 1, px + pw + 1, py + 4, HudStyle.OUTLINE);
                        g.fill(px, py, px + pw, py + 3, i < dn ? Kind.DAILY.color : HudStyle.BAR);
                    }
                });
                endCard(cards, cy, y0, Kind.DAILY.color);
            }
        }

        // 5. Below the cards: the way to everything else
        String more = (active.size() > 1 ? "+" + (active.size() - 1) + " more quests · " : "") + KingdomClient.menuKeyName() + ": menu";
        int my = cy[0];
        draw.add(() -> g.drawString(font, more, x + TRACKER_WIDTH - 4 - font.width(more), my, HudStyle.MUTED, true));

        lastCards = cards;
        for (int[] c : cards) trackerCard(g, x, c[0], TRACKER_WIDTH, c[1] - c[0], c[2]);
        draw.forEach(Runnable::run);
    }

    /** The cards last drawn ({y0, y1, colour}), for the play test. */
    public static List<int[]> lastCards = List.of();

    /** Gap between two tracker cards, and the padding inside one. */
    private static final int CARD_GAP = 3, CARD_PAD = 3;

    /** What a tracker card is about: its header word, stripe colour and icon. */
    enum Kind {
        START("GETTING STARTED", HudStyle.GOLD, Items.MAP),
        KINGDOM("YOUR KINGDOM", 0xFFC890FF, Items.WHITE_BANNER),
        STORY("STORY", 0xFFE0A8FF, Items.BOOK),
        QUEST("QUEST", HudStyle.HEADER, Items.WRITABLE_BOOK),
        BOUNTY("BOUNTY", 0xFFFFB040, Items.PAPER),
        EXPLORE("EXPLORE", 0xFF9FE6F0, Items.COMPASS),
        GRAVE("GRAVE", 0xFFFF8A7A, Items.SKELETON_SKULL),
        FIGHT("BOSS FIGHT", HudStyle.BAD, Items.IRON_SWORD),
        EVENT("WORLD EVENT", 0xFFFFB040, Items.BELL),
        WAYPOINT("WAYPOINT", HudStyle.WHERE, Items.LODESTONE),
        DAILY("DAILY CONTRACTS", 0xFFFFB040, Items.CLOCK),
        NEXT("NEXT STEP", HudStyle.WHERE, Items.FILLED_MAP);

        final String label;
        final int color;
        final ItemStack icon;

        Kind(String label, int color, net.minecraft.world.item.Item icon) {
            this.label = label;
            this.color = color;
            this.icon = new ItemStack(icon);
        }

        static Kind of(JsonObject goal) {
            switch (ClientState.str(goal, "kind")) {
                case "grave": return GRAVE;
                case "fight": return FIGHT;
                case "event": return EVENT;
                case "waypoint": return WAYPOINT;
                default: break;
            }
            if (goal.has("path")) return ClientState.str(goal, "path").startsWith("Your kingdom") ? KINGDOM : START;
            if (goal.has("story")) return STORY;
            if (goal.has("quest")) return QUEST;
            return NEXT;
        }
    }

    /**
     * A card's top: the kind's icon on the left (two lines tall), the header in small gold-on-colour capitals, on the
     * right either the count ("1/3") or the target's distance and compass direction with an arrow. Leaves {@code cy}
     * under the icon's second line so the caller can put the title there or carry on below.
     */
    private static void cardHeader(GuiGraphics g, Font font, Minecraft mc, int x, int[] cy, Kind kind, String head,
            @Nullable String right, @Nullable JsonObject target, List<Runnable> draw) {
        int y = cy[0] + CARD_PAD;
        String r = right;
        float rel = 0;
        boolean arrow = false;
        if (r == null && target != null && target.has("x")) {
            Vec3 me = mc.player.position();
            double dx = target.get("x").getAsDouble() - me.x, dz = target.get("z").getAsDouble() - me.z;
            int dist = (int) Math.sqrt(dx * dx + dz * dz);
            r = dist < 4 ? "Here" : dist + " m " + compass(dx, dz);
            rel = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getYRot());
            arrow = dist >= 4;
        }
        String rt = r;
        float arrowRel = rel;
        boolean showArrow = arrow;
        int rw = rt == null ? 0 : font.width(rt) + (showArrow ? 12 : 0) + 4;
        String h = HudStyle.fit(font, head, TRACKER_WIDTH - 28 - rw);
        draw.add(() -> {
            g.renderItem(kind.icon, x + 5, y);
            g.drawString(font, h, x + 24, y, kind.color, true);
            if (rt != null) {
                int tx = x + TRACKER_WIDTH - 5 - font.width(rt);
                g.drawString(font, rt, tx, y, "Here".equals(rt) ? HudStyle.GOOD : HudStyle.MUTED, true);
                if (showArrow) drawArrow(g, tx - 7, y + 4, arrowRel, HudStyle.GOLD);
            }
        });
        cy[0] = y + 10;
    }

    private static void endCard(List<int[]> cards, int[] cy, int y0, int color) {
        cy[0] = Math.max(cy[0], y0 + CARD_PAD + 18) + CARD_PAD; // at least as tall as the icon
        cards.add(new int[] {y0, cy[0], color});
        cy[0] += CARD_GAP;
    }

    /** A thin progress bar: dark track with an outline, the fill in the card's colour with a light top line. */
    private static void progressBar(GuiGraphics g, int x, int y, int w, float f, int color) {
        g.fill(x - 1, y - 1, x + w + 1, y + 3, HudStyle.OUTLINE);
        g.fill(x, y, x + w, y + 2, HudStyle.BAR);
        int fw = Math.round(w * Mth.clamp(f, 0, 1));
        if (fw > 0) {
            g.fill(x, y, x + fw, y + 2, color);
            g.fill(x, y, x + fw, y + 1, 0x50FFFFFF);
        }
    }

    /**
     * One tracker card: a translucent dark plate (the world stays visible behind it, like WoW's and FFXIV's trackers),
     * a 2 px stripe in the card's colour on the left and a faint light top edge, so each card reads as its own block.
     */
    private static void trackerCard(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, 0xB40E0C12);
        g.fill(x, y, x + w, y + 1, 0x28FFFFFF);
        g.fill(x, y, x + 2, y + h, color);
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
     * The step inside a card, from {@code lx}: what you're heading for ("Road Bandit", "The Naga's gate") in the
     * where-to-go blue, a short muted note under it ("Head out of town"), the reward and the waiting second track.
     * Steps without a target show their text. The distance and arrow sit in the card's header (cardHeader).
     */
    private static void guidance(GuiGraphics g, Font font, Minecraft mc, JsonObject goal, int lx, int right, int[] cy, List<Runnable> draw) {
        int width = right - lx;
        String target = ClientState.str(goal, "target");
        String note = ClientState.str(goal, "note");
        boolean here = goal.has("x") && mc.player.position().distanceToSqr(goal.get("x").getAsDouble(), mc.player.getY(), goal.get("z").getAsDouble()) < 16;
        if (target.isEmpty()) {
            wrapped3(font, ClientState.str(goal, "text"), width, draw, g, lx, cy, HudStyle.WHERE);
        } else {
            String t = HudStyle.fit(font, "» " + target, width);
            int ty = cy[0];
            draw.add(() -> g.drawString(font, t, lx, ty, here ? HudStyle.GOOD : HudStyle.WHERE, true));
            cy[0] += 10;
        }
        // The short note; with no arrow and no note, where to go instead (the quest's map area).
        String sub = !note.isEmpty() ? note : goal.has("x") ? "" : ClientState.str(goal, "where");
        if (!sub.isEmpty()) {
            List<FormattedCharSequence> wl = font.split(Component.literal(sub), width - 8);
            for (int i = 0; i < wl.size() && i < 2; i++) {
                FormattedCharSequence line = wl.get(i);
                int wy = cy[0];
                draw.add(() -> g.drawString(font, line, lx + 8, wy, HudStyle.MUTED, true));
                cy[0] += 10;
            }
        }
        String reward = ClientState.str(goal, "reward");
        if (!reward.isEmpty()) {
            String line = HudStyle.fit(font, "Reward: " + reward, width);
            int ry = cy[0];
            draw.add(() -> g.drawString(font, line, lx, ry, 0xFFC8A860, true));
            cy[0] += 10;
        }
        // A second track that is waiting its turn (the next boss while levelling, kingdom steps during the story):
        // one grey line, so no guide hides another (fix #8).
        String also = ClientState.str(goal, "also");
        if (!also.isEmpty()) {
            String line = HudStyle.fit(font, also, width);
            int ay = cy[0];
            draw.add(() -> g.drawString(font, line, lx, ay, HudStyle.MUTED, true));
            cy[0] += 10;
        }
    }

    /** Like {@link #wrapped} with up to three lines (free-text steps), noted in {@link #CLIPPED} past that. */
    private static void wrapped3(Font font, String text, int width, List<Runnable> draw, GuiGraphics g, int x, int[] cy, int color) {
        List<FormattedCharSequence> lines = font.split(Component.literal(text), width);
        if (lines.size() > 3) CLIPPED.add(text);
        for (int i = 0; i < lines.size() && i < 3; i++) {
            FormattedCharSequence line = lines.get(i);
            int ly = cy[0];
            draw.add(() -> g.drawString(font, line, x, ly, color, true));
            cy[0] += 10;
        }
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
