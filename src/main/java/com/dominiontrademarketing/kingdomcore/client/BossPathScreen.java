package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Client only: the boss path (menu tab "Bosses", and the Tavern Keeper). Across the top, every boss in the order
 * they're fought as a road of trophies: beaten ones checked off in green, the one you're working towards big and gold,
 * later ones dark. Below, the picked boss: where it is, the steps to reach the fight with progress, what beating it
 * unlocks, and one button for the next thing to do. Like Terraria's Boss Checklist and an RPG campaign map
 * (play test 2026-12-18: "It should be really clear what boss you're working towards and the progression").
 */
public class BossPathScreen extends Screen implements LayoutCheck {
    private static final int NODE = 24;
    private final JsonObject data;
    private final List<JsonObject> bosses = new ArrayList<>();
    private String selected;
    private int left, top, panelW, panelH;
    /** How far the road and unlock lists are scrolled (small screens: GUI scale 4 on 1080p with the menu's two tab rows). */
    private int scroll, maxScroll;
    /** Node boxes: {x, y} per boss, in order. */
    private final List<int[]> nodes = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();

    public BossPathScreen(JsonObject data) {
        super(Component.literal("Boss path"));
        this.data = data;
        if (data.has("bosses")) for (JsonElement e : data.getAsJsonArray("bosses")) bosses.add(e.getAsJsonObject());
        String current = ClientState.str(data, "current");
        selected = !current.isEmpty() ? current : bosses.isEmpty() ? "" : ClientState.str(bosses.get(bosses.size() - 1), "id");
    }

    private JsonObject boss(String id) {
        for (JsonObject b : bosses) if (ClientState.str(b, "id").equals(id)) return b;
        return bosses.isEmpty() ? new JsonObject() : bosses.get(0);
    }

    @Override
    protected void init() {
        int inset = KingdomMenu.inset(this);
        panelW = Math.min(420, width - 12);
        panelH = Math.min(250, height - inset - 12);
        left = (width - panelW) / 2;
        top = inset + (height - inset - panelH) / 2;
        nodes.clear();
        int n = Math.max(1, bosses.size());
        int span = panelW - 40;
        for (int i = 0; i < bosses.size(); i++) {
            int cx = left + 20 + (n == 1 ? span / 2 : span * i / (n - 1));
            nodes.add(new int[] {cx - NODE / 2, top + 30});
        }
        JsonObject b = boss(selected);
        int by = top + panelH - 26;
        if (b.has("action")) {
            JsonObject a = b.getAsJsonObject("action");
            String command = ClientState.str(a, "command");
            Button go = Button.builder(Component.literal("§6" + ClientState.str(a, "label")), x -> run(command))
                    .bounds(left + 10, by, Math.min(200, panelW / 2 - 14), 20).build();
            go.setTooltip(Tooltip.create(Component.literal("The next thing to do for this boss.")));
            addRenderableWidget(go);
        }
        Button log = Button.builder(Component.literal("Quest log"), x -> Minecraft.getInstance().setScreen(new QuestLogScreen()))
                .bounds(left + panelW - 10 - 90, by, 90, 20).build();
        log.setTooltip(Tooltip.create(Component.literal("All quests, including bounties for coins and XP.")));
        addRenderableWidget(log);
    }

