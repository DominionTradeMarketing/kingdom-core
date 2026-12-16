package com.dominiontrademarketing.kingdomcore.companion;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * A companion that follows its owner and uses its ability. Never saved to disk:
 * the owner's saved data says whether it should be out, and it is re-created near them when needed.
 */
public class CompanionEntity extends PathfinderMob implements com.dominiontrademarketing.kingdomcore.util.Skinned {
    private static final EntityDataAccessor<String> COMPANION_ID = SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.STRING);

    @Nullable
    private UUID ownerId;
    private int abilityCooldown;

    public CompanionEntity(EntityType<? extends CompanionEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COMPANION_ID, "");
        builder.define(SKIN, "minecraft:textures/entity/player/wide/steve.png");
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new FollowOwnerGoal(this));
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    void setup(CompanionDefinition def, ServerPlayer owner) {
        this.ownerId = owner.getUUID();
        this.entityData.set(COMPANION_ID, def.id());
        this.entityData.set(SKIN, def.skin());
        this.setCustomName(net.minecraft.network.chat.Component.literal(owner.getGameProfile().getName() + "'s " + def.name()));
        this.setCustomNameVisible(true);
        // clan training: more health and a stronger ability per level, a wider one once empowered
        int trained = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(owner.server).player(owner.getUUID()).companionLevel(def.id());
        var training = Definitions.clanNpcs().training();
        this.power = (float) training.power(trained);
        this.reach = trained >= training.empoweredLevel() ? 1.5 : 1.0;
        if (trained > 1) this.setCustomName(net.minecraft.network.chat.Component.literal(owner.getGameProfile().getName() + "'s " + def.name() + " (Lv " + trained + ")"));
        float health = (float) (def.maxHealth() * training.health(trained));
        this.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        this.setHealth(health);
        this.abilityCooldown = def.intervalSeconds() * 20;
    }

    /** Ability strength and reach from clan training (1 = untrained). */
    private float power = 1f;
    private double reach = 1.0;

    public String companionId() {
        return this.entityData.get(COMPANION_ID);
    }

    @Override
    public String skin() {
        return this.entityData.get(SKIN);
    }

    @Nullable
    public UUID ownerId() {
        return ownerId;
    }

    @Nullable
    public ServerPlayer owner() {
        if (ownerId == null || !(level() instanceof ServerLevel sl)) return null;
        return sl.getServer().getPlayerList().getPlayer(ownerId);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        ServerPlayer owner = owner();
        if (owner == null || owner.level() != level() || owner.isSpectator()) {
            // CompanionManager re-creates it next to the owner if it should still be out.
            discard();
            return;
        }
        if (distanceToSqr(owner) > 24 * 24 && owner.onGround()) {
            moveTo(owner.getX(), owner.getY(), owner.getZ(), getYRot(), getXRot());
            getNavigation().stop();
        }
        if (--abilityCooldown <= 0) {
            CompanionDefinition def = Definitions.companions().get(companionId());
            abilityCooldown = def != null ? def.intervalSeconds() * 20 : 100;
            if (def != null) useAbility(def, owner);
        }
    }

    private void useAbility(CompanionDefinition def, ServerPlayer owner) {
        if (!"heal".equals(def.ability())) return;
        ServerLevel level = (ServerLevel) level();
        List<LivingEntity> allies = level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(def.radius() * reach),
                e -> e.isAlive() && (e instanceof Player p && !p.isSpectator() || e instanceof CompanionEntity) && e.getHealth() < e.getMaxHealth());
        if (allies.isEmpty()) return;
        for (LivingEntity ally : allies) {
            ally.heal(def.amount() * power);
            level.sendParticles(ParticleTypes.HEART, ally.getX(), ally.getY(1.0) + 0.3, ally.getZ(), 2, 0.3, 0.2, 0.3, 0);
        }
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY(0.5), getZ(), 8, 0.5, 0.5, 0.5, 0);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 1.0f, 1.2f);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // No friendly fire from players.
        if (source.getEntity() instanceof Player) return false;
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide) CompanionManager.onKnockedOut(this);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    /** Walks after the owner when more than 4 blocks away. */
    private static final class FollowOwnerGoal extends Goal {
        private final CompanionEntity companion;
        private int repath;

        FollowOwnerGoal(CompanionEntity companion) {
            this.companion = companion;
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            ServerPlayer owner = companion.owner();
            return owner != null && companion.distanceToSqr(owner) > 16;
        }

        @Override
        public boolean canContinueToUse() {
            ServerPlayer owner = companion.owner();
            return owner != null && companion.distanceToSqr(owner) > 6 && !companion.getNavigation().isDone();
        }

        @Override
        public void start() {
            repath = 0;
        }

        @Override
        public void stop() {
            companion.getNavigation().stop();
        }

        @Override
        public void tick() {
            ServerPlayer owner = companion.owner();
            if (owner == null) return;
            companion.getLookControl().setLookAt(owner, 10.0f, companion.getMaxHeadXRot());
            if (--repath <= 0) {
                repath = 10;
                companion.getNavigation().moveTo(owner, 1.2);
            }
        }
    }
}
