package com.dominiontrademarketing.kingdomcore.mount;

import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A player's own mount, called with the whistle. It rides like a vanilla horse (saddled and tame from the start),
 * but only its owner can ride it, only enemies can hurt it (never players, their skills or the world), it takes no fall damage, it trots over calm
 * water at full speed while ridden (so lakes, rivers and coasts never stop a ride), and
 * it is never saved with the world: {@link Mounts} calls it and sends it home. A mount that loses all its health is
 * "knocked out" and runs back to the Stable for a while (nothing is ever lost).
 */
public class MountEntity extends AbstractHorse {
    private static final EntityDataAccessor<String> MOUNT_ID = SynchedEntityData.defineId(MountEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> TEXTURE = SynchedEntityData.defineId(MountEntity.class, EntityDataSerializers.STRING);
    /** Ticks of climbing its wings hold (0 = it doesn't fly). Synced: the rider's client flies it. */
    private static final EntityDataAccessor<Integer> WINGS = SynchedEntityData.defineId(MountEntity.class, EntityDataSerializers.INT);

    /** The rider's client fills this in: is the jump key held? (Flying mounts climb while it is.) */
    public static java.util.function.BooleanSupplier climbKey = () -> false;
    /** Climbing left (ticks), on the rider's client. Refills on the ground. */
    public float wingStamina = -1;

    /** Set by {@link Mounts} before it adds the mount. A mount that turns up any other way (an old save) is removed. */
    boolean summoned;
    /** Game time this mount last had its owner on it. */
    long lastRidden;
    /** Monsters this mount trampled, and when (so each is hit once a second at most). */
    private final java.util.Map<UUID, Long> trampled = MountPerks.newTrampleMemory();

    public MountEntity(EntityType<? extends AbstractHorse> type, Level level) {
        super(type, level);
        this.xpReward = 0;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return AbstractHorse.createBaseHorseAttributes()
                .add(Attributes.MAX_HEALTH, 30.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.JUMP_STRENGTH, 0.7)
                .add(Attributes.STEP_HEIGHT, 1.1);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MOUNT_ID, "");
        builder.define(TEXTURE, "");
        builder.define(WINGS, 0);
    }

    /** Sets the mount's kind, owner, coat and stats from its data file. */
    void setup(MountDefinition def, String coat, ServerPlayer owner) {
        entityData.set(MOUNT_ID, def.id());
        entityData.set(TEXTURE, def.texture(coat));
        setOwnerUUID(owner.getUUID());
        setTamed(true);
        setCustomName(net.minecraft.network.chat.Component.literal(owner.getGameProfile().getName() + "'s " + def.name()));
        setCustomNameVisible(false);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(def.health());
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(def.speed());
        getAttribute(Attributes.JUMP_STRENGTH).setBaseValue(def.jump());
        getAttribute(Attributes.ARMOR).setBaseValue(def.armor());
        getAttribute(Attributes.STEP_HEIGHT).setBaseValue(def.step());
        entityData.set(WINGS, (int) Math.round(def.flightSeconds() * 20));
        setHealth(getMaxHealth());
        setPersistenceRequired();
    }

    /** It can fly (Cinder Drake and other winged mounts). */
    public boolean flies() {
        return entityData.get(WINGS) > 0;
    }

    /** Ticks of climbing on full wings. */
    public int maxWingStamina() {
        return entityData.get(WINGS);
    }

    public String mountId() {
        return entityData.get(MOUNT_ID);
    }

    /** The coat texture, like "minecraft:textures/entity/horse/horse_chestnut.png". */
    public String texture() {
        return entityData.get(TEXTURE);
    }

    void setTexture(String texture) {
        entityData.set(TEXTURE, texture);
    }

    public boolean isOwner(Player player) {
        UUID owner = getOwnerUUID();
        return owner != null && owner.equals(player.getUUID());
    }

    // ------------------------------------------------------------ always tame and saddled, no AI wandering

    @Override
    public boolean isSaddled() {
        return true;
    }

    @Override
    public boolean isTamed() {
        return true;
    }

    /** No saddle slot in the horse screen: the saddle comes with the mount. */
    @Override
    public boolean isSaddleable() {
        return false;
    }

