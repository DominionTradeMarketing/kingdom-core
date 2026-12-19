package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.shop.ShopItems;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * Client only: a coin shop, laid out like an RPG merchant screen.
 *
 * <p>Left: category tabs and a list of rows, each with the item's icon, its NAME, a short "what is it" line
 * (Sword · 6 damage, Chestplate · 6 armor, Potion...) and the price, greyed out when you can't afford it.
 * Right: the selected item in detail: its stats compared with what you have equipped (green better, red
 * worse), its own description lines, the price, how many coins you have, and big Buy buttons.
 * The server still checks coins and distance on every purchase.
 *
 * <p>Shops that buy things back (the Market Trader) get three tabs, after WoW and Hypixel SkyBlock vendors:
 * Buy; Sell (everything in your bag and loot pouch with what it pays, a "Sell junk" button, Sell stack / Sell all);
 * and Buyback (your recent sales, to undo a misclick). The server prices and checks every sale.
 */
public class ShopScreen extends Screen implements LayoutCheck {
    private static final int ROW_H = 24;
    private static final int TAB_H = 16;
    private static final int HEADER = 32;

    private record Item(int index, ItemStack stack, int price, String category) {}

    /** Something the player could sell: everything of one item in the bag and pouch. {@code each < 0} = not bought. */
    private record SellRow(int key, ItemStack stack, long bag, long pouch, double each, String eachText, String why, boolean junk) {
        long count() {
            return bag + pouch;
        }

        double value() {
            return each < 0 ? 0 : each * count();
        }
    }

    /** A recent sale that can be bought back. */
    private record BackRow(int index, ItemStack stack, String name, long count, long cost) {}

    private final JsonObject data;
    private final String shopId;
    private final boolean atNpc;
    private final List<Item> items = new ArrayList<>();
    private final List<String> categories = new ArrayList<>();
    private String category = "";
    private Item selected;
    private int scroll;
    private int left, top, panelW, panelH;
    private int listX, listY, listW, listH;
    private int detailX, detailW;
    private Button buyOne, buyFive;
    // Sell and Buyback tabs (shops with "buys")
    private final boolean buys;
    private String mode = "buy";
    private final List<SellRow> sellRows = new ArrayList<>();
    private final List<BackRow> backRows = new ArrayList<>();
    private SellRow selSell;
    private BackRow selBack;
    private long junkItems;
    private double junkValue;
    private final java.util.Map<String, Button> modeTabs = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Button> categoryTabs = new java.util.LinkedHashMap<>();
    private Button sellStack, sellAll, junkButton, buyBack;

    public ShopScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.shopId = ClientState.str(data, "id");
        this.atNpc = ClientState.bool(data, "atNpc");
        Set<String> cats = new LinkedHashSet<>();
        int i = 0;
        for (JsonElement e : data.getAsJsonArray("items")) {
            JsonObject o = e.getAsJsonObject();
            ItemStack stack = ShopItems.stack(ClientState.str(o, "item"), ClientState.integer(o, "count"), ClientState.str(o, "potion"));
            String cat = ClientState.str(o, "category");
            if (!stack.isEmpty()) items.add(new Item(i, stack, ClientState.integer(o, "price"), cat));
            if (!cat.isEmpty()) cats.add(cat);
            i++;
        }
        categories.addAll(cats);
        // Open on the player's own class tab when the shop has one (the Blacksmith sorts gear by class).
        JsonObject cls = ClientState.currentClass();
        if (cls != null) {
            String name = ClientState.str(cls, "name");
            for (String c : categories) if (c.equalsIgnoreCase(name)) category = c;
        }
        List<Item> shown = shown();
        selected = shown.isEmpty() ? null : shown.get(0);

