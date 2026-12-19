package com.dominiontrademarketing.kingdomcore.boss;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.combat.Stagger;
import com.dominiontrademarketing.kingdomcore.enemy.HumanoidEnemy;
import com.dominiontrademarketing.kingdomcore.registry.ModBosses;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
        if (strikeWindup >= 0) {
            // Behind you: a short wind-up you can turn and dodge.
            getNavigation().stop();
            if (strikeWindup % 2 == 0) Telegraphs.ring(level, position(), STRIKE_RANGE, Telegraphs.RED);
            if (--strikeWindup < 0) shadowStrike(level);
            return;
        }
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive() || hasEffect(ModEffects.STAGGERED)) {
            blinkWindup = -1;
            return;
        }
        if (blinkWindup >= 0) {
            getNavigation().stop();
            level.sendParticles(ParticleTypes.PORTAL, getX(), getY() + 1, getZ(), 8, 0.3, 0.6, 0.3, 0.3);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 0.2, getZ(), 2, 0.4, 0.1, 0.4, 0.01);
            if (--blinkWindup < 0) {
                if (blinkBehind(level, target)) {
                    strikeWindup = STRIKE_WINDUP;
                    playSound(SoundEvents.EVOKER_PREPARE_ATTACK, 2.0f, 1.2f);
                    Telegraphs.tell(level, this, Component.literal("⚠ Ilvrae is behind you: get out of the red ring!")
                            .withStyle(ChatFormatting.RED));
                }
            }
            return;
        }
        if (blinkCooldown == 0 && distanceTo(target) > 3 && distanceTo(target) < 24) {
            blinkCooldown = BLINK_COOLDOWN;
            blinkWindup = BLINK_WINDUP;
            playSound(SoundEvents.ILLUSIONER_PREPARE_BLINDNESS, 2.0f, 0.7f);
            Telegraphs.tell(level, this, Component.literal("⚠ Ilvrae melts into the shadows: watch your back!")
                    .withStyle(ChatFormatting.RED));
        }
        if (shadeCooldown == 0 && distanceTo(target) < 16) {
            shadeCooldown = SHADE_COOLDOWN;
            callShades(level, target);
        }
    }

    // Shadow step (play test 2026-12-19: rare boss attacks "didn't make sense"): she melts into smoke for
    // BLINK_WINDUP ticks, appears behind you and winds up STRIKE_WINDUP ticks with a red ring. A strike that hits
    // nobody leaves her open: staggered OPEN_TICKS. Breaking both shades before they fade also staggers her.
    static final int BLINK_WINDUP = 16, STRIKE_WINDUP = 12, OPEN_TICKS = 45, SHADES_BROKEN_TICKS = 50;
    static final double STRIKE_RANGE = 3.0;
    private int blinkWindup = -1, strikeWindup = -1, shadesBroken;

    /** The strike after the shadow step: everyone in the ring is hit and darkened. */
    private void shadowStrike(ServerLevel level) {
        swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 2.0f, 0.6f);
        boolean hit = false;
        for (Player p : level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(STRIKE_RANGE), Player::isAlive)) {
            if (p.isCreative() || p.isSpectator() || distanceTo(p) > STRIKE_RANGE + 0.5) continue;
            if (p.hurt(damageSources().mobAttack(this), 10.0f)) {
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0), this);
                hit = true;
            }
        }
        if (!hit) {
            Stagger.stagger(this, OPEN_TICKS);
            Telegraphs.tell(level, this, Component.literal("Ilvrae's strike cuts only shadow! Strike now!")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }
    }

    /** A shade of hers was broken by a blow (not faded). Both broken = she reels. */
    void shadeBroken() {
        if (++shadesBroken >= 2 && level() instanceof ServerLevel level) {
            shadesBroken = 0;
            Stagger.stagger(this, SHADES_BROKEN_TICKS);
            Telegraphs.tell(level, this, Component.literal("Her shades shatter and Ilvrae reels! Strike now!")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }
    }

    /** Steps through the shadows to just behind the target. */
    private boolean blinkBehind(ServerLevel level, LivingEntity target) {
        Vec3 look = target.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4) look = new Vec3(1, 0, 0);
        look = look.normalize();
        Vec3 from = position();
        if (randomTeleport(target.getX() - look.x * 2, target.getY(), target.getZ() - look.z * 2, false)) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, from.x, from.y + 1, from.z, 20, 0.3, 0.6, 0.3, 0.01);
            level.sendParticles(ParticleTypes.PORTAL, getX(), getY() + 1, getZ(), 30, 0.3, 0.6, 0.3, 0.2);
            playSound(SoundEvents.ENDERMAN_TELEPORT, 1.0f, 0.6f);
            lookAt(target, 360, 360);
            return true;
        }
        return false;
    }

    /** Two shadow copies at her sides; they hit, but one blow breaks them and they fade after 15 seconds. */
    private void callShades(ServerLevel level, LivingEntity target) {
        shades.forEach(Entity::discard);
        shades.clear();
        shadesBroken = 0;
        Telegraphs.tell(level, this, Component.literal("Ilvrae calls her shades: one blow breaks each, break both!")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        playSound(SoundEvents.ILLUSIONER_PREPARE_MIRROR, 2.0f, 0.7f);
        for (int i = 0; i < 2; i++) {
            Shade s = ModBosses.ILVRAE_SHADE.get().create(level);
            if (s == null) continue;
            double a = getYRot() * Math.PI / 180 + (i == 0 ? Math.PI / 2 : -Math.PI / 2);
            s.moveTo(getX() + Math.cos(a) * 2, getY(), getZ() + Math.sin(a) * 2, getYRot(), 0);
            s.setItemSlot(EquipmentSlot.MAINHAND, getMainHandItem().copy());
            s.setTarget(target);
            s.timed = true;
            s.owner = this;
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
        @Nullable Ilvrae owner;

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
            if (owner != null && owner.isAlive() && source.getEntity() instanceof Player) owner.shadeBroken();
            owner = null;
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
