package com.dominiontrademarketing.kingdomcore.boss;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.combat.Stagger;
import com.dominiontrademarketing.kingdomcore.enemy.Creatures;
import com.dominiontrademarketing.kingdomcore.registry.ModBosses;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;

/**
 * Rare boss: the Hollow Stag. A huge stag of mist and bone that walks the forests at night (gone at dawn).
 * <p>Reworked 2026-12-19 after a live fight ("the animations were glitchy af ... attacks sucked and didn't make sense
 * and looked awful"). The old Stag blinked to a random spot every 10-15 s with no warning, slowed everyone near it all
 * the time and otherwise just walked into you. Now every move is the gate-boss loop: a warning you can read, a way
 * out, and a window to hit back.
 * <ul>
 * <li><b>Antler charge</b> ({@link #CHARGE_EVERY}): it rears for {@link #REAR_TICKS} ticks while a red lane shows
 *     where it will run, then charges down the lane. Step out of it. A charge that hits nobody, or slams into a
 *     tree or wall, gets its antlers stuck: staggered (stopped, takes more damage) for {@link #STUCK_TICKS}.</li>
 * <li><b>Hoof stomp</b>: when you're close it rears with a ring of blue fire on the ground ({@link #STOMP_RADIUS}
 *     blocks), then slams down: damage and a chill. Back out of the ring.</li>
 * <li><b>Mist step</b>: shooting it from far off doesn't work for long. If its target stays more than
 *     {@link #FAR} blocks away it marks a spot next to them with a column of mist and steps out of it a second
 *     later, already rearing for a stomp.</li>
 * <li><b>Phases</b>: at 2/3 and 1/3 health it howls up spirit wolves (more for a bigger party); under 1/3 it rears
 *     faster and charges more often.</li>
 * </ul>
 * Animations: legs now hang from the body bone (they used to stay put while the body reared, so the stag came apart),
 * locomotion and swings run on separate controllers, and the walk cycle speeds up with how fast it actually moves.
 */
public class HollowStag extends Creatures.GeoMonster {
    static final int REAR_TICKS = 24, REAR_TICKS_ENRAGED = 16;
    static final int CHARGE_EVERY = 140, CHARGE_EVERY_ENRAGED = 90;
    static final int CHARGE_TICKS = 28;
    static final double CHARGE_SPEED = 0.85;
    static final int STUCK_TICKS = 70, STUCK_TICKS_PARTY = 55;
    static final int STOMP_WINDUP = 18, STOMP_EVERY = 100;
    static final double STOMP_RADIUS = 4.5;
    static final float CHARGE_DAMAGE = 12f, STOMP_DAMAGE = 8f;
    static final double FAR = 14;
    static final int MIST_TELL = 20;

    /** What it's doing; synced so the client plays the matching animation. */
    enum Move { NONE, REAR, CHARGE, STUCK, STOMP, MIST }

