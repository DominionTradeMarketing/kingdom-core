package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client only: the personal Vault (storage/Vault). After Diablo 4 / Path of Exile stashes and the WoW bank: filter
 * chips, a search box and sorting across the top; the vault grid with rarity-coloured slots; your inventory under it
 * (click to store); and a compare pane on the right that shows the hovered or selected item's stats with the change
 * against what you wear (green better, red worse), its roll, any level or boss lock, and Equip / Take buttons.
 */
public class VaultScreen extends Screen implements LayoutCheck {
    private static final int CELL = 18;
    private static final int COLS = 9;
    private static final int LINE = 11;
    /** Inventory block: label, three rows, a gap, the hotbar. */
    private static final int INV_H = 11 + 3 * CELL + 3 + CELL;

    private static final String[][] FILTERS = {{"all", "All"}, {"weapon", "Weapons"}, {"armor", "Armor"}, {"tool", "Tools"}, {"other", "Other"}};
    private static final String[] SORTS = {"Newest", "Tier", "Rarity", "Name", "Type"};

    // remembered while the game runs, so the Vault opens the way you left it
    private static String filter = "all";
    private static int sort = 1;
    private static String search = "";

    private record Entry(int index, JsonObject o, ItemStack stack) {}

    private JsonObject data;
    private final List<Entry> all = new ArrayList<>();
    private final List<Entry> shown = new ArrayList<>();
    private Entry selected;
    private int scroll;

    private int left, top, panelW, panelH;
    private int gridX, gridY, rows, invY, paneX, paneW, paneTop, paneBottom;
    private StorageUi.Btn equip, take, sortBtn;

    public VaultScreen(JsonObject data) {
        super(Component.literal("Vault"));
        this.data = data;
        read();
    }

    /** New contents from the server while open: keeps the selection, scroll and filters. */
    void update(JsonObject data) {
        ItemStack was = selected == null ? null : selected.stack();
        this.data = data;
        read();
        selected = null;
        if (was != null) {
            for (Entry e : all) {
                if (ItemStack.isSameItemSameComponents(e.stack(), was) && e.stack().getCount() == was.getCount()) {
                    selected = e;
                    break;
                }
            }
        }
        rebuildWidgets();
    }

    private void read() {
        all.clear();
        if (data.has("items")) {
            for (JsonElement el : data.getAsJsonArray("items")) {
                JsonObject o = el.getAsJsonObject();
                all.add(new Entry(ClientState.integer(o, "i"), o, StorageUi.decode(o)));
            }
        }
        refilter();
    }

