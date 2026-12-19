package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: the Blueprint book, the clan kingdom screen. Tabs: Build, Buildings, Treasury and Kingdom.
 * Buttons run /kingdom clan commands; the server checks everything and sends the book again.
 *
 * <p>Layout (redone 2026-12-18 after "Ui is bad", references: RPG guild/kingdom management books and master-detail
 * screens): it is an open book, so each page holds its own content and nothing crosses the spine. The left page is
 * the list (pick a row), the right page the chosen row's details and its buttons. Everything is sized from the
 * space there is, so it fits at every GUI scale; the CI layout check reports text that crosses the spine, runs off
 * its page, under the footer or over other text.
 */
public class KingdomScreen extends Screen implements LayoutCheck {
    private static final String[] TABS = {"build", "buildings", "treasury", "kingdom"};
    private static final String[] TAB_NAMES = {"Build", "Buildings", "Treasury", "Kingdom"};
    /** Tab icons from the Gemini book page (textures/gui/kingdom/tab/&lt;tab&gt;.png). */
    private final int[][] tabAt = new int[TABS.length][];

    private final JsonObject data;
    private String tab;
    private String theme = "";
    private int scroll;
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int listTop;
    /** The pages: left page x and width, right page x and width. */
    private int lx;
    private int lw;
    private int rx;
    private int rw;
    /** The chosen row on the Build tab (module id) and the Buildings tab (building uid). */
    private String pickedModule = "";
    private int pickedBuilding;
    /** Kingdom tab: the right page shows the crest picker instead of the themes. */
    private boolean crestPicker;
    /** True when the left page's list has more rows than fit (the footer then says to scroll). */
    private boolean scrolls;
    /** Demolish needs two clicks. */
    private int confirmDemolish;
    /** Build tab: the picked plot (-1 none), the way the new building's door faces (-1 = toward the Keep), a building being moved. */
    private int selI = -1;
    private int selJ = -1;
    private int facing = -1;
    private int moveUid;
    /** Build tab: the blueprint list for decorations and extra walls instead of the map. */
    private boolean decor;
    /** The plot map's place and plot size on the left page. */
    private int mapX;
    private int mapY;
    private int cellPx;
    /** Legend colour swatches on the right page: x, y, colour. */
    private final List<int[]> swatches = new ArrayList<>();
    /** What the last Build press did (from the server), shown in the footer. */
    private String notice = "";
    private boolean noticeOk;

    /** Text on a page: x, y, text, colour, tooltip, an item drawn left of it, and the width it may use. */
    private record Line(int x, int y, String text, int color, String tip, ItemStack icon, int room) {}

    private final List<Line> lines = new ArrayList<>();

    /** A building's painted icon (textures/gui/kingdom/module/&lt;id&gt;.png), a crest or a tier badge. */
    private record Pic(int x, int y, ResourceLocation texture, int size, String command, String tip) {
        boolean over(double mx, double my) {
            return mx >= x && mx < x + size && my >= y && my < y + size;
        }
    }

    private final List<Pic> pics = new ArrayList<>();

    /** An item with a count drawn over it (costs). */
    private record Cost(int x, int y, ItemStack item, String count, String tip) {
        boolean over(double mx, double my) {
            return mx >= x && mx < x + 16 && my >= y && my < y + 16;
        }
    }

    private final List<Cost> costs = new ArrayList<>();

    /** A clickable list row on the left page. */
    private record Row(int x, int y, int w, int h, boolean picked, Runnable click) {
        boolean over(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Row> rows = new ArrayList<>();

    /** The buttons the kingdom's next first step needs (a tab, Choose, the Keep's Blueprint): drawn with a pulsing gold frame. */
    private final List<AbstractWidget> glow = new ArrayList<>();
    /** The next first step's id (heart, theme, keep, steward), or "" once the kingdom is started. */
    private String nextStep = "";
    private int stripY = -1;
    private static final int STRIP_H = 22;

    private static ResourceLocation gui(String path) {
        return ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID, "textures/gui/kingdom/" + path + ".png");
    }

    private static ResourceLocation moduleIcon(String module) {
        ResourceLocation tex = gui("module/" + module);
        return Minecraft.getInstance().getResourceManager().getResource(tex).isPresent() ? tex : gui("module/unknown");
    }

    public KingdomScreen(JsonObject data) {
        super(Component.literal("Blueprint Book"));
        this.data = data;
        this.tab = ClientState.str(data, "tab");
        if (java.util.Arrays.asList(TABS).indexOf(tab) < 0) tab = "build";
        for (JsonElement e : data.getAsJsonArray("themes")) {
            JsonObject t = e.getAsJsonObject();
            if (ClientState.bool(t, "unlocked") && theme.isEmpty()) theme = ClientState.str(t, "id");
        }
        if (data.has("notice")) {
            // back from a Build press: the same plot and building stay picked, and what happened shows in the footer
            JsonObject n = data.getAsJsonObject("notice");
            notice = ClientState.str(n, "text");
            noticeOk = ClientState.bool(n, "ok");
            selI = ClientState.integer(n, "i");
            selJ = ClientState.integer(n, "j");
            pickedModule = ClientState.str(n, "module");
            facing = ClientState.integer(n, "rot");
        }
    }

    /** Sends a command and keeps the book open: the server opens it again with the result. */
    private void send(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand(command);
    }

    private void run(String command, boolean reopen) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.connection.sendCommand(command);
        if (reopen) mc.player.connection.sendCommand("kingdom clan book " + tab);
        else onClose();
    }

    private void switchTab(String id) {
        tab = id;
        scroll = 0;
        confirmDemolish = 0;
        crestPicker = false;
        decor = false;
        moveUid = 0;
        notice = "";
        rebuildWidgets();
    }

