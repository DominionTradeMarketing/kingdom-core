package com.dominiontrademarketing.kingdomcore.enemy.ai;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.Creatures;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.enemy.Grove;
import com.dominiontrademarketing.kingdomcore.enemy.MossbackTroll;
import com.dominiontrademarketing.kingdomcore.enemy.Werewolf;
import com.dominiontrademarketing.kingdomcore.level.Levels;
import com.dominiontrademarketing.kingdomcore.rules.EnemyPower;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import software.bernie.geckolib.animatable.GeoEntity;

/**
 * Shared brain for the Kingdom Core world enemies (the {@code enemy} package; rare and gate bosses keep their own).
 * Person 2026-12-18: "the enemy AI is really bad": "they get stuck, they don't attack smartly, they are slow to
 * respond", and "balance the enemies too".
 * <ul>
 * <li><b>Quick to react</b>: a player within {@link #HEAR_RANGE} blocks is noticed even from behind (sneaking:
 * {@link #HEAR_SNEAKING}), checked 4 times a second. The first enemy to engage calls its pack within
 * {@link #PACK_RANGE} blocks, with a red "!" puff and its growl.</li>
 * <li><b>Walks up blocks</b> (step height 1) instead of hopping, and {@link SmartMeleeGoal} unsticks itself.</li>
 * <li><b>Power</b>: a wild spawn's health and every hit it deals scale with its power level ({@link EnemyPower}).
 * Scripted spawns (relic guardians, site guards, event waves, raiders) keep the stats their feature gives them.</li>
 * </ul>
 * Draft numbers.
 */
public final class EnemyBrain {
    public static final double HEAR_RANGE = 6.0;
    public static final double HEAR_SNEAKING = 3.0;
    public static final double PACK_RANGE = 16.0;
    public static final int PACK_MAX = 6;

    public static final String POWER_TAG = "kingdom_core_power";
    public static final String DAMAGE_TAG = "kingdom_core_power_damage";
    public static final String HEALTH_TAG = "kingdom_core_power_health";
    /** Set on a mob to leave its stats alone (tests, scripted spawns that set their own). */
    public static final String NO_POWER_TAG = "kingdom_core_no_power";

