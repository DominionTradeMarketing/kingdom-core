package com.dominiontrademarketing.kingdomcore.boss.gate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import net.minecraft.world.entity.LightningBolt;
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
 * Act 2 boss 12: Sereth the Storm Wyrm of the Thunder Peak (ready Lv 54). A long four-legged storm dragon with
 * lightning in its scales. Draft moves (endgame Draft doc), all following the Act 2 pacing rule (walks about 0.3,
 * answers a player at range every few seconds):
 * <ul>
 * <li><b>Lightning call</b>: a blue ring marks the ground under each fighter; step out before the bolt lands.</li>
 * <li><b>Storm breath</b>: it rears its head and a crackling lane marks where the breath goes, then the lane burns.
 * </li>
 * <li><b>Dive</b> (no kiting): anyone far away sees a lane drawn to them, then the wyrm charges down it. Sidestep:
 * if the dive hits nobody it skids into the ground and lies dazed (punish window).</li>
 * <li><b>Storm</b> at 66% and 33% health: it rears up and channels for 8 s. Bolts rain on marked spots all over the
 * arena and keep finding anyone far away; the eye of the storm (close to the wyrm) is safe, and it does not move or
 * use other moves meanwhile: get in and hit it.</li>
 * <li>Below 25%: dives chain twice and lightning comes faster.</li>
 * </ul>
 */
public class StormWyrm extends GateBoss {
    public static final int CALL_WINDUP = 22, CALL_EVERY = 90, CALL_EVERY_ENRAGED = 65;
    public static final double CALL_RADIUS = 2.2;
    public static final int MAX_RINGS = 6;
    public static final int BREATH_WINDUP = 18, BREATH_BURN = 24, BREATH_EVERY = 110;
    public static final double BREATH_LENGTH = 13, BREATH_HALF_WIDTH = 1.4;
    public static final int DIVE_WINDUP = 18, DIVE_EVERY = 60, DIVE_MAX_TICKS = 24, SKID_TICKS = 60;
    public static final double DIVE_FROM = 9, DIVE_SPEED = 1.3, DIVE_HIT = 2.2, DIVE_OVERSHOOT = 3;
    public static final int STORM_WINDUP = 40, STORM_TICKS = 160, STORM_BOLT_MARK = 20;
    public static final double EYE_RADIUS = 6, STORM_RADIUS = 20;

    private static final DustParticleOptions STORM_MARK = new DustParticleOptions(new Vector3f(0.35f, 0.75f, 1.0f), 1.4f);

    private int callCooldown = 60;
    private int callTimer = -1;
    private final List<Vec3> rings = new ArrayList<>();
    private int breathCooldown = 70;
    private int breathTimer = -1;
    private Vec3[] breathLane;
    private final Map<UUID, Long> burnHit = new HashMap<>();
    private int diveCooldown = 50;
    private int diveTimer = -1;
    private int divesLeft;
    @Nullable private UUID diveTarget;
    private Vec3 diveFrom = Vec3.ZERO, diveTo = Vec3.ZERO;
    private boolean diveHitSomeone;
    private final Set<UUID> diveHits = new HashSet<>();
    private int storms;
    private int stormTimer = -1;
    /** Storm bolts waiting to land: spot and the tick they land on. */
    private final List<Object[]> stormBolts = new ArrayList<>();

    public StormWyrm(EntityType<? extends Monster> type, Level level) {
        super(type, level, BossEvent.BossBarColor.BLUE);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return gateAttributes(15, 0.3);
    }

    @Override
    protected float designHealth() {
        return 3300;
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
        return List.of("attack", "breath", "dive", "call", "storm");
    }

    // ------------------------------------------------------------------ rules (plain functions for the boot check)

    public boolean enraged() {
        return getHealth() < getMaxHealth() * 0.25f;
    }

    /** Health share at which the n-th storm comes (0-based), or 0 when there are no more. */
    public static float stormAt(int called) {
        return called == 0 ? 0.66f : called == 1 ? 0.33f : 0f;
    }

    /** Whether a spot this far (flat) from the wyrm is in the eye of the storm (safe from storm bolts). */
    public static boolean inEye(double distance) {
        return distance <= EYE_RADIUS;
    }

