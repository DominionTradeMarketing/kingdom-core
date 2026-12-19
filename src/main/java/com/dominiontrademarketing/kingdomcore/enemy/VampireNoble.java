package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.enemy.ai.SmartMeleeGoal;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RestrictSunGoal;
import net.minecraft.world.entity.ai.goal.FleeSunGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

/**
 * T4 night enemy: a pale noble in a crimson coat. Its hits drain health to heal itself; when low it bursts into
 * a cloud of bats, vanishes and reappears nearby. Burns in sunlight.
 */
public class VampireNoble extends HumanoidEnemy {
    public static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(0.7f, 0.02f, 0.05f), 1.2f);
    private static final int BAT_FORM_TICKS = 60;
    private static final int BAT_FORM_COOLDOWN = 600;
    private int batFormLeft;
    private long nextBatForm;
    private final List<Bat> bats = new ArrayList<>();

    public VampireNoble(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 20;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 60.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 8.0)
                .add(Attributes.ARMOR, 4.0)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new RestrictSunGoal(this));
        this.goalSelector.addGoal(2, new FleeSunGoal(this, 1.2));
        this.goalSelector.addGoal(3, new SmartMeleeGoal(this, 1.15, false));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public void aiStep() {
        if (isAlive() && isSunBurnTick()) igniteForSeconds(8);
        super.aiStep();
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) {
            heal(4.0f);
            if (level() instanceof ServerLevel level) {
                level.sendParticles(BLOOD, target.getX(), target.getY() + 1, target.getZ(), 10, 0.3, 0.4, 0.3, 0);
            }
        }
        return hit;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (batFormLeft > 0 && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        boolean hurt = super.hurt(source, amount);
        if (hurt && isAlive() && getHealth() < getMaxHealth() * 0.3f && level().getGameTime() >= nextBatForm) {
            batForm();
        }
        return hurt;
    }

    /** Bursts into bats, vanishes for 3 seconds and reappears a few blocks away, a little healed. */
    private void batForm() {
        if (!(level() instanceof ServerLevel level)) return;
        nextBatForm = level.getGameTime() + BAT_FORM_COOLDOWN;
        batFormLeft = BAT_FORM_TICKS;
        level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 30, 0.4, 0.8, 0.4, 0.02);
        playSound(SoundEvents.BAT_TAKEOFF, 1.5f, 0.8f);
        for (int i = 0; i < 5; i++) {
            Bat bat = EntityType.BAT.create(level, null, blockPosition().above(), MobSpawnType.MOB_SUMMONED, false, false);
            if (bat == null) continue;
            bat.setResting(false);
            level.addFreshEntity(bat);
            bats.add(bat);
        }
        setInvisible(true);
        for (int tries = 0; tries < 8; tries++) {
            double x = getX() + (random.nextDouble() - 0.5) * 16;
            double z = getZ() + (random.nextDouble() - 0.5) * 16;
            if (randomTeleport(x, getY(), z, false)) break;
        }
        heal(10.0f);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || batFormLeft <= 0) return;
        if (--batFormLeft == 0) {
            setInvisible(false);
            bats.forEach(Entity::discard);
            bats.clear();
            if (level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 30, 0.4, 0.8, 0.4, 0.02);
            }
            playSound(SoundEvents.BAT_TAKEOFF, 1.5f, 0.6f);
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        bats.forEach(Entity::discard);
        bats.clear();
        super.remove(reason);
    }

    /** Bloodthralls call this when they land a hit nearby. */
    public void feedFrom(LivingEntity thrall) {
        heal(4.0f);
        if (level() instanceof ServerLevel level) {
            level.sendParticles(BLOOD, getX(), getY() + 1.2, getZ(), 8, 0.3, 0.5, 0.3, 0);
        }
    }
}
