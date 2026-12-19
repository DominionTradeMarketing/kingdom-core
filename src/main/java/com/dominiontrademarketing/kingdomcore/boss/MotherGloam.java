package com.dominiontrademarketing.kingdomcore.boss;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.enemy.KingdomSlime;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

/**
 * Rare boss: Mother Gloam, a towering see-through swamp slime. Sheds Bog Slimes as she loses health,
 * and every so often swallows the nearest player for a few seconds (slow, blind and hurting).
 * She doesn't split into more Mother Gloams when she dies.
 */
public class MotherGloam extends KingdomSlime {
    public static final int SIZE = 8;
    private static final int SWALLOW_COOLDOWN = 200;
    private static final int SWALLOW_TICKS = 60;

    private final RareBossCore core = new RareBossCore(this, "mother_gloam", BossEvent.BossBarColor.GREEN);
    private int shed; // how many of the 75/50/25% sheds have happened
    private int swallowCooldown = 100;
    @Nullable private Player swallowed;
    private int swallowLeft;

    public MotherGloam(EntityType<? extends Slime> type, Level level) {
        super(type, level);
        this.xpReward = 100;
    }

    @Override
    protected double healthScale() {
        return 6.25; // 8 x 8 x 6.25 = 400 health
    }

    @Override
    protected double damageScale() {
        return 1.5;
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        data = super.finalizeSpawn(level, difficulty, reason, data);
        setSize(SIZE, true);
        return data;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        core.tick();
        float frac = getHealth() / getMaxHealth();
        while (shed < 3 && frac < 0.75f - shed * 0.25f) {
            shed++;
            shedSlimes(level);
        }
        tickSwallow(level);
        // A huge hop onto anyone keeping their distance (play test 2026-12-18: no kiting).
        if (hopCooldown > 0) hopCooldown--;
        LivingEntity target = getTarget();
        // The hop: a red ring where she'll come down (on you) for HOP_WINDUP ticks first, then the jump.
        if (hopWindup >= 0 && target != null) {
            hopLand = target.position();
            if (hopWindup % 2 == 0) Telegraphs.ring(level, hopLand, 3, Telegraphs.RED);
            if (--hopWindup < 0 && com.dominiontrademarketing.kingdomcore.enemy.AntiKite.leapAt(this, target, 1.5)) {
                playSound(SoundEvents.SLIME_JUMP, 2.0f, 0.4f);
            }
            return;
        }
        if (hopCooldown == 0 && swallowed == null && gulpWindup < 0 && target != null && target.isAlive() && distanceTo(target) > 6 && distanceTo(target) < 22 && onGround()) {
            hopCooldown = 80;
            hopWindup = HOP_WINDUP;
            playSound(SoundEvents.SLIME_SQUISH, 2.0f, 0.5f);
        }
    }

    static final int HOP_WINDUP = 14;
    private int hopWindup = -1;
    @Nullable private net.minecraft.world.phys.Vec3 hopLand;

    private int hopCooldown = 60;

    private void shedSlimes(ServerLevel level) {
        playSound(SoundEvents.SLIME_SQUISH, 2.0f, 0.5f);
        for (int i = 0; i < 3; i++) {
            var bog = ModEnemies.BOG_SLIME.get().create(level);
            if (bog == null) continue;
            bog.setSize(2, true);
            bog.moveTo(getX() + (random.nextDouble() - 0.5) * 3, getY() + 1, getZ() + (random.nextDouble() - 0.5) * 3, random.nextFloat() * 360, 0);
            level.addFreshEntity(bog);
        }
    }

    private void tickSwallow(ServerLevel level) {
        if (swallowed != null) {
            if (!swallowed.isAlive() || swallowLeft-- <= 0 || !isAlive()) {
                release();
                return;
            }
            swallowed.teleportTo(getX(), getY() + 0.5, getZ());
            swallowed.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 4), this);
            swallowed.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 30), this);
            if (swallowLeft % 20 == 0) swallowed.hurt(damageSources().mobAttack(this), 3.0f);
            return;
        }
        if (swallowCooldown > 0) {
            swallowCooldown--;
            return;
        }
        // The gulp is telegraphed (play test 2026-12-19: rare boss attacks "didn't make sense"): her mouth opens with a
        // red ring for GULP_WINDUP ticks. Anyone still inside when it shuts is swallowed; if nobody is, she gulps air
        // and wobbles, staggered for GULP_MISS_TICKS.
        if (gulpWindup >= 0) {
            getNavigation().stop();
            if (gulpWindup % 2 == 0) Telegraphs.ring(level, position(), GULP_RADIUS, Telegraphs.RED);
            if (--gulpWindup >= 0) return;
            swallowCooldown = SWALLOW_COOLDOWN;
            Player inside = null;
            for (Player p : level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(GULP_RADIUS), Player::isAlive)) {
                if (p.isCreative() || p.isSpectator() || p.position().subtract(position()).horizontalDistanceSqr() > GULP_RADIUS * GULP_RADIUS) continue;
                if (inside == null || p.distanceToSqr(this) < inside.distanceToSqr(this)) inside = p;
            }
            if (inside == null) {
                com.dominiontrademarketing.kingdomcore.combat.Stagger.stagger(this, GULP_MISS_TICKS);
                Telegraphs.tell(level, this, Component.literal("Mother Gloam gulps air and wobbles! Strike now!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                return;
            }
            swallowed = inside;
            swallowLeft = SWALLOW_TICKS;
            playSound(SoundEvents.SLIME_ATTACK, 2.0f, 0.4f);
            if (inside instanceof ServerPlayer sp) {
                sp.sendSystemMessage(Component.literal("Mother Gloam swallows you whole!").withStyle(ChatFormatting.DARK_GREEN));
            }
            return;
        }
        LivingEntity target = getTarget();
        if (target instanceof Player p && !p.isCreative() && distanceTo(p) < 4 && !hasEffect(com.dominiontrademarketing.kingdomcore.registry.ModEffects.STAGGERED)) {
            gulpWindup = GULP_WINDUP;
            playSound(SoundEvents.SLIME_SQUISH, 2.5f, 0.3f);
            Telegraphs.tell(level, this, Component.literal("⚠ Mother Gloam opens wide: get out of the red ring!").withStyle(ChatFormatting.RED));
        }
    }

    static final int GULP_WINDUP = 18, GULP_MISS_TICKS = 50;
    static final double GULP_RADIUS = 4;
    private int gulpWindup = -1;

    private void release() {
        if (swallowed != null && level() instanceof ServerLevel level) {
            swallowed.push(random.nextDouble() - 0.5, 0.8, random.nextDouble() - 0.5);
            swallowed.hurtMarked = true;
            level.sendParticles(ParticleTypes.ITEM_SLIME, swallowed.getX(), swallowed.getY() + 1, swallowed.getZ(), 30, 0.5, 0.5, 0.5, 0.1);
        }
        swallowed = null;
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
            release();
            core.onDeath();
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        // Size 1 before removal so the vanilla slime split doesn't make more Mother Gloams.
        if (isDeadOrDying() && getSize() > 1) setSize(1, false);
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
        tag.putInt("Shed", shed);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        core.load(tag);
        shed = tag.getInt("Shed");
    }
}
