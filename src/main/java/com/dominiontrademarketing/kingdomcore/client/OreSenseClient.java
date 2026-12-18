package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;

/**
 * Client only, mining: Ore Sense outlines (ores glow through walls for a few seconds after the server sends them,
 * fading out at the end; rich ores get a second gold box) and the sparkle on rich ore blocks near the player
 * (MiningSettings.rich, worked out from the block position, the same answer the server uses for double drops).
 */
public final class OreSenseClient {
    /** Draft: how close rich ores sparkle, in blocks. */
    private static final int SPARKLE_RANGE = 6;

    private record Lit(int x, int y, int z, float r, float g, float b, boolean rich) {}

    private static final List<Lit> LIT = new ArrayList<>();
    private static long until;
    private static long seconds;
    private static int tick;

    private OreSenseClient() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(OreSenseClient::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(OreSenseClient::onClientTick);
    }

    /** How many ores are lit right now (play test). */
    public static int litCount() {
        return System.currentTimeMillis() < until ? LIT.size() : 0;
    }

    public static void receive(String json) {
        LIT.clear();
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            seconds = o.has("seconds") ? Math.max(1, o.get("seconds").getAsLong()) : 10;
            JsonArray ores = o.has("ores") ? o.getAsJsonArray("ores") : new JsonArray();
            for (JsonElement e : ores) {
                JsonArray a = e.getAsJsonArray();
                int rgb = a.get(3).getAsInt();
                LIT.add(new Lit(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt(),
                        ((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, a.size() > 4 && a.get(4).getAsInt() == 1));
            }
        } catch (RuntimeException e) {
            LIT.clear();
        }
        until = LIT.isEmpty() ? 0 : System.currentTimeMillis() + seconds * 1000;
    }

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || LIT.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now >= until) {
            LIT.clear();
            return;
        }
        // full strength, then fade out over the last 2 seconds
        float alpha = Math.min(1f, (until - now) / 2000f);
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.lineWidth(2.5f);
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
        for (Lit l : LIT) {
            LevelRenderer.renderLineBox(ps, buf, l.x + 0.02, l.y + 0.02, l.z + 0.02, l.x + 0.98, l.y + 0.98, l.z + 0.98, l.r, l.g, l.b, alpha);
            if (l.rich) {
                LevelRenderer.renderLineBox(ps, buf, l.x + 0.12, l.y + 0.12, l.z + 0.12, l.x + 0.88, l.y + 0.88, l.z + 0.88, 1f, 0.82f, 0.2f, alpha);
            }
        }
        MeshData mesh = buf.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
        RenderSystem.lineWidth(1f);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        ps.popPose();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (++tick % 10 != 0) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (mc.player == null || level == null || mc.isPaused()) return;
        BlockPos at = mc.player.blockPosition();
        RandomSource rnd = level.getRandom();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -SPARKLE_RANGE; dx <= SPARKLE_RANGE; dx++) {
            for (int dy = -SPARKLE_RANGE; dy <= SPARKLE_RANGE; dy++) {
                for (int dz = -SPARKLE_RANGE; dz <= SPARKLE_RANGE; dz++) {
                    p.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (!MiningSettings.rich(p.getX(), p.getY(), p.getZ()) || !level.getBlockState(p).is(Tags.Blocks.ORES)) continue;
                    // a sparkle on one open face
                    for (Direction d : Direction.values()) {
                        BlockPos n = p.relative(d);
                        if (!level.getBlockState(n).isAir()) continue;
                        double x = p.getX() + 0.5 + d.getStepX() * 0.55 + (d.getStepX() == 0 ? rnd.nextDouble() - 0.5 : 0);
                        double y = p.getY() + 0.5 + d.getStepY() * 0.55 + (d.getStepY() == 0 ? rnd.nextDouble() - 0.5 : 0);
                        double z = p.getZ() + 0.5 + d.getStepZ() * 0.55 + (d.getStepZ() == 0 ? rnd.nextDouble() - 0.5 : 0);
                        level.addParticle(ParticleTypes.WAX_ON, x, y, z, 0, 0, 0);
                        break;
                    }
                }
            }
        }
    }
}
