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
 */
public class ShopScreen extends Screen implements LayoutCheck {
    private static final int ROW_H = 22;
    private static final int TAB_H = 14;

    private record Item(int index, ItemStack stack, int price, String category) {}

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
    }

    private List<Item> shown() {
        if (category.isEmpty()) return items;
        return items.stream().filter(it -> it.category().equals(category)).toList();
    }

    @Override
    protected void init() {
        panelW = Math.min(420, width - 12);
        panelH = Math.min(260, height - 12);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        detailW = Math.max(130, panelW * 2 / 5);
        listX = left + 8;
        listW = panelW - detailW - 22;
        detailX = listX + listW + 8;

        int y = top + 34;
        if (categories.size() > 1) {
            List<String> tabs = new ArrayList<>();
            tabs.add("");
            tabs.addAll(categories);
            int tx = listX;
            for (String cat : tabs) {
                String label = cat.isEmpty() ? "All" : cat;
                int w = font.width(label) + 8;
                if (tx + w > listX + listW) {
                    tx = listX;
                    y += TAB_H + 2;
                }
                Button b = Button.builder(Component.literal((cat.equals(category) ? "§6" : "") + label), btn -> {
                    category = cat;
                    scroll = 0;
                    List<Item> shown = shown();
                    if (selected == null || !shown.contains(selected)) selected = shown.isEmpty() ? null : shown.get(0);
                    rebuildWidgets();
                }).bounds(tx, y, w, TAB_H).build();
                addRenderableWidget(b);
                tx += w + 2;
            }
            y += TAB_H + 4;
        }
        listY = y;
        listH = top + panelH - 8 - listY;
        scroll = Mth.clamp(scroll, 0, maxScroll());

        int by = top + panelH - 26;
        int bw = (detailW - 16 - 4) / 2;
        buyOne = addRenderableWidget(Button.builder(Component.literal("Buy"), b -> buy(1))
                .bounds(detailX + 8, by, bw, 18).build());
        buyFive = addRenderableWidget(Button.builder(Component.literal("Buy 5"), b -> buy(5))
                .bounds(detailX + 8 + bw + 4, by, bw, 18).build());
        updateButtons();
    }

    private void updateButtons() {
        if (buyOne == null) return;
        boolean can = selected != null && atNpc;
        buyOne.active = can && ClientState.coins() >= selected.price();
        buyFive.active = can && ClientState.coins() >= selected.price() * 5L;
        buyOne.setMessage(Component.literal(selected == null ? "Buy" : "Buy  " + selected.price() + "c"));
        buyFive.setMessage(Component.literal(selected == null ? "Buy 5" : "Buy 5  " + selected.price() * 5 + "c"));
    }

    private int visibleRows() {
        return Math.max(1, listH / ROW_H);
    }

    private int maxScroll() {
        return Math.max(0, shown().size() - visibleRows());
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
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // Header: shop name, shopkeeper's line, your coins.
        g.renderItem(ClientState.icon("minecraft:emerald"), left + 8, top + 7);
        g.drawString(font, title, left + 28, top + 7, 0xFFFFD84A, true);
        String coins = ClientState.coins() + " coins";
        HudArt.icon(g, "coin", left + panelW - 20 - font.width(coins), top + 6, 10);
        g.drawString(font, coins, left + panelW - 8 - font.width(coins), top + 7, 0xFFFFD84A, true);
        String sub = atNpc ? ClientState.str(data, "greeting") : "Stand next to the " + ClientState.str(data, "npcTitle") + " to buy.";
        g.drawString(font, Panels.fit(font, sub, panelW - 40), left + 28, top + 18, atNpc ? 0xFF9A9AA8 : 0xFFFF7070, false);
        g.fill(left + 8, top + 30, left + panelW - 8, top + 31, 0x60E0B040);

        // List.
        List<Item> shown = shown();
        int rows = visibleRows();
        g.fill(listX - 1, listY - 1, listX + listW + 1, listY + listH + 1, 0x40000000);
        for (int r = 0; r < rows && scroll + r < shown.size(); r++) {
            Item it = shown.get(scroll + r);
            int y = listY + r * ROW_H;
            boolean hover = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + ROW_H - 1;
            drawRow(g, it, listX, y, listW - (maxScroll() > 0 ? 5 : 0), hover, it == selected);
        }
        if (shown.isEmpty()) g.drawString(font, "Nothing for sale here.", listX + 6, listY + 6, 0xFF909090, false);
        if (maxScroll() > 0) {
            int bx = listX + listW - 3;
            g.fill(bx, listY, bx + 3, listY + listH, 0x60000000);
            int th = Math.max(10, listH * rows / shown.size());
            int ty = listY + (listH - th) * scroll / maxScroll();
            g.fill(bx, ty, bx + 3, ty + th, 0xFFE0B040);
        }

        // Detail.
        drawDetail(g);
    }

    private void drawRow(GuiGraphics g, Item it, int x, int y, int w, boolean hover, boolean sel) {
        boolean afford = ClientState.coins() >= it.price();
        int bg = sel ? 0xFF3A3020 : hover ? 0xFF2E2C36 : 0xFF22212A;
        g.fill(x, y, x + w, y + ROW_H - 1, bg);
        if (sel) {
            g.fill(x, y, x + 2, y + ROW_H - 1, 0xFFE0B040);
        }
        g.renderItem(it.stack(), x + 4, y + 2);
        g.renderItemDecorations(font, it.stack(), x + 4, y + 2);
        String price = String.valueOf(it.price());
        int pw = font.width(price);
        int px = x + w - 4 - pw;
        HudArt.icon(g, "coin", px - 11, y + 2, 9);
        g.drawString(font, price, px, y + 3, afford ? 0xFFFFD84A : 0xFF8A7A5A, false);
        int tx = x + 24;
        int textW = px - 14 - tx;
        int nameColor = afford ? rarityColor(it.stack()) : 0xFF9A9AA0;
        g.drawString(font, Panels.fit(font, it.stack().getHoverName().getString(), textW), tx, y + 3, nameColor, false);
        g.pose().pushPose();
        g.pose().translate(tx, y + 13, 0);
        g.pose().scale(0.8f, 0.8f, 1);
        g.drawString(font, Panels.fit(font, summary(it.stack()), (int) (textW / 0.8f)), 0, 0, 0xFF8A8A98, false);
        g.pose().popPose();
    }

    private void drawDetail(GuiGraphics g) {
        int x = detailX;
        int y = top + 34;
        int w = detailW;
        int bottom = top + panelH - 30;
        g.fill(x, y, x + w, bottom, 0x50000000);
        g.fill(x, y, x + w, y + 1, 0x60E0B040);
        if (selected == null) return;
        ItemStack stack = selected.stack();
        int inner = w - 12;
        // Big icon and name.
        g.pose().pushPose();
        g.pose().translate(x + 6, y + 5, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
        int nx = x + 34;
        List<FormattedCharSequence> name = font.split(Component.literal(stack.getHoverName().getString()), x + w - 6 - nx);
        int ny = y + 6;
        for (int i = 0; i < name.size() && i < 2; i++) {
            g.drawString(font, name.get(i), nx, ny, rarityColor(stack), false);
            ny += 10;
        }
        g.drawString(font, Panels.fit(font, kind(stack) + (stack.getCount() > 1 ? " · x" + stack.getCount() : ""), x + w - 6 - nx), nx, Math.max(ny, y + 18), 0xFF9A9AA8, false);
        int cy = y + 34;

        // Stats compared with what you have on.
        List<String[]> stats = compare(stack);
        for (String[] s : stats) {
            if (cy > bottom - 30) break;
            g.drawString(font, s[0], x + 6, cy, 0xFFD8D8E0, false);
            int vx = x + w - 6 - font.width(s[1]);
            g.drawString(font, s[1], vx, cy, Integer.parseUnsignedInt(s[2], 16), false);
            cy += 10;
        }
        if (!stats.isEmpty()) {
            String vs = comparedTo(stack);
            if (!vs.isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(x + 6, cy, 0);
                g.pose().scale(0.8f, 0.8f, 1);
                g.drawString(font, Panels.fit(font, vs, (int) (inner / 0.8f)), 0, 0, 0xFF707080, false);
                g.pose().popPose();
                cy += 9;
            }
            cy += 3;
        }

        // The item's own description (set bonus, effects), without the name line and the vanilla attribute block.
        List<Component> tip = Screen.getTooltipFromItem(Minecraft.getInstance(), stack);
        for (int i = 1; i < tip.size(); i++) {
            String line = tip.get(i).getString();
            // skip blank lines and vanilla's "When in Main Hand: 6 Attack Damage" block: the stats above show it
            if (line.isBlank() || line.startsWith("When ") || line.matches("^\\s*[+-]?\\d.*")) continue;
            for (FormattedCharSequence part : font.split(tip.get(i), inner)) {
                if (cy > bottom - 22) break;
                g.drawString(font, part, x + 6, cy, 0xFFB8B8C8, false);
                cy += 9;
            }
        }

        // Price and what you can afford.
        long have = ClientState.coins();
        int py = bottom - 20;
        g.fill(x + 4, py - 3, x + w - 4, py - 2, 0x40E0B040);
        HudArt.icon(g, "coin", x + 6, py, 10);
        g.drawString(font, selected.price() + " coins", x + 18, py + 1, 0xFFFFD84A, false);
        String status = !atNpc ? "Go to the shopkeeper" : have >= selected.price() ? "You can buy " + Math.min(99, have / Math.max(1, selected.price())) : "Need " + (selected.price() - have) + " more";
        int color = !atNpc ? 0xFFFF7070 : have >= selected.price() ? 0xFF7FD87F : 0xFFFF8A6A;
        g.pose().pushPose();
        g.pose().translate(x + 18, py + 11, 0);
        g.pose().scale(0.8f, 0.8f, 1);
        g.drawString(font, status, 0, 0, color, false);
        g.pose().popPose();
    }

    // ------------------------------------------------------------ item facts

    private static int rarityColor(ItemStack stack) {
        net.minecraft.network.chat.TextColor c = stack.getDisplayName().getStyle().getColor();
        return c == null ? 0xFFFFFFFF : 0xFF000000 | c.getValue();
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
        return "Item";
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
        String color = "FFFFFFFF";
        if (Math.abs(diff) > 0.001) {
            value += diff > 0 ? "  (+" + fmt(diff) + ")" : "  (" + fmt(diff) + ")";
            color = diff > 0 ? "FF7FD87F" : "FFFF7A7A";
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
            if (i < shown.size()) {
                selected = shown.get(i);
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
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN || key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP) {
            if (shown.isEmpty()) return true;
            at = Mth.clamp(at + (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN ? 1 : -1), 0, shown.size() - 1);
            selected = shown.get(at);
            if (at < scroll) scroll = at;
            if (at >= scroll + visibleRows()) scroll = at - visibleRows() + 1;
            updateButtons();
            return true;
        }
        if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && buyOne.active) {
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
