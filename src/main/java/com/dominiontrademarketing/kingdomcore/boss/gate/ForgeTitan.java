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
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.nbt.CompoundTag;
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
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
 * Act 2 boss 10: Kharzul the Forge Titan of the Molten Foundry (ready Lv 50). An iron war-engine with a furnace for
 * a heart, a forge hammer in one hand and a chain claw in the other. Draft moves (endgame Draft doc):
 * <ul>
 * <li><b>Armor plates</b>: two shoulder plates and a back plate. While any stands he takes only {@link #PLATED} of the
 * damage, and the plate soaks the hit instead. The back plate only breaks from behind. All three gone = core exposed
 * (full damage, and he gets angrier and faster).</li>
 * <li><b>Hammer slam</b>: he winds up (a ring of flame marks the blast) then slams. Close in: big hit and a throw.
 * Further out a shockwave rolls across the floor: jump it. Every second slam the hammer sticks: punish window.</li>
 * <li><b>Molten pour</b>: red lanes mark where molten iron will run toward each fighter; step out of them. After
 * every second pour he overheats and vents steam: a long punish window.</li>
 * <li><b>Chain claw</b> (no kiting): someone far away gets the chain drawn to them, then is dragged in.</li>
 * <li>Below 30%: slams come faster and the blast ring is wider.</li>
 * </ul>
 */
public class ForgeTitan extends GateBoss {
    public static final float PLATED = 0.4f;
    /** Each plate soaks this share of his max health before it breaks. */
    public static final float PLATE_SHARE = 0.10f;
    public static final int PLATE_RIGHT = 0, PLATE_LEFT = 1, PLATE_BACK = 2, PLATES = 3;
    public static final List<String> PLATE_BONES = List.of("plate_right_arm", "plate_left_arm", "plate_back");

    public static final int SLAM_WINDUP = 28, SLAM_EVERY = 150, SLAM_EVERY_ENRAGED = 100, STUCK_TICKS = 50;
    public static final double SLAM_RADIUS = 6.5, SLAM_RADIUS_ENRAGED = 8.0, SHOCK_MAX = 16, SHOCK_SPEED = 0.6;
    public static final int POUR_WINDUP = 32, POUR_BURN = 80, POUR_EVERY = 220, OVERHEAT_TICKS = 80;
    public static final double LANE_LENGTH = 16, LANE_HALF_WIDTH = 1.1;
    public static final int CLAW_WINDUP = 22, CLAW_EVERY = 150;
    public static final double CLAW_FROM = 9, CLAW_SAFE = 6;

    private static final EntityDataAccessor<Byte> BROKEN = SynchedEntityData.defineId(ForgeTitan.class, EntityDataSerializers.BYTE);
    private static final DustParticleOptions MOLTEN_MARK = new DustParticleOptions(new Vector3f(1.0f, 0.25f, 0.05f), 1.4f);
    private static final net.minecraft.resources.ResourceLocation UNLEASHED =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("kingdom_core", "forge_titan_unleashed");

    /** dungeon/PowerScaling's persistent key for the share of each hit a powered boss takes. */
    private static final String POWER_TAKEN = "kingdom_core:power_taken";

    private final float[] plateDamage = new float[PLATES];
    private int slamCooldown = 90;
    private int slamTimer = -1;
    private int slams;
    private double shock = -1;
    private final Set<UUID> shockHit = new HashSet<>();
    private int pourCooldown = 160;
    private int pourTimer = -1;
    private int pours;
    private final List<Vec3[]> lanes = new ArrayList<>();
    private final Map<UUID, Long> burnHit = new HashMap<>();
    private int clawCooldown = 70;
    private int clawTimer = -1;
    @Nullable private UUID clawTarget;
    private long backHintTick;

    public ForgeTitan(EntityType<? extends Monster> type, Level level) {
        super(type, level, BossEvent.BossBarColor.RED);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return gateAttributes(14, 0.22);
    }

    @Override
    protected float designHealth() {
        return 2700;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BROKEN, (byte) 0);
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
        return List.of("attack", "slam", "pour", "grab");
    }

    // ------------------------------------------------------------------ plates

    /** Whether this plate is gone (synced: the client hides its bone). */
    public boolean plateBroken(int plate) {
        return (entityData.get(BROKEN) & (1 << plate)) != 0;
    }

    public boolean coreExposed() {
        return entityData.get(BROKEN) == (byte) 0b111;
    }

    /** Whether a hit from this direction lands on his back (the back plate only breaks from behind). */
    public static boolean fromBehind(Vec3 facing, Vec3 toSource) {
        Vec3 f = new Vec3(facing.x, 0, facing.z), s = new Vec3(toSource.x, 0, toSource.z);
        if (f.lengthSqr() < 1.0E-6 || s.lengthSqr() < 1.0E-6) return false;
        return f.normalize().dot(s.normalize()) < -0.3;
    }

    /** Which plate a hit goes to: the back plate from behind, else a shoulder plate; -1 = none can take it. */
    int plateFor(boolean behind) {
        if (behind && !plateBroken(PLATE_BACK)) return PLATE_BACK;
        if (!plateBroken(PLATE_RIGHT)) return PLATE_RIGHT;
        if (!plateBroken(PLATE_LEFT)) return PLATE_LEFT;
        return -1;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || coreExposed() || isInvulnerableTo(source) || amount <= 0) return super.hurt(source, amount);
        Vec3 from = source.getSourcePosition();
        boolean behind = from != null && fromBehind(getViewVector(1f), from.subtract(position()));
        int plate = plateFor(behind);
        if (plate < 0) {
            // Only the back plate is left and this hit came from the front.
            if (level() instanceof ServerLevel level && source.getEntity() instanceof ServerPlayer p && level.getGameTime() - backHintTick > 100) {
                backHintTick = level.getGameTime();
                p.displayClientMessage(Component.literal("His back plate still holds. Hit him from behind!").withStyle(ChatFormatting.GOLD), true);
            }
            return super.hurt(source, amount * PLATED);
        }
        boolean hit = super.hurt(source, amount * PLATED);
        if (hit) damagePlate(plate, isStunned() ? amount * STUN_DAMAGE : amount);
        return hit;
    }

    /**
     * How much damage a plate soaks: a share of his real health (with party scaling). When the dungeon's boss power has him take only a share of
     * each hit (instead of raising his health), the plates grow to match.
     */
    float plateHealth() {
        double taken = getPersistentData().contains(POWER_TAKEN) ? getPersistentData().getDouble(POWER_TAKEN) : 1;
        return (float) (getMaxHealth() / hitShare() * PLATE_SHARE / Math.max(0.01, taken));
    }

    private void damagePlate(int plate, float amount) {
        plateDamage[plate] += amount;
        if (plateDamage[plate] < plateHealth()) return;
        entityData.set(BROKEN, (byte) (entityData.get(BROKEN) | (1 << plate)));
        if (!(level() instanceof ServerLevel level)) return;
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.ANVIL_DESTROY, SoundSource.HOSTILE, 2.5f, 0.6f);
        level.sendParticles(ParticleTypes.LAVA, getX(), getY() + 3, getZ(), 20, 1, 0.6, 1, 0.1);
        if (coreExposed()) {
            say(level, "Kharzul's armor falls away. His core is exposed!", ChatFormatting.GOLD);
            var speed = getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null && !speed.hasModifier(UNLEASHED)) {
                speed.addPermanentModifier(new AttributeModifier(UNLEASHED, 0.2, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            }
        } else {
            say(level, plate == PLATE_BACK ? "His back plate cracks off!" : "A shoulder plate shatters!", ChatFormatting.YELLOW);
        }
    }

    // ------------------------------------------------------------------ the fight

    private boolean busy() {
        return slamTimer >= 0 || pourTimer >= 0 || clawTimer >= 0;
    }

    public boolean enraged() {
        return getHealth() < getMaxHealth() * 0.3f;
    }

    @Override
    protected void fightTick(ServerLevel level, @Nullable LivingEntity target) {
        if (busy()) getNavigation().stop();
        tickShock(level);
        tickLanes(level);
        if (coreExposed() && tickCount % 6 == 0) level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 2.4, getZ(), 3, 0.3, 0.3, 0.3, 0.01);
        if (slamCooldown > 0) slamCooldown--;
        if (pourCooldown > 0) pourCooldown--;
        if (clawCooldown > 0) clawCooldown--;

        if (slamTimer >= 0) {
            slamTick(level);
            return;
        }
        if (pourTimer >= 0) {
            pourTick(level);
            return;
        }
        if (clawTimer >= 0) {
            clawTick(level);
            return;
        }
        if (target == null) return;
        if (slamCooldown == 0 && distanceToSqr(target) < 14 * 14) {
            slamTimer = 0;
            play("slam");
            playSound(SoundEvents.IRON_GOLEM_ATTACK, 3f, 0.5f);
            return;
        }
        if (pourCooldown == 0 && lanes.isEmpty()) {
            pourTimer = 0;
            play("pour");
            planLanes(level);
            playSound(SoundEvents.BLAZE_AMBIENT, 2f, 0.5f);
            say(level, "Kharzul tips his crucible! Get out of the red lanes!", ChatFormatting.RED);
            return;
        }
        if (clawCooldown == 0) {
            ServerPlayer far = farthestInSight(level, CLAW_FROM);
            if (far != null) {
                clawTarget = far.getUUID();
                clawTimer = 0;
                play("grab");
                playSound(SoundEvents.CHAIN_PLACE, 2f, 0.4f);
                far.displayClientMessage(Component.literal("Kharzul's chain claw is coming for you! Get close!").withStyle(ChatFormatting.RED), true);
            } else {
                clawCooldown = 20;
            }
        }
    }

    // ------------------------------------------------------------------ hammer slam

    private double slamRadius() {
        return enraged() ? SLAM_RADIUS_ENRAGED : SLAM_RADIUS;
    }

    private void slamTick(ServerLevel level) {
        slamTimer++;
        if (slamTimer < SLAM_WINDUP) {
            if (slamTimer % 3 == 0) ring(level, ParticleTypes.FLAME, position(), slamRadius(), getY() + 0.15);
            if (slamTimer % 6 == 0) level.sendParticles(ParticleTypes.LAVA, getX(), getY() + 4.5, getZ(), 2, 0.3, 0.2, 0.3, 0);
            return;
        }
        slamTimer = -1;
        slams++;
        slamCooldown = enraged() ? SLAM_EVERY_ENRAGED : SLAM_EVERY;
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 3f, 0.6f);
        level.sendParticles(ParticleTypes.EXPLOSION, getX(), getY() + 0.3, getZ(), 6, 2, 0.2, 2, 0);
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - getY()) > 3) continue;
            if (slamHits(Math.sqrt(DrownedBishop.Mth2.flatDistSq(p.position(), position())), slamRadius())) {
                if (strike(p, 1.1f)) throwFrom(p, position(), 1.3);
            }
        }
        shock = slamRadius();
        shockHit.clear();
        if (slams % 2 == 0) {
            stun(STUCK_TICKS);
            say(level, "The hammer sticks in the floor! Strike now!", ChatFormatting.GOLD);
        }
    }

    /** Whether someone this far away (flat) is caught in the slam blast. */
    public static boolean slamHits(double distance, double radius) {
        return distance <= radius;
    }

    private void tickShock(ServerLevel level) {
        if (shock < 0) return;
        ring(level, ParticleTypes.LARGE_SMOKE, position(), shock, getY() + 0.2);
        if (tickCount % 2 == 0) ring(level, ParticleTypes.FLAME, position(), shock, getY() + 0.3);
        for (ServerPlayer p : fighters(level)) {
            if (shockHit.contains(p.getUUID()) || Math.abs(p.getY() - getY()) > 2.5 || !p.onGround()) continue;
            double d = Math.sqrt(DrownedBishop.Mth2.flatDistSq(p.position(), position()));
            if (DrownedBishop.onWaveFront(d, shock)) {
                shockHit.add(p.getUUID());
                if (strike(p, 0.6f)) throwFrom(p, position(), 0.8);
            }
        }
        shock += SHOCK_SPEED;
        if (shock > SHOCK_MAX) shock = -1;
    }

    // ------------------------------------------------------------------ molten pour

    /** One lane toward each fighter (up to 3; a spread of 3 when he faces just one). */
    private void planLanes(ServerLevel level) {
        lanes.clear();
        burnHit.clear();
        Vec3 o = position();
        List<ServerPlayer> fs = fighters(level);
        List<Vec3> dirs = new ArrayList<>();
        for (ServerPlayer p : fs) {
            Vec3 d = p.position().subtract(o).multiply(1, 0, 1);
            if (d.lengthSqr() > 1.0E-3) dirs.add(d.normalize());
            if (dirs.size() == 3) break;
        }
        if (dirs.size() == 1) {
            Vec3 d = dirs.get(0);
            dirs.add(d.yRot(0.6f));
            dirs.add(d.yRot(-0.6f));
        }
        for (Vec3 d : dirs) lanes.add(new Vec3[] {o, o.add(d.scale(LANE_LENGTH))});
    }

    /** Whether a point stands in a lane (flat): within the half width of the segment from a to b. */
    public static boolean inLane(Vec3 point, Vec3 a, Vec3 b, double halfWidth) {
        double abx = b.x - a.x, abz = b.z - a.z;
        double len2 = abx * abx + abz * abz;
        if (len2 < 1.0E-6) return false;
        double t = ((point.x - a.x) * abx + (point.z - a.z) * abz) / len2;
        if (t < 0 || t > 1) return false;
        double cx = a.x + abx * t - point.x, cz = a.z + abz * t - point.z;
        return cx * cx + cz * cz <= halfWidth * halfWidth;
    }

    private void pourTick(ServerLevel level) {
        pourTimer++;
        if (pourTimer < POUR_WINDUP) {
            if (pourTimer % 4 == 0) {
                for (Vec3[] l : lanes) line(level, MOLTEN_MARK, l[0].add(0, 0.15, 0), l[1].add(0, 0.15, 0), 0.7);
            }
            return;
        }
        if (pourTimer == POUR_WINDUP) {
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.LAVA_POP, SoundSource.HOSTILE, 3f, 0.5f);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.BUCKET_EMPTY_LAVA, SoundSource.HOSTILE, 3f, 0.6f);
        }
        if (pourTimer < POUR_WINDUP + POUR_BURN) return; // tickLanes burns while the lanes are hot
        pourTimer = -1;
        lanes.clear();
        pours++;
        pourCooldown = POUR_EVERY;
        if (pours % 2 == 0) {
            stun(OVERHEAT_TICKS);
            playSound(SoundEvents.FIRE_EXTINGUISH, 3f, 0.5f);
            say(level, "Kharzul overheats and vents steam! Strike now!", ChatFormatting.GOLD);
        }
    }

    private boolean lanesHot() {
        return pourTimer >= POUR_WINDUP;
    }

    private void tickLanes(ServerLevel level) {
        if (lanes.isEmpty()) return;
        if (isStunned() && pourTimer < 0) {
            lanes.clear();
            return;
        }
        if (!lanesHot()) return;
        if (tickCount % 3 == 0) {
            for (Vec3[] l : lanes) {
                line(level, ParticleTypes.FLAME, l[0].add(0, 0.1, 0), l[1].add(0, 0.1, 0), 1.2);
                Vec3 m = l[0].add(l[1].subtract(l[0]).scale(random.nextDouble()));
                level.sendParticles(ParticleTypes.LAVA, m.x, m.y + 0.1, m.z, 1, 0.2, 0, 0.2, 0);
            }
        }
        long now = level.getGameTime();
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - getY()) > 2) continue;
            boolean in = false;
            for (Vec3[] l : lanes) in |= inLane(p.position(), l[0], l[1], LANE_HALF_WIDTH);
            if (!in) continue;
            Long last = burnHit.get(p.getUUID());
            if (last != null && now - last < 10) continue;
            burnHit.put(p.getUUID(), now);
            p.invulnerableTime = 0;
            strike(p, 0.3f);
            p.igniteForSeconds(3);
        }
    }

    // ------------------------------------------------------------------ chain claw

    private void clawTick(ServerLevel level) {
        clawTimer++;
        ServerPlayer p = clawTarget == null ? null : level.getServer().getPlayerList().getPlayer(clawTarget);
        if (p == null || !p.isAlive() || p.level() != level) {
            clawTimer = -1;
            clawCooldown = 40;
            return;
        }
        getLookControl().setLookAt(p, 30f, 30f);
        if (clawTimer < CLAW_WINDUP) {
            if (clawTimer % 4 == 0) line(level, ParticleTypes.SMOKE, position().add(0, 2, 0), p.position().add(0, 1, 0), 0.8);
            return;
        }
        clawTimer = -1;
        clawCooldown = CLAW_EVERY;
        if (p.distanceTo(this) <= CLAW_SAFE) {
            p.displayClientMessage(Component.literal("The claw snaps shut on air.").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        haulIn(p);
        strike(p, 0.5f);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.CHAIN_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
    }

    // ------------------------------------------------------------------ boot check hooks

    /** Boot check: hits a plate directly (as a hit from that side would). */
    void testPlateHit(int plate, float amount) {
        damagePlate(plate, amount);
    }

    float testPlateDamage(int plate) {
        return plateDamage[plate];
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
    public boolean fireImmune() {
        return true;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putByte("BrokenPlates", entityData.get(BROKEN));
        for (int i = 0; i < PLATES; i++) tag.putFloat("PlateDamage" + i, plateDamage[i]);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(BROKEN, tag.getByte("BrokenPlates"));
        for (int i = 0; i < PLATES; i++) plateDamage[i] = tag.getFloat("PlateDamage" + i);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.BLASTFURNACE_FIRE_CRACKLE;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.IRON_GOLEM_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 0.5f;
    }
}
