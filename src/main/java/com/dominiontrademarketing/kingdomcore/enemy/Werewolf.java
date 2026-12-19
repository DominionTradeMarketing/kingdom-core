package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.enemy.ai.SmartMeleeGoal;
import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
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
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * T3 night enemy. By day a scruffy traveller who leaves you alone (unless you hit him). At night he turns into a grey,
 * yellow-eyed wolf-beast that leaps at you and makes you bleed; on a full moon he hits even harder.
 * Drawn with the player model by day and a GeckoLib model at night.
 */
public class Werewolf extends HumanoidEnemy implements GeoEntity {
    private static final EntityDataAccessor<Boolean> BEAST = SynchedEntityData.defineId(Werewolf.class, EntityDataSerializers.BOOLEAN);
    private static final ResourceLocation BEAST_DAMAGE = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "werewolf_beast_damage");
    private static final ResourceLocation BEAST_SPEED = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "werewolf_beast_speed");
    private static final ResourceLocation FULL_MOON = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "werewolf_full_moon");
    private static final EntityDimensions BEAST_SIZE = EntityDimensions.scalable(0.8f, 2.3f).withEyeHeight(2.0f);

    static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public Werewolf(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 12;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ATTACK_DAMAGE, 2.0)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BEAST, false);
    }

    public boolean isBeast() {
        return this.entityData.get(BEAST);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new LeapAtTargetGoal(this, 0.45f) {
            @Override
            public boolean canUse() {
                return isBeast() && super.canUse();
            }
        });
        this.goalSelector.addGoal(3, new SmartMeleeGoal(this, 1.2, false));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, p -> isBeast()));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || tickCount % 20 != 0) return;
        boolean night = level().isNight();
        if (night != isBeast()) transform(night);
        if (isBeast()) updateMoon();
    }

    private void transform(boolean beast) {
        this.entityData.set(BEAST, beast);
        AttributeInstance damage = getAttribute(Attributes.ATTACK_DAMAGE);
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (beast) {
            damage.addOrUpdateTransientModifier(new AttributeModifier(BEAST_DAMAGE, 5.0, AttributeModifier.Operation.ADD_VALUE));
            speed.addOrUpdateTransientModifier(new AttributeModifier(BEAST_SPEED, 0.08, AttributeModifier.Operation.ADD_VALUE));
            playSound(SoundEvents.WOLF_HOWL, 2.0f, 0.7f);
        } else {
            damage.removeModifier(BEAST_DAMAGE);
            damage.removeModifier(FULL_MOON);
            speed.removeModifier(BEAST_SPEED);
            // Back to a traveller: only keep fighting whoever hurt him.
            if (getTarget() != null && getTarget() != getLastHurtByMob()) setTarget(null);
        }
        if (level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY() + 1, getZ(), 12, 0.4, 0.8, 0.4, 0.01);
        }
        refreshDimensions();
    }

    private void updateMoon() {
        AttributeInstance damage = getAttribute(Attributes.ATTACK_DAMAGE);
        if (level().getMoonPhase() == 0) {
            damage.addOrUpdateTransientModifier(new AttributeModifier(FULL_MOON, 3.0, AttributeModifier.Operation.ADD_VALUE));
        } else {
            damage.removeModifier(FULL_MOON);
        }
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BEAST.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDefaultDimensions(Pose pose) {
        return isBeast() ? BEAST_SIZE : super.getDefaultDimensions(pose);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && isBeast()) {
            if (!com.dominiontrademarketing.kingdomcore.enemy.ai.EnemyBrain.windUpAnimated(this)) triggerAnim("main", "attack");
            if (target instanceof LivingEntity living) {
                living.addEffect(new MobEffectInstance(ModEffects.BLEEDING, 100), this);
            }
        }
        return hit;
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        hold(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK)); // walking staff
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        populateDefaultEquipmentSlots(level.getRandom(), difficulty);
        return data;
    }

    @Override
    @Nullable
    protected SoundEvent getAmbientSound() {
        return isBeast() ? SoundEvents.WOLF_GROWL : null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return isBeast() ? SoundEvents.WOLF_HURT : SoundEvents.PLAYER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return isBeast() ? SoundEvents.WOLF_DEATH : SoundEvents.PLAYER_DEATH;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4,
                state -> state.setAndContinue(state.isMoving() ? WALK : IDLE))
                .triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
