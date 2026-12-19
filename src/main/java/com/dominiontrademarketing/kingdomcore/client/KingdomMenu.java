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
 * bestiary, town map, Xaero's world map, fast travel, mounts, companions, party, kingdom book, guide) gets the same rows of tabs across the
 * top, so players move between them with a click instead of remembering J/K/N/P/M/Alt+M/O/I/H (those keys still work).
 * Six groups on the top row, the current group's screens on a second row. The survival inventory gets the group
 * buttons just above it. Like the tab rows of an RPG's game menu.
 */
public final class KingdomMenu {
    /** Height the tab row takes at the top of a tabbed screen; screens start their panel below it. */
    public static final int INSET = 20;
    static final int TAB_H = 18;

    public static final KeyMapping MENU_KEY = new KeyMapping("key.kingdom_core.menu", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_GRAVE_ACCENT, "key.categories.kingdom_core");

    /**
     * The top row of the menu: six groups, each holding the screens that answer the same kind of question (person
     * 2026-12-18: "do the merges"). Every screen stays; a group with more than one opens a second row of sub-tabs.
     * Journey = am I ready for the next boss (bosses, gear, level, guide); Character = me (skills, profile, pouch,
     * mounts, companions, party); World = getting around; Journal = what I've found (lore, bestiary).
     */
    public enum Group {
        JOURNEY("Journey", "minecraft:wither_skeleton_skull"),
        QUESTS("Quests", "minecraft:writable_book"),
        CHARACTER("Character", "minecraft:player_head"),
        WORLD("World", "minecraft:compass"),
        JOURNAL("Journal", "minecraft:written_book"),
        KINGDOM("Kingdom", "minecraft:white_banner");

        final String label;
        final String icon;

        Group(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    /** A menu screen: its group, name, icon and the key that opened that screen before (shown on hover). In group order. */
    public enum Tab {
        BOSSES(Group.JOURNEY, "Bosses", "minecraft:wither_skeleton_skull", ""),
        STRONGER(Group.JOURNEY, "Gear", "minecraft:anvil", ""),
        LEVEL(Group.JOURNEY, "Level", "minecraft:experience_bottle", ""),
        GUIDE(Group.JOURNEY, "Guide", "minecraft:book", "key.kingdom_core.guide"),
        QUESTS(Group.QUESTS, "Quests", "minecraft:writable_book", "key.kingdom_core.quests"),
        SKILLS(Group.CHARACTER, "Skills", "minecraft:iron_sword", "key.kingdom_core.skills"),
        PROFILE(Group.CHARACTER, "Profile", "minecraft:player_head", ""),
        // "Looks", not "Wardrobe": a longer name pushes the whole row to icons only at GUI scale 4 (play test 2026-12-18)
        WARDROBE(Group.CHARACTER, "Looks", "minecraft:leather_chestplate", ""),
        POUCH(Group.CHARACTER, "Pouch", "minecraft:bundle", "key.kingdom_core.pouch"),
        VAULT(Group.CHARACTER, "Vault", "minecraft:ender_chest", "key.kingdom_core.vault"),
        MOUNTS(Group.CHARACTER, "Mounts", "minecraft:saddle", "key.kingdom_core.mount_journal"),
        COMPANIONS(Group.CHARACTER, "Companions", "minecraft:goat_horn", ""),
        PARTY(Group.CHARACTER, "Party", "minecraft:totem_of_undying", "key.kingdom_core.party"),
        TOWN(Group.WORLD, "Town", "minecraft:filled_map", "key.kingdom_core.town_map"),
        WORLD(Group.WORLD, "World map", "minecraft:compass", ""),
        TRAVEL(Group.WORLD, "Travel", "minecraft:ender_pearl", "key.kingdom_core.fast_travel"),
        JOURNAL(Group.JOURNAL, "Lore", "minecraft:written_book", ""),
        BESTIARY(Group.JOURNAL, "Bestiary", "minecraft:zombie_head", "key.kingdom_core.open_bestiary"),
        KINGDOM(Group.KINGDOM, "Kingdom", "minecraft:white_banner", "key.kingdom_core.open_kingdom_book");

        final Group group;
        final String label;
        final String icon;
        final String key;

        Tab(Group group, String label, String icon, String key) {
            this.group = group;
            this.label = label;
            this.icon = icon;
            this.key = key;
        }

        public String label() {
            return label;
        }

        public Group group() {
            return group;
        }
    }

    /** The tab the menu key opens: the one used last (quest log at first). */
    private static Tab last = Tab.QUESTS;
    /** The tab each group opens: the one used last in it (its first at first). */
    private static final java.util.EnumMap<Group, Tab> LAST_IN = new java.util.EnumMap<>(Group.class);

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
        if (screen instanceof WardrobeScreen) return Tab.WARDROBE;
        if (screen instanceof ClanStorageScreen) return Tab.KINGDOM;
        if (screen instanceof BestiaryScreen) return Tab.BESTIARY;
        if (screen instanceof TownMapScreen) return Tab.TOWN;
        if (screen instanceof TravelScreen) return Tab.TRAVEL;
        if (screen instanceof KingdomScreen) return Tab.KINGDOM;
        if (screen instanceof DialogScreen d) {
            return switch (d.menuTab()) {
                case "profile" -> Tab.PROFILE;
                case "wardrobe" -> Tab.WARDROBE;
                case "party" -> Tab.PARTY;
                case "level" -> Tab.LEVEL;
                case "stronger" -> Tab.STRONGER;
                case "mounts" -> Tab.MOUNTS;
                case "companions" -> Tab.COMPANIONS;
                case "guide" -> Tab.GUIDE;
                case "kingdom" -> Tab.KINGDOM;
                case "journal" -> Tab.JOURNAL;
                default -> null;
            };
        }
        if (TravelClient.isXaeroWorldMap(screen)) return Tab.WORLD;
        return null;
    }

