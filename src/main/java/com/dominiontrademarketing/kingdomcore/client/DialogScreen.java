package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.dominiontrademarketing.kingdomcore.rules.DialogLayout;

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
    private static final int BUTTON_H = DialogLayout.BUTTON_H;
    private final JsonObject data;
    private final ItemStack icon;
    private final List<FormattedCharSequence> text = new ArrayList<>();
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int scroll;
    private int maxScroll;

    public DialogScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.icon = ClientState.icon(ClientState.str(data, "icon"));
    }

    @Override
    protected void init() {
        List<JsonObject> buttons = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("buttons")) buttons.add(e.getAsJsonObject());
        // wrap the text to the one-column width first; a two-column panel is wider, so it still fits
        wrap(Math.min(320, width - 20));
        DialogLayout.Fit fit = DialogLayout.fit(width, height, text.size(), buttons.size());
        if (fit.columns() > 1) wrap(fit.panelW());
        fit = DialogLayout.fit(width, height, text.size(), buttons.size());
        panelW = fit.panelW();
        panelH = fit.panelH();
        left = fit.left();
        top = fit.top();
        scroll = Math.max(0, Math.min(scroll, fit.rows() - fit.visibleRows()));
        maxScroll = fit.rows() - fit.visibleRows();
        int by = fit.buttonsTop(text.size());
        for (int i = 0; i < buttons.size(); i++) {
            int row = i / fit.columns() - scroll, col = i % fit.columns();
            if (row < 0 || row >= fit.visibleRows()) continue;
            JsonObject b = buttons.get(i);
            String command = ClientState.str(b, "command");
            Button.Builder builder = Button.builder(Component.literal(ClientState.str(b, "label")), btn -> run(command))
                    .bounds(left + 20 + col * (fit.buttonW() + DialogLayout.GAP), by + row * (BUTTON_H + DialogLayout.GAP), fit.buttonW(), BUTTON_H);
            String hint = ClientState.str(b, "hint");
            if (!hint.isEmpty()) builder.tooltip(Tooltip.create(Component.literal(hint)));
            addRenderableWidget(builder.build());
        }
    }

    private void wrap(int w) {
        text.clear();
        for (JsonElement e : data.getAsJsonArray("lines")) {
            String line = e.getAsString();
            if (line.isEmpty()) {
                text.add(FormattedCharSequence.EMPTY);
            } else {
                text.addAll(font.split(Component.literal(line), w - 20));
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll <= 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int next = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(scrollY)));
        if (next != scroll) {
            scroll = next;
            rebuildWidgets();
        }
        return true;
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
        if (maxScroll > 0) {
            String more = (scroll > 0 ? "\u25B2 " : "") + "scroll for more" + (scroll < maxScroll ? " \u25BC" : "");
            g.drawString(font, more, left + panelW - 10 - font.width(more), top + 13, 0xFFB0B0B0, true);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
