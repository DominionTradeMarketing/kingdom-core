package com.dominiontrademarketing.kingdomcore.skills;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Boot check part: skills indoors and on rough ground. The main skill check casts everything on a flat platform under
 * open sky, which is how Arrow Rain shipped with arrows that started above the ceiling. This builds a small room and
 * checks that ground-aimed skills land inside it, that shots stop at walls and that teleports never end inside a block.
 */
public final class SkillTerrainSelfTest {
    private SkillTerrainSelfTest() {}

    public static String run(ServerLevel level, ServerPlayer hero, BlockPos center) {
        List<String> bad = new ArrayList<>();
        BlockPos o = center.offset(0, -14, 0);
        Vec3 heroBack = hero.position();
        float yaw = hero.getYRot(), pitch = hero.getXRot();
        List<Entity> made = new ArrayList<>();
        try {
            arrowRain(level, hero, o, made, bad);
            aiming(level, hero, o, bad);
            piercingShot(level, hero, o, made, bad);
            shadowStep(level, hero, o, made, bad);
            groundWave(level, o, bad);
            taunt(level, hero, o, made, bad);
            aimHelpLimits(level, hero, o, made, bad);
        } finally {
            made.forEach(Entity::discard);
            rainArrows(level, o).forEach(Entity::discard);
            fill(level, o, -6, 0, -6, 6, 7, 6, false);
            hero.moveTo(heroBack.x, heroBack.y, heroBack.z, yaw, pitch);
            hero.setDeltaMovement(0, 0, 0);
            hero.removeAllEffects();
        }
        return bad.isEmpty() ? "OK Arrow Rain under 3-high and 2-high ceilings and in the open, aim at walls and ceilings, Piercing Shot stops at walls, skill aim help 8 degrees off, "
                + "Shadow Step against a wall under a low ceiling, Earthshatter climbs a step and stops at a wall, Taunt with nothing near, "
                + "aim help skips enemies far off the crosshair or behind a wall" : "FAIL " + bad;
    }

    // ------------------------------------------------------------ parts

    private static void arrowRain(ServerLevel level, ServerPlayer hero, BlockPos o, List<Entity> made, List<String> bad) {
        // A room 3 blocks high: arrows start under the ceiling and still hit.
        // The enemy stands mid-room so the whole circle is under the roof.
        room(level, o, 4);
        Mob dummy = dummy(level, o, 0.5, 0.5, made);
        stand(hero, o, 0.5, -5.5);
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, dummy.getEyePosition());
        Vec3 target = Abilities.groundTarget(hero, 30);
        if (target.distanceTo(dummy.position()) > 0.2) bad.add("ground target isn't the enemy looked at (" + target + ")");
        float before = dummy.getHealth();
        ArcherSkills.rainWave(hero, level, target);
        List<Arrow> arrows = rainArrows(level, o);
        if (arrows.isEmpty()) bad.add("Arrow Rain made no arrows in a 3-high room");
        for (Arrow a : arrows) {
            if (a.getY() >= o.getY() + 4 || a.getY() <= o.getY() + 1) bad.add("Arrow Rain arrow started outside the room at y " + (a.getY() - o.getY()));
            if (!level.getBlockState(a.blockPosition()).isAir()) bad.add("Arrow Rain arrow started inside a block");
        }
        fly(arrows);
        if (dummy.getHealth() >= before) bad.add("Arrow Rain did no damage under a 3-high ceiling");
        arrows.forEach(Entity::discard);

        // A tunnel 2 blocks high: no room for an arrow to fall, the enemy is hit all the same.
        room(level, o, 3);
        dummy.setHealth(dummy.getMaxHealth());
        dummy.invulnerableTime = 0;
        ArcherSkills.rainWave(hero, level, dummy.position());
        if (dummy.getHealth() >= dummy.getMaxHealth()) bad.add("Arrow Rain did no damage under a 2-high ceiling");
        for (Arrow a : rainArrows(level, o)) {
            if (!level.getBlockState(a.blockPosition()).isAir()) bad.add("Arrow Rain arrow started inside a block in a 2-high tunnel");
            a.discard();
        }

