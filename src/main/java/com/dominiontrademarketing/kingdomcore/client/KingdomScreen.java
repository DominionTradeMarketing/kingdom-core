package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: the Blueprint book, the clan kingdom screen. Tabs: Build, Buildings, Treasury and Kingdom.
 * Buttons run /kingdom clan commands; the server checks everything and sends the book again.
 */
public class KingdomScreen extends Screen implements LayoutCheck {
    private static final String[] TABS = {"build", "buildings", "treasury", "kingdom"};
    private static final String[] TAB_NAMES = {"Build", "Buildings", "Treasury", "Kingdom"};
    private static final int ROW_H = 22;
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
    private int rowsVisible;
    /** A row's text drawn under its buttons: x, y, text, color, and a tooltip. */
    private final List<Line> lines = new ArrayList<>();
    /** Demolish needs two clicks. */
    private int confirmDemolish;

    private record Line(int x, int y, String text, int color, String tip, ItemStack icon) {}

    /** A building's painted icon (textures/gui/kingdom/module/&lt;id&gt;.png, from the Gemini icon sheet) beside its row. */
    private record Pic(int x, int y, ResourceLocation texture, int size, String command, String tip) {
        Pic(int x, int y, ResourceLocation texture) {
            this(x, y, texture, 18, "", "");
        }

        boolean over(double mx, double my) {
            return mx >= x && mx < x + size && my >= y && my < y + size;
        }
    }

