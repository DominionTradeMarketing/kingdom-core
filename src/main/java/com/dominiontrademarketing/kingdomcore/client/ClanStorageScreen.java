package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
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
 * Client only: clan storage (storage/ClanStorage). After Guild Wars 2's material storage and the WoW guild bank: the
 * clan's materials in a grid with counts (gold when the Storehouse is full for that item); under it your inventory or
 * your pouch to put things in with a click; on the right the Storehouse's space and upgrade, and the log of who put
 * in or took what. Opened from anywhere; any clan member can take.
 */
public class ClanStorageScreen extends Screen implements LayoutCheck {
    private static final int CELL = 18;
    private static final int COLS = 9;
    private static final int LINE = 11;
    private static final int INV_H = 11 + 3 * CELL + 3 + CELL;

    private static String search = "";
    /** Bottom grid: false = inventory, true = pouch. */
    private static boolean fromPouch;

    private JsonObject data;
    private final List<JsonObject> stock = new ArrayList<>();
    private final List<JsonObject> pouch = new ArrayList<>();
    private int scroll;
    private int pouchScroll;

    private int left, top, panelW, panelH;
    private int gridX, gridY, rows, invY, paneX, paneW, paneTop, paneBottom;

    public ClanStorageScreen(JsonObject data) {
        super(Component.literal("Clan storage"));
        this.data = data;
        read();
    }

    void update(JsonObject data) {
        this.data = data;
        read();
        rebuildWidgets();
    }

