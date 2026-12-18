package com.dominiontrademarketing.kingdomcore.client;

import javax.annotation.Nullable;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: look at an enemy and its name, a health bar and its health numbers ("18 / 24") show over its head (person 2026-12-18: "make sure the name of
 * enemies is shown when you look at them"). After Neat and Mob Plaques (a name and slim health bar over the mob you
 * look at) and MMO target plates. Works past melee reach (up to {@link #RANGE} blocks, not through walls) and stays
 * {@link #HOLD_TICKS} after you look away, so it doesn't flicker mid-fight. Drawn see-through, so it sits on top of
 * the red enemy outline. Drawn with the enemy (RenderLivingEvent, like a name tag). Bosses' names are gold.
 */
public final class TargetPlate {
    /** Draft: how far you can look at an enemy to see its plate, blocks. */
    static final double RANGE = 40;
    /** Draft: how long the plate stays after you look away, ticks (2 s). */
    static final int HOLD_TICKS = 40;
    /** Enemies with this much health or more are bosses here (gold name), like the minimap's skulls. */
    static final float BOSS_HEALTH = 100;

    @Nullable
    private static LivingEntity target;
    private static int lastSeen;
    private static int ticks;
    /** Plates drawn last frame and the name on it (play test). */
    private static volatile String lastName = "";
    private static volatile int lastDrawnTick = -100;

    private TargetPlate() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(TargetPlate::onClientTick);
        NeoForge.EVENT_BUS.addListener(TargetPlate::onRenderLiving);
    }

    /** Play test: the name on the plate drawn last frame, or "" for none. */
    public static String lastName() {
        return ticks - lastDrawnTick <= 2 ? lastName : "";
    }

    /** Play test: the enemy the plate is on now, or "none". */
    public static String targetName() {
        LivingEntity t = target;
        return t == null ? "none" : t.getName().getString() + " at " + t.blockPosition().toShortString();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        if (mc.player == null || mc.level == null) {
            target = null;
            return;
        }
        LivingEntity looked = pick(mc);
        if (looked != null) {
            target = looked;
            lastSeen = ticks;
        } else if (target != null && (ticks - lastSeen > HOLD_TICKS || !target.isAlive() || target.isRemoved()
                || target.level() != mc.level || target.distanceTo(mc.player) > RANGE + 8)) {
            target = null;
        }
    }

    /** The living enemy under the crosshair within RANGE, not behind a block, or null. */
    @Nullable
    static LivingEntity pick(Minecraft mc) {
        Entity cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        Vec3 eye = cam.getEyePosition();
        Vec3 look = cam.getViewVector(1f);
        Vec3 end = eye.add(look.scale(RANGE));
        HitResult block = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, cam));
        double reach = block.getType() == HitResult.Type.MISS ? RANGE : block.getLocation().distanceTo(eye);
        Vec3 to = eye.add(look.scale(reach));
        AABB box = cam.getBoundingBox().expandTowards(look.scale(reach)).inflate(1);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(cam, eye, to, box,
                e -> e instanceof Enemy && e instanceof LivingEntity l && l.isAlive() && !e.isInvisible(), reach * reach);
        return hit != null && hit.getEntity() instanceof LivingEntity l ? l : null;
    }

    /**
     * Drawn with the entity itself (like a name tag), so it follows the entity's own render: the pose stack is at
     * its feet, relative to the camera.
     */
    private static void onRenderLiving(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity e = target;
        if (e == null || event.getEntity() != e) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.hideGui || !e.isAlive()) return;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        double dist = e.getPosition(event.getPartialTick()).add(0, e.getBbHeight(), 0).distanceTo(cam);
        PoseStack ps = event.getPoseStack();
        Font font = mc.font;
        MultiBufferSource buffers = event.getMultiBufferSource();
        boolean boss = e.getMaxHealth() >= BOSS_HEALTH;
        Component name = e.getDisplayName();
        String hp = Math.max(0, Math.round(e.getHealth())) + " / " + Math.round(e.getMaxHealth());

        ps.pushPose();
        ps.translate(0, e.getBbHeight() + 0.55, 0);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        // grows a little with distance so it stays readable far off
        float s = 0.025f * (float) Math.max(1, Math.min(2.5, dist / 10));
        ps.scale(s, -s, s);
        Matrix4f m = ps.last().pose();
        int nameW = font.width(name);
        int barW = Math.max(40, Math.min(80, nameW));
        // name: red for enemies, gold for bosses, with a dark backing
        font.drawInBatch(name, -nameW / 2f, -12, boss ? 0xFFFFD84A : 0xFFFF6A5A, false, m, buffers,
                Font.DisplayMode.SEE_THROUGH, 0x90000000, LightTexture.FULL_BRIGHT);
        // health bar: dark rim, dark red track, red (or gold) fill; thick enough to read at a glance
        float frac = Math.max(0, Math.min(1, e.getHealth() / Math.max(1, e.getMaxHealth())));
        VertexConsumer v = buffers.getBuffer(RenderType.textBackgroundSeeThrough());
        quad(v, m, -barW / 2f - 1, -2, barW / 2f + 1, 5, 0xE0100808);
        quad(v, m, -barW / 2f, -1, barW / 2f, 4, 0xFF3A0E0E);
        quad(v, m, -barW / 2f, -1, -barW / 2f + barW * frac, 4, boss ? 0xFFE8B030 : 0xFFE03C3C);
        // health numbers under the bar ("18 / 24 ❤"), white on a dark backing
        String hpText = hp + " ❤";
        ps.pushPose();
        ps.translate(0, 7, 0);
        ps.scale(0.85f, 0.85f, 0.85f);
        font.drawInBatch(hpText, -font.width(hpText) / 2f, 0, 0xFFFFFFFF, false, ps.last().pose(), buffers,
                Font.DisplayMode.SEE_THROUGH, 0xA0000000, LightTexture.FULL_BRIGHT);
        ps.popPose();
        ps.popPose();
        lastName = name.getString();
        lastDrawnTick = ticks;
    }

    private static void quad(VertexConsumer v, Matrix4f m, float x0, float y0, float x1, float y1, int argb) {
        // both windings, so it shows whichever way the face is culled
        v.addVertex(m, x0, y0, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x0, y1, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x1, y1, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x1, y0, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x1, y0, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x1, y1, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x0, y1, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
        v.addVertex(m, x0, y0, 0).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
    }
}
