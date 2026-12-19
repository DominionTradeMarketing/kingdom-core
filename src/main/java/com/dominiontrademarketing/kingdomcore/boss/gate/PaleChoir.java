package com.dominiontrademarketing.kingdomcore.boss.gate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Act 2 boss 13: The Pale Choir of the Hall of Echoes (ready Lv 56). A hooded choirmaster that floats over the
 * floor with the masks of its lost choir circling its head. Draft moves (endgame Draft doc), on the Act 2 pacing
 * rule (moves about 0.3, answers a player at range every few seconds):
 * <ul>
 * <li><b>Chord</b>: three rings of ground around it (close, middle, far) are marked; two light up purple, one stays
 * pale. When the chord lands the purple rings hit. Stand in the pale ring.</li>
 * <li><b>Echo</b>: a ghost ring marks where each fighter stands; a moment later the song repeats there. Keep
 * moving.</li>
 * <li><b>Blink</b> (no kiting): anyone far away sees a ghost mark appear beside them, then the Choir is there and
 * shrieks in a cone in front of it. Step out of the cone.</li>
 * <li><b>Crescendo</b> at 66% and 33% health: it rises and sings, warded (30% damage), and three voice circles light
 * on the floor. Standing in a circle for 2 s silences that voice; silence all three and it falls dazed (punish
 * window). Until then a pulse hurts everyone every 2 s.</li>
 * <li>Below 25%: every echo repeats twice.</li>
 * </ul>
 */
public class PaleChoir extends GateBoss {
    public static final int CHORD_WINDUP = 26, CHORD_EVERY = 120;
    public static final double BAND_WIDTH = 4;
    public static final int BANDS = 3;
    public static final int ECHO_DELAY = 24, ECHO_EVERY = 80;
    public static final double ECHO_RADIUS = 2.0;
    public static final int BLINK_WINDUP = 18, BLINK_EVERY = 70;
    public static final double BLINK_FROM = 9, SHRIEK_RANGE = 6.5, SHRIEK_HALF_ANGLE_COS = 0.55;
    public static final int CRESCENDO_MAX = 400, SILENCE_TICKS = 40, PULSE_EVERY = 40, SILENCED_TICKS = 80;
    public static final double VOICE_RING = 8, VOICE_RADIUS = 1.8;

    private static final DustParticleOptions SONG_MARK = new DustParticleOptions(new Vector3f(0.6f, 0.3f, 0.85f), 1.4f);
    private static final DustParticleOptions SAFE_MARK = new DustParticleOptions(new Vector3f(0.9f, 0.95f, 1.0f), 1.2f);
    private static final DustParticleOptions GHOST_MARK = new DustParticleOptions(new Vector3f(0.55f, 0.85f, 0.95f), 1.3f);

    private int chordCooldown = 70;
    private int chordTimer = -1;
    private int safeBand;
    private int echoCooldown = 40;
    /** Echoes waiting to land: spot and the tick they land on. */
    private final List<Object[]> echoes = new ArrayList<>();
    private int blinkCooldown = 50;
    private int blinkTimer = -1;
    @Nullable private UUID blinkTarget;
    private Vec3 blinkTo = Vec3.ZERO;
    private int crescendos;
    private int crescendoTimer = -1;
    private final List<Vec3> voices = new ArrayList<>();
    private final int[] silence = new int[3];

    public PaleChoir(EntityType<? extends Monster> type, Level level) {
        super(type, level, BossEvent.BossBarColor.WHITE);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return gateAttributes(15, 0.3);
    }

