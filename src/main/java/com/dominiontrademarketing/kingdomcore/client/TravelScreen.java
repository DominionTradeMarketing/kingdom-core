package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Client only: the Fast Travel map (R, or /kingdom travel). Left: a north-up map of every travel point (town, your
 * kingdom, boss gates) around you, laid out by their real x/z. Right: the same points as a list with distance and
 * cost. Pick one on the map or in the list, then Travel. Locked gates are greyed out until you walk to them once.
 * The server does every check again, so this screen only asks.
 */
public class TravelScreen extends Screen implements LayoutCheck {
    private static final int ROW = 22;
    private static final int GOLD = 0xFFE0B040;
    private static final net.minecraft.resources.ResourceLocation TOWN = tex("town");
    private static final net.minecraft.resources.ResourceLocation KINGDOM = tex("kingdom");
    private static final net.minecraft.resources.ResourceLocation GATE = tex("gate");
    private static final net.minecraft.resources.ResourceLocation GATE_LOCKED = tex("gate_locked");

    private static net.minecraft.resources.ResourceLocation tex(String name) {
        return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("kingdom_core", "textures/gui/travel/" + name + ".png");
    }

    /** The painted icon for a point (64x64 textures from the person's Gemini art): bell, banner, open gate, locked gate. */
    private static net.minecraft.resources.ResourceLocation iconFor(JsonObject p) {
        return switch (ClientState.str(p, "kind")) {
            case "town" -> TOWN;
            case "kingdom" -> KINGDOM;
            default -> ClientState.bool(p, "unlocked") ? GATE : GATE_LOCKED;
        };
    }

    private static void drawIcon(GuiGraphics g, JsonObject p, int x, int y, int size) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(iconFor(p), x, y, size, size, 0f, 0f, 64, 64, 64, 64);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    private final List<JsonObject> points = new ArrayList<>();
    private final int hereX;
    private final int hereZ;
    private final boolean overworld;
    private final long coins;
    private final String blocked;
    private int selected;
    private int listScroll;

    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int mapX;
    private int mapY;
    private int mapSize;
    private int listX;
    private int listW;
    private int visibleRows;
    private double centerX;
    private double centerZ;
    private double blocksPerPixel = 1;
    private Button travelButton;

    public TravelScreen(JsonObject data) {
        super(Component.literal("Fast Travel"));
        if (data.has("points")) for (JsonElement e : data.getAsJsonArray("points")) points.add(e.getAsJsonObject());
        var here = data.has("here") ? data.getAsJsonArray("here") : null;
        hereX = here != null && here.size() == 2 ? here.get(0).getAsInt() : 0;
        hereZ = here != null && here.size() == 2 ? here.get(1).getAsInt() : 0;
        overworld = ClientState.bool(data, "overworld");
        coins = data.has("coins") ? data.get("coins").getAsLong() : 0;
        blocked = ClientState.str(data, "blocked");
        selected = 0;
        for (int i = 0; i < points.size(); i++) {
            JsonObject p = points.get(i);
            if (ClientState.bool(p, "unlocked") && !ClientState.bool(p, "here")) {
                selected = i;
                break;
            }
        }
    }