    private static ResourceLocation gui(String path) {
        return ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID, "textures/gui/kingdom/" + path + ".png");
    }

    private final List<Pic> pics = new ArrayList<>();
    /** A theme card in the Kingdom tab (art kingdoms/concept/50): owned cards are bright, the rest a little shaded. */
    private record Card(int x, int y, int w, int h, ResourceLocation texture, String tip, boolean owned) {
        boolean over(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Card> cards = new ArrayList<>();
    /** The buttons the kingdom's next first step needs (a tab, Choose, the Keep's Blueprint): drawn with a pulsing gold frame. */
    private final List<net.minecraft.client.gui.components.AbstractWidget> glow = new ArrayList<>();
    /** The next first step's id (heart, theme, keep, steward), or "" once the kingdom is started. */
    private String nextStep = "";
    private int stripY = -1;

    private static ResourceLocation moduleIcon(String module) {
        ResourceLocation tex = ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID,
                "textures/gui/kingdom/module/" + module + ".png");
        return Minecraft.getInstance().getResourceManager().getResource(tex).isPresent() ? tex
                : ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID, "textures/gui/kingdom/module/unknown.png");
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
    }

    private void run(String command, boolean reopen) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.connection.sendCommand(command);
        if (reopen) mc.player.connection.sendCommand("kingdom clan book " + tab);
        else onClose();
    }

    @Override
    protected void init() {
        lines.clear();
        pics.clear();
        cards.clear();
        glow.clear();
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
        int tx = left + 10;
        for (int i = 0; i < TABS.length; i++) {
            String id = TABS[i];
            tabAt[i] = new int[] {tx, top + 30};
            Button b = Button.builder(Component.literal("    " + (id.equals(tab) ? "§6" : "") + TAB_NAMES[i]), btn -> {
                tab = id;
                scroll = 0;
                confirmDemolish = 0;
                rebuildWidgets();
            }).bounds(tx, top + 30, 70, 16).build();
            addRenderableWidget(b);
            if (id.equals(stepTab) && !id.equals(tab)) glow.add(b);
            tx += 74;
        }
        listTop = top + 52;
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + panelW - 60, top + panelH - 22, 52, 16).build());
        if (next != null) {
            // "Next step 3/6": what to do now and the button that does it, above every tab, until the kingdom is started
            stripY = listTop;
            String detail = ClientState.str(next, "detail");
            lines.add(new Line(left + 12, listTop + 4, "Next step " + ClientState.integer(next, "number") + "/" + ClientState.integer(next, "of") + ": "
                    + ClientState.str(next, "text"), 0xFFFFD84A, detail, ItemStack.EMPTY));
            lines.add(new Line(left + 12, listTop + 15, detail, 0xFFB0B0B0, detail, ItemStack.EMPTY));
            String label = ClientState.str(next, "button");
            String command = ClientState.str(next, "command");
            boolean here = command.startsWith("kingdom clan book ") && command.substring("kingdom clan book ".length()).equals(tab);
            if (!label.isEmpty() && !command.isEmpty() && !command.endsWith(" ") && !here) {
                int bw = font.width(label) + 12;
                Button b = Button.builder(Component.literal(label), btn -> {
                    if (command.startsWith("kingdom clan book ")) {
                        tab = command.substring("kingdom clan book ".length());
                        scroll = 0;
                        rebuildWidgets();
                    } else {
                        run(command, nextStep.equals("heart"));
                    }
                }).bounds(left + panelW - 12 - bw, listTop + 4, bw, 16).tooltip(Tooltip.create(Component.literal(detail))).build();
                addRenderableWidget(b);
                glow.add(b);
            }
            listTop += 30;
        } else if (!ClientState.bool(data, "heart")) {
            lines.add(new Line(left + 10, listTop + 4, "Plant your Kingdom Heart first: /kingdom clan heart", 0xFFFF7070, "", ItemStack.EMPTY));
            lines.add(new Line(left + 10, listTop + 16, "(a clan member must have beaten the Naga).", 0xFFB0B0B0, "", ItemStack.EMPTY));
        }
        switch (tab) {
            case "buildings" -> initBuildings();
            case "treasury" -> initTreasury();
            case "kingdom" -> initKingdom();
            default -> initBuild();
        }
    }

    private int listBottom() {
        return top + panelH - 26;
    }

    // ------------------------------------------------------------ Build

    private void initBuild() {
        int y = listTop;
        if (!ClientState.bool(data, "heart") && nextStep.isEmpty()) y += 28;
        int tx = left + 10;
        boolean any = false;
        for (JsonElement e : data.getAsJsonArray("themes")) {
            JsonObject t = e.getAsJsonObject();
            if (!ClientState.bool(t, "unlocked")) continue;
            any = true;
            String id = ClientState.str(t, "id");
            String label = (id.equals(theme) ? "§b" : "") + ClientState.str(t, "name");
            int w = font.width(ClientState.str(t, "name")) + 12;
            addRenderableWidget(Button.builder(Component.literal(label), b -> {
                theme = id;
                rebuildWidgets();
            }).bounds(tx, y, w, 16).tooltip(Tooltip.create(Component.literal(ClientState.str(t, "about")))).build());
            tx += w + 3;
        }
        if (!any) {
            lines.add(new Line(left + 10, y + 4, "Pick your clan's free starting theme in the Kingdom tab.", 0xFFFFD84A, "", ItemStack.EMPTY));
            return;
        }
        y += 20;
        List<JsonObject> mods = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("modules")) mods.add(e.getAsJsonObject());
        rowsVisible = Math.max(1, (listBottom() - y) / ROW_H);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, mods.size() - rowsVisible)));
        for (int i = scroll; i < mods.size() && i < scroll + rowsVisible; i++) {
            JsonObject m = mods.get(i);
            int ry = y + (i - scroll) * ROW_H;
            String id = ClientState.str(m, "id");
            String name = m.getAsJsonObject("names").has(theme) ? m.getAsJsonObject("names").get(theme).getAsString() : ClientState.str(m, "name");
            JsonObject locked = m.getAsJsonObject("locked");
            String why = locked.has(theme) ? locked.get(theme).getAsString() : "";
            int built = ClientState.integer(m, "built");
            String mats = m.getAsJsonObject("materials").has(theme) ? m.getAsJsonObject("materials").get(theme).getAsString() : "";
            String cost = ClientState.integer(m, "coins") + " coins" + (mats.isEmpty() ? "" : " + " + mats);
            String tip = ClientState.str(m, "about") + "\nSize: " + ClientState.str(m, "size") + " blocks"
                    + "\nCost: " + cost + (built > 0 ? "\nBuilt: " + built : "");
            pics.add(new Pic(left + 10, ry + 2, moduleIcon(id)));
            lines.add(new Line(left + 32, ry + 3, name + (built > 0 ? " §7x" + built : ""), why.isEmpty() ? 0xFFFFFFFF : 0xFF808080, tip, ItemStack.EMPTY));
            lines.add(new Line(left + 32, ry + 12, why.isEmpty() ? cost : why, why.isEmpty() ? 0xFFFFD84A : 0xFFFF7070, tip, ItemStack.EMPTY));
            if (why.isEmpty()) {
                Button bp = addRenderableWidget(Button.builder(Component.literal("Blueprint"), b -> run("kingdom clan blueprint " + id + " " + theme, false))
                        .bounds(left + panelW - 80, ry + 2, 70, 16)
                        .tooltip(Tooltip.create(Component.literal("Get a blueprint. Hold it, look where it goes, R turns it, right-click builds.")))
                        .build());
                if (id.equals("keep") && nextStep.equals("keep")) glow.add(bp);
            }
        }
    }

    // ------------------------------------------------------------ Buildings

    private void initBuildings() {
        int y = listTop;
        List<JsonObject> built = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("built")) built.add(e.getAsJsonObject());
        if (built.isEmpty()) {
            lines.add(new Line(left + 10, y + 4, "Nothing built yet. Start with the Keep on your Heart, in the Build tab.", 0xFFB0B0B0, "", ItemStack.EMPTY));
            return;
        }
        boolean king = ClientState.bool(data, "king");
        List<String> unlocked = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("themes")) {
            if (ClientState.bool(e.getAsJsonObject(), "unlocked")) unlocked.add(ClientState.str(e.getAsJsonObject(), "id"));
        }
        rowsVisible = Math.max(1, (listBottom() - y) / ROW_H);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, built.size() - rowsVisible)));
        for (int i = scroll; i < built.size() && i < scroll + rowsVisible; i++) {
            JsonObject m = built.get(i);
            int ry = y + (i - scroll) * ROW_H;
            int uid = ClientState.integer(m, "uid");
            int level = ClientState.integer(m, "level");
            String title = ClientState.str(m, "name") + " §7" + roman(level);
            String where = ClientState.str(m, "themeName") + " at " + ClientState.integer(m, "x") + " " + ClientState.integer(m, "z");
            pics.add(new Pic(left + 10, ry + 2, moduleIcon(ClientState.str(m, "module"))));
            lines.add(new Line(left + 32, ry + 3, title, 0xFFFFFFFF, "", ItemStack.EMPTY));
            String makes = ClientState.str(m, "makes");
            if (!makes.isEmpty()) where = "Makes " + makes;
            lines.add(new Line(left + 32, ry + 12, where, makes.isEmpty() ? 0xFF909090 : 0xFF8FD18F, makes.isEmpty() ? "" : "Goes into the clan stock, offline too. Crystal Pylons add more.", ItemStack.EMPTY));
            int bx = left + panelW - 10;
            if (ClientState.bool(m, "station")) {
                bx -= 40;
                addRenderableWidget(Button.builder(Component.literal("§bUse"), b -> run("kingdom clan module " + uid + " use", false))
                        .bounds(bx, ry + 2, 38, 16).tooltip(Tooltip.create(Component.literal("Open its crafting station. You need to be near it. "
                                + "You can also right-click its anvil, brewing stand or enchanting table."))).build());
            }
            boolean core = ClientState.bool(m, "core");
            if (core) {
                bx -= 50;
                addRenderableWidget(Button.builder(Component.literal("Repair"), b -> run("kingdom clan module " + uid + " repair", true))
                        .bounds(bx, ry + 2, 48, 16).tooltip(Tooltip.create(Component.literal("Free. Puts back missing or broken walls, floors "
                                + "and roofs and clears dirt or plants in the way. Your chests and furniture stay."))).build());
            }
            if (!core && king) {
                bx -= 56;
                boolean confirming = confirmDemolish == uid;
                addRenderableWidget(Button.builder(Component.literal(confirming ? "§cSure?" : "Demolish"), b -> {
                    if (confirmDemolish == uid) run("kingdom clan module " + uid + " demolish confirm", true);
                    else {
                        confirmDemolish = uid;
                        rebuildWidgets();
                    }
                }).bounds(bx, ry + 2, 54, 16).tooltip(Tooltip.create(Component.literal("Take it down. Refund now: "
                        + ClientState.integer(m, "refund") + "% of what it cost. Your own blocks inside are kept."))).build());
                bx -= 44;
                addRenderableWidget(Button.builder(Component.literal("Move"), b -> run("kingdom clan module " + uid + " move", false))
                        .bounds(bx, ry + 2, 42, 16).tooltip(Tooltip.create(Component.literal("Get a free move blueprint for it."))).build());
            }
            if (!core && !ClientState.bool(m, "signature") && unlocked.size() > 1) {
                String current = ClientState.str(m, "theme");
                int idx = unlocked.indexOf(current);
                String next = unlocked.get((idx + 1) % unlocked.size());
                bx -= 64;
                addRenderableWidget(Button.builder(Component.literal("Theme ▸"), b -> run("kingdom clan module " + uid + " theme " + next, true))
                        .bounds(bx, ry + 2, 62, 16).tooltip(Tooltip.create(Component.literal("Rebuild it in " + themeName(next) + " for "
                                + ClientState.integer(m, "rethemeCost") + " clan coins. Your own blocks are kept."))).build());
            }
            if (m.has("upgradeCost")) {
                String locked = ClientState.str(m, "upgradeLocked");
                bx -= 60;
                Button up = Button.builder(Component.literal("Upgrade"), b -> run("kingdom clan module " + uid + " upgrade", true))
                        .bounds(bx, ry + 2, 58, 16)
                        .tooltip(Tooltip.create(Component.literal(locked.isEmpty()
                                ? "To level " + roman(level + 1) + ": " + ClientState.str(m, "upgradeCost") + ". Your own blocks are kept."
                                : locked)))
                        .build();
                up.active = locked.isEmpty();
                addRenderableWidget(up);
            }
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
            default -> String.valueOf(level);
        };
    }

    // ------------------------------------------------------------ Treasury

    private void initTreasury() {
        int y = listTop;
        lines.add(new Line(left + 10, y + 4, "Clan bank: " + data.get("bank").getAsLong() + " coins", 0xFFFFD84A, "", ItemStack.EMPTY));
        lines.add(new Line(left + 10, y + 16, "Your coins: " + data.get("coins").getAsLong(), 0xFFB0B0B0,
                "Production fills the stock up to " + ClientState.integer(data, "stockCap") + " of each item. A bigger Storehouse holds more.", ItemStack.EMPTY));
        int bx = left + 160;
        for (int amount : new int[] {10, 100, 1000}) {
            Button b = Button.builder(Component.literal("+" + amount), btn -> run("kingdom clan bank deposit " + amount, true))
                    .bounds(bx, y + 2, 48, 16).tooltip(Tooltip.create(Component.literal("Put " + amount + " of your coins in the clan bank."))).build();
            b.active = data.get("coins").getAsLong() >= amount;
            addRenderableWidget(b);
            bx += 52;
        }
        addRenderableWidget(Button.builder(Component.literal("Deposit my building materials"), b -> run("kingdom clan stock deposit", true))
                .bounds(left + 10, y + 30, 180, 16)
                .tooltip(Tooltip.create(Component.literal("Moves every block and boss material that kingdom buildings and stations use from your inventory into the clan stock. Building costs and crafting take from the stock first.")))
                .build());
        boolean unpaid = ClientState.bool(data, "unpaid");
        addRenderableWidget(Button.builder(Component.literal((unpaid ? "§c" : "") + "NPCs " + ClientState.integer(data, "npcUsed") + "/"
                        + ClientState.integer(data, "npcSlots") + ", wages " + ClientState.integer(data, "wages") + "/wk"), b -> run("kingdom clan npc", false))
                .bounds(left + 196, y + 30, 150, 16)
                .tooltip(Tooltip.create(Component.literal((unpaid ? "Wages are unpaid: your NPCs stopped working until the bank can pay.\n" : "")
                        + "Wages come out of the clan bank every Monday, and are free in weeks nobody played. Talk to the Steward in the Keep to hire NPCs. Click to list them all in chat.")))
                .build());
        lines.add(new Line(left + 10, y + 52, "Clan stock", 0xFFFFD84A, "", ItemStack.EMPTY));
        List<JsonObject> stock = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("stock")) stock.add(e.getAsJsonObject());
        int sy = y + 64;
        if (stock.isEmpty()) {
            lines.add(new Line(left + 10, sy + 2, "Empty.", 0xFF909090, "", ItemStack.EMPTY));
            return;
        }
        rowsVisible = Math.max(1, (listBottom() - sy) / 18);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, stock.size() - rowsVisible)));
        for (int i = scroll; i < stock.size() && i < scroll + rowsVisible; i++) {
            JsonObject s = stock.get(i);
            int ry = sy + (i - scroll) * 18;
            String item = ClientState.str(s, "item");
            ItemStack icon = ClientState.icon(item);
            String name = icon.isEmpty() ? item : icon.getHoverName().getString();
            lines.add(new Line(left + 30, ry + 4, ClientState.integer(s, "count") + " " + name, 0xFFFFFFFF, "", icon));
            addRenderableWidget(Button.builder(Component.literal("Take 64"), b -> run("kingdom clan stock take " + item + " 64", true))
                    .bounds(left + panelW - 70, ry, 60, 16).build());
        }
    }

    // ------------------------------------------------------------ Kingdom

    private void initKingdom() {
        int y = listTop;
        boolean king = ClientState.bool(data, "king");
        lines.add(new Line(left + 10, y + 2, "Tier: " + ClientState.str(data, "tierName") + "   Land: "
                + ClientState.integer(data, "cells") + "x" + ClientState.integer(data, "cells") + " cells", 0xFFFFD84A, ClientState.str(data, "land"), ItemStack.EMPTY));
        if (data.has("next")) {
            JsonObject n = data.getAsJsonObject("next");
            boolean beaten = ClientState.bool(n, "bossBeaten");
            lines.add(new Line(left + 10, y + 14, "Next: " + ClientState.str(n, "name") + " (" + ClientState.integer(n, "cells") + "x"
                    + ClientState.integer(n, "cells") + ")  Boss: " + ClientState.str(n, "boss") + (beaten ? " §a✔" : " §c✘"), 0xFFFFFFFF, "", ItemStack.EMPTY));
            lines.add(new Line(left + 10, y + 25, "Cost: " + ClientState.str(n, "cost"), 0xFFB0B0B0, ClientState.str(n, "cost"), ItemStack.EMPTY));
            String problem = ClientState.str(n, "problem");
            Button b = Button.builder(Component.literal("Rise to " + ClientState.str(n, "name")), btn -> run("kingdom clan tierup", true))
                    .bounds(left + panelW - 130, y + 10, 120, 16)
                    .tooltip(Tooltip.create(Component.literal(!king ? "Only the King can do this." : problem.isEmpty() ? "Pay and grow the kingdom." : problem)))
                    .build();
            b.active = king && problem.isEmpty();
            addRenderableWidget(b);
        } else {
            lines.add(new Line(left + 10, y + 14, "Your kingdom is a Crown. Nothing above it.", 0xFFFFFFFF, "", ItemStack.EMPTY));
        }
        // the tier badge (art kingdoms/concept/45)
        pics.add(new Pic(left + panelW - 44, y + 28, gui("tier/" + Math.max(0, Math.min(5, ClientState.integer(data, "tier")))), 32, "",
                ClientState.str(data, "tierName")));
        // the clan crest (art kingdoms/concept/47): the King clicks one to fly it
        String crest = ClientState.str(data, "crest");
        lines.add(new Line(left + 10, y + 44, "Crest", 0xFFFFD84A, king ? "Click a crest to fly it. Free to change." : "Only the King picks the crest.", ItemStack.EMPTY));
        int cx = left + 46;
        int cy = y + 39;
        for (JsonElement e : data.getAsJsonArray("crests")) {
            String id = e.getAsString();
            if (cx + 16 > left + panelW - 50) {
                cx = left + 46;
                cy += 18;
            }
            pics.add(new Pic(cx, cy, gui("crest/" + id), 16, king ? "kingdom clan crest " + id : "", (id.equals(crest) ? "Your crest: " : "") + id));
            cx += 18;
        }
        int ty = cy + 32;
        lines.add(new Line(left + 10, ty - 10, "Themes", 0xFFFFD84A, "", ItemStack.EMPTY));
        if (themeCards(ty, king)) return;
        for (JsonElement e : data.getAsJsonArray("themes")) {
            JsonObject t = e.getAsJsonObject();
            String id = ClientState.str(t, "id");
            boolean have = ClientState.bool(t, "unlocked");
            lines.add(new Line(left + 30, ty + 4, ClientState.str(t, "name") + (have ? " §a(unlocked)" : ""), 0xFFFFFFFF,
                    ClientState.str(t, "about"), ClientState.icon(ClientState.str(t, "icon"))));
            if (!have && ty + 20 <= listBottom()) {
                int cost = ClientState.integer(t, "cost");
                String locked = ClientState.str(t, "locked");
                Button b = Button.builder(Component.literal(cost == 0 ? "Choose (free)" : "Unlock " + cost), btn -> run("kingdom clan theme " + id, true))
                        .bounds(left + panelW - 110, ty, 100, 16)
                        .tooltip(Tooltip.create(Component.literal(!king ? "Only the King can pick themes." : !locked.isEmpty() ? locked
                                : cost == 0 ? "Your clan's free starting theme." : cost + " clan coins.")))
                        .build();
                b.active = king && locked.isEmpty();
                addRenderableWidget(b);
                if (nextStep.equals("theme") && b.active) glow.add(b);
            }
            ty += 20;
        }
    }

    /**
     * The themes as a row of painted cards, each with its button underneath. Returns false when the screen is too
     * small for cards that can be seen, and the plain list is used instead.
     */
    private boolean themeCards(int ty, boolean king) {
        List<JsonObject> themes = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("themes")) themes.add(e.getAsJsonObject());
        if (themes.isEmpty()) return false;
        for (JsonObject t : themes) {
            if (Minecraft.getInstance().getResourceManager().getResource(gui("card/" + ClientState.str(t, "id"))).isEmpty()) return false;
        }
        int gap = 6;
        int cardH = Math.min(120, listBottom() - ty - 20);
        int cardW = Math.round(cardH * 80f / 138f);
        int room = (panelW - 20 - gap * (themes.size() - 1)) / themes.size();
        if (cardW > room) {
            cardW = room;
            cardH = Math.round(cardW * 138f / 80f);
        }
        if (cardH < 60 || cardW < 40) return false;
        int x = left + (panelW - (themes.size() * cardW + (themes.size() - 1) * gap)) / 2;
        for (JsonObject t : themes) {
            String id = ClientState.str(t, "id");
            boolean have = ClientState.bool(t, "unlocked");
            ResourceLocation tex = gui("card/" + id);
            cards.add(new Card(x, ty, cardW, cardH, tex, ClientState.str(t, "name") + (have ? " (unlocked)" : "") + "\n" + ClientState.str(t, "about"), have));
            if (have) {
                lines.add(new Line(x + (cardW - font.width("✔ Yours")) / 2, ty + cardH + 5, "✔ Yours", 0xFF2E7D32, "", ItemStack.EMPTY));
            } else {
                int cost = ClientState.integer(t, "cost");
                String locked = ClientState.str(t, "locked");
                Button b = Button.builder(Component.literal(cost == 0 ? "Choose" : "Unlock"), btn -> run("kingdom clan theme " + id, true))
                        .bounds(x, ty + cardH + 2, cardW, 16)
                        .tooltip(Tooltip.create(Component.literal(ClientState.str(t, "name") + ": " + (!king ? "only the King can pick themes." : !locked.isEmpty() ? locked
                                : cost == 0 ? "your clan's free starting theme." : cost + " clan coins."))))
                        .build();
                b.active = king && locked.isEmpty();
                addRenderableWidget(b);
                if (nextStep.equals("theme") && b.active) glow.add(b);
            }
            x += cardW + gap;
        }
        return true;
    }

    // ------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.book(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (stripY >= 0) {
            // the next-step strip: a soft gold box behind its two lines
            g.renderOutline(left + 8, stripY, panelW - 16, 26, 0xFFC9A04A);
        }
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
            ResourceLocation icon = ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID,
                    "textures/gui/kingdom/tab/" + TABS[i] + ".png");
            g.blit(icon, tabAt[i][0] + 4, tabAt[i][1], 0, 0, 16, 16, 16, 16);
        }
        // the clan's crest, or its tier badge until it picks one
        String crest = ClientState.str(data, "crest");
        g.blit(crest.isEmpty() ? gui("tier/" + Math.max(0, Math.min(5, ClientState.integer(data, "tier")))) : gui("crest/" + crest),
                left + 8, top + 4, 0, 0, 20, 20, 20, 20);
        g.drawString(font, "Kingdom of " + ClientState.str(data, "clan") + " · " + ClientState.str(data, "tierName"), left + 32, top + 12, 0xFF6B2E0A, false);
        String bank = data.get("bank").getAsLong() + " clan coins";
        g.blit(ResourceLocation.fromNamespaceAndPath(com.dominiontrademarketing.kingdomcore.KingdomCore.MODID, "textures/gui/kingdom/tab/treasury.png"),
                left + panelW - 28 - font.width(bank), top + 8, 0, 0, 16, 16, 16, 16);
        g.drawString(font, bank, left + panelW - 10 - font.width(bank), top + 12, 0xFF8A5A0C, false);
        // a gold flourish under the title
        g.fill(left + 10, top + 26, left + panelW - 10, top + 27, 0xFFC9A04A);
        g.fill(left + panelW / 2 - 20, top + 25, left + panelW / 2 + 20, top + 28, 0xFFC9A04A);
        Card cardTip = null;
        for (Card c : cards) {
            boolean over = c.over(mouseX, mouseY);
            if (over) g.fill(c.x() - 2, c.y() - 2, c.x() + c.w() + 2, c.y() + c.h() + 2, 0xFFC9A04A);
            g.blit(c.texture(), c.x(), c.y(), c.w(), c.h(), 0f, 0f, 80, 138, 80, 138);
            // themes the clan doesn't have yet are shaded until hovered
            if (!c.owned() && !over) g.fill(c.x(), c.y(), c.x() + c.w(), c.y() + c.h(), 0x58000000);
            if (over) cardTip = c;
        }
        Pic picTip = null;
        for (Pic p : pics) {
            if (!p.command().isEmpty() || p.tip().startsWith("Your crest")) {
                boolean chosen = p.tip().startsWith("Your crest");
                if (chosen || p.over(mouseX, mouseY)) g.fill(p.x() - 1, p.y() - 1, p.x() + p.size() + 1, p.y() + p.size() + 1, chosen ? 0xFFC9A04A : 0x60603010);
            }
            g.blit(p.texture(), p.x(), p.y(), 0, 0, p.size(), p.size(), p.size(), p.size());
            if (!p.tip().isEmpty() && p.over(mouseX, mouseY)) picTip = p;
        }
        Line hovered = null;
        for (Line l : lines) {
            if (!l.icon().isEmpty()) g.renderItem(l.icon(), l.x() - 20, l.y() - 4);
            // text runs up to the first button on its row, or the panel edge; cut text ends in "..." and shows whole on hover
            int room = left + panelW - 10 - l.x();
            for (var child : children()) {
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.visible && w.getX() > l.x()
                        && w.getY() < l.y() + 9 && w.getY() + w.getHeight() > l.y() - 1) {
                    room = Math.min(room, w.getX() - 6 - l.x());
                }
            }
            String shown = l.text();
            boolean cut = font.width(shown) > room;
            if (cut) shown = font.plainSubstrByWidth(shown, Math.max(0, room - font.width("..."))) + "...";
            g.drawString(font, Panels.inkCodes(shown), l.x(), l.y(), Panels.ink(l.color()), false);
            boolean over = mouseX >= l.x() && mouseX < l.x() + Math.max(room, 40) && mouseY >= l.y() - 1 && mouseY < l.y() + 9;
            if (over && !l.tip().isEmpty()) hovered = l;
            else if (over && cut) hovered = new Line(l.x(), l.y(), l.text(), l.color(), l.text(), l.icon());
        }
        if (hovered == null && cardTip != null) {
            List<Component> tip = new ArrayList<>();
            for (String part : cardTip.tip().split("\n")) tip.add(Component.literal(part));
            g.renderTooltip(font, tip, Optional.empty(), mouseX, mouseY);
        } else if (hovered == null && picTip != null) {
            g.renderTooltip(font, List.of(Component.literal(picTip.tip())), Optional.empty(), mouseX, mouseY);
        }
        if (hovered != null) {
            List<Component> tip = new ArrayList<>();
            for (String part : hovered.tip().split("\n")) tip.add(Component.literal(part));
            g.renderTooltip(font, tip, Optional.empty(), mouseX, mouseY);
        }
        g.drawString(font, "Scroll for more  ·  " + KingdomPreview.bookKeyName() + " opens this book", left + 10, top + panelH - 18, Panels.ink(0xFF707070), false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (Pic p : pics) {
                if (!p.command().isEmpty() && p.over(mouseX, mouseY)) {
                    Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    run(p.command(), true);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
}