    /** Where a dive ends: past the target by {@link #DIVE_OVERSHOOT}, so a fighter who stays put is run through. */
    public static Vec3 diveEnd(Vec3 from, Vec3 target) {
        Vec3 d = target.subtract(from).multiply(1, 0, 1);
        if (d.lengthSqr() < 1.0E-4) return target;
        return target.add(d.normalize().scale(DIVE_OVERSHOOT));
    }

    // ------------------------------------------------------------------ the fight

    private boolean busy() {
        return callTimer >= 0 || breathTimer >= 0 || diveTimer >= 0 || stormTimer >= 0;
    }

    @Override
    protected void fightTick(ServerLevel level, @Nullable LivingEntity target) {
        if (busy()) getNavigation().stop();
        tickBreathLane(level);
        if (callCooldown > 0) callCooldown--;
        if (breathCooldown > 0) breathCooldown--;
        if (diveCooldown > 0) diveCooldown--;

        if (stormTimer >= 0) {
            stormTick(level);
            return;
        }
        if (diveTimer >= 0) {
            diveTick(level);
            return;
        }
        if (callTimer >= 0) {
            callTick(level);
            return;
        }
        if (breathTimer >= 0) {
            breathTick(level);
            return;
        }
        float next = stormAt(storms);
        if (next > 0 && getHealth() < getMaxHealth() * next) {
            storms++;
            stormTimer = 0;
            stormBolts.clear();
            play("storm");
            playSound(SoundEvents.ENDER_DRAGON_GROWL, 3f, 0.8f);
            say(level, "Sereth calls the storm! Get close to it: the eye is safe!", ChatFormatting.AQUA);
            return;
        }
        if (target == null) return;
        if (diveCooldown == 0) {
            ServerPlayer far = farthestInSight(level, DIVE_FROM);
            if (far != null) {
                divesLeft = enraged() ? 2 : 1;
                startDive(level, far);
                return;
            }
            diveCooldown = 15;
        }
        if (breathCooldown == 0 && distanceToSqr(target) < BREATH_LENGTH * BREATH_LENGTH) {
            Vec3 d = target.position().subtract(position()).multiply(1, 0, 1);
            Vec3 dir = d.lengthSqr() < 1.0E-4 ? getViewVector(1f).multiply(1, 0, 1).normalize() : d.normalize();
            breathLane = new Vec3[] {position(), position().add(dir.scale(BREATH_LENGTH))};
            burnHit.clear();
            breathTimer = 0;
            play("breath");
            playSound(SoundEvents.ENDER_DRAGON_AMBIENT, 2.5f, 1.2f);
            return;
        }
        if (callCooldown == 0) {
            planRings(level);
            if (!rings.isEmpty()) {
                callTimer = 0;
                play("call");
                playSound(SoundEvents.TRIDENT_THUNDER.value(), 1.5f, 1.4f);
                say(level, "The sky crackles above you. Move!", ChatFormatting.AQUA);
                return;
            }
            callCooldown = 20;
        }
    }

    // ------------------------------------------------------------------ lightning call

    private void planRings(ServerLevel level) {
        rings.clear();
        for (ServerPlayer p : fighters(level)) {
            if (rings.size() >= MAX_RINGS) break;
            if (Math.abs(p.getY() - getY()) > 6) continue;
            rings.add(new Vec3(p.getX(), getY(), p.getZ()));
            if (enraged() && rings.size() < MAX_RINGS) {
                Vec3 look = p.getViewVector(1f).multiply(1, 0, 1);
                if (look.lengthSqr() > 1.0E-4) {
                    Vec3 ahead = p.position().add(look.normalize().scale(CALL_RADIUS * 1.8));
                    rings.add(new Vec3(ahead.x, getY(), ahead.z));
                }
            }
        }
    }

    private void callTick(ServerLevel level) {
        callTimer++;
        if (callTimer < CALL_WINDUP) {
            if (callTimer % 3 == 0) for (Vec3 r : rings) ring(level, STORM_MARK, r, CALL_RADIUS, r.y + 0.15);
            return;
        }
        callTimer = -1;
        callCooldown = enraged() ? CALL_EVERY_ENRAGED : CALL_EVERY;
        for (Vec3 r : rings) boltAt(level, r, CALL_RADIUS, 0.9f);
        rings.clear();
    }

