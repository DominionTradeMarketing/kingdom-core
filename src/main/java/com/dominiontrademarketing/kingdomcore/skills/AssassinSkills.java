package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Assassin: burst and mobility. Numbers are Draft. */
final class AssassinSkills {
    /** Hits left on Poison Blade, per player. */
    static final Map<UUID, Integer> POISON_HITS = new HashMap<>();
    /** Death Mark: marked target to the assassin who marked it. Expiry is in {@link Abilities.Timers} under "death_mark". */
    static final Map<UUID, UUID> MARKED_BY = new HashMap<>();

    private AssassinSkills() {}

    static void register() {
        SkillRegistry.register("assassin:backstab", AssassinSkills::backstab);
        SkillRegistry.register("assassin:shadow_step", AssassinSkills::shadowStep);
        SkillRegistry.register("assassin:smoke_bomb", AssassinSkills::smokeBomb);
        SkillRegistry.register("assassin:poison_blade", AssassinSkills::poisonBlade);
        SkillRegistry.register("assassin:execute", AssassinSkills::execute);
        SkillRegistry.register("assassin:fan_of_knives", AssassinSkills::fanOfKnives);
        SkillRegistry.register("assassin:death_mark", AssassinSkills::deathMark);
    }

    private static float weapon(ServerPlayer p) {
        return Abilities.weaponDamage(p);
    }

    private static LivingEntity nearestInFront(ServerPlayer p, double range) {
        LivingEntity best = Abilities.lookTarget(p, range);
        if (best != null) return best;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity e : Abilities.enemiesInFront(p, range, 0.5)) {
            double d = e.distanceToSqr(p);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    private static boolean backstab(ServerPlayer p) {
        LivingEntity t = nearestInFront(p, 3.5);
        if (t == null) return Skills.noTarget(p);
        boolean behind = Abilities.isBehind(p, t);
        float dmg = (4f + weapon(p)) * (behind ? 2.5f : 1f);
        Abilities.hit(p, t, dmg);
        ServerLevel level = p.serverLevel();
        level.sendParticles(behind ? ParticleTypes.DAMAGE_INDICATOR : ParticleTypes.CRIT, t.getX(), t.getY(0.6), t.getZ(), behind ? 12 : 6, 0.3, 0.3, 0.3, 0.1);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1f, behind ? 0.7f : 1.1f);
        return true;
    }

