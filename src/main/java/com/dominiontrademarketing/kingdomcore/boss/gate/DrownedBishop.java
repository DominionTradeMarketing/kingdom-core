package com.dominiontrademarketing.kingdomcore.boss.gate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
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
 * Act 2 boss 9: the Drowned Bishop of the Sunken Cathedral (ready Lv 48). A bloated priest risen with the tide, a
 * bronze bell in one hand and an anchor on a chain in the other. Draft moves (endgame Draft doc):
 * <ul>
 * <li><b>Bell toll</b>: he lifts the bell (1.5 s, a ring of bubbles marks it), then a wave rolls out across the floor.
 * Jump it as it passes. Every third toll cracks the bell and he reels for {@link #REEL_TICKS} (double damage).</li>
 * <li><b>Anchor hook</b> (no kiting): someone far away gets a chain line drawn to them for 0.9 s, then is hauled in to
 * his feet and slowed, with a bell toll right behind it, unless they close the gap first.</li>
 * <li><b>The tide</b> at 66% and 33% health: he calls drowned servants and is warded (30% damage) until they fall
 * or 20 s pass.</li>
 * <li>Below 25%: tolls come faster and the wave rolls quicker.</li>
 * </ul>
 */
public class DrownedBishop extends GateBoss {
    public static final int TOLL_WINDUP = 30, TOLL_EVERY = 120, TOLL_EVERY_ENRAGED = 80, REEL_TICKS = 70;
    public static final double WAVE_MAX = 18, WAVE_SPEED = 0.55, WAVE_SPEED_ENRAGED = 0.75;
    // Pace (person 2026-12-19, a friend's fight: "too slow... could've just stayed at range and shot at him to win"):
    // he walks faster, the anchor comes twice as often, hauls its target all the way in and holds them there.
    public static final int HOOK_WINDUP = 18, HOOK_EVERY = 70, HOOK_SLOW_TICKS = 60;
    public static final double HOOK_FROM = 10, HOOK_SAFE = 7;
    public static final int TIDE_WINDUP = 40, TIDE_WARD = 400;
    public static final List<String> TIDE_SERVANTS = List.of("kingdom_core:carrion_ghoul", "kingdom_core:mire_grabber");

    private int tollCooldown = 100;
    private int tolls;
    private int tollTimer = -1;
    private double wave = -1;
    private final Set<UUID> waveHit = new HashSet<>();
    private int hookCooldown = 80;
    private int hookTimer = -1;
    @Nullable private UUID hookTarget;
    private int tideTimer = -1;
    private int tidesCalled;
    private final List<UUID> servants = new ArrayList<>();

    public DrownedBishop(EntityType<? extends Monster> type, Level level) {
        super(type, level, BossEvent.BossBarColor.BLUE);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return gateAttributes(13, 0.31);
    }

    @Override
    protected float designHealth() {
        return 2400;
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
        return List.of("attack", "toll", "hook", "summon");
    }

    private boolean busy() {
        return tollTimer >= 0 || hookTimer >= 0 || tideTimer >= 0;
    }

    public boolean enraged() {
        return getHealth() < getMaxHealth() * 0.25f;
    }

    /** Health share at which the n-th tide comes (0-based), or 0 when there are no more. */
    public static float tideAt(int called) {
        return called == 0 ? 0.66f : called == 1 ? 0.33f : 0f;
    }

    @Override
    protected void fightTick(ServerLevel level, @Nullable LivingEntity target) {
        if (busy()) getNavigation().stop();
        tickWave(level);
        if (warded()) {
            if (tickCount % 4 == 0) level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP, getX(), getY() + 1, getZ(), 6, 0.8, 1.2, 0.8, 0.05);
            servants.removeIf(id -> {
                Entity e = level.getEntity(id);
                return e == null || !e.isAlive();
            });
            if (servants.isEmpty()) {
                ward(0);
                say(level, "His servants fall. The Bishop's ward breaks!", ChatFormatting.AQUA);
                playSound(SoundEvents.GLASS_BREAK, 2f, 0.6f);
            }
        }
        if (tollCooldown > 0) tollCooldown--;
        if (hookCooldown > 0) hookCooldown--;

        if (tideTimer >= 0) {
            tideTick(level);
            return;
        }
        if (tollTimer >= 0) {
            tollTick(level);
            return;
        }
        if (hookTimer >= 0) {
            hookTick(level);
            return;
        }
        if (target == null) return;
        float share = getHealth() / getMaxHealth();
        float next = tideAt(tidesCalled);
        if (next > 0 && share <= next) {
            tidesCalled++;
            tideTimer = 0;
            play("summon");
            playSound(SoundEvents.ELDER_GUARDIAN_CURSE, 2f, 0.8f);
            say(level, "The Drowned Bishop calls the tide!", ChatFormatting.DARK_AQUA);
            return;
        }
        if (tollCooldown == 0) {
            tollTimer = 0;
            play("toll");
            playSound(SoundEvents.BELL_RESONATE, 2.5f, 0.6f);
            return;
        }
        if (hookCooldown == 0) {
            ServerPlayer far = farthest(level);
            if (far != null) {
                hookTarget = far.getUUID();
                hookTimer = 0;
                play("hook");
                playSound(SoundEvents.CHAIN_PLACE, 2f, 0.5f);
                far.displayClientMessage(Component.literal("The Bishop's anchor is coming for you! Get close!").withStyle(ChatFormatting.RED), true);
            } else {
                hookCooldown = 20;
            }
        }
    }

    // ------------------------------------------------------------------ bell toll

    private void tollTick(ServerLevel level) {
        tollTimer++;
        if (tollTimer < TOLL_WINDUP) {
            // Telegraph: a tightening ring of bubbles at his feet and a rising hum.
            if (tollTimer % 3 == 0) ring(level, ParticleTypes.BUBBLE_POP, position(), 3.0 - tollTimer * 0.06, getY() + 0.2);
            return;
        }
        tollTimer = -1;
        tolls++;
        tollCooldown = enraged() ? TOLL_EVERY_ENRAGED : TOLL_EVERY;
        wave = 1.5;
        waveHit.clear();
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.BELL_BLOCK, SoundSource.HOSTILE, 4f, 0.5f);
        for (ServerPlayer p : fighters(level)) {
            p.displayClientMessage(Component.literal("The bell tolls! Jump the wave!").withStyle(ChatFormatting.AQUA), true);
        }
    }

    /** Whether someone this far from him (flat) is where the wave front is now. */
    public static boolean onWaveFront(double distance, double wave) {
        return distance >= wave - 0.8 && distance < wave + 0.3;
    }

    private void tickWave(ServerLevel level) {
        if (wave < 0) return;
        double speed = enraged() ? WAVE_SPEED_ENRAGED : WAVE_SPEED;
        ring(level, ParticleTypes.SPLASH, position(), wave, getY() + 0.15);
        if (tickCount % 2 == 0) ring(level, ParticleTypes.BUBBLE_POP, position(), wave, getY() + 0.6);
        for (ServerPlayer p : fighters(level)) {
            if (waveHit.contains(p.getUUID()) || Math.abs(p.getY() - getY()) > 2.5) continue;
            double d = Math.sqrt(Mth2.flatDistSq(p.position(), position()));
            if (onWaveFront(d, wave) && p.onGround()) {
                waveHit.add(p.getUUID());
                if (strike(p, 0.9f)) throwFrom(p, position(), 1.1);
            }
        }
        wave += speed;
        if (wave > WAVE_MAX) {
            wave = -1;
            if (tolls % 3 == 0) {
                stun(REEL_TICKS);
                playSound(SoundEvents.ANVIL_LAND, 1.5f, 0.6f);
                say(level, "The bell cracks! The Bishop reels: strike now!", ChatFormatting.GOLD);
            }
        }
    }

    // ------------------------------------------------------------------ anchor hook

    @Nullable
    private ServerPlayer farthest(ServerLevel level) {
        ServerPlayer best = null;
        double bestD = HOOK_FROM * HOOK_FROM;
        for (ServerPlayer p : fighters(level)) {
            double d = p.distanceToSqr(this);
            if (d > bestD && hasLineOfSight(p)) {
                best = p;
                bestD = d;
            }
        }
        return best;
    }

    private void hookTick(ServerLevel level) {
        hookTimer++;
        ServerPlayer p = hookTarget == null ? null : level.getServer().getPlayerList().getPlayer(hookTarget);
        if (p == null || !p.isAlive() || p.level() != level) {
            hookTimer = -1;
            hookCooldown = 40;
            return;
        }
        getLookControl().setLookAt(p, 30f, 30f);
        if (hookTimer < HOOK_WINDUP) {
            if (hookTimer % 4 == 0) line(level, ParticleTypes.CRIT, position().add(0, 1.5, 0), p.position().add(0, 1, 0), 0.8);
            return;
        }
        hookTimer = -1;
        hookCooldown = HOOK_EVERY;
        double d = p.distanceTo(this);
        if (d <= HOOK_SAFE) {
            p.displayClientMessage(Component.literal("The anchor misses.").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Vec3 pull = position().subtract(p.position()).multiply(1, 0, 1).normalize().scale(Math.min(3.4, d * 0.2));
        p.setDeltaMovement(pull.x, 0.5, pull.z);
        p.hurtMarked = true;
        strike(p, 0.45f);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, HOOK_SLOW_TICKS, 2));
        // Hauled in, then the bell: no walking straight back out.
        tollCooldown = Math.min(tollCooldown, 15);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.CHAIN_BREAK, SoundSource.HOSTILE, 2f, 0.6f);
    }

    // ------------------------------------------------------------------ the tide

    /** How many servants a tide brings for this many fighters. */
    public static int servantsFor(int fighters) {
        return 2 + Math.max(1, fighters);
    }

    private void tideTick(ServerLevel level) {
        tideTimer++;
        if (tideTimer % 4 == 0) level.sendParticles(ParticleTypes.SPLASH, getX(), getY() + 0.5, getZ(), 40, 6, 0.2, 6, 0.2);
        if (tideTimer < TIDE_WINDUP) return;
        tideTimer = -1;
        int n = servantsFor(fighters(level).size());
        Vec3 c = home() != null ? Vec3.atBottomCenterOf(home()) : position();
        for (int i = 0; i < n; i++) {
            String id = TIDE_SERVANTS.get(i % TIDE_SERVANTS.size());
            Entity e = EntityType.byString(id).map(t -> t.create(level)).orElse(null);
            if (!(e instanceof Mob mob)) continue;
            double a = Math.PI * 2 * i / n + random.nextDouble() * 0.4;
            double x = c.x + Math.cos(a) * 10, z = c.z + Math.sin(a) * 10;
            mob.moveTo(x, c.y + 0.5, z, random.nextFloat() * 360f, 0f);
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.MOB_SUMMONED, null);
            for (String tag : getTags()) mob.addTag(tag); // the dungeon's run tags: cleaned up with the run, loot shared
            mob.setPersistenceRequired();
            if (level.addFreshEntity(mob)) {
                servants.add(mob.getUUID());
                level.sendParticles(ParticleTypes.SPLASH, x, c.y + 0.5, z, 30, 0.5, 0.5, 0.5, 0.2);
                LivingEntity t = getTarget();
                if (t != null) mob.setTarget(t);
            }
        }
        if (!servants.isEmpty()) {
            ward(TIDE_WARD);
            say(level, "Drowned rise from the water. Kill them to break his ward!", ChatFormatting.DARK_AQUA);
        }
    }

    /** Boot check: calls a tide right now; returns how many servants came. */
    int testTide(ServerLevel level) {
        tideTimer = TIDE_WINDUP - 1;
        tideTick(level);
        return servants.size();
    }

    /** Boot check: the servants all fall. */
    void killServants(ServerLevel level) {
        for (UUID id : servants) {
            Entity e = level.getEntity(id);
            if (e != null) e.discard();
        }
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
    public void die(net.minecraft.world.damagesource.DamageSource source) {
        super.die(source);
        if (level() instanceof ServerLevel level) {
            for (UUID id : servants) {
                Entity e = level.getEntity(id);
                if (e != null) e.discard();
            }
        }
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.DROWNED_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(net.minecraft.world.damagesource.DamageSource source) {
        return SoundEvents.DROWNED_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ELDER_GUARDIAN_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 0.6f;
    }

    /** Small math helper shared by the gate bosses. */
    static final class Mth2 {
        private Mth2() {}

        static double flatDistSq(Vec3 a, Vec3 b) {
            double dx = a.x - b.x, dz = a.z - b.z;
            return dx * dx + dz * dz;
        }
    }
}