    private void read() {
        stock.clear();
        String q = search.trim().toLowerCase(Locale.ROOT);
        if (data.has("stock")) {
            for (JsonElement e : data.getAsJsonArray("stock")) {
                JsonObject o = e.getAsJsonObject();
                if (!q.isEmpty() && !ClientState.icon(ClientState.str(o, "id")).getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
                stock.add(o);
            }
        }
        stock.sort(java.util.Comparator.comparing(o -> ClientState.icon(ClientState.str(o, "id")).getHoverName().getString()));
        pouch.clear();
        if (data.has("pouch")) for (JsonElement e : data.getAsJsonArray("pouch")) pouch.add(e.getAsJsonObject());
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    @Override
    protected void init() {
        int inset = KingdomMenu.inset(this);
        panelW = Math.min(436, width - 12);
        panelH = Math.min(246, height - inset - 8);
        left = (width - panelW) / 2;
        top = inset + Math.max(2, (height - inset - panelH) / 2);
        Font font = this.font;

        StorageUi.addTabs(this::addRenderableWidget, this, left + 28, top + 4, "Clan storage");
        if (Nav.canBack()) addRenderableWidget(Nav.backButton(left + panelW - 8 - Nav.backWidth(), top + 4));

        gridX = left + 8;
        int y1 = top + HudStyle.HEADER_H + 4;
        // search over the stock, then "Deposit materials"
        long mats = data.has("materials") ? data.get("materials").getAsLong() : 0;
        String depLabel = mats > 0 ? "Deposit materials (" + StorageUi.compact(mats) + ")" : "Deposit materials";
        int depW = Math.min(font.width(depLabel) + 14, COLS * CELL);
        EditBox box = new EditBox(font, gridX, y1, COLS * CELL - depW - 4, 14, Component.literal("Search"));
        box.setHint(Component.literal("Search").withColor(HudStyle.DISABLED & 0xFFFFFF));
        box.setValue(search);
        box.setResponder(s -> {
            search = s;
            scroll = 0;
            read();
        });
        addRenderableWidget(box);
        StorageUi.Btn dep = addRenderableWidget(new StorageUi.Btn(gridX + COLS * CELL - depW, y1, depW, 14, depLabel, true,
                () -> StorageUi.command("kingdom clan storage deposit")));
        dep.active = mats > 0;

        gridY = y1 + 18;
        int footerTop = top + panelH - HudStyle.FOOTER_H;
        invY = footerTop - 4 - INV_H;
        rows = Math.max(1, (invY - 4 - 12 - gridY) / CELL); // 12: the hovered item's line under the grid
        scroll = Mth.clamp(scroll, 0, maxScroll());

        // Inventory / Pouch switch at the inventory label
        int sx = gridX;
        for (boolean p : new boolean[] {false, true}) {
            String label = p ? "Pouch" : "Inventory";
            int w = font.width(label) + 10;
            addRenderableWidget(new StorageUi.Btn(sx, invY - 1, w, 11, label, false, () -> {
                fromPouch = p;
                rebuildWidgets();
            }).tab(fromPouch == p));
            sx += w + 3;
        }

        paneX = gridX + COLS * CELL + 10;
        paneW = left + panelW - 8 - paneX;
        paneTop = gridY;
        paneBottom = footerTop - 4;
        StorageUi.Btn book = addRenderableWidget(new StorageUi.Btn(paneX, paneTop + 3 * LINE + 2, Math.min(paneW, font.width("Kingdom Book") + 16), 14,
                "Kingdom Book", false, () -> {
                    Nav.leaving(this);
                    StorageUi.command("kingdom clan book");
                }));
        book.active = true;
    }

    private int maxScroll() {
        return Math.max(0, (stock.size() + COLS - 1) / COLS - Math.max(1, rows));
    }

    private int maxPouchScroll() {
        return Math.max(0, (pouch.size() + COLS - 1) / COLS - 4);
    }

    /** Bottom grid cell {@code i}: inventory slot order (hotbar at the bottom), or pouch rows top to bottom. */
    private int[] lowPos(int i) {
        int y = invY + 11;
        if (fromPouch) return new int[] {gridX + (i % 9) * CELL, y + (i / 9) * CELL + (i >= 27 ? 3 : 0)};
        if (i < 9) return new int[] {gridX + i * CELL, y + 3 * CELL + 3};
        int k = i - 9;
        return new int[] {gridX + (k % 9) * CELL, y + (k / 9) * CELL};
    }

    private int lowAt(double mx, double my) {
        for (int i = 0; i < 36; i++) {
            int[] p = lowPos(i);
            if (mx >= p[0] && mx < p[0] + CELL && my >= p[1] && my < p[1] + CELL) return i;
        }
        return -1;
    }

    private JsonObject stockAt(double mx, double my) {
        if (mx < gridX || my < gridY || mx >= gridX + COLS * CELL || my >= gridY + rows * CELL) return null;
        int i = ((int) (my - gridY) / CELL + scroll) * COLS + (int) (mx - gridX) / CELL;
        return i < stock.size() ? stock.get(i) : null;
    }

    private JsonObject pouchAt(int cell) {
        int i = pouchScroll * COLS + cell;
        return cell >= 0 && i < pouch.size() ? pouch.get(i) : null;
    }

    private static List<ItemStack> inventory() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? List.of() : mc.player.getInventory().items;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int cell = lowAt(mx, my);
        if (cell >= 0) {
            if (fromPouch) {
                JsonObject p = pouchAt(cell);
                if (p != null) StorageUi.command("kingdom clan storage pouch " + ClientState.str(p, "id") + " " + (hasShiftDown() || button == 1 ? -1 : 64));
            } else {
                List<ItemStack> inv = inventory();
                if (cell < inv.size() && StorageUi.fitsPouch(inv.get(cell))) StorageUi.command("kingdom clan storage put " + cell + " " + (hasShiftDown() || button == 1));
            }
            return true;
        }
        JsonObject s = stockAt(mx, my);
        if (s == null) return false;
        String mode = hasShiftDown() ? "pouch" : button == 1 ? "all" : "stack";
        StorageUi.command("kingdom clan storage take " + ClientState.str(s, "id") + " " + mode);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (my >= invY) pouchScroll = Mth.clamp(pouchScroll - (int) Math.signum(dy), 0, maxPouchScroll());
        else scroll = Mth.clamp(scroll - (int) Math.signum(dy), 0, maxScroll());
        return true;
    }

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
        g.renderItem(new ItemStack(Items.BARREL), left + 8, top + 3);
        int cap = ClientState.integer(data, "cap");
        String clan = ClientState.str(data, "clan");
        int right = left + panelW - 8 - (Nav.canBack() ? Nav.backWidth() + 6 : 0);
        int tabsEnd = left + 28;
        for (String[] t : StorageUi.TABS) tabsEnd += font.width(t[0]) + 15;
        if (!clan.isEmpty() && right - tabsEnd > 30) {
            String c = HudStyle.fit(font, clan, right - tabsEnd - 4);
            g.drawString(font, c, right - font.width(c), top + 7, HudStyle.MUTED, false);
        }

        // the stock
        JsonObject hover = stockAt(mouseX, mouseY);
        for (int r = 0; r < rows; r++) for (int c = 0; c < COLS; c++) Panels.slot(g, gridX + c * CELL, gridY + r * CELL, CELL, 0xFF3A3020, 0xFF16141A);
        for (int k = 0; k < rows * COLS; k++) {
            int i = scroll * COLS + k;
            if (i >= stock.size()) break;
            JsonObject o = stock.get(i);
            int x = gridX + (k % COLS) * CELL + 1;
            int y = gridY + (k / COLS) * CELL + 1;
            ItemStack icon = ClientState.icon(ClientState.str(o, "id"));
            if (o == hover) g.fill(x, y, x + 16, y + 16, 0x60FFFFFF);
            g.renderItem(icon, x, y);
            long n = o.get("count").getAsLong();
            String t = StorageUi.compact(n);
            g.renderItemDecorations(font, icon, x, y, (n >= cap ? "\u00A7e" : "") + t);
        }
        if (maxScroll() > 0) {
            int bx = gridX + COLS * CELL + 2;
            int h = rows * CELL;
            g.fill(bx, gridY, bx + 3, gridY + h, 0x60000000);
            int th = Math.max(8, h * rows / (rows + maxScroll()));
            int ty = gridY + (h - th) * scroll / maxScroll();
            g.fill(bx, ty, bx + 3, ty + th, HudStyle.TRIM_LIGHT);
        }
        if (stock.isEmpty()) {
            String[] lines = search.isEmpty()
                    ? new String[] {"Clan storage is empty.", "Click materials below to put", "them in, for the whole clan."}
                    : new String[] {"Nothing matches."};
            int fit = Math.min(lines.length, Math.max(1, rows * CELL / LINE));
            for (int i = 0; i < fit; i++) g.drawString(font, HudStyle.fit(font, lines[i], COLS * CELL - 8), gridX + 4, gridY + 4 + i * LINE, i == 0 ? HudStyle.TEXT : HudStyle.MUTED, false);
        }
        // the hovered item's line under the grid
        int infoY = gridY + rows * CELL + 2;
        String info;
        int infoColor = HudStyle.MUTED;
        int cell = lowAt(mouseX, mouseY);
        List<ItemStack> inv = inventory();
        if (hover != null) {
            long n = hover.get("count").getAsLong();
            info = ClientState.icon(ClientState.str(hover, "id")).getHoverName().getString() + ": " + n + " / " + cap;
            infoColor = n >= cap ? HudStyle.GOLD : HudStyle.TEXT;
        } else if (cell >= 0 && fromPouch && pouchAt(cell) != null) {
            JsonObject p = pouchAt(cell);
            info = ClientState.icon(ClientState.str(p, "id")).getHoverName().getString() + ": " + p.get("count").getAsLong() + " in pouch";
            infoColor = HudStyle.TEXT;
        } else if (cell >= 0 && !fromPouch && cell < inv.size() && !inv.get(cell).isEmpty()) {
            ItemStack st = inv.get(cell);
            boolean ok = StorageUi.fitsPouch(st);
            info = ok ? st.getHoverName().getString() + " x" + st.getCount() : "Gear goes in your Vault";
            infoColor = ok ? HudStyle.TEXT : HudStyle.BAD;
        } else {
            info = "Holds " + StorageUi.compact(cap) + " of each item";
        }
        g.drawString(font, HudStyle.fit(font, info, COLS * CELL), gridX, infoY, infoColor, false);

        // inventory or pouch
        for (int i = 0; i < 36; i++) {
            int[] p = lowPos(i);
            Panels.slot(g, p[0], p[1], CELL, 0xFF3A3020, 0xFF16141A);
            ItemStack st;
            String count = null;
            if (fromPouch) {
                JsonObject o = pouchAt(i);
                if (o == null) continue;
                st = ClientState.icon(ClientState.str(o, "id"));
                count = StorageUi.compact(o.get("count").getAsLong());
            } else {
                if (i >= inv.size() || inv.get(i).isEmpty()) continue;
                st = inv.get(i);
            }
            if (i == cell) g.fill(p[0] + 1, p[1] + 1, p[0] + CELL - 1, p[1] + CELL - 1, 0x60FFFFFF);
            g.renderItem(st, p[0] + 1, p[1] + 1);
            g.renderItemDecorations(font, st, p[0] + 1, p[1] + 1, count);
            if (!fromPouch && !StorageUi.fitsPouch(st)) g.fill(net.minecraft.client.renderer.RenderType.guiOverlay(), p[0] + 1, p[1] + 1, p[0] + CELL - 1, p[1] + CELL - 1, 0xA0101014);
        }
        if (fromPouch && pouch.isEmpty()) g.drawString(font, HudStyle.fit(font, "Your pouch is empty.", COLS * CELL - 8), gridX + 4, invY + 15, HudStyle.MUTED, false);

        // the pane: Storehouse, then the log
        int x = paneX;
        int y = paneTop + 1;
        int lvl = ClientState.integer(data, "storehouse");
        g.drawString(font, HudStyle.fit(font, lvl > 0 ? "Storehouse " + roman(lvl) : "No Storehouse yet", paneW), x, y, HudStyle.GOLD, false);
        y += LINE;
        g.drawString(font, HudStyle.fit(font, "Holds " + StorageUi.compact(cap) + " of each item", paneW), x, y, HudStyle.TEXT, false);
        y += LINE;
        long next = data.has("nextCap") ? data.get("nextCap").getAsLong() : -1;
        String up = next < 0 ? "Fully upgraded" : (lvl > 0 ? "Upgrade to " + roman(lvl + 1) : "Build one") + ": " + StorageUi.compact(next) + " each";
        g.drawString(font, HudStyle.fit(font, up, paneW), x, y, next < 0 ? HudStyle.GOOD : HudStyle.MUTED, false);
        y += LINE + 18; // the Kingdom Book button
        g.fill(x, y - 2, x + paneW, y - 1, HudStyle.BAR_LINE);
        g.drawString(font, "Log", x, y + 1, HudStyle.GOLD, false);
        y += LINE + 2;
        var log = data.has("log") ? data.getAsJsonArray("log") : new com.google.gson.JsonArray();
        if (log.isEmpty() && y + 9 <= paneBottom) g.drawString(font, HudStyle.fit(font, "Nothing put in or taken yet.", paneW), x, y, HudStyle.MUTED, false);
        for (JsonElement e : log) {
            if (y + 9 > paneBottom) break;
            JsonObject l = e.getAsJsonObject();
            int n = ClientState.integer(l, "count");
            String amount = (n > 0 ? "+" : "-") + StorageUi.compact(Math.abs(n));
            String ago = ClientState.str(l, "ago");
            String who = ClientState.str(l, "who");
            int aw = font.width(ago);
            int nw = font.width(amount);
            String item = ClientState.icon(ClientState.str(l, "id")).getHoverName().getString();
            String head = HudStyle.fit(font, who + " " + item, paneW - nw - aw - 10);
            g.drawString(font, head, x, y, HudStyle.TEXT, false);
            g.drawString(font, amount, x + paneW - aw - 6 - nw, y, n > 0 ? HudStyle.GOOD : HudStyle.BAD, false);
            g.drawString(font, ago, x + paneW - aw, y, HudStyle.MUTED, false);
            y += LINE;
        }

        int fy = top + panelH - HudStyle.FOOTER_H + 3;
        List<String> hints = new ArrayList<>(List.of("Click", "Take or put a stack", "Shift", "All", "Esc", "Close"));
        if (Nav.canBack()) hints.addAll(List.of("Backspace", "Back"));
        HudStyle.keyHints(g, font, left + 8, fy, left + panelW - 8, hints.toArray(new String[0]));
    }

    private static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            default -> Integer.toString(n);
        };
    }

    /** How many of an item the screen shows in the clan storage (the agent play test reads it). */
    public long count(String itemId) {
        if (!data.has("stock")) return 0;
        for (JsonElement e : data.getAsJsonArray("stock")) {
            JsonObject o = e.getAsJsonObject();
            if (ClientState.str(o, "id").equals(itemId)) return o.get("count").getAsLong();
        }
        return 0;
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
