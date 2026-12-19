package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.ItemLore;

/**
 * Client only: shared pieces of the storage screens (personal Vault and clan storage): the Vault / Pouch / Clan
 * storage tabs in the header, our own buttons, full item stacks from the server, and the stat comparison
 * (Diablo 4 / WoW style: each stat with its change against what you wear, green better, red worse).
 */
final class StorageUi {
    private StorageUi() {}

    // ------------------------------------------------------------ header tabs

    // the pouch has its own tab in the Kingdom menu, right beside the Vault
    static final String[][] TABS = {{"Vault", "kingdom vault"}, {"Clan storage", "kingdom clan storage"}};

    /** Adds the header's tab buttons from {@code x}; returns the x after the last one. */
    static int addTabs(java.util.function.Consumer<AbstractWidget> add, net.minecraft.client.gui.screens.Screen screen, int x, int y, String current) {
        Font font = Minecraft.getInstance().font;
        for (String[] t : TABS) {
            int w = font.width(t[0]) + 12;
            boolean sel = t[0].equals(current);
            add.accept(new Btn(x, y, w, 14, t[0], sel, () -> {
                if (sel) return;
                Nav.leaving(screen);
                command(t[1]);
            }).tab(sel));
            x += w + 3;
        }
        return x;
    }

    static void command(String cmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand(cmd);
    }

    // ------------------------------------------------------------ buttons in the shared look

    static final class Btn extends AbstractWidget {
        private final Runnable action;
        private final boolean primary;
        private boolean tab;
        private boolean selected;

        Btn(int x, int y, int w, int h, String label, boolean primary, Runnable action) {
            super(x, y, w, h, Component.literal(label));
            this.primary = primary;
            this.action = action;
        }

        Btn tab(boolean selected) {
            this.tab = true;
            this.selected = selected;
            return this;
        }

        void label(String text) {
            setMessage(Component.literal(text));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            if (tab) {
                HudStyle.row(g, x, y, w, h, selected, isHovered());
                String t = HudStyle.fit(font, getMessage().getString(), w - 6);
                g.drawString(font, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2, selected ? HudStyle.GOLD : isHovered() ? HudStyle.TEXT : HudStyle.MUTED, false);
                return;
            }
            HudStyle.button(g, font, getMessage().getString(), x, y, w, h, primary, isHovered(), active);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            action.run();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }

    // ------------------------------------------------------------ items

    /** The full stack the server sent (name, roll, lore), or just the item's icon when it can't be read. */
    static ItemStack decode(JsonObject o) {
        String nbt = ClientState.str(o, "nbt");
        if (!nbt.isEmpty()) {
            try {
                Minecraft mc = Minecraft.getInstance();
                HolderLookup.Provider reg = mc.level != null ? mc.level.registryAccess() : RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
                var s = ItemStack.parse(reg, TagParser.parseTag(nbt));
                if (s.isPresent()) return s.get();
            } catch (Exception ignored) {
                // fall back to the plain icon
            }
        }
        ItemStack icon = ClientState.icon(ClientState.str(o, "id"));
        return icon;
    }

    /** The name's colour (weapon roll rarity or item rarity), for slot borders. */
    static int rarityColor(ItemStack s) {
        Component name = s.getHoverName();
        int c = colorOf(name, 0);
        if (c != 0) return c;
        Integer v = s.getRarity().color().getColor();
        return v == null ? HudStyle.TEXT : readable(v);
    }

    /**
     * A text colour made readable on the dark panel (4.5:1 or better): dark colours such as vanilla blue or dark green
     * are mixed toward white until they pass.
     */
    static int readable(int rgb) {
        int c = rgb & 0xFFFFFF;
        double panel = Readability.luminance(0x16141A);
        for (int i = 0; i < 10; i++) {
            if ((Readability.luminance(c) + 0.05) / (panel + 0.05) >= 4.6) break;
            int r = (c >> 16) & 255, gr = (c >> 8) & 255, b = c & 255;
            c = ((r + (255 - r) / 4) << 16) | ((gr + (255 - gr) / 4) << 8) | (b + (255 - b) / 4);
        }
        return 0xFF000000 | c;
    }

    /** The colour a component is drawn in (its own style, else its first part's), readable on the panel. */
    static int colorOf(Component c, int fallback) {
        TextColor col = c.getStyle().getColor();
        if (col == null) for (Component part : c.getSiblings()) if ((col = part.getStyle().getColor()) != null) break;
        return col == null ? fallback : readable(col.getValue());
    }

    /** Lore lines (a rolled weapon's perks and element). */
    static List<Component> lore(ItemStack s) {
        ItemLore l = s.get(DataComponents.LORE);
        return l == null ? List.of() : l.lines();
    }

    /** Client copy of Pouch.fits: plain stackable items (what clan storage and the pouch take). */
    static boolean fitsPouch(ItemStack stack) {
        return !stack.isEmpty() && stack.getMaxStackSize() > 1 && stack.getComponentsPatch().isEmpty()
                && !stack.is(com.dominiontrademarketing.kingdomcore.qol.Pouch.NEVER);
    }

    // ------------------------------------------------------------ comparing

    /** Where an item is worn or held. */
    static EquipmentSlot slotOf(ItemStack s) {
        if (s.getItem() instanceof ArmorItem a) return a.getEquipmentSlot();
        if (s.getItem() instanceof ShieldItem) return EquipmentSlot.OFFHAND;
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null ? mc.player.getEquipmentSlotForItem(s) : EquipmentSlot.MAINHAND;
    }

