package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * Client only: an NPC talking to the player, or the welcome guide.
 *
 * <p>Laid out like an RPG conversation menu: the NPC's name and role, ONE short line in quotes, a row of
 * status pills (party, curse, bosses beaten...), then a list of choices. Each choice is a row with an
 * icon, a label and one short detail; choices that can't be used yet are greyed out and say why.
 * Number keys 1-9 pick a choice, Esc closes. Long lists scroll.
 */
public class DialogScreen extends Screen implements LayoutCheck {
    /** Row with a label only; rows with a detail grow by one line per wrapped detail line. */
    private static final int ROW_H = 20;
    private static final int ROW_GAP = 3;
    private static final int SECTION_H = 18;
    private static final int HEADER = 32;
    private static final int FOOTER = HudStyle.FOOTER_H + 2;
    /** Line height for text blocks: 9 px font + 3 px leading (docs/ui-design-system.md: 12 for paragraphs). */
    private static final int LINE = 12;
    private static final int PARA = 5;
    /** A detail wraps to at most this many lines; longer text is a bug the layout check reports. */
    private static final int MAX_DETAIL_LINES = 3;

    private final JsonObject data;
    private final ItemStack icon;
    private final List<FormattedCharSequence> greeting = new ArrayList<>();
    /** Text lines above the rows: {kind, line}, kind 0 = text, 1 = heading, 2 = paragraph gap. */
    private final List<Note> notes = new ArrayList<>();
    /** Small print under the rows (tips, commands). */
    private final List<Note> after = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    /** Chips laid out: {x, y, w, color, index}. */
    private final List<int[]> chipBoxes = new ArrayList<>();
    private final List<String> chipTexts = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<RowWidget> widgets = new ArrayList<>();
    private int left, top, panelW, panelH, contentH, introH, notesTop, afterTop;
    private int scroll;
    private boolean dragging;
    /** Width and height of the "this is you" pane beside the panel (the Wardrobe), 0 when not asked for or no room. */
    private int previewW, previewH;
    private static final int PREVIEW_W = 96, PREVIEW_GAP = 8;
    /** Optional painted picture (like the expedition map) at the top, with pins. */
    private ResourceLocation picture;
    private int picW, picH, picBlock;

    private record Note(int kind, FormattedCharSequence text, String plain) {}

    /**
     * One row. {@code info} rows only tell something (no number, normal colours); {@code locked} rows can't be used yet
     * (dimmed, with a tag saying why, like "Lv 5" or "Locked"). The detail is wrapped, never cut.
     */
    private record Row(String section, String label, List<FormattedCharSequence> labelLines, List<FormattedCharSequence> detail, ItemStack icon, String command,
                       boolean locked, boolean info, String tag, int offset, int number, int height) {}


    /** "party", "guide" or "kingdom" when this dialog is a tab of the Kingdom menu, else "". */
    public String menuTab() {
        return ClientState.str(data, "tab");
    }

    public DialogScreen(JsonObject data) {
        super(Component.literal(ClientState.str(data, "title")));
        this.data = data;
        this.icon = ClientState.icon(ClientState.str(data, "icon"));
    }

