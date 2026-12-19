package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.Set;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * The overworld's wild monsters are our own enemies. Vanilla hostiles only spawn on their own when our content
 * uses them: spiders (Venom Tracks, Spider Nest), slimes (swamp bounties) and cave spiders (mineshaft spawners,
 * The Poison Coil). No creepers, zombies, skeletons, endermen, witches, drowned or phantoms (person, 2026-12-17:
 * "a billion normal mobs outside... no creepers at all").
 * <p>Only wild spawn kinds are blocked (natural, world generation, patrols, spawners, reinforcements, jockeys,
 * structures). Commands, spawn eggs, our raids and boss summons still work. The Nether and the End keep vanilla.
 * Cancelling the spawn (rather than removing vanilla from the biome lists) keeps our enemies' share of the
 * spawner the same, so nights don't fill up with them instead.
 */
public final class VanillaSpawns {
    /** Vanilla hostiles our quests and bounties use. */
    public static final Set<EntityType<?>> ALLOWED = Set.of(EntityType.SPIDER, EntityType.SLIME, EntityType.CAVE_SPIDER);
    private static final Set<MobSpawnType> WILD = Set.of(MobSpawnType.NATURAL, MobSpawnType.CHUNK_GENERATION,
            MobSpawnType.PATROL, MobSpawnType.SPAWNER, MobSpawnType.TRIAL_SPAWNER, MobSpawnType.REINFORCEMENT,
            MobSpawnType.JOCKEY, MobSpawnType.STRUCTURE);

    private VanillaSpawns() {}

    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getLevel().getLevel() instanceof ServerLevel level)) return;
        if (blocks(level, event.getEntity(), event.getSpawnType())) event.setSpawnCancelled(true);
    }

    /** Whether this spawn is a vanilla hostile the overworld no longer has (also used by the boot check). */
    public static boolean blocks(Level level, Entity e, MobSpawnType type) {
        if (!level.dimension().equals(Level.OVERWORLD) || !(e instanceof Enemy)) return false;
        // the Warden one-shots players and skips our progression: ancient cities already built keep their loot, not him
        if (e.getType() == EntityType.WARDEN && type == MobSpawnType.TRIGGERED) return true;
        if (!WILD.contains(type)) return false;
        if (ALLOWED.contains(e.getType())) return false;
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace().equals("minecraft");
    }

    /**
     * Skeleton traps (play test 2026-12-18, "They spawned in town": a thunderstorm dropped a trap horse inside the
     * walls and it sprang into four skeleton horsemen). The game adds the trap horse and its riders directly, with
     * no spawn event, so the rule above never saw them. A new trap horse is refused, and one already saved in the
     * world is defused when it loads (it stays as a plain skeleton horse).
     */
    public static void onJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        if (!(event.getEntity() instanceof net.minecraft.world.entity.animal.horse.SkeletonHorse horse) || !horse.isTrap()) return;
        if (event.loadedFromDisk()) horse.setTrap(false);
        else event.setCanceled(true);
    }

    /** Phantoms don't go through the spawn event: turn off insomnia. */
    public static void onServerStarted(ServerStartedEvent event) {
        event.getServer().getGameRules().getRule(GameRules.RULE_DOINSOMNIA).set(false, event.getServer());
    }
}