    private static final ResourceLocation HEALTH_ID = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "enemy_power_health");
    private static final String ENEMY_PACKAGE = "com.dominiontrademarketing.kingdomcore.enemy";

    /** When each mob last called its pack, and when a geo mob last played its attack swing for a wind-up. */
    private static final Map<Mob, Long> LAST_ALERT = new WeakHashMap<>();
    private static final Map<Mob, Integer> WINDUP_ANIM = new WeakHashMap<>();

    private EnemyBrain() {}

    /** Our world enemies: hostile, Kingdom Core, from the enemy package (bosses have their own brains). */
    public static boolean managed(Entity e) {
        if (!(e instanceof Mob mob) || !(e instanceof Enemy)) return false;
        if (!mob.getClass().getName().startsWith(ENEMY_PACKAGE)) return false;
        return BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace().equals(KingdomCore.MODID);
    }

    /** Enemies that may pick a fight on their own (not neutral elves, human werewolves, sleeping trolls, ambushers). */
    public static boolean canAutoAggro(Mob mob) {
        if (mob instanceof Grove.Elf) return false;
        if (mob instanceof Werewolf w && !w.isBeast()) return false;
        if (mob instanceof MossbackTroll t && t.isAsleep()) return false;
        if (mob instanceof Creatures.DuneBurrower) return false;
        return !mob.isNoAi();
    }

    // ------------------------------------------------------------------ events

    public static void onJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !managed(event.getEntity())) return;
        Mob mob = (Mob) event.getEntity();
        // Walk up one-block steps like a player does with auto-jump, instead of stopping to hop.
        if (!mob.isNoGravity() && !(mob instanceof Slime)) {
            AttributeInstance step = mob.getAttribute(Attributes.STEP_HEIGHT);
            if (step != null && step.getBaseValue() < 1.0) step.setBaseValue(1.0);
        }
        if (mob.getPersistentData().contains(POWER_TAG) || mob.getPersistentData().getBoolean(NO_POWER_TAG)) return;
        // Only the overworld: dungeon halls scale their own enemies (dungeon/PowerScaling).
        if (level.dimension() != Level.OVERWORLD) return;
        // Only wild spawns (and the quest hunt helper, which places as a natural spawn). Scripted ones set their own
        // stats: relic guardians, wild site guards, event waves, raiders, summons.
        net.minecraft.world.entity.MobSpawnType how = mob.getSpawnType();
        if (how != net.minecraft.world.entity.MobSpawnType.NATURAL && how != net.minecraft.world.entity.MobSpawnType.CHUNK_GENERATION) return;
        int tier = EnemySpawns.tierAt(level.getServer(), mob.blockPosition());
        // The town margin (tier 0) keeps base stats: quest and event spawns near town stay as they were.
        if (tier <= 0) return;
        Player near = level.getNearestPlayer(mob, 96);
        int playerLevel = near instanceof ServerPlayer sp ? Levels.level(sp) : 0;
        applyPower(mob, EnemyPower.powerLevel(tier, playerLevel));
    }

    /** Gives a mob its power level: more health (full) and a damage multiplier on everything it deals. */
    public static void applyPower(Mob mob, int power) {
        double health = EnemyPower.healthMultiplier(power);
        double damage = EnemyPower.damageMultiplier(power);
        AttributeInstance max = mob.getAttribute(Attributes.MAX_HEALTH);
        if (max != null) {
            if (max.hasModifier(HEALTH_ID)) max.removeModifier(HEALTH_ID);
            max.addPermanentModifier(new AttributeModifier(HEALTH_ID, health - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            mob.setHealth(mob.getMaxHealth());
        }
        mob.getPersistentData().putInt(POWER_TAG, power);
        mob.getPersistentData().putDouble(HEALTH_TAG, health);
        mob.getPersistentData().putDouble(DAMAGE_TAG, damage);
    }

    public static int powerOf(Mob mob) {
        return mob.getPersistentData().getInt(POWER_TAG);
    }

    /** Every hit a powered enemy deals (melee, arrows, potions, rocks, special moves) scales with its power. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getSource().getEntity() instanceof Mob mob) || mob == event.getEntity()) return;
        double mult = mob.getPersistentData().getDouble(DAMAGE_TAG);
        if (mult > 1.0) event.setAmount((float) (event.getAmount() * mult));
    }

    /** The health kill XP is worked out from (Levels.killXp): grows a bit with power, not in full. */
    public static double xpHealth(LivingEntity dead) {
        if (!(dead instanceof Mob mob)) return dead.getMaxHealth();
        double mult = mob.getPersistentData().getDouble(HEALTH_TAG);
        AttributeInstance max = mob.getAttribute(Attributes.MAX_HEALTH);
        if (mult <= 0 || max == null) return dead.getMaxHealth();
        return EnemyPower.xpHealth(max.getBaseValue(), mult);
    }

    /** Hearing: players right next to an idle enemy get noticed, even from behind. 4 checks a second. */
    public static void onTick(EntityTickEvent.Pre event) {
        Entity e = event.getEntity();
        if (!(e instanceof Mob mob) || ((mob.tickCount + mob.getId()) % 5) != 0 || mob.getTarget() != null) return;
        if (!(mob.level() instanceof ServerLevel) || !managed(mob) || !canAutoAggro(mob)) return;
        Player heard = mob.level().getNearestPlayer(mob.getX(), mob.getY(), mob.getZ(), HEAR_RANGE,
                p -> p instanceof Player pl && !pl.isCreative() && !pl.isSpectator() && !pl.isInvisible()
                        && (!pl.isShiftKeyDown() || pl.distanceTo(mob) <= HEAR_SNEAKING));
        if (heard != null) mob.setTarget(heard);
    }

    // ------------------------------------------------------------------ pack and telegraphs

    /** First engagement: a red puff over the head and its growl, and the rest of its pack joins in. */
    public static void onEngage(Mob mob, LivingEntity target) {
        if (!(mob.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        Long last = LAST_ALERT.get(mob);
        if (last != null && now - last < 100) return;
        LAST_ALERT.put(mob, now);
        level.sendParticles(ParticleTypes.ANGRY_VILLAGER, mob.getX(), mob.getY() + mob.getBbHeight() + 0.5, mob.getZ(), 1, 0, 0, 0, 0);
        mob.playAmbientSound();
        alertPack(mob, target);
    }

    /**
     * Calls idle allies within {@link #PACK_RANGE}: the same kind of enemy, or another elf for elves.
     * @return how many joined
     */
    public static int alertPack(Mob mob, LivingEntity target) {
        if (!(target instanceof Player) || !target.isAlive()) return 0;
        List<Mob> allies = mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(PACK_RANGE),
                m -> m != mob && m.isAlive() && m.getTarget() == null && managed(m) && canAutoAggro(m) && sameSide(m, mob));
        int n = 0;
        for (Mob m : allies) {
            if (n >= PACK_MAX) break;
            m.setTarget(target);
            LAST_ALERT.put(m, mob.level().getGameTime());
            n++;
        }
        return n;
    }

    private static boolean sameSide(Mob a, Mob b) {
        return a.getType() == b.getType() || (a instanceof Grove.Elf && b instanceof Grove.Elf);
    }

    /** Wind-up ticks before a melee hit lands: heavies are slower and easier to read. */
    public static int windUpTicks(Mob mob) {
        if (mob.getBbWidth() >= 1.2f || mob instanceof MossbackTroll) return 14;
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getBaseValue() >= 0.33) return 7;
        return 9;
    }

    /** Hits in one attack string: quick fighters cut twice. */
    public static int comboHits(Mob mob) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        return switch (id) {
            case "duskblade", "werewolf", "moss_wolf", "carrion_ghoul" -> 2;
            default -> 1;
        };
    }

    /** The tell before a hit: glints at the hand and a weapon sound; GeckoLib enemies start their swing. */
    public static void telegraph(Mob mob, boolean heavy) {
        if (!(mob.level() instanceof ServerLevel level)) return;
        Vec3 look = Vec3.directionFromRotation(0, mob.getYRot());
        double x = mob.getX() + look.x * mob.getBbWidth() * 0.7;
        double z = mob.getZ() + look.z * mob.getBbWidth() * 0.7;
        double y = mob.getY() + mob.getBbHeight() * 0.8;
        if (heavy) {
            level.sendParticles(ParticleTypes.CLOUD, mob.getX(), mob.getY() + 0.1, mob.getZ(), 6, mob.getBbWidth() * 0.5, 0.05, mob.getBbWidth() * 0.5, 0.01);
            mob.playSound(SoundEvents.RAVAGER_STEP, 1.0f, 0.6f);
        }
        level.sendParticles(ParticleTypes.CRIT, x, y, z, 6, 0.15, 0.15, 0.15, 0.05);
        mob.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.8f, heavy ? 0.7f : 1.4f);
        if (mob instanceof GeoEntity geo) {
            geo.triggerAnim("main", "attack");
            WINDUP_ANIM.put(mob, mob.tickCount);
        }
    }

    /** True right after a wind-up started the swing animation, so the hit itself doesn't restart it. */
    public static boolean windUpAnimated(Mob mob) {
        Integer at = WINDUP_ANIM.get(mob);
        return at != null && mob.tickCount - at <= 20;
    }

    /**
     * A leap toward the target that also reaches up to a ledge or a short pillar (about 4 blocks).
     * @return true if it jumped
     */
    public static boolean leapAt(Mob mob, LivingEntity target) {
        if (!mob.onGround() || mob.isInWater()) return false;
        Vec3 d = new Vec3(target.getX() - mob.getX(), 0, target.getZ() - mob.getZ());
        double dist = d.length();
        double dy = target.getY() - mob.getY();
        double up = Mth.clamp(0.45 + 0.13 * Math.max(0, dy), 0.45, 1.05);
        Vec3 h = dist < 1.0E-3 ? Vec3.ZERO : d.normalize().scale(Mth.clamp(dist * 0.11, 0.25, 1.0));
        mob.setDeltaMovement(h.x, up, h.z);
        mob.hasImpulse = true;
        mob.lookAt(target, 360, 360);
        if (mob.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CLOUD, mob.getX(), mob.getY() + 0.2, mob.getZ(), 8, 0.4, 0.1, 0.4, 0.02);
        }
        mob.playSound(SoundEvents.RAVAGER_STEP, 1.0f, 0.9f);
        return true;
    }
}
