package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Client only: an NPC talking to the player, or the welcome guide. Buttons run /kingdom commands on the server. */
public class DialogScreen extends Screen {
    private static final int BUTTON_H = 20;
    private final JsonObject data;
    private final ItemStack icon;
    private final List<FormattedCharSequence> text = new ArrayList<>();
    private int left;
    private int top;
    private int panelW;
    private int panelH;

    public DialogScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.icon = ClientState.icon(ClientState.str(data, "icon"));
    }

    @Override
    protected void init() {
        panelW = Math.min(320, width - 20);
        text.clear();
        for (JsonElement e : data.getAsJsonArray("lines")) {
            String line = e.getAsString();
            if (line.isEmpty()) {
                text.add(FormattedCharSequence.EMPTY);
            } else {
                text.addAll(font.split(Component.literal(line), panelW - 20));
            }
        }
        List<JsonObject> buttons = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("buttons")) buttons.add(e.getAsJsonObject());
        panelH = 34 + text.size() * 10 + 6 + buttons.size() * (BUTTON_H + 4) + 6;
        left = (width - panelW) / 2;
        top = Math.max(6, (height - panelH) / 2);
        int by = top + 34 + text.size() * 10 + 6;
        for (JsonObject b : buttons) {
            String command = ClientState.str(b, "command");
            Button.Builder builder = Button.builder(Component.literal(ClientState.str(b, "label")), btn -> run(command))
                    .bounds(left + 20, by, panelW - 40, BUTTON_H);
            String hint = ClientState.str(b, "hint");
            if (!hint.isEmpty()) builder.tooltip(Tooltip.create(Component.literal(hint)));
            addRenderableWidget(builder.build());
            by += BUTTON_H + 4;
        }
    }

    private void run(String command) {
        Minecraft mc = Minecraft.getInstance();
        onClose();
        if (!command.isEmpty() && mc.player != null) mc.player.connection.sendCommand(command);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.renderItem(icon, left + 10, top + 9);
        g.drawString(font, title, left + 32, top + 13, 0xFFFFD84A, true);
        g.fill(left + 10, top + 28, left + panelW - 10, top + 29, 0x80E0B040);
        int y = top + 34;
        for (FormattedCharSequence line : text) {
            g.drawString(font, line, left + 10, y, 0xFFE8E8E8, true);
            y += 10;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