    @Override
    protected void init() {
        panelW = Math.min(330, width - 20);
        int inner = panelW - 24;
        greeting.clear();
        notes.clear();
        after.clear();
        problems.clear();
        chipBoxes.clear();
        chipTexts.clear();
        rows.clear();
        widgets.clear();

        String greet = HudStyle.readable(ClientState.str(data, "greeting"));
        if (!greet.isEmpty()) greeting.addAll(font.split(Component.literal("\u201C" + greet + "\u201D"), inner));
        String sub = ClientState.str(data, "subtitle");
        if (font.width(sub) > panelW - 44) problems.add("subtitle is cut off: " + sub);
        if (font.width(title) > panelW - 44) problems.add("title is cut off: " + title.getString());
        readNotes(data.getAsJsonArray("lines"), notes, inner);
        if (data.has("after")) readNotes(data.getAsJsonArray("after"), after, inner);

        // Optional picture first, as big as fits but never more than half the screen.
        picture = null;
        picBlock = 0;
        if (data.has("picture")) {
            JsonObject p = data.getAsJsonObject("picture");
            ResourceLocation id = ResourceLocation.tryParse(ClientState.str(p, "texture"));
            int texW = Math.max(1, ClientState.integer(p, "w"));
            int texH = Math.max(1, ClientState.integer(p, "h"));
            if (id != null && Minecraft.getInstance().getResourceManager().getResource(id).isPresent()) {
                int maxH = Math.max(40, Math.min(150, (height - KingdomMenu.inset(this) - 12 - HEADER - FOOTER) / 2));
                double scale = Math.min((panelW - 20) / (double) texW, maxH / (double) texH);
                picture = id;
                picW = Math.max(1, (int) Math.round(texW * scale));
                picH = Math.max(1, (int) Math.round(texH * scale));
                picBlock = picH + 8;
            }
        }

        // Intro: greeting, chips, notes.
        int y = picBlock;
        if (!greeting.isEmpty()) y += greeting.size() * LINE + 4;
        if (data.has("chips")) {
            int cx = 0;
            int cy = y;
            for (JsonElement e : data.getAsJsonArray("chips")) {
                JsonObject c = e.getAsJsonObject();
                String text = HudStyle.readable(ClientState.str(c, "text"));
                int w = font.width(text) + 10;
                if (cx > 0 && cx + w > inner) {
                    cx = 0;
                    cy += 14;
                }
                chipTexts.add(text);
                chipBoxes.add(new int[] {cx, cy, w, tone(ClientState.str(c, "tone")), chipTexts.size() - 1});
                cx += w + 4;
            }
            y = cy + 18;
        }
        notesTop = y;
        if (!notes.isEmpty()) y += notesHeight(notes) + 6;
        introH = y;

        int offset = y + 2;
        int number = 1;
        // Rows are laid out for the narrower width (with a scroll bar), so text never runs under it.
        int rowW = panelW - 16 - 6;
        for (JsonElement e : data.getAsJsonArray("buttons")) {
            JsonObject b = e.getAsJsonObject();
            if (b.has("section")) {
                rows.add(new Row(ClientState.str(b, "section"), "", List.of(), List.of(), ItemStack.EMPTY, "", true, false, "", offset, 0, SECTION_H));
                offset += SECTION_H;
                continue;
            }
            boolean locked = ClientState.bool(b, "locked");
            boolean info = ClientState.bool(b, "info");
            String iconId = ClientState.str(b, "icon");
            ItemStack rowIcon = iconId.isEmpty() ? ItemStack.EMPTY : ClientState.icon(iconId);
            String label = HudStyle.readable(ClientState.str(b, "label"));
            boolean clickable = !locked && !info;
            String tag = ClientState.str(b, "tag");
            if (tag.isEmpty()) tag = locked ? "Locked" : clickable && number < 10 ? String.valueOf(number) : "";
            int textW = rowW - (rowIcon.isEmpty() ? 6 : 24) - 6 - (tag.isEmpty() ? 0 : font.width(tag) + 10);
            String hint = HudStyle.readable(ClientState.str(b, "hint"));
            List<FormattedCharSequence> detail = hint.isEmpty() ? List.of() : font.split(Component.literal(hint), textW);
            List<FormattedCharSequence> labelLines = font.split(Component.literal(label), textW);
            if (labelLines.size() > 2) {
                problems.add("row '" + label + "' label needs " + labelLines.size() + " lines (max 2)");
                labelLines = labelLines.subList(0, 2);
            }
            if (detail.size() > MAX_DETAIL_LINES) {
                problems.add("row '" + label + "' detail needs " + detail.size() + " lines (max " + MAX_DETAIL_LINES + "): " + hint);
                detail = detail.subList(0, MAX_DETAIL_LINES);
            }
            int h = ROW_H + (labelLines.size() - 1) * 10 + (detail.isEmpty() ? 0 : detail.size() * 10 + 1);
            rows.add(new Row(null, label, labelLines, detail, rowIcon, ClientState.str(b, "command"), locked, info, tag, offset, clickable ? number : 0, h));
            if (clickable) number++;
            offset += h + ROW_GAP;
        }
        afterTop = offset;
        if (!after.isEmpty()) offset += 4 + notesHeight(after);
        contentH = offset;
        for (int[] c : chipBoxes) {
            if (c[2] > inner) problems.add("chip '" + chipTexts.get(c[4]) + "' is wider than the panel");
        }
        int inset = KingdomMenu.inset(this);
        panelH = Math.min(HEADER + contentH + FOOTER + 4, height - inset - 12);
        left = (width - panelW) / 2;
        previewW = 0;
        if (ClientState.bool(data, "preview") && width >= panelW + PREVIEW_GAP + PREVIEW_W + 12) {
            previewW = PREVIEW_W;
            previewH = Math.min(150, height - inset - 12);
            left = (width - panelW - PREVIEW_GAP - PREVIEW_W) / 2;
        }
        top = inset + Math.max(6, (height - inset - panelH) / 2);
        if (Nav.canBack()) addRenderableWidget(Nav.backButton(left + panelW - 8 - Nav.backWidth(), top + 9));
        for (Row r : rows) {
            if (r.section() != null) continue;
            RowWidget w = addRenderableWidget(new RowWidget(r));
            w.active = r.number() > 0;
            widgets.add(w);
        }
        if (System.currentTimeMillis() < keepUntil && title.getString().equals(keepTitle)) {
            scroll = keepScroll;
            keepUntil = 0;
        }
        setScroll(scroll);
    }

