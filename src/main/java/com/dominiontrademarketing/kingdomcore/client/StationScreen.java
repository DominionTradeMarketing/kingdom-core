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
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: a kingdom crafting station (Forge, Apothecary, Enchanter's Altar, theme workshop).
 * One row per recipe: what it makes, what it takes (red when short), and Make / Make 5 buttons.
 * Enchanter's Altars also get a Socket tab to put a rune into the gear in your main hand.
 * The server checks everything and sends a fresh screen after each craft.
 */
public class StationScreen extends Screen implements LayoutCheck {
    private static final int ROW_H = 26;
    private static final String SOCKET = "§dSocket";

    private record Row(JsonObject json, ItemStack output, List<ItemStack> inputs, List<Integer> need, List<Integer> have) {}

    private final JsonObject data;
    private final int uid;
    private final List<Row> rows = new ArrayList<>();
    private final List<String> categories = new ArrayList<>();
    private String category = "";
    private int scroll;
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int listTop;
    private int visible;

    public StationScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.uid = ClientState.integer(data, "uid");
        Set<String> cats = new LinkedHashSet<>();
        for (JsonElement e : data.getAsJsonArray("recipes")) {
            JsonObject o = e.getAsJsonObject();
            ItemStack out = ShopItems.stack(ClientState.str(o, "item"), ClientState.integer(o, "count"), ClientState.str(o, "potion"));
            List<ItemStack> in = new ArrayList<>();
            List<Integer> need = new ArrayList<>();
            List<Integer> have = new ArrayList<>();
            for (JsonElement x : o.getAsJsonArray("inputs")) {
                JsonObject xi = x.getAsJsonObject();
                in.add(ShopItems.stack(ClientState.str(xi, "item"), 1, ""));
                need.add(ClientState.integer(xi, "count"));
                have.add(ClientState.integer(xi, "have"));
            }
            rows.add(new Row(o, out, in, need, have));
            String cat = ClientState.str(o, "category");
            if (!cat.isEmpty()) cats.add(cat);
        }
        categories.addAll(cats);
        if (data.has("runes")) categories.add(SOCKET);
        if (!categories.isEmpty()) category = categories.get(0);
    }

    private List<Row> shown() {
        if (category.isEmpty()) return rows;
        return rows.stream().filter(r -> ClientState.str(r.json(), "category").equals(category)).toList();
    }

    private void run(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.connection.sendCommand(command);
        mc.player.connection.sendCommand("kingdom clan module " + uid + " use");
    }

    @Override
    protected void init() {
        panelW = Math.min(380, width - 12);
        panelH = Math.min(260, height - 12);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        int tx = left + 10;
        int tabY = top + 32;
        if (categories.size() > 1) {
            for (String cat : categories) {
                int w = font.width(cat.replace("§d", "")) + 12;
                addRenderableWidget(UiButton.builder(Component.literal((cat.equals(category) ? "§6" : "") + cat), b -> {
                    category = cat;
                    scroll = 0;
                    rebuildWidgets();
                }).bounds(tx, tabY, w, 16).build());
                tx += w + 3;
            }
            listTop = tabY + 22;
        } else {
            listTop = tabY;
        }
        visible = Math.max(1, (top + panelH - 26 - listTop) / ROW_H);
        addRenderableWidget(UiButton.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + panelW - 60, top + panelH - 22, 52, 16).build());
        if (category.equals(SOCKET)) {
            initSocket();
            return;
        }
        List<Row> shown = shown();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, shown.size() - visible)));
        for (int i = scroll; i < shown.size() && i < scroll + visible; i++) {
            Row r = shown.get(i);
            int y = listTop + (i - scroll) * ROW_H;
            String id = ClientState.str(r.json(), "id");
            String locked = ClientState.str(r.json(), "locked");
            int max = ClientState.integer(r.json(), "max");
            Button one = UiButton.builder(Component.literal("Make"), b -> run("kingdom clan module " + uid + " craft " + id))
                    .bounds(left + panelW - 100, y + 4, 44, 16)
                    .tooltip(Tooltip.create(Component.literal(!locked.isEmpty() ? locked : max < 1 ? "Not enough materials (your inventory plus the clan stock)." : "Make it once.")))
                    .build();
            one.active = locked.isEmpty() && max >= 1;
            addRenderableWidget(one);
            Button five = UiButton.builder(Component.literal("x5"), b -> run("kingdom clan module " + uid + " craft " + id + " 5"))
                    .bounds(left + panelW - 52, y + 4, 34, 16).build();
            five.active = locked.isEmpty() && max >= 5;
            addRenderableWidget(five);
        }
    }

    private void initSocket() {
        int y = listTop + 24;
        int i = 0;
        for (JsonElement e : data.getAsJsonArray("runes")) {
            JsonObject o = e.getAsJsonObject();
            String problem = ClientState.str(o, "problem");
            String rune = ClientState.str(o, "id");
            Button b = UiButton.builder(Component.literal("Socket"), btn -> run("kingdom clan module " + uid + " socket " + rune))
                    .bounds(left + panelW - 70, y + i * ROW_H + 4, 52, 16)
                    .tooltip(Tooltip.create(Component.literal(problem.isEmpty() ? "Put this rune into the item in your main hand. It stays there for good." : problem)))
                    .build();
            b.active = problem.isEmpty();
            addRenderableWidget(b);
            i++;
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
        g.renderItem(ClientState.icon("minecraft:anvil"), left + 10, top + 7);
        g.drawString(font, title, left + 32, top + 11, 0xFFFFD84A, true);
        String hint = "Uses your inventory + clan stock";
        g.drawString(font, hint, left + panelW - 10 - font.width(hint), top + 11, HudStyle.MUTED, true);
        g.fill(left + 10, top + 26, left + panelW - 10, top + 27, 0x80E0B040);
        if (category.equals(SOCKET)) {
            renderSocket(g, mouseX, mouseY);
            return;
        }
        List<Row> shown = shown();
        List<Component> tip = null;
        for (int i = scroll; i < shown.size() && i < scroll + visible; i++) {
            Row r = shown.get(i);
            int y = listTop + (i - scroll) * ROW_H;
            String locked = ClientState.str(r.json(), "locked");
            Panels.slot(g, left + 10, y + 2, 20, 0xFF5A4A2A, 0xCC101018);
            g.renderItem(r.output(), left + 12, y + 4);
            g.renderItemDecorations(font, r.output(), left + 12, y + 4);
            g.drawString(font, font.plainSubstrByWidth(r.output().getHoverName().getString(), 120), left + 36, y + 3, locked.isEmpty() ? HudStyle.TEXT : HudStyle.DISABLED, true);
            String sub = !locked.isEmpty() ? "§c" + locked : ClientState.str(r.json(), "about");
            g.drawString(font, font.plainSubstrByWidth(sub, 120), left + 36, y + 14, HudStyle.MUTED, false);
            int ix = left + 162;
            for (int k = 0; k < r.inputs().size(); k++) {
                ItemStack in = r.inputs().get(k);
                int need = r.need().get(k), have = r.have().get(k);
                g.renderItem(in, ix, y + 2);
                String n = String.valueOf(need);
                g.drawString(font, n, ix + 17 - font.width(n), y + 12, have >= need ? HudStyle.TEXT : HudStyle.BAD, true);
                if (mouseX >= ix && mouseX < ix + 16 && mouseY >= y + 2 && mouseY < y + 18) {
                    tip = new ArrayList<>(Screen.getTooltipFromItem(Minecraft.getInstance(), in));
                    tip.add(Component.literal((have >= need ? "§a" : "§c") + "You have " + have + " (inventory + clan stock), need " + need));
                }
                ix += 22;
            }
            if (mouseX >= left + 12 && mouseX < left + 28 && mouseY >= y + 4 && mouseY < y + 20) {
                tip = new ArrayList<>(Screen.getTooltipFromItem(Minecraft.getInstance(), r.output()));
            }
        }
        if (shown.size() > visible) {
            g.drawString(font, "Scroll for more", left + 10, top + panelH - 18, HudStyle.MUTED, true);
        }
        if (tip != null) g.renderTooltip(font, tip, Optional.empty(), mouseX, mouseY);
    }

    private void renderSocket(GuiGraphics g, int mouseX, int mouseY) {
        String held = ClientState.str(data, "held");
        String heldRune = ClientState.str(data, "heldRune");
        String line = held.isEmpty() ? "§cHold a weapon, tool or armor piece in your main hand, then reopen."
                : "In your hand: §f" + held + (heldRune.isEmpty() ? " §7(no rune yet)" : " §d(" + heldRune + ")");
        g.drawString(font, line, left + 10, listTop + 4, HudStyle.MUTED, true);
        int i = 0;
        var runes = data.getAsJsonArray("runes");
        if (runes.isEmpty()) {
            g.drawString(font, "You aren't carrying any runes. Make them in the Runes tab.", left + 10, listTop + 28, HudStyle.MUTED, false);
        }
        for (JsonElement e : runes) {
            JsonObject o = e.getAsJsonObject();
            int y = listTop + 24 + i * ROW_H;
            ItemStack s = ShopItems.stack(ClientState.str(o, "item"), ClientState.integer(o, "count"), "");
            g.renderItem(s, left + 12, y + 4);
            g.renderItemDecorations(font, s, left + 12, y + 4);
            g.drawString(font, s.getHoverName().getString(), left + 36, y + 4, HudStyle.TEXT, true);
            g.drawString(font, ClientState.str(o, "about"), left + 36, y + 14, HudStyle.WHERE, false);
            i++;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, shown().size() - visible);
        int before = scroll;
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
        if (scroll != before) rebuildWidgets();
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
