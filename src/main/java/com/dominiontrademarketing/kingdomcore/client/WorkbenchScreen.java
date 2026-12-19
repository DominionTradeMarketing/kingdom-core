package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: a crafting NPC's screen (the Blacksmith), after the tabbed blacksmith and crafting windows of other RPGs
 * (Diablo 4's blacksmith tabs, WoW's crafting window): tabs across the top, the tab's choices as a list on the left,
 * and the chosen one's details with one big button on the right. Nothing hides below a scroll: every job the NPC does
 * is one tab away. The server sends the whole thing (see npc/BlacksmithMenu); buttons run /kingdom commands.
 */
public class WorkbenchScreen extends Screen implements LayoutCheck {
    private static final int HEADER = 24, STRIP = 26, TABS = 20, ROW_H = 24, PAD = 8, BUTTON_H = 18;
    /** The tab each workbench was last on, so the screen comes back to it after an upgrade re-sends it. */
    private static final Map<String, Integer> LAST_TAB = new HashMap<>();

    private final JsonObject data;
    private final List<JsonObject> tabs = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final String key;
    private int tab;
    private int sel;
    private int scroll;
    private int left, top, panelW, panelH, listW, bodyTop, bodyH, paneX, paneW;
    private int paneBottom;
    private Button primary;