    @Override
    protected float designHealth() {
        return 3500;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 16f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected List<String> actions() {
        return List.of("attack", "chord", "echo", "blink", "crescendo");
    }

    // ------------------------------------------------------------------ rules (plain functions for the boot check)

    public boolean enraged() {
        return getHealth() < getMaxHealth() * 0.25f;
    }

    /** Health share at which the n-th crescendo comes (0-based), or 0 when there are no more. */
    public static float crescendoAt(int called) {
        return called == 0 ? 0.66f : called == 1 ? 0.33f : 0f;
    }

    /** Which chord ring a spot this far (flat) from the Choir is in: 0 close, 1 middle, 2 far, -1 outside them all. */
    public static int band(double distance) {
        if (distance < 0) return -1;
        int b = (int) Math.floor(distance / BAND_WIDTH);
        return b < BANDS ? b : -1;
    }

    /** Whether the chord hits a spot this far away when this ring is the safe one. */
    public static boolean chordHits(double distance, int safe) {
        int b = band(distance);
        return b >= 0 && b != safe;
    }

    // ------------------------------------------------------------------ the fight

    private boolean busy() {
        return chordTimer >= 0 || blinkTimer >= 0 || crescendoTimer >= 0;
    }

    @Override
    protected void fightTick(ServerLevel level, @Nullable LivingEntity target) {
        if (busy()) getNavigation().stop();
        tickEchoes(level);
        if (chordCooldown > 0) chordCooldown--;
        if (echoCooldown > 0) echoCooldown--;
        if (blinkCooldown > 0) blinkCooldown--;

        if (crescendoTimer >= 0) {
            crescendoTick(level);
            return;
        }
        if (blinkTimer >= 0) {
            blinkTick(level);
            return;
        }
        if (chordTimer >= 0) {
            chordTick(level);
            return;
        }
        float next = crescendoAt(crescendos);
        if (next > 0 && getHealth() < getMaxHealth() * next) {
            startCrescendo(level);
            return;
        }
        if (target == null) return;
        if (blinkCooldown == 0) {
            ServerPlayer far = farthestInSight(level, BLINK_FROM);
            if (far != null) {
                startBlink(level, far);
                return;
            }
            blinkCooldown = 15;
        }
        if (chordCooldown == 0 && distanceToSqr(target) < (BAND_WIDTH * BANDS) * (BAND_WIDTH * BANDS)) {
            chordTimer = 0;
            safeBand = random.nextInt(BANDS);
            play("chord");
            playSound(SoundEvents.ALLAY_AMBIENT_WITHOUT_ITEM, 3f, 0.5f);
            say(level, "The Choir draws breath. Stand in the pale ring!", ChatFormatting.LIGHT_PURPLE);
            return;
        }
        if (echoCooldown == 0) {
            long now = level.getGameTime();
            int marked = 0;
            for (ServerPlayer p : fighters(level)) {
                if (Math.abs(p.getY() - getY()) > 6) continue;
                echoes.add(new Object[] {p.position(), now + ECHO_DELAY});
                if (enraged()) echoes.add(new Object[] {p.position(), now + ECHO_DELAY * 2L});
                marked++;
            }
            echoCooldown = marked > 0 ? ECHO_EVERY : 20;
            if (marked > 0) {
                play("echo");
                playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 3f, 0.6f);
            }
        }
    }

    // ------------------------------------------------------------------ chord

