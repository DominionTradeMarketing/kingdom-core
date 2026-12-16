package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: an NPC talking to the player, or the welcome guide.
 *
 * <p>Laid out like an RPG conversation menu: the NPC's name and role, ONE short line in quotes, a row of
 * status pills (party, curse, bosses beaten...), then a list of choices. Each choice is a row with an
 * icon, a label and one short detail; choices that can't be used yet are greyed out and say why.
 * Number keys 1-9 pick a choice, Esc closes. Long lists scroll.
 */
public class DialogScreen extends Screen implements LayoutCheck {
    private static final int ROW_H = 24;
    private static final int ROW_GAP = 3;
    private static final int SECTION_H = 14;
    private static final int HEADER = 32;
    private static final int FOOTER = 18;
    private static final int LINE = 10;

    private final JsonObject data;
    private final ItemStack icon;
    private final List<FormattedCharSequence> greeting = new ArrayList<>();
    private final List<FormattedCharSequence> notes = new ArrayList<>();
    /** Chips laid out: {x, y, w, color, index}. */
    private final List<int[]> chipBoxes = new ArrayList<>();
    private final List<String> chipTexts = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<RowWidget> widgets = new ArrayList<>();
    private int left, top, panelW, panelH, contentH, introH;
    private int scroll;
    private boolean dragging;

    private record Row(String section, String label, String detail, ItemStack icon, String command, boolean locked, int offset, int number) {
        int height() {
            return section != null ? SECTION_H : ROW_H;
        }
    }

