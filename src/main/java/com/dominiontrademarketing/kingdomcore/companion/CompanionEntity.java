package com.dominiontrademarketing.kingdomcore.companion;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.effect.MobEffects;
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

    /** Uses the ability right now (boot check; its fake players aren't in the player list, so the owner is passed in). */
    public void useAbilityNow(ServerPlayer owner) {
        CompanionDefinition def = Definitions.companions().get(companionId());
        if (def != null) useAbility(def, owner);
    }

    private void useAbility(CompanionDefinition def, ServerPlayer owner) {
        switch (def.ability()) {
            case "heal" -> heal(def, owner);
            case "strength" -> buffAllies(def, owner, MobEffects.DAMAGE_BOOST, ParticleTypes.ANGRY_VILLAGER, SoundEvents.BREWING_STAND_BREW);
            case "resistance" -> buffAllies(def, owner, MobEffects.DAMAGE_RESISTANCE, ParticleTypes.ENCHANTED_HIT, SoundEvents.ARMOR_EQUIP_NETHERITE.value());
            case "lightning" -> lightning(def);
            case "burst" -> burst(def);
            default -> { }
        }
    }

    /** Players (not spectators) and companions near the companion. */
    private List<LivingEntity> allies(CompanionDefinition def, ServerPlayer owner) {
        var area = getBoundingBox().inflate(def.radius() * reach);
        List<LivingEntity> out = new java.util.ArrayList<>(level().getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && (e instanceof Player p && !p.isSpectator() || e instanceof CompanionEntity)));
        // the owner always counts when in reach (also covers owners the area search can't see, like the boot check's fake player)
        if (!out.contains(owner) && owner.isAlive() && !owner.isSpectator() && area.intersects(owner.getBoundingBox())) out.add(owner);
        return out;
    }

    /**
     * The nearest monster in the fight within the ability's radius, or null: one that is after a player or companion,
     * or one the owner is fighting. Neutral monsters nobody has upset (Greenwood elves, Grimtooth waiting for his toll)
     * are left alone.
     */
    @Nullable
    private LivingEntity nearestEnemy(CompanionDefinition def) {
        ServerPlayer owner = owner();
        LivingEntity best = null;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(def.radius() * reach),
                x -> x.isAlive() && x instanceof net.minecraft.world.entity.monster.Enemy && !(x instanceof CompanionEntity)
                        && (x instanceof Mob m && (m.getTarget() instanceof Player || m.getTarget() instanceof CompanionEntity)
                            || owner != null && (owner.getLastHurtMob() == x || owner.getLastHurtByMob() == x)))) {
            if (best == null || distanceToSqr(e) < distanceToSqr(best)) best = e;
        }
        return best;
    }

    /** Alchemist and Vanguard: a potion effect on everyone near, a little longer than the interval so it never drops. */
    private void buffAllies(CompanionDefinition def, ServerPlayer owner, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,
                            net.minecraft.core.particles.SimpleParticleType particle, net.minecraft.sounds.SoundEvent sound) {
        ServerLevel level = (ServerLevel) level();
        int amplifier = Math.max(0, Math.round(def.amount() * power) - 1);
        int ticks = (def.intervalSeconds() + 2) * 20;
        List<LivingEntity> allies = allies(def, owner);
        for (LivingEntity ally : allies) {
            ally.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect, ticks, amplifier, true, true), this);
            level.sendParticles(particle, ally.getX(), ally.getY(1.0) + 0.3, ally.getZ(), 3, 0.3, 0.2, 0.3, 0);
        }
        if (!allies.isEmpty()) level.playSound(null, getX(), getY(), getZ(), sound, SoundSource.NEUTRAL, 0.6f, 1.2f);
    }

    /** Stormcaller: calls a lightning strike (no fire, no harm to friends) on the nearest monster. */
    private void lightning(CompanionDefinition def) {
        LivingEntity target = nearestEnemy(def);
        if (target == null) return;
        ServerLevel level = (ServerLevel) level();
        net.minecraft.world.entity.LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(target.getX(), target.getY(), target.getZ());
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        target.hurt(level.damageSources().indirectMagic(this, owner()), def.amount() * power);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY(0.5), target.getZ(), 20, 0.4, 0.6, 0.4, 0.1);
    }

    /** Berserker: leaps at the nearest monster and hits it hard, splashing a little onto monsters next to it. */
    private void burst(CompanionDefinition def) {
        LivingEntity target = nearestEnemy(def);
        if (target == null) return;
        ServerLevel level = (ServerLevel) level();
        var dir = target.position().subtract(position());
        if (dir.lengthSqr() > 4) {
            var to = target.position().subtract(dir.normalize().scale(1.2));
            teleportTo(to.x, target.getY(), to.z);
        }
        getLookControl().setLookAt(target);
        swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        float damage = def.amount() * power;
        target.hurt(level.damageSources().mobAttack(this), damage);
        for (LivingEntity near : level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.0),
                e -> e != target && e.isAlive() && e instanceof net.minecraft.world.entity.monster.Enemy)) {
            near.hurt(level.damageSources().mobAttack(this), damage * 0.4f);
        }
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getY(0.5), target.getZ(), 3, 0.5, 0.2, 0.5, 0);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.NEUTRAL, 1f, 0.9f);
    }

    /** Cleric: heals the owner and nearby players and companions who are hurt. */
    private void heal(CompanionDefinition def, ServerPlayer owner) {
        ServerLevel level = (ServerLevel) level();
        List<LivingEntity> allies = allies(def, owner).stream().filter(e -> e.getHealth() < e.getMaxHealth()).toList();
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
