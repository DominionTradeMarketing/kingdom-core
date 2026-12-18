package com.dominiontrademarketing.kingdomcore.client;

import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.network.KingdomActionPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client only: the blueprint ghost box (green = can build, red = blocked) with the front door marked,
 * the R key that turns a held blueprint, and the U key that opens the Blueprint book.
 */
public final class KingdomPreview {
    private static final String CATEGORY = "key.categories.kingdom_core";
    private static final KeyMapping ROTATE_KEY =
            new KeyMapping("key.kingdom_core.rotate", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY);
    private static final KeyMapping BOOK_KEY =
            new KeyMapping("key.kingdom_core.open_kingdom_book", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I, CATEGORY);

    /** The key bound to the Blueprint book, like "I". */
    public static String bookKeyName() {
        return BOOK_KEY.getTranslatedKeyMessage().getString();
    }

    private static double[] box;
    private static double[] door;
    private static boolean ok;

    private KingdomPreview() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(KingdomPreview::onRegisterKeys);
        NeoForge.EVENT_BUS.addListener(KingdomPreview::onClientTick);
        NeoForge.EVENT_BUS.addListener(KingdomPreview::onRenderLevel);
    }

    public static void receive(String json) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (!o.has("box")) {
                box = null;
                return;
            }
            JsonArray b = o.getAsJsonArray("box");
            box = new double[6];
            for (int i = 0; i < 6; i++) box[i] = b.get(i).getAsDouble();
            JsonArray d = o.getAsJsonArray("door");
            door = new double[] {d.get(0).getAsDouble(), d.get(1).getAsDouble(), d.get(2).getAsDouble()};
            ok = o.has("ok") && o.get("ok").getAsBoolean();
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.warn("Bad blueprint preview from server", e);
            box = null;
        }
    }

    public static void clear() {
        box = null;
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(ROTATE_KEY);
        event.register(BOOK_KEY);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        while (ROTATE_KEY.consumeClick()) {
            if (mc.screen == null) PacketDistributor.sendToServer(new KingdomActionPayload(KingdomActionPayload.ROTATE));
        }
        while (BOOK_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom clan book");
        }
    }

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || box == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        float r = ok ? 0.25f : 1.0f;
        float g = ok ? 1.0f : 0.25f;
        float b = 0.25f;
        // the whole volume, plus the footprint on the ground drawn a second time so it stands out
        LevelRenderer.renderLineBox(ps, lines, box[0], box[1], box[2], box[3], box[4], box[5], r, g, b, 1.0f);
        LevelRenderer.renderLineBox(ps, lines, box[0] + 0.02, box[1] + 1.02, box[2] + 0.02, box[3] - 0.02, box[1] + 1.05, box[5] - 0.02, r, g, b, 1.0f);
        if (door != null) {
            LevelRenderer.renderLineBox(ps, lines, door[0], door[1], door[2], door[0] + 1, door[1] + 2, door[2] + 1, 1.0f, 0.85f, 0.2f, 1.0f);
        }
        buffers.endBatch(RenderType.lines());
        ps.popPose();
    }
}
