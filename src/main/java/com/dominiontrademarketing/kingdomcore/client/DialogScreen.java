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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: an NPC talking to the player, or the welcome guide. Buttons run /kingdom commands on the server.
 * The panel never grows past the screen: when the words and buttons don't fit, they scroll (mouse wheel or drag the bar).
 */
public class DialogScreen extends Screen implements LayoutCheck {
    private static final int BUTTON_H = 20;
    private static final int BUTTON_STEP = BUTTON_H + 4;
    private static final int HEADER = 34;
    private static final int FOOTER = 6;
    private static final int LINE = 10;
    private final JsonObject data;
    private final ItemStack icon;
    private final List<FormattedCharSequence> text = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>();
    private final List<Integer> buttonOffsets = new ArrayList<>();
    private int left;
    private int top;
    private int panelW;
    private int panelH;
    private int contentH;
    private int scroll;
    private boolean dragging;

    public DialogScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.icon = ClientState.icon(ClientState.str(data, "icon"));
    }

    @Override
    protected void init() {
        panelW = Math.min(320, width - 20);
        text.clear();
        buttons.clear();
        buttonOffsets.clear();
        for (JsonElement e : data.getAsJsonArray("lines")) {
            String line = e.getAsString();
            if (line.isEmpty()) {
                text.add(FormattedCharSequence.EMPTY);
            } else {
                text.addAll(font.split(Component.literal(line), panelW - 26));
            }
        }
        List<JsonObject> defs = new ArrayList<>();
        for (JsonElement e : data.getAsJsonArray("buttons")) defs.add(e.getAsJsonObject());
        int textH = text.size() * LINE + 6;
        contentH = textH + defs.size() * BUTTON_STEP;
        panelH = Math.min(HEADER + contentH + FOOTER, height - 12);
        left = (width - panelW) / 2;
        top = Math.max(6, (height - panelH) / 2);
        int offset = textH;
        for (JsonObject b : defs) {
            String command = ClientState.str(b, "command");
            Button.Builder builder = Button.builder(Component.literal(ClientState.str(b, "label")), btn -> run(command))
                    .bounds(left + 20, 0, panelW - 40, BUTTON_H);
            String hint = ClientState.str(b, "hint");
            if (!hint.isEmpty()) builder.tooltip(Tooltip.create(Component.literal(hint)));
            Button button = addRenderableWidget(builder.build());
            buttons.add(button);
            buttonOffsets.add(offset);
            offset += BUTTON_STEP;
        }
        // Long dialogs open scrolled to the top; a resize keeps the place.
        setScroll(scroll);
    }

    private int viewTop() {
        return top + HEADER;
    }

    private int viewH() {
        return panelH - HEADER - FOOTER;
    }

    private int maxScroll() {
        return Math.max(0, contentH - viewH());
    }

    private void setScroll(int value) {
        scroll = Mth.clamp(value, 0, maxScroll());
        int vTop = viewTop();
        int vBottom = vTop + viewH();
        for (int i = 0; i < buttons.size(); i++) {
            Button b = buttons.get(i);
            int y = vTop + buttonOffsets.get(i) - scroll;
            b.setY(y);
            // only whole buttons can be seen and clicked, so nothing is clicked through the panel edge
            b.visible = y >= vTop && y + BUTTON_H <= vBottom;
        }
    }

    private void run(String command) {
        Minecraft mc = Minecraft.getInstance();
        onClose();
        if (!command.isEmpty() && mc.player != null) mc.player.connection.sendCommand(command);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        setScroll(scroll - (int) Math.round(scrollY * BUTTON_STEP));
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (maxScroll() > 0 && button == 0 && mouseX >= barX() - 2 && mouseX <= barX() + 6
                && mouseY >= viewTop() && mouseY <= viewTop() + viewH()) {
            dragging = true;
            dragTo(mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragTo(double mouseY) {
        double f = (mouseY - viewTop() - thumbH() / 2.0) / Math.max(1, viewH() - thumbH());
        setScroll((int) Math.round(f * maxScroll()));
    }

    private int barX() {
        return left + panelW - 8;
    }

    private int thumbH() {
        return Math.max(12, viewH() * viewH() / Math.max(1, contentH));
    }

    /** The speaker's painted portrait, if the server named one and the client has it. */
    private ResourceLocation portrait() {
        String path = ClientState.str(data, "portrait");
        ResourceLocation id = path.isEmpty() ? null : ResourceLocation.tryParse(path);
        return id != null && Minecraft.getInstance().getResourceManager().getResource(id).isPresent() ? id : null;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Panels.panel(g, left, top, panelW, panelH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ResourceLocation face = portrait();
        if (face != null) {
            // the painted portrait sits in a small gold frame
            g.fill(left + 7, top + 3, left + 31, top + 27, 0xFFC9A04A);
            g.blit(face, left + 8, top + 4, 0, 0, 22, 22, 22, 22);
        } else {
            g.renderItem(icon, left + 10, top + 9);
        }
        g.drawString(font, title, left + 36, top + 13, 0xFFFFD84A, true);
        g.fill(left + 10, top + 28, left + panelW - 10, top + 29, 0x80E0B040);
        int vTop = viewTop();
        int vBottom = vTop + viewH();
        g.enableScissor(left, vTop, left + panelW, vBottom);
        int y = vTop - scroll;
        for (FormattedCharSequence line : text) {
            if (y + LINE > vTop && y < vBottom) g.drawString(font, line, left + 10, y, 0xFFE8E8E8, true);
            y += LINE;
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            int x = barX();
            g.fill(x, vTop, x + 4, vBottom, 0x60000000);
            int th = thumbH();
            int ty = vTop + (int) ((long) (viewH() - th) * scroll / maxScroll());
            g.fill(x, ty, x + 4, ty + th, 0xFFE0B040);
            String hint = "scroll ↕";
            g.drawString(font, hint, left + panelW - 12 - font.width(hint), top + 13, 0xFF909090, true);
        }
    }

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
