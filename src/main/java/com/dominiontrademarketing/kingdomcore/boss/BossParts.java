package com.dominiontrademarketing.kingdomcore.boss;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * Bosses made of parts. Twilight Forest's Hydra only takes damage through its parts (heads, necks, body): its own
 * {@code hurt} turns every ordinary hit away. Skills and Mage staff bolts hit the boss itself, so before this they did
 * nothing to the Hydra at all (play test 2026-12-18 "couldnt hit him"). {@link #route} sends such a hit to the part
 * the hit should land on instead: an open-mouthed head if one is near (full damage, the Hydra's weak spot), otherwise
 * the part closest to the player (armored, like a sword hit on a closed head).
 *
 * <p>Twilight Forest isn't on our compile path, so the few Hydra internals we read go through reflection, and every
 * reader fails soft (returns "not a Hydra" / "closed" / nothing) if Twilight Forest changes them.
 */
public final class BossParts {
    private BossParts() {}

    public static final String HYDRA = "twilightforest:hydra";
    /** Open-mouthed heads this close to a hit (blocks) take it before anything else. */
    static final double OPEN_HEAD_REACH = 8;

    public static boolean isHydra(@Nullable Entity e) {
        return e != null && HYDRA.equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
    }

    /** The boss a part belongs to, or the entity itself. */
    public static Entity owner(Entity e) {
        return e instanceof PartEntity<?> part ? part.getParent() : e;
    }

    /**
     * Lands {@code amount} on the right part of a parts-only boss. Returns null if {@code target} isn't one (hit it
     * the normal way), otherwise whether the hit did damage.
     */
    @Nullable
    public static Boolean route(Player attacker, LivingEntity target, DamageSource source, float amount) {
        // The Lich's shield swallows hits before any damage event: tell its fight a skill landed.
        LichFight.onSkillHit(attacker, target);
        if (!isHydra(target)) return null;
        if (attacker instanceof net.minecraft.server.level.ServerPlayer sp && HydraFight.tooFar(sp, target)) return false;
        if (HydraFight.exposed(target)) return HydraFight.hitExposed(target, source, amount);
        Entity part = bestPart(target, attacker.getEyePosition());
        if (part == null) return false;
        if (isHead(part) && mouthOpen(part) > 0.5f) return part.hurt(source, amount); // Twilight Forest: full on an open mouth
        boolean hurt = HydraFight.hitExposed(target, source, amount * HydraFight.CHIP);
        if (hurt && attacker instanceof net.minecraft.server.level.ServerPlayer sp) HydraFight.chipNotice(sp);
        return hurt;
    }

    /** The part a hit from {@code from} should land on: the nearest open-mouthed head in reach, else the nearest part. */
    @Nullable
    static Entity bestPart(LivingEntity boss, Vec3 from) {
        PartEntity<?>[] parts = boss.getParts();
        if (parts == null || parts.length == 0) return null;
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        Entity bestOpen = null;
        double bestOpenDist = OPEN_HEAD_REACH * OPEN_HEAD_REACH;
        for (PartEntity<?> part : parts) {
            if (!part.isPickable() || part.getBbWidth() < 0.1f || inactive(part)) continue;
            double d = part.getBoundingBox().distanceToSqr(from);
            if (d < bestDist) {
                bestDist = d;
                best = part;
            }
            if (d < bestOpenDist && mouthOpen(part) > 0.5f) {
                bestOpenDist = d;
                bestOpen = part;
            }
        }
        return bestOpen != null ? bestOpen : best;
    }

    /** Twilight Forest parts of a head that isn't grown yet (Hydra heads 4 to 7) are switched off. */
    public static boolean inactive(Entity part) {
        try {
            return !(Boolean) part.getClass().getMethod("isActive").invoke(part);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------ Twilight Forest internals (reflection)

    private static final Map<Class<?>, Optional<Method>> MOUTH = new ConcurrentHashMap<>();

    /** How open a Hydra head's mouth is (0 shut, 1 wide open). 0 for anything that isn't a head. */
    public static float mouthOpen(Entity part) {
        Method m = mouthMethod(part.getClass());
        if (m == null) return 0f;
        try {
            return ((Number) m.invoke(part)).floatValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0f;
        }
    }

    /** True if this part is a Hydra head (not a neck, leg or the body). */
    public static boolean isHead(Entity part) {
        return mouthMethod(part.getClass()) != null;
    }

    @Nullable
    private static Method mouthMethod(Class<?> c) {
        return MOUTH.computeIfAbsent(c, k -> {
            try {
                return Optional.of(k.getMethod("getMouthOpen"));
            } catch (NoSuchMethodException | RuntimeException e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    /** The Hydra's head containers (Twilight Forest's public {@code hc} array), or an empty array. */
    static Object[] heads(Entity hydra) {
        try {
            Field f = hydra.getClass().getField("hc");
            Object v = f.get(hydra);
            return v instanceof Object[] a ? a : new Object[0];
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new Object[0];
        }
    }

    /** Calls a no-argument boolean method on a head container ({@code isDead}, {@code isActive}, {@code isIdle}). */
    static boolean headFlag(Object head, String name) {
        try {
            return (Boolean) head.getClass().getMethod(name).invoke(head);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The head entity of a head container, or null. */
    @Nullable
    static Entity headEntity(Object head) {
        try {
            return (Entity) head.getClass().getField("headEntity").get(head);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
