package com.dominiontrademarketing.kingdomcore.enemy.ai;

import java.util.EnumSet;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Melee fighting for world enemies, in place of vanilla's zombie-style MeleeAttackGoal (walk straight in, hit on touch,
 * re-think once a second, stand still when the path fails).
 * <ul>
 * <li><b>Turns</b>: only {@link com.dominiontrademarketing.kingdomcore.rules.EnemyPower#ATTACKERS_PER_TARGET} enemies
 * swing at one target at a time ({@link AttackTokens}); the others circle about 4 blocks out, flank, and step in when a
 * spot frees up. Someone who backs into a waiting enemy still gets hit after a moment.</li>
 * <li><b>Wind-ups</b>: every swing has a short tell (glint, sound, GeckoLib swing) before it lands, so you can step back,
 * dodge or hit first. Heavies wind up longer. Quick fighters cut twice.</li>
 * <li><b>Chasing</b>: re-paths 5 times a second up close; when it makes no progress it hops and sidesteps, then leaps
 * (also up onto a short pillar), and gives up only if it can't see you for 8 seconds.</li>
 * </ul>
 * Draft numbers.
 */
public class SmartMeleeGoal extends Goal {
    /** Within this many blocks (edge to edge) an enemy without a turn circles instead of pushing in. */
    public static final double ENGAGE = 5.0;
    /** Extra reach a swing still lands at after its wind-up (step back further than this to make it miss). */
    public static final double LEEWAY = 0.6;
    public static final int RECOVER_TICKS = 18;
    public static final int COMBO_GAP = 5;
    /** A waiting enemy you stand right next to swings anyway after this long. */
    public static final int IMPATIENT_TICKS = 50;

    protected final PathfinderMob mob;
    private final double speed;
    private final boolean followUnseen;

    private LivingEntity target;
    private int repath;
    private int windUp = -1;
    private boolean heavy;
    private int comboLeft;
    private int recover;
    private int waiting;
    private float circleDir = 1;
    private int circleRepath;
    private Vec3 lastPos;
    private int progressTimer;
    private int stuckTicks;
    private int leapCooldown;
    private int unseenTicks;
    private int swings;

    public SmartMeleeGoal(PathfinderMob mob, double speed, boolean followUnseen) {
        this.mob = mob;
        this.speed = speed;
        this.followUnseen = followUnseen;
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    private static boolean valid(LivingEntity t, PathfinderMob mob) {
        if (t == null || !t.isAlive() || t.level() != mob.level()) return false;
        return !(t instanceof Player p) || (!p.isCreative() && !p.isSpectator());
    }

    @Override
    public boolean canUse() {
        return valid(mob.getTarget(), mob);
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity t = mob.getTarget();
        if (!valid(t, mob)) return false;
        double range = mob.getAttributeValue(Attributes.FOLLOW_RANGE) * 1.5;
        return mob.distanceToSqr(t) < range * range;
    }

    @Override
    public void start() {
        target = mob.getTarget();
        mob.setAggressive(true);
        repath = 0;
        windUp = -1;
        comboLeft = 0;
        waiting = 0;
        stuckTicks = 0;
        unseenTicks = 0;
        lastPos = null;
        circleDir = mob.getRandom().nextBoolean() ? 1 : -1;
        if (target != null) EnemyBrain.onEngage(mob, target);
    }

    @Override
    public void stop() {
        if (target != null) AttackTokens.release(mob, target);
        LivingEntity t = mob.getTarget();
        if (t instanceof Player p && (p.isCreative() || p.isSpectator())) mob.setTarget(null);
        target = null;
        windUp = -1;
        mob.setAggressive(false);
        mob.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    /** True while the tell before a swing is playing (tests, and for other goals that want to wait). */
    public boolean windingUp() {
        return windUp >= 0;
    }

    /** Swings made since this goal was created (tests). */
    public int swings() {
        return swings;
    }

    @Override
    public void tick() {
        LivingEntity t = mob.getTarget();
        if (t == null) return;
        if (t != target) {
            if (target != null) AttackTokens.release(mob, target);
            target = t;
        }
        long now = mob.level().getGameTime();
        mob.getLookControl().setLookAt(t, 30.0f, 30.0f);
        if (recover > 0) recover--;
        if (leapCooldown > 0) leapCooldown--;
        boolean sees = mob.getSensing().hasLineOfSight(t);
        unseenTicks = sees ? 0 : unseenTicks + 1;
        if (!followUnseen && unseenTicks > 160) {
            mob.setTarget(null);
            return;
        }

        if (windUp >= 0) {
            mob.getNavigation().stop();
            if (--windUp <= 0) strike(t, now);
            return;
        }

        double gap = edgeDistance(t);
        boolean inReach = inReach(t, 0);
        // Just swung: let a waiting enemy take the turn first (a lone enemy gets it back when it recovers).
        boolean turn = gap < ENGAGE && recover == 0 ? AttackTokens.tryTake(mob, t, now) : AttackTokens.holds(mob, t, now);

        if (gap < ENGAGE && !turn) {
            waiting++;
            if (inReach && sees && recover == 0 && waiting > IMPATIENT_TICKS) {
                startWindUp(false);
            } else {
                circle(t);
            }
            return;
        }
        waiting = 0;
        if (inReach && sees && recover == 0) {
            startWindUp(false);
            return;
        }
        chase(t, gap);
        checkStuck(t, gap, sees);
    }

    private void startWindUp(boolean followUp) {
        heavy = EnemyBrain.windUpTicks(mob) >= 12;
        windUp = followUp ? COMBO_GAP : EnemyBrain.windUpTicks(mob);
        if (!followUp) comboLeft = EnemyBrain.comboHits(mob) - 1;
        mob.getNavigation().stop();
        EnemyBrain.telegraph(mob, heavy && !followUp);
    }

    private void strike(LivingEntity t, long now) {
        windUp = -1;
        swings++;
        mob.swing(InteractionHand.MAIN_HAND);
        // a small step in with the swing
        if (mob.onGround()) {
            Vec3 d = new Vec3(t.getX() - mob.getX(), 0, t.getZ() - mob.getZ());
            if (d.lengthSqr() > 1.0E-4) {
                Vec3 v = d.normalize().scale(0.2);
                mob.setDeltaMovement(mob.getDeltaMovement().add(v.x, 0, v.z));
            }
        }
        if (inReach(t, LEEWAY) && mob.getSensing().hasLineOfSight(t)) mob.doHurtTarget(t);
        if (comboLeft > 0) {
            comboLeft--;
            startWindUp(true);
            return;
        }
        recover = RECOVER_TICKS;
        waiting = 0;
        // Give someone else a turn; if nobody is waiting, this one takes it straight back.
        AttackTokens.release(mob, t);
    }

    private void chase(LivingEntity t, double gap) {
        if (inReach(t, 0)) {
            mob.getNavigation().stop();
            return;
        }
        if (--repath <= 0) {
            repath = gap < 16 ? 4 : 10;
            if (!mob.getNavigation().moveTo(t, speed)) repath += 6;
        }
    }

    /** Waits for a turn: walks round the target about 4 blocks out, now and then switching sides. */
    private void circle(LivingEntity t) {
        if (mob.getRandom().nextInt(90) == 0) circleDir = -circleDir;
        if (--circleRepath > 0) return;
        circleRepath = 8;
        double angle = Math.atan2(mob.getZ() - t.getZ(), mob.getX() - t.getX()) + circleDir * 0.55;
        double radius = 3.5 + mob.getBbWidth() * 0.5 + t.getBbWidth() * 0.5;
        double x = t.getX() + Math.cos(angle) * radius;
        double z = t.getZ() + Math.sin(angle) * radius;
        if (!mob.getNavigation().moveTo(x, t.getY(), z, speed * 0.8)) {
            mob.getMoveControl().strafe(0.0f, circleDir * 0.5f);
        }
    }

    /** No progress for a second: hop and sidestep. Three seconds: leap at the target (up onto ledges too). */
    private void checkStuck(LivingEntity t, double gap, boolean sees) {
        if (++progressTimer < 20) return;
        progressTimer = 0;
        Vec3 pos = mob.position();
        boolean stuck = lastPos != null && gap > 1.5 && pos.distanceToSqr(lastPos) < 0.36;
        lastPos = pos;
        stuckTicks = stuck ? stuckTicks + 20 : 0;
        if (stuckTicks == 0) return;
        double dy = t.getY() - mob.getY();
        boolean above = dy > 1.4 && gap < 4;
        if ((stuckTicks >= 60 || above) && leapCooldown == 0 && gap < 14 && dy < 5 && EnemyBrain.leapAt(mob, t)) {
            leapCooldown = 60;
            stuckTicks = 0;
            repath = 0;
            return;
        }
        if (mob.onGround()) {
            mob.getJumpControl().jump();
            Vec3 d = new Vec3(t.getX() - mob.getX(), 0, t.getZ() - mob.getZ());
            if (d.lengthSqr() > 1.0E-4) {
                Vec3 side = new Vec3(-d.z, 0, d.x).normalize().scale((mob.getRandom().nextBoolean() ? 1 : -1) * 0.3);
                mob.setDeltaMovement(mob.getDeltaMovement().add(side.x, 0, side.z));
            }
        }
        repath = 0;
        if (stuckTicks >= 160 && !sees) mob.setTarget(null);
    }

    /** Horizontal distance between the two bodies' edges. */
    private double edgeDistance(LivingEntity t) {
        double dx = t.getX() - mob.getX(), dz = t.getZ() - mob.getZ();
        return Math.max(0, Math.sqrt(dx * dx + dz * dz) - mob.getBbWidth() * 0.5 - t.getBbWidth() * 0.5);
    }

    /** In swinging range (with {@code extra} blocks of leeway) and roughly level with the target. */
    private boolean inReach(LivingEntity t, double extra) {
        double reach = 1.25 + mob.getBbWidth() * 0.15 + extra;
        if (edgeDistance(t) > reach) return false;
        return t.getY() < mob.getY() + mob.getBbHeight() + 0.8 && t.getY() + t.getBbHeight() > mob.getY() - 0.8;
    }
}
