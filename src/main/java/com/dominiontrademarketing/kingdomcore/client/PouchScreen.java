package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client only: the loot pouch (P, or the bundle button in the inventory). A grid of everything in the pouch with
 * counts. Click takes a stack, shift-click takes all, right-click takes one. Buttons: put everything that fits from
 * the inventory in, and turn auto-collect and the item magnet on or off.
 */
public class PouchScreen extends Screen implements LayoutCheck {
    private static final int CELL = 20;

    private JsonObject data;
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int cols;
    private int rows;
    private int scroll;
    private final List<JsonObject> items = new ArrayList<>();

    public PouchScreen(JsonObject data) {
        super(Component.literal("Loot Pouch"));
        this.data = data;
        readItems();
    }

    /** New contents from the server while the screen is open: keeps the scroll position. */
    void update(JsonObject data) {
        this.data = data;
        readItems();
        rebuildWidgets();
    }

    private void readItems() {
        items.clear();
        if (data.has("items")) for (JsonElement e : data.getAsJsonArray("items")) items.add(e.getAsJsonObject());
    }

    @Override
    protected void init() {
        panelW = Math.min(260, width - 12);
        int inset = KingdomMenu.inset(this);
        panelH = Math.min(220, height - inset - 12);
        left = (width - panelW) / 2;
        top = inset + (height - inset - panelH) / 2;
        cols = Math.max(1, (panelW - 16) / CELL);
        rows = Math.max(1, (panelH - 30 - 34) / CELL);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));

        int by = top + panelH - 26;
        int gap = 4;
        int w1 = (panelW - 16 - 2 * gap) * 32 / 100;
        int w2 = (panelW - 16 - 2 * gap) * 36 / 100;
        int w3 = panelW - 16 - 2 * gap - w1 - w2;
        int bx = left + 8;
        int deposit = ClientState.integer(data, "deposit");
        Button dep = Button.builder(Component.literal(deposit > 0 ? "Put in (" + deposit + ")" : "Put in"), b -> command("kingdom pouch deposit"))
                .bounds(bx, by, w1, 20).build();
        dep.active = deposit > 0;
        dep.setTooltip(Tooltip.create(Component.literal("Move every mob drop, ore and boss material from your inventory into the pouch.")));
        addRenderableWidget(dep);
        boolean auto = ClientState.bool(data, "auto");
        Button autoB = Button.builder(Component.literal("Auto-collect: " + (auto ? "§aOn" : "§cOff")), b -> command("kingdom pouch auto " + !auto))
                .bounds(bx + w1 + gap, by, w2, 20).build();
        autoB.setTooltip(Tooltip.create(Component.literal(auto
                ? "Mob drops, ores and boss materials go straight in the pouch when you pick them up. Click to turn off."
                : "Picked-up items go in your inventory as normal. Click to turn on.")));
        addRenderableWidget(autoB);
        boolean magnet = ClientState.bool(data, "magnet");
        Button mag = Button.builder(Component.literal("Magnet: " + (magnet ? "§aOn" : "§cOff")), b -> command("kingdom magnet " + !magnet))
                .bounds(bx + w1 + w2 + 2 * gap, by, w3, 20).build();
        mag.setTooltip(Tooltip.create(Component.literal(magnet
                ? "Loot within 6 blocks drifts to you. Things other players throw stay put. Click to turn off."
                : "Loot stays where it falls. Click to turn on.")));
        addRenderableWidget(mag);
    }

    private static void command(String cmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand(cmd);
    }

    private int maxScroll() {
        int needRows = (items.size() + cols - 1) / cols;
        return Math.max(0, needRows - rows);
    }

    private int gridX() {
        return left + (panelW - cols * CELL) / 2;
    }

    private int gridY() {
        return top + 30;
    }

    /** The item under the mouse, or -1. */
    private int indexAt(double mx, double my) {
        int gx = gridX();
        int gy = gridY();
        if (mx < gx || my < gy || mx >= gx + cols * CELL || my >= gy + rows * CELL) return -1;
        int i = ((int) (my - gy) / CELL + scroll) * cols + (int) (mx - gx) / CELL;
        return i < items.size() ? i : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int i = indexAt(mx, my);
        if (i < 0) return false;
        String id = ClientState.str(items.get(i), "id");
        int amount = button == 1 ? 1 : hasShiftDown() ? -1 : 0;
        command("kingdom pouch take " + id + " " + amount);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(dy)));
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
        g.fill(left + 6, top + 24, left + panelW - 6, top + 25, 0x60E0B040);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.renderItem(new ItemStack(Items.BUNDLE), left + 8, top + 5);
        g.drawString(font, "Loot Pouch", left + 28, top + 9, 0xFFFFD84A, true);
        long total = data.has("total") ? data.get("total").getAsLong() : 0;
        String count = compact(total) + (total == 1 ? " item" : " items");
        g.drawString(font, count, left + panelW - 8 - font.width(count), top + 9, 0xFFB0B0B0, true);

        int gx = gridX();
        int gy = gridY();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Panels.slot(g, gx + c * CELL + 1, gy + r * CELL + 1, CELL - 2, 0xFF3A3020, 0xFF16141A);
            }
        }
        int hover = indexAt(mouseX, mouseY);
        for (int k = 0; k < rows * cols; k++) {
            int i = scroll * cols + k;
            if (i >= items.size()) break;
            JsonObject it = items.get(i);
            int x = gx + (k % cols) * CELL + 2;
            int y = gy + (k / cols) * CELL + 2;
            ItemStack stack = ClientState.icon(ClientState.str(it, "id"));
            if (i == hover) g.fill(x - 1, y - 1, x + 17, y + 17, 0x60FFFFFF);
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y, compact(it.get("count").getAsLong()));
        }
        if (items.isEmpty()) {
            String[] lines = {"Your pouch is empty.", "Mob drops, ores and boss materials", "go in here when you pick them up.", "Nothing in it is lost when you die."};
            for (int i = 0; i < lines.length; i++) {
                g.drawCenteredString(font, lines[i], left + panelW / 2, gy + 20 + i * 11, i == 0 ? 0xFFE0E0E0 : 0xFF909090);
            }
        }
        if (maxScroll() > 0) {
            String more = "Scroll for more (" + (scroll + 1) + "/" + (maxScroll() + 1) + ")";
            g.drawString(font, more, left + panelW - 8 - font.width(more), gy + rows * CELL + 1, 0xFF707070, false);
        }
        if (hover >= 0) {
            JsonObject it = items.get(hover);
            ItemStack stack = ClientState.icon(ClientState.str(it, "id"));
            List<Component> tip = new ArrayList<>();
            tip.add(stack.getHoverName());
            tip.add(Component.literal("§7" + it.get("count").getAsLong() + " in the pouch"));
            tip.add(Component.literal("§8Click: take a stack · Shift: take all · Right-click: take one"));
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
    }

    /** How many of an item the screen shows (the agent play test reads it). */
    public long count(String itemId) {
        for (JsonObject it : items) if (ClientState.str(it, "id").equals(itemId)) return it.get("count").getAsLong();
        return 0;
    }

    /** 950, 1.2k, 34k, 1.5M */
    static String compact(long n) {
        if (n < 1000) return Long.toString(n);
        if (n < 10_000) return String.format(java.util.Locale.ROOT, "%.1fk", n / 1000.0).replace(".0k", "k");
        if (n < 1_000_000) return (n / 1000) + "k";
        return String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0).replace(".0M", "M");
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
