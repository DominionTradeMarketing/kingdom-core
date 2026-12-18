package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Client only: map of the main town (P). A picture of the town seen from above with every building's name on
 * it and where you are. Click a name and an arrow on the HUD leads you there. Play test 2026-12-16: "the town
 * buildings should have their name on the map, it's too difficult to find out where to go".
 */
public class TownMapScreen extends Screen implements LayoutCheck {
    /** Top-down picture of the town made by tools/town/render.py, 2 pixels per block. */
    public static final ResourceLocation MAP = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/gui/town_map.png");
    private static final int TEX = 600;

    private record Place(int index, String name, int x, int z) {}

    private final List<Place> places = new ArrayList<>();
    private final int originX, originZ, sizeX, sizeZ;
    private int left, top, side;
    private int hovered = -1;

    public TownMapScreen(JsonObject town) {
        super(Component.literal("Town Map"));
        originX = town.get("x").getAsInt();
        originZ = town.get("z").getAsInt();
        sizeX = town.get("w").getAsInt();
        sizeZ = town.get("d").getAsInt();
        int i = 0;
        for (JsonElement e : town.getAsJsonArray("places")) {
            JsonObject p = e.getAsJsonObject();
            places.add(new Place(i++, p.get("name").getAsString(), p.get("x").getAsInt(), p.get("z").getAsInt()));
        }
    }

    /** Opens the map if the server has told this client where the town is. */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        JsonObject state = ClientState.get();
        if (state.has("town") && state.get("town").isJsonObject()) {
            mc.setScreen(new TownMapScreen(state.getAsJsonObject("town")));
        } else if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal("The town hasn't been built yet."), true);
        }
    }

    @Override
    protected void init() {
        int inset = KingdomMenu.inset(this);
        side = Math.max(120, Math.min(width - 20, height - inset - 48));
        left = (width - side) / 2;
        top = inset + 26;
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left - 4, top - 22, side + 8, side + 40};
    }

    private int sx(double relX) {
        return left + (int) Math.round(relX * side / sizeX);
    }

    private int sy(double relZ) {
        return top + (int) Math.round(relZ * side / sizeZ);
    }

    /** Whether a name box at (bx, by) of width w would touch one of the first {@code n} boxes already placed. */
    private static boolean covers(int[][] box, int n, int bx, int by, int w) {
        for (int i = 0; i < n; i++) {
            if (bx < box[i][0] + box[i][2] + 1 && box[i][0] < bx + w + 1 && by < box[i][1] + 12 && box[i][1] < by + 12) return true;
        }
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.fill(left - 4, top - 22, left + side + 4, top + side + 18, 0xE0101018);
        g.fill(left - 4, top - 22, left + side + 4, top - 21, 0xFFE0B040);
        g.drawCenteredString(font, "Town Map", width / 2, top - 16, 0xFFE0B040);
        g.blit(MAP, left, top, side, side, 0, 0, TEX, TEX, TEX, TEX);
        // names: a dot on the building and its name in a dark box, so they read on any part of the map
        hovered = -1;
        // neighbours (the Workshop stands next to the Blacksmith) never share a spot: a name that would cover
        // one already placed goes under its dot instead, or further down
        int[][] box = new int[places.size()][];
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            int x = sx(p.x() + 0.5), y = sy(p.z() + 0.5);
            int w = font.width(p.name());
            int bx = Math.max(left, Math.min(left + side - w - 4, x - w / 2 - 2));
            int by = y - 13;
            for (int tries = 0; tries < 6 && covers(box, i, bx, by, w + 4); tries++) by = tries == 0 ? y + 4 : by + 12;
            box[i] = new int[] {bx, by, w + 4};
            if (mouseX >= bx && mouseX <= bx + w + 4 && mouseY >= by && mouseY <= by + 11) hovered = p.index();
        }
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            int x = sx(p.x() + 0.5), y = sy(p.z() + 0.5);
            int w = font.width(p.name());
            int bx = box[i][0];
            int by = box[i][1];
            boolean hot = p.index() == hovered;
            g.fill(x - 2, y - 2, x + 3, y + 3, 0xFF000000);
            g.fill(x - 1, y - 1, x + 2, y + 2, hot ? 0xFFFFFFFF : 0xFFE0B040);
            g.fill(bx, by, bx + w + 4, by + 11, hot ? 0xF0503818 : 0xC0000000);
            g.drawString(font, p.name(), bx + 2, by + 2, hot ? HudStyle.TEXT : 0xFFFFE080, false);
        }
        // you are here
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            double rx = mc.player.getX() - originX, rz = mc.player.getZ() - originZ;
            if (rx >= 0 && rz >= 0 && rx < sizeX && rz < sizeZ) {
                int x = sx(rx), y = sy(rz);
                g.fill(x - 3, y - 3, x + 4, y + 4, 0xFF000000);
                g.fill(x - 2, y - 2, x + 3, y + 3, 0xFF40C0FF);
                double yaw = Math.toRadians(mc.player.getYRot());
                int hx = x + (int) Math.round(-Math.sin(yaw) * 7), hy = y + (int) Math.round(Math.cos(yaw) * 7);
                g.fill(hx - 1, hy - 1, hx + 2, hy + 2, 0xFF40C0FF);
                // "You" goes on the first free side of the dot: standing at a gate or shop, it used to sit on that
                // place's name (right, then left, below, above, then further out)
                int yw = font.width("You");
                int[][] spots = {{x + 5, y - 4}, {x - 6 - yw, y - 4}, {x - yw / 2, y + 6}, {x - yw / 2, y - 14},
                        {x + 5, y + 10}, {x + 5, y - 18}, {x - 6 - yw, y + 10}, {x - 6 - yw, y - 18}};
                int[] at = spots[0];
                for (int[] spot : spots) {
                    boolean free = spot[0] >= left && spot[0] + yw <= left + side;
                    for (int[] b : box) {
                        if (!free) break;
                        if (b != null && spot[0] - 2 < b[0] + b[2] && spot[0] + yw + 2 > b[0] && spot[1] - 2 < b[1] + 11 && spot[1] + 10 > b[1]) free = false;
                    }
                    if (free) {
                        at = spot;
                        break;
                    }
                }
                HudStyle.outlined(g, font, "You", at[0], at[1], HudStyle.WHERE);
            } else {
                g.drawCenteredString(font, "You are outside the town walls", width / 2, top + side + 6, 0xFFB0B0B0);
            }
        }
        String hint = hovered >= 0 ? "Click to get an arrow to the " + places.get(hovered).name() : "Click a place to get an arrow to it.  P or Esc closes.";
        if (mc.player == null || insideTown(mc)) g.drawCenteredString(font, hint, width / 2, top + side + 6, 0xFFB0B0B0);
    }

    private boolean insideTown(Minecraft mc) {
        double rx = mc.player.getX() - originX, rz = mc.player.getZ() - originZ;
        return rx >= 0 && rz >= 0 && rx < sizeX && rz < sizeZ;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && hovered >= 0) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) mc.player.connection.sendCommand("kingdom town track place " + hovered);
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (TownClient.isMapKey(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
