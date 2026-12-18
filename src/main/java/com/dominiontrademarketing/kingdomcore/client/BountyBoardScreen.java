package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Client only: the Bounty Master's board. Bounties are parchment notices pinned to a wooden board, two
 * per row. Each notice shows the job, what to do (with progress), the reward and ONE action at the
 * bottom: Accept, Turn in, or why it can't be taken right now. Ready-to-hand-in notices come first.
 */
public class BountyBoardScreen extends Screen implements LayoutCheck {
    /** Shortest a notice can be; a row grows to fit its longest notice so no text is ever cut. */
    private static final int MIN_CARD_H = 112;
    /** Card art is 128x80. Rows 0-22 hold the wax seal and the ribbon tops, rows 64-80 the ragged bottom edge. */
    private static final int ART_W = 128, ART_H = 80, ART_TOP = 22, ART_BOTTOM = 64;
    /** Room under the text for the reward line and the action button. */
    private static final int FOOTER = 38;
    private static final int GAP = 6;
    private static final int HEADER = 20;
    private static final int INK = 0xFF3A2A1A;
    private static final String[] HELP = {
        "Side jobs for coins and XP. The main story is at the Tavern.",
        "Side jobs. The main story is at the Tavern.",
        "Side jobs for coins and XP.",
        "Side jobs"};
    private static final int INK_SOFT = 0xFF54432C;

    private final JsonObject data;
    private final List<JsonObject> cards = new ArrayList<>();
    private int left, top, panelW, panelH, cols, cardW;
    private int scroll;
    /** Top of each row inside the scrolled area, plus one entry for the end. */
    private int[] rowTop = new int[] {0};

    /** Action areas drawn this frame: {x, y, w, h, card index}. */
    private final List<int[]> actions = new ArrayList<>();

    public BountyBoardScreen(JsonObject data) {
        super(Component.literal("Bounty Board"));
        this.data = data;
        if (data.has("bounties")) for (JsonElement e : data.getAsJsonArray("bounties")) cards.add(e.getAsJsonObject());
    }

