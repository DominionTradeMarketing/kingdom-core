package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Client only: the bestiary. Tabs for gate bosses, rare bosses and world enemies. Left: every entry in the tab with
 * its status (beaten, gate open, locked, slain...). Right: the selected entry's story, where to find it, tips, drops
 * and rewards. Opened with N or at the Dungeon Scout.
 */
public class BestiaryScreen extends Screen implements LayoutCheck {
    private static final int ROW = 22;
    private static final int LIST_W = 128;

    private static final String[][] TABS = {{"boss", "Gate bosses"}, {"rare", "Rare bosses"}, {"enemy", "Enemies"}};
    /** The tab the bestiary was last left on, so reopening it lands in the same place. */
    private static String lastTab = "boss";

    private final List<JsonObject> all = new ArrayList<>();
    private final List<JsonObject> bosses = new ArrayList<>();
    private String tab = lastTab;
    private int selected;
    private int listScroll;
    private int textScroll;
    private final List<FormattedCharSequence> detail = new ArrayList<>();
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int visibleRows;
    private int visibleLines;

    public BestiaryScreen(JsonObject data) {
        super(Component.literal("Bestiary"));
        for (JsonElement e : data.getAsJsonArray("bosses")) all.add(e.getAsJsonObject());
        showTab(tab);
    }

    private static String category(JsonObject o) {
        String c = ClientState.str(o, "category");
        return c.isEmpty() ? "boss" : c;
    }

    private void showTab(String id) {
        tab = id;
        lastTab = id;
        bosses.clear();
        for (JsonObject o : all) if (category(o).equals(id)) bosses.add(o);
        selected = 0;
        listScroll = 0;
        // Start on the first gate boss that isn't beaten yet.
        if (id.equals("boss")) {
            for (int i = 0; i < bosses.size(); i++) {
                if (!ClientState.str(bosses.get(i), "status").equals("Beaten")) {
                    selected = i;
                    break;
                }
            }
        }
    }