    static boolean shadowStep(ServerPlayer p) {
        LivingEntity t = Abilities.assistTarget(p, 16);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Vec3 dest = stepSpot(p, level, t);
        if (dest == null) {
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("No room to step there"), true);
            return false;
        }
        Vec3 from = p.position();
        Vec3 look = t.position().subtract(dest);
        float yaw = look.horizontalDistanceSqr() < 1.0E-4 ? t.getYHeadRot() : (float) (net.minecraft.util.Mth.atan2(look.z, look.x) * 180 / Math.PI) - 90f;
        level.sendParticles(ParticleTypes.LARGE_SMOKE, from.x, from.y + 1, from.z, 20, 0.3, 0.5, 0.3, 0.02);
        p.teleportTo(level, dest.x, dest.y, dest.z, yaw, p.getXRot());
        p.fallDistance = 0;
        level.sendParticles(ParticleTypes.PORTAL, dest.x, dest.y + 1, dest.z, 30, 0.3, 0.5, 0.3, 0.3);
        level.playSound(null, dest.x, dest.y, dest.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.3f);
        return true;
    }

    /**
     * Where Shadow Step puts you: behind the target if you fit there, else the nearest free side, else the target's own
     * spot. Never inside a wall or ceiling, never through a wall from the target, never over a drop. Null if nothing fits.
     */
    @javax.annotation.Nullable
    static Vec3 stepSpot(ServerPlayer p, ServerLevel level, LivingEntity t) {
        Vec3 facing = Vec3.directionFromRotation(0, t.getYHeadRot());
        double reach = t.getBbWidth() / 2 + 1.0;
        Vec3 chest = t.position().add(0, Math.min(1.0, t.getBbHeight() * 0.5), 0);
        var ctx = net.minecraft.world.phys.shapes.CollisionContext.empty();
        for (float turn : new float[] {180, 135, 225, 90, 270, 45, 315, 0}) {
            Vec3 spot = t.position().add(facing.yRot((float) Math.toRadians(turn)).scale(reach));
            if (!level.noCollision(p, p.getBoundingBox().move(spot.subtract(p.position())))) continue;
            Vec3 mid = new Vec3(spot.x, chest.y, spot.z);
            if (level.clip(new net.minecraft.world.level.ClipContext(chest, mid, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, ctx)).getType() != net.minecraft.world.phys.HitResult.Type.MISS) continue;
            Vec3 floor = Abilities.floorBelow(level, spot.add(0, 0.2, 0), 4);
            if (floor.y >= spot.y + 0.19) continue; // nothing to stand on within 4 blocks
            return spot;
        }
        Vec3 onTop = t.position();
        return level.noCollision(p, p.getBoundingBox().move(onTop.subtract(p.position()))) ? onTop : null;
    }

    private static boolean smokeBomb(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 100, 0, false, false));
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 6)) {
            t.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 80, 0), p);
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 1), p);
            if (t instanceof Mob mob && mob.getTarget() == p) mob.setTarget(null);
        }
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, p.getX(), p.getY() + 0.5, p.getZ(), 60, 2.0, 0.8, 2.0, 0.02);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1f, 0.6f);
        return true;
    }

    private static boolean poisonBlade(ServerPlayer p) {
        POISON_HITS.put(p.getUUID(), 5);
        p.serverLevel().sendParticles(ParticleTypes.ITEM_SLIME, p.getX(), p.getY(1.0), p.getZ(), 15, 0.4, 0.3, 0.4, 0.05);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BREWING_STAND_BREW, SoundSource.PLAYERS, 1f, 1.4f);
        return true;
    }

    private static boolean execute(ServerPlayer p) {
        LivingEntity t = nearestInFront(p, 4);
        if (t == null) return Skills.noTarget(p);
        boolean low = t.getHealth() < t.getMaxHealth() * 0.3f;
        Abilities.hit(p, t, low ? 30f : 6f + weapon(p));
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, t.getX(), t.getY(0.6), t.getZ(), low ? 20 : 6, 0.3, 0.4, 0.3, 0.2);
        level.playSound(null, t.getX(), t.getY(), t.getZ(), low ? SoundEvents.WITHER_BREAK_BLOCK : SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, low ? 0.6f : 1f, 1.2f);
        return true;
    }

    private static boolean fanOfKnives(ServerPlayer p) {
        Vec3 look = Abilities.flatLook(p);
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesInFront(p, 8, 0.5)) {
            Abilities.hit(p, t, 5f);
            Abilities.line(level, ParticleTypes.CRIT, p.getEyePosition().subtract(0, 0.3, 0), t.position().add(0, t.getBbHeight() / 2, 0), 0.6);
        }
        for (int i = -3; i <= 3; i++) {
            Vec3 end = p.getEyePosition().subtract(0, 0.3, 0).add(look.yRot(i * 0.15f).scale(8));
            Abilities.line(level, ParticleTypes.ENCHANTED_HIT, p.getEyePosition().subtract(0, 0.3, 0), end, 1.0);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1f, 1.5f);
        return true;
    }

    private static boolean deathMark(ServerPlayer p) {
        LivingEntity t = Abilities.assistTarget(p, 16);
        if (t == null) return Skills.noTarget(p);
        MARKED_BY.put(t.getUUID(), p.getUUID());
        Abilities.Timers.set("death_mark", t.getUUID(), p.server.getTickCount() + 160);
        t.addEffect(new MobEffectInstance(MobEffects.GLOWING, 160, 0), p);
        p.serverLevel().sendParticles(ParticleTypes.SOUL, t.getX(), t.getY(1.0) + 0.3, t.getZ(), 15, 0.3, 0.3, 0.3, 0.02);
        p.serverLevel().playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.WITHER_AMBIENT, SoundSource.PLAYERS, 0.5f, 1.5f);
        return true;
    }

    /** True if {@code target} carries a live Death Mark from {@code attacker}. */
    static boolean markedBy(LivingEntity target, ServerPlayer attacker) {
        return attacker.getUUID().equals(MARKED_BY.get(target.getUUID()))
                && Abilities.Timers.active("death_mark", target.getUUID(), attacker.server.getTickCount());
    }
}
