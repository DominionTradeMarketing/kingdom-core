package com.dominiontrademarketing.kingdomcore.anim;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import org.joml.Matrix4f;

import com.dominiontrademarketing.kingdomcore.anim.MagePatterns.Point;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.ParticleStatus;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Client only. Dodges end the gesture, but already-applied world effects keep their server timing. */
public final class MageCastFx {
    private enum Detail { LOW, MEDIUM, HIGH, ULTRA }
    private static ModConfigSpec.EnumValue<Detail> quality;
    private record Cast(String clip, int start) {}
    private record Event(MageEffect effect, long start) {}
    private static final Map<AbstractClientPlayer, Cast> LIVE = new HashMap<>();
    private static final Map<AbstractClientPlayer, Integer> WARDS = new HashMap<>();
    private static final ArrayDeque<Event> WORLD = new ArrayDeque<>();
    private static ClientLevel level;

    private MageCastFx() {}

    public static void configure(ModContainer mod) {
        var builder = new ModConfigSpec.Builder();
        quality = builder.comment("Mage spell detail. Distance and vanilla particle settings may reduce it.")
                .defineEnum("quality", Detail.HIGH);
        mod.registerConfig(ModConfig.Type.CLIENT, builder.build(), "kingdom-core-mage.toml");
    }

    private static void sync(ClientLevel current) {
        if (level == current) return;
        WORLD.clear();
        LIVE.clear();
        WARDS.clear();
        level = current;
    }

    static void receive(MageEffect effect) {
        sync(Minecraft.getInstance().level);
        if (level == null) return;
        if (WORLD.size() >= 48) WORLD.removeFirst();
        WORLD.addLast(new Event(effect, level.getGameTime()));
    }

    static void replace(AbstractClientPlayer player, String animation) {
        sync(Minecraft.getInstance().level);
        if (MagePatterns.duration(animation) > 0) LIVE.put(player, new Cast(animation, player.tickCount));
        else LIVE.remove(player);
        if (animation.equals("mage_arcane_barrier")) WARDS.put(player, player.tickCount);
    }