    private void setScroll(int value) {
        scroll = Mth.clamp(value, 0, maxScroll());
        int vTop = viewTop();
        int vBottom = vTop + viewH();
        int rw = panelW - 16 - (maxScroll() > 0 ? 6 : 0);
        for (RowWidget w : widgets) {
            int y = vTop + w.row.offset() - scroll;
            w.setX(left + 8);
            w.setY(y);
            w.setWidth(rw);
            // only whole rows can be seen and clicked, so nothing is clicked through the panel edge
            w.setHeight(w.row.height());
            w.visible = y >= vTop && y + w.row.height() <= vBottom;
        }
    }

    /** One choice: drawn as an icon row, clicked like a button (so the play test bot can press it by label). */
    private final class RowWidget extends AbstractWidget {
        final Row row;

        RowWidget(Row row) {
            super(0, 0, 100, row.height(), Component.literal(row.label()));
            this.row = row;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            run(row);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            drawRow(g, row, getX(), getY(), getWidth(), isHoveredOrFocused() && active);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            out.add(NarratedElementType.TITLE, getMessage());
        }

        @Override
        public void playDownSound(net.minecraft.client.sounds.SoundManager sounds) {
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
        }
    }

    private static int tone(String tone) {
        return switch (tone) {
            case "good" -> 0xFF2F7A3A;
            case "bad" -> 0xFF8A2A2A;
            case "warn" -> 0xFF8A6A1A;
            default -> 0xFF2E4A6E;
        };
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

    @Override
    public int[] layoutPanel() {
        return new int[] {left, top, panelW, panelH};
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        HudStyle.screenPanel(g, left, top, panelW, panelH);
        HudStyle.headerBar(g, left, top, panelW, HEADER - 2);
        HudStyle.footerBar(g, left, top + panelH - HudStyle.FOOTER_H, panelW);
        if (previewW > 0) HudStyle.screenPanel(g, left + panelW + PREVIEW_GAP, top, previewW, previewH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        if (previewW > 0 && Minecraft.getInstance().player != null) {
            // the player as others see them right now: costume, hidden pieces and all
            int px = left + panelW + PREVIEW_GAP;
            net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(g, px + 2, top + 2, px + previewW - 2,
                    top + previewH - 2, 44, 0.0625f, mouseX, mouseY, Minecraft.getInstance().player);
        }
        // Header: painted portrait (or item icon), name, role.
        ResourceLocation face = portrait();
        net.minecraft.client.multiplayer.PlayerInfo player = playerFace();
        if (player != null) {
            // a player's profile: their own skin's face (with the hat layer), framed like an NPC portrait
            g.fill(left + 6, top + 4, left + 30, top + 28, 0xFFC9A04A);
            net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, player.getSkin(), left + 7, top + 5, 22);
        } else if (face != null) {
            g.fill(left + 6, top + 4, left + 30, top + 28, 0xFFC9A04A);
            g.blit(face, left + 7, top + 5, 0, 0, 22, 22, 22, 22);
        } else {
            Panels.slot(g, left + 8, top + 7, 18, 0xFF8A6A2A, 0xFF101018);
            g.renderItem(icon, left + 9, top + 8);
        }
        int titleRight = left + panelW - 10 - (Nav.canBack() ? Nav.backWidth() + 4 : 0);
        // a player's profile: their clan's crest on the right of the header
        String crest = player == null ? "" : Crest.of(player.getProfile().getName());
        if (!crest.isEmpty()) {
            Crest.draw(g, crest, titleRight - 22, top + 4, 22);
            titleRight -= 26;
        }
        if (Nav.canBack()) HudStyle.breadcrumb(g, font, Nav.trail(), title.getString(), left + 32, top + 6, titleRight);
        else g.drawString(font, HudStyle.fit(font, title.getString(), titleRight - left - 32), left + 32, top + 6, HudStyle.GOLD, true);
        String sub = ClientState.str(data, "subtitle");
        if (!sub.isEmpty()) g.drawString(font, HudStyle.fit(font, sub, titleRight - left - 32), left + 32, top + 17, HudStyle.MUTED, false);

        int vTop = viewTop();
        int vBottom = vTop + viewH();
        int x0 = left + 12;
        g.enableScissor(left, vTop, left + panelW, vBottom);
        JsonObject pinOver = picture == null ? null : drawPicture(g, vTop + 2 - scroll, vTop, vBottom, mouseX, mouseY);
        int y = vTop + 2 - scroll + picBlock;
        if (!greeting.isEmpty()) g.fill(x0 - 4, y - 1, x0 - 3, y + greeting.size() * LINE - 3, HudStyle.TRIM);
        for (FormattedCharSequence line : greeting) {
            g.drawString(font, line, x0, y, HudStyle.TEXT, false);
            y += LINE;
        }
        for (int[] c : chipBoxes) {
            int cx = x0 + c[0];
            int cy = vTop + 2 - scroll + c[1];
            g.fill(cx, cy, cx + c[2], cy + 12, c[3]);
            g.fill(cx, cy, cx + c[2], cy + 1, 0x40FFFFFF);
            g.drawString(font, chipTexts.get(c[4]), cx + 5, cy + 2, 0xFFFFFFFF, false);
        }
        drawNotes(g, notes, x0, vTop + 2 - scroll + notesTop, HudStyle.TEXT);
        if (!after.isEmpty()) drawNotes(g, after, x0, vTop + 4 - scroll + afterTop, HudStyle.MUTED);

        for (Row r : rows) {
            if (r.section() == null) continue;
            int ry = vTop + r.offset() - scroll;
            if (ry + r.height() < vTop || ry > vBottom) continue;
            heading(g, r.section(), x0, ry + 6);
        }
        g.disableScissor();

        if (maxScroll() > 0) {
            int bx = left + panelW - 8;
            g.fill(bx, vTop, bx + 4, vBottom, 0x60000000);
            int th = thumbH();
            int ty = vTop + (int) ((long) (viewH() - th) * scroll / maxScroll());
            g.fill(bx, ty, bx + 4, ty + th, 0xFFE0B040);
        }

        if (pinOver != null) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.literal(ClientState.str(pinOver, "label")).withStyle(net.minecraft.ChatFormatting.GOLD));
            for (String part : ClientState.str(pinOver, "hint").split("\n")) if (!part.isEmpty()) tip.add(Component.literal(part));
            g.renderTooltip(font, tip, java.util.Optional.empty(), mouseX, mouseY);
        }