    /** What the player wears or holds that {@code s} would replace: the armour piece, the shield, or the held weapon (else the first in the hotbar). */
    static ItemStack equippedFor(ItemStack s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return ItemStack.EMPTY;
        EquipmentSlot slot = slotOf(s);
        if (slot != EquipmentSlot.MAINHAND) return mc.player.getItemBySlot(slot);
        boolean weapon = WeaponRolls.isWeapon(s);
        ItemStack held = mc.player.getMainHandItem();
        if (!weapon) return held.getItem().getClass() == s.getItem().getClass() ? held : ItemStack.EMPTY;
        if (WeaponRolls.isWeapon(held)) return held;
        for (int i = 0; i < 9; i++) {
            ItemStack h = mc.player.getInventory().getItem(i);
            if (WeaponRolls.isWeapon(h)) return h;
        }
        return ItemStack.EMPTY;
    }

    /** Whose numbers the Vault shows: this player's class family and top gear tier (same as item tooltips). */
    static com.dominiontrademarketing.kingdomcore.gear.ItemStats.Viewer viewer() {
        return new com.dominiontrademarketing.kingdomcore.gear.ItemStats.Viewer(ClientState.family(), Math.max(1, ClientState.gearTier()));
    }

    /** One stat line: name, value, and the change against the worn item (NaN when there's nothing to compare). */
    record Stat(String name, double value, double change, boolean percent) {}

    /** The item's stats for the slot it goes in, named, with a weapon roll's damage bonus. */
    static Map<String, double[]> stats(ItemStack s) {
        Map<String, double[]> out = new LinkedHashMap<>();
        if (s.isEmpty()) return out;
        EquipmentSlot slot = slotOf(s);
        boolean[] dmg = {false};
        s.getAttributeModifiers().forEach(slot, (Holder<Attribute> attr, AttributeModifier mod) -> {
            boolean pct = mod.operation() != AttributeModifier.Operation.ADD_VALUE;
            String name = Component.translatable(attr.value().getDescriptionId()).getString();
            double v = mod.amount() * (pct ? 100 : 1);
            double[] cur = out.computeIfAbsent(name + (pct ? " %" : ""), k -> new double[] {0, pct ? 1 : 0});
            cur[0] += v;
            if (!pct && attr.value() == Attributes.ATTACK_DAMAGE.value()) dmg[0] = true;
            if (!pct && attr.value() == Attributes.ATTACK_SPEED.value() && cur[0] == v) cur[0] += 4.0; // shown like the vanilla tooltip
        });
        if (dmg[0]) {
            for (Map.Entry<String, double[]> e : out.entrySet()) {
                if (e.getKey().equals(Component.translatable(Attributes.ATTACK_DAMAGE.value().getDescriptionId()).getString())) e.getValue()[0] += 1.0;
            }
        }
        com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll roll = WeaponRolls.roll(s);
        if (roll != null && roll.damage() != 0) out.put("Roll damage %", new double[] {roll.damage() * 100, 1});
        return out;
    }

    /** The stat lines of {@code s}, each with its change against {@code worn} (worn-only stats show as losses). */
    static List<Stat> compare(ItemStack s, ItemStack worn) {
        Map<String, double[]> a = stats(s);
        Map<String, double[]> b = worn.isEmpty() ? Map.of() : stats(worn);
        List<Stat> out = new ArrayList<>();
        for (Map.Entry<String, double[]> e : a.entrySet()) {
            double[] other = b.get(e.getKey());
            double change = worn.isEmpty() ? Double.NaN : e.getValue()[0] - (other == null ? 0 : other[0]);
            out.add(new Stat(label(e.getKey()), e.getValue()[0], change, e.getValue()[1] > 0));
        }
        for (Map.Entry<String, double[]> e : b.entrySet()) {
            if (a.containsKey(e.getKey())) continue;
            out.add(new Stat(label(e.getKey()), 0, -e.getValue()[0], e.getValue()[1] > 0));
        }
        return out;
    }

    private static String label(String key) {
        return key.endsWith(" %") ? key.substring(0, key.length() - 2) : key;
    }

    /** "7.5", "12%" */
    static String num(double v, boolean percent) {
        String t = Math.abs(v - Math.rint(v)) < 0.05 ? Long.toString(Math.round(v)) : String.format(java.util.Locale.ROOT, "%.1f", v);
        return t + (percent ? "%" : "");
    }

    /** "+1.5", "-2", "" for no change */
    static String delta(double v, boolean percent) {
        if (Double.isNaN(v) || Math.abs(v) < 0.05) return "";
        return (v > 0 ? "+" : "-") + num(Math.abs(v), percent);
    }

    /** Lower attack speed is still "slower", so every stat counts higher = better (as in the vanilla tooltip). */
    static int deltaColor(double v) {
        return v > 0 ? HudStyle.GOOD : HudStyle.BAD;
    }

    /** 950, 1.2k, 34k */
    static String compact(long n) {
        if (n < 1000) return Long.toString(n);
        if (n < 10_000) return String.format(java.util.Locale.ROOT, "%.1fk", n / 1000.0).replace(".0k", "k");
        if (n < 1_000_000) return (n / 1000) + "k";
        return String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0).replace(".0M", "M");
    }
}