    public DialogScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.icon = ClientState.icon(ClientState.str(data, "icon"));
    }

    @Override
    protected void init() {
        panelW = Math.min(300, width - 20);
        int inner = panelW - 24;
        greeting.clear();
        notes.clear();
        chipBoxes.clear();
        chipTexts.clear();
        rows.clear();
        widgets.clear();

        String greet = ClientState.str(data, "greeting");
        if (!greet.isEmpty()) greeting.addAll(font.split(Component.literal("\u201C" + greet + "\u201D"), inner));
        for (JsonElement e : data.getAsJsonArray("lines")) {
            String line = e.getAsString();
            if (line.isEmpty()) {
                if (!notes.isEmpty()) notes.add(FormattedCharSequence.EMPTY);
            } else {
                notes.addAll(font.split(Component.literal(line), inner));
            }
        }
        while (!notes.isEmpty() && notes.get(notes.size() - 1) == FormattedCharSequence.EMPTY) notes.remove(notes.size() - 1);

        // Intro: greeting, chips, notes.
        int y = 0;
        if (!greeting.isEmpty()) y += greeting.size() * LINE + 4;
        if (data.has("chips")) {
            int cx = 0;
            int cy = y;
            for (JsonElement e : data.getAsJsonArray("chips")) {
                JsonObject c = e.getAsJsonObject();
                String text = ClientState.str(c, "text");
                int w = font.width(text) + 10;
                if (cx > 0 && cx + w > inner) {
                    cx = 0;
                    cy += 14;
                }
                chipTexts.add(text);
                chipBoxes.add(new int[] {cx, cy, w, tone(ClientState.str(c, "tone")), chipTexts.size() - 1});
                cx += w + 4;
            }
            y = cy + 18;
        }
        if (!notes.isEmpty()) y += notes.size() * LINE + 4;
        introH = y;

        int offset = y + 2;
        int number = 1;
        for (JsonElement e : data.getAsJsonArray("buttons")) {
            JsonObject b = e.getAsJsonObject();
            if (b.has("section")) {
                rows.add(new Row(ClientState.str(b, "section"), "", "", ItemStack.EMPTY, "", true, offset, 0));
                offset += SECTION_H;
                continue;
            }
            boolean locked = ClientState.bool(b, "locked");
            String iconId = ClientState.str(b, "icon");
            rows.add(new Row(null, ClientState.str(b, "label"), ClientState.str(b, "hint"),
                    iconId.isEmpty() ? ItemStack.EMPTY : ClientState.icon(iconId),
                    ClientState.str(b, "command"), locked, offset, locked ? 0 : number));
            if (!locked) number++;
            offset += ROW_H + ROW_GAP;
        }
        contentH = offset;
        panelH = Math.min(HEADER + contentH + FOOTER + 4, height - 12);
        left = (width - panelW) / 2;
        top = Math.max(6, (height - panelH) / 2);
        for (Row r : rows) {
            if (r.section() != null) continue;
            RowWidget w = addRenderableWidget(new RowWidget(r));
            w.active = !r.locked();
            widgets.add(w);
        }
        setScroll(scroll);
    }

    private void setScroll(int value) {
        scroll = Mth.clamp(value, 0, maxScroll());
        int vTop = viewTop();
        int vBottom = vTop + viewH();
        int rw = panelW - 16 - (maxScroll() > 0 ? 6 : 0);
        for (RowWidget w : widgets) {
            int y = vTop + w.row.offset() - scroll;
            w.setX(left + 8);
            w.setY(y);
            w.setWidth(rw);
            // only whole rows can be seen and clicked, so nothing is clicked through the panel edge
            w.visible = y >= vTop && y + ROW_H <= vBottom;
        }
    }

    /** One choice: drawn as an icon row, clicked like a button (so the play test bot can press it by label). */
    private final class RowWidget extends AbstractWidget {
        final Row row;

        RowWidget(Row row) {
            super(0, 0, 100, ROW_H, Component.literal(row.label()));
            this.row = row;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            run(row);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            drawRow(g, row, getX(), getY(), getWidth(), isHoveredOrFocused() && active);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            out.add(NarratedElementType.TITLE, getMessage());
        }

        @Override
        public void playDownSound(net.minecraft.client.sounds.SoundManager sounds) {
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
        }
    }

    private static int tone(String tone) {
        return switch (tone) {
            case "good" -> 0xFF2F7A3A;
            case "bad" -> 0xFF8A2A2A;
            case "warn" -> 0xFF8A6A1A;
            default -> 0xFF2E4A6E;
        };
    }

    private int viewTop() {
        return top + HEADER;
    }

    private int viewH() {
        return panelH - HEADER - FOOTER;
    }

    private int maxScroll() {
        return Math.max(0, contentH - viewH());
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        // Header: portrait icon, name, role.
        Panels.slot(g, left + 8, top + 7, 18, 0xFF8A6A2A, 0xFF101018);
        g.renderItem(icon, left + 9, top + 8);
        g.drawString(font, title, left + 32, top + 7, 0xFFFFD84A, true);
        String sub = ClientState.str(data, "subtitle");
        if (!sub.isEmpty()) g.drawString(font, Panels.fit(font, sub, panelW - 44), left + 32, top + 18, 0xFF9A9AA8, false);
        g.fill(left + 8, top + HEADER - 3, left + panelW - 8, top + HEADER - 2, 0x60E0B040);

        int vTop = viewTop();
        int vBottom = vTop + viewH();
        int x0 = left + 12;
        g.enableScissor(left, vTop, left + panelW, vBottom);
        int y = vTop + 2 - scroll;
        for (FormattedCharSequence line : greeting) {
            g.drawString(font, line, x0, y, 0xFFE8DCC0, false);
            y += LINE;
        }
        for (int[] c : chipBoxes) {
            int cx = x0 + c[0];
            int cy = vTop + 2 - scroll + c[1];
            g.fill(cx, cy, cx + c[2], cy + 12, c[3]);
            g.fill(cx, cy, cx + c[2], cy + 1, 0x40FFFFFF);
            g.drawString(font, chipTexts.get(c[4]), cx + 5, cy + 2, 0xFFFFFFFF, false);
        }
        int ny = vTop + 2 - scroll + introH - notes.size() * LINE - 4;
        for (FormattedCharSequence line : notes) {
            g.drawString(font, line, x0, ny, 0xFFA8A8B0, false);
            ny += LINE;
        }

        for (Row r : rows) {
            if (r.section() == null) continue;
            int ry = vTop + r.offset() - scroll;
            if (ry + r.height() < vTop || ry > vBottom) continue;
            String head = r.section().toUpperCase(java.util.Locale.ROOT);
            g.drawString(font, head, x0, ry + 4, 0xFFC8A050, false);
            g.fill(x0 + font.width(head) + 6, ry + 8, left + panelW - 12, ry + 9, 0x40C8A050);
        }
        g.disableScissor();

        if (maxScroll() > 0) {
            int bx = left + panelW - 8;
            g.fill(bx, vTop, bx + 4, vBottom, 0x60000000);
            int th = thumbH();
            int ty = vTop + (int) ((long) (viewH() - th) * scroll / maxScroll());
            g.fill(bx, ty, bx + 4, ty + th, 0xFFE0B040);
        }

        // Footer: how to leave.
        String close = ClientState.str(data, "close");
        String foot = "Esc: " + (close.isEmpty() ? "close" : close) + (rows.stream().anyMatch(r -> r.number() > 0) ? "   ·   1-9: choose" : "");
        g.drawString(font, foot, left + (panelW - font.width(foot)) / 2, top + panelH - 13, 0xFF707078, false);
    }

    private void drawRow(GuiGraphics g, Row r, int rx, int ry, int rw, boolean hover) {
        Font font = this.font;
        int bg = r.locked() ? 0xFF1A1A1F : hover ? 0xFF3A3020 : 0xFF26242C;
        int border = r.locked() ? 0xFF2A2A30 : hover ? 0xFFE0B040 : 0xFF4A4250;
        g.fill(rx - 1, ry - 1, rx + rw + 1, ry + ROW_H + 1, border);
        g.fill(rx, ry, rx + rw, ry + ROW_H, bg);
        int tx = rx + 6;
        if (!r.icon().isEmpty()) {
            g.renderItem(r.icon(), rx + 4, ry + 4);
            if (r.locked()) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                g.fill(rx + 4, ry + 4, rx + 20, ry + 20, 0xA01A1A1F);
                g.pose().popPose();
            }
            tx = rx + 24;
        }
        int right = rx + rw - 6;
        String tag = r.locked() ? "LOCKED" : r.number() > 0 && r.number() < 10 ? String.valueOf(r.number()) : "";
        if (!tag.isEmpty()) {
            int tw = font.width(tag) + 6;
            g.fill(right - tw, ry + 6, right, ry + 18, r.locked() ? 0xFF6A2A2A : 0xFF4A4250);
            g.drawString(font, tag, right - tw + 3, ry + 8, r.locked() ? 0xFFFFB0B0 : 0xFFD0D0D8, false);
            right -= tw + 4;
        }
        int textW = right - tx;
        boolean hasDetail = !r.detail().isEmpty();
        g.drawString(font, Panels.fit(font, r.label(), textW), tx, ry + (hasDetail ? 3 : 8),
                r.locked() ? 0xFF808088 : hover ? 0xFFFFE080 : 0xFFFFFFFF, false);
        if (hasDetail) {
            g.pose().pushPose();
            g.pose().translate(tx, ry + 14, 0);
            g.pose().scale(0.85f, 0.85f, 1);
            g.drawString(font, Panels.fit(font, r.detail(), (int) (textW / 0.85f)), 0, 0, r.locked() ? 0xFFC07070 : 0xFF9A9AA8, false);
            g.pose().popPose();
        }
    }

    private int thumbH() {
        return Math.max(12, viewH() * viewH() / Math.max(1, contentH));
    }

    private void run(Row r) {
        Minecraft mc = Minecraft.getInstance();
        onClose();
        if (r.command().isEmpty() || mc.player == null) return;
        // A command ending in a space needs typing (like a clan name): open chat with it filled in.
        if (r.command().endsWith(" ")) mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen("/" + r.command()));
        else mc.player.connection.sendCommand(r.command());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int vTop = viewTop();
        int vBottom = vTop + viewH();
        if (maxScroll() > 0 && button == 0 && mouseX >= left + panelW - 10 && mouseX <= left + panelW - 2 && mouseY >= vTop && mouseY <= vBottom) {
            dragging = true;
            dragTo(mouseY);
            return true;
        }
        // The footer closes too.
        if (button == 0 && mouseY >= top + panelH - FOOTER && mouseY < top + panelH && mouseX >= left && mouseX < left + panelW) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode >= org.lwjgl.glfw.GLFW.GLFW_KEY_1 && keyCode <= org.lwjgl.glfw.GLFW.GLFW_KEY_9) {
            int n = keyCode - org.lwjgl.glfw.GLFW.GLFW_KEY_1 + 1;
            for (Row r : rows) {
                if (r.number() == n) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
                    run(r);
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        setScroll(scroll - (int) Math.round(scrollY * (ROW_H + ROW_GAP)));
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragTo(double mouseY) {
        double f = (mouseY - viewTop() - thumbH() / 2.0) / Math.max(1, viewH() - thumbH());
        setScroll((int) Math.round(f * maxScroll()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
