package com.dominiontrademarketing.kingdomcore.boss;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

/**
 * Lets an archer solo the Alpha Yeti. Twilight Forest's Alpha Yeti shrugs off every projectile while it throws ice
 * from afar, and only starts its rampage (after which it tires out and arrows work) once something other than a
 * projectile has hurt it. A player with only a bow could never start that cycle. Now a few arrow hits in its throwing
 * phase provoke it into the rampage the same way a sword hit does. Draft number: 3 arrows.
 */
public final class AlphaYetiRules {
    private AlphaYetiRules() {}

    public static final String ALPHA_YETI = "twilightforest:alpha_yeti";
    static final int ARROWS_TO_PROVOKE = 3;

    private static final Map<UUID, Integer> HITS = new HashMap<>();

    public static boolean isAlphaYeti(Entity e) {
        return e != null && ALPHA_YETI.equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
    }

    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) return;
        if (event.getProjectile().level().isClientSide() || !(event.getProjectile().getOwner() instanceof ServerPlayer p)) return;
        if (!(hit.getEntity() instanceof LivingEntity yeti) || !isAlphaYeti(yeti) || !yeti.isAlive()) return;
        arrowHit(p, yeti);
    }

    /** Counts an arrow hit on a yeti that's still throwing; the third one provokes it. Returns true if it did. */
    static boolean arrowHit(ServerPlayer p, LivingEntity yeti) {
        if (flag(yeti, "canRampage") || flag(yeti, "isTired")) {
            HITS.remove(yeti.getUUID());
            return false;
        }
        int hits = HITS.merge(yeti.getUUID(), 1, Integer::sum);
        if (hits < ARROWS_TO_PROVOKE) return false;
        HITS.remove(yeti.getUUID());
        // A plain (non-projectile) hit is what Twilight Forest checks for: it flips the yeti into its rampage.
        boolean provoked = yeti.hurt(p.damageSources().playerAttack(p), 1f);
        if (provoked && yeti.level() instanceof ServerLevel level) {
            level.playSound(null, yeti.getX(), yeti.getY(), yeti.getZ(), SoundEvents.POLAR_BEAR_WARNING, SoundSource.HOSTILE, 3f, 0.6f);
            for (ServerPlayer other : level.players()) {
                if (other.distanceToSqr(yeti) < 48 * 48) {
                    other.displayClientMessage(Component.literal("The Alpha Yeti is enraged and charges! Dodge its rampage, then hit it while it's tired.")
                            .withStyle(ChatFormatting.GOLD), true);
                }
            }
        }
        return provoked;
    }

    static boolean flag(Entity e, String method) {
        try {
            return (Boolean) e.getClass().getMethod(method).invoke(e);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    public static void reset() {
        HITS.clear();
    }
}