    @Override
    protected void init() {
        panelW = Math.min(460, width - 12);
        int inset = KingdomMenu.inset(this);
        panelH = Math.min(270, height - inset - 12);
        left = (width - panelW) / 2;
        top = inset + (height - inset - panelH) / 2;
        mapX = left + 8;
        mapY = top + 34;
        mapSize = Math.max(60, Math.min(panelH - 42, (panelW - 24) / 2));
        listX = mapX + mapSize + 8;
        listW = left + panelW - 8 - listX;
        visibleRows = Math.max(1, (panelH - 34 - 28) / ROW);
        if (selected >= listScroll + visibleRows) listScroll = selected - visibleRows + 1;
        fitMap();
        int by = top + panelH - 22;
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + panelW - 56, by, 48, 16).build());
        travelButton = addRenderableWidget(Button.builder(Component.literal("Travel"), b -> travel())
                .bounds(left + panelW - 56 - 64, by, 60, 16).build());
        updateButton();
    }

    /** Centers and scales the map so every point (and you, in the overworld) fits with a margin. */
    private void fitMap() {
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (JsonObject p : points) {
            int x = ClientState.integer(p, "x"), z = ClientState.integer(p, "z");
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        if (overworld || points.isEmpty()) {
            minX = Math.min(minX, hereX);
            maxX = Math.max(maxX, hereX);
            minZ = Math.min(minZ, hereZ);
            maxZ = Math.max(maxZ, hereZ);
        }
        centerX = (minX + maxX) / 2;
        centerZ = (minZ + maxZ) / 2;
        double span = Math.max(200, Math.max(maxX - minX, maxZ - minZ));
        blocksPerPixel = span / Math.max(1, mapSize - 28);
    }

    private int sx(double x) {
        return mapX + mapSize / 2 + (int) Math.round((x - centerX) / blocksPerPixel);
    }

    private int sy(double z) {
        return mapY + mapSize / 2 + (int) Math.round((z - centerZ) / blocksPerPixel);
    }

    private boolean canTravel(JsonObject p) {
        return blocked.isEmpty() && ClientState.bool(p, "unlocked") && !ClientState.bool(p, "here")
                && coins >= ClientState.integer(p, "cost");
    }

    private void updateButton() {
        if (travelButton != null) travelButton.active = !points.isEmpty() && canTravel(points.get(selected));
    }

    /** Picks a point by id (the CI play test uses this the way a player clicks it). */
    public boolean select(String id) {
        for (int i = 0; i < points.size(); i++) {
            if (ClientState.str(points.get(i), "id").equals(id)) {
                selected = i;
                if (selected < listScroll) listScroll = selected;
                if (selected >= listScroll + visibleRows) listScroll = selected - visibleRows + 1;
                updateButton();
                return true;
            }
        }
        return false;
    }

    /** True if point {@code id} is on the map and unlocked. */
    public boolean isUnlocked(String id) {
        for (JsonObject p : points) if (ClientState.str(p, "id").equals(id)) return ClientState.bool(p, "unlocked");
        return false;
    }

    private void travel() {
        if (points.isEmpty()) return;
        JsonObject p = points.get(selected);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand("kingdom travel to " + ClientState.str(p, "id"));
        onClose();
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.renderItem(ClientState.icon("minecraft:compass"), left + 10, top + 9);
        g.drawString(font, "Fast Travel", left + 32, top + 13, 0xFFFFD84A, true);
        String coinText = coins + " coins";
        g.drawString(font, coinText, left + panelW - 10 - font.width(coinText), top + 13, 0xFFFFE680, true);
        g.fill(left + 10, top + 28, left + panelW - 10, top + 29, 0x80E0B040);

        JsonObject hovered = renderMap(g, mouseX, mouseY);
        renderList(g, mouseX, mouseY);

        int by = top + panelH - 18;
        int textW = travelButton.getX() - listX - 6;
        if (!blocked.isEmpty()) {
            g.drawString(font, Panels.fit(font, blocked, textW), listX, by, 0xFFFF7070, true);
        } else if (!points.isEmpty()) {
            JsonObject p = points.get(selected);
            String info = !ClientState.bool(p, "unlocked") ? "Locked"
                    : ClientState.bool(p, "here") ? "You're here"
                    : costText(p);
            g.drawString(font, Panels.fit(font, info, textW), listX, by, 0xFFB0B0B0, true);
        }
        if (hovered != null) g.renderComponentTooltip(font, tooltip(hovered), mouseX, mouseY);
    }

    private static String costText(JsonObject p) {
        int cost = ClientState.integer(p, "cost");
        return cost <= 0 ? "Free" : cost + " coins";
    }

    private List<Component> tooltip(JsonObject p) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(ClientState.str(p, "name")).withStyle(s -> s.withColor(0xFFD84A)));
        lines.add(Component.literal(ClientState.integer(p, "x") + ", " + ClientState.integer(p, "z")).withStyle(s -> s.withColor(0xA0A0A0)));
        int d = ClientState.integer(p, "distance");
        if (d >= 0) lines.add(Component.literal(String.format(Locale.ROOT, "%,d blocks away", d)));
        if (ClientState.bool(p, "unlocked")) lines.add(Component.literal(costText(p)).withStyle(s -> s.withColor(0xFFE680)));
        lines.add(Component.literal(ClientState.str(p, "hint")).withStyle(s -> s.withColor(0xA0A0A0)));
        return lines;
    }

    /** Draws the map. Returns the point under the mouse, or null. */
    private JsonObject renderMap(GuiGraphics g, int mouseX, int mouseY) {
        int x0 = mapX, y0 = mapY, x1 = mapX + mapSize, y1 = mapY + mapSize;
        g.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, 0xFF8A6A2A);
        g.fill(x0, y0, x1, y1, 0xFF2B3A26);
        for (int i = 1; i < 4; i++) {
            int gx = x0 + mapSize * i / 4, gy = y0 + mapSize * i / 4;
            g.fill(gx, y0, gx + 1, y1, 0x2AFFFFFF);
            g.fill(x0, gy, x1, gy + 1, 0x2AFFFFFF);
        }
        g.drawString(font, "N", x0 + mapSize / 2 - 2, y0 + 3, GOLD, true);
        String scale = String.format(Locale.ROOT, "%,d blocks", (int) Math.round(blocksPerPixel * mapSize / 4));
        g.fill(x0 + 4, y1 - 5, x0 + 4 + mapSize / 4, y1 - 4, 0xC0FFFFFF);
        g.drawString(font, scale, x0 + 4, y1 - 15, 0xFFD0D0D0, true);

        g.enableScissor(x0, y0, x1, y1);
        // dotted lines from you to the selected point
        if (overworld && !points.isEmpty()) {
            JsonObject p = points.get(selected);
            int ax = sx(hereX), ay = sy(hereZ), bx = sx(ClientState.integer(p, "x")), byy = sy(ClientState.integer(p, "z"));
            int steps = Math.max(1, (int) Math.hypot(bx - ax, byy - ay) / 4);
            for (int i = 0; i <= steps; i += 1) {
                int px = ax + (bx - ax) * i / steps, py = ay + (byy - ay) * i / steps;
                g.fill(px, py, px + 1, py + 1, 0xA0FFD84A);
            }
        }
        JsonObject hovered = null;
        for (int i = 0; i < points.size(); i++) {
            JsonObject p = points.get(i);
            int px = sx(ClientState.integer(p, "x")), py = sy(ClientState.integer(p, "z"));
            boolean unlocked = ClientState.bool(p, "unlocked");
            if (i == selected) {
                g.fill(px - 10, py - 10, px + 10, py + 10, GOLD);
                g.fill(px - 9, py - 9, px + 9, py + 9, 0xFF2B3A26);
            }
            drawIcon(g, p, px - 9, py - 9, 18);
            if (!unlocked) g.fill(px - 9, py - 9, px + 9, py + 9, 0x60101010);
            if (Math.abs(mouseX - px) <= 9 && Math.abs(mouseY - py) <= 9 && mouseX >= x0 && mouseX < x1 && mouseY >= y0 && mouseY < y1) hovered = p;
        }
        if (overworld) {
            int px = sx(hereX), py = sy(hereZ);
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(px - 3, py - 3, px + 3, py + 3, 0xFFFFFFFF);
            g.fill(px - 2, py - 2, px + 2, py + 2, 0xFFE03030);
            g.pose().popPose();
        }
        g.disableScissor();
        if (!overworld) g.drawString(font, Panels.fit(font, "You're not in the overworld", mapSize - 8), x0 + 4, y0 + 14, 0xFFB0B0B0, true);
        return hovered;
    }

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        int y0 = mapY;
        if (points.isEmpty()) {
            g.drawString(font, "No travel points yet.", listX + 4, y0 + 4, 0xFFB0B0B0, true);
            return;
        }
        for (int i = listScroll; i < points.size() && i < listScroll + visibleRows; i++) {
            JsonObject p = points.get(i);
            int y = y0 + (i - listScroll) * ROW;
            boolean hover = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + ROW - 2;
            if (i == selected) g.fill(listX, y, listX + listW, y + ROW - 2, 0x60E0B040);
            else if (hover) g.fill(listX, y, listX + listW, y + ROW - 2, 0x30FFFFFF);
            boolean unlocked = ClientState.bool(p, "unlocked");
            drawIcon(g, p, listX + 1, y + 1, 18);
            g.drawString(font, Panels.fit(font, ClientState.str(p, "name"), listW - 24), listX + 22, y + 2, unlocked ? 0xFFFFFFFF : 0xFF808080, true);
            int d = ClientState.integer(p, "distance");
            String sub = !unlocked ? "Locked: walk there once"
                    : ClientState.bool(p, "here") ? "You're here"
                    : (d >= 0 ? String.format(Locale.ROOT, "%,d blocks · ", d) : "") + costText(p);
            g.drawString(font, Panels.fit(font, sub, listW - 24), listX + 22, y + 11, unlocked ? 0xFFB0B0B0 : 0xFF707070, false);
        }
        if (points.size() > visibleRows) {
            String more = (listScroll + 1) + "-" + Math.min(points.size(), listScroll + visibleRows) + " of " + points.size();
            g.drawString(font, more, listX + listW - font.width(more), y0 - 10, 0xFF909090, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            // the map: nearest icon under the click
            if (mouseX >= mapX && mouseX < mapX + mapSize && mouseY >= mapY && mouseY < mapY + mapSize) {
                for (int i = 0; i < points.size(); i++) {
                    JsonObject p = points.get(i);
                    if (Math.abs(mouseX - sx(ClientState.integer(p, "x"))) <= 9 && Math.abs(mouseY - sy(ClientState.integer(p, "z"))) <= 9) {
                        select(ClientState.str(p, "id"));
                        return true;
                    }
                }
            }
            // the list
            if (mouseX >= listX && mouseX < listX + listW && mouseY >= mapY && mouseY < mapY + visibleRows * ROW) {
                int i = listScroll + (int) ((mouseY - mapY) / ROW);
                if (i >= 0 && i < points.size()) {
                    select(ClientState.str(points.get(i), "id"));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, points.size() - visibleRows);
        listScroll = Math.max(0, Math.min(max, listScroll - (int) Math.signum(scrollY)));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
