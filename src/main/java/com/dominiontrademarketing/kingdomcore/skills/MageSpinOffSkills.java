package com.dominiontrademarketing.kingdomcore.skills;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.phys.Vec3;

/**
 * The Mage's spin-off classes (see {@link SpinOffSkills} for how spin-offs work). Numbers are Draft.
 *
 * <p>Witch, trait Affliction (skill hits poison; skills deal 5% more per bad effect on the target, up to 25%):
 * Witch Bolt, Toad Curse, Bubbling Cauldron, Contagion, Witching Hour.
 * <p>Necromancer, trait Soul Harvest (kills leave souls, up to 5; each adds 4% skill damage; some skills spend them):
 * Soul Bolt, Grave Hounds, Bone Prison, Death's Bargain, Soul Storm.
 */
final class MageSpinOffSkills {
    static final String WITCH = "witch";
    static final String NECROMANCER = "necromancer";

    static final float AFFLICTION_EACH = 0.05f;
    static final int AFFLICTION_MAX = 5;
    static final int MAX_SOULS = 5;
    static final float SOUL_DAMAGE = 0.04f;
    static final int SOUL_TICKS = 600;
    /** Tag on a summoned Grave Hound. One that isn't in {@link #HOUNDS} (left by a crash) is removed as it loads. */
    static final String HOUND_TAG = "kingdom_core_grave_hound";
    private static final int HOUND_TICKS = 400;

    private static final Map<UUID, Integer> SOULS = new HashMap<>();
    /** Live hounds: hound id to its owner. */
    private static final Map<UUID, UUID> HOUNDS = new HashMap<>();
    private static final Set<UUID> ALLOWED_TO_JOIN = new HashSet<>();

    static final Set<String> PASSIVES = Set.of("witch:contagion", "necromancer:deaths_bargain");

    private static final DustParticleOptions BREW = new DustParticleOptions(new org.joml.Vector3f(0.35f, 0.75f, 0.2f), 1.2f);

    private MageSpinOffSkills() {}

    static void register() {
        SkillRegistry.register("witch:witch_bolt", MageSpinOffSkills::witchBolt);
        SkillRegistry.register("witch:toad_curse", MageSpinOffSkills::toadCurse);
        SkillRegistry.register("witch:cauldron", MageSpinOffSkills::cauldron);
        SkillRegistry.register("witch:witching_hour", MageSpinOffSkills::witchingHour);
        SkillRegistry.register("necromancer:soul_bolt", MageSpinOffSkills::soulBolt);
        SkillRegistry.register("necromancer:grave_hounds", MageSpinOffSkills::graveHounds);
        SkillRegistry.register("necromancer:bone_prison", MageSpinOffSkills::bonePrison);
        SkillRegistry.register("necromancer:soul_storm", MageSpinOffSkills::soulStorm);
    }

    private static long now(ServerPlayer p) {
        return p.server.getTickCount();
    }

