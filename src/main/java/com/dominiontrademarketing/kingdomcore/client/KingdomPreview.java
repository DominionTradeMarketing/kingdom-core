package com.dominiontrademarketing.kingdomcore.client;

import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.kingdom.Blueprints;
import com.dominiontrademarketing.kingdomcore.network.KingdomActionPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client only: the blueprint ghost (a see-through green box that glides to where the building would go, red when it
 * can't), its front door, the controls hint under the crosshair, and the keys: R turns it, arrow keys or the scroll
 * wheel slide a set-down ghost a cell at a time, Shift+scroll or PageUp/PageDown raise and sink it, I opens the book.
 * Research (2026-12-18): Sims/Valheim/Fortnite-style ghost placement (colour says valid or not, free aim then confirm)
 * and Create's schematic tool (set it down, then scroll to move it along the axis you face, then print).
 */
public final class KingdomPreview {
    private static final String CATEGORY = "key.categories.kingdom_core";
    private static final KeyMapping ROTATE_KEY =
            new KeyMapping("key.kingdom_core.rotate", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY);
    private static final KeyMapping BOOK_KEY =
            new KeyMapping("key.kingdom_core.open_kingdom_book", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I, CATEGORY);
    private static final KeyMapping NUDGE_FORWARD =
            new KeyMapping("key.kingdom_core.blueprint_forward", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UP, CATEGORY);
    private static final KeyMapping NUDGE_BACK =
            new KeyMapping("key.kingdom_core.blueprint_back", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_DOWN, CATEGORY);
    private static final KeyMapping NUDGE_LEFT =
            new KeyMapping("key.kingdom_core.blueprint_left", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT, CATEGORY);
    private static final KeyMapping NUDGE_RIGHT =
            new KeyMapping("key.kingdom_core.blueprint_right", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT, CATEGORY);
    private static final KeyMapping RAISE =
            new KeyMapping("key.kingdom_core.blueprint_up", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PAGE_UP, CATEGORY);
    private static final KeyMapping SINK =
            new KeyMapping("key.kingdom_core.blueprint_down", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PAGE_DOWN, CATEGORY);

    /** The key bound to the Blueprint book, like "I". */
    public static String bookKeyName() {
        return BOOK_KEY.getTranslatedKeyMessage().getString();
    }

    /** Where the server says the ghost is: x0 y0 z0 x1 y1 z1. */
    private static double[] box;
    /** Where the ghost is drawn: glides toward {@link #box} so moving it feels smooth instead of jumping. */
    private static double[] shown;
    private static double[] door;
    private static boolean ok;
    private static boolean pinned;
    private static int lift;
    private static String name = "";
    private static String problem = "";
    private static long lastFrame;

    private KingdomPreview() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(KingdomPreview::onRegisterKeys);
        NeoForge.EVENT_BUS.addListener(KingdomPreview::onClientTick);
        NeoForge.EVENT_BUS.addListener(KingdomPreview::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(KingdomPreview::onScroll);
        NeoForge.EVENT_BUS.addListener(KingdomPreview::onRenderGui);
    }

    public static void receive(String json) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (!o.has("box")) {
                box = null;
                shown = null;
                return;
            }
            JsonArray b = o.getAsJsonArray("box");
            double[] next = new double[6];
            for (int i = 0; i < 6; i++) next[i] = b.get(i).getAsDouble();
            // a different size (turned, or another building) snaps; the same size glides
            if (shown == null || box == null || Math.abs((next[3] - next[0]) - (box[3] - box[0])) > 0.01
                    || Math.abs((next[5] - next[2]) - (box[5] - box[2])) > 0.01) {
                shown = next.clone();
            }
            box = next;
            JsonArray d = o.getAsJsonArray("door");
            door = new double[] {d.get(0).getAsDouble(), d.get(1).getAsDouble(), d.get(2).getAsDouble()};
            ok = o.has("ok") && o.get("ok").getAsBoolean();
            pinned = o.has("pinned") && o.get("pinned").getAsBoolean();
            lift = o.has("lift") ? o.get("lift").getAsInt() : 0;
            name = o.has("name") ? o.get("name").getAsString() : "";
            problem = o.has("problem") ? o.get("problem").getAsString() : "";
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.warn("Bad blueprint preview from server", e);
            box = null;
            shown = null;
        }
    }

    public static void clear() {
        box = null;
        shown = null;
    }

    /** True while a blueprint ghost is showing (for the play test). */
    public static boolean showing() {
        return box != null;
    }

    public static boolean isPinned() {
        return box != null && pinned;
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(ROTATE_KEY);
        event.register(BOOK_KEY);
        event.register(NUDGE_FORWARD);
        event.register(NUDGE_BACK);
        event.register(NUDGE_LEFT);
        event.register(NUDGE_RIGHT);
        event.register(RAISE);
        event.register(SINK);
    }

    private static void control(int what) {
        PacketDistributor.sendToServer(new KingdomActionPayload(KingdomActionPayload.BLUEPRINT, what));
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        boolean free = mc.screen == null;
        while (ROTATE_KEY.consumeClick()) {
            if (free) PacketDistributor.sendToServer(new KingdomActionPayload(KingdomActionPayload.ROTATE));
        }
        while (BOOK_KEY.consumeClick()) {
            if (free) mc.player.connection.sendCommand("kingdom clan book");
        }
        while (NUDGE_FORWARD.consumeClick()) if (free && box != null) control(Blueprints.FORWARD);
        while (NUDGE_BACK.consumeClick()) if (free && box != null) control(Blueprints.BACK);
        while (NUDGE_LEFT.consumeClick()) if (free && box != null) control(Blueprints.LEFT);
        while (NUDGE_RIGHT.consumeClick()) if (free && box != null) control(Blueprints.RIGHT);
        while (RAISE.consumeClick()) if (free && box != null) control(Blueprints.UP);
        while (SINK.consumeClick()) if (free && box != null) control(Blueprints.DOWN);
    }

    /** With a ghost set down, the scroll wheel slides it (Shift: raises or sinks it) instead of changing the hotbar slot. */
    private static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || !isPinned()) return;
        double dy = event.getScrollDeltaY();
        if (dy == 0) return;
        event.setCanceled(true);
        if (mc.player.isShiftKeyDown()) control(dy > 0 ? Blueprints.UP : Blueprints.DOWN);
        else control(dy > 0 ? Blueprints.FORWARD : Blueprints.BACK);
    }

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || box == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        // glide: close most of the gap each frame, framerate independent
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0.05 : Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        if (shown == null) shown = box.clone();
        double k = 1 - Math.exp(-dt * 14);
        for (int i = 0; i < 6; i++) shown[i] += (box[i] - shown[i]) * k;
        double[] s = shown;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float r = ok ? 0.3f : 1.0f;
        float g = ok ? 1.0f : 0.3f;
        float b = ok ? 0.45f : 0.3f;
        // a see-through tint over the whole volume, stronger once it's set down; a slow pulse while it follows your aim
        float pulse = pinned ? 1f : 0.75f + 0.25f * Mth.sin((float) (now / 1e9 * 4.0));
        VertexConsumer fill = buffers.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        int sides = argb(pinned ? 0.16f : 0.10f * pulse, r, g, b);
        int ground = argb(pinned ? 0.30f : 0.22f * pulse, r, g, b);
        box(fill, m, s[0], s[1] + 1.01, s[2], s[3], s[4], s[5], sides);
        quadY(fill, m, s[0], s[2], s[3], s[5], s[1] + 1.02, ground);
        buffers.endBatch(RenderType.debugQuads());
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        float la = pinned ? 1.0f : 0.8f;
        LevelRenderer.renderLineBox(ps, lines, s[0], s[1], s[2], s[3], s[4], s[5], r, g, b, la);
        LevelRenderer.renderLineBox(ps, lines, s[0] + 0.02, s[1] + 1.02, s[2] + 0.02, s[3] - 0.02, s[1] + 1.05, s[5] - 0.02, r, g, b, la);
        if (door != null) {
            double ox = s[0] - box[0];
            double oy = s[1] - box[1];
            double oz = s[2] - box[2];
            LevelRenderer.renderLineBox(ps, lines, door[0] + ox, door[1] + oy, door[2] + oz, door[0] + ox + 1, door[1] + oy + 2, door[2] + oz + 1,
                    1.0f, 0.85f, 0.2f, 1.0f);
        }
        buffers.endBatch(RenderType.lines());
        ps.popPose();
    }

    /** The controls for the ghost, under the crosshair, so nobody has to remember them. */
    private static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (box == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;
        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;
        int cx = gg.guiWidth() / 2;
        int y = gg.guiHeight() / 2 + 14;
        String rotate = ROTATE_KEY.getTranslatedKeyMessage().getString();
        String[] lines = pinned
                ? new String[] {
                        "§aRight-click§f build   §aSneak+Right-click§f pick up",
                        "§aArrows/Scroll§f move   §aShift+Scroll§f " + (lift == 0 ? "up/down" : "height " + (lift > 0 ? "+" : "") + lift)
                                + "   §a" + rotate + "§f turn"}
                : new String[] {"§aRight-click§f set it down   §a" + rotate + "§f turn"};
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        int h = lines.length * 10 + 4;
        gg.fill(cx - w / 2 - 4, y - 2, cx + w / 2 + 4, y + h - 2, 0x90000000);
        for (int i = 0; i < lines.length; i++) gg.drawString(font, lines[i], cx - font.width(lines[i]) / 2, y + i * 10, 0xFFFFFFFF, false);
    }

    private static int argb(float a, float r, float g, float b) {
        return ((int) (Mth.clamp(a, 0, 1) * 255) << 24) | ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    private static void quadY(VertexConsumer v, Matrix4f m, double x0, double z0, double x1, double z1, double y, int c) {
        v.addVertex(m, (float) x0, (float) y, (float) z0).setColor(c);
        v.addVertex(m, (float) x0, (float) y, (float) z1).setColor(c);
        v.addVertex(m, (float) x1, (float) y, (float) z1).setColor(c);
        v.addVertex(m, (float) x1, (float) y, (float) z0).setColor(c);
    }

    /** The four sides and the top of a box. */
    private static void box(VertexConsumer v, Matrix4f m, double x0, double y0, double z0, double x1, double y1, double z1, int c) {
        float a0 = (float) x0, b0 = (float) y0, c0 = (float) z0, a1 = (float) x1, b1 = (float) y1, c1 = (float) z1;
        // north and south
        v.addVertex(m, a0, b0, c0).setColor(c);
        v.addVertex(m, a0, b1, c0).setColor(c);
        v.addVertex(m, a1, b1, c0).setColor(c);
        v.addVertex(m, a1, b0, c0).setColor(c);
        v.addVertex(m, a0, b0, c1).setColor(c);
        v.addVertex(m, a1, b0, c1).setColor(c);
        v.addVertex(m, a1, b1, c1).setColor(c);
        v.addVertex(m, a0, b1, c1).setColor(c);
        // west and east
        v.addVertex(m, a0, b0, c0).setColor(c);
        v.addVertex(m, a0, b0, c1).setColor(c);
        v.addVertex(m, a0, b1, c1).setColor(c);
        v.addVertex(m, a0, b1, c0).setColor(c);
        v.addVertex(m, a1, b0, c0).setColor(c);
        v.addVertex(m, a1, b1, c0).setColor(c);
        v.addVertex(m, a1, b1, c1).setColor(c);
        v.addVertex(m, a1, b0, c1).setColor(c);
        // top
        v.addVertex(m, a0, b1, c0).setColor(c);
        v.addVertex(m, a0, b1, c1).setColor(c);
        v.addVertex(m, a1, b1, c1).setColor(c);
        v.addVertex(m, a1, b1, c0).setColor(c);
    }
}