    /** Runs a boss path button: track a quest here, travel or follow an arrow (closes), or accept/hand in (refreshes). */
    private void run(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (command.startsWith("@track ")) {
            ClientState.track(command.substring(7));
            onClose();
            return;
        }
        mc.player.connection.sendCommand(command);
        if (command.startsWith("kingdom quest ")) mc.player.connection.sendCommand("kingdom bosses");
        else onClose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        for (int i = 0; i < nodes.size(); i++) {
            int[] p = nodes.get(i);
            if (mouseX >= p[0] - 4 && mouseX < p[0] + NODE + 4 && mouseY >= p[1] - 4 && mouseY < p[1] + NODE + 14) {
                selected = ClientState.str(bosses.get(i), "id");
                scroll = 0;
                rebuildWidgets();
                return true;
            }
        }
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
        g.fill(left + 6, top + 24, left + panelW - 6, top + 25, 0x60E0B040);
        g.fill(left + 6, top + 76, left + panelW - 6, top + 77, 0x60E0B040);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        problems.clear();
        JsonObject cur = boss(ClientState.str(data, "current"));
        g.renderItem(ClientState.icon(ClientState.str(cur, "icon")), left + 8, top + 5);
        g.drawString(font, "Boss path", left + 28, top + 9, 0xFFFFD84A, true);
        String count = ClientState.integer(data, "beaten") + " of " + bosses.size() + " bosses beaten";
        g.drawString(font, count, left + panelW - 8 - font.width(count), top + 9, 0xFFB0B0B0, false);
        renderRoad(g, mouseX, mouseY);
        renderCard(g);
    }

