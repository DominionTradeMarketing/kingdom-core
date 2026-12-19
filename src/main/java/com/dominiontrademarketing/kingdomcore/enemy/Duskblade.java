package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.enemy.ai.SmartMeleeGoal;
import javax.annotation.Nullable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;

/**
 * T4 cave enemy: a grey-skinned dark elf with two poison daggers, trailing shadow. Blinks behind you,
 * and its hits blind and poison. Rival faction to the Greenwood elves.
 */
public class Duskblade extends HumanoidEnemy {
    private static final int BLINK_COOLDOWN = 140;
    private int blinkCooldown = 60;

    public Duskblade(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 15;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 50.0)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.ATTACK_DAMAGE, 4.0) // + 5 from the dagger
                .add(Attributes.ARMOR, 4.0)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new SmartMeleeGoal(this, 1.2, false));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, GreenwoodArcher.class, true));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, GreenwoodWarden.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (random.nextInt(3) == 0) {
                level().addParticle(ParticleTypes.SMOKE, getRandomX(0.5), getRandomY(), getRandomZ(0.5), 0, 0.01, 0);
            }
            return;
        }
        if (blinkCooldown > 0) blinkCooldown--;
        LivingEntity target = getTarget();
        if (blinkCooldown == 0 && target != null && target.isAlive() && distanceTo(target) < 16 && hasLineOfSight(target)) {
            blinkCooldown = BLINK_COOLDOWN;
            blinkBehind(target);
        }
    }

    /** Teleports to just behind the target, in a puff of shadow. */
    private void blinkBehind(LivingEntity target) {
        if (!(level() instanceof ServerLevel level)) return;
        Vec3 look = target.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1e-4) look = new Vec3(0, 0, 1);
        Vec3 behind = target.position().subtract(look.normalize().scale(2.0));
        double fromX = getX(), fromY = getY(), fromZ = getZ();
        if (randomTeleport(behind.x, target.getY(), behind.z, false)) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, fromX, fromY + 1, fromZ, 20, 0.3, 0.6, 0.3, 0.01);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 20, 0.3, 0.6, 0.3, 0.01);
            playSound(SoundEvents.ENDERMAN_TELEPORT, 0.8f, 1.6f);
            getLookControl().setLookAt(target);
        }
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity living) {
            living.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 50), this);
            living.addEffect(new MobEffectInstance(MobEffects.POISON, 60), this);
        }
        return hit;
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        // Its own poison daggers, one in each hand (never dropped).
        hold(EquipmentSlot.MAINHAND, new ItemStack(com.dominiontrademarketing.kingdomcore.registry.ModItems.DUSKBLADE_DAGGER.get()));
        hold(EquipmentSlot.OFFHAND, new ItemStack(com.dominiontrademarketing.kingdomcore.registry.ModItems.DUSKBLADE_DAGGER.get()));
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Duskblades saved before the daggers existed (and ones summoned with extra NBT, which skips the spawn setup) still hold the old iron-sword stand-ins.
        if (getMainHandItem().isEmpty() || getMainHandItem().is(Items.IRON_SWORD) || getOffhandItem().is(Items.IRON_SWORD)) populateDefaultEquipmentSlots(getRandom(), null);
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        populateDefaultEquipmentSlots(level.getRandom(), difficulty);
        return data;
    }
}
