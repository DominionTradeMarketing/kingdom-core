package com.dominiontrademarketing.kingdomcore.boss;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.economy.Coins;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Rare boss: Grimtooth, the Toll Troll. A huge river troll who stays near the spot he picked. Walk up and he
 * asks a coin toll: right-click him to pay and pass in peace, or refuse (or hit him) and fight.
 * In a fight he slams the ground every few seconds, knocking everyone around him back.
 */
public class Grimtooth extends Monster implements GeoEntity {
    public static final int TOLL = 50;
    private static final int ASK_RANGE = 8;
    private static final int PATIENCE_TICKS = 400;
    private static final int SLAM_COOLDOWN = 140;

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final RareBossCore core = new RareBossCore(this, "grimtooth", BossEvent.BossBarColor.GREEN);
    private final Set<UUID> paid = new HashSet<>();
    private final Set<UUID> enemies = new HashSet<>();
    private final Map<UUID, Long> askedAt = new HashMap<>();
    private int slamCooldown = SLAM_COOLDOWN;

    public Grimtooth(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 100;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 300.0)
                .add(Attributes.MOVEMENT_SPEED, 0.24)
                .add(Attributes.ATTACK_DAMAGE, 14.0)
                .add(Attributes.ATTACK_KNOCKBACK, 1.5)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.ARMOR, 10.0)
                .add(Attributes.FOLLOW_RANGE, 32.0)
                .add(Attributes.STEP_HEIGHT, 1.5);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true));
        this.goalSelector.addGoal(4, new MoveTowardsRestrictionGoal(this, 0.8));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.6));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 12.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                p -> enemies.contains(p.getUUID())));
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        restrictTo(blockPosition(), 16);
        return data;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        core.tick();
        if (tickCount % 20 == 0) askToll();
        if (slamCooldown > 0) slamCooldown--;
        LivingEntity target = getTarget();
        if (slamCooldown == 0 && target != null && target.isAlive() && distanceTo(target) < 5 && onGround()) {
            slamCooldown = SLAM_COOLDOWN;
            slam();
        }
    }

    private void askToll() {
        long now = level().getGameTime();
        for (Player p : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(ASK_RANGE), p -> !p.isSpectator() && !p.isCreative())) {
            UUID id = p.getUUID();
            if (paid.contains(id) || enemies.contains(id)) continue;
            Long asked = askedAt.get(id);
            if (asked == null) {
                askedAt.put(id, now);
                p.sendSystemMessage(Component.literal("Grimtooth: \"This is MY river. Toll is " + TOLL + " coins. Pay up (right-click me), or pay in bones.\"")
                        .withStyle(ChatFormatting.DARK_GREEN));
                playSound(SoundEvents.RAVAGER_AMBIENT, 2.0f, 0.5f);
            } else if (now - asked > PATIENCE_TICKS && distanceTo(p) < ASK_RANGE - 2) {
                makeEnemy(p, "Grimtooth: \"No coin? Then BONES!\"");
            }
        }
    }

    private void makeEnemy(LivingEntity who, @Nullable String line) {
        if (who instanceof Player p && enemies.add(p.getUUID()) && line != null) {
            p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.RED));
            playSound(SoundEvents.RAVAGER_ROAR, 2.0f, 0.6f);
        }
        if (getTarget() == null) setTarget(who);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        UUID id = sp.getUUID();
        if (enemies.contains(id)) {
            sp.sendSystemMessage(Component.literal("Grimtooth: \"Too late for coin now!\"").withStyle(ChatFormatting.RED));
        } else if (paid.contains(id)) {
            sp.sendSystemMessage(Component.literal("Grimtooth: \"You paid. Go on, cross.\"").withStyle(ChatFormatting.DARK_GREEN));
        } else if (Coins.spend(sp, TOLL)) {
            paid.add(id);
            sp.sendSystemMessage(Component.literal("Grimtooth: \"Heh. Pleasure doing business.\" (-" + TOLL + " coins)").withStyle(ChatFormatting.DARK_GREEN));
            playSound(SoundEvents.CHAIN_PLACE, 1.5f, 0.7f);
        } else {
            sp.sendSystemMessage(Component.literal("Grimtooth: \"That's not " + TOLL + " coins. Come back richer, or fight.\"").withStyle(ChatFormatting.DARK_GREEN));
        }
        return InteractionResult.SUCCESS;
    }

    /** Slams the ground: hurts and throws back everything within 5 blocks. */
    private void slam() {
        if (!(level() instanceof ServerLevel level)) return;
        triggerAnim("main", "attack");
        playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.2f, 0.6f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MUD.defaultBlockState()), getX(), getY() + 0.2, getZ(), 80, 2.5, 0.2, 2.5, 0.1);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(5), e -> e != this && e.isAlive())) {
            e.hurt(damageSources().mobAttack(this), 8.0f);
            Vec3 push = e.position().subtract(position()).normalize();
            e.knockback(1.6, -push.x, -push.z);
            e.push(0, 0.5, 0);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide) {
            core.onHurt(source);
            if (source.getEntity() instanceof LivingEntity attacker) {
                paid.remove(attacker.getUUID()); // hit him and the deal is off
                makeEnemy(attacker, "Grimtooth: \"You'll pay for that. In BONES!\"");
            }
        }
        return hurt;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) triggerAnim("main", "attack");
        return hit;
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
    protected SoundEvent getAmbientSound() {
        return SoundEvents.RAVAGER_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.RAVAGER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.RAVAGER_DEATH;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.IRON_GOLEM_STEP, 1.5f, 0.6f);
    }

    @Override
    public float getVoicePitch() {
        return 0.55f;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        core.save(tag);
        tag.put("Paid", uuids(paid));
        tag.put("Enemies", uuids(enemies));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
        for (Tag t : tag.getList("Paid", Tag.TAG_INT_ARRAY)) paid.add(NbtUtils.loadUUID(t));
        for (Tag t : tag.getList("Enemies", Tag.TAG_INT_ARRAY)) enemies.add(NbtUtils.loadUUID(t));
    }

    static ListTag uuids(Set<UUID> set) {
        ListTag list = new ListTag();
        for (UUID u : set) list.add(NbtUtils.createUUID(u));
        return list;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 6, state -> state.setAndContinue(state.isMoving() ? WALK : IDLE))
                .triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