    /** The road of bosses: lines between trophies, gold up to the current boss. */
    private void renderRoad(GuiGraphics g, int mouseX, int mouseY) {
        int lineY = top + 30 + NODE / 2;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            boolean lit = ClientState.str(bosses.get(i), "state").equals("beaten");
            g.fill(nodes.get(i)[0] + NODE, lineY - 1, nodes.get(i + 1)[0], lineY + 1, lit ? 0xFF7CC860 : 0xFF3A3530);
        }
        long t = System.currentTimeMillis();
        for (int i = 0; i < nodes.size(); i++) {
            JsonObject b = bosses.get(i);
            int x = nodes.get(i)[0], y = nodes.get(i)[1];
            String state = ClientState.str(b, "state");
            boolean sel = ClientState.str(b, "id").equals(selected);
            boolean hover = mouseX >= x - 4 && mouseX < x + NODE + 4 && mouseY >= y - 4 && mouseY < y + NODE + 14;
            int border = switch (state) {
                case "beaten" -> 0xFF6FD060;
                case "current" -> 0xFFFFD84A;
                default -> 0xFF4A4440;
            };
            if (state.equals("current")) {
                // a soft pulsing glow behind the boss you're working towards
                int a = (int) (60 + 50 * Math.sin(t / 300.0));
                g.fill(x - 4, y - 4, x + NODE + 4, y + NODE + 4, (a << 24) | 0xFFC040);
            }
            if (sel || hover) g.fill(x - 2, y - 2, x + NODE + 2, y + NODE + 2, sel ? 0xFFFFFFFF : 0x80FFFFFF);
            g.fill(x, y, x + NODE, y + NODE, border);
            g.fill(x + 1, y + 1, x + NODE - 1, y + NODE - 1, state.equals("locked") ? 0xFF15131A : 0xFF241E16);
            g.renderItem(ClientState.icon(ClientState.str(b, "icon")), x + (NODE - 16) / 2, y + (NODE - 16) / 2);
            if (state.equals("locked")) g.fill(x + 1, y + 1, x + NODE - 1, y + NODE - 1, 0xB0101014);
            if (state.equals("beaten")) g.drawString(font, "✔", x + NODE - 7, y - 3, 0xFF7CFC7C, true);
            String label = state.equals("current") ? "NOW" : String.valueOf(ClientState.integer(b, "number"));
            int color = state.equals("current") ? 0xFFFFD84A : state.equals("beaten") ? 0xFF8CD880 : 0xFF707070;
            g.drawString(font, label, x + (NODE - font.width(label)) / 2, y + NODE + 4, color, state.equals("current"));
        }
    }

    /** The picked boss: name and state, where, the road to the fight, and what it unlocks. */
    private void renderCard(GuiGraphics g) {
        JsonObject b = boss(selected);
        String state = ClientState.str(b, "state");
        int x = left + 10;
        int y = top + 82;
        int right = left + panelW - 10;
        int colW = (right - x) * 3 / 5;
        int ux = x + colW + 10;
        int uw = right - ux;
        String name = ClientState.str(b, "name");
        g.drawString(font, Panels.fit(font, name, colW), x, y, 0xFFFFD84A, true);
        String chip = switch (state) {
            case "beaten" -> "§aBEATEN";
            case "current" -> "§6YOUR NEXT BOSS";
            default -> "§8LOCKED";
        };
        g.drawString(font, chip, x + Math.min(colW - font.width(chip), font.width(name) + 8), y, 0xFFFFFFFF, false);
        y += 12;
        String sub = "Boss " + ClientState.integer(b, "number") + " of " + bosses.size() + " · " + ClientState.str(b, "where")
                + " · " + ClientState.integer(b, "coins") + " coins";
        if (font.width(sub) > right - x) problems.add("boss path sub line cut: " + sub);
        g.drawString(font, Panels.fit(font, sub, right - x), x, y, 0xFF9AB8D0, false);
        y += 11;
        // the ready level is the first step of the road ("Get to Lv 10"), so it isn't repeated up here
        String needs = ClientState.str(b, "needs");
        if (state.equals("locked") && !needs.isEmpty()) {
            g.drawString(font, Panels.fit(font, needs + ".", right - x), x, y, 0xFFD08070, false);
            y += 11;
        }
        y += 4;
        int bottom = top + panelH - 32;
        String roadHeader = state.equals("beaten") ? "HOW YOU GOT THERE" : "ROAD TO THE FIGHT";
        g.drawString(font, roadHeader, x, y, 0xFFD8B060, false);
        g.drawString(font, state.equals("beaten") ? "UNLOCKED" : "BEATING IT UNLOCKS", ux, y, 0xFFD8B060, false);
        int listTop = y + 12;
        // both lists as wrapped lines first, so a short screen can scroll them instead of cutting them off
        List<FormattedCharSequence> stepLines = new ArrayList<>();
        List<Integer> stepColors = new ArrayList<>();
        if (b.has("steps")) {
            for (JsonElement e : b.getAsJsonArray("steps")) {
                JsonObject s = e.getAsJsonObject();
                String st = ClientState.str(s, "state");
                String mark = st.equals("done") ? "✔ " : st.equals("now") ? "▶ " : "○ ";
                int color = st.equals("done") ? 0xFF7CFC7C : st.equals("now") ? 0xFFFFE070 : 0xFF8A8A8A;
                for (FormattedCharSequence line : font.split(Component.literal(mark + ClientState.str(s, "text")), colW - 4)) {
                    stepLines.add(line);
                    stepColors.add(color);
                }
            }
        }
        List<FormattedCharSequence> unlockLines = new ArrayList<>();
        JsonArray unlocks = b.has("unlocks") ? b.getAsJsonArray("unlocks") : new JsonArray();
        for (JsonElement e : unlocks) unlockLines.addAll(font.split(Component.literal("• " + e.getAsString()), uw));
        int view = bottom - listTop;
        int content = Math.max(stepLines.size(), unlockLines.size()) * 10;
        maxScroll = Math.max(0, content - view);
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        if (view < 30) problems.add("boss path has no room for its road and unlocks for " + name);
        g.enableScissor(left + 4, listTop, left + panelW - 4, bottom);
        for (int i = 0; i < stepLines.size(); i++) g.drawString(font, stepLines.get(i), x + 2, listTop + i * 10 - scroll, stepColors.get(i), false);
        for (int i = 0; i < unlockLines.size(); i++) g.drawString(font, unlockLines.get(i), ux, listTop + i * 10 - scroll, 0xFFD8D8DE, false);
        g.disableScissor();
        if (maxScroll > 0) {
            // like a quest log: a small arrow says there is more, the mouse wheel scrolls
            String more = scroll < maxScroll ? "▼ scroll" : "▲ scroll";
            g.drawString(font, more, x + font.width(roadHeader) + 8, y, 0xFF9AB8D0, false);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.round(scrollY * 10)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    @Override
    public List<String> textProblems() {
        return problems;
    }
}
