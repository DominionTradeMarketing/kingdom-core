package com.dominiontrademarketing.kingdomcore.enemy.ai;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.enemy.GreenwoodArcher;
import com.dominiontrademarketing.kingdomcore.enemy.Wilds;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;
import com.dominiontrademarketing.kingdomcore.rules.EnemyPower;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Boot-check test for the enemy brain, on real mobs ticked by hand: power scaling, attack turns and wind-ups, pack
 * alert, leaping up to a ledge, casters keeping their distance. Hearing needs a real player (fake players aren't in the
 * level's player list), so the in-game play test covers that.
 */
public final class EnemyAiSelfTest {
    private EnemyAiSelfTest() {}

    public static String run(ServerLevel level, FakePlayer hero, BlockPos center) {
        List<String> bad = new ArrayList<>();
        List<Mob> mobs = new ArrayList<>();
        String notes = "";
        try {
            reset(hero, center);
            power(bad, level, hero, center, mobs);
            notes = turns(bad, level, hero, center, mobs);
            pack(bad, level, hero, center, mobs);
            leap(bad, level, hero, center, mobs);
            notes += " " + ranged(bad, level, hero, center, mobs);
            var trap = net.minecraft.world.entity.EntityType.SKELETON_HORSE.create(level);
            trap.setTrap(true);
            trap.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 8.5, 0, 0);
            if (level.addFreshEntity(trap)) {
                bad.add("a skeleton trap horse could be added to the overworld");
                trap.discard();
            }
        } finally {
            mobs.forEach(m -> {
                AttackTokens.release(m, hero);
                m.discard();
            });
            level.getEntitiesOfClass(ThrownPotion.class, new AABB(center).inflate(40)).forEach(Entity::discard);
            reset(hero, center);
        }
        return (bad.isEmpty() ? "OK" : "FAIL " + bad) + " " + notes.trim();
    }

    private static void reset(FakePlayer hero, BlockPos center) {
        hero.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0, 0);
        hero.setHealth(hero.getMaxHealth());
        hero.setDeltaMovement(0, 0, 0);
        hero.removeAllEffects();
    }

    private static <T extends Mob> T spawn(ServerLevel level, net.minecraft.world.entity.EntityType<T> type, BlockPos center,
            double dx, double dz, List<Mob> mobs) {
        T mob = type.create(level);
        mob.moveTo(center.getX() + 0.5 + dx, center.getY(), center.getZ() + 0.5 + dz, 0, 0);
        mob.setOnGround(true);
        level.addFreshEntity(mob);
        mobs.add(mob);
        return mob;
    }

    private static void tick(Mob mob) {
        mob.tickCount++; // the level does this when it ticks entities
        mob.tick();
    }

    /** Town-margin enemies keep base stats; a powered enemy gets the health, damage and XP numbers. */
    private static void power(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Mob> mobs) {
        Wilds.GraveKnight k = spawn(level, ModEnemies.GRAVE_KNIGHT.get(), center, 4, 4, mobs);
        if (k.getAttributeValue(Attributes.STEP_HEIGHT) < 1.0) bad.add("grave knight can't walk up a block (step " + k.getAttributeValue(Attributes.STEP_HEIGHT) + ")");
        int tier = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.tierAt(level.getServer(), k.blockPosition());
        if (tier == 0 && k.getPersistentData().contains(EnemyBrain.POWER_TAG)) bad.add("an enemy by town got scaled");
        if (tier > 0 && !k.getPersistentData().contains(EnemyBrain.POWER_TAG)) bad.add("an enemy in ring " + tier + " wasn't scaled");
        double base = k.getAttribute(Attributes.MAX_HEALTH).getBaseValue();
        EnemyBrain.applyPower(k, 17);
        double want = base * EnemyPower.healthMultiplier(17);
        if (Math.abs(k.getMaxHealth() - want) > 0.5) bad.add("Lv 17 health " + k.getMaxHealth() + ", want " + want);
        if (k.getHealth() < k.getMaxHealth() - 0.01) bad.add("powered enemy not at full health");
        var hit = new LivingIncomingDamageEvent(hero, new DamageContainer(level.damageSources().mobAttack(k), 4f));
        EnemyBrain.onIncomingDamage(hit);
        double dmg = 4 * EnemyPower.damageMultiplier(17);
        if (Math.abs(hit.getAmount() - dmg) > 0.01) bad.add("Lv 17 hit " + hit.getAmount() + ", want " + dmg);
        double xp = EnemyBrain.xpHealth(k);
        if (xp <= base || xp >= k.getMaxHealth()) bad.add("XP health " + xp + " not between base and scaled");
        EnemyBrain.applyPower(k, 17);
        if (Math.abs(k.getMaxHealth() - want) > 0.5) bad.add("power applied twice stacks (" + k.getMaxHealth() + ")");
        k.discard();
    }

    private static SmartMeleeGoal melee(Mob mob) {
        for (WrappedGoal g : mob.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof SmartMeleeGoal s) return s;
        }
        return null;
    }

    /**
     * Four knights on one target: at most two hold a turn, swings land only after a wind-up, the others circle.
     * The target is a still iron golem, because nothing can hurt a fake player (FakePlayer.isInvulnerableTo).
     */
    private static String turns(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Mob> mobs) {
        net.minecraft.world.entity.animal.IronGolem dummy = spawn(level, net.minecraft.world.entity.EntityType.IRON_GOLEM, center, 0, 4, mobs);
        dummy.setNoAi(true);
        dummy.setHealth(dummy.getMaxHealth());
        List<Mob> pack = new ArrayList<>();
        double[][] at = {{2.6, 4}, {-2.6, 4}, {0, 6.6}, {0, 1.4}};
        for (double[] p : at) {
            Wilds.GraveKnight k = spawn(level, ModEnemies.GRAVE_KNIGHT.get(), center, p[0], p[1], mobs);
            k.setTarget(dummy);
            pack.add(k);
            if (melee(k) == null) bad.add("grave knight has no smart melee goal");
        }
        int maxTurns = 0, firstHit = -1, hits = 0;
        float last = dummy.getHealth();
        for (int t = 0; t < 100; t++) {
            for (Mob m : pack) tick(m);
            maxTurns = Math.max(maxTurns, AttackTokens.count(dummy, level.getGameTime()));
            if (dummy.getHealth() < last) {
                hits++;
                if (firstHit < 0) firstHit = t;
            }
            dummy.invulnerableTime = 0;
            dummy.setDeltaMovement(0, 0, 0);
            last = dummy.getHealth();
        }
        int swings = 0;
        for (Mob m : pack) {
            SmartMeleeGoal g = melee(m);
            if (g != null) swings += g.swings();
        }
        if (maxTurns > EnemyPower.ATTACKERS_PER_TARGET) bad.add(maxTurns + " knights had a turn at once");
        if (maxTurns < 1) bad.add("no knight took a turn");
        if (swings < 2) bad.add("only " + swings + " swings in 5 s");
        if (hits < 1) bad.add("no swing landed on a target standing still");
        if (firstHit >= 0 && firstHit < 4) bad.add("first hit landed with no wind-up (tick " + firstHit + ")");
        for (Mob m : pack) {
            AttackTokens.release(m, dummy);
            m.discard();
        }
        dummy.discard();
        return "turns " + maxTurns + ", swings " + swings + ", landed " + hits + ", first at tick " + firstHit;
    }

    /** One engaged enemy calls the idle ones of its kind; elves stay out of it. */
    private static void pack(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Mob> mobs) {
        Wilds.GraveKnight a = spawn(level, ModEnemies.GRAVE_KNIGHT.get(), center, 3, 6, mobs);
        Wilds.GraveKnight b = spawn(level, ModEnemies.GRAVE_KNIGHT.get(), center, -6, 10, mobs);
        GreenwoodArcher elf = spawn(level, ModEnemies.GREENWOOD_ARCHER.get(), center, 6, 10, mobs);
        a.setTarget(hero);
        int joined = EnemyBrain.alertPack(a, hero);
        if (b.getTarget() != hero) bad.add("pack mate didn't join (" + joined + " joined)");
        if (elf.getTarget() == hero) bad.add("a neutral elf joined a knight's fight");
    }

    /** A stuck enemy leaps toward a hero up on a ledge. */
    private static void leap(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Mob> mobs) {
        Wilds.GraveKnight k = spawn(level, ModEnemies.GRAVE_KNIGHT.get(), center, 3, 0, mobs);
        hero.moveTo(center.getX() + 0.5, center.getY() + 3, center.getZ() + 0.5, 0, 0);
        k.setOnGround(true);
        if (!EnemyBrain.leapAt(k, hero)) bad.add("knight didn't leap");
        else {
            if (k.getDeltaMovement().y < 0.8) bad.add("leap too low for a 3-block ledge (dy " + k.getDeltaMovement().y + ")");
            if (k.getDeltaMovement().x >= 0) bad.add("leapt away from the hero");
        }
        reset(hero, center);
    }

    /** A Bog Crone you walk up to backs off, and still casts from range. */
    private static String ranged(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Mob> mobs) {
        Wilds.BogCrone crone = spawn(level, ModEnemies.BOG_CRONE.get(), center, 0, 3, mobs);
        crone.setTarget(hero);
        SmartRangedGoal<?> goal = null;
        for (WrappedGoal g : crone.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof SmartRangedGoal<?> s) goal = s;
        }
        if (goal == null) {
            bad.add("bog crone has no smart ranged goal");
            return "";
        }
        double start = crone.distanceTo(hero);
        for (int t = 0; t < 80; t++) {
            tick(crone);
            reset(hero, center);
        }
        double end = crone.distanceTo(hero);
        if (end < start + 1.0) bad.add("crone didn't back off (" + String.format("%.1f -> %.1f", start, end) + ")");
        if (goal.casts() < 1) bad.add("crone never cast in 4 s");
        return String.format("crone %.1f -> %.1f blocks, %d casts", start, end, goal.casts());
    }
}
