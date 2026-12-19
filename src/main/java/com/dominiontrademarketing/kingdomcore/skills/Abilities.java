package com.dominiontrademarketing.kingdomcore.skills;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;

/** Shared helpers for skills: who counts as an enemy, aiming, damage, and delayed effects. */
public final class Abilities {
    /** Tag on projectiles made by skills, so they never hurt players, companions or NPCs. */
    public static final String SKILL_PROJECTILE = "kingdom_core_skill";

    private static final List<Task> TASKS = new ArrayList<>();
    /** Set while a skill is dealing damage, so damage passives can tell skill hits from normal hits. */
    private static int skillHitDepth = 0;
    /** The skill being used right now (its id, such as "ground_slam"), also while its delayed effects run. For combos. */
    @Nullable
    private static String currentSkill = null;

    private record Task(long runAt, Runnable run, @Nullable String skill) {}

    private Abilities() {}

    // ------------------------------------------------------------ who

    /** Hostile or neutral mobs. Never players, tame pets, companions or NPCs. */
    public static boolean isEnemy(Entity target, Player attacker) {
        if (target instanceof PartEntity<?> part) target = part.getParent();
        if (!(target instanceof LivingEntity living) || target == attacker || !living.isAlive() || target instanceof Player) return false;
        if (target instanceof CompanionEntity) return false;
        if (target instanceof TamableAnimal pet && pet.isTame()) return false;
        if (NpcManager.isNpc(target)) return false;
        return target instanceof Mob;
    }

    /** Like {@link #isEnemy} for a creature that just died (isEnemy skips the dead): a mob, not a pet, companion or NPC. */
    public static boolean wasEnemy(Entity dead) {
        if (dead instanceof PartEntity<?> part) dead = part.getParent();
        if (dead instanceof Player || dead instanceof CompanionEntity || NpcManager.isNpc(dead)) return false;
        if (dead instanceof TamableAnimal pet && pet.isTame()) return false;
        return dead instanceof Mob;
    }

    /** Players (not spectators) and companions. */
    public static boolean isAlly(Entity e) {
        return e.isAlive() && (e instanceof Player p && !p.isSpectator() || e instanceof CompanionEntity);
    }