        // Open sky: arrows fall from well above and hit.
        room(level, o, -1);
        dummy.setHealth(dummy.getMaxHealth());
        dummy.invulnerableTime = 0;
        ArcherSkills.rainWave(hero, level, dummy.position());
        arrows = rainArrows(level, o.above(2));
        // A knocked-back enemy (the hit above pushed this one) is still hit: arrows don't lead their target.
        if (arrows.stream().noneMatch(a -> a.getY() > dummy.getY() + 10)) bad.add("Arrow Rain in the open doesn't fall from the sky");
        fly(arrows);
        if (dummy.getHealth() >= dummy.getMaxHealth()) bad.add("Arrow Rain did no damage in the open");
        arrows.forEach(Entity::discard);
        dummy.discard();
    }

    private static void aiming(ServerLevel level, ServerPlayer hero, BlockPos o, List<String> bad) {
        // Looking at a wall: the skill lands on the floor in front of it, not in the wall.
        room(level, o, 5);
        fill(level, o, -6, 1, 5, 6, 4, 5, true);
        stand(hero, o, 0.5, -2.5);
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(o.getX() + 0.5, o.getY() + 3.2, o.getZ() + 5));
        Vec3 atWall = Abilities.groundTarget(hero, 30);
        if (Math.abs(atWall.y - (o.getY() + 1)) > 0.01 || atWall.z >= o.getZ() + 5) bad.add("aiming at a wall doesn't land on the floor before it (" + rel(atWall, o) + ")");
        ArcherSkills.rainWave(hero, level, atWall);
        for (Arrow a : rainArrows(level, o)) {
            if (!level.getBlockState(a.blockPosition()).isAir()) bad.add("Arrow Rain by a wall put an arrow inside the wall");
            a.discard();
        }
        // Looking at the ceiling: the skill lands on the floor under that spot.
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(o.getX() + 0.5, o.getY() + 5, o.getZ() + 1.5));
        Vec3 atCeiling = Abilities.groundTarget(hero, 30);
        if (Math.abs(atCeiling.y - (o.getY() + 1)) > 0.01) bad.add("aiming at a ceiling doesn't land on the floor below (" + rel(atCeiling, o) + ")");
    }

    private static void piercingShot(ServerLevel level, ServerPlayer hero, BlockPos o, List<Entity> made, List<String> bad) {
        room(level, o, 5);
        fill(level, o, -1, 1, 1, 1, 4, 1, true);
        Mob dummy = dummy(level, o, 0.5, 3.5, made);
        stand(hero, o, 0.5, -2.5);
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, dummy.getEyePosition());
        ArcherSkills.piercingShot(hero);
        if (dummy.getHealth() < dummy.getMaxHealth()) bad.add("Piercing Shot hit an enemy through a wall");
        fill(level, o, -1, 1, 1, 1, 4, 1, false);
        ArcherSkills.piercingShot(hero);
        if (dummy.getHealth() >= dummy.getMaxHealth()) bad.add("Piercing Shot missed an enemy in a clear line");
        // Aim help: 8 degrees off to the side (about 1.3 blocks at 9) still snaps onto the enemy, for the
        // line and for ground skills (Arrow Rain, Meteor, Blizzard).
        stand(hero, o, 0.5, -5.5);
        Vec3 eye = dummy.getEyePosition();
        double off = Math.tan(Math.toRadians(8)) * eye.distanceTo(hero.getEyePosition());
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, eye.add(off, 0, 0));
        dummy.setHealth(dummy.getMaxHealth());
        dummy.invulnerableTime = 0;
        ArcherSkills.piercingShot(hero);
        if (dummy.getHealth() >= dummy.getMaxHealth()) bad.add("Piercing Shot aim help missed an enemy 8 degrees off");
        Vec3 assisted = Abilities.groundTarget(hero, 30);
        if (assisted.distanceTo(dummy.position()) > 0.2) bad.add("ground skill aim help missed an enemy 8 degrees off (" + rel(assisted, o) + ")");
        dummy.discard();
    }

    private static void shadowStep(ServerLevel level, ServerPlayer hero, BlockPos o, List<Entity> made, List<String> bad) {
        // The enemy has its back to a wall under a 2-high ceiling: you land beside it, not in the wall or the roof.
        room(level, o, 3);
        fill(level, o, -6, 1, 5, 6, 2, 5, true);
        Mob dummy = dummy(level, o, 0.5, 4.5, made);
        stand(hero, o, 0.5, -2.5);
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, dummy.getEyePosition());
        // A fake player's teleport goes nowhere, so the landing spot itself is checked.
        Vec3 tight = AssassinSkills.stepSpot(hero, level, dummy);
        if (tight == null) {
            bad.add("Shadow Step found no spot with free floor beside the enemy");
        } else {
            if (!level.noCollision(hero, hero.getBoundingBox().move(tight.subtract(hero.position())))) bad.add("Shadow Step lands inside a block at " + rel(tight, o));
            if (Math.abs(tight.y - dummy.getY()) > 0.01) bad.add("Shadow Step lands off the floor at " + rel(tight, o));
            if (tight.distanceTo(dummy.position()) > 2.5) bad.add("Shadow Step lands " + tight.distanceTo(dummy.position()) + " blocks from the enemy");
        }
        if (!AssassinSkills.shadowStep(hero)) bad.add("Shadow Step refused with free floor beside the enemy");
        stand(hero, o, 0.5, -2.5);
        // In the open it is still right behind the enemy.
        room(level, o, -1);
        dummy.moveTo(o.getX() + 0.5, o.getY() + 1, o.getZ() + 2.5, 180, 0);
        dummy.setYHeadRot(180);
        Vec3 spot = AssassinSkills.stepSpot(hero, level, dummy);
        if (spot == null || spot.z <= dummy.getZ() + 0.5) bad.add("Shadow Step in the open isn't behind the enemy (" + (spot == null ? "none" : rel(spot, o)) + ")");
        dummy.discard();
    }

    private static void groundWave(ServerLevel level, BlockPos o, List<String> bad) {
        // A floor that steps up one block, then a wall: the wave climbs the step and stops at the wall.
        room(level, o, -1);
        fill(level, o, -6, 1, 2, 6, 1, 6, true);
        Vec3 start = new Vec3(o.getX() + 0.5, o.getY() + 1, o.getZ() - 2.5);
        List<Vec3> path = Abilities.groundPath(level, start, new Vec3(0, 0, 1), 8);
        if (path.size() != 8 || Math.abs(path.get(7).y - (o.getY() + 2)) > 0.01) bad.add("ground wave didn't climb a one-block step (" + path.size() + " points)");
        fill(level, o, -6, 2, 4, 6, 4, 4, true);
        path = Abilities.groundPath(level, start, new Vec3(0, 0, 1), 8);
        if (path.isEmpty() || path.size() >= 8 || path.stream().anyMatch(v -> v.z >= o.getZ() + 4)) bad.add("ground wave went through a wall (" + path.size() + " points)");
    }

    private static void taunt(ServerLevel level, ServerPlayer hero, BlockPos o, List<Entity> made, List<String> bad) {
        room(level, o, -1);
        stand(hero, o, 0.5, -2.5);
        hero.removeAllEffects();
        // Only checked when the world has put nothing within reach.
        if (Abilities.enemiesNear(hero, hero.position(), 12).isEmpty()) {
            if (BastionSkills.taunt(hero)) bad.add("Taunt went on cooldown with nothing to taunt");
            if (hero.hasEffect(MobEffects.DAMAGE_RESISTANCE)) bad.add("Taunt gave Resistance with nothing to taunt");
        }
        Mob dummy = dummy(level, o, 0.5, 3.5, made);
        if (!BastionSkills.taunt(hero) || dummy.getTarget() != hero) bad.add("Taunt didn't pull an enemy 6 blocks away");
        dummy.discard();
    }

    // ------------------------------------------------------------ helpers

    /** An empty 13 x 13 room on a stone floor; {@code ceilingAt} is the layer of its roof above the floor, or -1 for open sky. */
    private static void room(ServerLevel level, BlockPos o, int ceilingAt) {
        fill(level, o, -6, 1, -6, 6, 7, 6, false);
        fill(level, o, -6, 0, -6, 6, 0, 6, true);
        if (ceilingAt > 0) fill(level, o, -6, ceilingAt, -6, 6, ceilingAt, 6, true);
    }

    private static void aimHelpLimits(ServerLevel level, ServerPlayer hero, BlockPos o, List<Entity> made, List<String> bad) {
        // Targeted skills (Chain Lightning, Death Mark, Feral Leap, Curse Brand) use the aim help: a near miss
        // counts (a mage's C key felt dead when the exact ray missed), aiming far off or through a wall does not.
        room(level, o, 6);
        Mob dummy = dummy(level, o, 0.5, 4.5, made);
        stand(hero, o, 0.5, -5.5);
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, dummy.getEyePosition().add(1.4, 0, 0));
        if (Abilities.lookTarget(hero, 20) != null) bad.add("aim check: the near miss already hits the exact ray, move it further off");
        if (Abilities.assistTarget(hero, 20) != dummy) bad.add("a targeted skill aimed just beside an enemy finds no target");
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, dummy.getEyePosition().add(5, 0, 0));
        if (Abilities.assistTarget(hero, 20) != null) bad.add("a targeted skill aimed well away from an enemy still locks onto it");
        hero.lookAt(EntityAnchorArgument.Anchor.EYES, dummy.getEyePosition().add(1.4, 0, 0));
        fill(level, o, -6, 1, 1, 6, 5, 1, true);
        if (Abilities.assistTarget(hero, 20) != null) bad.add("a targeted skill locks onto an enemy behind a wall");
        fill(level, o, -6, 1, 1, 6, 5, 1, false);
        dummy.discard();
    }

    private static void fill(ServerLevel level, BlockPos o, int x0, int y0, int z0, int x1, int y1, int z1, boolean stone) {
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(x0, y0, z0), o.offset(x1, y1, z1))) {
            level.setBlock(pos, (stone ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
    }

    private static void stand(ServerPlayer hero, BlockPos o, double dx, double dz) {
        hero.moveTo(o.getX() + dx, o.getY() + 1, o.getZ() + dz, 0, 0);
        hero.setDeltaMovement(0, 0, 0);
    }

    /** A husk that stands still, facing the player's side of the room. */
    private static Mob dummy(ServerLevel level, BlockPos o, double dx, double dz, List<Entity> made) {
        Mob m = EntityType.HUSK.create(level);
        if (m == null) throw new IllegalStateException("no husk");
        m.moveTo(o.getX() + dx, o.getY() + 1, o.getZ() + dz, 180, 0);
        m.setYHeadRot(180);
        m.setNoAi(true);
        m.setPersistenceRequired();
        level.addFreshEntity(m);
        made.add(m);
        return m;
    }

    private static List<Arrow> rainArrows(ServerLevel level, BlockPos o) {
        return level.getEntitiesOfClass(Arrow.class, new AABB(o).inflate(8, 20, 8), a -> a.getTags().contains(ArcherSkills.RAIN));
    }

    /** Flies the arrows by hand: this check runs inside one server tick. */
    private static void fly(List<Arrow> arrows) {
        for (int i = 0; i < 10; i++) {
            for (Arrow a : arrows) {
                if (!a.isRemoved()) a.tick();
            }
        }
    }

    private static String rel(Vec3 v, BlockPos o) {
        return String.format("%.2f %.2f %.2f", v.x - o.getX(), v.y - o.getY(), v.z - o.getZ());
    }
}