    /** A bolt lands here: a visual lightning strike, and a hit on anyone within the radius. */
    private void boltAt(ServerLevel level, Vec3 at, double radius, float scale) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(at.x, at.y, at.z);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + 0.5, at.z, 25, radius * 0.4, 0.4, radius * 0.4, 0.2);
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - at.y) > 3) continue;
            if (DrownedBishop.Mth2.flatDistSq(p.position(), at) > radius * radius) continue;
            p.invulnerableTime = 0;
            if (strike(p, scale)) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1));
        }
    }

    // ------------------------------------------------------------------ storm breath

    private void breathTick(ServerLevel level) {
        breathTimer++;
        if (breathTimer < BREATH_WINDUP) {
            if (breathTimer % 3 == 0 && breathLane != null) line(level, STORM_MARK, breathLane[0].add(0, 0.15, 0), breathLane[1].add(0, 0.15, 0), 0.6);
            return;
        }
        if (breathTimer == BREATH_WINDUP) playSound(SoundEvents.TRIDENT_THUNDER.value(), 2f, 1.8f);
        if (breathTimer < BREATH_WINDUP + BREATH_BURN) return; // tickBreathLane hits while it burns
        breathTimer = -1;
        breathLane = null;
        breathCooldown = BREATH_EVERY;
    }

    private void tickBreathLane(ServerLevel level) {
        if (breathLane == null || breathTimer < BREATH_WINDUP) return;
        if (tickCount % 2 == 0) {
            Vec3 a = breathLane[0].add(0, 1.2, 0), b = breathLane[1].add(0, 0.6, 0);
            line(level, ParticleTypes.ELECTRIC_SPARK, a, b, 0.7);
        }
        long now = level.getGameTime();
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - getY()) > 3) continue;
            if (!ForgeTitan.inLane(p.position(), breathLane[0], breathLane[1], BREATH_HALF_WIDTH)) continue;
            Long last = burnHit.get(p.getUUID());
            if (last != null && now - last < 8) continue;
            burnHit.put(p.getUUID(), now);
            p.invulnerableTime = 0;
            strike(p, 0.35f);
        }
    }

    // ------------------------------------------------------------------ dive

    private void startDive(ServerLevel level, ServerPlayer p) {
        diveTarget = p.getUUID();
        diveTimer = 0;
        diveHitSomeone = false;
        diveHits.clear();
        play("dive");
        playSound(SoundEvents.PHANTOM_SWOOP, 3f, 0.6f);
        p.displayClientMessage(Component.literal("Sereth is about to dive at you! Sidestep!").withStyle(ChatFormatting.RED), true);
    }

    private void diveTick(ServerLevel level) {
        diveTimer++;
        if (diveTimer < DIVE_WINDUP) {
            ServerPlayer p = diveTarget == null ? null : level.getServer().getPlayerList().getPlayer(diveTarget);
            if (p != null && p.level() == level) {
                diveFrom = position();
                diveTo = diveEnd(diveFrom, p.position());
                getLookControl().setLookAt(p, 30f, 30f);
            }
            if (diveTimer % 3 == 0 && diveTo != Vec3.ZERO) line(level, STORM_MARK, diveFrom.add(0, 0.15, 0), diveTo.add(0, 0.15, 0), 0.7);
            return;
        }
        if (diveTimer == DIVE_WINDUP && diveTo == Vec3.ZERO) diveTo = diveEnd(position(), position().add(getViewVector(1f).scale(10)));
        // Charge along the lane.
        Vec3 d = diveTo.subtract(position()).multiply(1, 0, 1);
        boolean arrived = d.length() < DIVE_SPEED || diveTimer - DIVE_WINDUP > DIVE_MAX_TICKS;
        if (!arrived) {
            Vec3 step = d.normalize().scale(DIVE_SPEED);
            setDeltaMovement(step.x, getDeltaMovement().y, step.z);
            hurtMarked = true;
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 1, getZ(), 4, 0.8, 0.5, 0.8, 0.05);
            for (ServerPlayer p : fighters(level)) {
                if (diveHits.contains(p.getUUID()) || p.distanceToSqr(this) > DIVE_HIT * DIVE_HIT * 2) continue;
                if (DrownedBishop.Mth2.flatDistSq(p.position(), position()) > DIVE_HIT * DIVE_HIT || Math.abs(p.getY() - getY()) > 3) continue;
                diveHits.add(p.getUUID());
                diveHitSomeone = true;
                p.invulnerableTime = 0;
                if (strike(p, 1.0f)) throwFrom(p, position(), 1.2);
            }
            return;
        }
        setDeltaMovement(0, getDeltaMovement().y, 0);
        diveTimer = -1;
        if (!diveHitSomeone) {
            divesLeft = 0;
            diveCooldown = DIVE_EVERY;
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2f, 0.7f);
            level.sendParticles(ParticleTypes.EXPLOSION, getX(), getY() + 0.5, getZ(), 3, 1, 0.2, 1, 0);
            stun(SKID_TICKS);
            say(level, "Sereth skids into the rock! Strike now!", ChatFormatting.GOLD);
            return;
        }
        if (--divesLeft > 0) {
            ServerPlayer again = farthestInSight(level, DIVE_FROM * 0.6);
            if (again != null) {
                startDive(level, again);
                return;
            }
        }
        diveCooldown = DIVE_EVERY;
    }

    // ------------------------------------------------------------------ storm

    private void stormTick(ServerLevel level) {
        stormTimer++;
        if (stormTimer < STORM_WINDUP) {
            if (stormTimer % 4 == 0) ring(level, ParticleTypes.CLOUD, position(), EYE_RADIUS, getY() + 3);
            return;
        }
        long now = level.getGameTime();
        Vec3 c = home() != null ? Vec3.atBottomCenterOf(home()) : position();
        if (stormTimer % 4 == 0) ring(level, STORM_MARK, position(), EYE_RADIUS, getY() + 0.2); // the eye
        // New bolts: a random spot every 8 ticks, and each far fighter every 30 ticks.
        if (stormTimer % 8 == 0) {
            for (int tries = 0; tries < 6; tries++) {
                double a = random.nextDouble() * Math.PI * 2, r = Math.sqrt(random.nextDouble()) * STORM_RADIUS;
                Vec3 spot = new Vec3(c.x + Math.cos(a) * r, getY(), c.z + Math.sin(a) * r);
                if (inEye(Math.sqrt(DrownedBishop.Mth2.flatDistSq(spot, position())))) continue;
                stormBolts.add(new Object[] {spot, now + STORM_BOLT_MARK});
                break;
            }
        }
        if (stormTimer % 30 == 0) {
            for (ServerPlayer p : fighters(level)) {
                if (inEye(Math.sqrt(DrownedBishop.Mth2.flatDistSq(p.position(), position())))) continue;
                stormBolts.add(new Object[] {new Vec3(p.getX(), getY(), p.getZ()), now + STORM_BOLT_MARK});
            }
        }
        stormBolts.removeIf(b -> {
            Vec3 spot = (Vec3) b[0];
            long at = (Long) b[1];
            if (now >= at) {
                boltAt(level, spot, CALL_RADIUS, 0.7f);
                return true;
            }
            if (now % 3 == 0) ring(level, STORM_MARK, spot, CALL_RADIUS, spot.y + 0.15);
            return false;
        });
        if (stormTimer < STORM_WINDUP + STORM_TICKS) return;
        stormTimer = -1;
        stormBolts.clear();
        say(level, "The storm breaks.", ChatFormatting.GRAY);
    }

    public boolean storming() {
        return stormTimer >= STORM_WINDUP;
    }

    // ------------------------------------------------------------------ boot check hooks

    /** Boot check: a dive at an empty spot right now; returns whether it ended dazed (a miss). */
    boolean testDiveMiss(Vec3 to) {
        diveTarget = null;
        divesLeft = 1;
        diveHitSomeone = false;
        diveHits.clear();
        diveFrom = position();
        diveTo = to;
        diveTimer = DIVE_WINDUP;
        for (int i = 0; i < DIVE_MAX_TICKS + 4 && diveTimer >= 0; i++) {
            if (level() instanceof ServerLevel level) diveTick(level);
        }
        return isStunned();
    }

    /** Boot check: starts a storm now; ticks it to the end; returns how many ticks it ran. */
    int testStorm() {
        storms++;
        stormTimer = 0;
        int n = 0;
        while (stormTimer >= 0 && n < STORM_WINDUP + STORM_TICKS + 5 && level() instanceof ServerLevel level) {
            stormTick(level);
            n++;
        }
        return n;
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
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(net.minecraft.world.damagesource.DamageTypes.LIGHTNING_BOLT)) return false; // its own storm
        return super.hurt(source, amount);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Storms", storms);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        storms = tag.getInt("Storms");
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.ENDER_DRAGON_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ENDER_DRAGON_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ENDER_DRAGON_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 1.3f;
    }
}
