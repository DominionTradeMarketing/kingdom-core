package com.dominiontrademarketing.kingdomcore.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.annotation.Nullable;

import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: a third-person camera you can play the whole game in (person 2026-12-19: "I want someone to be able to
 * play in 3rd person and feel cool and immersed but also be able to play through the game").
 *
 * <p>Vanilla's F5 view sits straight behind your head (your own body hides what you aim at), has no crosshair, and
 * snaps in and out. Like Shoulder Surfing Reloaded, The Witcher 3 or Elden Ring's shoulder view, this one:
 * <ul>
 * <li>sits over your right shoulder (U swaps to the left shoulder, then centered), a little closer than vanilla;</li>
 * <li>draws a crosshair exactly where you will hit: the spot your own aim ray lands on (blocks, enemies, the sky),
 * projected onto the screen, so mining, building, bows, staffs and skills all land under it. It turns red with a ring
 * on an enemy and keeps the attack-ready bar;</li>
 * <li>glides out when you press F5 and glides back after a wall pushed it in (walls push it in at once, so it never
 * shows the inside of a block), pulls back a bit while sprinting and a lot more on a mount;</li>
 * <li>hides your body when a tight tunnel pushes the camera right up against your head.</li>
 * </ul>
 * The body still turns with the mouse (no free look), so your aim, Better Combat swings, dodge and the aim help work
 * the same in first and third person. The F5 front view is left as vanilla (it's how you look at your costume).
 */
public final class ShoulderCam {
    private static final String CATEGORY = "key.categories.kingdom_core";
    /** U: right shoulder, left shoulder, centered. */
    static final KeyMapping SHOULDER_KEY = new KeyMapping("key.kingdom_core.shoulder", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, CATEGORY);

    /** Draft: blocks behind the eyes (vanilla F5 is 4). */
    static final double DISTANCE = 3.2;
    /** Draft: blocks to the side of the eyes, toward the chosen shoulder. */
    static final double SIDE = 0.85;
    /** Draft: blocks above the eyes. */
    static final double UP = 0.3;
    /** Draft: extra blocks back while sprinting, and on a mount. */
    static final double SPRINT_EXTRA = 0.5, MOUNT_EXTRA = 1.8;
    /** Closer than this to the eyes, your own body is hidden (it would fill the screen). */
    static final double HIDE_BODY_UNDER = 0.9;

    private static final ResourceLocation ATTACK_BG = ResourceLocation.withDefaultNamespace("hud/crosshair_attack_indicator_background");
    private static final ResourceLocation ATTACK_FG = ResourceLocation.withDefaultNamespace("hud/crosshair_attack_indicator_progress");
    private static final ResourceLocation ATTACK_FULL = ResourceLocation.withDefaultNamespace("hud/crosshair_attack_indicator_full");

    /** 1 right shoulder, -1 left, 0 centered. Saved in config/kingdom_core-camera.txt. */
    private static int shoulder = 1;
    /** Smoothed values the camera is drawn with. */
    private static double side = SIDE, back = DISTANCE;
    /** How much of the offset is used (0 to 1): walls shrink it at once, it grows back smoothly. */
    private static double open = 1;
    private static boolean wasActive = false;
    private static long lastNanos = 0;
    /** The camera's distance from the eyes last frame, after walls (the play test reads it). */
    public static double lastDistance = 0;
    /** How far the camera sat to the right of the eyes last frame (negative: left), blocks. */
    public static double lastRight = 0;
    /** Where the third-person crosshair was last drawn (GUI pixels), and how many frames drew it. */
    public static float crossX = -1, crossY = -1;
    public static int crosshairFrames = 0;
    public static boolean crosshairOnEnemy = false;
    /** Off: vanilla's F5 view (the play test's before picture). */
    public static boolean enabled = true;

    private ShoulderCam() {}

    static void init(IEventBus modBus) {
        modBus.addListener(ShoulderCam::onRegisterKeys);
        modBus.addListener(ShoulderCam::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(ShoulderCam::onTick);
        // first, so the arm-hiding Pre/Post pair in GearLookClient never sees a cancelled render
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, ShoulderCam::onRenderPlayer);
        load();
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(SHOULDER_KEY);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "shoulder_crosshair"),
                ShoulderCam::renderCrosshair);
    }

    /** The shoulder the camera is on now: 1 right, -1 left, 0 centered. */
    public static int shoulder() {
        return shoulder;
    }

    /** Right, left, centered, right again. */
    public static void cycle() {
        shoulder = shoulder == 1 ? -1 : shoulder == -1 ? 0 : 1;
        save();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            String where = shoulder == 1 ? "right shoulder" : shoulder == -1 ? "left shoulder" : "centered";
            mc.player.displayClientMessage(Component.literal("Camera: " + where + (active() ? "" : " (F5 for third person)")), true);
        }
    }

    private static void onTick(ClientTickEvent.Post event) {
        while (SHOULDER_KEY.consumeClick()) cycle();
    }

    /** True while the over-the-shoulder view is on: F5's back view. */
    public static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        return enabled && !mc.options.getCameraType().isFirstPerson() && !mc.options.getCameraType().isMirrored();
    }

    /**
     * Called at the end of {@code Camera.setup} (CameraShoulderMixin): where the camera goes instead of vanilla's spot
     * 4 blocks straight back, or null to leave it. {@code look}, {@code up} and {@code left} are the camera's axes.
     */
    @Nullable
    public static Vec3 place(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick,
            Vector3f look, Vector3f up, Vector3f left) {
        if (!enabled || !detached || mirrored || entity == null) {
            wasActive = false;
            lastDistance = 0;
            return null;
        }
        long now = System.nanoTime();
        double dt = lastNanos == 0 ? 0.016 : Math.min(0.1, Math.max(0.0005, (now - lastNanos) / 1e9));
        lastNanos = now;
        Vec3 eye = entity.getEyePosition(partialTick);
        float scale = entity instanceof LivingEntity le ? le.getScale() : 1f;
        double want = DISTANCE;
        if (entity.isSprinting()) want += SPRINT_EXTRA;
        if (entity.isPassenger()) want += MOUNT_EXTRA;
        want *= scale;
        double wantSide = shoulder * SIDE * scale * (entity.isPassenger() ? 1.2 : 1);
        if (!wasActive) {
            back = want; // F5 glides out from the head instead of snapping 4 blocks back
            side = wantSide * 0.3;
            open = 0.15;
            wasActive = true;
        }
        double k = Math.min(1, dt * 6);
        side += (wantSide - side) * k;
        back += (want - back) * k;
        Vec3 offset = new Vec3(-look.x() * back - left.x() * side + up.x() * UP * scale,
                -look.y() * back - left.y() * side + up.y() * UP * scale,
                -look.z() * back - left.z() * side + up.z() * UP * scale);
        double len = offset.length();
        if (len < 1e-4) return null;
        double free = clearFraction(level, entity, eye, offset);
        // a wall pulls the camera in at once (never see inside a block); open space lets it glide back out
        if (free < open) open = free;
        else open += (free - open) * Math.min(1, dt * 4);
        Vec3 at = eye.add(offset.scale(open));
        lastDistance = len * open;
        lastRight = -(at.subtract(eye).dot(new Vec3(left.x(), left.y(), left.z())));
        return at;
    }

    /** How much of eye -> eye + offset is clear of blocks (0 to 1), with a small box around the camera like vanilla. */
    private static double clearFraction(BlockGetter level, Entity entity, Vec3 eye, Vec3 offset) {
        double best = 1;
        double len = offset.length();
        for (int i = 0; i < 8; i++) {
            double cx = ((i & 1) * 2 - 1) * 0.1, cy = ((i >> 1 & 1) * 2 - 1) * 0.1, cz = ((i >> 2 & 1) * 2 - 1) * 0.1;
            Vec3 from = eye.add(cx, cy, cz);
            Vec3 to = from.add(offset);
            HitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
            if (hit.getType() == HitResult.Type.MISS) continue;
            double d = hit.getLocation().distanceTo(from) / len;
            if (d < best) best = d;
        }
        // stay a hair off the wall
        return Math.max(0, best - 0.05 / Math.max(len, 0.1));
    }

    /** Your own body is hidden while a tight spot has pushed the camera right up against your head. */
    private static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || !active() || !wasActive) return;
        if (lastDistance < HIDE_BODY_UNDER) event.setCanceled(true);
    }

    /**
     * The third-person crosshair: vanilla draws none outside first person. It sits on the screen spot of what your aim
     * ray hits (mc.hitResult, from your eyes, the same ray attacks, mining and skills use), or of a point far down the
     * ray when it hits nothing, so the shoulder offset never lies about where a hit lands.
     */
    private static void renderCrosshair(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !active() || !wasActive || mc.player.isSpectator()) return;
        float pt = delta.getGameTimeDeltaPartialTick(true);
        HitResult hit = mc.hitResult;
        Vec3 at = hit != null && hit.getType() != HitResult.Type.MISS ? hit.getLocation()
                : mc.player.getEyePosition(pt).add(mc.player.getViewVector(pt).scale(64));
        int w = g.guiWidth(), h = g.guiHeight();
        float[] p = WorldToScreen.project(at, w, h);
        if (p == null) return;
        int x = Math.round(p[0]), y = Math.round(p[1]);
        crossX = p[0];
        crossY = p[1];
        crosshairFrames++;
        boolean enemy = hit instanceof EntityHitResult eh && eh.getEntity() instanceof Enemy && eh.getEntity().isAlive();
        crosshairOnEnemy = enemy;
        RenderSystem.enableBlend();
        // our own cross, not vanilla's inverted one: that one vanishes on sand, snow and stone (play test 2026-12-19).
        // A white cross with a dark rim reads on any ground; red with corner ticks on an enemy.
        int core = enemy ? 0xFFFF5050 : 0xF0FFFFFF, rim = 0xA0000000;
        g.fill(x - 6, y - 1, x + 7, y + 2, rim);
        g.fill(x - 1, y - 6, x + 2, y + 7, rim);
        g.fill(x - 5, y, x + 6, y + 1, core);
        g.fill(x, y - 5, x + 1, y + 6, core);
        if (enemy) {
            int c = 0xE0FF4040;
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    int cx = x + sx * 8, cy = y + sy * 8;
                    g.fill(Math.min(cx, cx - sx * 3), cy, Math.max(cx, cx - sx * 3) + 1, cy + 1, c);
                    g.fill(cx, Math.min(cy, cy - sy * 3), cx + 1, Math.max(cy, cy - sy * 3) + 1, c);
                }
            }
        }
        if (mc.options.attackIndicator().get() == AttackIndicatorStatus.CROSSHAIR) {
            float f = mc.player.getAttackStrengthScale(0f);
            int ix = x - 8, iy = y - 7 + 16;
            boolean full = hit instanceof EntityHitResult eh2 && eh2.getEntity() instanceof LivingEntity && eh2.getEntity().isAlive()
                    && mc.player.getCurrentItemAttackStrengthDelay() > 5f && f >= 1f;
            if (full) {
                g.blitSprite(ATTACK_FULL, ix, iy, 16, 16);
            } else if (f < 1f) {
                int l = (int) (f * 17f);
                g.blitSprite(ATTACK_BG, ix, iy, 16, 4);
                g.blitSprite(ATTACK_FG, 16, 4, 0, 0, ix, iy, l, 4);
            }
        }
        RenderSystem.disableBlend();
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("kingdom_core-camera.txt");
    }

    private static void load() {
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            String s = Files.readString(f).trim();
            shoulder = s.equals("left") ? -1 : s.equals("center") ? 0 : 1;
        } catch (IOException | RuntimeException e) {
            KingdomCore.LOGGER.warn("couldn't read the camera setting", e);
        }
    }

    private static void save() {
        try {
            Files.writeString(file(), shoulder == 1 ? "right" : shoulder == -1 ? "left" : "center");
        } catch (IOException e) {
            KingdomCore.LOGGER.warn("couldn't save the camera setting", e);
        }
    }
}
