package com.dominiontrademarketing.kingdomcore.boss;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.enemy.HumanoidEnemy;
import com.dominiontrademarketing.kingdomcore.enemy.VampireNoble;
import com.dominiontrademarketing.kingdomcore.registry.ModBosses;
import com.dominiontrademarketing.kingdomcore.registry.ModItems;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;

/**
 * Rare boss: the Crimson Countess. Only out on a "blood moon" night, gone at dawn. Every so often she makes
 * three mirror copies of herself around you and swaps places with one; only the real one casts a shadow.
 * Her rapier heals her on every hit.
 */
public class CrimsonCountess extends HumanoidEnemy {
    private static final int MIRROR_COOLDOWN = 300;

    private final RareBossCore core = new RareBossCore(this, "crimson_countess", BossEvent.BossBarColor.RED);
    private final List<CountessMirror> mirrors = new ArrayList<>();
    private int mirrorCooldown = 100;

    public CrimsonCountess(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 100;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 220.0)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.ATTACK_DAMAGE, 6.0) // + the rapier
                .add(Attributes.ARMOR, 6.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.6)
                .add(Attributes.FOLLOW_RANGE, 40.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, false));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 12.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        hold(EquipmentSlot.MAINHAND, new ItemStack(ModItems.drop("crimson_kiss")));
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        populateDefaultEquipmentSlots(level.getRandom(), difficulty);
        return data;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        if (level.isDay() && tickCount > 100) {
            core.leave(); // gone with the sunrise
            return;
        }
        mirrors.removeIf(m -> !m.isAlive());
        if (mirrorCooldown > 0) mirrorCooldown--;
        LivingEntity target = getTarget();
        // The mirror dance also pulls her in on anyone keeping their distance (play test 2026-12-18: no kiting).
        if (mirrorCooldown == 0 && target != null && target.isAlive() && distanceTo(target) < 28) {
            mirrorCooldown = MIRROR_COOLDOWN;
            mirrorDance(level, target);
        }
        if (lanceCooldown > 0) lanceCooldown--;
        if (lanceCooldown == 0 && target != null && target.isAlive() && distanceTo(target) > 6 && distanceTo(target) < 24 && hasLineOfSight(target)) {
            lanceCooldown = 80;
            bloodLance(level, target);
        }
    }

    private int lanceCooldown = 60;

    /** A line of blood from her to the target: hurts them and heals her. */
    private void bloodLance(ServerLevel level, LivingEntity target) {
        Vec3 from = getEyePosition(), to = target.getEyePosition();
        Vec3 step = to.subtract(from).scale(1.0 / 20);
        var dust = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.7f, 0.05f, 0.1f), 1.4f);
        for (int i = 0; i <= 20; i++) {
            Vec3 p = from.add(step.scale(i));
            level.sendParticles(dust, p.x, p.y, p.z, 2, 0.05, 0.05, 0.05, 0);
        }
        playSound(SoundEvents.EVOKER_CAST_SPELL, 1.5f, 0.6f);
        if (target.hurt(damageSources().indirectMagic(this, this), 5.0f)) heal(4.0f);
    }

    /** Three copies in a ring around the target; she swaps places with one of them. */
    private void mirrorDance(ServerLevel level, LivingEntity target) {
        mirrors.forEach(Entity::discard);
        mirrors.clear();
        playSound(SoundEvents.ILLUSIONER_MIRROR_MOVE, 2.0f, 0.8f);
        double start = random.nextDouble() * Math.PI * 2;
        List<Vec3> spots = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double a = start + i * Math.PI / 2;
            spots.add(new Vec3(target.getX() + Math.cos(a) * 5, target.getY(), target.getZ() + Math.sin(a) * 5));
        }
        int mine = random.nextInt(4);
        for (int i = 0; i < 4; i++) {
            Vec3 s = spots.get(i);
            if (i == mine) {
                level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 20, 0.3, 0.6, 0.3, 0.01);
                randomTeleport(s.x, s.y, s.z, false);
                continue;
            }
            CountessMirror m = ModBosses.COUNTESS_MIRROR.get().create(level);
            if (m == null) continue;
            m.moveTo(s.x, s.y, s.z, getYRot(), 0);
            m.setTarget(target);
            m.setItemSlot(EquipmentSlot.MAINHAND, getMainHandItem().copy());
            level.addFreshEntity(m);
            mirrors.add(m);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, s.x, s.y + 1, s.z, 20, 0.3, 0.6, 0.3, 0.01);
        }
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) {
            heal(6.0f);
            if (level() instanceof ServerLevel level) {
                level.sendParticles(VampireNoble.BLOOD, target.getX(), target.getY() + 1, target.getZ(), 12, 0.3, 0.4, 0.3, 0);
            }
        }
        return hit;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide) core.onHurt(source);
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide) {
            mirrors.forEach(Entity::discard);
            core.onDeath();
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        mirrors.forEach(Entity::discard);
        mirrors.clear();
        super.remove(reason);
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
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
    }
}