    /** No armor slot either: barding is a Stable upgrade, not an item (items would be lost when it goes home). */
    @Override
    public boolean isBodyArmorItem(ItemStack stack) {
        return false;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0f));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!isOwner(player)) {
            if (!level().isClientSide) player.displayClientMessage(Chat.info("That's someone else's mount."), true);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (player.isSecondaryUseActive()) {
            // sneak + right-click: the saddlebags
            if (!level().isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                Component msg = MountBags.open(sp);
                if (!msg.getString().isEmpty()) sp.displayClientMessage(msg, true);
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (!isVehicle()) {
            if (!level().isClientSide) player.startRiding(this);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
    }

    // ------------------------------------------------------------ comfort: no fall damage, players can't hurt it, swims

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!fromEnemy(source)) return false; // only enemies can hurt a mount: never players, their skills, pets or the world
        if (source.is(DamageTypeTags.IS_FIRE) && !level().isClientSide) {
            MountDefinition def = Mounts.get(mountId());
            if (def != null && def.hasPerk("fire_proof")) {
                clearFire();
                return false;
            }
        }
        return super.hurt(source, amount);
    }

    /**
     * True when this damage comes from an enemy: a mob that isn't a player, a companion or a player's pet. Players (the
     * owner, party mates, anyone), their skills, arrows, fire and blasts never hurt a mount, and neither do falls, lava,
     * drowning or other world damage. Only /kill and the void get through anyway.
     */
    static boolean fromEnemy(DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
        net.minecraft.world.entity.Entity attacker = source.getEntity();
        if (!(attacker instanceof net.minecraft.world.entity.LivingEntity) || attacker instanceof Player) return false;
        if (attacker instanceof com.dominiontrademarketing.kingdomcore.companion.CompanionEntity) return false;
        if (attacker instanceof MountEntity) return false;
        if (attacker instanceof net.minecraft.world.entity.OwnableEntity pet && pet.getOwnerUUID() != null) return false;
        return true;
    }

    /**
     * Water stride: with a rider on it, the top of still water is solid ground for a mount (the way a Strider walks on
     * lava), so it trots across lakes, rivers and the sea at its land speed and can jump from the surface. Runs the same
     * on the server and on the rider's client (who moves a ridden mount). Unridden mounts swim as usual.
     */
    @Override
    public boolean canStandOnFluid(net.minecraft.world.level.material.FluidState fluid) {
        return fluid.is(FluidTags.WATER) && getControllingPassenger() instanceof Player;
    }

    @Override
    public void travel(Vec3 input) {
        // Ridden and under the surface (whistled while swimming, or jumped in from a cliff): rise until it stands on
        // the water. The rider is never dunked or thrown off.
        if (isVehicle() && isInWater() && getFluidHeight(FluidTags.WATER) > 0.45) {
            Vec3 v = getDeltaMovement();
            setDeltaMovement(v.x, Math.min(0.25, Math.max(v.y, 0) + 0.1), v.z);
        }
        if (flies() && isVehicle() && isControlledByLocalInstance()) fly();
        super.travel(input);
    }

    /**
     * Flying, run on the rider's own client (a ridden mount moves on its rider's client). Hold jump to climb while
     * the wings have stamina; let go (or run out) and it glides down gently. Landing refills the wings. The server
     * keeps the mount weightless while ridden ({@link #tick}), so it doesn't treat the glide as cheating.
     */
    void fly() {
        int max = maxWingStamina();
        if (wingStamina < 0 || wingStamina > max) wingStamina = max;
        boolean climb = climbKey.getAsBoolean();
        Vec3 v = getDeltaMovement();
        if (climb && wingStamina > 0) {
            v = new Vec3(v.x, Math.min(0.42, v.y + 0.09), v.z);
            wingStamina--;
        } else if (!onGround()) {
            v = new Vec3(v.x, Math.max(-0.22, v.y - 0.035), v.z); // glide
        } else {
            // Standing: keep pressing down like gravity would. The mount is weightless while ridden, and with no
            // downward push at all the game stops counting it as "on the ground" every other tick, so its wings
            // snapped between flying and standing and the stamina only half refilled.
            v = new Vec3(v.x, Math.min(v.y, -0.08), v.z);
        }
        if (onGround() && !climb) wingStamina = Math.min(max, wingStamina + 3);
        setDeltaMovement(v);
    }

    /** In the air a flyer keeps up a good pace (a horse in the air barely steers). */
    @Override
    protected float getFlyingSpeed() {
        if (flies() && getControllingPassenger() instanceof Player) return getSpeed() * 0.22f;
        return super.getFlyingSpeed();
    }

    // ------------------------------------------------------------ riding feel
    // Person 2026-12-19, in game: "riding a mount feels awkward still". Vanilla horse handling is the cause: it is at
    // full speed the instant you press forward and dead stopped the instant you let go, the whole body snaps to every
    // mouse flick, it crab-walks sideways at half speed, and jumping means holding space to charge a meter. Riding in
    // RPGs (Zelda: Breath of the Wild, World of Warcraft, Red Dead) and the well-liked horse mods (Horse Buff, Mythic
    // Mounts' handling) instead: a quick but felt build-up of pace, the head leading into a turn with the body
    // following, little sideways drift, and jump on a tap. All of it runs where a ridden mount moves: its rider's client.

    /** Draft: share of full pace the moment you press forward, and ticks to build up to full pace (10 = half a second). */
    static final float START_PACE = 0.45f, ACCEL_TICKS = 10f;
    /** Draft: ticks to fall back to the start pace after letting go of forward. */
    static final float EASE_TICKS = 4f;
    /** Draft: share of the rider's turn the body catches up each tick (the head turns at once). */
    static final float BODY_FOLLOW = 0.35f;
    /** Draft: sideways speed (vanilla horses: 0.5). */
    static final float STRAFE = 0.3f;

    /** Pace from 0 to 1 (full speed), on the rider's client. */
    public float pace = START_PACE;
    private boolean jumpHeld;

    /** The next tick's pace: builds up while forward is held, eases back when it's let go. */
    static float nextPace(float pace, boolean forward) {
        float p = forward ? pace + (1f - START_PACE) / ACCEL_TICKS : pace - (1f - START_PACE) / EASE_TICKS;
        return net.minecraft.util.Mth.clamp(p, START_PACE, 1f);
    }

    @Override
    protected Vec3 getRiddenInput(Player player, Vec3 travelVector) {
        Vec3 in = super.getRiddenInput(player, travelVector);
        pace = nextPace(pace, player.zza > 0);
        return new Vec3(in.x * (STRAFE / 0.5f), in.y, in.z);
    }

    @Override
    protected float getRiddenSpeed(Player player) {
        return super.getRiddenSpeed(player) * pace;
    }

    @Override
    protected void tickRidden(Player player, Vec3 travelVector) {
        if (isControlledByLocalInstance() && !flies()) {
            // tap jump: a full jump at once, no charge meter (one jump per press)
            boolean down = climbKey.getAsBoolean();
            if (down && !jumpHeld && onGround() && playerJumpPendingScale <= 0) {
                playerJumpPendingScale = 1.0f;
                playSound(SoundEvents.HORSE_JUMP, 0.4f, 1.0f);
            }
            jumpHeld = down;
        }
        float body = yBodyRot;
        super.tickRidden(player, travelVector); // turns the mount to where its rider looks, jumps
        if (level().isClientSide) yBodyRot = net.minecraft.util.Mth.rotLerp(BODY_FOLLOW, body, getYRot());
    }

    /** No charge-up jump: a tap of jump jumps ({@link #tickRidden}), and flyers climb while it's held. */
    @Override
    public boolean canJump() {
        return false;
    }

    /** The vanilla charge jump (sent when the jump key is let go) is off: tap jump already jumped. */
    @Override
    public void onPlayerJump(int jumpPower) {
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        // one mount per player: a copy that isn't the owner's current mount leaves at once
        if (tickCount % 10 == 0 && !Mounts.isCurrent(this)) {
            ejectPassengers();
            discard();
            return;
        }
        if (flies()) setNoGravity(isVehicle());
        if (isVehicle()) lastRidden = level().getGameTime();
        if (tickCount % 5 == 0) {
            MountDefinition def = Mounts.get(mountId());
            if (def != null && getControllingPassenger() instanceof ServerPlayer rider && isOwner(rider)) MountPerks.tick(this, def, rider, trampled);
            else MountPerks.clear(this);
        }
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide) Mounts.onKnockedOut(this);
    }

    /** Never saved with the chunk: the whistle calls a fresh one, so a mount can't be lost or duplicated. */
    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean canMate(net.minecraft.world.entity.animal.Animal other) {
        return false;
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @javax.annotation.Nullable
    @Override
    public net.minecraft.world.entity.AgeableMob getBreedOffspring(net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.AgeableMob other) {
        return null;
    }

    // ------------------------------------------------------------ sounds (vanilla horse)

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.HORSE_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.HORSE_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.HORSE_DEATH;
    }

    @Override
    protected SoundEvent getEatingSound() {
        return SoundEvents.HORSE_EAT;
    }

    @Override
    protected SoundEvent getAngrySound() {
        return SoundEvents.HORSE_ANGRY;
    }
}