        // Footer: the same key hints on every screen (Esc always closes, Backspace goes back).
        int fy = top + panelH - HudStyle.FOOTER_H + 3;
        int n = (int) rows.stream().filter(r -> r.number() > 0).count();
        List<String> hints = new ArrayList<>(List.of("Esc", "Close"));
        if (Nav.canBack()) hints.addAll(List.of("Backspace", "Back"));
        if (n > 0) hints.addAll(List.of(n == 1 ? "1" : "1-" + Math.min(9, n), "Choose"));
        if (!Notice.draw(g, font, left + 8, fy, left + panelW - 8)) {
            HudStyle.keyHints(g, font, left + 8, fy, left + panelW - 8, hints.toArray(new String[0]));
        }
    }

    /** For a portrait "player:<uuid>" (the Profile screen): that player's tab list entry, whose skin gives the face. */
    @javax.annotation.Nullable
    private net.minecraft.client.multiplayer.PlayerInfo playerFace() {
        String path = ClientState.str(data, "portrait");
        if (!path.startsWith("player:") || Minecraft.getInstance().getConnection() == null) return null;
        try {
            return Minecraft.getInstance().getConnection().getPlayerInfo(java.util.UUID.fromString(path.substring(7)));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The speaker's painted portrait, if the server named one and the client has it. */
    private ResourceLocation portrait() {
        String path = ClientState.str(data, "portrait");
        if (path.startsWith("player:")) return null;
        ResourceLocation id = path.isEmpty() ? null : ResourceLocation.tryParse(path);
        return id != null && Minecraft.getInstance().getResourceManager().getResource(id).isPresent() ? id : null;
    }

    /** Draws the picture in a thin gold frame, with its pins and their names. Returns the pin under the mouse, if any. */
    private JsonObject drawPicture(GuiGraphics g, int y, int vTop, int vBottom, int mouseX, int mouseY) {
        int x = left + (panelW - picW) / 2;
        g.fill(x - 1, y - 1, x + picW + 1, y + picH + 1, 0xFFC9A04A);
        g.blit(picture, x, y, picW, picH, 0f, 0f, 1, 1, 1, 1);
        JsonObject over = null;
        if (!data.has("pins")) return null;
        for (JsonElement e : data.getAsJsonArray("pins")) {
            JsonObject pin = e.getAsJsonObject();
            int px = x + (int) Math.round(pin.get("x").getAsDouble() * picW);
            int py = y + (int) Math.round(pin.get("y").getAsDouble() * picH);
            boolean lit = ClientState.bool(pin, "lit");
            // a little banner on a pole: dark outline, gold (or grey when not open yet) flag
            g.fill(px, py - 8, px + 1, py + 1, 0xFF2A1A08);
            g.fill(px + 1, py - 8, px + 7, py - 3, 0xFF2A1A08);
            g.fill(px + 2, py - 7, px + 6, py - 4, lit ? 0xFFFFD84A : 0xFF8A8A8A);
            String label = ClientState.str(pin, "label");
            HudStyle.outlined(g, font, label, px + 4 - font.width(label) / 2, py + 3, lit ? HudStyle.TEXT : HudStyle.MUTED);
            boolean inView = mouseY >= vTop && mouseY < vBottom;
            if (inView && mouseX >= px - 3 && mouseX <= px + 8 && mouseY >= py - 9 && mouseY <= py + 9) over = pin;
        }
        return over;
    }

    private void drawRow(GuiGraphics g, Row r, int rx, int ry, int rw, boolean hover) {
        Font font = this.font;
        int rh = r.height();
        boolean dim = r.locked();
        if (r.info() || dim) {
            // only tells something: no row box, so it never looks like a button
            g.fill(rx, ry, rx + rw, ry + rh, dim ? 0x00000000 : HudStyle.PANE);
        } else {
            HudStyle.row(g, rx, ry, rw, rh, hover, false);
            // clickable rows get a bronze strip on the left (gold on hover), so what can be pressed stands out
            if (!hover) g.fill(rx, ry, rx + 2, ry + rh, HudStyle.TRIM);
        }
        int tx = rx + 6;
        if (!r.icon().isEmpty()) {
            int iy = ry + (r.detail().isEmpty() && r.labelLines().size() < 2 ? 2 : 4);
            g.renderItem(r.icon(), rx + 5, iy);
            if (dim) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                g.fill(rx + 5, iy, rx + 21, iy + 16, 0x9016141A);
                g.pose().popPose();
            }
            tx = rx + 25;
        }
        int right = rx + rw - 5;
        String tag = r.tag();
        if (!tag.isEmpty()) {
            int tw = font.width(tag) + 6;
            if (r.number() > 0 && tag.equals(String.valueOf(r.number()))) HudStyle.keycap(g, font, tag, right - tw, ry + 4);
            else HudStyle.tag(g, font, tag, right - tw, ry + 4, dim ? HudStyle.BAD : tag.startsWith("\u2714") ? HudStyle.GOOD : HudStyle.GOLD);
        }
        int ly = ry + 6;
        for (FormattedCharSequence line : r.labelLines()) {
            g.drawString(font, line, tx, ly, dim ? HudStyle.MUTED : hover ? HudStyle.GOLD : HudStyle.TEXT, false);
            ly += 10;
        }
        int dy = ly + 2;
        for (FormattedCharSequence line : r.detail()) {
            g.drawString(font, line, tx, dy, dim ? HudStyle.DISABLED : HudStyle.MUTED, false);
            dy += 10;
        }
    }

    /** Wraps server text lines: "## Title" is a heading, "" a paragraph gap, anything else wrapped text. */
    private void readNotes(com.google.gson.JsonArray lines, List<Note> out, int inner) {
        for (JsonElement e : lines) {
            String line = HudStyle.readable(e.getAsString());
            if (line.isEmpty()) {
                if (!out.isEmpty() && out.get(out.size() - 1).kind() != 2) out.add(new Note(2, FormattedCharSequence.EMPTY, ""));
            } else if (line.startsWith("## ")) {
                if (!out.isEmpty() && out.get(out.size() - 1).kind() != 2) out.add(new Note(2, FormattedCharSequence.EMPTY, ""));
                out.add(new Note(1, FormattedCharSequence.EMPTY, line.substring(3)));
            } else {
                for (FormattedCharSequence part : font.split(Component.literal(line), inner)) out.add(new Note(0, part, line));
            }
        }
        while (!out.isEmpty() && out.get(out.size() - 1).kind() == 2) out.remove(out.size() - 1);
    }

    private static int notesHeight(List<Note> list) {
        int h = 0;
        for (Note n : list) h += n.kind() == 0 ? LINE : n.kind() == 1 ? SECTION_H : PARA;
        return h;
    }

    private void drawNotes(GuiGraphics g, List<Note> list, int x, int y, int color) {
        for (Note n : list) {
            if (n.kind() == 0) {
                g.drawString(font, n.text(), x, y, color, false);
                y += LINE;
            } else if (n.kind() == 1) {
                heading(g, n.plain(), x, y + 4);
                y += SECTION_H;
            } else {
                y += PARA;
            }
        }
    }

    /** A gold heading in sentence case with a rule to the panel's edge, like the section titles of an RPG journal. */
    private void heading(GuiGraphics g, String text, int x, int y) {
        String head = text.length() > 1 && text.equals(text.toUpperCase(java.util.Locale.ROOT))
                ? text.charAt(0) + text.substring(1).toLowerCase(java.util.Locale.ROOT) : text;
        g.drawString(font, head, x, y, HudStyle.GOLD, false);
        g.fill(x + font.width(head) + 6, y + 4, left + panelW - 12, y + 5, 0x60C9A04A);
    }

    @Override
    public java.util.List<String> textProblems() {
        return problems;
    }

    private int thumbH() {
        return Math.max(12, viewH() * viewH() / Math.max(1, contentH));
    }

    /**
     * Buttons that take you somewhere, or end the talk, still close the dialog; every other action keeps it open and
     * the server shows it again with the new state (network/StayOpen; person, 2026-12-19: "I hate how a menu closes
     * everytime you do an action").
     */
    private static final java.util.regex.Pattern GOES_AWAY = java.util.regex.Pattern.compile(
            "^@|\\b(track|travel|whistle|dungeon|tpa?|tpahere|hub|home|spawn|warp|leave|rejoin)\\b");

    /** Where the last dialog was scrolled, so the refreshed one opens at the same place. */
    private static String keepTitle = "";
    private static int keepScroll;
    private static long keepUntil;

    private boolean staysOpen(String command) {
        return ClientState.bool(data, "refresh") && !command.isEmpty() && !command.endsWith(" ") && !GOES_AWAY.matcher(command).find();
    }

    private void run(Row r) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && staysOpen(r.command())) {
            keepTitle = title.getString();
            keepScroll = scroll;
            keepUntil = System.currentTimeMillis() + 3000;
            Notice.acting(this);
            mc.player.connection.sendCommand("kingdom ui stay " + r.command());
            return;
        }
        if (!r.command().isEmpty() && !r.command().endsWith(" ")) Nav.leaving(this);
        onClose();
        if (r.command().isEmpty() || mc.player == null) return;
        // A command ending in a space needs typing (like a clan name): open chat with it filled in.
        if (r.command().endsWith(" ")) mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen("/" + r.command()));
        else mc.player.connection.sendCommand(r.command());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int vTop = viewTop();
        int vBottom = vTop + viewH();
        if (maxScroll() > 0 && button == 0 && mouseX >= left + panelW - 10 && mouseX <= left + panelW - 2 && mouseY >= vTop && mouseY <= vBottom) {
            dragging = true;
            dragTo(mouseY);
            return true;
        }
        // The footer closes too.
        if (button == 0 && mouseY >= top + panelH - FOOTER && mouseY < top + panelH && mouseX >= left && mouseX < left + panelW) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode >= org.lwjgl.glfw.GLFW.GLFW_KEY_1 && keyCode <= org.lwjgl.glfw.GLFW.GLFW_KEY_9) {
            int n = keyCode - org.lwjgl.glfw.GLFW.GLFW_KEY_1 + 1;
            for (Row r : rows) {
                if (r.number() == n) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
                    run(r);
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        setScroll(scroll - (int) Math.round(scrollY * 24));
        return true;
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
