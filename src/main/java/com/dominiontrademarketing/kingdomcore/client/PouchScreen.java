package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client only: the loot pouch (P, or the Pouch button in the inventory). Top: a grid of everything in the pouch with
 * counts; click takes a stack, shift-click takes all, right-click takes one. Bottom: the player's own inventory; click
 * a stack to put it in, shift-click to put in every stack of that item (after Hypixel SkyBlock's sacks and backpack
 * mods: both sides on one screen, one click each way). Buttons: Stash (all loot and junk in one go), auto-collect,
 * junk blocks and the item magnet. The search box in the header narrows the pouch grid to the items whose name matches;
 * just start typing to use it.
 */
public class PouchScreen extends Screen implements LayoutCheck {
    private static final int CELL = 20;
    private static final int SLOT = 18;
    /** Height of the inventory part: label, three rows, a gap, the hotbar. */
    private static final int INV_H = 11 + 3 * SLOT + 4 + SLOT;

    private JsonObject data;
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int cols;
    private int rows;
    private int scroll;
    private final List<JsonObject> items = new ArrayList<>();
    /** The items the grid shows: all of them, or the ones the search matches. */
    private final List<JsonObject> shown = new ArrayList<>();
    private String search = "";
    private EditBox searchBox;
    private Button stash;
    private int stashCount = -1;

    public PouchScreen(JsonObject data) {
        super(Component.literal("Loot Pouch"));
        this.data = data;
        readItems();
    }

    /** New contents from the server while the screen is open: keeps the scroll position. */
    void update(JsonObject data) {
        this.data = data;
        readItems();
        boolean typing = searchBox != null && searchBox.isFocused();
        rebuildWidgets();
        if (typing && searchBox != null) setFocused(searchBox);
    }

    private void readItems() {
        items.clear();
        if (data.has("items")) for (JsonElement e : data.getAsJsonArray("items")) items.add(e.getAsJsonObject());
        refilter();
    }

