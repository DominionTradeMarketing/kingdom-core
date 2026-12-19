package com.dominiontrademarketing.kingdomcore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: a camera and weapon that feel alive, in first and third person (person 2026-12-19: "Both first person
 * and 3rd person should feel like this", cool and immersed). Like Camera Overhaul, Half-Life and Doom Eternal:
 * <ul>
 * <li>strafing and fast turns tilt the view a few degrees into the move, running leans it forward a hair;</li>
 * <li>landing from a jump or fall dips the view, harder the further you fell;</li>
 * <li>the weapon in your hands sways: it lags a little behind your turns and leans into strafes, then settles.</li>
 * </ul>
 * All small (a few degrees at most) and smoothed, so nothing jitters. Turning off View Bobbing in Video Settings turns
 * all of it off for players who get motion sick. Half strength in third person, where the body already shows motion.
 */
public final class CameraFeel {
    /** Draft: degrees of tilt per block/tick of sideways speed (walking strafe is about 0.2: 2 degrees). */
    static final float STRAFE_ROLL = 10f;
    /** Draft: degrees of tilt per degree/tick of turning (a fast flick of 25 deg/tick: about 2 degrees). */
    static final float TURN_ROLL = 0.08f;
    /** Draft: most tilt in degrees. */
    static final float MAX_ROLL = 3.5f;
    /** Draft: degrees the view leans forward per block/tick of forward speed (sprinting: about 0.8). */
    static final float RUN_PITCH = 3f;
    /** Draft: landing dip, degrees per block fallen, and the most. */
    static final float LAND_PER_BLOCK = 0.7f, LAND_MAX = 5f;

    private static long lastNanos = 0;
    private static float lastYaw = Float.NaN, lastPitch = Float.NaN;
    /** Smoothed per tick rates: turn (deg/tick, + right), look up/down (deg/tick, + down), strafe right and forward (b/tick). */
    private static float yawRate, pitchRate, strafe, forward;
    /** The tilt and lean last applied (the play test reads them). */
    public static float lastRoll = 0, lastLean = 0;
    private static boolean wasOnGround = true;
    private static float fallen = 0;
    private static float landDip = 0;
    private static long landAt = 0;

    private CameraFeel() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(CameraFeel::onTick);
        NeoForge.EVENT_BUS.addListener(CameraFeel::onAngles);
    }

    private static boolean enabled() {
        return Minecraft.getInstance().options.bobView().get();
    }

    /** Called once a frame from Camera.setup (CameraShoulderMixin): measures how the view moves. */
    public static void frame(Entity entity, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == null || entity != mc.getCameraEntity()) return;
        long now = System.nanoTime();
        double dt = lastNanos == 0 ? 0.016 : Math.min(0.1, Math.max(0.0005, (now - lastNanos) / 1e9));
        lastNanos = now;
        float yaw = entity.getViewYRot(partialTick), pitch = entity.getViewXRot(partialTick);
        float ticks = (float) (dt * 20);
        float yr = Float.isNaN(lastYaw) ? 0 : Mth.wrapDegrees(yaw - lastYaw) / ticks;
        float pr = Float.isNaN(lastPitch) ? 0 : (pitch - lastPitch) / ticks;
        lastYaw = yaw;
        lastPitch = pitch;
        float k = (float) (1 - Math.exp(-dt * 12));
        yawRate += (Mth.clamp(yr, -60, 60) - yawRate) * k;
        pitchRate += (Mth.clamp(pr, -60, 60) - pitchRate) * k;
        Vec3 v = new Vec3(entity.getX() - entity.xo, 0, entity.getZ() - entity.zo);
        double rad = Math.toRadians(yaw);
        double left = v.x * Math.cos(rad) + v.z * Math.sin(rad);
        double fwd = -v.x * Math.sin(rad) + v.z * Math.cos(rad);
        float km = (float) (1 - Math.exp(-dt * 8));
        strafe += ((float) -left - strafe) * km;
        forward += ((float) fwd - forward) * km;
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        boolean ground = mc.player.onGround();
        if (!ground && !mc.player.isPassenger() && !mc.player.getAbilities().flying && !mc.player.isInWater()) {
            fallen = Math.max(fallen, mc.player.fallDistance);
        }
        if (ground && !wasOnGround && fallen > 1.0f) {
            landDip = Math.min(LAND_MAX, 1f + fallen * LAND_PER_BLOCK);
            landAt = mc.level.getGameTime();
        }
        if (ground || mc.player.isInWater() || mc.player.isPassenger()) fallen = 0;
        wasOnGround = ground;
    }

    private static float strength() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled() || mc.player == null) return 0;
        if (mc.options.getCameraType().isFirstPerson()) return 1f;
        return mc.options.getCameraType().isMirrored() ? 0f : 0.5f;
    }

    private static void onAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        float s = strength();
        if (s <= 0 || mc.level == null || mc.player.isSleeping()) {
            lastRoll = 0;
            lastLean = 0;
            return;
        }
        float roll = Mth.clamp(strafe * STRAFE_ROLL + yawRate * TURN_ROLL, -MAX_ROLL, MAX_ROLL) * s;
        float lean = Mth.clamp(forward, -0.3f, 0.4f) * RUN_PITCH * s;
        float dip = 0;
        if (landDip > 0) {
            float age = (float) (mc.level.getGameTime() - landAt + event.getPartialTick());
            // quick drop (2 ticks), slow rise (8 ticks)
            if (age > 10) landDip = 0;
            else dip = landDip * (age < 2 ? age / 2f : 1f - (age - 2f) / 8f) * s;
        }
        lastRoll = roll;
        lastLean = lean;
        event.setRoll(event.getRoll() + roll);
        event.setPitch(event.getPitch() + lean + dip);
    }

    /** First person: called before the hands are drawn (HandSwayMixin). The weapon lags behind turns and leans into strafes. */
    public static void swayHands(PoseStack pose, float partialTick) {
        if (!enabled()) return;
        float x = Mth.clamp(-yawRate * 0.0025f - strafe * 0.12f, -0.07f, 0.07f);
        float y = Mth.clamp(pitchRate * 0.0025f, -0.05f, 0.05f) - Mth.clamp(forward, 0, 0.4f) * 0.04f;
        float z = Mth.clamp(-yawRate * 0.06f - strafe * 6f, -4f, 4f);
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(z));
    }
}
