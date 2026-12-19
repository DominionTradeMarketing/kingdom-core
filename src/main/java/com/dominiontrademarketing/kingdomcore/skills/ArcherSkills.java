package com.dominiontrademarketing.kingdomcore.skills;

import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal;
import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Kind;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Archer: ranged. Skill arrows need no ammo and can't be picked up. Numbers are Draft. */
final class ArcherSkills {
    static final String EXPLOSIVE = "kingdom_core_explosive";

    private ArcherSkills() {}

    static void register() {
        SkillRegistry.register("archer:triple_shot", ArcherSkills::tripleShot);
        SkillRegistry.register("archer:roll", ArcherSkills::roll);
        SkillRegistry.register("archer:snare_arrow", ArcherSkills::snareArrow);
        SkillRegistry.register("archer:explosive_arrow", ArcherSkills::explosiveArrow);
        SkillRegistry.register("archer:arrow_rain", ArcherSkills::arrowRain);
        SkillRegistry.register("archer:piercing_shot", ArcherSkills::piercingShot);
        SkillRegistry.register("archer:barrage", ArcherSkills::barrage);
    }

    /** A skill arrow fired from the player's eyes. */
    static Arrow arrow(ServerPlayer p, float yawOffset, float speed, double damage) {
        Arrow a = new Arrow(p.serverLevel(), p, new ItemStack(Items.ARROW), null);
        a.shootFromRotation(p, p.getXRot(), p.getYRot() + yawOffset, 0f, speed, 1f);
        a.setBaseDamage(damage);
        a.pickup = AbstractArrow.Pickup.DISALLOWED;
        a.addTag(Abilities.SKILL_PROJECTILE);
        return a;
    }

    private static void shootSound(ServerPlayer p, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1f, pitch);
    }

    private static boolean tripleShot(ServerPlayer p) {
        for (float off : new float[] {-8f, 0f, 8f}) p.serverLevel().addFreshEntity(ArcherSignal.mark(arrow(p, off, 3f, 2.5), Kind.FAN));
        shootSound(p, 1.1f);
        return true;
    }

    private static boolean roll(ServerPlayer p) {
        // Rolls the way the player is steering (W A S D, diagonals too); with no key held, rolls backward.
        Vec3 dir = Abilities.moveDirection(p, Abilities.flatLook(p).scale(-1)).scale(1.3);
        p.setDeltaMovement(dir.x, 0.3, dir.z);
        p.hurtMarked = true;
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 15, 4, false, false));
        if (Abilities.hasPassive(p, "archer", "wind_step")) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 1));
        p.serverLevel().sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.3, p.getZ(), 10, 0.3, 0.1, 0.3, 0.02);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_NODAMAGE, SoundSource.PLAYERS, 1f, 1.5f);
        return true;
    }

    private static boolean snareArrow(ServerPlayer p) {
        Arrow a = ArcherSignal.mark(arrow(p, 0, 3.2f, 3.0), Kind.SNARE);
        a.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 6));
        a.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0));
        p.serverLevel().addFreshEntity(a);
        shootSound(p, 0.8f);
        return true;
    }

    private static boolean explosiveArrow(ServerPlayer p) {
        Arrow a = ArcherSignal.mark(arrow(p, 0, 3f, 2.0), Kind.BLAST);
        a.addTag(EXPLOSIVE);
        p.serverLevel().addFreshEntity(a);
        shootSound(p, 0.6f);
        return true;
    }

    /** Called by {@link Passives} when an explosive skill arrow lands. */
    static void explode(ServerPlayer p, Vec3 at) {
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesNear(p, at, 3.5)) Abilities.hit(p, t, 7f);
        level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 3, 0.5, 0.5, 0.5, 0);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.7f, 1.4f);
    }

    private static boolean arrowRain(ServerPlayer p) {
        Vec3 target = Abilities.lookPoint(p, 30);
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 6, 10, () -> {
            for (int i = 0; i < 6; i++) {
                double x = target.x + (p.getRandom().nextDouble() - 0.5) * 8;
                double z = target.z + (p.getRandom().nextDouble() - 0.5) * 8;
                Arrow a = new Arrow(level, p, new ItemStack(Items.ARROW), null);
                a.setPos(x, target.y + 12, z);
                a.setDeltaMovement(0, -2.0, 0);
                a.setBaseDamage(2.5);
                a.pickup = AbstractArrow.Pickup.DISALLOWED;
                a.addTag(Abilities.SKILL_PROJECTILE);
                level.addFreshEntity(ArcherSignal.mark(a, Kind.RAIN));
            }
        });
        ArcherSignal.point(p, Kind.CANOPY, target);
        Abilities.ring(level, ParticleTypes.CRIT, target, 4, 20);
        shootSound(p, 0.5f);
        return true;
    }

    private static boolean piercingShot(ServerPlayer p) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getViewVector(1f).scale(30));
        Vec3 dir = end.subtract(eye).normalize();
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesNear(p, eye.add(dir.scale(15)), 16)) {
            Vec3 mid = t.position().add(0, t.getBbHeight() / 2, 0);
            double along = mid.subtract(eye).dot(dir);
            if (along < 0 || along > 30) continue;
            Vec3 closest = eye.add(dir.scale(along));
            if (closest.distanceTo(mid) <= t.getBbWidth() / 2 + 0.8 && Abilities.hit(p, t, 9f)) {
                ArcherSignal.point(p, Kind.THROUGH, closest);
            }
        }
        ArcherSignal.point(p, Kind.PIERCE, eye);
        Abilities.line(level, ParticleTypes.CRIT, eye.subtract(0, 0.2, 0), end, 0.7);
        Abilities.line(level, ParticleTypes.END_ROD, eye.subtract(0, 0.2, 0), end, 2.0);
        shootSound(p, 1.6f);
        return true;
    }

    private static boolean barrage(ServerPlayer p) {
        int[] shot = {0};
        Abilities.repeat(p.server, 10, 2, () -> {
            if (!p.isAlive()) return;
            Kind beat = ++shot[0] == 10 ? Kind.FINISH : Kind.VOLLEY;
            p.serverLevel().addFreshEntity(ArcherSignal.mark(
                    arrow(p, (p.getRandom().nextFloat() - 0.5f) * 4f, 3.2f, 2.0), beat));
            shootSound(p, 1.3f);
        });
        return true;
    }
}