    private static final EntityDataAccessor<Byte> MOVE = SynchedEntityData.defineId(HollowStag.class, EntityDataSerializers.BYTE);
    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.95f, 0.12f, 0.08f), 1.8f);

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation REAR = RawAnimation.begin().thenPlayAndHold("rear");
    private static final RawAnimation CHARGE = RawAnimation.begin().thenLoop("charge");
    private static final RawAnimation STUCK = RawAnimation.begin().thenLoop("stuck");
    private static final RawAnimation STOMP = RawAnimation.begin().thenPlay("stomp");
    private static final RawAnimation SWING = RawAnimation.begin().thenPlay("attack");

    private final RareBossCore core = new RareBossCore(this, "hollow_stag", BossEvent.BossBarColor.BLUE);
    private int moveTicks;
    private int chargeCooldown = 80;
    private int stompCooldown = 60;
    private int farTicks;
    private int phase; // 0, 1 after the first howl (2/3), 2 after the second (1/3)
    @Nullable private Vec3 chargeDir;
    @Nullable private Vec3 mistAt;
    private final Set<UUID> chargeHit = new HashSet<>();
    private boolean nextStompAfterMist;
    // client: smoothed "is it walking", so the walk and idle cycles don't flicker into each other
    private float walkBlend;

    public HollowStag(EntityType<? extends Monster> type, Level level) {
        super(type, level, 100);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 240.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 10.0)
                .add(Attributes.ATTACK_KNOCKBACK, 0.8)
                .add(Attributes.ARMOR, 6.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9)
                .add(Attributes.FOLLOW_RANGE, 40.0)
                .add(Attributes.STEP_HEIGHT, 1.5);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MOVE, (byte) 0);
    }

    Move move() {
        byte b = entityData.get(MOVE);
        return b >= 0 && b < Move.values().length ? Move.values()[b] : Move.NONE;
    }

    private void setMove(Move m, int ticks) {
        entityData.set(MOVE, (byte) m.ordinal());
        moveTicks = ticks;
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        // While it rears, charges or is stuck, this holds movement and looking, so the chase goal can't steer it.
        goalSelector.addGoal(1, new Goal() {
            {
                setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
            }

            @Override
            public boolean canUse() {
                return move() != Move.NONE;
            }

            @Override
            public void start() {
                getNavigation().stop();
            }
        });
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        if (level.isDay() && tickCount > 100) {
            core.leave();
            return;
        }
        if (tickCount % 20 == 0) level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 3.2, getZ(), 4, 0.8, 0.4, 0.8, 0.01);
        phases(level);
        if (move() != Move.NONE) {
            tickMove(level);
            return;
        }
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) {
            farTicks = 0;
            return;
        }
        if (hasEffect(ModEffects.STAGGERED)) return;
        if (chargeCooldown > 0) chargeCooldown--;
        if (stompCooldown > 0) stompCooldown--;
        double d = distanceTo(target);
        farTicks = d > FAR ? farTicks + 1 : 0;
        if (farTicks > 40) {
            farTicks = 0;
            startMist(level, target);
        } else if (stompCooldown == 0 && d < STOMP_RADIUS - 0.5 && onGround()) {
            startStomp(level);
        } else if (chargeCooldown == 0 && d > 5 && d < 22 && onGround() && hasLineOfSight(target)) {
            startRear(level, target);
        }
    }

    // ------------------------------------------------------------------ moves

    private void startRear(ServerLevel level, LivingEntity target) {
        Vec3 flat = new Vec3(target.getX() - getX(), 0, target.getZ() - getZ());
        chargeDir = flat.lengthSqr() < 1.0E-4 ? Vec3.directionFromRotation(0, getYRot()) : flat.normalize();
        face(chargeDir);
        setMove(Move.REAR, enraged() ? REAR_TICKS_ENRAGED : REAR_TICKS);
        getNavigation().stop();
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.SKELETON_HORSE_AMBIENT, SoundSource.HOSTILE, 3f, 0.5f);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.5f, 1.4f);
        tell(level, Component.literal("⚠ The Hollow Stag lowers its antlers. Get out of the red lane!").withStyle(ChatFormatting.RED));
    }

    private void startStomp(ServerLevel level) {
        setMove(Move.STOMP, STOMP_WINDUP);
        getNavigation().stop();
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.SKELETON_HORSE_AMBIENT, SoundSource.HOSTILE, 3f, 0.7f);
    }

    private void startMist(ServerLevel level, LivingEntity target) {
        // A spot between it and its target, 3 blocks short of the target: it steps out right in front of them.
        Vec3 back = position().subtract(target.position()).multiply(1, 0, 1);
        back = back.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : back.normalize();
        Vec3 at = target.position().add(back.scale(3));
        mistAt = new Vec3(at.x, target.getY(), at.z);
        setMove(Move.MIST, MIST_TELL);
        getNavigation().stop();
        level.playSound(null, mistAt.x, mistAt.y, mistAt.z, SoundEvents.SOUL_ESCAPE.value(), SoundSource.HOSTILE, 3f, 0.6f);
        if (target instanceof ServerPlayer p) {
            p.displayClientMessage(Component.literal("Mist gathers beside you: the Stag is coming!").withStyle(ChatFormatting.AQUA), true);
        }
    }

    private void tickMove(ServerLevel level) {
        Move m = move();
        moveTicks--;
        switch (m) {
            case REAR -> {
                if (chargeDir != null) {
                    face(chargeDir);
                    if (moveTicks % 3 == 0) lane(level, position(), chargeDir, CHARGE_TICKS * CHARGE_SPEED);
                }
                if (moveTicks <= 0) {
                    chargeHit.clear();
                    setMove(Move.CHARGE, CHARGE_TICKS);
                    level.playSound(null, getX(), getY(), getZ(), SoundEvents.SKELETON_HORSE_GALLOP, SoundSource.HOSTILE, 3f, 0.6f);
                }
            }
            case CHARGE -> tickCharge(level);
            case STUCK -> {
                if (moveTicks % 10 == 0) level.sendParticles(ParticleTypes.SOUL, getX(), getY() + 2, getZ(), 6, 0.6, 0.5, 0.6, 0.02);
                if (moveTicks <= 0) endMove();
            }
            case STOMP -> {
                if (moveTicks % 2 == 0) ring(level, position(), STOMP_RADIUS);
                if (moveTicks <= 0) {
                    stomp(level);
                    endMove();
                }
            }
            case MIST -> {
                if (mistAt != null && moveTicks % 2 == 0) {
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, mistAt.x, mistAt.y + 0.2, mistAt.z, 6, 0.4, 0.1, 0.4, 0.01);
                    level.sendParticles(ParticleTypes.CLOUD, mistAt.x, mistAt.y + 1.5, mistAt.z, 4, 0.4, 1.0, 0.4, 0.01);
                }
                if (moveTicks <= 0) {
                    Vec3 from = position();
                    boolean moved = mistAt != null && randomTeleport(mistAt.x, mistAt.y, mistAt.z, false);
                    if (moved) {
                        level.sendParticles(ParticleTypes.SOUL, from.x, from.y + 1.5, from.z, 25, 0.6, 1.0, 0.6, 0.02);
                        level.sendParticles(ParticleTypes.SOUL, getX(), getY() + 1.5, getZ(), 25, 0.6, 1.0, 0.6, 0.02);
                        playSound(SoundEvents.ENDERMAN_TELEPORT, 1.5f, 0.5f);
                    }
                    mistAt = null;
                    endMove();
                    // out of the mist and straight into a stomp: the warning ring gives them time to step back
                    if (moved) startStomp(level);
                }
            }
            default -> endMove();
        }
    }

    private void tickCharge(ServerLevel level) {
        Vec3 dir = chargeDir == null ? Vec3.directionFromRotation(0, getYRot()) : chargeDir;
        face(dir);
        setDeltaMovement(dir.x * CHARGE_SPEED, getDeltaMovement().y, dir.z * CHARGE_SPEED);
        if (moveTicks % 2 == 0) level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 0.2, getZ(), 3, 0.5, 0.1, 0.5, 0.01);
        AABB box = getBoundingBox().inflate(0.6, 0.2, 0.6);
        for (Player p : level.getEntitiesOfClass(Player.class, box, pl -> pl.isAlive() && !pl.isSpectator() && !pl.isCreative())) {
            if (!chargeHit.add(p.getUUID())) continue;
            p.hurt(damageSources().mobAttack(this), CHARGE_DAMAGE);
            p.knockback(1.6, -dir.x, -dir.z);
            p.hurtMarked = true;
        }
        boolean wall = horizontalCollision && moveTicks < CHARGE_TICKS - 2;
        if (wall || moveTicks <= 0) {
            setDeltaMovement(Vec3.ZERO);
            if (chargeHit.isEmpty() || wall) {
                int ticks = level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(24)).size() >= 3 ? STUCK_TICKS_PARTY : STUCK_TICKS;
                setMove(Move.STUCK, ticks);
                Stagger.stagger(this, ticks);
                level.playSound(null, getX(), getY(), getZ(), wall ? SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR : SoundEvents.SKELETON_HORSE_DEATH,
                        SoundSource.HOSTILE, 1.5f, 0.7f);
                tell(level, Component.literal(wall ? "The Stag's antlers are stuck fast! Strike now!" : "The Stag overruns and stumbles! Strike now!")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            } else {
                endMove();
            }
            chargeCooldown = enraged() ? CHARGE_EVERY_ENRAGED : CHARGE_EVERY;
        }
    }

    private void stomp(ServerLevel level) {
        stompCooldown = STOMP_EVERY;
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.0f, 1.6f);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 0.2, getZ(), 40, STOMP_RADIUS / 2, 0.1, STOMP_RADIUS / 2, 0.05);
        for (Player p : level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(STOMP_RADIUS + 1), Player::isAlive)) {
            if (p.isCreative() || p.isSpectator() || !inStomp(position(), p.position())) continue;
            p.hurt(damageSources().mobAttack(this), STOMP_DAMAGE);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1), this);
            Vec3 away = p.position().subtract(position()).multiply(1, 0, 1);
            if (away.lengthSqr() > 1.0E-4) p.knockback(0.8, -away.x, -away.z);
            p.hurtMarked = true;
        }
    }

    private void endMove() {
        setMove(Move.NONE, 0);
        chargeDir = null;
    }

    private void phases(ServerLevel level) {
        float frac = getHealth() / getMaxHealth();
        int want = frac < 1f / 3 ? 2 : frac < 2f / 3 ? 1 : 0;
        if (want <= phase) return;
        phase = want;
        callWolves(level);
        if (phase == 2) tell(level, Component.literal("The Hollow Stag's fire burns brighter: it charges faster now.").withStyle(ChatFormatting.AQUA));
    }

    boolean enraged() {
        return phase >= 2;
    }

    /** Spirit wolves: 2, plus one for each extra fighter (up to 4); they fade after 30 seconds. */
    private void callWolves(ServerLevel level) {
        playSound(SoundEvents.WOLF_HOWL, 3.0f, 1.4f);
        int fighters = level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(24), Player::isAlive).size();
        int want = wolvesFor(fighters);
        int near = level.getEntitiesOfClass(SpiritWolf.class, getBoundingBox().inflate(24)).size();
        for (int i = near; i < want; i++) {
            SpiritWolf w = ModBosses.SPIRIT_WOLF.get().create(level);
            if (w == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            w.moveTo(getX() + Math.cos(a) * 4, getY(), getZ() + Math.sin(a) * 4, random.nextFloat() * 360, 0);
            w.setTarget(getTarget());
            w.timed = true;
            level.addFreshEntity(w);
            level.sendParticles(ParticleTypes.SOUL, w.getX(), w.getY() + 0.5, w.getZ(), 12, 0.4, 0.4, 0.4, 0.02);
        }
    }

    static int wolvesFor(int fighters) {
        return Math.min(4, 2 + Math.max(0, fighters - 1));
    }

    static boolean inStomp(Vec3 stag, Vec3 p) {
        return p.subtract(stag).horizontalDistanceSqr() <= STOMP_RADIUS * STOMP_RADIUS && Math.abs(p.y - stag.y) < 2.5;
    }

    /** True if a point is in the charge lane (for the self test): ahead of the stag, within 1.2 blocks of the line. */
    static boolean inLane(Vec3 from, Vec3 dir, double length, Vec3 p) {
        Vec3 rel = p.subtract(from).multiply(1, 0, 1);
        double along = rel.dot(dir);
        if (along < 0 || along > length) return false;
        return rel.subtract(dir.scale(along)).length() <= 1.2;
    }

    private void face(Vec3 dir) {
        float yaw = (float) (Mth.atan2(dir.z, dir.x) * (180 / Math.PI)) - 90f;
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    private static void lane(ServerLevel level, Vec3 from, Vec3 dir, double length) {
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        for (double s = 1; s <= length; s += 1.2) {
            for (double o : new double[] {-1, 0, 1}) {
                Vec3 p = from.add(dir.scale(s)).add(side.scale(o));
                level.sendParticles(RED, p.x, p.y + 0.15, p.z, 1, 0.1, 0, 0.1, 0);
            }
        }
    }

    private static void ring(ServerLevel level, Vec3 at, double r) {
        for (int i = 0; i < 28; i++) {
            double a = i * Math.PI * 2 / 28;
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, at.x + Math.cos(a) * r, at.y + 0.15, at.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private void tell(ServerLevel level, Component text) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(this) < 40 * 40) p.displayClientMessage(text, true);
        }
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (move() != Move.NONE) return false; // its moves deal their own damage
        return super.doHurtTarget(target);
    }

    // ------------------------------------------------------------------ animation

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "move", 5, this::animateMove));
        // swings on their own controller, after "move": it overrides the bones it touches while it plays and lets
        // the walk carry on underneath (one controller restarted the walk after every swing)
        controllers.add(new AnimationController<>(this, "main", 2, state -> PlayState.STOP).triggerableAnim("attack", SWING));
    }

    private PlayState animateMove(AnimationState<HollowStag> state) {
        switch (move()) {
            case REAR -> {
                state.getController().setAnimationSpeed(1.0);
                return state.setAndContinue(REAR);
            }
            case CHARGE -> {
                state.getController().setAnimationSpeed(1.0);
                return state.setAndContinue(CHARGE);
            }
            case STUCK -> {
                state.getController().setAnimationSpeed(1.0);
                return state.setAndContinue(STUCK);
            }
            case STOMP -> {
                state.getController().setAnimationSpeed(1.0);
                return state.setAndContinue(STOMP);
            }
            default -> {
            }
        }
        double speed = getDeltaMovement().horizontalDistance();
        // hysteresis: starts walking above 0.03 blocks a tick, stops below 0.01
        walkBlend = speed > 0.03 ? 1f : speed < 0.01 ? 0f : walkBlend;
        if (walkBlend > 0.5f) {
            // the walk cycle was made for about 0.12 blocks a tick; play it faster or slower to match the hooves
            state.getController().setAnimationSpeed(Mth.clamp(speed / 0.12, 0.6, 2.2));
            return state.setAndContinue(WALK);
        }
        state.getController().setAnimationSpeed(1.0);
        return state.setAndContinue(IDLE);
    }

    // ------------------------------------------------------------------ self test

    /** Boot check: the charge lane, the stomp reach and the wolf count. Returns null when fine. */
    @Nullable
    public static String selfTest() {
        Vec3 o = Vec3.ZERO, east = new Vec3(1, 0, 0);
        if (!inLane(o, east, 20, new Vec3(10, 0, 1)) || inLane(o, east, 20, new Vec3(10, 0, 2)) || inLane(o, east, 20, new Vec3(-2, 0, 0)))
            return "charge lane";
        if (!inStomp(o, new Vec3(4, 0, 0)) || inStomp(o, new Vec3(5, 0, 0))) return "stomp reach";
        if (wolvesFor(1) != 2 || wolvesFor(3) != 4 || wolvesFor(6) != 4) return "wolves " + wolvesFor(1) + "/" + wolvesFor(3);
        return null;
    }

    // ------------------------------------------------------------------ plumbing

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide) core.onHurt(source);
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide) core.onDeath();
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        core.startSeenBy(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        core.stopSeenBy(player);
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        core.save(tag);
        tag.putInt("StagPhase", phase);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
        phase = tag.getInt("StagPhase");
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.SOUL_ESCAPE.value();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.SKELETON_HORSE_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.SKELETON_HORSE_DEATH;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    /** A wolf of blue light, called by the Hollow Stag. Fades after 30 seconds and drops nothing. */
    public static class SpiritWolf extends Creatures.MossWolf {
        /** Only wolves the Stag calls fade after 30 s; one from a spawn egg or /summon stays (it isn't saved anyway). */
        public boolean timed;

        public SpiritWolf(EntityType<? extends Monster> type, Level level) {
            super(type, level);
            this.xpReward = 0;
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Creatures.MossWolf.createAttributes().add(Attributes.MAX_HEALTH, 14.0).add(Attributes.ATTACK_DAMAGE, 4.0);
        }

        @Override
        public void tick() {
            super.tick();
            if (!level().isClientSide && timed && tickCount > 600) {
                ((ServerLevel) level()).sendParticles(ParticleTypes.SOUL, getX(), getY() + 0.5, getZ(), 10, 0.3, 0.3, 0.3, 0.02);
                discard();
            }
        }

        @Override
        protected boolean shouldDropLoot() {
            return false;
        }

        @Override
        public boolean doHurtTarget(Entity target) {
            boolean hit = super.doHurtTarget(target);
            if (hit && target instanceof LivingEntity l) l.setTicksFrozen(Math.min(l.getTicksRequiredToFreeze() + 40, l.getTicksFrozen() + 60));
            return hit;
        }
    }
}