    /** Fills {@link #shown}: every word typed has to be in the item's name (or its id), in any order. */
    private void refilter() {
        shown.clear();
        String[] words = search.trim().toLowerCase(Locale.ROOT).split("\\s+");
        for (JsonObject it : items) {
            String id = ClientState.str(it, "id");
            String text = (ClientState.icon(id).getHoverName().getString() + " " + id.replace('_', ' ')).toLowerCase(Locale.ROOT);
            boolean match = true;
            for (String w : words) if (!text.contains(w)) match = false;
            if (match) shown.add(it);
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    private String countText() {
        long total = data.has("total") ? data.get("total").getAsLong() : 0;
        return compact(total) + (total == 1 ? " item" : " items");
    }

    @Override
    protected void init() {
        panelW = Math.min(270, width - 12);
        int inset = KingdomMenu.inset(this);
        // title 28, pouch grid, hint 12, inventory, gap 6, buttons 20, bottom 6
        int fixed = 28 + 12 + INV_H + 6 + 20 + 6;
        panelH = Math.min(fixed + 6 * CELL, height - inset - 12);
        left = (width - panelW) / 2;
        top = inset + (height - inset - panelH) / 2;
        cols = Math.max(1, (panelW - 16) / CELL);
        rows = Math.max(1, (panelH - fixed) / CELL);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));

        // search box in the header, between the title and the item count
        searchBox = null;
        int sx = left + 28 + font.width("Loot Pouch") + 8;
        int sw = left + panelW - 8 - font.width(countText()) - 6 - sx;
        if (sw >= 40) {
            EditBox box = new EditBox(font, sx, top + 6, sw, 14, Component.literal("Search the pouch"));
            box.setHint(Component.literal("Search").withColor(HudStyle.DISABLED & 0xFFFFFF));
            box.setMaxLength(32);
            box.setValue(search);
            box.setResponder(s -> {
                search = s;
                scroll = 0;
                refilter();
            });
            searchBox = addRenderableWidget(box);
        }

        int by = top + panelH - 26;
        int gap = 4;
        int inner = panelW - 16 - 3 * gap;
        int wStash = inner * 31 / 100;
        int wToggle = (inner - wStash) / 3;
        int bx = left + 8;
        Button dep = UiButton.builder(Component.literal("Stash"), b -> command("kingdom pouch deposit")).bounds(bx, by, wStash, 20).build();
        stash = dep;
        stashCount = -1;
        refreshStash();
        dep.setTooltip(Tooltip.create(Component.literal("Put all loot (mob drops, ores, boss materials) and junk blocks "
                + "(cobblestone, dirt, gravel, seeds...) in the pouch in one go. Junk in your hotbar stays, so you can keep building.")));
        addRenderableWidget(dep);
        bx += wStash + gap;
        boolean auto = ClientState.bool(data, "auto");
        Button autoB = UiButton.builder(Component.literal("Auto: " + (auto ? "§aOn" : "§cOff")), b -> command("kingdom pouch auto " + !auto))
                .bounds(bx, by, wToggle, 20).build();
        autoB.setTooltip(Tooltip.create(Component.literal(auto
                ? "Loot goes straight in the pouch when you pick it up. Click to turn off."
                : "Picked-up items go in your inventory as normal. Click to turn on.")));
        addRenderableWidget(autoB);
        bx += wToggle + gap;
        boolean junk = ClientState.bool(data, "junk");
        Button junkB = UiButton.builder(Component.literal("Junk: " + (junk && auto ? "§aOn" : "§cOff")), b -> command("kingdom pouch junk " + !junk))
                .bounds(bx, by, wToggle, 20).build();
        junkB.setTooltip(Tooltip.create(Component.literal((junk
                ? "Cobblestone, dirt, gravel, sand, seeds and other junk blocks go in the pouch too when you pick them up. Click to turn off."
                : "Junk blocks go in your inventory as normal. Click to collect them in the pouch too.")
                + (auto ? "" : " (Needs Auto on.)"))));
        addRenderableWidget(junkB);
        bx += wToggle + gap;
        boolean magnet = ClientState.bool(data, "magnet");
        Button mag = UiButton.builder(Component.literal("Magnet: " + (magnet ? "§aOn" : "§cOff")), b -> command("kingdom magnet " + !magnet))
                .bounds(bx, by, left + panelW - 8 - bx, 20).build();
        mag.setTooltip(Tooltip.create(Component.literal(magnet
                ? "Loot within 6 blocks drifts to you. Things other players throw stay put. Click to turn off."
                : "Loot stays where it falls. Click to turn on.")));
        addRenderableWidget(mag);
    }

    /** The Stash count follows the live inventory (items moved by hand while the screen is open count too). */
    private void refreshStash() {
        if (stash == null) return;
        Minecraft mc = Minecraft.getInstance();
        int n = 0;
        if (mc.player != null) {
            var inv = mc.player.getInventory();
            for (int i = 0; i < inv.items.size(); i++) {
                if (com.dominiontrademarketing.kingdomcore.qol.Pouch.stashes(inv, i)) n += inv.items.get(i).getCount();
            }
        }
        if (n == stashCount) return;
        stashCount = n;
        stash.setMessage(Component.literal(n > 0 ? "Stash (" + compact(n) + ")" : "Stash"));
        stash.active = n > 0;
    }

    @Override
    public void tick() {
        super.tick();
        refreshStash();
    }

    private static void command(String cmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand(cmd);
    }

    private int maxScroll() {
        if (cols <= 0) return 0; // before the first init()
        int needRows = (shown.size() + cols - 1) / cols;
        return Math.max(0, needRows - rows);
    }

    private int gridX() {
        return left + (panelW - cols * CELL) / 2;
    }

    private int gridY() {
        return top + 28;
    }

    private int invX() {
        return left + (panelW - 9 * SLOT) / 2;
    }

    /** Top of the inventory label; the rows start 11 below. */
    private int invY() {
        return gridY() + rows * CELL + 12;
    }

