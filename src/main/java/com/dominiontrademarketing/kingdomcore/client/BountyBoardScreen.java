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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client only: the Bounty Master's board. Bounties are parchment notices pinned to a wooden board, two
 * per row. Each notice shows the job, what to do (with progress), the reward and ONE action at the
 * bottom: Accept, Turn in, or why it can't be taken right now. Ready-to-hand-in notices come first.
 */
public class BountyBoardScreen extends Screen implements LayoutCheck {
    private static final int CARD_H = 104;
    private static final int GAP = 6;
    private static final int HEADER = 30;
    private static final int PAPER = 0xFFE9DCB8;
    private static final int PAPER_DARK = 0xFFC9B68A;
    private static final int INK = 0xFF3A2A1A;
    private static final int INK_SOFT = 0xFF6E5A40;
    private static final ItemStack COIN = new ItemStack(Items.GOLD_NUGGET);

    private final JsonObject data;
    private final List<JsonObject> cards = new ArrayList<>();
    private int left, top, panelW, panelH, cols, cardW;
    private int scroll;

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
        panelH = Math.min(260, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        cols = panelW >= 300 ? 2 : 1;
        cardW = (panelW - 16 - (cols - 1) * GAP) / cols;
        scroll = Math.min(scroll, maxScroll());
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    private int rows() {
        return (cards.size() + cols - 1) / cols;
    }

    private int viewH() {
        return panelH - HEADER - 8;
    }

    private int maxScroll() {
        return Math.max(0, rows() * (CARD_H + GAP) - GAP - viewH());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        // Wooden board.
        g.fill(left - 3, top - 3, left + panelW + 3, top + panelH + 3, 0xFF2A1A0E);
        g.fill(left - 2, top - 2, left + panelW + 2, top + panelH + 2, 0xFF7A5230);
        g.fill(left, top, left + panelW, top + panelH, 0xFF5A3A20);
        for (int y = top + 6; y < top + panelH; y += 12) g.fill(left, y, left + panelW, y + 1, 0x30000000);

        // Header: title, how many bounties are held, help.
        g.renderItem(new ItemStack(Items.WRITABLE_BOOK), left + 6, top + 6);
        g.drawString(font, "Bounty Board", left + 26, top + 6, 0xFFFFD84A, true);
        long held = data.has("held") ? data.get("held").getAsLong() : 0;
        long max = data.has("max") ? data.get("max").getAsLong() : 3;
        String heldText = "Bounties held: " + held + " / " + max;
        g.drawString(font, heldText, left + panelW - 8 - font.width(heldText), top + 6, held >= max ? 0xFFFF8060 : 0xFFE0E0E0, true);
        g.drawString(font, "Pick a job, do it, come back here for your coins.", left + 26, top + 17, 0xFFC8B090, false);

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
            int cy = viewTop + (i / cols) * (CARD_H + GAP) - scroll;
            if (cy + CARD_H < viewTop || cy > viewBottom) continue;
            drawCard(g, font, cards.get(i), i, cx, cy, mouseX, mouseY, viewTop, viewBottom);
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

    private void drawCard(GuiGraphics g, Font font, JsonObject c, int index, int x, int y, int mouseX, int mouseY, int viewTop, int viewBottom) {
        String state = ClientState.str(c, "state");
        boolean dim = state.equals("resting") || state.equals("locked");
        // Paper with a shadow and a pin.
        g.fill(x + 2, y + 2, x + cardW + 2, y + CARD_H + 2, 0x60000000);
        g.fill(x, y, x + cardW, y + CARD_H, dim ? PAPER_DARK : PAPER);
        g.fill(x, y, x + cardW, y + 1, 0xFFFFF4D8);
        int stripe = switch (state) {
            case "ready" -> 0xFF3C9A3C;
            case "active" -> 0xFF3C78C8;
            case "open", "full" -> 0xFFB08A2A;
            default -> 0xFF8A7A60;
        };
        g.fill(x, y, x + 3, y + CARD_H, stripe);
        g.fill(x + cardW / 2 - 2, y - 2, x + cardW / 2 + 2, y + 2, 0xFFB02020);

        int tx = x + 8;
        int inner = cardW - 14;
        int ty = y + 6;
        g.drawString(font, Panels.fit(font, ClientState.str(c, "name"), inner), tx, ty, 0xFF7A1E10, false);
        ty += 11;
        String desc = ClientState.str(c, "description");
        if (!desc.isEmpty()) {
            List<FormattedCharSequence> lines = font.split(Component.literal(desc), inner);
            for (int i = 0; i < lines.size() && i < 2; i++) {
                g.drawString(font, lines.get(i), tx, ty, INK_SOFT, false);
                ty += 9;
            }
        }
        ty += 2;
        if (c.has("objectives")) {
            boolean showProgress = state.equals("active") || state.equals("ready");
            for (JsonElement oe : c.getAsJsonArray("objectives")) {
                JsonObject o = oe.getAsJsonObject();
                int have = ClientState.integer(o, "have");
                int count = ClientState.integer(o, "count");
                boolean done = showProgress && have >= count;
                String line = (done ? "✔ " : "• ") + ClientState.str(o, "text") + (showProgress ? "  " + have + "/" + count : count > 1 ? "  x" + count : "");
                g.drawString(font, Panels.fit(font, line, inner), tx, ty, done ? 0xFF2E7A2E : INK, false);
                ty += 10;
                if (ty > y + CARD_H - 34) break;
            }
        }

        // Reward line.
        int rewardY = y + CARD_H - 30;
        g.pose().pushPose();
        g.pose().translate(tx - 1, rewardY - 2, 0);
        g.pose().scale(0.625f, 0.625f, 1);
        g.renderItem(COIN, 0, 0);
        g.pose().popPose();
        String reward = ClientState.integer(c, "coins") + " coins" + (c.has("companion") ? " + " + ClientState.str(c, "companion") : "");
        g.drawString(font, Panels.fit(font, reward, inner - 12), tx + 11, rewardY, 0xFF8A6A00, false);

        // One action.
        int bx = x + 8;
        int by = y + CARD_H - 18;
        int bw = cardW - 16;
        int bh = 13;
        String label;
        int color;
        boolean clickable;
        switch (state) {
            case "ready" -> { label = "Turn in for reward"; color = 0xFF2E8A2E; clickable = true; }
            case "open" -> { label = "Accept"; color = 0xFFB0761E; clickable = true; }
            case "active" -> { label = "In progress  ·  J: quest log"; color = 0xFF5A6A80; clickable = false; }
            case "full" -> { label = "Bounty limit reached (" + data.get("max").getAsInt() + ")"; color = 0xFF8A5A5A; clickable = false; }
            case "resting" -> { label = "Back in " + ClientState.integer(c, "minutes") + " min"; color = 0xFF7A7060; clickable = false; }
            default -> { label = "Locked: " + ClientState.str(c, "locked"); color = 0xFF7A7060; clickable = false; }
        }
        boolean hover = clickable && mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh
                && mouseY >= viewTop && mouseY < viewBottom;
        g.fill(bx, by, bx + bw, by + bh, hover ? lighten(color) : color);
        g.fill(bx, by + bh - 1, bx + bw, by + bh, 0x60000000);
        String fitted = Panels.fit(font, label, bw - 6);
        g.drawString(font, fitted, bx + (bw - font.width(fitted)) / 2, by + 3, clickable ? 0xFFFFFFFF : 0xFFE8E0D0, clickable);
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