    @Override
    protected void init() {
        panelW = Math.min(400, width - 16);
        // The painted board (header plaque on top, frame around) needs room above and below the cards.
        panelH = Math.min(240, Math.round((height - 12) * 0.68f));
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        cols = panelW >= 300 ? 2 : 1;
        cardW = (panelW - 16 - (cols - 1) * GAP) / cols;
        int rows = rows();
        rowTop = new int[rows + 1];
        for (int r = 0; r < rows; r++) {
            int h = MIN_CARD_H;
            for (int i = r * cols; i < Math.min(cards.size(), (r + 1) * cols); i++) h = Math.max(h, cardHeight(cards.get(i)));
            rowTop[r + 1] = rowTop[r] + h + GAP;
        }
        scroll = Math.min(scroll, maxScroll());
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    /** For the CI layout check: any notice text that would be cut, or a notice too tall to see whole. */
    @Override
    public List<String> textProblems() {
        List<String> out = new ArrayList<>();
        for (JsonObject c : cards) {
            String name = "'" + ClientState.str(c, "name") + "'";
            if (titleLines(c).size() > 2) out.add("bounty " + name + " title takes " + titleLines(c).size() + " lines");
            if (cardHeight(c) > viewH()) out.add("bounty " + name + " is " + cardHeight(c) + " tall, board shows " + viewH());
            if (font.width(rewardText(c)) > textWidth() - 12) out.add("bounty " + name + " reward text is cut");
            if (font.width(actionLabel(c)) > textWidth() - 6) out.add("bounty " + name + " button '" + actionLabel(c) + "' is cut");
        }
        return out;
    }

    private int rows() {
        return (cards.size() + cols - 1) / cols;
    }

    private int viewH() {
        return panelH - HEADER - 8;
    }

    private int maxScroll() {
        return Math.max(0, rowTop[rowTop.length - 1] - GAP - viewH());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        // Painted wooden board: the plaque sits above the panel, the frame around it.
        int bh = Math.round(panelH / 0.68f);
        int bw = panelW + 40;
        int bx = left - 20;
        int by = top - Math.round(bh * 0.245f);
        HudArt.draw(g, "board", bx, by, bw, bh, 320, 256);

        // Header: title on the plaque, then how many bounties are held and a short help line.
        String title = "Bounty Board";
        int plaqueY = by + Math.round(bh * 0.13f) - 4;
        g.drawString(font, title, left + (panelW - font.width(title)) / 2, plaqueY, 0xFFFFE6A0, true);
        long held = data.has("held") ? data.get("held").getAsLong() : 0;
        long max = data.has("max") ? data.get("max").getAsLong() : 3;
        String heldText = "Bounties held: " + held + " / " + max;
        int heldX = left + panelW - 8 - font.width(heldText);
        g.drawString(font, heldText, heldX, top + 6, held >= max ? 0xFFFFB8A0 : 0xFFE0E0E0, true);
        // the help line never runs into the count: the longest wording that fits is the one shown
        for (String help : HELP) {
            if (left + 8 + font.width(help) + 10 > heldX) continue;
            g.drawString(font, help, left + 8, top + 6, 0xFFE0C898, true);
            break;
        }

        actions.clear();
        int viewTop = top + HEADER;
        int viewBottom = viewTop + viewH();
        if (cards.isEmpty()) {
            String none = "No bounties posted right now. Check back later.";
            g.drawString(font, none, left + (panelW - font.width(none)) / 2, viewTop + 30, 0xFFE0D0B0, true);
        }
        g.enableScissor(left, viewTop, left + panelW, viewBottom);
        for (int i = 0; i < cards.size(); i++) {
            int cx = left + 8 + (i % cols) * (cardW + GAP);
            int row = i / cols;
            int cy = viewTop + rowTop[row] - scroll;
            int ch = rowTop[row + 1] - rowTop[row] - GAP;
            if (cy + ch < viewTop || cy > viewBottom) continue;
            drawCard(g, font, cards.get(i), i, cx, cy, ch, mouseX, mouseY, viewTop, viewBottom);
        }
        g.disableScissor();

        if (maxScroll() > 0) {
            int trackH = viewH();
            int thumbH = Math.max(12, trackH * trackH / (trackH + maxScroll()));
            int thumbY = viewTop + (trackH - thumbH) * scroll / maxScroll();
            g.fill(left + panelW - 4, viewTop, left + panelW - 2, viewTop + trackH, 0x40000000);
            g.fill(left + panelW - 4, thumbY, left + panelW - 2, thumbY + thumbH, 0xFFC8A060);
        }
    }

    /** Left and right text margins: clear of the ragged paper edge and the green/gold ribbons on active cards. */
    private int textLeft() {
        return Math.round(cardW * 14f / ART_W) + 2;
    }

    private int textWidth() {
        return cardW - textLeft() - (Math.round(cardW * 14f / ART_W) + 4);
    }

    /** Where text may start: under the wax seal and the ribbon tops. */
    private int textTop() {
        return Math.round(cardW * (float) ART_TOP / ART_W) + 2;
    }

    private List<FormattedCharSequence> titleLines(JsonObject c) {
        return font.split(Component.literal(ClientState.str(c, "name")), textWidth());
    }

    private List<FormattedCharSequence> descLines(JsonObject c) {
        String desc = ClientState.str(c, "description");
        return desc.isEmpty() ? List.of() : font.split(Component.literal(desc), textWidth());
    }

    private static String objectiveLine(JsonObject c, JsonObject o) {
        String state = ClientState.str(c, "state");
        boolean showProgress = state.equals("active") || state.equals("ready");
        int have = ClientState.integer(o, "have");
        int count = ClientState.integer(o, "count");
        boolean done = showProgress && have >= count;
        return (done ? "✔ " : "• ") + ClientState.str(o, "text") + (showProgress ? "  " + have + "/" + count : count > 1 ? "  x" + count : "");
    }

    private List<FormattedCharSequence> objectiveLines(JsonObject c, JsonObject o) {
        return font.split(Component.literal(objectiveLine(c, o)), textWidth());
    }

    /** Height of the text block: title, description and objectives, all wrapped, nothing cut. */
    private int textHeight(JsonObject c) {
        int h = titleLines(c).size() * 10 + 1 + descLines(c).size() * 9 + 3;
        if (c.has("objectives")) for (JsonElement oe : c.getAsJsonArray("objectives")) h += objectiveLines(c, oe.getAsJsonObject()).size() * 10;
        return h;
    }

    private int cardHeight(JsonObject c) {
        return textTop() + textHeight(c) + FOOTER;
    }

    private String rewardText(JsonObject c) {
        String base = ClientState.integer(c, "coins") + " coins" + (c.has("companion") ? " + " + ClientState.str(c, "companion") : "");
        int level = ClientState.integer(c, "level");
        if (level <= 1) return base;
        // the level it's meant for, when it fits beside the reward
        String withLevel = base + " \u00b7 Lv " + level + "+";
        return font.width(withLevel) <= textWidth() - 12 ? withLevel : base;
    }

    private String actionLabel(JsonObject c) {
        return switch (ClientState.str(c, "state")) {
            case "ready" -> "Turn in for reward";
            case "open" -> "Accept";
            case "active" -> "In progress · press J";
            case "full" -> "Bounty limit reached (" + data.get("max").getAsInt() + ")";
            case "resting" -> "Back in " + ClientState.integer(c, "minutes") + " min";
            default -> lockedLabel(ClientState.str(c, "locked"));
        };
    }

    /** "Locked: beat the Naga first" doesn't fit a card button: "After the Naga", or just "Locked" if even that's too wide. */
    private String lockedLabel(String reason) {
        String label = "Locked: " + reason;
        if (reason.startsWith("beat the ") && reason.endsWith(" first")) {
            label = "After the " + reason.substring("beat the ".length(), reason.length() - " first".length());
        }
        return font.width(label) > textWidth() - 6 ? "Locked" : label;
    }

    /**
     * Draws the card art in three bands so the wax seal and ribbon tops keep their shape however tall the notice is:
     * the top band and the ragged bottom band at the card's own scale, the plain paper between them stretched.
     */
    private void drawArt(GuiGraphics g, String name, int x, int y, int h) {
        int topH = Math.round(cardW * (float) ART_TOP / ART_W);
        int botH = Math.round(cardW * (float) (ART_H - ART_BOTTOM) / ART_W);
        int midH = Math.max(1, h - topH - botH);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(HudArt.tex(name), x, y, cardW, topH, 0f, 0f, ART_W, ART_TOP, ART_W, ART_H);
        g.blit(HudArt.tex(name), x, y + topH, cardW, midH, 0f, ART_TOP, ART_W, ART_BOTTOM - ART_TOP, ART_W, ART_H);
        g.blit(HudArt.tex(name), x, y + topH + midH, cardW, botH, 0f, ART_BOTTOM, ART_W, ART_H - ART_BOTTOM, ART_W, ART_H);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    private void drawCard(GuiGraphics g, Font font, JsonObject c, int index, int x, int y, int cardH, int mouseX, int mouseY, int viewTop, int viewBottom) {
        String state = ClientState.str(c, "state");
        boolean dim = state.equals("resting") || state.equals("locked");
        // Painted parchment with a wax seal: green ribbons while active, gold when ready to hand in.
        if (dim) HudArt.tint(0.78f, 0.74f, 0.68f, 1f);
        drawArt(g, state.equals("ready") ? "card_ready" : state.equals("active") ? "card_active" : "card", x, y, cardH);
        HudArt.tint(1f, 1f, 1f, 1f);
        // Text sits inside the paper: below the wax seal, clear of the ragged edges and ribbons, wrapped (never cut).
        int tx = x + textLeft();
        int ty = y + textTop();
        for (FormattedCharSequence line : titleLines(c)) {
            g.drawString(font, line, tx, ty, 0xFF7A1E10, false);
            ty += 10;
        }
        ty += 1;
        for (FormattedCharSequence line : descLines(c)) {
            g.drawString(font, line, tx, ty, INK_SOFT, false);
            ty += 9;
        }
        ty += 3;
        if (c.has("objectives")) {
            boolean showProgress = state.equals("active") || state.equals("ready");
            for (JsonElement oe : c.getAsJsonArray("objectives")) {
                JsonObject o = oe.getAsJsonObject();
                boolean done = showProgress && ClientState.integer(o, "have") >= ClientState.integer(o, "count");
                for (FormattedCharSequence line : objectiveLines(c, o)) {
                    g.drawString(font, line, tx, ty, done ? 0xFF1B5A1B : INK, false);
                    ty += 10;
                }
            }
        }

        // Reward line.
        int rewardY = y + cardH - 36;
        HudArt.icon(g, "coin", tx - 1, rewardY - 1, 10);
        g.drawString(font, Panels.fit(font, rewardText(c), textWidth() - 12), tx + 11, rewardY, 0xFF5E4600, false);

        // One action.
        int bx = tx;
        int by = y + cardH - 24;
        int bw = textWidth();
        int bh = 13;
        String label = actionLabel(c);
        boolean clickable = state.equals("ready") || state.equals("open");
        int color = switch (state) {
            case "ready" -> 0xFF1F6A1F;
            case "open" -> 0xFF86560F;
            case "active" -> 0xFF465468;
            case "full" -> 0xFF744242;
            default -> 0xFF5C5446;
        };
        boolean hover = clickable && mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh
                && mouseY >= viewTop && mouseY < viewBottom;
        g.fill(bx, by, bx + bw, by + bh, hover ? lighten(color) : color);
        g.fill(bx, by + bh - 1, bx + bw, by + bh, 0x60000000);
        String fitted = Panels.fit(font, label, bw - 6);
        g.drawString(font, fitted, bx + (bw - font.width(fitted)) / 2, by + 3, clickable ? 0xFFFFFFFF : 0xFFF0E8D8, false);
        if (clickable) actions.add(new int[] {bx, by, bw, bh, index});
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int viewTop = top + HEADER;
        int viewBottom = viewTop + viewH();
        if (button == 0 && mouseY >= viewTop && mouseY < viewBottom) {
            for (int[] a : actions) {
                if (mouseX >= a[0] && mouseX < a[0] + a[2] && mouseY >= a[1] && mouseY < a[1] + a[3]) {
                    JsonObject c = cards.get(a[4]);
                    String id = ClientState.str(c, "id");
                    String verb = ClientState.str(c, "state").equals("ready") ? "turnin" : "accept";
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) {
                        mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                                net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN, 1f));
                        mc.player.connection.sendCommand("kingdom quest " + verb + " " + id);
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.round(scrollY * 24)));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static int lighten(int c) {
        int r = Math.min(255, ((c >> 16) & 0xFF) + 35), gg = Math.min(255, ((c >> 8) & 0xFF) + 35), b = Math.min(255, (c & 0xFF) + 35);
        return 0xFF000000 | r << 16 | gg << 8 | b;
    }
}