    /** Screen position of inventory slot {@code i} (0-8 hotbar at the bottom, 9-35 the three rows above). */
    private int[] invPos(int i) {
        int x = invX();
        int y = invY() + 11;
        if (i < 9) return new int[] {x + i * SLOT, y + 3 * SLOT + 4};
        int k = i - 9;
        return new int[] {x + (k % 9) * SLOT, y + (k / 9) * SLOT};
    }

    /** The inventory slot under the mouse, or -1. */
    private int invSlotAt(double mx, double my) {
        for (int i = 0; i < 36; i++) {
            int[] p = invPos(i);
            if (mx >= p[0] && mx < p[0] + SLOT && my >= p[1] && my < p[1] + SLOT) return i;
        }
        return -1;
    }

    private static List<ItemStack> inventory() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? List.of() : mc.player.getInventory().items;
    }

    /** Client copy of Pouch.fits: any plain stackable item. */
    static boolean fits(ItemStack stack) {
        return !stack.isEmpty() && stack.getMaxStackSize() > 1 && stack.getComponentsPatch().isEmpty()
                && !stack.is(com.dominiontrademarketing.kingdomcore.qol.Pouch.NEVER);
    }

    /** The item under the mouse, or -1. */
    private int indexAt(double mx, double my) {
        int gx = gridX();
        int gy = gridY();
        if (mx < gx || my < gy || mx >= gx + cols * CELL || my >= gy + rows * CELL) return -1;
        int i = ((int) (my - gy) / CELL + scroll) * cols + (int) (mx - gx) / CELL;
        return i < shown.size() ? i : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (searchBox != null && searchBox.isMouseOver(mx, my) && button == 1) {
            // right-click clears, like the search boxes in JEI and the creative inventory
            searchBox.setValue("");
            setFocused(searchBox);
            return true;
        }
        if (super.mouseClicked(mx, my, button)) return true;
        if (searchBox != null && searchBox.isFocused()) setFocused(null);
        int slot = invSlotAt(mx, my);
        if (slot >= 0) {
            List<ItemStack> inv = inventory();
            if (slot < inv.size() && fits(inv.get(slot))) command("kingdom pouch put " + slot + " " + (hasShiftDown() || button == 1));
            return true;
        }
        int i = indexAt(mx, my);
        if (i < 0) return false;
        String id = ClientState.str(shown.get(i), "id");
        int amount = button == 1 ? 1 : hasShiftDown() ? -1 : 0;
        command("kingdom pouch take " + id + " " + amount);
        return true;
    }

    /** Typing anywhere on the screen starts a search: no need to click the box first. */
    @Override
    public boolean charTyped(char c, int modifiers) {
        if (searchBox != null && !searchBox.isFocused() && Character.isLetterOrDigit(c)) setFocused(searchBox);
        return super.charTyped(c, modifiers);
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
        String count = countText();
        g.drawString(font, count, left + panelW - 8 - font.width(count), top + 9, HudStyle.MUTED, true);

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
            if (i >= shown.size()) break;
            JsonObject it = shown.get(i);
            int x = gx + (k % cols) * CELL + 2;
            int y = gy + (k / cols) * CELL + 2;
            ItemStack stack = ClientState.icon(ClientState.str(it, "id"));
            if (i == hover) g.fill(x - 1, y - 1, x + 17, y + 17, 0x60FFFFFF);
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y, compact(it.get("count").getAsLong()));
        }
        if (shown.isEmpty()) {
            String[] lines = items.isEmpty()
                    ? new String[] {"Your pouch is empty. Loot goes in here when you pick it up,", "or click items in your inventory below.",
                            "Nothing in it is lost when you die."}
                    : new String[] {"Nothing in your pouch matches \"" + search.trim() + "\".", "Right-click the search box to clear it."};
            int shown = Math.min(lines.length, Math.max(1, (rows * CELL - 4) / 11));
            for (int i = 0; i < shown; i++) {
                g.drawCenteredString(font, Panels.fit(font, lines[i], panelW - 16), left + panelW / 2, gy + 4 + i * 11, i == 0 ? 0xFFE0E0E0 : 0xFF909090);
            }
        }
        String hint = Panels.fit(font, "Click: take a stack · Shift: all · Right: one", panelW - 16);
        if (maxScroll() > 0) {
            String more = (scroll + 1) + "/" + (maxScroll() + 1) + " ↕";
            g.drawString(font, more, left + panelW - 8 - font.width(more), gy + rows * CELL + 1, HudStyle.MUTED, false);
            hint = Panels.fit(font, "Click: take a stack · Shift: all · Right: one", panelW - 22 - font.width(more));
        }
        g.drawString(font, hint, left + 8, gy + rows * CELL + 1, HudStyle.DISABLED, false);

        // the player's inventory: click to put in
        int iy = invY();
        g.fill(left + 6, iy - 1, left + panelW - 6, iy, 0x60E0B040);
        g.drawString(font, Panels.fit(font, "Inventory · click: put in · Shift: all of that item", panelW - 16), left + 8, iy + 2, HudStyle.MUTED, false);
        List<ItemStack> inv = inventory();
        int invHover = invSlotAt(mouseX, mouseY);
        for (int i = 0; i < 36 && i < inv.size(); i++) {
            int[] p = invPos(i);
            Panels.slot(g, p[0] + 1, p[1] + 1, SLOT - 2, 0xFF3A3020, 0xFF16141A);
            ItemStack st = inv.get(i);
            if (st.isEmpty()) continue;
            boolean ok = fits(st);
            if (i == invHover && ok) g.fill(p[0] + 1, p[1] + 1, p[0] + SLOT - 1, p[1] + SLOT - 1, 0x60FFFFFF);
            g.renderItem(st, p[0] + 1, p[1] + 1);
            g.renderItemDecorations(font, st, p[0] + 1, p[1] + 1);
            if (!ok) g.fill(RenderType.guiOverlay(), p[0] + 1, p[1] + 1, p[0] + SLOT - 1, p[1] + SLOT - 1, 0xA0101014);
        }
        if (invHover >= 0 && invHover < inv.size() && !inv.get(invHover).isEmpty()) {
            ItemStack st = inv.get(invHover);
            List<Component> tip = new ArrayList<>();
            tip.add(st.getHoverName());
            if (fits(st)) {
                tip.add(Component.literal("§7Click: put this stack in the pouch"));
                tip.add(Component.literal("§7Shift-click: put in every " + st.getHoverName().getString()));
            } else {
                tip.add(Component.literal(st.getMaxStackSize() <= 1 ? "§8Tools, weapons and armour stay in your inventory"
                        : "§8Named or enchanted items stay in your inventory"));
            }
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
        if (hover >= 0) {
            JsonObject it = shown.get(hover);
            ItemStack stack = ClientState.icon(ClientState.str(it, "id"));
            List<Component> tip = new ArrayList<>();
            tip.add(stack.getHoverName());
            tip.add(Component.literal("§7" + it.get("count").getAsLong() + " in the pouch"));
            tip.add(Component.literal("§8Click: take a stack · Shift: take all · Right-click: take one"));
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
    }

    /** Screen centre of inventory slot {@code i}, for the agent play test to click. */
    public int[] slotCentre(int i) {
        int[] p = invPos(i);
        return new int[] {p[0] + SLOT / 2, p[1] + SLOT / 2};
    }

    /** How many of an item the screen shows (the agent play test reads it). */
    public long count(String itemId) {
        for (JsonObject it : items) if (ClientState.str(it, "id").equals(itemId)) return it.get("count").getAsLong();
        return 0;
    }

    /** Types {@code text} in the search box (the agent play test uses it). */
    public void search(String text) {
        if (searchBox != null) searchBox.setValue(text);
    }

    /** The ids of the items the grid shows right now, after the search (the agent play test reads it). */
    public List<String> shownIds() {
        List<String> ids = new ArrayList<>();
        for (JsonObject it : shown) ids.add(ClientState.str(it, "id"));
        return ids;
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