    public static List<LivingEntity> enemiesNear(ServerPlayer player, Vec3 center, double radius) {
        AABB box = new AABB(center, center).inflate(radius);
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class, box,
                e -> isEnemy(e, player) && e.position().distanceTo(center) <= radius + e.getBbWidth() / 2);
    }

    public static List<LivingEntity> alliesNear(ServerPlayer player, Vec3 center, double radius) {
        AABB box = new AABB(center, center).inflate(radius);
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class, box,
                e -> isAlly(e) && e.position().distanceTo(center) <= radius);
    }

    /** Enemies within {@code range} in front of the player (within about 70 degrees of where they look). */
    public static List<LivingEntity> enemiesInFront(ServerPlayer player, double range, double minDot) {
        Vec3 look = flatLook(player);
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : enemiesNear(player, player.position(), range)) {
            Vec3 to = e.position().subtract(player.position());
            Vec3 flat = new Vec3(to.x, 0, to.z);
            if (flat.lengthSqr() < 0.25 || flat.normalize().dot(look) >= minDot) out.add(e);
        }
        return out;
    }

    // ------------------------------------------------------------ aim

    private static final java.util.Map<UUID, Integer> MOVE_INPUT = new java.util.concurrent.ConcurrentHashMap<>();

    /** The movement keys the client held when it pressed a skill key (bits from KingdomActionPayload). */
    public static void setMoveInput(Player player, int input) {
        MOVE_INPUT.put(player.getUUID(), input);
    }

    /**
     * The flat direction the player was steering when they pressed the skill key, in world space
     * (W forward, S back, A left, D right, diagonals allowed), or {@code fallback} when no movement key was held.
     */
    public static Vec3 moveDirection(Player player, Vec3 fallback) {
        int in = MOVE_INPUT.getOrDefault(player.getUUID(), 0);
        return moveDirection(player.getYRot(), in, fallback);
    }

    /** Pure maths for {@link #moveDirection(Player, Vec3)}, same formula as vanilla's input vector. */
    public static Vec3 moveDirection(float yRot, int in, Vec3 fallback) {
        double forward = ((in & 1) != 0 ? 1 : 0) - ((in & 2) != 0 ? 1 : 0);
        double strafe = ((in & 4) != 0 ? 1 : 0) - ((in & 8) != 0 ? 1 : 0);
        if (forward == 0 && strafe == 0) return fallback;
        double rad = Math.toRadians(yRot);
        double sin = Math.sin(rad), cos = Math.cos(rad);
        Vec3 dir = new Vec3(strafe * cos - forward * sin, 0, forward * cos + strafe * sin);
        return dir.normalize();
    }

    public static Vec3 flatLook(Player player) {
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1.0E-4) flat = Vec3.directionFromRotation(0, player.getYRot());
        return flat.normalize();
    }

    /** The enemy the player is looking at, within range and not behind a wall. */
    @Nullable
    public static LivingEntity lookTarget(ServerPlayer player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getViewVector(1f);
        Vec3 end = eye.add(dir.scale(range));
        BlockHitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
        AABB box = player.getBoundingBox().expandTowards(dir.scale(range)).inflate(1.5);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, box,
                e -> isEnemy(e, player), eye.distanceToSqr(end));
        if (hit == null) return null;
        Entity e = hit.getEntity();
        if (e instanceof PartEntity<?> part) e = part.getParent();
        return e instanceof LivingEntity living ? living : null;
    }

    /** Aim help for spells and bolts: how far off the crosshair (degrees) an enemy may be and still be picked. Draft. */
    public static final double ASSIST_DEGREES = 10;

    /**
     * The enemy the player is looking at, or else the one nearest the crosshair within {@link #ASSIST_DEGREES}, in
     * range and in sight (aim help, person 2026-12-19: "make the aiming easier").
     */
    @Nullable
    public static LivingEntity assistTarget(ServerPlayer player, double range) {
        LivingEntity direct = lookTarget(player, range);
        if (direct != null) return direct;
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getViewVector(1f);
        double bestCos = Math.cos(Math.toRadians(ASSIST_DEGREES));
        LivingEntity best = null;
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range),
                e -> e.isAlive() && isEnemy(e, player))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double dist = to.length();
            if (dist < 0.5 || dist > range) continue;
            double cos = to.scale(1 / dist).dot(dir);
            if (cos > bestCos && player.hasLineOfSight(e)) {
                bestCos = cos;
                best = e;
            }
        }
        return best;
    }

    /** The point the player is looking at: the first block hit, or the end of the range. */
    public static Vec3 lookPoint(ServerPlayer player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1f).scale(range));
        BlockHitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return block.getType() != HitResult.Type.MISS ? block.getLocation() : end;
    }

    /**
     * Where a ground-aimed skill (Arrow Rain, Meteor, Blizzard) lands. The enemy being looked at, or else the one
     * nearest the crosshair (aim help, {@link #assistTarget}), wins, so aiming near a mob never sends the skill to
     * the hill behind it. Otherwise it is the looked-at spot moved off the wall or
     * ceiling that was hit and dropped onto the floor below, so the skill always lands where enemies can stand.
     */
    public static Vec3 groundTarget(ServerPlayer player, double range) {
        LivingEntity enemy = assistTarget(player, range);
        if (enemy != null) return enemy.position();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1f).scale(range));
        BlockHitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 at = end;
        if (block.getType() != HitResult.Type.MISS) {
            at = block.getLocation();
            if (block.getDirection() == net.minecraft.core.Direction.UP) return at;
            var n = block.getDirection().getNormal();
            at = at.add(n.getX() * 0.6, n.getY() * 0.6, n.getZ() * 0.6);
        }
        return floorBelow(player.serverLevel(), at, 24);
    }

    /** The top of the first block under {@code at}, within {@code max} blocks, or {@code at} itself over a deeper drop. */
    public static Vec3 floorBelow(ServerLevel level, Vec3 at, double max) {
        BlockHitResult down = level.clip(new ClipContext(at, at.subtract(0, max, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty()));
        return down.getType() != HitResult.Type.MISS ? down.getLocation() : at;
    }

    /** Free height above {@code at} before a ceiling, up to {@code max}. 0 when {@code at} is inside a block. */
    public static double headroom(ServerLevel level, Vec3 at, double max) {
        BlockHitResult up = level.clip(new ClipContext(at, at.add(0, max, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty()));
        return up.getType() != HitResult.Type.MISS ? Math.max(0, up.getLocation().y - at.y) : max;
    }

    /** How far the player's line of sight runs before a block stops it, up to {@code range}. */
    public static double sightReach(ServerPlayer player, double range) {
        return sightReach(player, player.getViewVector(1f), range);
    }

    /** How far a line from the player's eye along {@code dir} runs before a block stops it, up to {@code range}. */
    public static double sightReach(ServerPlayer player, Vec3 dir, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(dir.normalize().scale(range));
        BlockHitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return block.getType() != HitResult.Type.MISS ? block.getLocation().distanceTo(eye) : range;
    }

    /**
     * The points a ground wave passes, one block apart, starting one block ahead of {@code start}. It climbs steps of
     * one block, drops down ledges of up to 3, and stops at a wall, so a shockwave follows slopes and stairs.
     */
    public static List<Vec3> groundPath(ServerLevel level, Vec3 start, Vec3 dir, int steps) {
        List<Vec3> out = new ArrayList<>();
        var ctx = net.minecraft.world.phys.shapes.CollisionContext.empty();
        Vec3 at = start;
        for (int i = 0; i < steps; i++) {
            Vec3 next = at.add(dir);
            Vec3 chest = at.add(0, 1.3, 0);
            if (level.clip(new ClipContext(chest, next.add(0, 1.3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx)).getType() != HitResult.Type.MISS) break;
            BlockHitResult floor = level.clip(new ClipContext(next.add(0, 1.3, 0), next.subtract(0, 3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx));
            at = floor.getType() != HitResult.Type.MISS ? floor.getLocation() : next;
            out.add(at);
        }
        return out;
    }

    /** True if {@code attacker} is behind {@code target} (relative to where the target faces). */
    public static boolean isBehind(Entity attacker, LivingEntity target) {
        Vec3 facing = Vec3.directionFromRotation(0, target.getYHeadRot());
        Vec3 toAttacker = attacker.position().subtract(target.position());
        Vec3 flat = new Vec3(toAttacker.x, 0, toAttacker.z);
        return flat.lengthSqr() > 1.0E-4 && flat.normalize().dot(facing) < -0.3;
    }

    // ------------------------------------------------------------ effects

    /** Damages an enemy as a skill hit, so skill passives (Bloodlust, Arcane Mastery and so on) apply. */
    public static boolean hit(ServerPlayer player, LivingEntity target, float amount) {
        skillHitDepth++;
        try {
            var source = player.damageSources().playerAttack(player);
            // Bosses that only take damage through their parts (the Hydra) get the hit on the right part.
            Boolean routed = com.dominiontrademarketing.kingdomcore.boss.BossParts.route(player, target, source, amount);
            return routed != null ? routed : target.hurt(source, amount);
        } finally {
            skillHitDepth--;
        }
    }

    public static boolean isSkillHit() {
        return skillHitDepth > 0;
    }

    /** Runs a skill with {@link #currentSkill()} set to its id, so its hits (now or later) can be told apart for combos. */
    public static boolean asSkill(@Nullable String skillId, java.util.function.BooleanSupplier run) {
        String before = currentSkill;
        currentSkill = skillId;
        try {
            return run.getAsBoolean();
        } finally {
            currentSkill = before;
        }
    }

    /** The id of the skill dealing damage right now, or null for normal hits. */
    @Nullable
    public static String currentSkill() {
        return skillHitDepth > 0 ? currentSkill : null;
    }

    public static void particles(ServerLevel level, ParticleOptions type, Vec3 at, int count, double spread, double speed) {
        level.sendParticles(type, at.x, at.y, at.z, count, spread, spread, spread, speed);
    }

    /** Particles along a line, for beams and trails. */
    public static void line(ServerLevel level, ParticleOptions type, Vec3 from, Vec3 to, double step) {
        Vec3 d = to.subtract(from);
        double len = d.length();
        if (len < 1.0E-3) return;
        Vec3 unit = d.scale(1 / len);
        for (double t = 0; t <= len; t += step) {
            Vec3 p = from.add(unit.scale(t));
            level.sendParticles(type, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    /** Particles around a flat circle. */
    public static void ring(ServerLevel level, ParticleOptions type, Vec3 center, double radius, int points) {
        for (int i = 0; i < points; i++) {
            double a = i * 2 * Math.PI / points;
            level.sendParticles(type, center.x + Math.cos(a) * radius, center.y + 0.2, center.z + Math.sin(a) * radius, 1, 0, 0, 0, 0);
        }
    }

    /** True if {@code target} carries a live Death Mark placed by {@code attacker}. */
    public static boolean markedBy(LivingEntity target, ServerPlayer attacker) {
        return AssassinSkills.markedBy(target, attacker);
    }

    /**
     * The player's melee damage for skill formulas: their attack damage, and for a Werewolf in wolf form with empty
     * paws, the claws (the best weapon they carry). So Warrior skills a Werewolf keeps still hit hard as a wolf.
     */
    public static float weaponDamage(ServerPlayer p) {
        float d = (float) p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        if (com.dominiontrademarketing.kingdomcore.curse.Curses.inWolfForm(p) && p.getMainHandItem().isEmpty()
                && com.dominiontrademarketing.kingdomcore.curse.Curses.masters(p)) {
            d += 3f + com.dominiontrademarketing.kingdomcore.curse.Curses.clawBonus(p);
        }
        return d;
    }

    public static boolean hasPassive(ServerPlayer player, String classId, String skillId) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        return r.has(classId, skillId);
    }

    // ------------------------------------------------------------ timing

    /** Runs {@code run} after {@code ticks} server ticks. */
    public static void later(MinecraftServer server, int ticks, Runnable run) {
        TASKS.add(new Task(server.getTickCount() + ticks, run, currentSkill));
    }

    /** Runs {@code run} {@code times} times, {@code every} ticks apart, starting now. */
    public static void repeat(MinecraftServer server, int times, int every, Runnable run) {
        for (int i = 0; i < times; i++) later(server, i * every, run);
    }

    public static void tick(MinecraftServer server) {
        if (TASKS.isEmpty()) return;
        long now = server.getTickCount();
        List<Task> due = new ArrayList<>();
        Iterator<Task> it = TASKS.iterator();
        while (it.hasNext()) {
            Task t = it.next();
            if (t.runAt() <= now) {
                due.add(t);
                it.remove();
            }
        }
        for (Task t : due) {
            try {
                asSkill(t.skill(), () -> {
                    t.run().run();
                    return true;
                });
            } catch (RuntimeException e) {
                com.dominiontrademarketing.kingdomcore.KingdomCore.LOGGER.error("Skill effect failed", e);
            }
        }
    }

    public static void reset() {
        TASKS.clear();
    }

    /** Small per-player timers for skills that last a while (marks, links, buffs). Keyed by name then player. */
    public static final class Timers {
        private static final Map<String, Map<UUID, Long>> UNTIL = new HashMap<>();

        private Timers() {}

        public static void set(String name, UUID id, long until) {
            UNTIL.computeIfAbsent(name, k -> new HashMap<>()).put(id, until);
        }

        public static boolean active(String name, UUID id, long now) {
            Long until = UNTIL.getOrDefault(name, Map.of()).get(id);
            return until != null && now < until;
        }

        /** The server tick this timer runs to, or null if it was never set (it may be over). */
        @Nullable
        public static Long until(String name, UUID id) {
            return UNTIL.getOrDefault(name, Map.of()).get(id);
        }

        public static void clear(String name, UUID id) {
            Map<UUID, Long> m = UNTIL.get(name);
            if (m != null) m.remove(id);
        }

        public static void reset() {
            UNTIL.clear();
        }
    }
}
