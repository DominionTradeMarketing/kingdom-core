package com.dominiontrademarketing.kingdomcore.anim;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Cue;
import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Kind;
import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Phase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;

/** The client follows spawned arrows instead of assuming a straight shot. */
public final class ArcherFx {
    private enum Quality { LOW, MEDIUM, HIGH, ULTRA }
    private static ModConfigSpec.EnumValue<Quality> quality;
    private static ModConfigSpec.BooleanValue cameraKick;
    private static final ResourceLocation WIND = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID,
            "textures/effect/archer_wind.png");
    private static final Map<Integer, Trail> TRAILS = new LinkedHashMap<>();
    private static final ArrayDeque<Pulse> PULSES = new ArrayDeque<>();
    private static final Map<AbstractClientPlayer, Integer> ROLLS = new WeakHashMap<>();
    private static ClientLevel level;
    private static long shake = -100;
    private record Pulse(Cue cue, long time, int duration) {}

    static final class Trail {
        final Cue launch;
        final Vec3[] path = new Vec3[6];
        int length, age, fading;
        AbstractArrow arrow;

        Trail(Cue cue) {
            launch = cue;
            add(cue.at());
        }

        void add(Vec3 next) {
            if (length > 0 && next.distanceToSqr(path[0]) < .0001) return;
            length = Math.min(length + 1, path.length);
            System.arraycopy(path, 0, path, 1, length - 1);
            path[0] = next;
        }

        boolean expired() {
            if (fading != 0) return ++fading > 5;
            if (++age > 64) return true;
            if (arrow == null && level.getEntity(launch.id()) instanceof AbstractArrow a) arrow = a;
            if (arrow == null) return age > 6;
            if (arrow.isRemoved() || arrow.getDeltaMovement().lengthSqr() < .01) fading = 1;
            else add(arrow.getPosition(0));
            return false;
        }
    }

    private ArcherFx() {}

    public static void configure(ModContainer mod) {
        var b = new ModConfigSpec.Builder();
        quality = b.comment("Archer ribbons and debris. Minecraft particle settings can lower detail.")
                .defineEnum("quality", Quality.HIGH);
        cameraKick = b.comment("Small roll accent on powerful shots. Does not affect aim.").define("cameraKick", false);
        mod.registerConfig(ModConfig.Type.CLIENT, b.build(), "kingdom-core-archer.toml");
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(ArcherFx::tick);
        NeoForge.EVENT_BUS.addListener(ArcherFx::render);
        NeoForge.EVENT_BUS.addListener(ArcherFx::camera);
    }

    private static void sync() {
        ClientLevel current = Minecraft.getInstance().level;
        if (level == current) return;
        PULSES.clear();
        TRAILS.clear();
        ROLLS.clear();
        level = current;
        shake = -100;
    }

    static void roll(AbstractClientPlayer p) {
        sync();
        ROLLS.put(p, p.tickCount);
        pulse(new Cue(Kind.SHOT, Phase.BLOCK, p.getId(), p.position().add(0, .12, 0), new Vec3(0, -1, 0)), 8);
    }

    private static void pulse(Cue cue, int ticks) {
        if (PULSES.size() >= 128) PULSES.removeFirst();
        PULSES.addLast(new Pulse(cue, level.getGameTime(), ticks));
    }

    static void receive(ArcherSignal signal) {
        sync();
        if (level == null || Minecraft.getInstance().player == null) return;
        boolean chime = false, fan = false;
        for (Cue c : signal.cues()) {
            Kind kind = c.kind();
            if (c.phase() != Phase.START) {
                Trail path = TRAILS.get(c.id());
                if (path != null) {
                    path.add(c.at());
                    path.fading = 1;
                }
                pulse(c, kind == Kind.SNARE ? 22 : kind == Kind.BLAST || kind == Kind.FINISH ? 16 : 9);
                if (c.phase() == Phase.BLOCK) debris(c);
                if (!chime && (kind == Kind.FULL || kind == Kind.SNARE || kind == Kind.FINISH || kind == Kind.RAIN)) {
                    sound(c.at(), SoundEvents.AMETHYST_BLOCK_HIT, kind == Kind.RAIN ? .09f : .25f, 1.12f + (c.id() & 3)*.11f);
                    chime = true;
                }
                continue;
            }
            if (kind == Kind.CANOPY) {
                pulse(c, 61);
                sound(c.at().add(0, 4, 0), SoundEvents.TRIDENT_RIPTIDE_1.value(), .4f, 1.38f);
            } else if (kind == Kind.THROUGH || kind == Kind.PIERCE) {
                pulse(c, 10);
                if (kind == Kind.PIERCE) sound(c.at(), SoundEvents.TRIDENT_THROW.value(), .38f, 1.67f);
            } else {
                if (TRAILS.size() >= 96) TRAILS.remove(TRAILS.keySet().iterator().next());
                TRAILS.put(c.id(), new Trail(c));
                if (kind != Kind.RAIN && (kind != Kind.FAN || !fan)) pulse(c, kind == Kind.FINISH ? 12 : 7);
                if (kind == Kind.FAN) fan = true;
                if (kind == Kind.FINISH || kind == Kind.FULL) sound(c.at(), SoundEvents.TRIDENT_THROW.value(), .27f, 1.4f);
                if (kind == Kind.RAIN && !chime) {
                    sound(c.at().add(0, -5, 0), SoundEvents.PLAYER_ATTACK_SWEEP, .11f, 1.6f);
                    chime = true;
                }
            }
            if ((kind == Kind.BLAST || kind == Kind.FINISH) &&
                    Minecraft.getInstance().player.getEyePosition().distanceToSqr(c.at()) < .45) shake = level.getGameTime();
        }
    }

    private static void sound(Vec3 at, SoundEvent s, float gain, float pitch) {
        level.playLocalSound(at.x, at.y, at.z, s, SoundSource.PLAYERS, gain, pitch, false);
    }

    private static void debris(Cue cue) {
        if (detail() < 2 || Minecraft.getInstance().player.distanceToSqr(cue.at()) > 18*18) return;
        Vec3 p = cue.at(), dir = cue.direction();
        var state = level.getBlockState(BlockPos.containing(p.add(dir.scale(.025))));
        if (state.isAir()) return;
        var chip = new BlockParticleOption(ParticleTypes.BLOCK, state);
        for (int i = 0; i < (cue.kind() == Kind.BLAST ? 6 : 2); i++) {
            double a = cue.id() + 2.4*i;
            level.addParticle(chip, p.x, p.y, p.z, Math.sin(a)*.13 - dir.x*.1, .11 - dir.y*.1, Math.cos(a)*.13 - dir.z*.1);
        }
    }

    private static int detail() {
        ParticleStatus setting = Minecraft.getInstance().options.particles().get();
        return Math.min(quality.get().ordinal(), setting == ParticleStatus.MINIMAL ? 0 : setting == ParticleStatus.DECREASED ? 1 : 3);
    }

    private static void camera(ViewportEvent.ComputeCameraAngles event) {
        if (level == null || !cameraKick.get()) return;
        double t = level.getGameTime() - shake + event.getPartialTick();
        if (t >= 0 && t < 5) event.setRoll(event.getRoll() + (float) (.29 * Math.sin(2.2*t) * (1 - t/5)));
    }

    private static void tick(ClientTickEvent.Post event) {
        sync();
        if (level == null || Minecraft.getInstance().isPaused()) return;
        TRAILS.values().removeIf(Trail::expired);
        PULSES.removeIf(e -> level.getGameTime() - e.time >= e.duration);
        ROLLS.entrySet().removeIf(e -> e.getKey().isRemoved() || !e.getKey().isAlive() || e.getKey().tickCount - e.getValue() >= 15);
        var p = Minecraft.getInstance().player;
        if (p == null || !ArcherPose.active(p) || !p.isUsingItem() || !(p.getUseItem().getItem() instanceof BowItem)) return;
        int t = p.getTicksUsingItem();
        if (t == 2) sound(p.position(), SoundEvents.CROSSBOW_LOADING_START.value(), .15f, 1.65f);
        if (t == 9 || t == 15) sound(p.position(), SoundEvents.AMETHYST_BLOCK_CHIME, .13f, t == 9 ? 1.19f : 1.78f);
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || level == null
                || level != Minecraft.getInstance().level) return;
        var camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        float dt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var type = RenderType.entityTranslucentEmissive(WIND, false);
        ArcherWind wind = null;
        int limit = detail();
        for (var p : level.players()) {
            if (p.distanceToSqr(eye) > 28*28 || p.isInvisibleTo(Minecraft.getInstance().player)) continue;
            Integer roll = ROLLS.get(p);
            boolean bow = p.getMainHandItem().getItem() instanceof BowItem;
            boolean draw = bow && p.isUsingItem() && p.getUseItem() == p.getMainHandItem() && ArcherPose.active(p);
            float volley = bow ? ArcherPose.barrageAge(p, dt) : -1;
            if (roll == null && !draw && volley < 0) continue;
            if (wind == null) wind = new ArcherWind(buffers.getBuffer(type), event.getPoseStack().last().pose(), eye, limit);
            boolean first = p == camera.getEntity() && !camera.isDetached();
            if (roll != null) wind.roll(p.getPosition(dt), p.getDeltaMovement(), p.getViewVector(dt), p.tickCount - roll + dt, first);
            if (draw || volley >= 0) wind.draw(p.getEyePosition(dt), p.getViewVector(dt),
                    p.getMainArm() == HumanoidArm.LEFT ? -1 : 1, p.getTicksUsingItem() + dt, volley, first);
        }
        for (var trail : TRAILS.values()) {
            if (eye.distanceToSqr(trail.path[0]) > 48*48) continue;
            if (wind == null) wind = new ArcherWind(buffers.getBuffer(type), event.getPoseStack().last().pose(), eye, limit);
            wind.trail(trail, dt);
        }
        for (var pulse : PULSES) {
            if (eye.distanceToSqr(pulse.cue.at()) > 56*56) continue;
            if (wind == null) wind = new ArcherWind(buffers.getBuffer(type), event.getPoseStack().last().pose(), eye, limit);
            wind.pulse(pulse.cue, (level.getGameTime() - pulse.time + dt) / pulse.duration);
        }
        if (wind != null) buffers.endBatch(type);
    }
}