    private static void sound(ServerPlayer p, SoundEvent s, float vol, float pitch) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, vol, pitch);
    }

    /** Bosses and big brutes (more than 100 max health) can't be rooted, only slowed. */
    private static boolean big(LivingEntity e) {
        return e.getMaxHealth() > 100;
    }

    /** Roots an enemy for {@code ticks}; the big ones are only slowed. */
    private static void root(ServerPlayer p, LivingEntity t, int ticks) {
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, big(t) ? 1 : 9), p);
    }

    private static Vec3 chest(LivingEntity e) {
        return e.position().add(0, e.getBbHeight() * 0.6, 0);
    }

    // ------------------------------------------------------------------ Witch

    static int badEffects(LivingEntity e) {
        int n = 0;
        for (MobEffectInstance inst : e.getActiveEffects()) {
            if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) n++;
        }
        return n;
    }

    /** Affliction's multiplier for a target with {@code bad} bad effects on it. */
    static float affliction(int bad) {
        return 1f + AFFLICTION_EACH * Math.min(AFFLICTION_MAX, Math.max(0, bad));
    }

    private static void poison(ServerPlayer p, LivingEntity t, int ticks, int amp) {
        boolean undead = t.getType().is(EntityTypeTags.UNDEAD);
        t.addEffect(new MobEffectInstance(undead ? MobEffects.WITHER : MobEffects.POISON, ticks, amp), p);
    }

    /** 6 damage at range 24 and Weakness 4s. */
    private static boolean witchBolt(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 24);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, BREW, p.getEyePosition().subtract(0, 0.2, 0), chest(t), 0.4);
        Abilities.hit(p, t, 6f);
        t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0), p);
        level.sendParticles(ParticleTypes.WITCH, t.getX(), t.getY(1.0), t.getZ(), 12, 0.3, 0.4, 0.3, 0.02);
        sound(p, SoundEvents.WITCH_THROW, 1f, 0.8f);
        return true;
    }

    /** 4s: rooted and too weak to hurt (the big ones: Slowness II, Weakness I). */
    private static boolean toadCurse(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 16);
        if (t == null) return Skills.noTarget(p);
        root(p, t, 80);
        t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, big(t) ? 0 : 9), p);
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.ITEM_SLIME, t.getX(), t.getY(0.6), t.getZ(), 24, 0.4, 0.5, 0.4, 0.05);
        level.sendParticles(ParticleTypes.WITCH, t.getX(), t.getY(1.0), t.getZ(), 16, 0.3, 0.5, 0.3, 0.02);
        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.FROG_AMBIENT, SoundSource.PLAYERS, 1.5f, 0.8f);
        sound(p, SoundEvents.WITCH_CELEBRATE, 0.8f, 1.1f);
        return true;
    }

    /** 8s pool (radius 4): enemies 3 damage a second and slowed, friends heal 1 a second. */
    private static boolean cauldron(ServerPlayer p) {
        Vec3 center = Abilities.lookPoint(p, 24);
        ServerLevel level = p.serverLevel();
        Abilities.repeat(p.server, 8, 20, () -> {
            if (!p.isAlive()) return;
            for (LivingEntity t : Abilities.enemiesNear(p, center, 4)) {
                Abilities.hit(p, t, 3f);
                t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1), p);
            }
            for (LivingEntity ally : Abilities.alliesNear(p, center, 4)) ally.heal(1f);
            Abilities.ring(level, BREW, center.add(0, 0.2, 0), 4, 28);
            level.sendParticles(ParticleTypes.BUBBLE_POP, center.x, center.y + 0.3, center.z, 30, 2.2, 0.1, 2.2, 0.02);
            level.sendParticles(BREW, center.x, center.y + 0.4, center.z, 30, 2.2, 0.2, 2.2, 0);
            level.playSound(null, center.x, center.y, center.z, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 0.9f, 1.2f);
        });
        // felt the moment the key is pressed
        for (LivingEntity t : Abilities.enemiesNear(p, center, 4)) t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1), p);
        Abilities.ring(level, BREW, center.add(0, 0.2, 0), 4, 28);
        sound(p, SoundEvents.BREWING_STAND_BREW, 1f, 0.8f);
        return true;
    }

    /** 6 damage and poison, Weakness, Slowness for 8s on everything within 10. */
    private static boolean witchingHour(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesNear(p, p.position(), 10)) {
            Abilities.hit(p, t, 6f);
            poison(p, t, 160, 1);
            t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 160, 0), p);
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 160, 1), p);
            level.sendParticles(ParticleTypes.WITCH, t.getX(), t.getY(1.0), t.getZ(), 14, 0.3, 0.5, 0.3, 0.02);
        }
        for (double r = 2; r <= 10; r += 2) Abilities.ring(level, BREW, p.position().add(0, 0.3, 0), r, (int) (r * 6));
        sound(p, SoundEvents.WITCH_CELEBRATE, 1.2f, 0.6f);
        sound(p, SoundEvents.BELL_RESONATE, 0.8f, 0.6f);
        return true;
    }

    // ------------------------------------------------------------------ Necromancer

    static int souls(ServerPlayer p) {
        if (!Abilities.Timers.active("souls", p.getUUID(), now(p))) {
            SOULS.remove(p.getUUID());
            return 0;
        }
        return SOULS.getOrDefault(p.getUUID(), 0);
    }

    private static void setSouls(ServerPlayer p, int n) {
        n = Math.max(0, Math.min(MAX_SOULS, n));
        if (n == 0) {
            SOULS.remove(p.getUUID());
            Abilities.Timers.clear("souls", p.getUUID());
        } else {
            SOULS.put(p.getUUID(), n);
            Abilities.Timers.set("souls", p.getUUID(), now(p) + SOUL_TICKS);
        }
        p.displayClientMessage(Component.literal("Souls: " + n + "/" + MAX_SOULS).withStyle(ChatFormatting.AQUA), true);
    }

    /** 6 damage at range 24; heal 2. */
    private static boolean soulBolt(ServerPlayer p) {
        LivingEntity t = Abilities.lookTarget(p, 24);
        if (t == null) return Skills.noTarget(p);
        ServerLevel level = p.serverLevel();
        Abilities.line(level, ParticleTypes.SOUL_FIRE_FLAME, p.getEyePosition().subtract(0, 0.2, 0), chest(t), 0.4);
        Abilities.hit(p, t, 6f);
        p.heal(2f);
        level.sendParticles(ParticleTypes.SOUL, t.getX(), t.getY(1.0), t.getZ(), 8, 0.3, 0.4, 0.3, 0.02);
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 1.5f, 1.0f);
        return true;
    }

    /** 2 unkillable hounds for 20s (3 for a soul). They are tame wolves, so they hunt what the owner hits. */
    private static boolean graveHounds(ServerPlayer p) {
        dismissHounds(p.getUUID(), p.server);
        int count = 2;
        int have = souls(p);
        if (have > 0) {
            setSouls(p, have - 1);
            count = 3;
        }
        ServerLevel level = p.serverLevel();
        Vec3 look = Abilities.flatLook(p);
        LivingEntity target = Abilities.lookTarget(p, 24);
        List<Wolf> pack = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Wolf hound = EntityType.WOLF.create(level);
            if (hound == null) continue;
            Vec3 at = p.position().add(look.yRot((i - (count - 1) / 2f) * 0.9f).scale(1.6));
            hound.moveTo(at.x, p.getY(), at.z, p.getYRot(), 0);
            hound.tame(p);
            hound.setInvulnerable(true);
            hound.setCustomName(Component.literal("Grave Hound").withStyle(ChatFormatting.AQUA));
            hound.addTag(HOUND_TAG);
            var dmg = hound.getAttribute(Attributes.ATTACK_DAMAGE);
            if (dmg != null) dmg.setBaseValue(5.0);
            var speed = hound.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(0.38);
            hound.addEffect(new MobEffectInstance(MobEffects.GLOWING, HOUND_TICKS, 0, false, false));
            HOUNDS.put(hound.getUUID(), p.getUUID());
            ALLOWED_TO_JOIN.add(hound.getUUID());
            level.addFreshEntity(hound);
            if (target != null) hound.setTarget(target);
            level.sendParticles(ParticleTypes.SOUL, at.x, p.getY() + 0.5, at.z, 12, 0.3, 0.4, 0.3, 0.03);
            pack.add(hound);
        }
        if (pack.isEmpty()) return false;
        Abilities.later(p.server, HOUND_TICKS, () -> pack.forEach(MageSpinOffSkills::fade));
        sound(p, SoundEvents.WOLF_HOWL, 1.5f, 0.5f);
        sound(p, SoundEvents.SOUL_ESCAPE.value(), 2f, 0.7f);
        return true;
    }

    private static void fade(Wolf hound) {
        HOUNDS.remove(hound.getUUID());
        ALLOWED_TO_JOIN.remove(hound.getUUID());
        if (hound.isRemoved()) return;
        if (hound.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SOUL, hound.getX(), hound.getY() + 0.5, hound.getZ(), 10, 0.3, 0.3, 0.3, 0.03);
        }
        hound.discard();
    }

    /** Sends a player's hounds away (new pack, class change, logout). */
    static void dismissHounds(UUID owner, MinecraftServer server) {
        List<UUID> mine = new ArrayList<>();
        HOUNDS.forEach((hound, o) -> {
            if (o.equals(owner)) mine.add(hound);
        });
        for (UUID id : mine) {
            HOUNDS.remove(id);
            ALLOWED_TO_JOIN.remove(id);
            if (server == null) continue;
            for (ServerLevel level : server.getAllLevels()) {
                Entity e = level.getEntity(id);
                if (e instanceof Wolf wolf) fade(wolf);
            }
        }
    }

    /** True for a Grave Hound this server did not just summon: one saved by a crash or an unloaded chunk. */
    static boolean strayHound(Entity e) {
        return e.getTags().contains(HOUND_TAG) && !ALLOWED_TO_JOIN.contains(e.getUUID());
    }

    /** 5 damage and a 4s root on everything within 4 of the looked-at spot. */
    private static boolean bonePrison(ServerPlayer p) {
        Vec3 center = Abilities.lookPoint(p, 24);
        ServerLevel level = p.serverLevel();
        for (LivingEntity t : Abilities.enemiesNear(p, center, 4)) {
            Abilities.hit(p, t, 5f);
            root(p, t, 80);
            level.sendParticles(ParticleTypes.WHITE_ASH, t.getX(), t.getY(0.5), t.getZ(), 20, 0.3, 0.6, 0.3, 0.02);
        }
        Abilities.ring(level, ParticleTypes.WHITE_SMOKE, center.add(0, 0.2, 0), 4, 28);
        Abilities.ring(level, ParticleTypes.WHITE_SMOKE, center.add(0, 1.2, 0), 4, 28);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.SKELETON_HURT, SoundSource.PLAYERS, 1.5f, 0.5f);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.BONE_BLOCK_PLACE, SoundSource.PLAYERS, 1.5f, 0.6f);
        return true;
    }

    /** Spend all souls: 2 + souls bolts of 8 at enemies within 12 (spread round-robin), heal 2 per soul. */
    private static boolean soulStorm(ServerPlayer p) {
        List<LivingEntity> targets = Abilities.enemiesNear(p, p.position(), 12);
        if (targets.isEmpty()) return Skills.noTarget(p);
        int spent = souls(p);
        if (spent > 0) setSouls(p, 0);
        int bolts = 2 + spent;
        ServerLevel level = p.serverLevel();
        Vec3 from = p.position().add(0, 2.2, 0);
        for (int i = 0; i < bolts; i++) {
            LivingEntity t = targets.get(i % targets.size());
            if (!t.isAlive()) continue;
            Abilities.line(level, ParticleTypes.SOUL_FIRE_FLAME, from, chest(t), 0.4);
            t.invulnerableTime = 0; // every bolt lands, also several on one enemy
            Abilities.hit(p, t, 8f);
            level.sendParticles(ParticleTypes.SOUL, t.getX(), t.getY(1.0), t.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
        }
        if (spent > 0) p.heal(2f * spent);
        level.sendParticles(ParticleTypes.SCULK_SOUL, p.getX(), p.getY(1.2), p.getZ(), 30, 0.6, 0.8, 0.6, 0.05);
        sound(p, SoundEvents.WITHER_SHOOT, 0.7f, 1.3f);
        return true;
    }

    // ------------------------------------------------------------------ hooks (from SpinOffSkills)

    /** The player's own hit on {@code victim}. Returns the new amount. */
    static float onAttack(ServerPlayer p, LivingEntity victim, float amount, boolean skillHit) {
        if (!skillHit) return amount;
        if (SpinOffs.is(p, WITCH)) {
            amount *= affliction(badEffects(victim));
            poison(p, victim, 80, 0);
        } else if (SpinOffs.is(p, NECROMANCER)) {
            amount *= 1f + SOUL_DAMAGE * souls(p);
        }
        return amount;
    }

    /** The player {@code v} is hit. Returns the new amount. */
    static float onHurt(ServerPlayer v, float amount) {
        if (Abilities.hasPassive(v, NECROMANCER, "deaths_bargain") && souls(v) >= 3) amount *= 0.9f;
        return amount;
    }

    static void onKill(ServerPlayer p, LivingEntity dead) {
        if (SpinOffs.is(p, NECROMANCER)) {
            setSouls(p, souls(p) + 1);
            p.serverLevel().sendParticles(ParticleTypes.SOUL, dead.getX(), dead.getY(0.8), dead.getZ(), 6, 0.2, 0.3, 0.2, 0.03);
        }
        if (Abilities.hasPassive(p, WITCH, "contagion")) {
            List<MobEffectInstance> bad = new ArrayList<>();
            for (MobEffectInstance inst : dead.getActiveEffects()) {
                if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL && inst.getDuration() > 20) bad.add(inst);
            }
            if (bad.isEmpty()) return;
            LivingEntity next = null;
            for (LivingEntity e : Abilities.enemiesNear(p, dead.position(), 6)) {
                if (e == dead) continue;
                if (next == null || e.distanceToSqr(dead) < next.distanceToSqr(dead)) next = e;
            }
            if (next == null) return;
            for (MobEffectInstance inst : bad) {
                next.addEffect(new MobEffectInstance(inst.getEffect(), inst.getDuration(), inst.getAmplifier()), p);
            }
            Abilities.line(p.serverLevel(), BREW, chest(dead), chest(next), 0.5);
        }
    }

    /** Ends souls and hounds (class change, logout). */
    static void clear(UUID player, MinecraftServer server) {
        SOULS.remove(player);
        Abilities.Timers.clear("souls", player);
        dismissHounds(player, server);
    }
}
