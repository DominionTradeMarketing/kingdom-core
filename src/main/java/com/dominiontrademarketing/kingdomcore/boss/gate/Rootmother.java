package com.dominiontrademarketing.kingdomcore.boss.gate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Act 2 boss 11: Vorath the Rootmother of the Blighted Grove (ready Lv 52). An old heart-tree gone to blight, dragging
 * herself on her roots, with an amber heart in her chest. Draft moves (endgame Draft doc):
 * <ul>
 * <li><b>Root eruption</b>: a purple ring marks the ground under each fighter; step out before the roots burst up
 * (a hit, and you are held in place). Every third eruption tears her own roots loose: punish window.</li>
 * <li><b>Thorn lash</b>: she rears back and sweeps the ground in front of her (the cone is marked). Get behind her
 * or out of reach.</li>
 * <li><b>Vine pull</b> (no kiting): someone far away gets a vine drawn to them, then is dragged in.</li>
 * <li><b>Blight bloom</b> at 75%, 50% and 25% health: thornlings sprout around her and feed her. While any lives she
 * regrows health (up to {@link #REGROW_CAP} of her bar per bloom). Unlike the Bishop's tide she is not warded: cut
 * the thornlings down fast, or out-damage the healing.</li>
 * <li>Below 25%: a second ring lands where each fighter is heading, and eruptions come faster.</li>
 * </ul>
 */
public class Rootmother extends GateBoss {
    public static final int ERUPT_WINDUP = 24, ERUPT_EVERY = 130, ERUPT_EVERY_ENRAGED = 90, ROOTED_TICKS = 30, TORN_TICKS = 70;
    public static final double ERUPT_RADIUS = 2.5;
    public static final int MAX_RINGS = 6;
    public static final int LASH_WINDUP = 18, LASH_EVERY = 110;
    public static final double LASH_RANGE = 7.5, LASH_HALF_ANGLE_COS = 0.5; // 60 degrees each side
    public static final int PULL_WINDUP = 24, PULL_EVERY = 150;
    public static final double PULL_FROM = 10, PULL_SAFE = 6.5;
    public static final int BLOOM_WINDUP = 30;
    /** Health she regrows each second per living thornling, and the most one bloom can give back (shares of her bar). */
    public static final float REGROW_PER_THORNLING = 0.0025f, REGROW_CAP = 0.10f;
    public static final String THORNLING = "kingdom_core:thornling";

    private static final DustParticleOptions BLIGHT_MARK = new DustParticleOptions(new Vector3f(0.55f, 0.2f, 0.75f), 1.4f);
    private static final DustParticleOptions SAP_MARK = new DustParticleOptions(new Vector3f(1.0f, 0.7f, 0.15f), 1.2f);

    private int eruptCooldown = 80;
    private int eruptTimer = -1;
    private int eruptions;
    private final List<Vec3> rings = new ArrayList<>();
    private int lashCooldown = 50;
    private int lashTimer = -1;
    private Vec3 lashDir = new Vec3(0, 0, 1);
    private int pullCooldown = 70;
    private int pullTimer = -1;
    @Nullable private UUID pullTarget;
    private int blooms;
    private int bloomTimer = -1;
    private float regrown;
    private final List<UUID> thornlings = new ArrayList<>();

    public Rootmother(EntityType<? extends Monster> type, Level level) {
        super(type, level, BossEvent.BossBarColor.GREEN);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return gateAttributes(15, 0.2);
    }

    @Override
    protected float designHealth() {
        return 3000;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 16f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected List<String> actions() {
        return List.of("attack", "erupt", "lash", "pull", "bloom");
    }

    // ------------------------------------------------------------------ the fight

    private boolean busy() {
        return eruptTimer >= 0 || lashTimer >= 0 || pullTimer >= 0 || bloomTimer >= 0;
    }

    public boolean enraged() {
        return getHealth() < getMaxHealth() * 0.25f;
    }

    /** Health share at which the n-th bloom comes (0-based), or 0 when there are no more. */
    public static float bloomAt(int called) {
        return called == 0 ? 0.75f : called == 1 ? 0.5f : called == 2 ? 0.25f : 0f;
    }

    /** How many thornlings a bloom brings for this many fighters. */
    public static int thornlingsFor(int fighters) {
        return 2 + Math.max(1, fighters);
    }

    /** The health she regrows this second: a share per living thornling, never past the bloom's cap. */
    public static float regrow(float maxHealth, int alive, float alreadyRegrown) {
        if (alive <= 0) return 0f;
        float room = maxHealth * REGROW_CAP - alreadyRegrown;
        return Math.max(0f, Math.min(room, maxHealth * REGROW_PER_THORNLING * alive));
    }

    /** Whether a point is inside the lash cone (flat): within range and within the half angle of where she faces. */
    public static boolean inCone(Vec3 origin, Vec3 facing, Vec3 point, double range, double halfAngleCos) {
        Vec3 to = new Vec3(point.x - origin.x, 0, point.z - origin.z);
        Vec3 f = new Vec3(facing.x, 0, facing.z);
        double d2 = to.lengthSqr();
        if (d2 > range * range || f.lengthSqr() < 1.0E-6) return false;
        if (d2 < 1.0E-4) return true;
        return f.normalize().dot(to.normalize()) >= halfAngleCos;
    }

    @Override
    protected void fightTick(ServerLevel level, @Nullable LivingEntity target) {
        if (busy()) getNavigation().stop();
        tickThornlings(level);
        if (eruptCooldown > 0) eruptCooldown--;
        if (lashCooldown > 0) lashCooldown--;
        if (pullCooldown > 0) pullCooldown--;

        if (bloomTimer >= 0) {
            bloomTick(level);
            return;
        }
        if (eruptTimer >= 0) {
            eruptTick(level);
            return;
        }
        if (lashTimer >= 0) {
            lashTick(level);
            return;
        }
        if (pullTimer >= 0) {
            pullTick(level);
            return;
        }
        float next = bloomAt(blooms);
        if (next > 0 && getHealth() < getMaxHealth() * next) {
            blooms++;
            bloomTimer = 0;
            play("bloom");
            playSound(SoundEvents.RAVAGER_ROAR, 3f, 0.6f);
            return;
        }
        if (target == null) return;
        if (lashCooldown == 0 && distanceToSqr(target) < (LASH_RANGE - 1.5) * (LASH_RANGE - 1.5)) {
            Vec3 d = target.position().subtract(position()).multiply(1, 0, 1);
            lashDir = d.lengthSqr() < 1.0E-4 ? getViewVector(1f).multiply(1, 0, 1).normalize() : d.normalize();
            lashTimer = 0;
            play("lash");
            playSound(SoundEvents.RAVAGER_ATTACK, 2.5f, 0.6f);
            return;
        }
        if (eruptCooldown == 0) {
            planRings(level);
            if (!rings.isEmpty()) {
                eruptTimer = 0;
                play("erupt");
                playSound(SoundEvents.ROOTED_DIRT_BREAK, 3f, 0.5f);
                say(level, "The ground stirs under you. Move!", ChatFormatting.LIGHT_PURPLE);
                return;
            }
            eruptCooldown = 20;
        }
        if (pullCooldown == 0) {
            ServerPlayer far = farthestInSight(level, PULL_FROM);
            if (far != null) {
                pullTarget = far.getUUID();
                pullTimer = 0;
                play("pull");
                playSound(SoundEvents.WOOD_BREAK, 2f, 0.5f);
                far.displayClientMessage(Component.literal("Vorath's vines reach for you! Get close!").withStyle(ChatFormatting.RED), true);
            } else {
                pullCooldown = 20;
            }
        }
    }

    // ------------------------------------------------------------------ root eruption

    /** One ring under each fighter; when enraged, a second one where they are heading. */
    private void planRings(ServerLevel level) {
        rings.clear();
        for (ServerPlayer p : fighters(level)) {
            if (rings.size() >= MAX_RINGS) break;
            if (Math.abs(p.getY() - getY()) > 6) continue;
            rings.add(new Vec3(p.getX(), getY(), p.getZ()));
            if (enraged() && rings.size() < MAX_RINGS) {
                Vec3 look = p.getViewVector(1f).multiply(1, 0, 1);
                if (look.lengthSqr() > 1.0E-4) {
                    Vec3 ahead = p.position().add(look.normalize().scale(ERUPT_RADIUS * 1.8));
                    rings.add(new Vec3(ahead.x, getY(), ahead.z));
                }
            }
        }
    }

    private void eruptTick(ServerLevel level) {
        eruptTimer++;
        if (eruptTimer < ERUPT_WINDUP) {
            if (eruptTimer % 3 == 0) {
                for (Vec3 r : rings) {
                    ring(level, BLIGHT_MARK, r, ERUPT_RADIUS, r.y + 0.15);
                    level.sendParticles(ParticleTypes.MYCELIUM, r.x, r.y + 0.2, r.z, 6, ERUPT_RADIUS * 0.5, 0.05, ERUPT_RADIUS * 0.5, 0);
                }
            }
            return;
        }
        eruptTimer = -1;
        eruptions++;
        eruptCooldown = enraged() ? ERUPT_EVERY_ENRAGED : ERUPT_EVERY;
        for (Vec3 r : rings) {
            level.playSound(null, r.x, r.y, r.z, SoundEvents.EVOKER_FANGS_ATTACK, SoundSource.HOSTILE, 2f, 0.6f);
            level.sendParticles(ParticleTypes.CRIT, r.x, r.y + 0.8, r.z, 30, ERUPT_RADIUS * 0.5, 0.8, ERUPT_RADIUS * 0.5, 0.2);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, r.x, r.y + 0.3, r.z, 10, ERUPT_RADIUS * 0.5, 0.2, ERUPT_RADIUS * 0.5, 0.01);
        }
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - getY()) > 3) continue;
            boolean caught = false;
            for (Vec3 r : rings) caught |= DrownedBishop.Mth2.flatDistSq(p.position(), r) <= ERUPT_RADIUS * ERUPT_RADIUS;
            if (!caught) continue;
            if (strike(p, 0.9f)) {
                p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ROOTED_TICKS, 5));
                p.displayClientMessage(Component.literal("Roots hold you fast!").withStyle(ChatFormatting.DARK_PURPLE), true);
            }
        }
        rings.clear();
        if (eruptions % 3 == 0) {
            stun(TORN_TICKS);
            playSound(SoundEvents.RAVAGER_STUNNED, 3f, 0.6f);
            say(level, "Her roots tear loose! Strike now!", ChatFormatting.GOLD);
        }
    }

    // ------------------------------------------------------------------ thorn lash

    private void lashTick(ServerLevel level) {
        lashTimer++;
        Vec3 o = position();
        getLookControl().setLookAt(o.x + lashDir.x * 6, getEyeY(), o.z + lashDir.z * 6, 30f, 30f);
        if (lashTimer < LASH_WINDUP) {
            if (lashTimer % 3 == 0) {
                float half = (float) Math.acos(LASH_HALF_ANGLE_COS);
                Vec3 base = o.add(0, 0.2, 0);
                line(level, BLIGHT_MARK, base, base.add(lashDir.yRot(half).scale(LASH_RANGE)), 0.6);
                line(level, BLIGHT_MARK, base, base.add(lashDir.yRot(-half).scale(LASH_RANGE)), 0.6);
                for (int i = -4; i <= 4; i++) {
                    Vec3 e = base.add(lashDir.yRot(half * i / 4f).scale(LASH_RANGE));
                    level.sendParticles(BLIGHT_MARK, e.x, e.y, e.z, 1, 0, 0, 0, 0);
                }
            }
            return;
        }
        lashTimer = -1;
        lashCooldown = LASH_EVERY;
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 3f, 0.5f);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, o.x + lashDir.x * 3, o.y + 1.2, o.z + lashDir.z * 3, 6, 1.5, 0.3, 1.5, 0);
        for (ServerPlayer p : fighters(level)) {
            if (Math.abs(p.getY() - getY()) > 3) continue;
            if (!inCone(o, lashDir, p.position(), LASH_RANGE, LASH_HALF_ANGLE_COS)) continue;
            if (strike(p, 1.0f)) {
                throwFrom(p, o, 1.0);
                p.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
            }
        }
    }

    // ------------------------------------------------------------------ vine pull

    private void pullTick(ServerLevel level) {
        pullTimer++;
        ServerPlayer p = pullTarget == null ? null : level.getServer().getPlayerList().getPlayer(pullTarget);
        if (p == null || !p.isAlive() || p.level() != level) {
            pullTimer = -1;
            pullCooldown = 40;
            return;
        }
        getLookControl().setLookAt(p, 30f, 30f);
        if (pullTimer < PULL_WINDUP) {
            if (pullTimer % 4 == 0) line(level, ParticleTypes.COMPOSTER, position().add(0, 2, 0), p.position().add(0, 1, 0), 0.8);
            return;
        }
        pullTimer = -1;
        pullCooldown = PULL_EVERY;
        if (p.distanceTo(this) <= PULL_SAFE) {
            p.displayClientMessage(Component.literal("The vines whip past you.").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        haulIn(p);
        strike(p, 0.5f);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WOOD_BREAK, SoundSource.HOSTILE, 2f, 0.7f);
    }

    // ------------------------------------------------------------------ blight bloom

    private void bloomTick(ServerLevel level) {
        bloomTimer++;
        if (bloomTimer % 4 == 0) level.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR, getX(), getY() + 2.5, getZ(), 30, 4, 1.5, 4, 0);
        if (bloomTimer < BLOOM_WINDUP) return;
        bloomTimer = -1;
        regrown = 0f;
        int n = thornlingsFor(fighters(level).size());
        Vec3 c = position();
        for (int i = 0; i < n; i++) {
            Entity e = EntityType.byString(THORNLING).map(t -> t.create(level)).orElse(null);
            if (!(e instanceof Mob mob)) continue;
            double a = Math.PI * 2 * i / n + random.nextDouble() * 0.4;
            double x = c.x + Math.cos(a) * 6, z = c.z + Math.sin(a) * 6;
            mob.moveTo(x, c.y + 0.5, z, random.nextFloat() * 360f, 0f);
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.MOB_SUMMONED, null);
            for (String tag : getTags()) mob.addTag(tag); // the dungeon's run tags: cleaned up with the run, loot shared
            mob.setPersistenceRequired();
            if (level.addFreshEntity(mob)) {
                thornlings.add(mob.getUUID());
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, x, c.y + 0.8, z, 20, 0.5, 0.5, 0.5, 0.1);
                LivingEntity t = getTarget();
                if (t != null) mob.setTarget(t);
            }
        }
        if (!thornlings.isEmpty()) say(level, "Thornlings sprout and feed her. Cut them down!", ChatFormatting.GREEN);
    }

    /** Living thornlings feed her once a second; a sap line shows who is feeding. */
    private void tickThornlings(ServerLevel level) {
        if (thornlings.isEmpty()) return;
        thornlings.removeIf(id -> {
            Entity e = level.getEntity(id);
            return e == null || !e.isAlive();
        });
        if (thornlings.isEmpty()) {
            say(level, "The last thornling falls. She stops regrowing.", ChatFormatting.YELLOW);
            return;
        }
        if (tickCount % 20 != 0) return;
        float heal = regrow(getMaxHealth(), thornlings.size(), regrown);
        if (heal <= 0f) return;
        regrown += heal;
        heal(heal);
        for (UUID id : thornlings) {
            Entity e = level.getEntity(id);
            if (e != null) line(level, SAP_MARK, e.position().add(0, 0.8, 0), position().add(0, 2.5, 0), 0.9);
        }
    }

    /** Boot check: calls a bloom right now; returns how many thornlings came. */
    int testBloom(ServerLevel level) {
        bloomTimer = BLOOM_WINDUP - 1;
        bloomTick(level);
        return thornlings.size();
    }

    /** Boot check: the thornlings all fall. */
    void killThornlings(ServerLevel level) {
        for (UUID id : thornlings) {
            Entity e = level.getEntity(id);
            if (e != null) e.discard();
        }
    }

    int thornlingsAlive() {
        return thornlings.size();
    }

    // ------------------------------------------------------------------ misc

    private void say(ServerLevel level, String text, ChatFormatting color) {
        for (ServerPlayer p : fighters(level)) p.displayClientMessage(Component.literal(text).withStyle(color, ChatFormatting.BOLD), true);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) play("attack");
        return hit;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level() instanceof ServerLevel level) killThornlings(level);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Blooms", blooms);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        blooms = tag.getInt("Blooms");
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
    public float getVoicePitch() {
        return 0.6f;
    }
}
