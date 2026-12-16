package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * T2 forest enemy: a blond elf in a green hood with a longbow. Neutral until you chop trees in its grove
 * or hit an elf; then patrols of three shoot you while backing away.
 */
public class GreenwoodArcher extends HumanoidEnemy implements RangedAttackMob, Grove.Elf {
    private final ElfAnger anger = new ElfAnger();

    public GreenwoodArcher(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 8;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 24.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 3.0)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // Strafes and backs off when you get close (kiting).
        this.goalSelector.addGoal(2, new RangedBowAttackGoal<>(this, 1.0, 25, 18.0f));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this, GreenwoodArcher.class, GreenwoodWarden.class));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, p -> anger.isAngryAt(p)));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, Duskblade.class, true));
    }

    @Override
    public void angerAt(LivingEntity target) {
        anger.angerAt(this, target);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt) ElfAnger.onHurt(this, source);
        return hurt;
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) anger.tick(this);
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        hold(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
    }

    @Override
    @Nullable
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor level, DifficultyInstance difficulty,
                                                                   net.minecraft.world.entity.MobSpawnType reason, @Nullable net.minecraft.world.entity.SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        populateDefaultEquipmentSlots(level.getRandom(), difficulty);
        return data;
    }

    @Override
    public void performRangedAttack(LivingEntity target, float power) {
        ItemStack weapon = getItemInHand(ProjectileUtil.getWeaponHoldingHand(this, Items.BOW));
        ItemStack ammo = getProjectile(weapon);
        AbstractArrow arrow = ProjectileUtil.getMobArrow(this, ammo, power, weapon);
        double dx = target.getX() - getX();
        double dy = target.getY(1.0 / 3.0) - arrow.getY();
        double dz = target.getZ() - getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        arrow.shoot(dx, dy + flat * 0.2, dz, 1.7f, (float) (12 - level().getDifficulty().getId() * 3));
        playSound(SoundEvents.SKELETON_SHOOT, 1.0f, 1.0f / (getRandom().nextFloat() * 0.4f + 0.8f));
        level().addFreshEntity(arrow);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        anger.save(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        anger.load(tag);
    }

    /** Shared anger memory for elves: who they're angry at and until when. */
    static final class ElfAnger {
        @Nullable private UUID angryAt;
        private long until;

        void angerAt(Monster self, LivingEntity target) {
            if (target instanceof Grove.Elf) return;
            angryAt = target.getUUID();
            until = self.level().getGameTime() + Grove.ANGER_TICKS;
            if (self.getTarget() == null) self.setTarget(target);
        }

        boolean isAngryAt(LivingEntity e) {
            return angryAt != null && angryAt.equals(e.getUUID());
        }

        void tick(Monster self) {
            if (angryAt != null && self.level().getGameTime() > until) {
                if (self.getTarget() != null && self.getTarget().getUUID().equals(angryAt)) self.setTarget(null);
                angryAt = null;
            }
        }

        /** Hitting one elf makes the whole patrol angry. */
        static void onHurt(Monster self, DamageSource source) {
            if (source.getEntity() instanceof LivingEntity attacker && !(attacker instanceof Grove.Elf)
                    && self.level() instanceof ServerLevel level) {
                Grove.alert(level, attacker, self.getBoundingBox().inflate(Grove.RADIUS));
            }
        }

        void save(CompoundTag tag) {
            if (angryAt != null) {
                tag.putUUID("AngryAt", angryAt);
                tag.putLong("AngryUntil", until);
            }
        }

        void load(CompoundTag tag) {
            if (tag.hasUUID("AngryAt")) {
                angryAt = tag.getUUID("AngryAt");
                until = tag.getLong("AngryUntil");
            }
        }
    }
}
