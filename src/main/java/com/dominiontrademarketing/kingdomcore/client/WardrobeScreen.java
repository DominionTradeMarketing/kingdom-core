package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.look.Costumes;
import com.dominiontrademarketing.kingdomcore.look.WardrobeClient;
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
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: the Wardrobe (look/Wardrobe), after the outfit screens of other RPGs (Guild Wars 2's wardrobe, WoW's
 * appearances tab): filter tabs across the top, the costumes as a list on the left, and on the right you, wearing the
 * picked costume at once, with one button to wear or buy it and a switch per armor piece. Picking only previews; the
 * screen never closes for an action (person 2026-12-19: "make it easier to navigate them though. I hate how a menu
 * closes everytime you do an action"): the server answers a wear, buy or hide by sending the screen again, which
 * refreshes this one in place, keeping the tab, the pick and the scroll; its chat answer shows in the footer
 * (client/Notice), like every menu that stays open.
 */
public class WardrobeScreen extends Screen implements LayoutCheck {
    private static final int HEADER = 24, TABS = 18, ROW_H = 24, PAD = 8, BUTTON_H = 18;
    private static final String[][] FILTERS = {{"all", "All"}, {"mine", "Mine"}, {"coins", "Coins"}, {"bosses", "Bosses"},
            {"journey", "Journey"}, {"clan", "Clan"}, {"gear", "Gear"}};
    private static final String[] SLOT_IDS = {"head", "chest", "legs", "feet"};
    private static final String[] SLOT_NAMES = {"Helmet", "Chest", "Legs", "Boots"};
    /** The row standing for "my own armor" (no costume). */
    private static final String NONE = "none";

    /** Tab and pick kept between openings, so the Wardrobe comes back where it was left. */
    private static int lastFilter = 0;
    private static String lastPick = "";

    private JsonObject data;
    private final List<JsonObject> all = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private int filter;
    private String pick;
    private int scroll;
    /** True when the pick moved (opening, a click, the arrow keys): the list scrolls to show it. The wheel only scrolls. */
    private boolean follow = true;
    private int left, top, panelW, panelH, listW, bodyTop, bodyBottom, paneX, paneW, pvW, infoX, infoW, toggleY, infoBottom;
    private Button primary;

    public WardrobeScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        filter = lastFilter;
        pick = lastPick;
        read(data);
    }

    private void read(JsonObject data) {
        this.data = data;
        all.clear();
        if (data.has("costumes")) for (JsonElement e : data.getAsJsonArray("costumes")) all.add(e.getAsJsonObject());
    }

    /** The server sent the Wardrobe again (after a wear, buy or hide): refresh in place. */
    void update(JsonObject data) {
        read(data);
        rebuildWidgets();
    }

    private String worn() {
        return ClientState.str(data, "worn");
    }

    private int hidden() {
        return ClientState.integer(data, "hidden");
    }

    /** The rows of the open tab: your own armor first (All, Mine), then what you own, then the rest in server order. */
    private List<JsonObject> rows() {
        String f = FILTERS[filter][0];
        List<JsonObject> owned = new ArrayList<>(), rest = new ArrayList<>();
        if (f.equals("all") || f.equals("mine")) {
            JsonObject own = new JsonObject();
            own.addProperty("id", NONE);
            own.addProperty("name", "My own armor");
            own.addProperty("icon", "minecraft:iron_chestplate");
            own.addProperty("owned", true);
            own.addProperty("earned", "What you really wear, nothing over it");
            owned.add(own);
        }
        for (JsonObject c : all) {
            String g = ClientState.str(c, "group");
            boolean mine = ClientState.bool(c, "owned");
            if (f.equals("mine") ? !mine : !f.equals("all") && !f.equals(g)) continue;
            (mine ? owned : rest).add(c);
        }
        owned.addAll(rest);
        return owned;
    }

    private int pickIndex(List<JsonObject> rows) {
        for (int i = 0; i < rows.size(); i++) if (ClientState.str(rows.get(i), "id").equals(pick)) return i;
        return -1;
    }

    private int visibleRows() {
        return Math.max(1, (bodyBottom - bodyTop) / ROW_H);
    }

    @Override
    protected void init() {
        problems.clear();
        int inset = KingdomMenu.inset(this);
        panelW = Math.min(560, width - 16);
        panelH = Math.min(280, height - inset - 8);
        left = (width - panelW) / 2;
        top = inset + Math.max(2, (height - inset - panelH) / 2);
        bodyTop = top + HEADER + TABS + 6;
        bodyBottom = top + panelH - HudStyle.FOOTER_H - 4;
        listW = (panelW - 2 * PAD - 6) * 44 / 100;
        paneX = left + PAD + listW + 6;
        paneW = left + panelW - PAD - paneX;
        pvW = Math.min(110, paneW * 40 / 100);
        infoX = paneX + pvW + 4;
        infoW = paneX + paneW - 6 - infoX;
        toggleY = bodyBottom - 4 - BUTTON_H;
        infoBottom = toggleY - 14;
        if (Nav.canBack()) addRenderableWidget(Nav.backButton(left + panelW - 8 - Nav.backWidth(), top + 5));

        // filter tabs
        int n = FILTERS.length;
        int tabW = (panelW - 2 * PAD - (n - 1) * 3) / n;
        for (int i = 0; i < n; i++) {
            int index = i;
            String label = FILTERS[i][1];
            if (font.width(label) > tabW - 6) problems.add("tab '" + label + "' doesn't fit (" + font.width(label) + " of " + (tabW - 6) + " px)");
            addRenderableWidget(((UiButton) UiButton.builder(Component.literal(label), b -> pickFilter(index))
                    .bounds(left + PAD + i * (tabW + 3), top + HEADER + 2, tabW, TABS).build()).tab(i == filter));
        }

        // the list
        List<JsonObject> rows = rows();
        int sel = pickIndex(rows);
        if (sel < 0 && !rows.isEmpty()) {
            sel = 0;
            pick = ClientState.str(rows.get(0), "id");
        }
        lastPick = pick;
        int max = Math.max(0, rows.size() - visibleRows());
        scroll = Math.max(0, Math.min(scroll, max));
        if (follow && sel >= 0 && sel < scroll) scroll = sel;
        if (follow && sel >= scroll + visibleRows()) scroll = sel - visibleRows() + 1;
        follow = false;
        for (int i = scroll; i < Math.min(rows.size(), scroll + visibleRows()); i++) {
            RowWidget w = new RowWidget(rows.get(i));
            w.setX(left + PAD);
            w.setY(bodyTop + (i - scroll) * ROW_H);
            w.setWidth(listW - 6);
            addRenderableWidget(w);
        }

        // the picked one's button
        primary = null;
        JsonObject row = sel >= 0 && sel < rows.size() ? rows.get(sel) : null;
        String[] action = action(row);
        if (action != null) {
            int bw = infoW;
            if (font.width(action[0]) > bw - 6) problems.add("button '" + action[0] + "' doesn't fit (" + font.width(action[0]) + " of " + (bw - 6) + " px)");
            UiButton b = (UiButton) UiButton.builder(Component.literal(action[0]), x -> send(action[1]))
                    .bounds(infoX, infoBottom - BUTTON_H, bw, BUTTON_H).build();
            b.active = !action[1].isEmpty();
            if (b.active) primary = b.primary();
            addRenderableWidget(b);
        }

        // one switch per armor piece: gold = showing, click to hide (hidden pieces still protect you)
        int tw = (paneW - 12 - 3 * 3) / 4;
        for (int i = 0; i < SLOT_IDS.length; i++) {
            String slot = SLOT_IDS[i];
            boolean shown = (hidden() & (1 << i)) == 0;
            if (font.width(SLOT_NAMES[i]) > tw - 6) problems.add("switch '" + SLOT_NAMES[i] + "' doesn't fit");
            addRenderableWidget(((UiButton) UiButton.builder(Component.literal(SLOT_NAMES[i]), b -> send("kingdom wardrobe toggle " + slot))
                    .bounds(paneX + 6 + i * (tw + 3), toggleY, tw, BUTTON_H).build()).tab(shown));
        }
        infoProblems(row);
    }

    /** {label, command} for the picked row's button; an empty command draws it greyed out. */
    private String[] action(JsonObject row) {
        if (row == null) return null;
        String id = ClientState.str(row, "id");
        String worn = worn();
        if (id.equals(NONE)) return worn.isEmpty() ? new String[] {"Wearing it", ""} : new String[] {"Wear my armor", "kingdom wardrobe wear none"};
        if (ClientState.bool(row, "owned")) {
            return id.equals(worn) ? new String[] {"Take it off", "kingdom wardrobe wear none"} : new String[] {"Wear it", "kingdom wardrobe wear " + id};
        }
        if (row.has("price")) {
            long price = row.get("price").getAsLong();
            long coins = data.has("coins") ? data.get("coins").getAsLong() : 0;
            return coins >= price ? new String[] {"Buy for " + price + " coins", "kingdom wardrobe buy " + id} : new String[] {"Need " + price + " coins", ""};
        }
        return new String[] {"Not yours yet", ""};
    }

    private void pickFilter(int i) {
        if (i < 0 || i >= FILTERS.length || i == filter) return;
        filter = i;
        lastFilter = i;
        scroll = 0;
        if (pickIndex(rows()) < 0) pick = "";
        rebuildWidgets();
    }

    private void pickRow(String id) {
        pick = id;
        follow = true;
        rebuildWidgets();
    }

    /** Runs a Wardrobe command and stays open: the server sends the screen back and {@link #update} refreshes it. */
    private void send(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (command.isEmpty() || mc.player == null) return;
        Notice.acting(this);
        mc.player.connection.sendCommand(command);
    }

    // ------------------------------------------------------------ for the play test

    /** Picks a costume, as clicking its row does (switches to the All tab first). */
    public void pick(String id) {
        filter = 0;
        lastFilter = 0;
        pickRow(id);
    }

    public String picked() {
        return pick;
    }

    /** Presses the picked costume's button (Wear, Buy, Take it off), if it can be pressed. */
    public boolean pressPrimary() {
        if (primary == null) return false;
        primary.onPress();
        return true;
    }

    /** Clicks an armor piece's switch ("head", "chest", "legs", "feet"). */
    public void toggle(String slot) {
        send("kingdom wardrobe toggle " + slot);
    }

    // ------------------------------------------------------------ the details

    private record Line(FormattedCharSequence text, int color, int gap) {}

    private List<Line> infoLines(JsonObject row) {
        List<Line> out = new ArrayList<>();
        if (row == null) return out;
        String id = ClientState.str(row, "id");
        boolean owned = ClientState.bool(row, "owned");
        for (FormattedCharSequence l : font.split(Component.literal(ClientState.str(row, "name")), infoW)) out.add(new Line(l, HudStyle.GOLD, 0));
        String status;
        int color;
        boolean wearing = id.equals(NONE) ? worn().isEmpty() : id.equals(worn());
        if (wearing) {
            status = "You're wearing it";
            color = HudStyle.GOOD;
        } else if (owned) {
            status = "Yours";
            color = HudStyle.GOOD;
        } else if (row.has("price")) {
            status = row.get("price").getAsLong() + " coins";
            color = HudStyle.GOLD;
        } else {
            status = "Not yours yet" + (row.has("progress") ? " · " + ClientState.str(row, "progress") : "");
            color = HudStyle.MUTED;
        }
        out.add(new Line(Component.literal(status).getVisualOrderText(), color, 2));
        // a coin costume's price is already the status line above, so it doesn't say it twice
        String about = owned ? ClientState.str(row, "earned") : row.has("price") ? "Buy it any time; it's yours for good" : ClientState.str(row, "how");
        boolean first = true;
        for (FormattedCharSequence l : font.split(Component.literal(about), infoW)) {
            out.add(new Line(l, owned ? HudStyle.MUTED : HudStyle.WHERE, first ? 4 : 0));
            first = false;
        }
        if (!owned) {
            first = true;
            for (FormattedCharSequence l : font.split(Component.literal("Preview: only you see it"), infoW)) {
                out.add(new Line(l, HudStyle.MUTED, first ? 4 : 0));
                first = false;
            }
        }
        return out;
    }

    private static int height(List<Line> lines) {
        int h = 0;
        for (Line l : lines) h += 10 + l.gap();
        return h;
    }

    private void infoProblems(JsonObject row) {
        if (row == null) return;
        int end = bodyTop + 4 + height(infoLines(row));
        int bottom = infoBottom - BUTTON_H - 3;
        if (end > bottom) problems.add("details of '" + ClientState.str(row, "name") + "' are " + (end - bottom) + " px too tall");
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
        g.fill(paneX - 1, bodyTop - 1, paneX + paneW + 1, bodyBottom + 1, 0xFF3A3542);
        g.fill(paneX, bodyTop, paneX + paneW, bodyBottom, HudStyle.PANE);
        // the stand you are shown on
        g.fill(paneX + 4, bodyTop + 4, paneX + pvW, infoBottom, HudStyle.ROW);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        // header: icon, name, the rule, your coins and how many costumes you have
        ItemStack icon = ClientState.icon(ClientState.str(data, "icon"));
        if (!icon.isEmpty()) g.renderItem(icon, left + 7, top + 3);
        int right = left + panelW - 10 - (Nav.canBack() ? Nav.backWidth() + 4 : 0);
        String coins = data.has("coins") ? String.format(java.util.Locale.ROOT, "%,d", data.get("coins").getAsLong()) + " coins" : "";
        String count = ClientState.integer(data, "have") + " / " + ClientState.integer(data, "total") + " costumes";
        g.drawString(font, coins, right - font.width(coins), top + 3, HudStyle.GOLD, false);
        g.drawString(font, count, right - font.width(count), top + 12, HudStyle.MUTED, false);
        int room = right - Math.max(font.width(coins), font.width(count)) - 8 - (left + 28);
        g.drawString(font, HudStyle.fit(font, title.getString(), room), left + 28, top + 3, HudStyle.GOLD, false);
        g.drawString(font, HudStyle.fit(font, ClientState.str(data, "subtitle"), room), left + 28, top + 12, HudStyle.MUTED, false);

        List<JsonObject> rows = rows();
        int sel = pickIndex(rows);
        JsonObject row = sel >= 0 ? rows.get(sel) : null;

        // you, wearing the picked costume
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            String id = row == null ? worn() : ClientState.str(row, "id");
            Costumes.Costume costume = id.equals(NONE) ? null : Costumes.get(id);
            int x1 = paneX + 4, y1 = bodyTop + 4, x2 = paneX + pvW, y2 = infoBottom;
            int size = Math.max(20, Math.min((y2 - y1) * 36 / 100, (x2 - x1) * 45 / 100));
            WardrobeClient.drawPreview(costume, hidden(), () ->
                    InventoryScreen.renderEntityInInventoryFollowsMouse(g, x1, y1, x2, y2, size, 0.0625f, mouseX, mouseY, mc.player));
        }

        // details of the picked one
        int y = bodyTop + 4;
        for (Line l : infoLines(row)) {
            y += l.gap();
            if (y + 10 > infoBottom - BUTTON_H - 3) break;
            g.drawString(font, l.text(), infoX, y, l.color(), false);
            y += 10;
        }
        if (rows.isEmpty()) {
            String none = FILTERS[filter][0].equals("gear") ? "Each gear tier you reach unlocks its armor look here" : "None here yet";
            int ly = bodyTop + 6;
            for (FormattedCharSequence l : font.split(Component.literal(none), listW - 10)) {
                g.drawString(font, l, left + PAD + 4, ly, HudStyle.MUTED, false);
                ly += 10;
            }
        }
        g.drawString(font, HudStyle.fit(font, "Armor pieces (hidden ones still protect)", paneW - 12), paneX + 6, toggleY - 11, HudStyle.MUTED, false);

        if (rows.size() > visibleRows()) {
            int trackH = visibleRows() * ROW_H;
            int thumb = Math.max(8, trackH * visibleRows() / rows.size());
            int ty = bodyTop + (trackH - thumb) * scroll / Math.max(1, rows.size() - visibleRows());
            g.fill(left + PAD + listW - 4, ty, left + PAD + listW - 2, ty + thumb, HudStyle.TRIM);
        }

        int fy = top + panelH - HudStyle.FOOTER_H + 3;
        List<String> hints = new ArrayList<>(List.of("1-" + FILTERS.length, "Tabs", "Up/Down", "Pick"));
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
        // the answer to the last action ("You're wearing ...", "costs 300 coins") shows here for a few seconds (client/Notice)
        if (!Notice.draw(g, font, left + 8, fy, left + panelW - 8)) {
            HudStyle.keyHints(g, font, left + 8, fy, left + panelW - 8, hints.toArray(new String[0]));
        }
    }

    /** A costume in the list: icon, name, a short second line, and a tag on the right (Wearing, Yours, a price, x / y). */
    private final class RowWidget extends AbstractWidget {
        final JsonObject row;
        final String id;

        RowWidget(JsonObject row) {
            super(0, 0, 100, ROW_H - 2, Component.literal(ClientState.str(row, "name")));
            this.row = row;
            this.id = ClientState.str(row, "id");
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            pickRow(id);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            boolean chosen = id.equals(pick);
            HudStyle.row(g, getX(), getY(), getWidth(), getHeight(), chosen, isHoveredOrFocused());
            ItemStack icon = ClientState.icon(ClientState.str(row, "icon"));
            if (!icon.isEmpty()) g.renderItem(icon, getX() + 4, getY() + 3);
            boolean owned = ClientState.bool(row, "owned");
            boolean wearing = id.equals(NONE) ? worn().isEmpty() : id.equals(worn());
            String tag;
            int tagColor;
            if (wearing) {
                tag = "Wearing";
                tagColor = HudStyle.GOLD;
            } else if (owned) {
                tag = "";
                tagColor = HudStyle.GOOD;
            } else if (row.has("price")) {
                tag = row.get("price").getAsLong() + " coins";
                tagColor = HudStyle.GOLD;
            } else {
                tag = row.has("progress") ? ClientState.str(row, "progress") : "Locked";
                tagColor = HudStyle.MUTED;
            }
            int tagW = tag.isEmpty() ? 0 : font.width(tag) + 6;
            if (!tag.isEmpty()) HudStyle.tag(g, font, tag, getX() + getWidth() - 3 - tagW, getY() + 5, tagColor);
            int tx = getX() + 24;
            int room = getWidth() - 24 - 4 - (tagW == 0 ? 0 : tagW + 4);
            String sub = owned ? ClientState.str(row, "earned") : row.has("price") ? "Buy in the Wardrobe" : ClientState.str(row, "how");
            g.drawString(font, HudStyle.fit(font, getMessage().getString(), room), tx, getY() + 2, chosen ? HudStyle.GOLD : owned ? HudStyle.TEXT : HudStyle.MUTED, false);
            g.drawString(font, HudStyle.fit(font, sub, room), tx, getY() + 12, HudStyle.MUTED, false);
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
        if (n >= 0 && n < FILTERS.length) {
            click();
            pickFilter(n);
            return true;
        }
        List<JsonObject> rows = rows();
        int sel = pickIndex(rows);
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN && sel < rows.size() - 1) {
            pickRow(ClientState.str(rows.get(sel + 1), "id"));
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP && sel > 0) {
            pickRow(ClientState.str(rows.get(sel - 1), "id"));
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
        if (max == 0 || mouseX > paneX) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int next = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
        if (next != scroll) {
            scroll = next;
            rebuildWidgets();
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
