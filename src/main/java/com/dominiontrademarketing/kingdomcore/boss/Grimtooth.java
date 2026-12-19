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
 * In a fight he slams the ground every few seconds, knocking everyone around him back. Out of reach he hurls
 * rocks and leaps at you, landing in a slam (play test 2026-12-18: archers could kite him to death).
 * He guards a toll bridge he throws across the river (built where he appears).
 * <p>Getting around (play test 2026-12-18: "the troll boss is having trouble moving"): his hitbox is ravager-sized
 * (1.9 wide, 2.9 tall) so paths fit 2-wide, 3-high gaps; in a fight his leash grows to {@link #FIGHT_LEASH}; and if
 * he hasn't moved in 2 seconds while chasing, he tears through leaves in his way and hops forward.
 */
public class Grimtooth extends Monster implements GeoEntity {
    public static final int TOLL = 50;
    private static final int ASK_RANGE = 8;
    private static final int PATIENCE_TICKS = 400;
    private static final int SLAM_COOLDOWN = 140;
    public static final int HOME_LEASH = 24, FIGHT_LEASH = 48;

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final RareBossCore core = new RareBossCore(this, "grimtooth", BossEvent.BossBarColor.GREEN);
    private final Set<UUID> paid = new HashSet<>();
    private final Set<UUID> enemies = new HashSet<>();
    private final Map<UUID, Long> askedAt = new HashMap<>();
    private int slamCooldown = SLAM_COOLDOWN;
    private int rockCooldown = 40;
    private int leapCooldown = 100;
    private int airborne = -1;
    // Warnings before each move (play test 2026-12-19: rare boss attacks "didn't make sense"): -1 = not winding up.
    static final int SLAM_WINDUP = 16, ROCK_WINDUP = 12, LEAP_WINDUP = 14, WINDED_TICKS = 50;
    static final double SLAM_RADIUS = 5;
    private int slamWindup = -1, rockWindup = -1, leapWindup = -1;
    @Nullable private Vec3 landAt;
    @Nullable private Vec3 stuckCheckPos;
    private int stuckChecks;

    public Grimtooth(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.xpReward = 100;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 300.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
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
        restrictTo(blockPosition(), HOME_LEASH);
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
        ServerLevel level = (ServerLevel) level();
        if (rockCooldown > 0) rockCooldown--;
        if (leapCooldown > 0) leapCooldown--;
        if (airborne >= 0) {
            if (landAt != null && airborne % 2 == 0) Telegraphs.ring(level, landAt, SLAM_RADIUS, Telegraphs.RED);
            if (++airborne > 4 && onGround()) { // a leap lands in a slam, and the landing winds him
                airborne = -1;
                landAt = null;
                slam();
                com.dominiontrademarketing.kingdomcore.combat.Stagger.stagger(this, WINDED_TICKS);
                Telegraphs.tell(level, this, Component.literal("Grimtooth lands hard and staggers! Strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            }
        }
        if (hasRestriction()) { // a longer leash while fighting, back to the bridge after
            int want = target != null && target.isAlive() ? FIGHT_LEASH : HOME_LEASH;
            if ((int) getRestrictRadius() != want) restrictTo(getRestrictCenter(), want);
        }
        if (target == null || !target.isAlive()) {
            stuckCheckPos = null;
            slamWindup = rockWindup = leapWindup = -1;
            return;
        }
        if (hasEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED)) {
            slamWindup = rockWindup = leapWindup = -1;
            return;
        }
        // Slam: fists up and a red ring for SLAM_WINDUP ticks, then the slam. Step out of the ring.
        if (slamWindup >= 0) {
            getNavigation().stop();
            if (slamWindup % 2 == 0) Telegraphs.ring(level, position(), SLAM_RADIUS, Telegraphs.RED);
            if (--slamWindup < 0) slam();
            return;
        }
        // Leap: crouches with a red ring where he'll land (on you), then jumps. Move off the ring.
        if (leapWindup >= 0) {
            getNavigation().stop();
            lookAt(target, 30, 30);
            landAt = target.position();
            if (leapWindup % 2 == 0) Telegraphs.ring(level, landAt, SLAM_RADIUS, Telegraphs.RED);
            if (--leapWindup < 0 && com.dominiontrademarketing.kingdomcore.enemy.AntiKite.leapAt(this, target, 1.6)) {
                airborne = 0;
                playSound(SoundEvents.RAVAGER_ROAR, 2.0f, 0.6f);
            }
            return;
        }
        // Rock: hefts it for ROCK_WINDUP ticks (dust and a grunt), then throws.
        if (rockWindup >= 0) {
            lookAt(target, 30, 30);
            if (rockWindup % 3 == 0) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState()),
                    getX(), getY() + 3.2, getZ(), 6, 0.4, 0.2, 0.4, 0.05);
            if (--rockWindup < 0 && com.dominiontrademarketing.kingdomcore.enemy.AntiKite.throwRock(this, target, 24)) triggerAnim("main", "attack");
            return;
        }
        double dist = distanceTo(target);
        if (slamCooldown == 0 && dist < 5 && onGround()) {
            slamCooldown = SLAM_COOLDOWN;
            slamWindup = SLAM_WINDUP;
            playSound(SoundEvents.RAVAGER_ROAR, 1.5f, 0.8f);
            Telegraphs.tell(level, this, Component.literal("⚠ Grimtooth raises his fists: get out of the red ring!").withStyle(ChatFormatting.RED));
            return;
        }
        if (tickCount % 20 == 0 && dist > 4) unstuck(target);
        if (leapCooldown == 0 && dist > 8 && dist < 20 && onGround()) {
            leapCooldown = 160;
            leapWindup = LEAP_WINDUP;
            playSound(SoundEvents.RAVAGER_ROAR, 2.0f, 0.5f);
            Telegraphs.tell(level, this, Component.literal("⚠ Grimtooth crouches to leap at you: move off the red ring!").withStyle(ChatFormatting.RED));
        } else if (rockCooldown == 0 && dist >= 6 && dist <= 24 && hasLineOfSight(target)) {
            rockCooldown = 60;
            rockWindup = ROCK_WINDUP;
            playSound(SoundEvents.RAVAGER_STEP, 1.5f, 0.6f);
        }
    }

    /** Chasing but not moving for 2 checks: smash the leaves in front and hop toward the target. */
    private void unstuck(LivingEntity target) {
        Vec3 now = position();
        if (stuckCheckPos == null || now.distanceToSqr(stuckCheckPos) > 0.5 * 0.5) {
            stuckCheckPos = now;
            stuckChecks = 0;
            return;
        }
        if (++stuckChecks < 2) return;
        stuckChecks = 0;
        clearLeavesToward(target);
        if (onGround()) {
            Vec3 d = new Vec3(target.getX() - getX(), 0, target.getZ() - getZ()).normalize().scale(0.5);
            setDeltaMovement(d.x, 0.6, d.z);
            hasImpulse = true;
        }
        getNavigation().moveTo(target, 1.0);
    }

    /** Breaks leaves (only leaves) in a 3x4 block slab in front of him, toward the target. Returns how many broke. */
    public int clearLeavesToward(LivingEntity target) {
        if (!(level() instanceof ServerLevel server)) return 0;
        int broke = 0;
        Vec3 dir = new Vec3(target.getX() - getX(), 0, target.getZ() - getZ());
        if (dir.lengthSqr() < 1.0E-4) return 0;
        dir = dir.normalize();
        BlockPos base = BlockPos.containing(getX() + dir.x * 1.5, getY(), getZ() + dir.z * 1.5);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy < 4; dy++) {
                    BlockPos p = base.offset(dx, dy, dz);
                    if (server.getBlockState(p).is(net.minecraft.tags.BlockTags.LEAVES) && server.destroyBlock(p, false, this)) broke++;
                }
            }
        }
        if (broke > 0) playSound(SoundEvents.RAVAGER_STEP, 1.5f, 0.6f);
        return broke;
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

    /**
     * Throws a toll bridge across the river from this bank: a 3-wide spruce deck on stone posts, rails and lanterns
     * at both ends. Looks in the four directions for 3 to 28 blocks of water with land beyond.
     * @return where Grimtooth stands (the middle of the deck), or null if no crossing fits
     */
    @Nullable
    public static BlockPos buildBridge(ServerLevel level, BlockPos bank) {
        net.minecraft.core.Direction best = null;
        int bestLen = Integer.MAX_VALUE, waterY = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            int len = 0, wy = 0;
            boolean crossed = false;
            for (int i = 1; i <= 30; i++) {
                int x = bank.getX() + d.getStepX() * i, z = bank.getZ() + d.getStepZ() * i;
                level.getChunk(x >> 4, z >> 4);
                int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos surface = new BlockPos(x, top - 1, z);
                if (level.getFluidState(surface).is(net.minecraft.tags.FluidTags.WATER)) {
                    len++;
                    wy = surface.getY();
                } else if (len > 0) {
                    crossed = true;
                    break;
                } else if (i > 3) {
                    break; // no water right off this bank
                }
            }
            if (crossed && len >= 3 && len <= 28 && len < bestLen) {
                best = d;
                bestLen = len;
                waterY = wy;
            }
        }
        if (best == null) return null;
        int deckY = waterY + 1;
        net.minecraft.core.Direction side = best.getClockWise();
        var deck = Blocks.SPRUCE_PLANKS.defaultBlockState();
        var post = Blocks.STONE_BRICKS.defaultBlockState();
        var fence = Blocks.SPRUCE_FENCE.defaultBlockState();
        int span = bestLen + 2; // one block onto each bank
        for (int i = 0; i <= span; i++) {
            BlockPos c = bank.relative(best, i).atY(deckY);
            for (int w = -1; w <= 1; w++) {
                BlockPos p = c.relative(side, w);
                level.setBlock(p, deck, 2);
                for (int up = 1; up <= 3; up++) {
                    BlockPos air = p.above(up);
                    if (!level.getBlockState(air).isAir() && !level.getBlockState(air).canBeReplaced()) level.setBlock(air, Blocks.AIR.defaultBlockState(), 2);
                }
            }
            // Rails along both sides, stone posts (down to the river bed) every 4 blocks.
            for (int w : new int[] {-2, 2}) {
                BlockPos r = c.relative(side, w);
                boolean postHere = i % 4 == 0;
                if (postHere) {
                    for (int y = deckY; y > deckY - 12; y--) {
                        BlockPos pp = r.atY(y);
                        if (y < deckY && level.getBlockState(pp).isSolid() && level.getFluidState(pp).isEmpty()) break;
                        level.setBlock(pp, post, 2);
                    }
                    level.setBlock(r.above(), Blocks.STONE_BRICK_WALL.defaultBlockState(), 3);
                    if (i == 0 || i >= span - 1) level.setBlock(r.above(2), Blocks.LANTERN.defaultBlockState(), 3);
                } else {
                    level.setBlock(r, deck, 2);
                    level.setBlock(r.above(), fence, 3);
                }
            }
        }
        return bank.relative(best, 1 + bestLen / 2).atY(deckY + 1);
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