    static void tick(ClientTickEvent.Post event) {
        sync(Minecraft.getInstance().level);
        if (level == null) return;
        if (!WORLD.isEmpty()) WORLD.removeIf(e -> level.getGameTime() - e.start >= e.effect.kind().ticks);
        if (!LIVE.isEmpty()) LIVE.entrySet().removeIf(e -> {
            AbstractClientPlayer p = e.getKey();
            return p.isRemoved() || !p.isAlive() || p.tickCount - e.getValue().start >= MagePatterns.duration(e.getValue().clip);
        });
        if (!WARDS.isEmpty()) WARDS.entrySet().removeIf(e -> {
            AbstractClientPlayer p = e.getKey();
            int age = p.tickCount - e.getValue();
            return p.isRemoved() || !p.isAlive() || age >= 200 || (age > 5 && p.getAbsorptionAmount() <= 0);
        });
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS
                || (LIVE.isEmpty() && WORLD.isEmpty() && WARDS.isEmpty())) return;
        Minecraft mc = Minecraft.getInstance();
        if (level == null || level != mc.level || mc.player == null) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 eye = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.lightning();
        ParticleStatus setting = mc.options.particles().get();
        int max = Math.min(quality.get().ordinal(), setting == ParticleStatus.MINIMAL ? 0 : setting == ParticleStatus.DECREASED ? 1 : 3);
        Ribbon mesh = new Ribbon(buffers.getBuffer(type), event.getPoseStack().last().pose());
        for (Event e : WORLD) {
            double dist = eye.distanceToSqr(e.effect.points().getFirst());
            if (dist > 64 * 64) continue;
            mesh.detail = detail(max, dist);
            new MageImpact(level.getGameTime() - e.start + partial, mesh.detail, mesh).draw(e.effect, eye);
        }
        for (var entry : LIVE.entrySet()) {
            AbstractClientPlayer p = entry.getKey();
            if (p.isInvisibleTo(mc.player) || p.distanceToSqr(eye) > 32 * 32) continue;
            boolean first = event.getCamera().getEntity() == p && !event.getCamera().isDetached();
            Cast cast = entry.getValue();
            if (first && !cast.clip.equals("mage_frost_nova") && !cast.clip.equals("mage_blizzard")
                    && !cast.clip.equals("mage_arcane_barrier")) continue;
            mesh.attach(p, partial, max, first);
            MagePatterns.draw(cast.clip, p.tickCount - cast.start + partial, mesh);
        }
        for (var entry : WARDS.entrySet()) {
            AbstractClientPlayer p = entry.getKey();
            if (p.isInvisibleTo(mc.player) || p.distanceToSqr(eye) > 24 * 24 || p == event.getCamera().getEntity()
                    && !event.getCamera().isDetached()) continue;
            mesh.attach(p, partial, max, false);
            MagePatterns.ward(p.tickCount - entry.getValue() + partial, mesh);
        }
        buffers.endBatch(type);
    }

    private static int detail(int max, double distanceSquared) {
        return distanceSquared > 24 * 24 ? 0 : distanceSquared > 12 * 12 ? Math.min(max, 1) : max;
    }

    /** One batch per frame. Build the camera-facing normals directly, without per-vertex heap allocations. */
    private static final class Ribbon implements MagePatterns.Stroke {
        private final VertexConsumer buffer;
        private final Matrix4f matrix;
        private final Vec3 eye;
        private Vec3 origin;
        private double sin, cos = 1, hand = 1;
        private boolean first;
        private int detail;

        Ribbon(VertexConsumer buffer, Matrix4f matrix) {
            this.buffer = buffer;
            this.matrix = matrix;
            eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            origin = eye.scale(-1);
        }

        void attach(AbstractClientPlayer player, float partial, int max, boolean firstPerson) {
            origin = player.getPosition(partial).subtract(eye);
            detail = detail(max, origin.lengthSqr());
            hand = player.getMainArm() == HumanoidArm.LEFT ? -1 : 1;
            double yaw = Math.toRadians(firstPerson ? player.getViewYRot(partial)
                    : Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot));
            sin = Math.sin(yaw);
            cos = Math.cos(yaw);
            first = firstPerson;
        }

        @Override
        public void draw(Point a, Point b, double start, double end, int color, double opacity) {
            if (opacity < .01) return;
            if (first && Math.max(a.y(), b.y()) > .65 && Math.min(a.x(), b.x()) < .42
                    && Math.max(a.x(), b.x()) > -.42) return;
            double x = origin.x + a.x() * hand * cos - a.z() * sin, y = origin.y + a.y();
            double z = origin.z + a.x() * hand * sin + a.z() * cos;
            double u = origin.x + b.x() * hand * cos - b.z() * sin, v = origin.y + b.y();
            double w = origin.z + b.x() * hand * sin + b.z() * cos;
            double nx = v * z - w * y, ny = w * x - u * z, nz = u * y - v * x;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length < 1e-7) return;
            if (first) opacity *= .46;
            for (int layer = detail >= 2 ? 1 : 0; layer >= 0; layer--) {
                double width = (layer == 0 ? 1 : 2.45) / length;
                int argb = color | (int) (opacity * (layer == 0 ? 255 : 39)) << 24;
                vertex(x, y, z, nx, ny, nz, -width * start, argb);
                vertex(u, v, w, nx, ny, nz, -width * end, argb);
                vertex(u, v, w, nx, ny, nz, width * end, argb);
                vertex(x, y, z, nx, ny, nz, width * start, argb);
            }
        }

        private void vertex(double x, double y, double z, double nx, double ny, double nz, double width, int argb) {
            buffer.addVertex(matrix, (float) (x + nx * width), (float) (y + ny * width),
                    (float) (z + nz * width)).setColor(argb);
        }
    }
}