    /** Height of the second row (sub-tabs) plus its gap. */
    static final int SUB_ROW = TAB_H + 2;

    /**
     * Room a screen leaves at the top for the menu: {@link #INSET} for the group row, plus {@link #SUB_ROW} when its
     * group has sub-tabs; 0 when it isn't part of the menu. Screens call this in init() to leave room.
     */
    public static int inset(Screen screen) {
        Tab tab = tabOf(screen);
        if (tab == null) return 0;
        return tabsIn(tab.group).size() > 1 ? INSET + SUB_ROW : INSET;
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

    /** The shown tabs of one group, in order. */
    static List<Tab> tabsIn(Group group) {
        List<Tab> out = new ArrayList<>();
        for (Tab t : tabs()) if (t.group == group) out.add(t);
        return out;
    }

    /** The groups that have a tab to show. */
    static List<Group> groups() {
        List<Group> out = new ArrayList<>();
        for (Group g : Group.values()) if (!tabsIn(g).isEmpty()) out.add(g);
        return out;
    }

    /** Opens a group at the tab used last in it (its first tab the first time). */
    public static void open(Group group) {
        Tab t = LAST_IN.get(group);
        List<Tab> in = tabsIn(group);
        if (t == null || !in.contains(t)) t = in.isEmpty() ? null : in.get(0);
        if (t != null) open(t);
    }

    /** Opens a tab. Screens the server builds (bestiary, travel, party, kingdom, guide) arrive a moment later. */
    public static void open(Tab tab) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        last = tab;
        if (tab != Tab.WORLD) LAST_IN.put(tab.group, tab);
        switch (tab) {
            case PROFILE -> mc.player.connection.sendCommand("kingdom profile");
            case WARDROBE -> mc.player.connection.sendCommand("kingdom wardrobe");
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
            case COMPANIONS -> mc.player.connection.sendCommand("kingdom companion");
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
        LAST_IN.put(current.group, current);
        for (TabButton b : tabRow(screen.width, current)) event.addListener(b);
    }

    /**
     * The menu rows for a screen {@code width} wide: the groups on top, and the current group's tabs under them when it
     * has more than one. Centered; icons only when the window is too narrow for names.
     */
    static List<TabButton> tabRow(int width, Tab current) {
        List<TabButton> out = new ArrayList<>();
        List<Group> groups = groups();
        List<String> labels = new ArrayList<>();
        for (Group g : groups) labels.add(g.label);
        Row row = layout(width, labels);
        for (int i = 0; i < groups.size(); i++) {
            Group g = groups.get(i);
            out.add(new TabButton(row.x[i], 1, row.w[i], TAB_H, null, g, g == current.group, row.labels));
        }
        List<Tab> sub = tabsIn(current.group);
        if (sub.size() > 1) {
            labels.clear();
            for (Tab t : sub) labels.add(t.label);
            row = layout(width, labels);
            for (int i = 0; i < sub.size(); i++) {
                out.add(new TabButton(row.x[i], 1 + SUB_ROW, row.w[i], TAB_H, sub.get(i), null, sub.get(i) == current, row.labels));
            }
        }
        return out;
    }

    /** A centered row of buttons: each one's x and width, and whether names fit (else icons only). */
    record Row(int[] x, int[] w, boolean labels) {}

    /**
     * Lays a row out. Buttons are all as wide as the longest name when that fits; when it doesn't (one long name like
     * "Companions" in a narrow window), each is as wide as its own name; only when that doesn't fit either are they
     * icons only.
     */
    static Row layout(int width, List<String> labels) {
        int n = labels.size();
        var font = Minecraft.getInstance().font;
        int[] w = new int[n];
        int widest = 0, own = (n - 1) * 2;
        for (int i = 0; i < n; i++) {
            w[i] = 22 + font.width(labels.get(i));
            widest = Math.max(widest, w[i]);
            own += w[i];
        }
        boolean named = true;
        if (n * widest + (n - 1) * 2 <= width - 8) java.util.Arrays.fill(w, widest);
        else if (own > width - 8) {
            named = false;
            java.util.Arrays.fill(w, Math.min(widest, Math.max(20, (width - 8) / n - 2)));
        }
        int total = (n - 1) * 2;
        for (int v : w) total += v;
        int[] x = new int[n];
        int at = (width - total) / 2;
        for (int i = 0; i < n; i++) {
            x[i] = at;
            at += w[i] + 2;
        }
        return new Row(x, w, named);
    }

    /** True for the menu's own tab buttons (the CI layout check lets them sit outside a screen's panel). */
    public static boolean isTab(AbstractWidget w) {
        return w instanceof TabButton;
    }

    /**
     * A menu button: a group on the top row (opens the tab used last in it) or a tab on the second row. An item icon,
     * its name when there's room, a hover tip with the old key, and a gold edge when selected.
     */
    static final class TabButton extends AbstractWidget {
        @javax.annotation.Nullable final Tab tab;
        @javax.annotation.Nullable final Group group;
        final boolean selected;
        final boolean label;

        TabButton(int x, int y, int w, int h, @javax.annotation.Nullable Tab tab, @javax.annotation.Nullable Group group, boolean selected, boolean label) {
            super(x, y, w, h, Component.literal(group != null ? group.label : tab.label));
            this.tab = tab;
            this.group = group;
            this.selected = selected;
            this.label = label;
            String tip;
            if (group != null) {
                List<String> names = new ArrayList<>();
                for (Tab t : tabsIn(group)) names.add(t.label);
                tip = group.label + (names.size() > 1 ? ": " + String.join(", ", names) : "");
            } else {
                String key = oldKey(tab);
                tip = tab.label + (key.isEmpty() ? "" : "  (" + key + ")");
            }
            setTooltip(Tooltip.create(Component.literal(tip + "\nMenu key: " + keyName())));
        }

        String icon() {
            return group != null ? group.icon : tab.icon;
        }

        String text() {
            return group != null ? group.label : tab.label;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            // the shared tab look (docs/ui-design-system.md): dark, the open one dark gold with a gold line under it
            boolean hover = isHoveredOrFocused();
            g.fill(x, y, x + w, y + h, HudStyle.OUTLINE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, selected ? HudStyle.ROW_SELECTED : hover ? HudStyle.ROW_HOVER : HudStyle.ROW);
            if (selected) g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, HudStyle.GOLD);
            var font = Minecraft.getInstance().font;
            int iconX = label ? x + 2 : x + (w - 16) / 2;
            g.renderItem(ClientState.icon(icon()), iconX, y + (h - 16) / 2);
            if (label) {
                g.drawString(font, text(), x + 20, y + (h - 8) / 2, selected ? HudStyle.GOLD : hover ? HudStyle.TEXT : HudStyle.MUTED, false);
            }
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            if (group != null) {
                if (!selected) open(group);
            } else if (!selected || tab == Tab.WORLD) {
                open(tab);
            }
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
        List<Group> groups = groups();
        int size = groups.size() * (INV_BUTTON + 1) - 1 <= 176 ? INV_BUTTON : 16; // 16 still fits an item icon
        for (int i = 0; i < groups.size(); i++) {
            TabButton b = new TabButton(0, 0, size, size, null, groups.get(i), false, false);
            place(inv, b, i, groups.size());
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
