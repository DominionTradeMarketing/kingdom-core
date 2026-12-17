package com.dominiontrademarketing.kingdomcore.boss;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.HumanoidEnemy;
import com.dominiontrademarketing.kingdomcore.registry.ModBosses;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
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
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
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
 * Rare boss: Ilvrae, the Dusk Matriarch. A dark elf queen holding court deep underground. She blinks behind
 * whoever she fights, calls two shadow copies of herself that do hit (but break fast), and her blade brings the
 * Darkness. Underground, so the daylight doesn't send her away; she leaves after a day like the others.
 */
public class Ilvrae extends HumanoidEnemy {
    private static final int BLINK_COOLDOWN = 160;
    private static final int SHADE_COOLDOWN = 400;

    private final RareBossCore core = new RareBossCore(this, "ilvrae", BossEvent.BossBarColor.PURPLE);
    private final List<Shade> shades = new ArrayList<>();
    private int blinkCooldown = 80;
    private int shadeCooldown = 120;

    public Ilvrae(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 100;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 230.0)
                .add(Attributes.MOVEMENT_SPEED, 0.31)
                .add(Attributes.ATTACK_DAMAGE, 7.0) // + the blade
                .add(Attributes.ARMOR, 8.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.7)
                .add(Attributes.FOLLOW_RANGE, 40.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, false));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.6));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 12.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        hold(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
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
        if (tickCount % 10 == 0) {
            level.sendParticles(ParticleTypes.WITCH, getX(), getY() + 2.1, getZ(), 2, 0.2, 0.1, 0.2, 0.0);
        }
        shades.removeIf(s -> !s.isAlive());
        if (blinkCooldown > 0) blinkCooldown--;
        if (shadeCooldown > 0) shadeCooldown--;
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) return;
        if (blinkCooldown == 0 && distanceTo(target) > 3 && distanceTo(target) < 24) {
            blinkCooldown = BLINK_COOLDOWN;
            blinkBehind(level, target);
        }
        if (shadeCooldown == 0 && distanceTo(target) < 16) {
            shadeCooldown = SHADE_COOLDOWN;
            callShades(level, target);
        }
    }

    /** Steps through the shadows to just behind the target. */
    private void blinkBehind(ServerLevel level, LivingEntity target) {
        Vec3 look = target.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4) look = new Vec3(1, 0, 0);
        look = look.normalize();
        Vec3 from = position();
        if (randomTeleport(target.getX() - look.x * 2, target.getY(), target.getZ() - look.z * 2, false)) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, from.x, from.y + 1, from.z, 20, 0.3, 0.6, 0.3, 0.01);
            level.sendParticles(ParticleTypes.PORTAL, getX(), getY() + 1, getZ(), 30, 0.3, 0.6, 0.3, 0.2);
            playSound(SoundEvents.ENDERMAN_TELEPORT, 1.0f, 0.6f);
            lookAt(target, 360, 360);
        }
    }

    /** Two shadow copies at her sides; they hit, but one blow breaks them and they fade after 15 seconds. */
    private void callShades(ServerLevel level, LivingEntity target) {
        shades.forEach(Entity::discard);
        shades.clear();
        playSound(SoundEvents.ILLUSIONER_PREPARE_MIRROR, 2.0f, 0.7f);
        for (int i = 0; i < 2; i++) {
            Shade s = ModBosses.ILVRAE_SHADE.get().create(level);
            if (s == null) continue;
            double a = getYRot() * Math.PI / 180 + (i == 0 ? Math.PI / 2 : -Math.PI / 2);
            s.moveTo(getX() + Math.cos(a) * 2, getY(), getZ() + Math.sin(a) * 2, getYRot(), 0);
            s.setItemSlot(EquipmentSlot.MAINHAND, getMainHandItem().copy());
            s.setTarget(target);
            s.timed = true;
            level.addFreshEntity(s);
            shades.add(s);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, s.getX(), s.getY() + 1, s.getZ(), 20, 0.3, 0.6, 0.3, 0.01);
        }
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity l) l.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0), this);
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
            shades.forEach(Entity::discard);
            core.onDeath();
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        shades.forEach(Entity::discard);
        shades.clear();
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

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ILLUSIONER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ILLUSIONER_DEATH;
    }

    /** A shadow copy of Ilvrae: same look, no shadow, breaks in one hit, gone after 15 s. Drops nothing. */
    public static class Shade extends HumanoidEnemy {
        private static final int LIFETIME = 300;
        /** Only shades Ilvrae calls fade after LIFETIME; one from a spawn egg or /summon stays (it isn't saved anyway). */
        public boolean timed;

        public Shade(EntityType<? extends Monster> type, Level level) {
            super(type, level);
            this.xpReward = 0;
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH, 1.0)
                    .add(Attributes.MOVEMENT_SPEED, 0.33)
                    .add(Attributes.ATTACK_DAMAGE, 4.0)
                    .add(Attributes.FOLLOW_RANGE, 32.0);
        }

        @Override
        public String skin() {
            return KingdomCore.MODID + ":textures/entity/enemy/ilvrae.png";
        }

        @Override
        protected void registerGoals() {
            this.goalSelector.addGoal(0, new FloatGoal(this));
            this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, false));
            this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        }

        @Override
        public void tick() {
            super.tick();
            if (level() instanceof ServerLevel level) {
                if (tickCount % 5 == 0) level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 1, getZ(), 2, 0.2, 0.5, 0.2, 0.0);
                if (timed && tickCount > LIFETIME) fade();
            }
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (level().isClientSide || isInvulnerableTo(source)) return false;
            fade();
            return true;
        }

        private void fade() {
            if (level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 25, 0.3, 0.7, 0.3, 0.02);
            }
            playSound(SoundEvents.ILLUSIONER_MIRROR_MOVE, 1.0f, 1.4f);
            discard();
        }

        @Override
        protected boolean shouldDropLoot() {
            return false;
        }
    }
}