    @Override
    protected void init() {
        panelW = Math.min(440, width - 12);
        int inset = KingdomMenu.inset(this);
        panelH = Math.min(260, height - inset - 12);
        left = (width - panelW) / 2;
        top = inset + (height - inset - panelH) / 2;
        visibleRows = Math.max(1, (panelH - 40) / ROW);
        if (selected >= listScroll + visibleRows) listScroll = selected - visibleRows + 1;
        visibleLines = Math.max(1, (panelH - 64) / 10);
        buildDetail();
        int tabX = left + panelW - 8;
        int[] widths = {72, 72, 56};
        for (int i = TABS.length - 1; i >= 0; i--) {
            String id = TABS[i][0];
            tabX -= widths[i];
            Button tabButton = UiButton.builder(Component.literal(TABS[i][1]), b -> {
                showTab(id);
                rebuildWidgets();
            }).bounds(tabX, top + 8, widths[i], 16).build();
            tabButton.active = !id.equals(tab);
            addRenderableWidget(tabButton);
            tabX -= 4;
        }
        addRenderableWidget(UiButton.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + panelW - 60, top + panelH - 22, 52, 16).build());
    }

    private void buildDetail() {
        detail.clear();
        textScroll = 0;
        if (bosses.isEmpty()) return;
        JsonObject b = bosses.get(selected);
        int w = panelW - LIST_W - 30;
        add("§" + "7" + ClientState.str(b, "status") + (b.has("tier") ? "  •  Tier " + ClientState.integer(b, "tier") : ""), w);
        add("", w);
        add(ClientState.str(b, "description"), w);
        add("", w);
        String where = ClientState.str(b, "where");
        if (!where.isEmpty()) add("§6Where: §r" + where, w);
        if (b.has("gate")) add("§6Gate: §r" + ClientState.str(b, "gate") + " §7(the Dungeon Scout can point the way)", w);
        if (b.has("requires")) add("§6Needs: §rbeat the " + ClientState.str(b, "requires") + " first", w);
        if (b.has("tips") && !b.getAsJsonArray("tips").isEmpty()) {
            add("", w);
            add("§6How to fight it", w);
            for (JsonElement t : b.getAsJsonArray("tips")) add("• " + t.getAsString(), w);
        }
        if (b.has("drops") && !b.getAsJsonArray("drops").isEmpty()) {
            add("", w);
            add("§6Drops", w);
            for (JsonElement t : b.getAsJsonArray("drops")) add("• " + t.getAsString(), w);
        }
        int coins = ClientState.integer(b, "coins");
        int bounty = ClientState.integer(b, "bounty");
        if (coins > 0 || bounty > 0) {
            add("", w);
            add("§6Rewards", w);
            if (coins > 0) add("• " + coins + " coins for each player in the fight", w);
            if (bounty > 0) add("• " + bounty + " coin royal bounty from the King (once)" + (ClientState.bool(b, "bountyClaimed") ? " §a✔ claimed" : ""), w);
        }
    }

    private void add(String text, int width) {
        if (text.isEmpty()) {
            detail.add(FormattedCharSequence.EMPTY);
        } else {
            detail.addAll(font.split(Component.literal(text), width));
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.renderItem(ClientState.icon("minecraft:writable_book"), left + 10, top + 9);
        g.drawString(font, "Bestiary", left + 32, top + 13, 0xFFFFD84A, true);
        g.fill(left + 10, top + 28, left + panelW - 10, top + 29, 0x80E0B040);
        int listX = left + 8;
        int listY = top + 34;
        g.fill(listX + LIST_W + 4, listY, listX + LIST_W + 5, top + panelH - 8, 0x60E0B040);
        if (bosses.isEmpty()) {
            g.drawString(font, "Nothing here yet.", listX + 4, listY + 4, HudStyle.MUTED, true);
            return;
        }
        for (int i = listScroll; i < bosses.size() && i < listScroll + visibleRows; i++) {
            JsonObject b = bosses.get(i);
            int y = listY + (i - listScroll) * ROW;
            boolean hover = mouseX >= listX && mouseX < listX + LIST_W && mouseY >= y && mouseY < y + ROW - 2;
            if (i == selected) g.fill(listX, y, listX + LIST_W, y + ROW - 2, 0x60E0B040);
            else if (hover) g.fill(listX, y, listX + LIST_W, y + ROW - 2, 0x30FFFFFF);
            g.renderItem(ClientState.icon(ClientState.str(b, "icon")), listX + 2, y + 2);
            g.drawString(font, font.plainSubstrByWidth(ClientState.str(b, "name"), LIST_W - 24), listX + 22, y + 2, HudStyle.TEXT, true);
            g.drawString(font, ClientState.str(b, "status"), listX + 22, y + 11, b.has("color") ? HudStyle.readableColor(b.get("color").getAsInt()) : HudStyle.MUTED, false);
        }

        JsonObject b = bosses.get(selected);
        int dx = listX + LIST_W + 12;
        int dy = listY;
        g.pose().pushPose();
        g.pose().translate(dx, dy, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        g.renderItem(ClientState.icon(ClientState.str(b, "icon")), 0, 0);
        g.pose().popPose();
        g.drawString(font, ClientState.str(b, "name"), dx + 30, dy + 8, 0xFFFFD84A, true);
        int y = dy + 28;
        for (int i = textScroll; i < detail.size() && i < textScroll + visibleLines; i++) {
            g.drawString(font, detail.get(i), dx, y, HudStyle.TEXT, true);
            y += 10;
        }
        if (detail.size() > visibleLines) {
            g.drawString(font, "scroll ↕", left + panelW - 110, top + panelH - 18, HudStyle.MUTED, true);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int listX = left + 8;
        int listY = top + 34;
        if (mouseX >= listX && mouseX < listX + LIST_W && mouseY >= listY) {
            int i = listScroll + (int) ((mouseY - listY) / ROW);
            if (i >= 0 && i < bosses.size() && i < listScroll + visibleRows) {
                selected = i;
                buildDetail();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = -(int) Math.signum(scrollY);
        if (mouseX < left + 8 + LIST_W) {
            listScroll = Math.max(0, Math.min(Math.max(0, bosses.size() - visibleRows), listScroll + step));
        } else {
            textScroll = Math.max(0, Math.min(Math.max(0, detail.size() - visibleLines), textScroll + step));
        }
        return true;
    }

    /** Entries in the open tab (play test). */
    public int entryCount() {
        return bosses.size();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }
}
