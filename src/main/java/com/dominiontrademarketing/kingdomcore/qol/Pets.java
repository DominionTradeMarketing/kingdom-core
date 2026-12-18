package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.mixin.server.ChunkMapAccess;
import com.dominiontrademarketing.kingdomcore.mixin.server.TrackedEntityAccess;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Players' pets (tamed wolves, cats, parrots, horses: anything with an owner). Play test 2026-12-18: a friend's
 * tamed dogs were invisible in town and bit the person. Vanilla tamed wolves attack whoever hurts their owner or
 * whoever their owner hits, and with pvp on that includes other players, so a stray swing (or a hit on a dog you
 * can't see) set them off.
 * <ul>
 * <li>Pets never pick a player, a companion or another player's pet as a target, and never hurt them.</li>
 * <li>Players never hurt pets (no griefing a friend's dog, no stray sweep making it angry).</li>
 * <li>Every pet near a player is checked every 2 seconds: if the server isn't sending it to that player (so it
 * would be invisible to them while still there), it is sent again. Each fix is logged as PET_RESYNC.</li>
 * <li>The town never clears or drops pets when it is rebuilt or loads (town/TownBuilder, town/TownMobs).</li>
 * </ul>
 */
public final class Pets {
    /** How often (ticks) pets near players are checked for being shown. */
    private static final int CHECK_EVERY = 40;
    /** How far from a player (blocks) pets are checked. Well inside the 10-chunk tracking range of animals. */
    private static final double CHECK_RANGE = 48;

    /** Fixes made since the server started (boot check and logs). */
    static int resyncs = 0;

    private Pets() {}

    public static void register(IEventBus bus) {
        bus.addListener(EventPriority.HIGH, Pets::onChangeTarget);
        bus.addListener(EventPriority.HIGH, Pets::onIncomingDamage);
        bus.addListener(Pets::onServerTick);
    }

    /** True for an entity a player owns: a tamed wolf, cat or parrot, a tamed horse, a mount. */
    public static boolean isPet(Entity e) {
        if (e instanceof TamableAnimal t) return t.isTame() && t.getOwnerUUID() != null;
        return e instanceof OwnableEntity o && o.getOwnerUUID() != null;
    }

    /** What a pet must leave alone: players, companions and other pets. */
    static boolean offLimits(Entity e) {
        return e instanceof Player || e instanceof CompanionEntity || isPet(e);
    }

    private static void onChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity pet = event.getEntity();
        if (pet.level().isClientSide() || !isPet(pet)) return;
        LivingEntity target = event.getNewAboutToBeSetTarget();
        if (target != null && offLimits(target)) {
            event.setCanceled(true);
            calm(pet);
        }
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || !blocked(attacker, victim)) return;
        event.setCanceled(true);
        calm(attacker);
        calm(victim);
    }

    /**
     * Whether a hit is stopped: a pet biting a player, a companion or another pet, or a player (sword, arrow, skill)
     * hitting a pet, which then doesn't turn on them either.
     */
    static boolean blocked(Entity attacker, Entity victim) {
        if (attacker == victim) return false;
        return isPet(attacker) && offLimits(victim) || attacker instanceof Player && isPet(victim);
    }

    /** Drops a pet's grudge against a player or pet: no target, no anger (wolves' red eyes). */
    static void calm(Entity e) {
        if (!(e instanceof Mob mob)) return;
        LivingEntity t = mob.getTarget();
        if (t != null && offLimits(t)) mob.setTarget(null);
        if (mob instanceof NeutralMob angry && angry.getPersistentAngerTarget() != null) {
            Entity at = mob.level() instanceof ServerLevel level ? level.getEntity(angry.getPersistentAngerTarget()) : null;
            if (at == null || offLimits(at)) angry.stopBeingAngry();
        }
        if (mob.getLastHurtByMob() != null && offLimits(mob.getLastHurtByMob())) mob.setLastHurtByMob(null);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_EVERY != 0) return;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) continue;
            resync(level);
        }
    }

    /**
     * Makes sure every pet near a player is being sent to that player. Returns how many fixes were made: a pet the
     * server had stopped tracking altogether (invisible to everyone) counts once, and so does each player who wasn't
     * being sent a pet in range.
     */
    public static int resync(ServerLevel level) {
        return resync(level, level.players());
    }

    static int resync(ServerLevel level, List<? extends ServerPlayer> players) {
        ChunkMapAccess map = (ChunkMapAccess) level.getChunkSource().chunkMap;
        Set<Entity> seen = new HashSet<>();
        int fixed = 0;
        for (ServerPlayer p : players) {
            List<Mob> pets = level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(CHECK_RANGE),
                    e -> e.isAlive() && !e.isRemoved() && isPet(e));
            for (Mob pet : pets) {
                // a pet that is ticking (it walks, it bites) but that no tracker sends anywhere: start sending it
                if (seen.add(pet) && map.kingdom_core$entityMap().get(pet.getId()) == null) {
                    map.kingdom_core$addEntity(pet);
                    fixed++;
                    resyncs++;
                    KingdomCore.LOGGER.warn("PET_RESYNC {} owned by {} at {} wasn't being sent to any player; tracking it again",
                            pet.getType().toShortString(), ownerName(level, pet), pet.blockPosition().toShortString());
                }
                if (p.connection == null) continue; // boot check fake players have no connection
                Object tracker = map.kingdom_core$entityMap().get(pet.getId());
                if (!(tracker instanceof TrackedEntityAccess t) || t.kingdom_core$seenBy().contains(p.connection)) continue;
                t.kingdom_core$updatePlayer(p);
                if (t.kingdom_core$seenBy().contains(p.connection)) {
                    fixed++;
                    resyncs++;
                    KingdomCore.LOGGER.warn("PET_RESYNC {} owned by {} at {} was in range of {} but not shown to them; sent again",
                            pet.getType().toShortString(), ownerName(level, pet), pet.blockPosition().toShortString(),
                            p.getGameProfile().getName());
                }
            }
        }
        return fixed;
    }

    private static String ownerName(ServerLevel level, Entity pet) {
        UUID id = pet instanceof OwnableEntity o ? o.getOwnerUUID() : null;
        if (id == null) return "nobody";
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(id);
        return owner != null ? owner.getGameProfile().getName() : id.toString();
    }

    // ------------------------------------------------------------ boot check

    /**
     * Boot check: a wolf tamed by {@code owner} never targets or hurts {@code other} (even after {@code other} hits
     * the owner, or the owner hits {@code other}), {@code other} can't hurt the wolf, the wolf still fights a monster,
     * the town keeps pets when it loads, and a pet the server lost track of is tracked again.
     */
    public static String selfTest(ServerLevel level, ServerPlayer owner, ServerPlayer other) {
        List<String> bad = new ArrayList<>();
        var wolf = net.minecraft.world.entity.EntityType.WOLF.create(level);
        var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        if (wolf == null || zombie == null) return "FAIL could not make a wolf and a zombie";
        try {
            wolf.moveTo(owner.getX() + 1, owner.getY(), owner.getZ(), 0, 0);
            wolf.tame(owner);
            level.addFreshEntity(wolf);
            if (!isPet(wolf)) bad.add("tamed wolf not seen as a pet");

            // the owner and a friend trade hits (pvp): the wolf would defend its owner
            owner.setLastHurtByMob(other);
            owner.setLastHurtMob(other);
            wolf.setTarget(other);
            if (wolf.getTarget() == other) bad.add("wolf took a player as its target");
            wolf.setTarget(owner);
            if (wolf.getTarget() == owner) bad.add("wolf took its owner as its target");
            wolf.setPersistentAngerTarget(other.getUUID());
            calm(wolf);
            if (wolf.getPersistentAngerTarget() != null) bad.add("wolf stayed angry at a player");
            if (!blocked(wolf, other)) bad.add("wolf bite on a player not stopped");
            if (!blocked(wolf, owner)) bad.add("wolf bite on its owner not stopped");
            if (!blocked(other, wolf) || !blocked(owner, wolf)) bad.add("player hit on a pet not stopped");
            if (blocked(wolf, zombie) || blocked(zombie, wolf)) bad.add("pet vs monster hits stopped");

            float wolfHp = wolf.getHealth();
            wolf.invulnerableTime = 0;
            wolf.hurt(level.damageSources().playerAttack(other), 4f);
            if (wolf.getHealth() < wolfHp) bad.add("a player hurt someone's pet");
            if (wolf.getTarget() == other || wolf.getLastHurtByMob() == other) bad.add("wolf turned on the player who hit it");
            wolf.invulnerableTime = 0;
            wolf.hurt(level.damageSources().mobAttack(zombie), 2f);
            if (wolf.getHealth() >= wolfHp) bad.add("a monster couldn't hurt the pet (check is broken)");

            // still a good dog against monsters
            zombie.moveTo(owner.getX() - 1, owner.getY(), owner.getZ(), 0, 0);
            zombie.setNoAi(true);
            level.addFreshEntity(zombie);
            wolf.setTarget(zombie);
            if (wolf.getTarget() != zombie) bad.add("wolf can't target a monster");
            float zHp = zombie.getHealth();
            zombie.invulnerableTime = 0;
            zombie.hurt(level.damageSources().mobAttack(wolf), 4f);
            if (zombie.getHealth() >= zHp) bad.add("wolf bite didn't hurt a monster");

            // the town never drops pets as stray animals when their chunk loads
            if (com.dominiontrademarketing.kingdomcore.town.TownMobs.purgeable(wolf)) bad.add("town would remove a pet on load");
            var stray = net.minecraft.world.entity.EntityType.WOLF.create(level);
            if (stray != null && !com.dominiontrademarketing.kingdomcore.town.TownMobs.purgeable(stray)) bad.add("town keeps untamed strays");

            // a pet the server stopped tracking (invisible to everyone) is tracked again
            ChunkMapAccess map = (ChunkMapAccess) level.getChunkSource().chunkMap;
            if (map.kingdom_core$entityMap().get(wolf.getId()) == null) bad.add("wolf not tracked after spawning");
            map.kingdom_core$removeEntity(wolf);
            if (map.kingdom_core$entityMap().get(wolf.getId()) != null) bad.add("could not untrack the wolf for the test");
            int before = resyncs;
            resync(level, List.of(owner));
            if (map.kingdom_core$entityMap().get(wolf.getId()) == null) bad.add("lost wolf not tracked again");
            if (resyncs == before) bad.add("resync not counted");
            int again = resync(level, List.of(owner));
            if (again != 0) bad.add("resync fixed " + again + " things on a second pass with nothing wrong");
        } finally {
            wolf.discard();
            zombie.discard();
        }
        return (bad.isEmpty() ? "OK" : "FAIL " + bad) + " resyncs=" + resyncs;
    }
}