    private void refilter() {
        shown.clear();
        String q = search.trim().toLowerCase(Locale.ROOT);
        for (Entry e : all) {
            if (!filter.equals("all") && !ClientState.str(e.o(), "cat").equals(filter)) continue;
            if (!q.isEmpty() && !text(e.stack()).contains(q)) continue;
            shown.add(e);
        }
        Comparator<Entry> byName = Comparator.comparing(e -> e.stack().getHoverName().getString().toLowerCase(Locale.ROOT));
        Comparator<Entry> byTier = Comparator.comparingInt((Entry e) -> -ClientState.integer(e.o(), "tier"));
        Comparator<Entry> byRank = Comparator.comparingInt((Entry e) -> -ClientState.integer(e.o(), "rank"));
        Comparator<Entry> byType = Comparator.comparingInt((Entry e) -> typeOrder(ClientState.str(e.o(), "cat")));
        switch (sort) {
            case 0 -> shown.sort(Comparator.comparingInt((Entry e) -> -e.index()));
            case 1 -> shown.sort(byTier.thenComparing(byRank).thenComparing(byName));
            case 2 -> shown.sort(byRank.thenComparing(byTier).thenComparing(byName));
            case 3 -> shown.sort(byName);
            default -> shown.sort(byType.thenComparing(byTier).thenComparing(byName));
        }
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    private static int typeOrder(String cat) {
        return switch (cat) {
            case "weapon" -> 0;
            case "armor" -> 1;
            case "tool" -> 2;
            default -> 3;
        };
    }

    /** What the search box matches: the name and the lore (roll perks, elements). */
    private static String text(ItemStack s) {
        StringBuilder b = new StringBuilder(s.getHoverName().getString());
        for (Component c : StorageUi.lore(s)) b.append(' ').append(c.getString());
        return b.toString().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------ layout

    @Override
    protected void init() {
        int inset = KingdomMenu.inset(this);
        panelW = Math.min(436, width - 12);
        panelH = Math.min(246, height - inset - 8);
        left = (width - panelW) / 2;
        top = inset + Math.max(2, (height - inset - panelH) / 2);
        Font font = this.font;

        // header: tabs, Back
        StorageUi.addTabs(this::addRenderableWidget, this, left + 28, top + 4, "Vault");
        if (Nav.canBack()) addRenderableWidget(Nav.backButton(left + panelW - 8 - Nav.backWidth(), top + 4));

        // filter chips, search, sort
        int y1 = top + HudStyle.HEADER_H + 4;
        int x = left + 8;
        for (String[] f : FILTERS) {
            int w = font.width(f[1]) + 10;
            boolean sel = f[0].equals(filter);
            addRenderableWidget(new StorageUi.Btn(x, y1, w, 14, f[1], false, () -> {
                filter = f[0];
                scroll = 0;
                refilter();
                rebuildWidgets();
            }).tab(sel));
            x += w + 3;
        }
        int sortW = font.width("Sort: Rarity") + 12;
        int sortX = left + panelW - 8 - sortW;
        sortBtn = addRenderableWidget(new StorageUi.Btn(sortX, y1, sortW, 14, "Sort: " + SORTS[sort], false, () -> {
            sort = (sort + 1) % SORTS.length;
            sortBtn.label("Sort: " + SORTS[sort]);
            refilter();
        }));
        int searchX = x + 3;
        int searchW = sortX - 4 - searchX;
        if (searchW >= 40) {
            EditBox box = new EditBox(font, searchX, y1, searchW, 14, Component.literal("Search"));
            box.setHint(Component.literal("Search").withColor(HudStyle.DISABLED & 0xFFFFFF));
            box.setValue(search);
            box.setResponder(s -> {
                search = s;
                scroll = 0;
                refilter();
            });
            addRenderableWidget(box);
        }

        // grid, inventory, compare pane
        gridX = left + 8;
        gridY = y1 + 18;
        int footerTop = top + panelH - HudStyle.FOOTER_H;
        invY = footerTop - 4 - INV_H;
        rows = Math.max(1, (invY - 4 - gridY) / CELL);
        scroll = Mth.clamp(scroll, 0, maxScroll());
        paneX = gridX + COLS * CELL + 10;
        paneW = left + panelW - 8 - paneX;
        paneTop = gridY;
        paneBottom = footerTop - 4;

        int half = (paneW - 4) / 2;
        int rowB = paneBottom - 16;
        int rowA = rowB - 18;
        long cost = data.has("nextCost") ? data.get("nextCost").getAsLong() : -1;
        StorageUi.Btn store = addRenderableWidget(new StorageUi.Btn(paneX, rowB, half, 16, "Store gear", false,
                () -> StorageUi.command("kingdom vault storegear")));
        StorageUi.Btn expand = addRenderableWidget(new StorageUi.Btn(paneX + half + 4, rowB, paneW - half - 4, 16,
                cost < 0 ? "Max size" : "+45 slots: " + StorageUi.compact(cost), false, () -> StorageUi.command("kingdom vault expand")));
        expand.active = cost >= 0 && ClientState.integer(data, "coins") >= cost;
        equip = addRenderableWidget(new StorageUi.Btn(paneX, rowA, half, 16, "Equip", true, () -> act("equip")));
        take = addRenderableWidget(new StorageUi.Btn(paneX + half + 4, rowA, paneW - half - 4, 16, "Take", false, () -> act("take")));
        syncButtons();
    }

    private void syncButtons() {
        boolean on = selected != null;
        equip.visible = on;
        take.visible = on;
        if (on) equip.active = !selected.o().has("lock");
    }

    private void act(String what) {
        if (selected == null) return;
        StorageUi.command("kingdom vault " + what + " " + selected.index() + " " + ClientState.str(selected.o(), "id"));
    }

    private int maxScroll() {
        int need = (shown.size() + COLS - 1) / COLS;
        return Math.max(0, need - Math.max(1, rows));
    }

    private int[] invPos(int i) {
        int y = invY + 11;
        if (i < 9) return new int[] {gridX + i * CELL, y + 3 * CELL + 3};
        int k = i - 9;
        return new int[] {gridX + (k % 9) * CELL, y + (k / 9) * CELL};
    }

    private int invSlotAt(double mx, double my) {
        for (int i = 0; i < 36; i++) {
            int[] p = invPos(i);
            if (mx >= p[0] && mx < p[0] + CELL && my >= p[1] && my < p[1] + CELL) return i;
        }
        return -1;
    }

    private Entry entryAt(double mx, double my) {
        if (mx < gridX || my < gridY || mx >= gridX + COLS * CELL || my >= gridY + rows * CELL) return null;
        int i = ((int) (my - gridY) / CELL + scroll) * COLS + (int) (mx - gridX) / CELL;
        return i < shown.size() ? shown.get(i) : null;
    }

    private static List<ItemStack> inventory() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? List.of() : mc.player.getInventory().items;
    }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int slot = invSlotAt(mx, my);
        if (slot >= 0) {
            List<ItemStack> inv = inventory();
            if (slot < inv.size() && !inv.get(slot).isEmpty()) StorageUi.command("kingdom vault put " + slot + " " + hasShiftDown());
            return true;
        }
        Entry e = entryAt(mx, my);
        if (e == null) return false;
        if (button == 1) {
            selected = e;
            StorageUi.command("kingdom vault equip " + e.index() + " " + ClientState.str(e.o(), "id"));
        } else if (hasShiftDown()) {
            StorageUi.command("kingdom vault take " + e.index() + " " + ClientState.str(e.o(), "id"));
        } else {
            selected = selected == e ? null : e;
            syncButtons();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        scroll = Mth.clamp(scroll - (int) Math.signum(dy), 0, maxScroll());
        return true;
    }

    // ------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        HudStyle.screenPanel(g, left, top, panelW, panelH);
        HudStyle.headerBar(g, left, top, panelW, HudStyle.HEADER_H - 2);
        HudStyle.footerBar(g, left, top + panelH - HudStyle.FOOTER_H, panelW);
        g.fill(paneX - 4, paneTop, paneX - 3, paneBottom, HudStyle.BAR_LINE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        g.renderItem(new ItemStack(Items.ENDER_CHEST), left + 8, top + 3);
        // slots used, right of the tabs (left of Back)
        String used = all.size() + " / " + ClientState.integer(data, "size");
        int usedRight = left + panelW - 8 - (Nav.canBack() ? Nav.backWidth() + 6 : 0);
        int tabsEnd = left + 28;
        for (String[] t : StorageUi.TABS) tabsEnd += font.width(t[0]) + 15;
        if (usedRight - font.width(used) > tabsEnd + 4) {
            boolean full = all.size() >= ClientState.integer(data, "size");
            g.drawString(font, used, usedRight - font.width(used), top + 7, full ? HudStyle.BAD : HudStyle.MUTED, false);
        }

        // the vault grid
        Entry hover = entryAt(mouseX, mouseY);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < COLS; c++) Panels.slot(g, gridX + c * CELL, gridY + r * CELL, CELL, 0xFF3A3020, 0xFF16141A);
        }
        for (int k = 0; k < rows * COLS; k++) {
            int i = scroll * COLS + k;
            if (i >= shown.size()) break;
            Entry e = shown.get(i);
            int x = gridX + (k % COLS) * CELL;
            int y = gridY + (k / COLS) * CELL;
            int border = ClientState.integer(e.o(), "rank") > 0 ? StorageUi.rarityColor(e.stack()) : 0xFF3A3020;
            Panels.slot(g, x, y, CELL, (border & 0x00FFFFFF) | 0xC0000000, 0xFF16141A);
            if (e == selected) g.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0xFF5A4724);
            else if (e == hover) g.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0x60FFFFFF);
            g.renderItem(e.stack(), x + 1, y + 1);
            g.renderItemDecorations(font, e.stack(), x + 1, y + 1);
            if (e.o().has("lock")) g.fill(x + 2, y + CELL - 3, x + CELL - 2, y + CELL - 2, HudStyle.BAD);
        }
        if (maxScroll() > 0) {
            int bx = gridX + COLS * CELL + 2;
            int h = rows * CELL;
            g.fill(bx, gridY, bx + 3, gridY + h, 0x60000000);
            int th = Math.max(8, h * rows / (rows + maxScroll()));
            int ty = gridY + (h - th) * scroll / maxScroll();
            g.fill(bx, ty, bx + 3, ty + th, HudStyle.TRIM_LIGHT);
        }
        if (shown.isEmpty()) {
            String[] lines = all.isEmpty()
                    ? new String[] {"Your Vault is empty.", "Click gear below to store it.", "Nothing here is lost on death."}
                    : new String[] {"Nothing matches.", "Try another filter or search."};
            int fit = Math.min(lines.length, Math.max(1, rows * CELL / LINE));
            for (int i = 0; i < fit; i++) {
                g.drawString(font, HudStyle.fit(font, lines[i], COLS * CELL - 8), gridX + 4, gridY + 4 + i * LINE, i == 0 ? HudStyle.TEXT : HudStyle.MUTED, false);
            }
        }

        // the inventory
        g.drawString(font, HudStyle.fit(font, "Inventory: click to store", COLS * CELL), gridX, invY + 1, HudStyle.MUTED, false);
        List<ItemStack> inv = inventory();
        int invHover = invSlotAt(mouseX, mouseY);
        for (int i = 0; i < 36; i++) {
            int[] p = invPos(i);
            Panels.slot(g, p[0], p[1], CELL, 0xFF3A3020, 0xFF16141A);
            if (i >= inv.size() || inv.get(i).isEmpty()) continue;
            if (i == invHover) g.fill(p[0] + 1, p[1] + 1, p[0] + CELL - 1, p[1] + CELL - 1, 0x60FFFFFF);
            g.renderItem(inv.get(i), p[0] + 1, p[1] + 1);
            g.renderItemDecorations(font, inv.get(i), p[0] + 1, p[1] + 1);
        }

        // the compare pane: what's under the mouse, else the selection
        ItemStack show = ItemStack.EMPTY;
        JsonObject info = null;
        if (hover != null) {
            show = hover.stack();
            info = hover.o();
        } else if (invHover >= 0 && invHover < inv.size() && !inv.get(invHover).isEmpty()) {
            show = inv.get(invHover);
            info = data.has("inv") && data.getAsJsonObject("inv").has(Integer.toString(invHover))
                    ? data.getAsJsonObject("inv").getAsJsonObject(Integer.toString(invHover)) : new JsonObject();
        } else if (selected != null) {
            show = selected.stack();
            info = selected.o();
        }
        int textBottom = (selected != null ? paneBottom - 36 : paneBottom - 18) - 2;
        drawPane(g, font, show, info, textBottom);

        // footer
        int fy = top + panelH - HudStyle.FOOTER_H + 3;
        List<String> hints = new ArrayList<>(List.of("Click", "Select", "Shift", "Take", "Right", "Equip", "Esc", "Close"));
        if (Nav.canBack()) hints.addAll(List.of("Backspace", "Back"));
        HudStyle.keyHints(g, font, left + 8, fy, left + panelW - 8, hints.toArray(new String[0]));
    }

    /** Tools and other items: attribute lines against what you hold. Returns the next y, or -1 when out of room. */
    private int drawAttributeCompare(GuiGraphics g, Font font, ItemStack s, int x, int y, int w, int bottom) {
        ItemStack worn = StorageUi.equippedFor(s);
        boolean same = worn == s;
        List<StorageUi.Stat> stats = StorageUi.compare(s, same ? ItemStack.EMPTY : worn);
        if (!stats.isEmpty() && y + 9 <= bottom) {
            String vs = same ? "You're using this" : worn.isEmpty() ? "Nothing worn there" : "vs " + worn.getHoverName().getString();
            g.drawString(font, HudStyle.fit(font, vs, w), x, y, HudStyle.MUTED, false);
            y += LINE;
        }
        for (StorageUi.Stat st : stats) {
            if (y + 9 > bottom) return -1;
            String d = StorageUi.delta(st.change(), st.percent());
            String v = StorageUi.num(st.value(), st.percent());
            int dw = d.isEmpty() ? 0 : font.width(d) + 4;
            int vw = font.width(v);
            g.drawString(font, HudStyle.fit(font, st.name(), w - vw - dw - 6), x, y, HudStyle.MUTED, false);
            g.drawString(font, v, x + w - dw - vw, y, HudStyle.TEXT, false);
            if (!d.isEmpty()) g.drawString(font, d, x + w - dw + 4, y, StorageUi.deltaColor(st.change()), false);
            y += LINE;
        }
        return y;
    }

    /** A weapon or armor piece: its verdict, then every stat with its green or red change. -1 when out of room. */
    private int drawStats(GuiGraphics g, Font font, ItemStack s, int x, int y, int w, int bottom) {
        var v = StorageUi.viewer();
        var player = net.minecraft.client.Minecraft.getInstance().player;
        var mine = com.dominiontrademarketing.kingdomcore.gear.ItemStats.stats(s, v);
        ItemStack rival = com.dominiontrademarketing.kingdomcore.gear.ItemStats.inUse(s, player) ? ItemStack.EMPTY
                : com.dominiontrademarketing.kingdomcore.gear.ItemStats.rival(s, player, v);
        var r = com.dominiontrademarketing.kingdomcore.rules.StatCompare.compare(mine,
                rival.isEmpty() ? null : com.dominiontrademarketing.kingdomcore.gear.ItemStats.stats(rival, v));
        String head;
        int color;
        if (com.dominiontrademarketing.kingdomcore.gear.ItemStats.inUse(s, player)) {
            head = "You're using this";
            color = HudStyle.MUTED;
        } else if (r.verdict() == com.dominiontrademarketing.kingdomcore.rules.StatCompare.Verdict.NOTHING_TO_COMPARE) {
            head = "No " + com.dominiontrademarketing.kingdomcore.gear.ItemStats.kindName(s) + " of yours to compare";
            color = HudStyle.MUTED;
        } else {
            head = com.dominiontrademarketing.kingdomcore.rules.StatCompare.verdictText(r, rival.getHoverName().getString());
            color = switch (r.verdict()) {
                case UPGRADE -> HudStyle.GOOD;
                case DOWNGRADE -> HudStyle.BAD;
                default -> HudStyle.GOLD;
            };
        }
        for (var line : font.getSplitter().splitLines(head, w, net.minecraft.network.chat.Style.EMPTY)) {
            if (y + 9 > bottom) return -1;
            g.drawString(font, line.getString(), x, y, color, false);
            y += LINE;
        }
        for (var l : r.lines()) {
            if (y + 9 > bottom) return -1;
            String d = com.dominiontrademarketing.kingdomcore.rules.StatCompare.arrow(l);
            String val = l.stat().shown();
            int dw = d.isEmpty() ? 0 : font.width(d) + 4;
            int vw = font.width(val);
            g.drawString(font, HudStyle.fit(font, l.stat().label(), w - vw - dw - 6), x, y, HudStyle.MUTED, false);
            g.drawString(font, val, x + w - dw - vw, y, l.stat().main() ? HudStyle.GOLD : HudStyle.TEXT, false);
            if (!d.isEmpty()) g.drawString(font, d, x + w - dw + 4, y, l.better() ? HudStyle.GOOD : HudStyle.BAD, false);
            y += LINE;
        }
        return y;
    }

    private void drawPane(GuiGraphics g, Font font, ItemStack s, JsonObject info, int bottom) {
        int x = paneX;
        int y = paneTop + 1;
        int w = paneW;
        if (s.isEmpty()) {
            String[] lines = {"Select an item to compare it", "with what you wear.", "", "Shift-click takes it out,", "right-click puts it on."};
            for (String l : lines) {
                if (y + 9 > bottom) break;
                if (!l.isEmpty()) g.drawString(font, HudStyle.fit(font, l, w), x, y, l.startsWith("Select") || l.startsWith("with") ? HudStyle.TEXT : HudStyle.MUTED, false);
                y += LINE;
            }
            return;
        }
        // name in its rarity colour, then tags
        String name = HudStyle.fit(font, s.getHoverName().getString(), w);
        g.drawString(font, name, x, y, StorageUi.rarityColor(s), false);
        y += LINE + 1;
        int tx = x;
        int tier = info == null ? 0 : ClientState.integer(info, "tier");
        if (tier > 0) tx += HudStyle.tag(g, font, "Tier " + tier, tx, y, HudStyle.GOLD) + 3;
        if (s.getCount() > 1) tx += HudStyle.tag(g, font, "x" + s.getCount(), tx, y, HudStyle.MUTED) + 3;
        if (tx > x) y += 13;
        if (info != null && info.has("lock") && y + 9 <= bottom) {
            g.drawString(font, HudStyle.fit(font, ClientState.str(info, "lock"), w), x, y, HudStyle.BAD, false);
            y += LINE;
        }
        // weapons and armor: the same numbers and verdict as their tooltip
        if (com.dominiontrademarketing.kingdomcore.gear.ItemStats.kind(s) != com.dominiontrademarketing.kingdomcore.gear.ItemStats.Kind.NONE) {
            y = drawStats(g, font, s, x, y, w, bottom);
            if (y < 0) return;
        } else {
            y = drawAttributeCompare(g, font, s, x, y, w, bottom);
            if (y < 0) return;
        }
        // the roll's perks and element
        List<Component> lore = new ArrayList<>(StorageUi.lore(s));
        if (com.dominiontrademarketing.kingdomcore.gear.ItemStats.kind(s) != com.dominiontrademarketing.kingdomcore.gear.ItemStats.Kind.NONE) {
            lore.removeIf(c -> com.dominiontrademarketing.kingdomcore.gear.WeaponRolls.isNumberLore(c.getString()));
        }
        if (!lore.isEmpty()) y += 3;
        for (Component c : lore) {
            int color = StorageUi.colorOf(c, HudStyle.MUTED);
            for (var line : font.getSplitter().splitLines(c.getString(), w, net.minecraft.network.chat.Style.EMPTY)) {
                if (y + 9 > bottom) return;
                g.drawString(font, line.getString(), x, y, color, false);
                y += LINE;
            }
        }
    }

    // ------------------------------------------------------------ play test + layout check

    /** Selects the first stack of an item (the agent play test). */
    public void selectFirst(String itemId) {
        for (Entry e : all) {
            if (ClientState.str(e.o(), "id").equals(itemId)) {
                selected = e;
                syncButtons();
                return;
            }
        }
    }

    /** Takes the selected stack out, like the Take button (the agent play test). */
    public void takeSelected() {
        act("take");
    }

    /** How many items the screen shows (the agent play test reads it). */
    public int itemCount() {
        return all.size();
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
