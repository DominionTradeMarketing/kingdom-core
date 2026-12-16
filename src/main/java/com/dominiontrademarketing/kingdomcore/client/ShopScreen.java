package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.shop.ShopItems;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: a coin shop. Category tabs on top, then a grid of items with prices.
 * Click buys one, shift-click buys five. The server checks coins and distance.
 */
public class ShopScreen extends Screen implements LayoutCheck {
    private static final int CELL_W = 44;
    private static final int CELL_H = 36;

    private record Item(int index, ItemStack stack, int price, String category) {}

    private final JsonObject data;
    private final String shopId;
    private final boolean atNpc;
    private final List<Item> items = new ArrayList<>();
    private final List<String> categories = new ArrayList<>();
    private String category = "";
    private int scroll;
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int gridX;
    private int greetingLines = 1;
    private int gridY;
    private int cols;
    private int visibleRows;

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
    }

    private List<Item> shown() {
        if (category.isEmpty()) return items;
        return items.stream().filter(it -> it.category().equals(category)).toList();
    }

    @Override
    protected void init() {
        panelW = Math.min(360, width - 12);
        panelH = Math.min(250, height - 12);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        // the shopkeeper's line wraps onto a second line if it's long; tabs and shelves move down to make room
        greetingLines = Math.max(1, Math.min(2, font.split(Component.literal(ClientState.str(data, "greeting")), panelW - 20).size()));
        int tabY = top + 34 + 10 * greetingLines;
        int tx = left + 10;
        if (categories.size() > 1) {
            List<String> tabs = new ArrayList<>();
            tabs.add("");
            tabs.addAll(categories);
            for (String cat : tabs) {
                String label = cat.isEmpty() ? "All" : cat;
                int w = font.width(label) + 12;
                Button b = Button.builder(Component.literal((cat.equals(category) ? "§6" : "") + label), btn -> {
                    category = cat;
                    scroll = 0;
                    rebuildWidgets();
                }).bounds(tx, tabY, w, 16).build();
                addRenderableWidget(b);
                tx += w + 3;
            }
            gridY = tabY + 22;
        } else {
            gridY = tabY;
        }
        gridX = left + 10;
        cols = Math.max(1, (panelW - 20) / CELL_W);
        visibleRows = Math.max(1, (top + panelH - 22 - gridY) / CELL_H);
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + panelW - 60, top + panelH - 22, 52, 16).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.renderItem(ClientState.icon("minecraft:emerald"), left + 10, top + 9);
        g.drawString(font, title, left + 32, top + 13, 0xFFFFD84A, true);
        String coins = ClientState.coins() + " coins";
        g.drawString(font, coins, left + panelW - 10 - font.width(coins), top + 13, 0xFFFFD84A, true);
        g.fill(left + 10, top + 28, left + panelW - 10, top + 29, 0x80E0B040);
        String greeting = ClientState.str(data, "greeting");
        if (!atNpc) {
            g.drawString(font, "Stand next to the " + ClientState.str(data, "npcTitle") + " to buy.", left + 10, top + 32, 0xFFFF7070, true);
        } else if (!greeting.isEmpty()) {
            var lines = font.split(Component.literal(greeting), panelW - 20);
            for (int i = 0; i < lines.size() && i < greetingLines; i++) {
                boolean last = i == greetingLines - 1 && lines.size() > greetingLines;
                if (last) {
                    // more than two lines: end the second one with "..."
                    StringBuilder rest = new StringBuilder();
                    for (int k = i; k < lines.size(); k++) {
                        lines.get(k).accept((idx, style, cp) -> { rest.appendCodePoint(cp); return true; });
                        rest.append(' ');
                    }
                    g.drawString(font, Panels.fit(font, rest.toString().trim(), panelW - 20), left + 10, top + 32 + 10 * i, 0xFFB0B0B0, true);
                } else {
                    g.drawString(font, lines.get(i), left + 10, top + 32 + 10 * i, 0xFFB0B0B0, true);
                }
            }
        }

        List<Item> shown = shown();
        Item hovered = null;
        for (int i = scroll * cols; i < shown.size() && i < (scroll + visibleRows) * cols; i++) {
            Item it = shown.get(i);
            int r = i / cols - scroll;
            int c = i % cols;
            int x = gridX + c * CELL_W;
            int y = gridY + r * CELL_H;
            boolean hover = mouseX >= x && mouseX < x + CELL_W - 4 && mouseY >= y && mouseY < y + CELL_H - 4;
            boolean afford = ClientState.coins() >= it.price();
            Panels.slot(g, x + (CELL_W - 4 - 20) / 2, y + 1, 20, hover ? 0xFFFFD84A : 0xFF5A4A2A, 0xCC101018);
            int ix = x + (CELL_W - 4 - 16) / 2;
            g.renderItem(it.stack(), ix, y + 3);
            g.renderItemDecorations(font, it.stack(), ix, y + 3);
            String price = it.price() + "c";
            g.drawString(font, price, x + (CELL_W - 4 - font.width(price)) / 2, y + 24, afford ? 0xFFFFD84A : 0xFFFF7070, true);
            if (hover) hovered = it;
        }
        int rows = (shown.size() + cols - 1) / cols;
        if (rows > visibleRows) {
            String more = "Scroll for more (" + (scroll + 1) + "/" + (rows - visibleRows + 1) + ")";
            g.drawString(font, more, left + 10, top + panelH - 18, 0xFF909090, true);
        }
        if (hovered != null) {
            List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(Minecraft.getInstance(), hovered.stack()));
            lines.add(Component.literal("§ePrice: " + hovered.price() + " coins" + (hovered.stack().getCount() > 1 ? " for " + hovered.stack().getCount() : "")));
            lines.add(Component.literal(atNpc ? "§7Click: buy  •  Shift-click: buy 5" : "§cStand next to the shopkeeper to buy"));
            g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
        }
    }

    /** Middle of the first item on the shelf, where a player would click to buy it (used by the CI play test). */
    double[] firstItemCenter() {
        return new double[] {gridX + (CELL_W - 4) / 2.0, gridY + (CELL_H - 4) / 2.0};
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0 || !atNpc) return false;
        List<Item> shown = shown();
        for (int i = scroll * cols; i < shown.size() && i < (scroll + visibleRows) * cols; i++) {
            int r = i / cols - scroll;
            int c = i % cols;
            int x = gridX + c * CELL_W;
            int y = gridY + r * CELL_H;
            if (mouseX >= x && mouseX < x + CELL_W - 4 && mouseY >= y && mouseY < y + CELL_H - 4) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    int times = hasShiftDown() ? 5 : 1;
                    mc.player.connection.sendCommand("kingdom shop buy " + shopId + " " + shown.get(i).index() + (times > 1 ? " " + times : ""));
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int rows = (shown().size() + cols - 1) / cols;
        int max = Math.max(0, rows - visibleRows);
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
        return true;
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