    @Override
    protected void init() {
        lines.clear();
        pics.clear();
        costs.clear();
        rows.clear();
        glow.clear();
        swatches.clear();
        cellPx = 0;
        scrolls = false;
        JsonObject next = data.has("guide") ? data.getAsJsonObject("guide") : null;
        nextStep = next == null ? "" : ClientState.str(next, "step");
        stripY = -1;
        // the tab the next step happens in glows until the player opens it
        String stepTab = switch (nextStep) {
            case "theme" -> "kingdom";
            case "keep" -> "build";
            default -> "";
        };
        panelW = Math.min(420, width - 20);
        int inset = KingdomMenu.inset(this);
        panelH = Math.min(270, height - inset - 16);
        left = (width - panelW) / 2;
        top = inset + (height - inset - panelH) / 2;
        int mid = left + panelW / 2;
        lx = left + 10;
        lw = mid - 8 - lx;
        rx = mid + 8;
        rw = left + panelW - 10 - rx;
        // tabs: bookmarks across the top of both pages
        int tabW = Math.min(70, (panelW - 20 - 3 * 4) / 4);
        int tx = left + 10;
        for (int i = 0; i < TABS.length; i++) {
            String id = TABS[i];
            tabAt[i] = new int[] {tx, top + 30};
            String label = TAB_NAMES[i];
            boolean roomForIcon = font.width(TAB_NAMES[i]) + 24 <= tabW;
            // the shared tab look (docs/ui-design-system.md): the open tab is gold with a gold underline
            Button b = ((UiButton) UiButton.builder(Component.literal((roomForIcon ? "    " : "") + label), btn -> switchTab(id))
                    .bounds(tx, top + 30, tabW, 16).build()).tab(id.equals(tab));
            addRenderableWidget(b);
            if (!roomForIcon) tabAt[i] = null;
            if (id.equals(stepTab) && !id.equals(tab)) glow.add(b);
            tx += tabW + 4;
        }
        listTop = top + 52;
        addRenderableWidget(UiButton.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + panelW - 60, top + panelH - 21, 50, 16).build());
        if (next != null) {
            // "Next step 3/6": what to do now and the button that does it, above every tab, until the kingdom is started
            stripY = listTop;
            String detail = ClientState.str(next, "detail");
            String label = ClientState.str(next, "button");
            String command = ClientState.str(next, "command");
            boolean here = command.startsWith("kingdom clan book ") && command.substring("kingdom clan book ".length()).equals(tab);
            int bw = 0;
            if (!label.isEmpty() && !command.isEmpty() && !command.endsWith(" ") && !here) {
                bw = Math.min(font.width(label) + 12, rw);
                Button b = UiButton.builder(Component.literal(label), btn -> {
                    if (command.startsWith("kingdom clan book ")) switchTab(command.substring("kingdom clan book ".length()));
                    else run(command, nextStep.equals("heart"));
                }).bounds(left + panelW - 14 - bw, listTop + 3, bw, 16).tooltip(Tooltip.create(Component.literal(detail))).build();
                addRenderableWidget(b);
                glow.add(b);
            }
            // text from left + 12 to the strip's inner edge (left + panelW - 8), or to 6 short of the button
            int room = bw > 0 ? panelW - 32 - bw : panelW - 20;
            lines.add(new Line(left + 12, listTop + 3, "§lNext step " + ClientState.integer(next, "number") + "/" + ClientState.integer(next, "of")
                    + ":§r " + ClientState.str(next, "text"), 0xFFFFD84A, detail, ItemStack.EMPTY, room));
            lines.add(new Line(left + 12, listTop + 12, detail, 0xFFB0B0B0, detail, ItemStack.EMPTY, room));
            listTop += STRIP_H + 4;
        } else if (!ClientState.bool(data, "heart")) {
            lines.add(new Line(lx, listTop + 2, "Plant your Kingdom Heart first:", 0xFFFF7070, "", ItemStack.EMPTY, lw));
            lines.add(new Line(lx, listTop + 12, "/kingdom clan heart (after the Naga)", 0xFFB0B0B0, "", ItemStack.EMPTY, lw));
            listTop += 26;
        }
        switch (tab) {
            case "buildings" -> initBuildings();
            case "treasury" -> initTreasury();
            case "kingdom" -> initKingdom();
            default -> initBuild();
        }
    }

    private int listBottom() {
        return top + panelH - 24;
    }

    private Line text(int x, int y, String text, int color, String tip, int room) {
        Line l = new Line(x, y, text, color, tip, ItemStack.EMPTY, room);
        lines.add(l);
        return l;
    }

    /** Wrapped text on the right page; returns the y below it. Stops at {@code maxY}, with "..." and the whole text on hover. */
    private int wrap(int x, int y, int w, String text, int color, int maxY) {
        List<FormattedCharSequence> parts = font.split(Component.literal(text), w);
        for (int i = 0; i < parts.size(); i++) {
            if (y + 9 > maxY) break;
            StringBuilder sb = new StringBuilder();
            parts.get(i).accept((idx, style, cp) -> {
                sb.appendCodePoint(cp);
                return true;
            });
            boolean last = i == parts.size() - 1 || y + 18 > maxY;
            String shown = sb.toString();
            if (last && i < parts.size() - 1) shown = Panels.fit(font, shown + " ...", w);
            text(x, y, shown, color, last && i < parts.size() - 1 ? text : "", w);
            y += 10;
            if (last) break;
        }
        return y;
    }

    /** A button on the right page. */
    private Button button(String label, int x, int y, int w, String tip, Runnable click) {
        Button b = UiButton.builder(Component.literal(label), btn -> click.run()).bounds(x, y, w, 16)
                .tooltip(tip.isEmpty() ? null : Tooltip.create(Component.literal(tip))).build();
        addRenderableWidget(b);
        return b;
    }

    /** Rows of the left page's list: how many fit from y, and the first one shown for the current scroll. */
    private int[] window(int y, int rowH, int count) {
        int visible = Math.max(1, (listBottom() - y) / rowH);
        scrolls = count > visible;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, count - visible)));
        return new int[] {visible, scroll};
    }

    // ------------------------------------------------------------ Build: the plot map

    /** The land's plots, one letter each (see KingdomPlots): B built, g gate road, h the Heart's plot, f far, s steep, . open. */
    private char plot(int i, int j) {
        JsonObject p = data.getAsJsonObject("plots");
        if (p == null || i < 0 || j < 0) return ' ';
        var rows = p.getAsJsonArray("rows");
        if (j >= rows.size()) return ' ';
        String row = rows.get(j).getAsString();
        return i < row.length() ? row.charAt(i) : ' ';
    }

    private int plotsN() {
        JsonObject p = data.getAsJsonObject("plots");
        return p == null ? 0 : ClientState.integer(p, "n");
    }

    /** The building standing on plot i j, or null. */
    private JsonObject builtAt(int i, int j) {
        for (JsonElement e : data.getAsJsonArray("built")) {
            JsonObject m = e.getAsJsonObject();
            if (!m.has("cell")) continue;
            var c = m.getAsJsonArray("cell");
            int ci = c.get(0).getAsInt(), cj = c.get(1).getAsInt(), cw = c.get(2).getAsInt(), cd = c.get(3).getAsInt();
            if (i >= ci && i < ci + cw && j >= cj && j < cj + cd) return m;
        }
        return null;
    }

    private JsonObject moduleById(String id) {
        for (JsonElement e : data.getAsJsonArray("modules")) if (ClientState.str(e.getAsJsonObject(), "id").equals(id)) return e.getAsJsonObject();
        return null;
    }

    /** Plots a building covers from its corner plot, turned: {across, down}. */
    private static int[] plotsFor(JsonObject m, int rot) {
        int sx = Math.max(16, ClientState.integer(m, "sx"));
        int sz = Math.max(16, ClientState.integer(m, "sz"));
        boolean turned = (rot & 1) == 1;
        return new int[] {(turned ? sz : sx) / 16, (turned ? sx : sz) / 16};
    }

    private static final String[] FACING = {"South", "West", "North", "East"};

    /** The way a new building's door faces by default: toward the Keep (or the Heart), so its road is short. */
    private int facingToKeep(int i, int j) {
        JsonObject p = data.getAsJsonObject("plots");
        int ki = ClientState.integer(p, "heartI");
        int kj = ClientState.integer(p, "heartJ");
        int dx = ki - i;
        int dz = kj - j;
        if (dx == 0 && dz == 0) return 0;
        if (Math.abs(dx) >= Math.abs(dz)) return dx > 0 ? 3 : 1;
        return dz > 0 ? 0 : 2;
    }

    /** Why the picked building can't go on the picked plot as the map shows it, or "" if it looks fine (the server checks again). */
    private String fitProblem(JsonObject m, int i, int j, int rot) {
        int[] size = plotsFor(m, rot);
        int n = plotsN();
        if (i + size[0] > n || j + size[1] > n) return "It's " + size[0] + " x " + size[1] + " plots and runs off your land here.";
        for (int a = i; a < i + size[0]; a++) {
            for (int b = j; b < j + size[1]; b++) {
                char c = plot(a, b);
                JsonObject there = builtAt(a, b);
                if (there != null && ClientState.integer(there, "uid") == moveUid) continue;
                if (c == 'B') return "Another building is in the way.";
                if (c == 'g') return "It would block the road from a gate.";
                if (c == 'f') return "It reaches a plot too far from your town.";
            }
        }
        return "";
    }

    private void initBuild() {
        int y = listTop;
        List<JsonObject> themes = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("themes")) {
            JsonObject t = e.getAsJsonObject();
            if (ClientState.bool(t, "unlocked")) themes.add(t);
        }
        if (themes.isEmpty()) {
            text(lx, y + 2, "Pick your clan's free starting theme", 0xFFFFD84A, "", lw);
            text(lx, y + 12, "in the Kingdom tab first.", 0xFFFFD84A, "", lw);
            Button b = button("Open the Kingdom tab", lx, y + 26, Math.min(lw, 140), "", () -> switchTab("kingdom"));
            if (nextStep.equals("theme")) glow.add(b);
            return;
        }
        if (decor || plotsN() == 0) {
            initBlueprints();
            return;
        }
        // left page: the land from above
        int n = plotsN();
        int room = Math.min(lw - 8, listBottom() - y - 8);
        cellPx = Math.max(6, Math.min(28, room / n));
        int size = cellPx * n;
        mapX = lx + (lw - size) / 2;
        mapY = y + 4 + Math.max(0, (listBottom() - y - 8 - size) / 2);
        JsonObject p = data.getAsJsonObject("plots");
        boolean first = ClientState.bool(p, "first");
        if (selI < 0 && first) {
            // the Keep's plot is the Heart's: pick it straight away
            selI = ClientState.integer(p, "heartI");
            selJ = ClientState.integer(p, "heartJ");
        }
        // right page: what the picked plot holds, or what can go there
        int ry = listTop;
        int bottom = listBottom();
        if (moveUid > 0) {
            JsonObject moving = null;
            for (JsonElement e : data.getAsJsonArray("built")) if (ClientState.integer(e.getAsJsonObject(), "uid") == moveUid) moving = e.getAsJsonObject();
            if (moving == null) {
                moveUid = 0;
            } else {
                JsonObject def = moduleById(ClientState.str(moving, "module"));
                if (facing < 0) facing = ClientState.integer(moving, "rot");
                pics.add(new Pic(rx, ry, moduleIcon(ClientState.str(moving, "module")), 24, "", ""));
                text(rx + 28, ry + 2, "Moving: " + ClientState.str(moving, "name"), 0xFFFFD84A, "", rw - 28);
                text(rx + 28, ry + 13, "Free. Your own blocks inside stay.", 0xFFB0B0B0, "", rw - 28);
                ry += 30;
                boolean picked = selI >= 0 && (plot(selI, selJ) != 'B' || builtAt(selI, selJ) != null && ClientState.integer(builtAt(selI, selJ), "uid") == moveUid);
                String why = def == null || !picked ? "" : fitProblem(def, selI, selJ, facing);
                ry = wrap(rx, ry, rw, picked ? (why.isEmpty() ? "Plot picked. Press Move here." : why) : "Click the plot on the map it should move to.",
                        picked && why.isEmpty() ? 0xFF3C8C3C : picked ? 0xFFD04040 : 0xFF2F5FA8, bottom - 40);
                int bw = (rw - 4) / 2;
                button("Door: " + FACING[facing] + " ▸", rx, bottom - 36, bw, "Turn it: which way its door faces.", () -> {
                    facing = (facing + 1) % 4;
                    rebuildWidgets();
                });
                button("Cancel", rx + bw + 4, bottom - 36, bw, "", () -> {
                    moveUid = 0;
                    facing = -1;
                    rebuildWidgets();
                });
                Button go = button("Move here", rx, bottom - 16, rw, "", () -> send("kingdom clan plot " + selI + " " + selJ + " " + facing + " move " + moveUid));
                go.active = picked && why.isEmpty();
                return;
            }
        }
        if (selI < 0) {
            ry = wrap(rx, ry, rw, "Click a plot on the map.", 0xFFFFD84A, bottom);
            ry = wrap(rx, ry + 2, rw, "Green plots are open to build on. Your town grows outward from the Keep: build next to a building or one plot away.",
                    0xFFB0B0B0, bottom - 70);
            ry += 4;
            legend(ry, 0xFF9FC46A, "Open plot");
            legend(ry + 11, 0xFFC9A26A, "Road in from a gate");
            legend(ry + 22, 0xFFCFC3A2, "Too far from town for now");
            legend(ry + 33, 0xFFB8865A, "Steep: may not fit");
            button("Decorations and walls ▸", rx, bottom - 16, rw, "Lamps, statues, gardens and extra walls go anywhere: they use a blueprint you hold.", () -> {
                decor = true;
                scroll = 0;
                rebuildWidgets();
            });
            return;
        }
        JsonObject standing = builtAt(selI, selJ);
        if (standing != null) {
            buildingDetail(standing);
            return;
        }
        char c = plot(selI, selJ);
        if (c == 'g' || c == 'f') {
            text(rx, ry + 2, "Plot " + (selI + 1) + ", " + (selJ + 1), 0xFFFFD84A, "", rw);
            wrap(rx, ry + 14, rw, c == 'g'
                    ? "The road in from the gate runs across this plot, so it stays open."
                    : "Too far from your town. Build next to a building or one plot away, and the town grows out to here.", 0xFFD04040, bottom);
            return;
        }
        // an open plot: the buildings that can go here
        List<JsonObject> mods = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("modules")) {
            JsonObject m = e.getAsJsonObject();
            if (!ClientState.str(m, "snap").equals("cell")) continue;
            boolean keep = ClientState.str(m, "kind").equals("core");
            if (first != keep) continue;
            mods.add(m);
        }
        // ready to build first, then locked ones (they say what unlocks them)
        mods.sort(java.util.Comparator.comparing((JsonObject m) -> !lockedFor(m).isEmpty()).thenComparingInt(m -> ClientState.integer(m, "tier")));
        if (mods.stream().noneMatch(m -> ClientState.str(m, "id").equals(pickedModule) && lockedFor(m).isEmpty())) {
            pickedModule = mods.stream().filter(m -> lockedFor(m).isEmpty()).map(m -> ClientState.str(m, "id")).findFirst().orElse("");
        }
        if (facing < 0) facing = first ? 0 : facingToKeep(selI, selJ);
        String head = (first ? "The Heart's plot" : "Plot " + (selI + 1) + ", " + (selJ + 1)) + (c == 's' ? " · steep" : "");
        text(rx, ry + 2, head, c == 's' ? 0xFF7A4E08 : 0xFFFFD84A, c == 's' ? "The ground here rises or drops a lot. The builders level what they can." : "", rw);
        ry += 14;
        if (themes.size() > 1) {
            int idx = 0;
            for (int i = 0; i < themes.size(); i++) if (ClientState.str(themes.get(i), "id").equals(theme)) idx = i;
            String nextTheme = ClientState.str(themes.get((idx + 1) % themes.size()), "id");
            button("Theme: " + ClientState.str(themes.get(idx), "name") + " ▸", rx, ry, rw, "Build it in another theme your clan owns.", () -> {
                theme = nextTheme;
                rebuildWidgets();
            });
            ry += 20;
        }
        JsonObject picked = moduleById(pickedModule);
        // the list fills the page down to the picked building's note, Door and Build
        int foot = bottom - 18 - 22;
        int rowH = 18;
        int visible = Math.max(1, (foot - ry) / rowH);
        scrolls = mods.size() > visible;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, mods.size() - visible)));
        for (int i = scroll; i < mods.size() && i < scroll + visible; i++) {
            JsonObject m = mods.get(i);
            int rowY = ry + (i - scroll) * rowH;
            String id = ClientState.str(m, "id");
            boolean locked = !lockedFor(m).isEmpty();
            int coins = ClientState.integer(m, "coins");
            String price = locked ? "Locked" : coins == 0 ? "Free" : coins + "c";
            int priceW = font.width(price);
            pics.add(new Pic(rx, rowY + 1, moduleIcon(id), 16, "", ""));
            int built = ClientState.integer(m, "built");
            text(rx + 19, rowY + 5, nameFor(m) + (built > 0 ? " §7x" + built : ""), locked ? 0xFF808080 : 0xFFFFFFFF, "", rw - 23 - priceW);
            text(rx + rw - priceW, rowY + 5, price, locked ? 0xFFD04040 : affordColor(coins, 0xFF3C8C3C), locked ? lockedFor(m) : affordTip(coins), priceW);
            rows.add(new Row(rx - 2, rowY, rw + 4, rowH, id.equals(pickedModule), () -> {
                pickedModule = id;
                rebuildWidgets();
            }));
        }
        if (picked == null) return;
        String why = lockedFor(picked);
        String fit = why.isEmpty() ? fitProblem(picked, selI, selJ, facing) : "";
        String note = !why.isEmpty() ? why : !fit.isEmpty() ? fit : ClientState.str(picked, "about");
        int noteColor = !why.isEmpty() || !fit.isEmpty() ? 0xFFD04040 : 0xFFB0B0B0;
        wrap(rx, foot + 1, rw, note, noteColor, bottom - 18);
        int bw = (rw - 4) / 2;
        if (!first) {
            button("Door: " + FACING[facing] + " ▸", rx, bottom - 16, bw, "Which way its door faces. The road comes to the door.", () -> {
                facing = (facing + 1) % 4;
                rebuildWidgets();
            });
        }
        int coins = ClientState.integer(picked, "coins");
        String label = coins == 0 ? "Build (free)" : "Build · " + coins + "c";
        int buildX = first ? rx : rx + bw + 4;
        Button go = button(label, buildX, bottom - 16, first ? rw : bw, why.isEmpty() ? affordTip(coins) : why,
                () -> send("kingdom clan plot " + selI + " " + selJ + " " + facing + " build " + pickedModule + " " + theme));
        go.active = why.isEmpty() && fit.isEmpty() && coins <= bank() + purse();
        if (first && nextStep.equals("keep")) glow.add(go);
    }

    /** A colour swatch and what it means, on the right page. */
    private void legend(int y, int color, String what) {
        swatches.add(new int[] {rx, y, color});
        text(rx + 12, y, what, 0xFFB0B0B0, "", rw - 12);
    }

    /** Decorations, extra walls and towers: placed with a blueprint item, as before (they don't take a whole plot). */
    private void initBlueprints() {
        int y = listTop;
        List<JsonObject> mods = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("modules")) {
            JsonObject m = e.getAsJsonObject();
            if (plotsN() == 0 || !ClientState.str(m, "snap").equals("cell")) mods.add(m);
        }
        if (mods.stream().noneMatch(m -> ClientState.str(m, "id").equals(pickedModule))) pickedModule = mods.isEmpty() ? "" : ClientState.str(mods.get(0), "id");
        int rowH = 20;
        int[] win = window(y, rowH, mods.size());
        for (int i = win[1]; i < mods.size() && i < win[1] + win[0]; i++) {
            JsonObject m = mods.get(i);
            int ry = y + (i - win[1]) * rowH;
            String id = ClientState.str(m, "id");
            String why = lockedFor(m);
            int built = ClientState.integer(m, "built");
            pics.add(new Pic(lx, ry + 1, moduleIcon(id), 18, "", ""));
            text(lx + 22, ry + 1, nameFor(m) + (built > 0 ? " §7x" + built : ""), why.isEmpty() ? 0xFFFFFFFF : 0xFF808080, "", lw - 22);
            text(lx + 22, ry + 10, why.isEmpty() ? costFor(m) : why, why.isEmpty() ? affordColor(ClientState.integer(m, "coins"), 0xFFB0B0B0) : 0xFFFF7070,
                    why.isEmpty() ? affordTip(ClientState.integer(m, "coins")) : "", lw - 22);
            rows.add(new Row(lx - 2, ry, lw + 4, rowH, id.equals(pickedModule), () -> {
                pickedModule = id;
                rebuildWidgets();
            }));
        }
        JsonObject m = moduleById(pickedModule);
        int ry = listTop;
        int bottom = listBottom();
        if (plotsN() > 0) {
            button("◂ Back to the map", rx, ry, rw, "", () -> {
                decor = false;
                scroll = 0;
                pickedModule = "";
                rebuildWidgets();
            });
            ry += 20;
        }
        if (m == null) return;
        String id = ClientState.str(m, "id");
        pics.add(new Pic(rx, ry, moduleIcon(id), 24, "", ""));
        text(rx + 28, ry + 2, nameFor(m), 0xFFFFD84A, "", rw - 28);
        text(rx + 28, ry + 13, ClientState.str(m, "size") + " blocks", 0xFFB0B0B0, "", rw - 28);
        ry += 28;
        String why = lockedFor(m);
        int buttonY = Math.min(bottom - 16, ry + 64);
        ry = wrap(rx, ry, rw, ClientState.str(m, "about"), 0xFFFFFFFF, buttonY - 22);
        ry = wrap(rx, ry + 2, rw, why.isEmpty() ? "Cost: " + costFor(m) : why, why.isEmpty() ? affordColor(ClientState.integer(m, "coins"), 0xFF7A4E08) : 0xFFFF7070, buttonY - 2);
        if (why.isEmpty()) {
            button("Get blueprint", rx, buttonY, rw,
                    "Hold it and look where it goes. Right-click to set it down, arrow keys or scroll to slide it, R to turn, right-click again to build.",
                    () -> run("kingdom clan blueprint " + id + " " + theme, false));
        }
    }

    /** Draws the plot map (under the buttons and text). */
    private void drawMap(GuiGraphics g, int mouseX, int mouseY) {
        int n = plotsN();
        if (n == 0 || cellPx == 0) return;
        JsonObject p = data.getAsJsonObject("plots");
        int size = cellPx * n;
        // the wall ring round the land, with the four gates
        boolean walls = ClientState.bool(p, "walls");
        int wallColor = walls ? 0xFF5A5048 : 0x60706050;
        int t = walls ? 3 : 1;
        g.fill(mapX - t - 1, mapY - t - 1, mapX + size + t + 1, mapY + size + t + 1, wallColor);
        g.fill(mapX - 1, mapY - 1, mapX + size + 1, mapY + size + 1, 0xFF6E5A3A);
        long now = System.currentTimeMillis();
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int x = mapX + i * cellPx;
                int y = mapY + j * cellPx;
                char c = plot(i, j);
                int fill = switch (c) {
                    case 'B' -> 0xFF8C7A5C;
                    case 'g' -> 0xFFC9A26A;
                    case 'f' -> 0xFFCFC3A2;
                    case 's' -> 0xFFB8865A;
                    default -> 0xFF9FC46A;
                };
                g.fill(x, y, x + cellPx, y + cellPx, fill);
                // plot lines
                g.fill(x, y, x + cellPx, y + 1, 0x30000000);
                g.fill(x, y, x + 1, y + cellPx, 0x30000000);
                if (c == 'g') g.fill(x + cellPx / 2 - Math.max(1, cellPx / 8), y, x + cellPx / 2 + Math.max(1, cellPx / 8), y + cellPx, 0xFFAD8550);
                if (c == 'h') {
                    // the Heart, pulsing
                    float pulse = 0.5f + 0.5f * (float) Math.sin(now / 260.0);
                    int r = Math.max(2, cellPx / 4);
                    g.fill(x + cellPx / 2 - r, y + cellPx / 2 - r, x + cellPx / 2 + r, y + cellPx / 2 + r, ((int) (150 + 105 * pulse) << 24) | 0xD03050);
                }
            }
        }
        // gates: a gap in the wall at the middle of each side
        if (walls) {
            int mid = n / 2;
            int gx = mapX + mid * cellPx + cellPx / 2 - 2;
            int gz = mapY + mid * cellPx + cellPx / 2 - 2;
            int gold = 0xFFC9A04A;
            g.fill(gx, mapY - 4, gx + 4, mapY, gold);
            g.fill(gx, mapY + size, gx + 4, mapY + size + 4, gold);
            g.fill(mapX - 4, gz, mapX, gz + 4, gold);
            g.fill(mapX + size, gz, mapX + size + 4, gz + 4, gold);
        }
        // buildings: their icon over the plots they cover
        for (JsonElement e : data.getAsJsonArray("built")) {
            JsonObject m = e.getAsJsonObject();
            if (!m.has("cell")) continue;
            var c = m.getAsJsonArray("cell");
            int x = mapX + c.get(0).getAsInt() * cellPx;
            int y = mapY + c.get(1).getAsInt() * cellPx;
            int w = c.get(2).getAsInt() * cellPx;
            int h = c.get(3).getAsInt() * cellPx;
            if (x < mapX || y < mapY || x + w > mapX + size || y + h > mapY + size) continue;
            int s = Math.min(w, h) - 2;
            if (s >= 6) g.blit(moduleIcon(ClientState.str(m, "module")), x + (w - s) / 2, y + (h - s) / 2, 0, 0, s, s, s, s);
            if (ClientState.integer(m, "uid") == moveUid) g.fill(x, y, x + w, y + h, 0x80FFFFFF);
        }
        // the picked building's outline on the picked plot, with a mark on the door side
        if (selI >= 0) {
            JsonObject standing = moveUid > 0 ? null : builtAt(selI, selJ);
            int[] box;
            if (standing != null && standing.has("cell")) {
                var c = standing.getAsJsonArray("cell");
                box = new int[] {c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt(), c.get(3).getAsInt()};
            } else {
                JsonObject m = moveUid > 0 ? movingModule() : moduleById(pickedModule);
                int[] s = m == null ? new int[] {1, 1} : plotsFor(m, Math.max(0, facing));
                box = new int[] {selI, selJ, s[0], s[1]};
            }
            int x = mapX + box[0] * cellPx;
            int y = mapY + box[1] * cellPx;
            int w = Math.min(box[2] * cellPx, mapX + size - x);
            int h = Math.min(box[3] * cellPx, mapY + size - y);
            if (standing == null) {
                JsonObject m = moveUid > 0 ? movingModule() : moduleById(pickedModule);
                boolean ok = m != null && fitProblem(m, selI, selJ, Math.max(0, facing)).isEmpty() && plot(selI, selJ) != 'g' && plot(selI, selJ) != 'f';
                g.fill(x, y, x + w, y + h, ok ? 0x6060C060 : 0x60D04040);
                if (m != null && facing >= 0) {
                    // the door side
                    int d = Math.max(2, cellPx / 6);
                    switch (facing) {
                        case 0 -> g.fill(x + w / 2 - d, y + h - d, x + w / 2 + d, y + h, 0xFF2F5FA8);
                        case 1 -> g.fill(x, y + h / 2 - d, x + d, y + h / 2 + d, 0xFF2F5FA8);
                        case 2 -> g.fill(x + w / 2 - d, y, x + w / 2 + d, y + d, 0xFF2F5FA8);
                        default -> g.fill(x + w - d, y + h / 2 - d, x + w, y + h / 2 + d, 0xFF2F5FA8);
                    }
                }
            }
            g.renderOutline(x - 1, y - 1, w + 2, h + 2, 0xFFC9A04A);
            g.renderOutline(x, y, w, h, 0xFFC9A04A);
        }
        // the plot under the mouse
        int hi = hoverI(mouseX), hj = hoverJ(mouseY);
        if (hi >= 0 && hj >= 0) {
            int x = mapX + hi * cellPx;
            int y = mapY + hj * cellPx;
            g.fill(x, y, x + cellPx, y + cellPx, 0x40FFFFFF);
        }
    }

    private JsonObject movingModule() {
        for (JsonElement e : data.getAsJsonArray("built")) {
            JsonObject m = e.getAsJsonObject();
            if (ClientState.integer(m, "uid") == moveUid) return moduleById(ClientState.str(m, "module"));
        }
        return null;
    }

    private boolean onMap() {
        return tab.equals("build") && !decor && cellPx > 0 && plotsN() > 0;
    }

    private int hoverI(double mx) {
        if (!onMap() || mx < mapX || mx >= mapX + cellPx * plotsN()) return -1;
        return (int) ((mx - mapX) / cellPx);
    }

    private int hoverJ(double my) {
        if (!onMap() || my < mapY || my >= mapY + cellPx * plotsN()) return -1;
        return (int) ((my - mapY) / cellPx);
    }

    /** What a plot is, for the tooltip over the map. */
    private String plotTip(int i, int j) {
        JsonObject b = builtAt(i, j);
        if (b != null) return ClientState.str(b, "name") + " " + roman(ClientState.integer(b, "level"));
        return switch (plot(i, j)) {
            case 'h' -> "The Kingdom Heart: your Keep goes here";
            case 'g' -> "Road in from the gate: kept open";
            case 'f' -> "Too far from town for now";
            case 's' -> "Open plot (steep ground)";
            default -> "Open plot";
        };
    }

    private String nameFor(JsonObject m) {
        JsonObject names = m.getAsJsonObject("names");
        return names.has(theme) ? names.get(theme).getAsString() : ClientState.str(m, "name");
    }

    private String lockedFor(JsonObject m) {
        JsonObject locked = m.getAsJsonObject("locked");
        return locked.has(theme) ? locked.get(theme).getAsString() : "";
    }

    /** Kingdom prices are coins only: the clan bank pays first, the builder's own coins cover the rest. */
    private long bank() {
        return data.has("bank") ? data.get("bank").getAsLong() : 0;
    }

    private long purse() {
        return data.has("coins") ? data.get("coins").getAsLong() : 0;
    }

    /** {@code normal} when the clan bank covers it, amber when your own coins top it up, red when it's out of reach. */
    private int affordColor(long price, int normal) {
        if (price <= bank()) return normal;
        return price <= bank() + purse() ? 0xFF7A4E08 : 0xFFD04040;
    }

    private String affordTip(long price) {
        if (price <= 0) return "";
        if (price <= bank()) return "The clan bank pays.";
        if (price <= bank() + purse()) return "Bank pays " + bank() + ", you pay " + (price - bank()) + ".";
        return (price - bank() - purse()) + " coins short. Clan mates can chip in (Treasury).";
    }

    private String costFor(JsonObject m) {
        String mats = m.getAsJsonObject("materials").has(theme) ? m.getAsJsonObject("materials").get(theme).getAsString() : "";
        int coins = ClientState.integer(m, "coins");
        if (coins == 0 && mats.isEmpty()) return "Free";
        return coins + " coins" + (mats.isEmpty() ? "" : " + " + mats);
    }

    // ------------------------------------------------------------ Buildings

    private void initBuildings() {
        int y = listTop;
        List<JsonObject> built = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("built")) built.add(e.getAsJsonObject());
        if (built.isEmpty()) {
            text(lx, y + 2, "Nothing built yet.", 0xFFB0B0B0, "", lw);
            text(lx, y + 12, "Start with the Keep in the Build tab.", 0xFFB0B0B0, "", lw);
            button("Open the Build tab", lx, y + 26, Math.min(lw, 140), "", () -> switchTab("build"));
            return;
        }
        if (built.stream().noneMatch(m -> ClientState.integer(m, "uid") == pickedBuilding)) pickedBuilding = ClientState.integer(built.get(0), "uid");
        int rowH = 20;
        int[] win = window(y, rowH, built.size());
        for (int i = win[1]; i < built.size() && i < win[1] + win[0]; i++) {
            JsonObject m = built.get(i);
            int ry = y + (i - win[1]) * rowH;
            int uid = ClientState.integer(m, "uid");
            pics.add(new Pic(lx, ry + 1, moduleIcon(ClientState.str(m, "module")), 18, "", ""));
            text(lx + 22, ry + 1, ClientState.str(m, "name") + " §7" + roman(ClientState.integer(m, "level")), 0xFFFFFFFF, "", lw - 22);
            String makes = ClientState.str(m, "makes");
            text(lx + 22, ry + 10, makes.isEmpty() ? ClientState.str(m, "themeName") : "Makes " + makes, makes.isEmpty() ? 0xFFB0B0B0 : 0xFF8FD18F, "", lw - 22);
            rows.add(new Row(lx - 2, ry, lw + 4, rowH, uid == pickedBuilding, () -> {
                pickedBuilding = uid;
                confirmDemolish = 0;
                rebuildWidgets();
            }));
        }
        JsonObject m = built.stream().filter(x -> ClientState.integer(x, "uid") == pickedBuilding).findFirst().orElse(built.get(0));
        buildingDetail(m);
    }

    private void buildingDetail(JsonObject m) {
        boolean king = ClientState.bool(data, "king");
        int uid = ClientState.integer(m, "uid");
        int level = ClientState.integer(m, "level");
        boolean core = ClientState.bool(m, "core");
        int ry = listTop;
        pics.add(new Pic(rx, ry, moduleIcon(ClientState.str(m, "module")), 24, "", ""));
        text(rx + 28, ry + 2, ClientState.str(m, "name") + " " + roman(level), 0xFFFFD84A, "", rw - 28);
        text(rx + 28, ry + 13, ClientState.str(m, "themeName") + " · at " + ClientState.integer(m, "x") + " " + ClientState.integer(m, "z"), 0xFFB0B0B0, "", rw - 28);
        ry += 28;
        String makes = ClientState.str(m, "makes");
        if (!makes.isEmpty()) ry = wrap(rx, ry, rw, "Makes " + makes + " for the clan stock, offline too.", 0xFF8FD18F, ry + 20);
        if (core) ry = wrap(rx, ry, rw, "Holds the Kingdom Heart. Grows by itself when the kingdom rises.", 0xFFB0B0B0, ry + 20);
        // the actions, two to a row
        List<Button> actions = new ArrayList<>();
        int bw = (rw - 4) / 2;
        if (m.has("upgradeCost")) {
            String locked = ClientState.str(m, "upgradeLocked");
            Button up = UiButton.builder(Component.literal("Upgrade"), b -> run("kingdom clan module " + uid + " upgrade", true)).size(bw, 16)
                    .tooltip(Tooltip.create(Component.literal(locked.isEmpty()
                            ? "To level " + roman(level + 1) + ": " + ClientState.str(m, "upgradeCost") + ". " + affordTip(ClientState.integer(m, "upgradeCoins"))
                                    + " Your own blocks are kept." : locked)))
                    .build();
            up.active = locked.isEmpty();
            actions.add(up);
        }
        if (ClientState.bool(m, "station")) {
            actions.add(UiButton.builder(Component.literal("Use"), b -> run("kingdom clan module " + uid + " use", false)).size(bw, 16)
                    .tooltip(Tooltip.create(Component.literal("Open its crafting station. You need to be near it. "
                            + "You can also right-click its anvil, brewing stand or enchanting table."))).build());
        }
        actions.add(UiButton.builder(Component.literal("Repair"), b -> run("kingdom clan module " + uid + " repair", true)).size(bw, 16)
                .tooltip(Tooltip.create(Component.literal("Free. Puts back missing or broken walls, floors and roofs and clears dirt or plants "
                        + "in the way. Your chests and furniture stay."))).build());
        List<String> unlocked = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("themes")) {
            if (ClientState.bool(e.getAsJsonObject(), "unlocked")) unlocked.add(ClientState.str(e.getAsJsonObject(), "id"));
        }
        if (!core && !ClientState.bool(m, "signature") && unlocked.size() > 1) {
            String current = ClientState.str(m, "theme");
            String nextTheme = unlocked.get((unlocked.indexOf(current) + 1) % unlocked.size());
            actions.add(UiButton.builder(Component.literal("Theme ▸"), b -> run("kingdom clan module " + uid + " theme " + nextTheme, true)).size(bw, 16)
                    .tooltip(Tooltip.create(Component.literal("Rebuild it in " + themeName(nextTheme) + " for "
                            + ClientState.integer(m, "rethemeCost") + " clan coins. Your own blocks are kept."))).build());
        }
        if (!core && king) {
            actions.add(UiButton.builder(Component.literal("Move"), b -> {
                switchTab("build");
                moveUid = uid;
                facing = ClientState.integer(m, "rot");
                selI = -1;
                rebuildWidgets();
            }).size(bw, 16).tooltip(Tooltip.create(Component.literal("Free. Pick a new plot for it on the map, and turn it if you like."))).build());
            boolean confirming = confirmDemolish == uid;
            actions.add(UiButton.builder(Component.literal(confirming ? "§cSure?" : "Demolish"), b -> {
                if (confirmDemolish == uid) run("kingdom clan module " + uid + " demolish confirm", true);
                else {
                    confirmDemolish = uid;
                    rebuildWidgets();
                }
            }).size(bw, 16).tooltip(Tooltip.create(Component.literal("Take it down. Refund now: "
                    + ClientState.integer(m, "refund") + "% of what it cost. Your own blocks inside are kept."))).build());
        }
        int rowsNeeded = (actions.size() + 1) / 2;
        int by = Math.max(ry + 2, listBottom() - rowsNeeded * 18 + 2);
        for (int i = 0; i < actions.size(); i++) {
            Button b = actions.get(i);
            b.setPosition(rx + (i % 2) * (bw + 4), by + (i / 2) * 18);
            if (b.getY() + 16 <= listBottom() + 2) addRenderableWidget(b);
        }
    }

    private String themeName(String id) {
        for (JsonElement e : data.getAsJsonArray("themes")) {
            if (ClientState.str(e.getAsJsonObject(), "id").equals(id)) return ClientState.str(e.getAsJsonObject(), "name");
        }
        return id;
    }

    private static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            default -> String.valueOf(level);
        };
    }

    // ------------------------------------------------------------ Treasury

    private static String fmt(long n) {
        return String.format(java.util.Locale.ROOT, "%,d", n);
    }

    private void initTreasury() {
        int y = listTop;
        long coins = data.get("coins").getAsLong();
        text(lx, y + 2, "Clan bank: " + data.get("bank").getAsLong() + " coins", 0xFFFFD84A,
                "Buildings, upgrades, new tiers, themes and wages are paid from here, in coins only. When the bank is short for a building, "
                        + "upgrade or new tier, whoever builds pays the rest from their own coins.", lw);
        text(lx, y + 12, "Your coins: " + fmt(ClientState.integer(data, "carried")) + " + " + fmt(ClientState.integer(data, "banked")) + " banked",
                0xFFB0B0B0, "Carried coins + your bank. Chipping in takes carried coins first, then your bank.", lw);
        int bw = (lw - 8) / 3;
        int[] amounts = {10, 100, 1000};
        for (int i = 0; i < amounts.length; i++) {
            int amount = amounts[i];
            Button b = button("+" + amount, lx + i * (bw + 4), y + 24, bw, "Put " + amount + " of your coins in the clan bank (carried first, then your bank).",
                    () -> run("kingdom clan bank deposit " + amount, true));
            b.active = coins >= amount;
        }
        button("Open clan storage", lx, y + 44, lw,
                "Put materials in or take them out, from anywhere: your inventory and pouch on one screen, and a log of who "
                        + "took what. Station crafting takes from the storage first. A bigger Storehouse holds more.", () -> {
                    Nav.leaving(this);
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) mc.player.connection.sendCommand("kingdom clan storage");
                });
        boolean unpaid = ClientState.bool(data, "unpaid");
        button((unpaid ? "§c" : "") + "NPCs " + ClientState.integer(data, "npcUsed") + "/" + ClientState.integer(data, "npcSlots")
                        + " · wages " + ClientState.integer(data, "wages") + "/wk", lx, y + 64, lw,
                (unpaid ? "Wages are unpaid: your NPCs stopped working until the bank can pay.\n" : "")
                        + "Wages come out of the clan bank every Monday, and are free in weeks nobody played. Talk to the Steward in the Keep "
                        + "to hire NPCs. Click to list them all in chat.", () -> run("kingdom clan npc", false));
        // kingdom building is coins only: say so where the coins go in
        if (y + 106 <= listBottom()) {
            text(lx, y + 86, "Building costs coins only.", 0xFF7A4E08, "", lw);
            text(lx, y + 96, "Bank pays first, the builder tops up.", 0xFF909090,
                    "When the bank is short, whoever builds pays the rest from their own coins.", lw);
        }
        // right page: the clan stock
        text(rx, y + 2, "Clan storage", 0xFFFFD84A, "Production and members fill the storage up to " + ClientState.integer(data, "stockCap")
                + " of each item. A bigger Storehouse holds more.", rw);
        List<JsonObject> stock = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("stock")) stock.add(e.getAsJsonObject());
        int sy = y + 14;
        if (stock.isEmpty()) {
            text(rx, sy + 2, "Empty. Deposit materials, or build a Farm,", 0xFF909090, "", rw);
            text(rx, sy + 12, "Lumber Yard or Mine to fill it.", 0xFF909090, "", rw);
            return;
        }
        int rowH = 18;
        int visible = Math.max(1, (listBottom() - sy) / rowH);
        scrolls = stock.size() > visible;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, stock.size() - visible)));
        for (int i = scroll; i < stock.size() && i < scroll + visible; i++) {
            JsonObject s = stock.get(i);
            int ry = sy + (i - scroll) * rowH;
            String item = ClientState.str(s, "item");
            ItemStack icon = ClientState.icon(item);
            String name = icon.isEmpty() ? item : icon.getHoverName().getString();
            int takeW = 44;
            lines.add(new Line(rx + 20, ry + 4, ClientState.integer(s, "count") + " " + name, 0xFFFFFFFF, "", icon, rw - 20 - takeW - 4));
            button("Take 64", rx + rw - takeW, ry, takeW, "", () -> run("kingdom clan stock take " + item + " 64", true));
        }
    }

    // ------------------------------------------------------------ Kingdom

    private void initKingdom() {
        int y = listTop;
        boolean king = ClientState.bool(data, "king");
        int avail = listBottom() - y;
        // left page: the kingdom's tier and land, what it takes to rise, and the crest
        int badge = avail >= 120 ? 32 : 24;
        String tierName = ClientState.str(data, "tierName");
        pics.add(new Pic(lx, y, gui("tier/" + Math.max(0, Math.min(5, ClientState.integer(data, "tier")))), badge, "", tierName));
        int cells = ClientState.integer(data, "cells");
        text(lx + badge + 6, y + badge / 2 - 9, tierName, 0xFFFFD84A, "", lw - badge - 6);
        text(lx + badge + 6, y + badge / 2 + 1, "Land " + cells + "x" + cells + " chunks · " + cells * 16 + " blocks", 0xFFB0B0B0,
                ClientState.str(data, "land"), lw - badge - 6);
        int ly = y + badge + 4;
        if (data.has("next")) {
            JsonObject n = data.getAsJsonObject("next");
            boolean beaten = ClientState.bool(n, "bossBeaten");
            String boss = ClientState.str(n, "boss");
            text(lx, ly, "Next: " + ClientState.str(n, "name") + (boss.isEmpty() ? "" : " · " + boss + (beaten ? " §a✔" : " §c✘")), 0xFFFFFFFF,
                    boss.isEmpty() ? "" : !ClientState.str(n, "bossTip").isEmpty() ? ClientState.str(n, "bossTip")
                            : (beaten ? "A clan member has beaten the " : "A clan member must beat the ") + boss + " first.", lw);
            ly += 11;
            // the cost as coins and item icons, never a cut-off line
            String coins = ClientState.integer(n, "coins") + " coins";
            long price = ClientState.integer(n, "coins");
            text(lx, ly + 4, coins, affordColor(price, 0xFF7A4E08), "Coins are all it takes. " + affordTip(price), font.width(coins) + 2);
            int ix = lx + font.width(coins) + 6;
            if (n.has("items")) {
                for (JsonElement e : n.getAsJsonArray("items")) {
                    JsonObject it = e.getAsJsonObject();
                    if (ix + 16 > lx + lw) break;
                    ItemStack stack = ClientState.icon(ClientState.str(it, "item"));
                    int need = ClientState.integer(it, "count");
                    int have = ClientState.integer(it, "have");
                    costs.add(new Cost(ix, ly, stack, String.valueOf(need), need + " " + stack.getHoverName().getString()
                            + "\nClan stock has " + have + ". Your bag counts too."));
                    ix += 18;
                }
            }
            ly += 18;
            String problem = ClientState.str(n, "problem");
            Button b = button("Rise to " + ClientState.str(n, "name"), lx, ly, lw,
                    !king ? "Only the King can do this." : problem.isEmpty() ? "Pay and grow the kingdom." : problem, () -> run("kingdom clan tierup", true));
            b.active = king && problem.isEmpty();
            ly += 20;
        } else {
            text(lx, ly, "Your kingdom is a Crown.", 0xFFFFFFFF, "", lw);
            text(lx, ly + 10, "Nothing above it.", 0xFFB0B0B0, "", lw);
            ly += 22;
        }
        String crest = ClientState.str(data, "crest");
        if (ly + 18 <= listBottom()) {
            text(lx, ly + 5, "Crest", 0xFFFFD84A, king ? "Fly your clan's crest. Free to change." : "Only the King picks the crest.", 30);
            if (!crest.isEmpty()) pics.add(new Pic(lx + 34, ly + 1, gui("crest/" + crest), 16, "", "Your crest: " + crest));
            if (king) {
                int cbx = lx + (crest.isEmpty() ? 34 : 56);
                button(crestPicker ? "Show themes" : crest.isEmpty() ? "Pick a crest" : "Change", cbx, ly, Math.min(lx + lw - cbx, 90), "", () -> {
                    crestPicker = !crestPicker;
                    rebuildWidgets();
                });
            }
        }
        // right page: the themes, or the crest picker
        if (crestPicker) {
            crestGrid(king);
            return;
        }
        int ty = y;
        text(rx, ty + 1, "Themes", 0xFFFFD84A, "Every building can be built in any theme your clan owns.", rw);
        ty += 12;
        List<JsonObject> themes = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("themes")) themes.add(e.getAsJsonObject());
        int rowH = Math.max(16, Math.min(22, (listBottom() - ty) / Math.max(1, themes.size())));
        boolean twoLines = rowH >= 20;
        int bw = 50;
        for (JsonObject t : themes) {
            if (ty + 16 > listBottom()) break;
            String id = ClientState.str(t, "id");
            boolean have = ClientState.bool(t, "unlocked");
            int cost = ClientState.integer(t, "cost");
            String locked = ClientState.str(t, "locked");
            String status = have ? "§aYours" : !locked.isEmpty() ? "§c" + locked : cost == 0 ? "Free to start" : cost + " clan coins";
            String about = ClientState.str(t, "about");
            int room = rw - 20 - (have ? 0 : bw + 4);
            // short rows: just the name (a tick when it's yours); the price is on the button's tooltip
            lines.add(new Line(rx + 20, ty + (twoLines ? 1 : 4), ClientState.str(t, "name") + (twoLines || !have ? "" : " §a✔"), 0xFFFFFFFF,
                    about + "\n" + status.replaceAll("§.", ""),
                    ClientState.icon(ClientState.str(t, "icon")), room));
            if (twoLines) text(rx + 20, ty + 10, status, 0xFFB0B0B0, about, room);
            if (!have) {
                Button b = button(cost == 0 ? "Choose" : "Unlock", rx + rw - bw, ty + (rowH - 16) / 2, bw,
                        ClientState.str(t, "name") + ": " + (!king ? "only the King can pick themes." : !locked.isEmpty() ? locked
                                : cost == 0 ? "your clan's free starting theme." : cost + " clan coins."), () -> run("kingdom clan theme " + id, true));
                b.active = king && locked.isEmpty();
                if (nextStep.equals("theme") && b.active) glow.add(b);
            }
            ty += rowH;
        }
    }

    private void crestGrid(boolean king) {
        text(rx, listTop + 1, "Pick your crest", 0xFFFFD84A, "", rw);
        String crest = ClientState.str(data, "crest");
        int size = 18;
        int per = Math.max(1, (rw + 2) / (size + 2));
        int i = 0;
        for (JsonElement e : data.getAsJsonArray("crests")) {
            String id = e.getAsString();
            int cx = rx + (i % per) * (size + 2);
            int cy = listTop + 14 + (i / per) * (size + 2);
            if (cy + size > listBottom()) break;
            pics.add(new Pic(cx, cy, gui("crest/" + id), size, king ? "kingdom clan crest " + id : "", (id.equals(crest) ? "Your crest: " : "") + id));
            i++;
        }
    }

    // ------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.book(g, left, top, panelW, panelH);
        // drawn with the pages, under the buttons and text
        if (stripY >= 0) {
            // the next-step strip: a note card pinned across the top of the pages, over the spine
            g.fill(left + 8, stripY, left + panelW - 8, stripY + STRIP_H, 0xFFF6E7B8);
            g.renderOutline(left + 8, stripY, panelW - 16, STRIP_H, 0xFFC9A04A);
        }
        // list rows: the chosen one is marked, the one under the mouse lit
        for (Row r : rows) {
            if (r.picked()) {
                g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), 0x40C9A04A);
                g.fill(r.x(), r.y(), r.x() + 2, r.y() + r.h(), 0xFFC9A04A);
            } else if (r.over(mouseX, mouseY)) {
                g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), 0x20603010);
            }
        }
        if (onMap()) drawMap(g, mouseX, mouseY);
        for (int[] sw : swatches) {
            g.fill(sw[0], sw[1], sw[0] + 8, sw[1] + 8, sw[2]);
            g.renderOutline(sw[0], sw[1], 8, 8, 0x60000000);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // the buttons the next step needs pulse with a gold frame (like a tutorial highlight)
        float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 220.0);
        int glowColor = ((int) (90 + 165 * pulse) << 24) | 0xFFD84A;
        for (var w : glow) {
            if (!w.visible) continue;
            g.renderOutline(w.getX() - 2, w.getY() - 2, w.getWidth() + 4, w.getHeight() + 4, glowColor);
            g.renderOutline(w.getX() - 1, w.getY() - 1, w.getWidth() + 2, w.getHeight() + 2, glowColor);
        }
        for (int i = 0; i < TABS.length; i++) {
            if (tabAt[i] == null) continue;
            g.blit(gui("tab/" + TABS[i]), tabAt[i][0] + 4, tabAt[i][1], 0, 0, 16, 16, 16, 16);
        }
        // header: the clan's crest (or tier badge), its name, and the bank
        String crest = ClientState.str(data, "crest");
        g.blit(crest.isEmpty() ? gui("tier/" + Math.max(0, Math.min(5, ClientState.integer(data, "tier")))) : gui("crest/" + crest),
                left + 8, top + 4, 0, 0, 20, 20, 20, 20);
        String bank = data.get("bank").getAsLong() + " clan coins";
        int bankX = left + panelW - 10 - font.width(bank);
        String title = Panels.fit(font, "Kingdom of " + ClientState.str(data, "clan") + " · " + ClientState.str(data, "tierName"), bankX - 22 - (left + 32));
        g.drawString(font, title, left + 32, top + 12, 0xFF6B2E0A, false);
        g.blit(gui("tab/treasury"), bankX - 18, top + 8, 0, 0, 16, 16, 16, 16);
        g.drawString(font, bank, bankX, top + 12, 0xFF7A4E08, false);
        // a gold flourish under the title
        g.fill(left + 10, top + 26, left + panelW - 10, top + 27, 0xFFC9A04A);
        g.fill(left + panelW / 2 - 20, top + 25, left + panelW / 2 + 20, top + 28, 0xFFC9A04A);
        Pic picTip = null;
        for (Pic p : pics) {
            boolean chosen = p.tip().startsWith("Your crest") && crestPicker;
            if (chosen || (!p.command().isEmpty() && p.over(mouseX, mouseY))) {
                g.fill(p.x() - 1, p.y() - 1, p.x() + p.size() + 1, p.y() + p.size() + 1, chosen ? 0xFFC9A04A : 0x60603010);
            }
            g.blit(p.texture(), p.x(), p.y(), 0, 0, p.size(), p.size(), p.size(), p.size());
            if (!p.tip().isEmpty() && p.over(mouseX, mouseY)) picTip = p;
        }
        Cost costTip = null;
        for (Cost c : costs) {
            g.renderItem(c.item(), c.x(), c.y());
            g.renderItemDecorations(font, c.item(), c.x(), c.y(), c.count());
            if (c.over(mouseX, mouseY)) costTip = c;
        }
        Line hovered = null;
        for (Line l : lines) {
            if (!l.icon().isEmpty()) g.renderItem(l.icon(), l.x() - 20, l.y() - 4);
            String shown = l.text();
            boolean cut = font.width(shown) > l.room();
            if (cut) shown = Panels.fit(font, shown, l.room());
            g.drawString(font, Panels.inkText(shown), l.x(), l.y(), Panels.ink(l.color()), false);
            boolean over = mouseX >= l.x() && mouseX < l.x() + Math.max(Math.min(l.room(), font.width(shown)), 20) && mouseY >= l.y() - 1 && mouseY < l.y() + 9;
            if (over && !l.tip().isEmpty()) hovered = l;
            else if (over && cut) hovered = new Line(l.x(), l.y(), l.text(), l.color(), l.text(), l.icon(), l.room());
        }
        int mi = hoverI(mouseX), mj = hoverJ(mouseY);
        if (hovered == null && costTip == null && picTip == null && mi >= 0 && mj >= 0) {
            g.renderTooltip(font, List.of(Component.literal(plotTip(mi, mj))), Optional.empty(), mouseX, mouseY);
        }
        if (hovered != null) {
            List<Component> tip = new ArrayList<>();
            for (String part : hovered.tip().split("\n")) tip.add(Component.literal(part));
            g.renderTooltip(font, tip, Optional.empty(), mouseX, mouseY);
        } else if (costTip != null) {
            List<Component> tip = new ArrayList<>();
            for (String part : costTip.tip().split("\n")) tip.add(Component.literal(part));
            g.renderTooltip(font, tip, Optional.empty(), mouseX, mouseY);
        } else if (picTip != null) {
            g.renderTooltip(font, List.of(Component.literal(picTip.tip())), Optional.empty(), mouseX, mouseY);
        }
        // footer, below the pages' content: only says "scroll" when the list really scrolls
        if (!notice.isEmpty()) {
            g.drawString(font, Panels.fit(font, notice, panelW - 80), left + 10, top + panelH - 17, Panels.ink(noticeOk ? 0xFF3C8C3C : 0xFFD04040), false);
            if (mouseY >= top + panelH - 18 && mouseY < top + panelH - 8 && mouseX >= left + 10 && mouseX < left + panelW - 70
                    && font.width(notice) > panelW - 80) {
                g.renderTooltip(font, font.split(Component.literal(notice), 220), mouseX, mouseY);
            }
        } else {
            String foot = (scrolls ? "Scroll for more · " : "") + (onMap() ? "Click a plot · " : "") + KingdomPreview.bookKeyName() + " opens this book";
            g.drawString(font, Panels.fit(font, foot, panelW - 80), left + 10, top + panelH - 17, Panels.ink(0xFF707070), false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (Pic p : pics) {
                if (!p.command().isEmpty() && p.over(mouseX, mouseY)) {
                    click();
                    crestPicker = false;
                    run(p.command(), true);
                    return true;
                }
            }
            if (super.mouseClicked(mouseX, mouseY, button)) return true;
            int mi = hoverI(mouseX), mj = hoverJ(mouseY);
            if (mi >= 0 && mj >= 0) {
                click();
                boolean same = mi == selI && mj == selJ;
                selI = same && moveUid == 0 ? -1 : mi;
                selJ = same && moveUid == 0 ? -1 : mj;
                if (moveUid == 0) facing = -1;
                confirmDemolish = 0;
                notice = "";
                scroll = 0;
                rebuildWidgets();
                return true;
            }
            for (Row r : rows) {
                if (r.over(mouseX, mouseY)) {
                    click();
                    r.click().run();
                    return true;
                }
            }
            return false;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int before = scroll;
        scroll = Math.max(0, scroll - (int) Math.signum(scrollY));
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

    /**
     * For the CI layout check: text that runs off its page or across the spine, sits under the footer, or lies on
     * other text, and buttons (below the tabs) that cross the spine.
     */
    @Override
    public List<String> textProblems() {
        List<String> out = new ArrayList<>();
        int mid = left + panelW / 2;
        int[][] boxes = new int[lines.size()][];
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            int w = Math.min(font.width(l.text()), l.room());
            int x0 = l.icon().isEmpty() ? l.x() : l.x() - 20;
            boxes[i] = new int[] {x0, l.y(), l.x() + w, l.y() + 8};
            boolean strip = stripY >= 0 && l.y() >= stripY && l.y() < stripY + STRIP_H;
            if (!strip && x0 < mid - 2 && l.x() + w > mid - 2) out.add("text crosses the book's spine: '" + l.text() + "'");
            if (l.x() + w > left + panelW - 8) out.add("text runs off the page: '" + l.text() + "'");
            if (l.y() + 9 > listBottom() + 1) out.add("text under the footer: '" + l.text() + "'");
        }
        for (int i = 0; i < boxes.length; i++) {
            for (int j = i + 1; j < boxes.length; j++) {
                int[] a = boxes[i];
                int[] b = boxes[j];
                if (a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]) {
                    out.add("text overlaps: '" + lines.get(i).text() + "' and '" + lines.get(j).text() + "'");
                }
            }
        }
        for (var child : children()) {
            if (!(child instanceof AbstractWidget w) || !w.visible || w.getY() < listTop - 1) continue;
            boolean strip = stripY >= 0 && w.getY() < stripY + STRIP_H;
            if (!strip && w.getX() < mid - 2 && w.getX() + w.getWidth() > mid + 2 && w.getY() < listBottom())
                out.add("button crosses the book's spine: '" + w.getMessage().getString() + "'");
            for (Line l : lines) {
                int tw = Math.min(font.width(l.text()), l.room());
                if (l.x() < w.getX() + w.getWidth() && w.getX() < l.x() + tw && l.y() < w.getY() + w.getHeight() && w.getY() < l.y() + 8)
                    out.add("text under a button: '" + l.text() + "'");
            }
        }
        return out;
    }
}