        this.buys = ClientState.bool(data, "buys");
        if (buys) {
            String m = ClientState.str(data, "mode");
            if (m.equals("sell") || m.equals("buyback")) mode = m;
            LocalPlayer player = Minecraft.getInstance().player;
            int select = ClientState.integer(data, "select");
            for (JsonElement e : data.getAsJsonArray("sell")) {
                JsonObject o = e.getAsJsonObject();
                int slot = ClientState.integer(o, "slot");
                ItemStack stack = ItemStack.EMPTY;
                // the real stack from your own bag, so names, glints and potion colours show as they are
                if (slot >= 0 && player != null) stack = player.getInventory().getItem(slot).copyWithCount(1);
                if (stack.isEmpty()) stack = ShopItems.stack(ClientState.str(o, "item"), 1, "");
                if (stack.isEmpty()) continue;
                SellRow row = new SellRow(ClientState.integer(o, "key"), stack, o.get("bag").getAsLong(), o.get("pouch").getAsLong(),
                        o.get("each").getAsDouble(), ClientState.str(o, "eachText"), ClientState.str(o, "why"), ClientState.bool(o, "junk"));
                sellRows.add(row);
                if (row.key() == select) selSell = row;
            }
            if (selSell == null && !sellRows.isEmpty()) selSell = sellRows.get(0);
            int bi = 0;
            for (JsonElement e : data.getAsJsonArray("buyback")) {
                JsonObject o = e.getAsJsonObject();
                ItemStack stack = ShopItems.stack(ClientState.str(o, "item"), 1, "");
                if (!stack.isEmpty()) {
                    backRows.add(new BackRow(bi, stack, ClientState.str(o, "name"), o.get("count").getAsLong(), o.get("cost").getAsLong()));
                }
                bi++;
            }
            selBack = backRows.isEmpty() ? null : backRows.get(0);
            junkItems = data.get("junkItems").getAsLong();
            junkValue = data.get("junkValue").getAsDouble();
            // keep the kept selection in view
            if (mode.equals("sell") && selSell != null) scroll = sellRows.indexOf(selSell);
        }
    }

    private int rowCount() {
        return switch (mode) {
            case "sell" -> sellRows.size();
            case "buyback" -> backRows.size();
            default -> shown().size();
        };
    }

    private List<Item> shown() {
        if (category.isEmpty()) return items;
        return items.stream().filter(it -> it.category().equals(category)).toList();
    }

    @Override
    protected void init() {
        panelW = Math.min(440, width - 12);
        panelH = Math.min(270, height - 12);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        detailW = Math.max(140, panelW * 2 / 5);
        listX = left + 8;
        listW = panelW - detailW - 22;
        detailX = listX + listW + 8;
        if (Nav.canBack()) addRenderableWidget(Nav.backButton(left + panelW - 8 - Nav.backWidth(), top + 9));

        int y = top + HEADER + 4;
        modeTabs.clear();
        sellStack = sellAll = junkButton = buyBack = null;
        buyOne = buyFive = null;
        if (buys) {
            int tx = listX;
            int tw = (listW - 4) / 3;
            for (String m : List.of("buy", "sell", "buyback")) {
                String label = switch (m) {
                    case "sell" -> "Sell";
                    case "buyback" -> "Buyback" + (backRows.isEmpty() ? "" : " (" + backRows.size() + ")");
                    default -> "Buy";
                };
                UiButton b = ((UiButton) UiButton.builder(Component.literal(label), btn -> setMode(m)).bounds(tx, y, tw, 16).build()).tab(m.equals(mode));
                modeTabs.put(m, addRenderableWidget(b));
                tx += tw + 2;
            }
            y += 16 + 4;
        }
        if (mode.equals("sell")) {
            String label = junkItems > 0 ? "Sell junk: " + junkItems + " items, " + coinsText(junkValue) : "No junk to sell";
            junkButton = addRenderableWidget(UiButton.builder(Component.literal(label), b -> command("kingdom shop sell " + shopId + " junk"))
                    .bounds(listX, y, listW, 16).build());
            y += 16 + 4;
        }
        categoryTabs.clear();
        if (mode.equals("buy") && categories.size() > 1) {
            List<String> tabs = new ArrayList<>();
            tabs.add("");
            tabs.addAll(categories);
            int tx = listX;
            for (String cat : tabs) {
                String label = cat.isEmpty() ? "All" : cat;
                int w = font.width(label) + 10;
                if (tx + w > listX + listW) {
                    tx = listX;
                    y += TAB_H + 2;
                }
                categoryTabs.put(cat, addRenderableWidget(((UiButton) UiButton.builder(Component.literal(label), btn -> {
                    category = cat;
                    scroll = 0;
                    List<Item> shown = shown();
                    if (selected == null || !shown.contains(selected)) selected = shown.isEmpty() ? null : shown.get(0);
                    rebuildWidgets();
                }).bounds(tx, y, w, TAB_H).build()).tab(cat.equals(category))));
                tx += w + 2;
            }
            y += TAB_H + 4;
        }
        listY = y;
        listH = contentBottom() - listY;
        scroll = Mth.clamp(scroll, 0, maxScroll());

        int by = contentBottom() - 18;
        int bw = (detailW - 16 - 4) / 2;
        switch (mode) {
            case "sell" -> {
                sellStack = addRenderableWidget(UiButton.builder(Component.literal("Sell stack"), b -> sell(false))
                        .bounds(detailX + 8, by, bw, 18).build());
                sellAll = addRenderableWidget(((UiButton) UiButton.builder(Component.literal("Sell all"), b -> sell(true))
                        .bounds(detailX + 8 + bw + 4, by, bw, 18).build()).primary());
            }
            case "buyback" -> buyBack = addRenderableWidget(((UiButton) UiButton.builder(Component.literal("Buy back"), b -> buyBack())
                    .bounds(detailX + 8, by, detailW - 16, 18).build()).primary());
            default -> {
                buyOne = addRenderableWidget(((UiButton) UiButton.builder(Component.literal("Buy"), b -> buy(1))
                        .bounds(detailX + 8, by, bw, 18).build()).primary());
                buyFive = addRenderableWidget(UiButton.builder(Component.literal("Buy 5"), b -> buy(5))
                        .bounds(detailX + 8 + bw + 4, by, bw, 18).build());
            }
        }
        updateButtons();
    }

    /** Bottom of the list and detail pane: just above the footer. */
    private int contentBottom() {
        return top + panelH - HudStyle.FOOTER_H - 4;
    }

    private void setMode(String m) {
        if (m.equals(mode)) return;
        mode = m;
        scroll = 0;
        rebuildWidgets();
    }

    /** "3 coins", "less than 1 coin". */
    private static String coinsText(double value) {
        long whole = (long) Math.floor(value + 1e-9);
        if (whole == 0 && value > 0) return "under 1 coin";
        return whole + (whole == 1 ? " coin" : " coins");
    }

    private void command(String cmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !atNpc) return;
        mc.player.connection.sendCommand(cmd);
    }

    private void sell(boolean all) {
        if (selSell == null || selSell.each() < 0) return;
        command("kingdom shop sell " + shopId + " " + selSell.key() + (all ? " all" : ""));
    }

    private void buyBack() {
        if (selBack == null) return;
        command("kingdom shop buyback " + shopId + " " + selBack.index());
    }

    private void updateButtons() {
        if (sellStack != null) {
            boolean can = atNpc && selSell != null && selSell.each() >= 0;
            sellStack.active = can;
            sellAll.active = can;
            sellAll.setMessage(Component.literal(selSell == null || !can ? "Sell all" : "Sell all " + PouchScreen.compact(selSell.count())));
        }
        if (junkButton != null) junkButton.active = atNpc && junkItems > 0;
        if (buyBack != null) {
            buyBack.active = atNpc && selBack != null && ClientState.spendable() >= selBack.cost();
            buyBack.setMessage(Component.literal(selBack == null ? "Buy back" : "Buy back for " + selBack.cost() + "c"));
        }
        if (buyOne == null) return;
        boolean can = selected != null && atNpc;
        buyOne.active = can && ClientState.spendable() >= selected.price();
        buyFive.active = can && ClientState.spendable() >= selected.price() * 5L;
        buyOne.setMessage(Component.literal(selected == null ? "Buy" : "Buy  " + selected.price() + "c"));
        buyFive.setMessage(Component.literal(selected == null ? "Buy 5" : "Buy 5  " + selected.price() * 5 + "c"));
    }

    private int visibleRows() {
        return Math.max(1, listH / ROW_H);
    }

    private int maxScroll() {
        return Math.max(0, rowCount() - visibleRows());
    }

    private void buy(int times) {
        Minecraft mc = Minecraft.getInstance();
        if (selected == null || mc.player == null || !atNpc) return;
        mc.player.connection.sendCommand("kingdom shop buy " + shopId + " " + selected.index() + (times > 1 ? " " + times : ""));
    }

    @Override
    public void tick() {
        updateButtons(); // coins change after a purchase
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        HudStyle.screenPanel(g, left, top, panelW, panelH);
        HudStyle.headerBar(g, left, top, panelW, HEADER - 2);
        HudStyle.footerBar(g, left, top + panelH - HudStyle.FOOTER_H, panelW);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // Header: shop name (as a breadcrumb when you came from the shopkeeper), what to do here, your coins.
        Panels.slot(g, left + 8, top + 7, 18, 0xFF8A6A2A, 0xFF101018);
        g.renderItem(ClientState.icon("minecraft:emerald"), left + 9, top + 8);
        int right = left + panelW - 10 - (Nav.canBack() ? Nav.backWidth() + 6 : 0);
        String coins = ClientState.spendable() + " coins";
        int coinsX = right - font.width(coins);
        HudArt.icon(g, "coin", coinsX - 12, top + 5, 10);
        g.drawString(font, coins, coinsX, top + 6, HudStyle.GOLD, false);
        int titleRight = coinsX - 18;
        if (Nav.canBack()) HudStyle.breadcrumb(g, font, Nav.trail(), title.getString(), left + 32, top + 6, titleRight);
        else g.drawString(font, HudStyle.fit(font, title.getString(), titleRight - left - 32), left + 32, top + 6, HudStyle.GOLD, false);
        String sub = !atNpc ? "Stand next to the " + ClientState.str(data, "npcTitle") + " to " + (mode.equals("buy") ? "buy." : "sell.")
                : mode.equals("sell") ? "Pick a row, then Sell. Gems and ore go to the Jeweler."
                : mode.equals("buyback") ? "Changed your mind? Buy back a recent sale for what it paid."
                : HudStyle.readable(ClientState.str(data, "greeting"));
        g.drawString(font, HudStyle.fit(font, sub, right - left - 32), left + 32, top + 17, atNpc ? HudStyle.MUTED : HudStyle.BAD, false);

        // List.
        List<Item> shown = shown();
        int rows = visibleRows();
        int total = rowCount();
        g.fill(listX - 1, listY - 1, listX + listW + 1, listY + listH + 1, HudStyle.OUTLINE);
        g.fill(listX, listY, listX + listW, listY + listH, HudStyle.PANE);
        for (int r = 0; r < rows && scroll + r < total; r++) {
            int y = listY + r * ROW_H;
            boolean hover = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + ROW_H - 1;
            int w = listW - (maxScroll() > 0 ? 5 : 0);
            switch (mode) {
                case "sell" -> drawSellRow(g, sellRows.get(scroll + r), listX, y, w, hover);
                case "buyback" -> drawBackRow(g, backRows.get(scroll + r), listX, y, w, hover);
                default -> drawRow(g, shown.get(scroll + r), listX, y, w, hover, shown.get(scroll + r) == selected);
            }
        }
        if (total == 0) {
            String empty = switch (mode) {
                case "sell" -> "Your bag and pouch are empty.";
                case "buyback" -> "Nothing sold yet.";
                default -> "Nothing for sale here.";
            };
            g.drawString(font, empty, listX + 6, listY + 6, HudStyle.MUTED, false);
        }
        if (maxScroll() > 0) {
            int bx = listX + listW - 3;
            g.fill(bx, listY, bx + 3, listY + listH, 0xFF0E0C12);
            int th = Math.max(10, listH * rows / total);
            int ty = listY + (listH - th) * scroll / maxScroll();
            g.fill(bx, ty, bx + 3, ty + th, HudStyle.TRIM_LIGHT);
        }

        // Detail.
        switch (mode) {
            case "sell" -> drawSellDetail(g);
            case "buyback" -> drawBackDetail(g);
            default -> drawDetail(g);
        }

        // Footer: the same key hints as every screen.
        List<String> hints = new ArrayList<>(List.of("Esc", "Close"));
        if (Nav.canBack()) hints.addAll(List.of("Backspace", "Back"));
        hints.addAll(List.of("Up/Down", "Choose"));
        if (mode.equals("buy")) hints.addAll(List.of("Enter", "Buy"));
        HudStyle.keyHints(g, font, left + 8, top + panelH - HudStyle.FOOTER_H + 3, left + panelW - 8, hints.toArray(new String[0]));
    }

    private void rowBase(GuiGraphics g, int x, int y, int w, boolean hover, boolean sel) {
        HudStyle.row(g, x, y, w, ROW_H - 1, sel, hover);
    }

    /** Right-aligned coin amount; returns where it starts. */
    private int coinTag(GuiGraphics g, String text, int x, int y, int w, int color) {
        int pw = font.width(text);
        int px = x + w - 4 - pw;
        HudArt.icon(g, "coin", px - 11, y + 3, 9);
        g.drawString(font, text, px, y + 4, color, false);
        return px;
    }

    /** The second, smaller-meaning line of a row: same size as the name (never shrunk), secondary colour. */
    private void rowSub(GuiGraphics g, String text, int x, int y, int w, int color) {
        g.drawString(font, HudStyle.fit(font, text, w), x, y + 13, color, false);
    }

    private void drawSellRow(GuiGraphics g, SellRow it, int x, int y, int w, boolean hover) {
        rowBase(g, x, y, w, hover, it == selSell);
        boolean buys = it.each() >= 0;
        g.renderItem(it.stack(), x + 4, y + 3);
        g.renderItemDecorations(font, it.stack(), x + 4, y + 3, PouchScreen.compact(it.count()));
        int textEnd = x + w - 4;
        if (buys) {
            long whole = (long) Math.floor(it.value() + 1e-9);
            textEnd = coinTag(g, whole == 0 ? "<1" : String.valueOf(whole), x, y, w, HudStyle.GOLD) - 14;
        }
        int tx = x + 24;
        int textW = textEnd - tx;
        g.drawString(font, HudStyle.fit(font, it.stack().getHoverName().getString(), textW), tx, y + 3, buys ? rarityColor(it.stack()) : HudStyle.DISABLED, false);
        String sub = buys ? it.eachText() + (it.junk() ? ", junk" : "") + (it.pouch() > 0 ? ", " + PouchScreen.compact(it.pouch()) + " in pouch" : "") : it.why();
        rowSub(g, sub, tx, y, x + w - 4 - tx, buys ? HudStyle.MUTED : HudStyle.BAD);
    }

    private void drawBackRow(GuiGraphics g, BackRow it, int x, int y, int w, boolean hover) {
        rowBase(g, x, y, w, hover, it == selBack);
        g.renderItem(it.stack(), x + 4, y + 3);
        g.renderItemDecorations(font, it.stack(), x + 4, y + 3, PouchScreen.compact(it.count()));
        boolean afford = ClientState.spendable() >= it.cost();
        int px = coinTag(g, String.valueOf(it.cost()), x, y, w, afford ? HudStyle.GOLD : HudStyle.BAD);
        int tx = x + 24;
        g.drawString(font, HudStyle.fit(font, it.name(), px - 14 - tx), tx, y + 3, HudStyle.TEXT, false);
        rowSub(g, "x" + it.count() + (it.index() == 0 ? ", latest sale" : ""), tx, y, x + w - 4 - tx, HudStyle.MUTED);
    }

    /** Detail pane frame. */
    private void detailPane(GuiGraphics g) {
        int y = listY;
        g.fill(detailX - 1, y - 1, detailX + detailW + 1, detailBottom() + 1, HudStyle.OUTLINE);
        g.fill(detailX, y, detailX + detailW, detailBottom(), HudStyle.PANE);
    }

    /** Bottom of the detail pane's text: above its buttons. */
    private int detailBottom() {
        return contentBottom() - 22;
    }

    /** Detail pane with the big icon and name; returns the y to write under it. */
    private int detailHead(GuiGraphics g, ItemStack stack, String name, String line) {
        detailPane(g);
        int x = detailX;
        int y = listY;
        int w = detailW;
        g.pose().pushPose();
        g.pose().translate(x + 6, y + 6, 0);
        g.pose().scale(2f, 2f, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
        int nx = x + 44;
        List<FormattedCharSequence> lines = font.split(Component.literal(name), x + w - 6 - nx);
        int ny = y + 7;
        for (int i = 0; i < lines.size() && i < 2; i++) {
            g.drawString(font, lines.get(i), nx, ny, rarityColor(stack), false);
            ny += 11;
        }
        g.drawString(font, HudStyle.fit(font, line, x + w - 6 - nx), nx, Math.max(ny, y + 19), HudStyle.MUTED, false);
        return Math.max(ny + 11, y + 42);
    }

    /** A "label .... value" line in the detail pane. */
    private int fact(GuiGraphics g, String label, String value, int cy, int color) {
        int vx = detailX + detailW - 6 - font.width(value);
        g.drawString(font, HudStyle.fit(font, label, vx - 8 - detailX - 6), detailX + 6, cy, HudStyle.TEXT, false);
        g.drawString(font, value, vx, cy, color, false);
        return cy + 12;
    }

    /** Wrapped text in the detail pane; stops at {@code bottom}. */
    private int para(GuiGraphics g, String text, int cy, int bottom, int color) {
        for (FormattedCharSequence part : font.split(Component.literal(text), detailW - 12)) {
            if (cy + 9 > bottom) break;
            g.drawString(font, part, detailX + 6, cy, color, false);
            cy += 11;
        }
        return cy;
    }

    private void drawSellDetail(GuiGraphics g) {
        if (selSell == null) {
            detailPane(g);
            return;
        }
        SellRow it = selSell;
        int cy = detailHead(g, it.stack(), it.stack().getHoverName().getString(), kind(it.stack()));
        int bottom = detailBottom() - 2;
        if (it.bag() > 0) cy = fact(g, "In your bag", PouchScreen.compact(it.bag()), cy, HudStyle.TEXT);
        if (it.pouch() > 0) cy = fact(g, "In your pouch", PouchScreen.compact(it.pouch()), cy, HudStyle.TEXT);
        if (it.each() < 0) {
            para(g, it.why() + ".", cy + 4, bottom, HudStyle.BAD);
            return;
        }
        cy = fact(g, "Price each", it.eachText(), cy, HudStyle.GOLD);
        long stackN = it.bag() > 0 ? Math.min(it.bag(), it.stack().getMaxStackSize()) : Math.min(it.pouch(), it.stack().getMaxStackSize());
        cy = fact(g, "One stack (" + stackN + ")", coinsText(stackN * it.each()), cy, HudStyle.GOLD);
        cy = fact(g, "All " + PouchScreen.compact(it.count()), coinsText(it.value()), cy, HudStyle.GOLD);
        if (it.junk()) cy = para(g, "Junk: Sell junk takes this too. It never touches your hotbar.", cy + 4, bottom, HudStyle.MUTED);
        if (it.each() > 0 && it.each() < 1) para(g, "Fractions of a coin are kept as change for your next sale.", cy + 2, bottom, HudStyle.MUTED);
    }

    private void drawBackDetail(GuiGraphics g) {
        if (selBack == null) {
            detailPane(g);
            return;
        }
        BackRow it = selBack;
        int cy = detailHead(g, it.stack(), it.name(), "Sold, x" + it.count());
        long have = ClientState.spendable();
        cy = fact(g, "Costs", it.cost() + (it.cost() == 1 ? " coin" : " coins"), cy, HudStyle.GOLD);
        cy = fact(g, "You have", have + " coins", cy, have >= it.cost() ? HudStyle.GOOD : HudStyle.BAD);
        para(g, "You pay back exactly what the sale gave you. The list clears when the server restarts.", cy + 4, detailBottom() - 2, HudStyle.MUTED);
    }

    private void drawRow(GuiGraphics g, Item it, int x, int y, int w, boolean hover, boolean sel) {
        boolean afford = ClientState.spendable() >= it.price();
        rowBase(g, x, y, w, hover, sel);
        g.renderItem(it.stack(), x + 4, y + 3);
        g.renderItemDecorations(font, it.stack(), x + 4, y + 3);
        int px = coinTag(g, String.valueOf(it.price()), x, y, w, afford ? HudStyle.GOLD : HudStyle.BAD);
        int tx = x + 24;
        int textW = px - 14 - tx;
        g.drawString(font, HudStyle.fit(font, it.stack().getHoverName().getString(), textW), tx, y + 3, afford ? rarityColor(it.stack()) : HudStyle.MUTED, false);
        rowSub(g, summary(it.stack()), tx, y, x + w - 4 - tx, HudStyle.MUTED);
    }

    private void drawDetail(GuiGraphics g) {
        if (selected == null) {
            detailPane(g);
            return;
        }
        int x = detailX;
        int w = detailW;
        int bottom = detailBottom() - 2;
        ItemStack stack = selected.stack();
        int inner = w - 12;
        int cy = detailHead(g, stack, stack.getHoverName().getString(), kind(stack) + (stack.getCount() > 1 ? ", x" + stack.getCount() : ""));
        int priceY = bottom - 22;

        // Stats compared with what you have on.
        List<String[]> stats = compare(stack);
        for (String[] s : stats) {
            if (cy + 9 > priceY - 4) break;
            cy = fact(g, s[0], s[1], cy, Integer.parseUnsignedInt(s[2], 16));
        }
        if (!stats.isEmpty() && cy + 9 <= priceY - 4) {
            String vs = comparedTo(stack);
            if (!vs.isEmpty()) {
                g.drawString(font, HudStyle.fit(font, vs, inner), x + 6, cy, HudStyle.MUTED, false);
                cy += 11;
            }
            cy += 3;
        }

        // The item's own description (set bonus, effects), without the name line and the vanilla attribute block.
        List<Component> tip = Screen.getTooltipFromItem(Minecraft.getInstance(), stack);
        for (int i = 1; i < tip.size(); i++) {
            String line = tip.get(i).getString();
            // skip blank lines and vanilla's "When in Main Hand: 6 Attack Damage" block: the stats above show it
            if (line.isBlank() || line.startsWith("When ") || line.matches("^\\s*[+-]?\\d.*")) continue;
            for (FormattedCharSequence part : font.split(readable(tip.get(i)), inner)) {
                if (cy + 9 > priceY - 4) break;
                g.drawString(font, part, x + 6, cy, HudStyle.MUTED, false);
                cy += 11;
            }
        }

        // Price and what you can afford.
        long have = ClientState.spendable();
        g.fill(x + 4, priceY - 3, x + w - 4, priceY - 2, HudStyle.BAR_LINE);
        HudArt.icon(g, "coin", x + 6, priceY, 10);
        g.drawString(font, selected.price() + " coins", x + 19, priceY + 1, HudStyle.GOLD, false);
        String status = !atNpc ? "Go to the shopkeeper" : have >= selected.price() ? "You can buy " + Math.min(99, have / Math.max(1, selected.price())) : "Need " + (selected.price() - have) + " more";
        int color = !atNpc ? HudStyle.BAD : have >= selected.price() ? HudStyle.GOOD : HudStyle.BAD;
        g.drawString(font, HudStyle.fit(font, status, inner), x + 6, priceY + 12, color, false);
    }

    /** Tooltip text with its colours made readable on the dark pane (dark grey and blue lore lines fail 4.5:1). */
    private static Component readable(Component line) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        line.visit((style, text) -> {
            net.minecraft.network.chat.TextColor c = style.getColor();
            out.append(Component.literal(text).withStyle(c == null ? style : style.withColor(HudStyle.readableColor(0xFF000000 | c.getValue()) & 0xFFFFFF)));
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return out;
    }

    // ------------------------------------------------------------ item facts

    private static int rarityColor(ItemStack stack) {
        net.minecraft.network.chat.TextColor c = stack.getDisplayName().getStyle().getColor();
        return c == null ? HudStyle.TEXT : HudStyle.readableColor(0xFF000000 | c.getValue());
    }

    private static EquipmentSlot slotFor(ItemStack stack) {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? EquipmentSlot.MAINHAND : p.getEquipmentSlotForItem(stack);
    }

    /** "Sword", "Chestplate", "Bow", "Potion"... */
    private static String kind(ItemStack stack) {
        var item = stack.getItem();
        if (item instanceof ArmorItem a) {
            return switch (a.getEquipmentSlot()) {
                case HEAD -> "Helmet";
                case CHEST -> "Chestplate";
                case LEGS -> "Leggings";
                case FEET -> "Boots";
                default -> "Armor";
            };
        }
        if (item instanceof SwordItem) return "Sword";
        if (item instanceof AxeItem) return "Axe";
        if (item instanceof BowItem) return "Bow";
        if (item instanceof CrossbowItem) return "Crossbow";
        if (item instanceof ShieldItem) return "Shield";
        if (item instanceof DiggerItem) return "Tool";
        if (item instanceof PotionItem) return "Potion";
        if (stack.has(net.minecraft.core.component.DataComponents.FOOD)) return "Food";
        if (item instanceof TieredItem || sum(stack, Attributes.ATTACK_DAMAGE, EquipmentSlot.MAINHAND) > 0) return "Weapon";
        String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getPath();
        if (path.contains("staff") || path.contains("wand")) return "Staff";
        if (path.contains("bow")) return "Bow";
        if (item instanceof net.minecraft.world.item.BlockItem) return path.contains("sapling") || path.contains("seeds") ? "Planting" : "Block";
        if (path.contains("seeds")) return "Planting";
        return "Material";
    }

    /** The short line under the name in the list. */
    private static String summary(ItemStack stack) {
        String kind = kind(stack);
        EquipmentSlot slot = slotFor(stack);
        double dmg = sum(stack, Attributes.ATTACK_DAMAGE, slot);
        double armor = sum(stack, Attributes.ARMOR, slot);
        if (armor > 0) return kind + " · " + fmt(armor) + " armor";
        if (dmg > 0) return kind + " · " + fmt(dmg + 1) + " damage";
        if (stack.getItem() instanceof PotionItem) {
            var contents = stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
            if (contents != null) for (var e : contents.getAllEffects()) return kind + " · " + Component.translatable(e.getDescriptionId()).getString();
        }
        var food = stack.get(net.minecraft.core.component.DataComponents.FOOD);
        if (food != null && food.nutrition() > 0) {
            // no hunger here: food heals a share of max health (qol/NoHunger)
            int pct = Math.round(food.nutrition() * com.dominiontrademarketing.kingdomcore.qol.NoHunger.HEAL_PER_NUTRITION * 100);
            return kind + " · heals " + pct + "%" + (stack.getCount() > 1 ? " · x" + stack.getCount() : "");
        }
        return kind + (stack.getCount() > 1 ? " · x" + stack.getCount() : "");
    }

    /** {label, value, hex colour} rows: this item's stats and the change from what you have equipped. */
    private static List<String[]> compare(ItemStack stack) {
        List<String[]> out = new ArrayList<>();
        EquipmentSlot slot = slotFor(stack);
        LocalPlayer p = Minecraft.getInstance().player;
        ItemStack worn = p == null ? ItemStack.EMPTY : p.getItemBySlot(slot);
        boolean weapon = slot == EquipmentSlot.MAINHAND;
        stat(out, "Damage", stack, worn, Attributes.ATTACK_DAMAGE, slot, weapon ? 1 : 0, true);
        stat(out, "Attack speed", stack, worn, Attributes.ATTACK_SPEED, slot, weapon ? 4 : 0, true);
        stat(out, "Armor", stack, worn, Attributes.ARMOR, slot, 0, false);
        stat(out, "Toughness", stack, worn, Attributes.ARMOR_TOUGHNESS, slot, 0, false);
        stat(out, "Max health", stack, worn, Attributes.MAX_HEALTH, slot, 0, false);
        stat(out, "Speed", stack, worn, Attributes.MOVEMENT_SPEED, slot, 0, false);
        return out;
    }

    private static void stat(List<String[]> out, String label, ItemStack stack, ItemStack worn, Holder<Attribute> attr, EquipmentSlot slot, double base, boolean onlyIfAny) {
        double mine = sum(stack, attr, slot);
        if (mine == 0) return;
        double theirs = worn.isEmpty() ? 0 : sum(worn, attr, slot);
        double diff = mine - theirs;
        String value = fmt(mine + base);
        String color = "FFF0ECE4";
        if (Math.abs(diff) > 0.001) {
            value += diff > 0 ? "  (+" + fmt(diff) + ")" : "  (" + fmt(diff) + ")";
            color = diff > 0 ? "FF8FE08F" : "FFFF7A6A";
        }
        out.add(new String[] {label, value, color});
    }

    /** "vs your Iron Sword" / "vs nothing equipped". */
    private static String comparedTo(ItemStack stack) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return "";
        ItemStack worn = p.getItemBySlot(slotFor(stack));
        return worn.isEmpty() ? "Compared with: nothing equipped" : "Compared with your " + worn.getHoverName().getString();
    }

    private static double sum(ItemStack stack, Holder<Attribute> attr, EquipmentSlot slot) {
        double total = 0;
        ItemAttributeModifiers mods = stack.getOrDefault(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        for (ItemAttributeModifiers.Entry e : mods.modifiers()) {
            if (!e.attribute().equals(attr) || !e.slot().test(slot)) continue;
            if (e.modifier().operation() == AttributeModifier.Operation.ADD_VALUE) total += e.modifier().amount();
        }
        return total;
    }

    private static String fmt(double v) {
        return Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    // ------------------------------------------------------------ input

    /** Middle of the first row in the list (used by the CI play test to pick an item like a player). */
    double[] firstItemCenter() {
        return new double[] {listX + listW / 2.0, listY + ROW_H / 2.0};
    }

    /** Middle of a category tab ("Wood", "Food"...), or null if there is none (CI play test). */
    double[] categoryTabCenter(String name) {
        Button b = categoryTabs.get(name);
        return b == null ? null : new double[] {b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0};
    }

    /** The item on the selected buy row, or empty (CI play test). */
    ItemStack selectedStack() {
        return selected == null ? ItemStack.EMPTY : selected.stack();
    }

    /** Middle of a Buy / Sell / Buyback tab, or null if this shop has none (CI play test). */
    double[] modeTabCenter(String m) {
        Button b = modeTabs.get(m);
        return b == null ? null : new double[] {b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0};
    }

    /** Middle of the visible sell row for this item id, or null (CI play test). */
    double[] sellRowCenter(String itemId) {
        for (int r = 0; r < visibleRows() && scroll + r < sellRows.size(); r++) {
            SellRow row = sellRows.get(scroll + r);
            if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(row.stack().getItem()).toString().equals(itemId)) {
                return new double[] {listX + listW / 2.0, listY + r * ROW_H + ROW_H / 2.0};
            }
        }
        return null;
    }

    double[] sellAllButtonCenter() {
        return sellAll == null ? null : new double[] {sellAll.getX() + sellAll.getWidth() / 2.0, sellAll.getY() + sellAll.getHeight() / 2.0};
    }

    double[] buyBackButtonCenter() {
        return buyBack == null ? null : new double[] {buyBack.getX() + buyBack.getWidth() / 2.0, buyBack.getY() + buyBack.getHeight() / 2.0};
    }

    String mode() {
        return mode;
    }

    String shopId() {
        return shopId;
    }

    /** Middle of the Buy button (used by the CI play test). */
    double[] buyButtonCenter() {
        return new double[] {buyOne.getX() + buyOne.getWidth() / 2.0, buyOne.getY() + buyOne.getHeight() / 2.0};
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0) return false;
        List<Item> shown = shown();
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + visibleRows() * ROW_H) {
            int i = scroll + (int) ((mouseY - listY) / ROW_H);
            if (i < rowCount()) {
                switch (mode) {
                    case "sell" -> selSell = sellRows.get(i);
                    case "buyback" -> selBack = backRows.get(i);
                    default -> selected = shown.get(i);
                }
                updateButtons();
                Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.4f));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Mth.clamp(scroll - (int) Math.signum(scrollY), 0, maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        List<Item> shown = shown();
        int at = selected == null ? -1 : shown.indexOf(selected);
        if (!mode.equals("buy") && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN || key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP)) {
            boolean sell = mode.equals("sell");
            int n = rowCount();
            if (n == 0) return true;
            int cur = sell ? sellRows.indexOf(selSell) : backRows.indexOf(selBack);
            cur = Mth.clamp(cur + (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN ? 1 : -1), 0, n - 1);
            if (sell) selSell = sellRows.get(cur);
            else selBack = backRows.get(cur);
            if (cur < scroll) scroll = cur;
            if (cur >= scroll + visibleRows()) scroll = cur - visibleRows() + 1;
            updateButtons();
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN || key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP) {
            if (shown.isEmpty()) return true;
            at = Mth.clamp(at + (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN ? 1 : -1), 0, shown.size() - 1);
            selected = shown.get(at);
            if (at < scroll) scroll = at;
            if (at >= scroll + visibleRows()) scroll = at - visibleRows() + 1;
            updateButtons();
            return true;
        }
        if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && buyOne != null && buyOne.active) {
            buy(1);
            return true;
        }
        return super.keyPressed(key, scan, mods);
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
