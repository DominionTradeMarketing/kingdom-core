package com.dominiontrademarketing.kingdomcore.skills;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.phys.Vec3;

/**
 * Short-lived beasts a skill calls (the Necromancer's Grave Hounds, the Beastmaster's Wolf Pack). They are tame vanilla
 * wolves that can't be killed, hunt what their owner hits, and leave when their time is up, when the owner calls a new
 * pack, changes class or logs out. They are not companions and don't use the companion slot.
 */
final class Summons {
    /** Tag on a summoned beast. One that isn't in {@link #OWNERS} (left by a crash) is removed as it loads. */
    static final String TAG = "kingdom_core_summoned";

    /** Live beasts: beast id to its owner. */
    private static final Map<UUID, UUID> OWNERS = new HashMap<>();
    private static final Set<UUID> ALLOWED_TO_JOIN = new HashSet<>();

    private Summons() {}

    /** Calls {@code count} beasts in a fan in front of the player for {@code ticks}. An earlier pack leaves first. */
    static List<Wolf> call(ServerPlayer p, int count, String name, ChatFormatting color, int ticks, double damage, ParticleOptions puff) {
        dismiss(p.getUUID(), p.server);
        ServerLevel level = p.serverLevel();
        Vec3 look = Abilities.flatLook(p);
        LivingEntity target = Abilities.lookTarget(p, 24);
        List<Wolf> pack = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Wolf beast = EntityType.WOLF.create(level);
            if (beast == null) continue;
            Vec3 at = p.position().add(look.yRot((i - (count - 1) / 2f) * 0.9f).scale(1.6));
            beast.moveTo(at.x, p.getY(), at.z, p.getYRot(), 0);
            beast.setTame(true, true);
            beast.setOwnerUUID(p.getUUID());
            beast.setInvulnerable(true);
            beast.setCustomName(Component.literal(name).withStyle(color));
            beast.addTag(TAG);
            var dmg = beast.getAttribute(Attributes.ATTACK_DAMAGE);
            if (dmg != null) dmg.setBaseValue(damage);
            var speed = beast.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(0.38);
            beast.addEffect(new MobEffectInstance(MobEffects.GLOWING, ticks, 0, false, false));
            OWNERS.put(beast.getUUID(), p.getUUID());
            ALLOWED_TO_JOIN.add(beast.getUUID());
            level.addFreshEntity(beast);
            if (target != null) beast.setTarget(target);
            level.sendParticles(puff, at.x, p.getY() + 0.5, at.z, 12, 0.3, 0.4, 0.3, 0.03);
            pack.add(beast);
        }
        Abilities.later(p.server, ticks, () -> pack.forEach(Summons::fade));
        return pack;
    }

    /** True while the player has a beast out. */
    static boolean has(UUID owner) {
        return OWNERS.containsValue(owner);
    }

    /** The owner's own hit: every beast of theirs goes for that enemy. */
    static void onOwnerHit(ServerPlayer p, LivingEntity victim) {
        if (OWNERS.isEmpty() || !has(p.getUUID()) || !victim.isAlive()) return;
        for (Wolf beast : beasts(p.getUUID(), p.server)) {
            if (beast != victim && beast.getTarget() != victim) beast.setTarget(victim);
        }
    }

    static List<Wolf> beasts(UUID owner, MinecraftServer server) {
        List<Wolf> out = new ArrayList<>();
        if (server == null) return out;
        OWNERS.forEach((beast, o) -> {
            if (!o.equals(owner)) return;
            for (ServerLevel level : server.getAllLevels()) {
                Entity e = level.getEntity(beast);
                if (e instanceof Wolf wolf) out.add(wolf);
            }
        });
        return out;
    }

    private static void fade(Wolf beast) {
        OWNERS.remove(beast.getUUID());
        ALLOWED_TO_JOIN.remove(beast.getUUID());
        if (beast.isRemoved()) return;
        if (beast.level() instanceof ServerLevel level) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, beast.getX(), beast.getY() + 0.5, beast.getZ(), 10, 0.3, 0.3, 0.3, 0.03);
        }
        beast.discard();
    }

    /** Sends a player's beasts away (new pack, class change, logout). */
    static void dismiss(UUID owner, MinecraftServer server) {
        List<Wolf> mine = beasts(owner, server);
        OWNERS.values().removeIf(o -> o.equals(owner));
        for (Wolf beast : mine) fade(beast);
    }

    /** True for a summoned beast this server did not just call: one saved by a crash or an unloaded chunk. */
    static boolean stray(Entity e) {
        return e.getTags().contains(TAG) && !ALLOWED_TO_JOIN.contains(e.getUUID());
    }
}