    public WorkbenchScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        if (data.has("tabs")) for (JsonElement e : data.getAsJsonArray("tabs")) tabs.add(e.getAsJsonObject());
        key = ClientState.str(data, "key");
        tab = LAST_TAB.getOrDefault(key, 0);
        if (tab < 0 || tab >= tabs.size() || link(tab)) tab = firstTab();
        sel = firstChoice();
    }

    private boolean link(int i) {
        return !ClientState.str(tabs.get(i), "command").isEmpty();
    }

    private int firstTab() {
        for (int i = 0; i < tabs.size(); i++) if (!link(i)) return i;
        return 0;
    }

    private List<JsonObject> rows() {
        List<JsonObject> out = new ArrayList<>();
        if (tab < tabs.size() && tabs.get(tab).has("rows")) for (JsonElement e : tabs.get(tab).getAsJsonArray("rows")) out.add(e.getAsJsonObject());
        return out;
    }

    /** The first row with something to do, so the big button is live as soon as the tab opens. */
    private int firstChoice() {
        List<JsonObject> rows = rows();
        for (int i = 0; i < rows.size(); i++) if (!ClientState.str(rows.get(i), "command").isEmpty()) return i;
        return 0;
    }

    private int visibleRows() {
        return Math.max(1, bodyH / ROW_H);
    }

    @Override
    protected void init() {
        problems.clear();
        panelW = Math.min(520, width - 16);
        panelH = Math.min(270, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        bodyTop = top + HEADER + STRIP + TABS + 4;
        bodyH = top + panelH - HudStyle.FOOTER_H - 4 - bodyTop;
        listW = (panelW - 2 * PAD - 6) * 46 / 100;
        paneX = left + PAD + listW + 6;
        paneW = left + panelW - PAD - paneX;
        if (Nav.canBack()) addRenderableWidget(Nav.backButton(left + panelW - 8 - Nav.backWidth(), top + 5));

        // tabs: one for every job the NPC does; a tab with its own command opens that screen (shop, salvage)
        int n = Math.max(1, tabs.size());
        int tabW = (panelW - 2 * PAD - (n - 1) * 3) / n;
        for (int i = 0; i < tabs.size(); i++) {
            int index = i;
            String label = tabLabel(i);
            if (font.width(label) > tabW - 6) problems.add("tab '" + label + "' doesn't fit (" + font.width(label) + " of " + (tabW - 6) + " px)");
            addRenderableWidget(((UiButton) UiButton.builder(Component.literal(label), b -> pickTab(index))
                    .bounds(left + PAD + i * (tabW + 3), top + HEADER + STRIP, tabW, TABS - 2).build()).tab(i == tab));
        }

        List<JsonObject> rows = rows();
        sel = Math.max(0, Math.min(sel, rows.size() - 1));
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows())));
        if (sel < scroll) scroll = sel;
        if (sel >= scroll + visibleRows()) scroll = sel - visibleRows() + 1;
        for (int i = scroll; i < Math.min(rows.size(), scroll + visibleRows()); i++) {
            RowWidget w = new RowWidget(rows.get(i), i);
            w.setX(left + PAD);
            w.setY(bodyTop + (i - scroll) * ROW_H);
            w.setWidth(listW);
            addRenderableWidget(w);
        }

        // the chosen row's button, and "all" beside it when the tab has one (upgrade every ready piece)
        primary = null;
        JsonObject row = sel < rows.size() ? rows.get(sel) : null;
        String button = row == null ? "" : ClientState.str(row, "button");
        JsonArray all = tab < tabs.size() && tabs.get(tab).has("all") ? tabs.get(tab).getAsJsonArray("all") : new JsonArray();
        String allLabel = tab < tabs.size() ? ClientState.str(tabs.get(tab), "allLabel") : "";
        int by = bodyTop + bodyH - BUTTON_H - 4;
        int bw = paneW - 12;
        boolean both = !button.isEmpty() && all.size() > 1;
        int half = (bw - 4) / 2;
        if (!button.isEmpty()) {
            int w = both ? half : bw;
            if (font.width(button) > w - 6) problems.add("button '" + button + "' doesn't fit (" + font.width(button) + " of " + (w - 6) + " px)");
            UiButton b = (UiButton) UiButton.builder(Component.literal(button), x -> run(ClientState.str(row, "command"), ClientState.bool(row, "stay")))
                    .bounds(paneX + 6, by, w, BUTTON_H).build();
            primary = addRenderableWidget(b.primary());
        }
        if (all.size() > 1) {
            int w = both ? half : bw;
            if (font.width(allLabel) > w - 6) problems.add("button '" + allLabel + "' doesn't fit (" + font.width(allLabel) + " of " + (w - 6) + " px)");
            addRenderableWidget(UiButton.builder(Component.literal(allLabel), x -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player == null) return;
                for (JsonElement c : all) mc.player.connection.sendCommand(c.getAsString());
            }).bounds(both ? paneX + 6 + half + 4 : paneX + 6, by, w, BUTTON_H).build());
        }
        paneBottom = button.isEmpty() && all.size() < 2 ? bodyTop + bodyH - 4 : by - 3;
        paneProblems(row);
    }

    private String tabLabel(int i) {
        JsonObject t = tabs.get(i);
        String badge = ClientState.str(t, "badge");
        return ClientState.str(t, "name") + (badge.isEmpty() ? "" : " " + badge);
    }

    private void pickTab(int i) {
        if (i < 0 || i >= tabs.size()) return;
        if (link(i)) {
            run(ClientState.str(tabs.get(i), "command"), false);
            return;
        }
        tab = i;
        LAST_TAB.put(key, i);
        scroll = 0;
        sel = firstChoice();
        rebuildWidgets();
    }

    /** Tab names in order, without their badges (play test). */
    public List<String> tabNames() {
        List<String> out = new ArrayList<>();
        for (JsonObject t : tabs) out.add(ClientState.str(t, "name"));
        return out;
    }

    /** How many rows the open tab lists (play test). */
    public int rowCount() {
        return rows().size();
    }

    /** Opens the tab with this name, as its button does (play test). */
    public void openTab(String name) {
        int i = tabNames().indexOf(name);
        if (i >= 0 && !link(i)) pickTab(i);
    }

    private void pickRow(int i) {
        sel = i;
        rebuildWidgets();
    }

    /**
     * Runs a row's command. A command the server answers by sending this screen again (an upgrade) leaves the screen
     * open, so it refreshes in place; any other closes it first, like an NPC dialog's choice.
     */
    private void run(String command, boolean stay) {
        Minecraft mc = Minecraft.getInstance();
        if (command.isEmpty() || mc.player == null) return;
        if (!stay) {
            Nav.leaving(this);
            onClose();
        }
        if (stay) Notice.acting(this);
        mc.player.connection.sendCommand(command);
    }

    // ------------------------------------------------------------ the details pane

    /** One line of the details pane: text, colour, and (for a need) the count shown at the right edge. */
    private record PaneLine(FormattedCharSequence text, int color, String right, int rightColor, int gap) {}

    /** The pane's lines; on a small window the "From ..." hints go first, then the stats, so the needs always fit. */
    private List<PaneLine> paneLines(JsonObject row) {
        for (int detail = 2; detail > 0; detail--) {
            List<PaneLine> lines = paneLines(row, detail);
            if (bodyTop + 6 + paneHeight(lines) <= paneBottom) return lines;
        }
        return paneLines(row, 0);
    }

    private List<PaneLine> paneLines(JsonObject row, int detail) {
        List<PaneLine> out = new ArrayList<>();
        if (row == null) return out;
        int w = paneW - 12;
        String title = ClientState.str(row, "title").isEmpty() ? ClientState.str(row, "label") : ClientState.str(row, "title");
        for (FormattedCharSequence l : font.split(Component.literal(title), w)) out.add(new PaneLine(l, HudStyle.GOLD, "", 0, 0));
        boolean first = true;
        for (FormattedCharSequence l : font.split(Component.literal(ClientState.str(row, "about")), w)) {
            out.add(new PaneLine(l, HudStyle.MUTED, "", 0, first ? 2 : 0));
            first = false;
        }
        if (detail >= 1 && row.has("stats")) {
            first = true;
            for (JsonElement s : row.getAsJsonArray("stats")) {
                for (FormattedCharSequence l : font.split(Component.literal(s.getAsString()), w)) {
                    out.add(new PaneLine(l, HudStyle.TEXT, "", 0, first ? 5 : 0));
                    first = false;
                }
            }
        }
        first = true;
        for (FormattedCharSequence l : font.split(Component.literal(ClientState.str(row, "reason")), w)) {
            out.add(new PaneLine(l, HudStyle.BAD, "", 0, first ? 5 : 0));
            first = false;
        }
        if (row.has("needs") && row.getAsJsonArray("needs").size() > 0) {
            out.add(new PaneLine(Component.literal("Uses").getVisualOrderText(), HudStyle.MUTED, "", 0, 6));
            for (JsonElement e : row.getAsJsonArray("needs")) {
                JsonObject need = e.getAsJsonObject();
                boolean met = ClientState.bool(need, "met");
                String count = ClientState.integer(need, "have") + " / " + ClientState.integer(need, "need");
                String name = HudStyle.fit(font, ClientState.str(need, "name"), w - font.width(count) - 6);
                out.add(new PaneLine(Component.literal(name).getVisualOrderText(), HudStyle.TEXT, count, met ? HudStyle.GOOD : HudStyle.BAD, 1));
                String where = ClientState.str(need, "where");
                if (detail >= 2 && !met && !where.isEmpty()) {
                    for (FormattedCharSequence l : font.split(Component.literal("From " + where), w - 6)) out.add(new PaneLine(l, HudStyle.WHERE, "", 0, 0));
                }
            }
        }
        return out;
    }

    private static int paneHeight(List<PaneLine> lines) {
        int h = 0;
        for (PaneLine l : lines) h += 10 + l.gap();
        return h;
    }

    private void paneProblems(JsonObject row) {
        if (row == null) return;
        int end = bodyTop + 6 + paneHeight(paneLines(row));
        int bottom = paneBottom;
        if (end > bottom) problems.add("details of '" + ClientState.str(row, "label") + "' are " + (end - bottom) + " px too tall for the pane");
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    @Override
    public List<String> textProblems() {
        return problems;
    }

    // ------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        HudStyle.screenPanel(g, left, top, panelW, panelH);
        HudStyle.headerBar(g, left, top, panelW, HEADER - 2);
        HudStyle.footerBar(g, left, top + panelH - HudStyle.FOOTER_H, panelW);
        g.fill(paneX - 1, bodyTop - 1, paneX + paneW + 1, bodyTop + bodyH + 1, 0xFF3A3542);
        g.fill(paneX, bodyTop, paneX + paneW, bodyTop + bodyH, HudStyle.PANE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        // header: icon, name, what the NPC does, your coins
        ItemStack icon = ClientState.icon(ClientState.str(data, "icon"));
        if (!icon.isEmpty()) g.renderItem(icon, left + 7, top + 3);
        int right = left + panelW - 10 - (Nav.canBack() ? Nav.backWidth() + 4 : 0);
        String coins = data.has("coins") ? String.format(java.util.Locale.ROOT, "%,d", data.get("coins").getAsLong()) + " coins" : "";
        g.drawString(font, coins, right - font.width(coins), top + 8, HudStyle.GOLD, false);
        int room = right - font.width(coins) - 8 - (left + 28);
        g.drawString(font, HudStyle.fit(font, title.getString(), room), left + 28, top + 3, HudStyle.GOLD, false);
        g.drawString(font, HudStyle.fit(font, ClientState.str(data, "subtitle"), room), left + 28, top + 12, HudStyle.MUTED, false);

        // the progress strip: one line saying where you are, and a pip per tier
        JsonObject strip = data.has("strip") ? data.getAsJsonObject("strip") : null;
        if (strip != null) {
            int sy = top + HEADER + 1;
            g.drawString(font, HudStyle.fit(font, ClientState.str(strip, "text"), panelW - 2 * PAD), left + PAD, sy, HudStyle.MUTED, false);
            JsonArray pips = strip.has("pips") ? strip.getAsJsonArray("pips") : new JsonArray();
            int count = Math.max(1, pips.size());
            int pw = (panelW - 2 * PAD - (count - 1) * 2) / count;
            for (int i = 0; i < pips.size(); i++) {
                JsonObject p = pips.get(i).getAsJsonObject();
                String state = ClientState.str(p, "state");
                int px = left + PAD + i * (pw + 2), py = sy + 11;
                int edge = state.equals("done") ? HudStyle.GOOD : state.equals("now") ? HudStyle.GOLD : 0xFF3A3542;
                int fill = state.equals("done") ? 0xFF1F3A1F : state.equals("now") ? 0xFF3A2F14 : HudStyle.ROW;
                g.fill(px, py, px + pw, py + 11, edge);
                g.fill(px + 1, py + 1, px + pw - 1, py + 10, fill);
                String label = ClientState.str(p, "label");
                g.drawString(font, label, px + (pw - font.width(label)) / 2, py + 2,
                        state.equals("done") ? HudStyle.GOOD : state.equals("now") ? HudStyle.GOLD : HudStyle.MUTED, false);
            }
        }

        // details of the chosen row
        List<JsonObject> rows = rows();
        JsonObject row = sel < rows.size() ? rows.get(sel) : null;
        int y = bodyTop + 6;
        for (PaneLine l : paneLines(row)) {
            y += l.gap();
            g.drawString(font, l.text(), paneX + 6, y, l.color(), false);
            if (!l.right().isEmpty()) g.drawString(font, l.right(), paneX + paneW - 6 - font.width(l.right()), y, l.rightColor(), false);
            y += 10;
        }
        if (rows.size() > visibleRows()) {
            // more rows than fit: a slim scroll mark beside the list
            int trackH = visibleRows() * ROW_H;
            int thumb = Math.max(8, trackH * visibleRows() / rows.size());
            int ty = bodyTop + (trackH - thumb) * scroll / Math.max(1, rows.size() - visibleRows());
            g.fill(left + PAD + listW + 2, ty, left + PAD + listW + 4, ty + thumb, HudStyle.TRIM);
        }

        int fy = top + panelH - HudStyle.FOOTER_H + 3;
        List<String> hints = new ArrayList<>();
        if (tabs.size() > 1) {
            hints.add("1-" + tabs.size());
            hints.add("Tabs");
        }
        if (primary != null) {
            hints.add("Enter");
            hints.add(primary.getMessage().getString());
        }
        if (Nav.canBack()) {
            hints.add("Backspace");
            hints.add("Back");
        }
        hints.add("Esc");
        hints.add("Close");
        if (!Notice.draw(g, font, left + 8, fy, left + panelW - 8)) {
            HudStyle.keyHints(g, font, left + 8, fy, left + panelW - 8, hints.toArray(new String[0]));
        }
    }

    /** A choice in the list: icon, name, a short second line, and a tag on the right ("Ready", "Locked", a price). */
    private final class RowWidget extends AbstractWidget {
        final JsonObject row;
        final int index;

        RowWidget(JsonObject row, int index) {
            super(0, 0, 100, ROW_H - 2, Component.literal(ClientState.str(row, "label")));
            this.row = row;
            this.index = index;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            pickRow(index);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            boolean chosen = index == sel;
            HudStyle.row(g, getX(), getY(), getWidth(), getHeight(), chosen, isHoveredOrFocused());
            ItemStack icon = ClientState.icon(ClientState.str(row, "icon"));
            if (!icon.isEmpty()) g.renderItem(icon, getX() + 4, getY() + 3);
            String tag = ClientState.str(row, "tag");
            int tagW = tag.isEmpty() ? 0 : font.width(tag) + 6;
            if (!tag.isEmpty()) {
                String tone = ClientState.str(row, "tone");
                int color = tone.equals("good") ? HudStyle.GOOD : tone.equals("bad") ? HudStyle.BAD : tone.equals("gold") ? HudStyle.GOLD : HudStyle.MUTED;
                HudStyle.tag(g, font, tag, getX() + getWidth() - 3 - tagW, getY() + 5, color);
            }
            int tx = getX() + 24;
            int room = getWidth() - 24 - 4 - (tagW == 0 ? 0 : tagW + 4);
            String sub = ClientState.str(row, "sub");
            int color = chosen ? HudStyle.GOLD : HudStyle.TEXT;
            if (!sub.isEmpty()) {
                g.drawString(font, HudStyle.fit(font, getMessage().getString(), room), tx, getY() + 2, color, false);
                g.drawString(font, HudStyle.fit(font, sub, room), tx, getY() + 12, HudStyle.MUTED, false);
            } else {
                List<FormattedCharSequence> lines = font.split(getMessage(), room);
                if (lines.size() == 1) g.drawString(font, lines.get(0), tx, getY() + 7, color, false);
                else for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), tx, getY() + 2 + i * 10, color, false);
            }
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

    // ------------------------------------------------------------ keys and wheel

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int n = keyCode - org.lwjgl.glfw.GLFW.GLFW_KEY_1;
        if (n >= 0 && n < tabs.size() && n < 9) {
            click();
            pickTab(n);
            return true;
        }
        List<JsonObject> rows = rows();
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN && sel < rows.size() - 1) {
            pickRow(sel + 1);
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP && sel > 0) {
            pickRow(sel - 1);
            return true;
        }
        if ((keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && primary != null) {
            click();
            primary.onPress();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, rows().size() - visibleRows());
        if (max == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int next = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
        if (next != scroll) {
            scroll = next;
            sel = Math.max(scroll, Math.min(sel, scroll + visibleRows() - 1));
            rebuildWidgets();
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
