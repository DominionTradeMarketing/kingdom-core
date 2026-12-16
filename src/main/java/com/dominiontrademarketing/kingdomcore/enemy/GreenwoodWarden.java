package com.dominiontrademarketing.kingdomcore.enemy;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/**
 * T3 forest enemy: an elf in bark-and-gold armour with a glaive. Leads elf patrols. Every so often in a fight
 * it raises a short-lived wall of flowering leaves between itself and its target and shields nearby elves.
 */
public class GreenwoodWarden extends HumanoidEnemy implements Grove.Elf {
    private static final int WALL_COOLDOWN = 240;
    private final GreenwoodArcher.ElfAnger anger = new GreenwoodArcher.ElfAnger();
    private int wallCooldown = 60;

    public GreenwoodWarden(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 12;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.ATTACK_DAMAGE, 4.0) // + 3 from the golden sword
                .add(Attributes.ARMOR, 6.0)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, false));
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
        if (hurt) GreenwoodArcher.ElfAnger.onHurt(this, source);
        return hurt;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        anger.tick(this);
        if (wallCooldown > 0) wallCooldown--;
        LivingEntity target = getTarget();
        if (wallCooldown == 0 && target != null && target.isAlive() && distanceTo(target) < 12 && level() instanceof ServerLevel level) {
            wallCooldown = WALL_COOLDOWN;
            vineWall(level, target);
        }
    }

    /** A 3 wide, 2 high wall of flowering leaves halfway to the target for 6 seconds, and Resistance for nearby elves. */
    private void vineWall(ServerLevel level, LivingEntity target) {
        playSound(SoundEvents.AZALEA_LEAVES_PLACE, 1.5f, 0.8f);
        for (var m : level.getEntitiesOfClass(Monster.class, getBoundingBox().inflate(10), m -> m instanceof Grove.Elf)) {
            m.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 120, 1));
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, m.getX(), m.getY() + 1, m.getZ(), 8, 0.4, 0.6, 0.4, 0);
        }
        if (!EventHooks.canEntityGrief(level, this)) return;
        Vec3 mid = position().add(target.position()).scale(0.5);
        Vec3 dir = target.position().subtract(position());
        Vec3 side = new Vec3(-dir.z, 0, dir.x).normalize();
        for (int s = -1; s <= 1; s++) {
            BlockPos base = BlockPos.containing(mid.add(side.scale(s)));
            for (int h = 0; h < 2; h++) {
                BlockPos p = base.above(h);
                if (TempBlocks.place(level, p, Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true), 120)) {
                    level.sendParticles(ParticleTypes.COMPOSTER, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0);
                }
            }
        }
    }

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        // Its own vine-wrapped glaive (never dropped).
        hold(EquipmentSlot.MAINHAND, new ItemStack(com.dominiontrademarketing.kingdomcore.registry.ModItems.WARDEN_GLAIVE.get()));
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Wardens saved before the glaive existed still hold the old gold-sword stand-in.
        if (getMainHandItem().is(Items.GOLDEN_SWORD)) populateDefaultEquipmentSlots(getRandom(), null);
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        populateDefaultEquipmentSlots(level.getRandom(), difficulty);
        return data;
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
}
