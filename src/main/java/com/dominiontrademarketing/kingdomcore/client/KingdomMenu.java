package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: the Kingdom menu. One key (` by default, rebindable) opens it; every Kingdom screen (profile, quest log, skills,
 * bestiary, town map, Xaero's world map, fast travel, party, kingdom book, guide) gets the same row of tabs across the
 * top, so players move between them with a click instead of remembering J/K/N/P/M/Alt+M/O/I/H (those keys still work).
 * The survival inventory gets a row of the same buttons just above it. Like the tab row of an RPG's game menu.
 */
public final class KingdomMenu {
    /** Height the tab row takes at the top of a tabbed screen; screens start their panel below it. */
    public static final int INSET = 20;
    static final int TAB_H = 18;

    public static final KeyMapping MENU_KEY = new KeyMapping("key.kingdom_core.menu", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_GRAVE_ACCENT, "key.categories.kingdom_core");

    /** A menu tab: its name, icon and the key that opened that screen before (shown on hover). */
    public enum Tab {
        PROFILE("Profile", "minecraft:player_head", ""),
        QUESTS("Quests", "minecraft:writable_book", "key.kingdom_core.quests"),
        BOSSES("Bosses", "minecraft:wither_skeleton_skull", ""),
        SKILLS("Skills", "minecraft:iron_sword", "key.kingdom_core.skills"),
        LEVEL("Level", "minecraft:experience_bottle", ""),
        STRONGER("Stronger", "minecraft:anvil", ""),
        POUCH("Pouch", "minecraft:bundle", "key.kingdom_core.pouch"),
        VAULT("Vault", "minecraft:ender_chest", ""),
        BESTIARY("Bestiary", "minecraft:zombie_head", "key.kingdom_core.open_bestiary"),
        TOWN("Town", "minecraft:filled_map", "key.kingdom_core.town_map"),
        WORLD("World map", "minecraft:compass", ""),
        TRAVEL("Travel", "minecraft:ender_pearl", "key.kingdom_core.fast_travel"),
        MOUNTS("Mounts", "minecraft:saddle", "key.kingdom_core.mount_journal"),
        PARTY("Party", "minecraft:totem_of_undying", "key.kingdom_core.party"),
        KINGDOM("Kingdom", "minecraft:white_banner", "key.kingdom_core.open_kingdom_book"),
        JOURNAL("Journal", "minecraft:written_book", ""),
        GUIDE("Guide", "minecraft:book", "key.kingdom_core.guide");

        final String label;
        final String icon;
        final String key;

        Tab(String label, String icon, String key) {
            this.label = label;
            this.icon = icon;
            this.key = key;
        }
    }

    /** The tab the menu key opens: the one used last (quest log at first). */
    private static Tab last = Tab.QUESTS;

    private KingdomMenu() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(KingdomMenu::onRegisterKeys);
        NeoForge.EVENT_BUS.addListener(KingdomMenu::onClientTick);
        NeoForge.EVENT_BUS.addListener(KingdomMenu::onScreenInit);
        NeoForge.EVENT_BUS.addListener(KingdomMenu::onScreenRender);
        NeoForge.EVENT_BUS.addListener(KingdomMenu::onScreenKey);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(MENU_KEY);
    }

    /** The menu key's name, like "`". */
    public static String keyName() {
        return MENU_KEY.getTranslatedKeyMessage().getString();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        while (MENU_KEY.consumeClick()) {
            if (mc.screen == null) open(last);
        }
    }

    /** The menu key closes the menu again, like the inventory key closes the inventory. */
    private static void onScreenKey(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        if (tabOf(screen) == null || screen.getFocused() instanceof net.minecraft.client.gui.components.EditBox) return;
        if (MENU_KEY.matches(event.getKeyCode(), event.getScanCode())) {
            screen.onClose();
            event.setCanceled(true);
        }
    }

    /** The tab a screen belongs to, or null when it isn't part of the menu (NPC dialogs, shops, the bounty board). */
    public static Tab tabOf(@javax.annotation.Nullable Screen screen) {
        if (screen == null) return null;
        if (screen instanceof QuestLogScreen) return Tab.QUESTS;
        if (screen instanceof BossPathScreen) return Tab.BOSSES;
        if (screen instanceof SkillScreen) return Tab.SKILLS;
        if (screen instanceof PouchScreen) return Tab.POUCH;
        if (screen instanceof VaultScreen) return Tab.VAULT;
        if (screen instanceof ClanStorageScreen) return Tab.KINGDOM;
        if (screen instanceof BestiaryScreen) return Tab.BESTIARY;
        if (screen instanceof TownMapScreen) return Tab.TOWN;
        if (screen instanceof TravelScreen) return Tab.TRAVEL;
        if (screen instanceof KingdomScreen) return Tab.KINGDOM;
        if (screen instanceof DialogScreen d) {
            return switch (d.menuTab()) {
                case "profile" -> Tab.PROFILE;
                case "party" -> Tab.PARTY;
                case "level" -> Tab.LEVEL;
                case "stronger" -> Tab.STRONGER;
                case "mounts" -> Tab.MOUNTS;
                case "guide" -> Tab.GUIDE;
                case "kingdom" -> Tab.KINGDOM;
                case "journal" -> Tab.JOURNAL;
                default -> null;
            };
        }
        if (TravelClient.isXaeroWorldMap(screen)) return Tab.WORLD;
        return null;
    }

    /** {@link #INSET} for screens that get the tab row, else 0. Screens call this in init() to leave room. */
    public static int inset(Screen screen) {
        return tabOf(screen) != null ? INSET : 0;
    }

    /** The tabs shown: the world map only with Xaero's World Map installed. */
    static List<Tab> tabs() {
        List<Tab> out = new ArrayList<>();
        for (Tab t : Tab.values()) {
            if (t == Tab.WORLD && xaeroMapKey() == null) continue;
            out.add(t);
        }
        return out;
    }

    /** Opens a tab. Screens the server builds (bestiary, travel, party, kingdom, guide) arrive a moment later. */
    public static void open(Tab tab) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        last = tab;
        switch (tab) {
            case PROFILE -> mc.player.connection.sendCommand("kingdom profile");
            case QUESTS -> mc.setScreen(new QuestLogScreen());
            case BOSSES -> mc.player.connection.sendCommand("kingdom bosses");
            case SKILLS -> mc.setScreen(new SkillScreen(false));
            case POUCH -> mc.player.connection.sendCommand("kingdom pouch");
            case VAULT -> mc.player.connection.sendCommand("kingdom vault");
            case LEVEL -> mc.player.connection.sendCommand("kingdom level");
            case STRONGER -> mc.player.connection.sendCommand("kingdom stronger");
            case TOWN -> TownMapScreen.open();
            case WORLD -> {
                KeyMapping k = xaeroMapKey();
                mc.setScreen(null);
                if (k != null) KeyMapping.click(k.getKey());
            }
            case BESTIARY -> mc.player.connection.sendCommand("kingdom bestiary");
            case TRAVEL -> TravelClient.open();
            case MOUNTS -> mc.player.connection.sendCommand("kingdom mount journal");
            case PARTY -> mc.player.connection.sendCommand("kingdom party");
            case KINGDOM -> mc.player.connection.sendCommand("kingdom clan book");
            case JOURNAL -> mc.player.connection.sendCommand("kingdom journal");
            case GUIDE -> mc.player.connection.sendCommand("kingdom guide");
        }
    }

    /** Xaero's "open world map" key, found by name so Xaero's isn't needed to build. */
    static KeyMapping xaeroMapKey() {
        KeyMapping any = null;
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            String n = k.getName().toLowerCase(Locale.ROOT);
            if (!n.contains("xaero") || !n.contains("map") || n.contains("minimap")) continue;
            if (k.getDefaultKey().getValue() == GLFW.GLFW_KEY_M) return k;
            if (any == null && (n.contains("world") || n.contains("open"))) any = k;
        }
        return any;
    }

    /** The key that used to open a tab's screen, like "J", or "" if none. */
    static String oldKey(Tab tab) {
        if (tab == Tab.WORLD) {
            KeyMapping k = xaeroMapKey();
            return k == null ? "" : k.getTranslatedKeyMessage().getString();
        }
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (k.getName().equals(tab.key)) return k.isUnbound() ? "" : k.getTranslatedKeyMessage().getString();
        }
        return "";
    }

    // ------------------------------------------------------------ the tab row on Kingdom screens

    private static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (screen instanceof InventoryScreen inv) {
            addInventoryButtons(event, inv);
            return;
        }
        Tab current = tabOf(screen);
        // Xaero's map keeps its own top bar; it only counts as the World map tab.
        if (current == null || current == Tab.WORLD) return;
        last = current;
        for (TabButton b : tabRow(screen.width, current)) event.addListener(b);
    }

    /** The tab row for a screen {@code width} wide: centered, icons only when the window is too narrow for names. */
    static List<TabButton> tabRow(int width, Tab current) {
        List<Tab> tabs = tabs();
        int n = tabs.size();
        var font = Minecraft.getInstance().font;
        int widest = 0;
        for (Tab t : tabs) widest = Math.max(widest, font.width(t.label));
        int withLabels = 22 + widest;
        int tabW = Math.min(withLabels, Math.max(20, (width - 8) / n - 2));
        boolean labels = tabW >= withLabels;
        int total = n * tabW + (n - 1) * 2;
        int x = (width - total) / 2;
        List<TabButton> out = new ArrayList<>();
        for (Tab t : tabs) {
            out.add(new TabButton(x, 1, tabW, TAB_H, t, t == current, labels));
            x += tabW + 2;
        }
        return out;
    }

    /** True for the menu's own tab buttons (the CI layout check lets them sit outside a screen's panel). */
    public static boolean isTab(AbstractWidget w) {
        return w instanceof TabButton;
    }

    /** A tab: an item icon, its name when there's room, a hover tip with its old key, and a gold edge when selected. */
    static final class TabButton extends AbstractWidget {
        final Tab tab;
        final boolean selected;
        final boolean label;

        TabButton(int x, int y, int w, int h, Tab tab, boolean selected, boolean label) {
            super(x, y, w, h, Component.literal(tab.label));
            this.tab = tab;
            this.selected = selected;
            this.label = label;
            String key = oldKey(tab);
            setTooltip(Tooltip.create(Component.literal(tab.label + (key.isEmpty() ? "" : "  (" + key + ")")
                    + "\nMenu key: " + keyName())));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int edge = selected ? 0xFFE0B040 : isHoveredOrFocused() ? 0xFFB09050 : 0xFF6A5230;
            g.fill(x, y, x + w, y + h, edge);
            g.fill(x + 1, y + 1, x + w - 1, y + h - (selected ? 0 : 1), selected ? 0xFF2C2418 : isHoveredOrFocused() ? 0xF0262230 : 0xE0141218);
            if (selected) g.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFFFFD84A);
            var font = Minecraft.getInstance().font;
            int iconX = label ? x + 2 : x + (w - 16) / 2;
            g.renderItem(ClientState.icon(tab.icon), iconX, y + (h - 16) / 2);
            if (label) {
                g.drawString(font, tab.label, x + 20, y + (h - 8) / 2 + 1, selected ? 0xFFFFD84A : 0xFFE0E0E0, true);
            }
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            if (!selected || tab == Tab.WORLD) open(tab);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }

    // ------------------------------------------------------------ the inventory's button row

    /**
     * The same tabs as small icon buttons in a row just above the survival inventory (the right side is where potion
     * effects go, the left where the recipe book opens).
     */
    private static void addInventoryButtons(ScreenEvent.Init.Post event, InventoryScreen inv) {
        List<Tab> tabs = tabs();
        int size = tabs.size() * (INV_BUTTON + 1) - 1 <= 176 ? INV_BUTTON : 16; // 16 still fits an item icon
        for (int i = 0; i < tabs.size(); i++) {
            TabButton b = new TabButton(0, 0, size, size, tabs.get(i), false, false);
            place(inv, b, i, tabs.size());
            event.addListener(b);
        }
    }

    static final int INV_BUTTON = 18;

    private static void place(InventoryScreen inv, TabButton b, int i, int n) {
        int step = b.getWidth() + 1;
        int row = n * step - 1;
        b.setX(inv.getGuiLeft() + (176 - row) / 2 + i * step);
        b.setY(inv.getGuiTop() - b.getHeight() - 2);
        b.visible = b.getY() >= 0;
    }

    /** Keeps the row over the inventory when the recipe book slides it sideways. */
    private static void onScreenRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof InventoryScreen inv)) return;
        List<TabButton> row = new ArrayList<>();
        for (var child : inv.children()) if (child instanceof TabButton b) row.add(b);
        for (int i = 0; i < row.size(); i++) place(inv, row.get(i), i, row.size());
    }
}