    private void chordTick(ServerLevel level) {
        chordTimer++;
        if (chordTimer < CHORD_WINDUP) {
            if (chordTimer % 3 == 0) {
                for (int b = 0; b < BANDS; b++) {
                    double mid = BAND_WIDTH * b + BAND_WIDTH / 2;
                    if (b == safeBand) {
                        ring(level, SAFE_MARK, position(), mid, getY() + 0.15);
                    } else {
                        ring(level, SONG_MARK, position(), BAND_WIDTH * b + 0.4, getY() + 0.15);
                        ring(level, SONG_MARK, position(), mid, getY() + 0.15);
                        ring(level, SONG_MARK, position(), BAND_WIDTH * (b + 1) - 0.4, getY() + 0.15);
                    }
                }
            }
            return;
        }
        chordTimer = -1;
        chordCooldown = CHORD_EVERY;
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 2f, 1.4f);
        for (int b = 0; b < BANDS; b++) {
            if (b != safeBand) ring(level, ParticleTypes.SONIC_BOOM, position(), BAND_WIDTH * b + BAND_WIDTH / 2, getY() + 1);
        }
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - getY()) > 3) continue;
            double d = Math.sqrt(DrownedBishop.Mth2.flatDistSq(p.position(), position()));
            if (!chordHits(d, safeBand)) continue;
            p.invulnerableTime = 0;
            if (strike(p, 1.0f)) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1));
        }
    }

    // ------------------------------------------------------------------ echo

    private void tickEchoes(ServerLevel level) {
        if (echoes.isEmpty()) return;
        long now = level.getGameTime();
        echoes.removeIf(e -> {
            Vec3 spot = (Vec3) e[0];
            long at = (Long) e[1];
            if (now < at) {
                if (now % 3 == 0) ring(level, GHOST_MARK, spot, ECHO_RADIUS, spot.y + 0.15);
                return false;
            }
            level.playSound(null, spot.x, spot.y, spot.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 2f, 0.5f);
            level.sendParticles(ParticleTypes.SCULK_SOUL, spot.x, spot.y + 0.5, spot.z, 12, ECHO_RADIUS * 0.4, 0.4, ECHO_RADIUS * 0.4, 0.02);
            for (ServerPlayer p : fighters(level)) {
                if (Math.abs(p.getY() - spot.y) > 3 || DrownedBishop.Mth2.flatDistSq(p.position(), spot) > ECHO_RADIUS * ECHO_RADIUS) continue;
                p.invulnerableTime = 0;
                strike(p, 0.7f);
            }
            return true;
        });
    }

    // ------------------------------------------------------------------ blink

    private void startBlink(ServerLevel level, ServerPlayer p) {
        blinkTarget = p.getUUID();
        blinkTimer = 0;
        Vec3 toMe = position().subtract(p.position()).multiply(1, 0, 1);
        Vec3 off = toMe.lengthSqr() < 1.0E-4 ? new Vec3(2, 0, 0) : toMe.normalize().scale(2.5);
        blinkTo = p.position().add(off);
        play("blink");
        playSound(SoundEvents.ENDERMAN_TELEPORT, 2f, 0.5f);
        p.displayClientMessage(Component.literal("The Choir is coming for you! Step aside!").withStyle(ChatFormatting.RED), true);
    }

    private void blinkTick(ServerLevel level) {
        blinkTimer++;
        if (blinkTimer < BLINK_WINDUP) {
            if (blinkTimer % 3 == 0) {
                ring(level, GHOST_MARK, blinkTo, 1.2, blinkTo.y + 0.15);
                level.sendParticles(ParticleTypes.SCULK_SOUL, blinkTo.x, blinkTo.y + 1, blinkTo.z, 2, 0.3, 0.6, 0.3, 0.01);
            }
            return;
        }
        blinkTimer = -1;
        blinkCooldown = BLINK_EVERY;
        level.sendParticles(ParticleTypes.SCULK_SOUL, getX(), getY() + 1.5, getZ(), 20, 0.5, 1, 0.5, 0.02);
        teleportTo(blinkTo.x, blinkTo.y, blinkTo.z);
        ServerPlayer p = blinkTarget == null ? null : level.getServer().getPlayerList().getPlayer(blinkTarget);
        Vec3 facing = p != null && p.level() == level ? p.position().subtract(position()).multiply(1, 0, 1) : getViewVector(1f);
        if (facing.lengthSqr() < 1.0E-4) facing = getViewVector(1f);
        getLookControl().setLookAt(position().x + facing.x, getEyeY(), position().z + facing.z, 60f, 60f);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 2f, 1.6f);
        level.sendParticles(ParticleTypes.SONIC_BOOM, getX() + facing.normalize().x * 3, getY() + 1.2, getZ() + facing.normalize().z * 3, 1, 0, 0, 0, 0);
        for (ServerPlayer f : fighters(level)) {
            if (Math.abs(f.getY() - getY()) > 3) continue;
            if (!Rootmother.inCone(position(), facing, f.position(), SHRIEK_RANGE, SHRIEK_HALF_ANGLE_COS)) continue;
            f.invulnerableTime = 0;
            if (strike(f, 0.8f)) throwFrom(f, position(), 0.9);
        }
    }

    // ------------------------------------------------------------------ crescendo

    private void startCrescendo(ServerLevel level) {
        crescendos++;
        crescendoTimer = 0;
        voices.clear();
        Vec3 c = home() != null ? Vec3.atBottomCenterOf(home()) : position();
        double turn = random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < 3; i++) {
            double a = turn + i * Math.PI * 2 / 3;
            voices.add(new Vec3(c.x + Math.cos(a) * VOICE_RING, getY(), c.z + Math.sin(a) * VOICE_RING));
            silence[i] = 0;
        }
        ward(CRESCENDO_MAX);
        play("crescendo");
        playSound(SoundEvents.ALLAY_AMBIENT_WITH_ITEM, 3f, 0.4f);
        say(level, "The Choir sings! Stand in the three voice circles to silence them!", ChatFormatting.AQUA);
    }

    private void crescendoTick(ServerLevel level) {
        crescendoTimer++;
        getNavigation().stop();
        int silenced = 0;
        for (int i = 0; i < voices.size(); i++) {
            Vec3 v = voices.get(i);
            boolean done = silence[i] >= SILENCE_TICKS;
            if (!done) {
                for (ServerPlayer p : fighters(level)) {
                    if (Math.abs(p.getY() - v.y) <= 2.5 && DrownedBishop.Mth2.flatDistSq(p.position(), v) <= VOICE_RADIUS * VOICE_RADIUS) {
                        silence[i]++;
                        if (silence[i] >= SILENCE_TICKS) {
                            level.playSound(null, v.x, v.y, v.z, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.HOSTILE, 2f, 0.6f);
                            say(level, "A voice falls silent.", ChatFormatting.YELLOW);
                        }
                        break;
                    }
                }
            }
            if (silence[i] >= SILENCE_TICKS) {
                silenced++;
            } else if (crescendoTimer % 4 == 0) {
                ring(level, GHOST_MARK, v, VOICE_RADIUS, v.y + 0.15);
                level.sendParticles(ParticleTypes.NOTE, v.x, v.y + 1.5, v.z, 1, 0.3, 0.3, 0.3, 1);
            }
        }
        if (silenced == voices.size()) {
            crescendoTimer = -1;
            ward(0);
            stun(SILENCED_TICKS);
            playSound(SoundEvents.GLASS_BREAK, 3f, 0.5f);
            say(level, "The Choir falls silent! Strike now!", ChatFormatting.GOLD);
            return;
        }
        if (crescendoTimer % PULSE_EVERY == 0) {
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 3f, 1.2f);
            for (ServerPlayer p : fighters(level)) {
                p.invulnerableTime = 0;
                strike(p, 0.25f);
            }
        }
        if (crescendoTimer >= CRESCENDO_MAX) {
            crescendoTimer = -1;
            ward(0);
            say(level, "The song fades.", ChatFormatting.GRAY);
        }
    }

    // ------------------------------------------------------------------ boot check hooks

    /** Boot check: starts a crescendo now (warded, three voices). */
    void testCrescendo() {
        if (level() instanceof ServerLevel level) startCrescendo(level);
    }

    /** Boot check: silences every voice and runs one tick of the song. */
    void testSilenceAll() {
        for (int i = 0; i < silence.length; i++) silence[i] = SILENCE_TICKS;
        if (level() instanceof ServerLevel level) crescendoTick(level);
    }

    int voiceCount() {
        return voices.size();
    }

    // ------------------------------------------------------------------ misc

    private void say(ServerLevel level, String text, ChatFormatting color) {
        for (ServerPlayer p : fighters(level)) p.displayClientMessage(Component.literal(text).withStyle(color, ChatFormatting.BOLD), true);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) play("attack");
        return hit;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Crescendos", crescendos);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        crescendos = tag.getInt("Crescendos");
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.ALLAY_AMBIENT_WITHOUT_ITEM;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.AMETHYST_BLOCK_HIT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.AMETHYST_CLUSTER_BREAK;
    }

    @Override
    public float getVoicePitch() {
        return 0.5f;
    }
}
