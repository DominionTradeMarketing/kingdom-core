package com.dominiontrademarketing.kingdomcore.kingdom;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.HumanoidEnemy;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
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
 * A raid foot soldier, dressed for its theme after the person's Gemini troop line-up: bandits, skeletal dread
 * soldiers, vine archers (who shoot), small mine goblins and rogue apprentices.
 * Skin: textures/entity/enemy/raid_&lt;theme&gt;.png.
 */
public class RaidTrooper extends HumanoidEnemy implements RangedAttackMob {
    private static final EntityDataAccessor<String> VARIANT = SynchedEntityData.defineId(RaidTrooper.class, EntityDataSerializers.STRING);

    public RaidTrooper(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 6;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 24.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                .add(Attributes.ARMOR, 2.0)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VARIANT, "stone");
    }

    public String variant() {
        return this.entityData.get(VARIANT);
    }

    boolean archer() {
        return "sylvan".equals(variant());
    }

    /** Sets the theme and hands out its weapons. Goblins are small. */
    public void setVariant(String theme) {
        this.entityData.set(VARIANT, theme == null || theme.isEmpty() ? "stone" : theme);
        ItemStack main = switch (variant()) {
            case "dread" -> new ItemStack(random.nextBoolean() ? Items.STONE_SWORD : Items.IRON_AXE);
            case "sylvan" -> new ItemStack(Items.BOW);
            case "dwarven" -> new ItemStack(Items.IRON_PICKAXE);
            case "arcane" -> new ItemStack(Items.BLAZE_ROD);
            default -> new ItemStack(Items.IRON_SWORD);
        };
        ItemStack off = switch (variant()) {
            case "stone", "dread" -> random.nextBoolean() ? new ItemStack(Items.SHIELD) : ItemStack.EMPTY;
            case "dwarven" -> new ItemStack(Items.LANTERN);
            case "arcane" -> new ItemStack(Items.ENCHANTED_BOOK);
            default -> ItemStack.EMPTY;
        };
        hold(EquipmentSlot.MAINHAND, main);
        hold(EquipmentSlot.OFFHAND, off);
        AttributeInstance scale = getAttribute(Attributes.SCALE);
        if (scale != null) scale.setBaseValue("dwarven".equals(variant()) ? 0.75 : 1.0);
    }

    @Override
    public String skin() {
        return KingdomCore.MODID + ":textures/entity/enemy/raid_" + variant() + ".png";
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new RangedBowAttackGoal<RaidTrooper>(this, 1.0, 30, 16.0f) {
            @Override
            public boolean canUse() {
                return archer() && super.canUse();
            }
        });
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, false) {
            @Override
            public boolean canUse() {
                return !archer() && super.canUse();
            }
        });
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10.0f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this, RaidTrooper.class, RaidCaptain.class));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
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
        arrow.shoot(dx, dy + flat * 0.2, dz, 1.6f, (float) (14 - level().getDifficulty().getId() * 3));
        playSound(SoundEvents.SKELETON_SHOOT, 1.0f, 1.0f / (getRandom().nextFloat() * 0.4f + 0.8f));
        level().addFreshEntity(arrow);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Variant", variant());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(VARIANT, tag.getString("Variant").isEmpty() ? "stone" : tag.getString("Variant"));
    }
}
