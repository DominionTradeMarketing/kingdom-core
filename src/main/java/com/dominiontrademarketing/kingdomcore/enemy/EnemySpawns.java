package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.DepthLayers;
import com.dominiontrademarketing.kingdomcore.rules.EnemyRings;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;

/**
 * Natural spawn rules for world enemies. Biomes come from the biome modifier files; this adds
 * how far from town each tier may appear (see {@link EnemyRings}), plus extra rules like "caves only".
 * Spawn eggs, spawners and commands ignore the rings.
 */
public final class EnemySpawns {
    private static int centerX, centerZ;
    private static long centerCheckedAt = Long.MIN_VALUE;
    private static final Map<UUID, Integer> LAST_TIER = new HashMap<>();

    private EnemySpawns() {}

    @FunctionalInterface
    interface Extra {
        boolean test(ServerLevelAccessor level, BlockPos pos, RandomSource random);
    }

    private static final Extra ANYWHERE = (l, p, r) -> true;
    private static final Extra SURFACE = (l, p, r) -> l.canSeeSky(p);
    /**
     * Gloom Slimes (the mage's tier 3 gear part): any cave or roofed spot at any depth and in any light, and open
     * ground once it's dark. They used to need a dark cave below Y 40 (the Hollows), and a mage spent an hour
     * finding none (2026-12-18). The other cave enemies keep their depth layers (rules/DepthLayers): their
     * hints say how deep.
     */
    private static final Extra GLOOM = (l, p, r) -> roofed(l, p) || l.getMaxLocalRawBrightness(p) <= 4;

    /** Under at least a few blocks of roof (caves, overhangs), going by the terrain height so it needs no light data. */
    public static boolean roofed(ServerLevelAccessor level, BlockPos pos) {
        return pos.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) - 3;
    }

    /** Extra words for the "where" hints of enemies whose rule isn't plain caves or plain night. */
    private static final Map<EntityType<?>, String> NOTES = new HashMap<>();

    /** "in caves, or anywhere at night" for enemies with a special rule, else null. */
    @javax.annotation.Nullable
    public static String note(EntityType<?> type) {
        return NOTES.get(type);
    }

    /**
     * Underground only (no sky, a few blocks under the ground top: world/Depths), at or below {@code maxY}. The
     * layers give each cave enemy its depth (rules/DepthLayers): goblins anywhere underground, gloom slimes from the
     * Hollows down, Duskblades in the Deeprock and below, crystal golems in the Abyss.
     */
    record Caves(int maxY) implements Extra {
        @Override
        public boolean test(ServerLevelAccessor l, BlockPos p, RandomSource r) {
            return p.getY() <= maxY && !l.canSeeSky(p)
                    && p.getY() < l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) - DepthLayers.UNDER;
        }
    }

    private static final Extra UNDERGROUND = new Caves(Integer.MAX_VALUE);
    private static final Extra HOLLOWS_DOWN = new Caves(DepthLayers.Layer.HOLLOWS.top);
    private static final Extra DEEPROCK_DOWN = new Caves(DepthLayers.Layer.DEEPROCK.top);
    private static final Extra ABYSS = new Caves(DepthLayers.Layer.ABYSS.top);

    /**
     * Where each world enemy lives, for the quest tracker ("head out to tier 2 lands") and the quest hunt helper.
     * Filled when spawn rules are registered; vanilla spiders and slimes are tier 1 (see WildsSpawner).
     */
    public record SpawnInfo(int tier, boolean caves, boolean night, int maxY) {
        public SpawnInfo(int tier, boolean caves, boolean night) {
            this(tier, caves, night, Integer.MAX_VALUE);
        }

        /** Where to look underground, for quest hints: "" for anywhere, else the layer it starts in. */
        public String depthHint() {
            if (!caves || maxY == Integer.MAX_VALUE) return caves ? "in caves" : "";
            return "deep in caves, " + DepthLayers.at(maxY, true).title + " and below (y " + maxY + ")";
        }
    }

    private static final Map<EntityType<?>, SpawnInfo> INFO = new HashMap<>();

    /** Spawn facts for an enemy, or null for things that don't spawn in the wild by our rules (bosses, animals, Twilight Forest). */
    @javax.annotation.Nullable
    public static SpawnInfo info(EntityType<?> type) {
        if (type == EntityType.SPIDER || type == EntityType.SLIME) return new SpawnInfo(1, false, false);
        // Cave spiders only come from mineshaft spawners naturally, but for quests they're brought to the player
        // anywhere in the wilds (play test 2026-12-18: "It didn't take me to a cave. This is bad gameplay").
        if (type == EntityType.CAVE_SPIDER) return new SpawnInfo(1, false, false);
        return INFO.get(type);
    }

    public static void onRegisterPlacements(RegisterSpawnPlacementsEvent event) {
        // cave enemies spawn in any light: they are underground only anyway, and caves have glow spots and lantern
        // trails now (world/CaveLight), which the pitch-dark rule would turn into enemy-free zones
        monster(event, ModEnemies.GREENWOOD_ARCHER.get(), 2, ANYWHERE, false);
        monster(event, ModEnemies.GREENWOOD_WARDEN.get(), 3, ANYWHERE, false);
        monster(event, ModEnemies.MOSSBACK_TROLL.get(), 2, SURFACE, false);
        monster(event, ModEnemies.DUSKBLADE.get(), 4, DEEPROCK_DOWN, false);
        monster(event, ModEnemies.VAMPIRE_NOBLE.get(), 4, SURFACE, true);
        monster(event, ModEnemies.BLOODTHRALL.get(), 2, SURFACE, true);
        monster(event, ModEnemies.WEREWOLF.get(), 3, SURFACE, true);
        slime(event, ModEnemies.BOG_SLIME.get(), 1, ANYWHERE, false);
        slime(event, ModEnemies.SHALE_SLIME.get(), 2, ANYWHERE, false);
        slime(event, ModEnemies.GLOOM_SLIME.get(), 2, GLOOM, false);
        NOTES.put(ModEnemies.GLOOM_SLIME.get(), "in any cave, or anywhere at night");
        monster(event, ModEnemies.ROAD_BANDIT.get(), 1, SURFACE, false);
        monster(event, ModEnemies.TUNNEL_GOBLIN.get(), 1, UNDERGROUND, false);
        monster(event, ModEnemies.CARRION_GHOUL.get(), 2, SURFACE, true);
        monster(event, ModEnemies.BOG_CRONE.get(), 2, SURFACE, false);
        monster(event, ModEnemies.SUN_CURSED.get(), 2, SURFACE, false);
        monster(event, ModEnemies.HILL_TROLL.get(), 2, SURFACE, false);
        monster(event, ModEnemies.GRAVE_KNIGHT.get(), 3, SURFACE, true);
        monster(event, ModEnemies.WAILING_BANSHEE.get(), 3, SURFACE, true);
        monster(event, ModEnemies.BLIZZARD_WRAITH.get(), 3, SURFACE, false);
        monster(event, ModEnemies.BONE_CALLER.get(), 4, SURFACE, true);
        monster(event, ModEnemies.FROST_TROLL.get(), 4, SURFACE, false);
        slime(event, ModEnemies.SAND_SLIME.get(), 1, SURFACE, false);
        monster(event, ModEnemies.THORNLING.get(), 1, ANYWHERE, false);
        monster(event, ModEnemies.MOSS_WOLF.get(), 2, SURFACE, false);
        monster(event, ModEnemies.THORN_BOAR.get(), 2, SURFACE, false);
        monster(event, ModEnemies.MARSH_WISP.get(), 1, SURFACE, true);
        monster(event, ModEnemies.MIRE_GRABBER.get(), 2, ANYWHERE, false);
        monster(event, ModEnemies.CLIFF_HARPY.get(), 2, SURFACE, false);
        monster(event, ModEnemies.CRYSTAL_GOLEM.get(), 4, ABYSS, false);
        monster(event, ModEnemies.DUNE_SCORPION.get(), 3, SURFACE, false);
        monster(event, ModEnemies.DUNE_BURROWER.get(), 3, SURFACE, false);
        monster(event, ModEnemies.NIGHT_BAT.get(), 1, ANYWHERE, true);
    }

    /** Monsters: vanilla monster rules (dark enough) when {@code needsDark}, otherwise any light, plus the ring. */
    private static <T extends Monster> void monster(RegisterSpawnPlacementsEvent event, EntityType<T> type, int tier, Extra extra, boolean needsDark) {
        INFO.put(type, extra instanceof Caves c ? new SpawnInfo(tier, true, false, c.maxY()) : new SpawnInfo(tier, false, needsDark));
        event.register(type, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (t, level, reason, pos, random) -> {
                    boolean base = needsDark
                            ? Monster.checkMonsterSpawnRules(t, level, reason, pos, random)
                            : Monster.checkAnyLightMonsterSpawnRules(t, level, reason, pos, random);
                    return base && extra.test(level, pos, random) && ringAllows(level, reason, pos, tier);
                },
                RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    private static <T extends Mob> void slime(RegisterSpawnPlacementsEvent event, EntityType<T> type, int tier, Extra extra, boolean needsDark) {
        INFO.put(type, extra instanceof Caves c ? new SpawnInfo(tier, true, false, c.maxY()) : new SpawnInfo(tier, false, needsDark));
        event.register(type, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (t, level, reason, pos, random) -> level.getDifficulty() != Difficulty.PEACEFUL
                        && Mob.checkMobSpawnRules(t, level, reason, pos, random)
                        && (!needsDark || level.getMaxLocalRawBrightness(pos) <= 4)
                        && extra.test(level, pos, random)
                        && ringAllows(level, reason, pos, tier),
                RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    static boolean ringAllows(ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, int tier) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        if (level.getLevel().dimension() != Level.OVERWORLD) return false;
        MinecraftServer server = level.getLevel().getServer();
        // on the main thread the deep layers count one tier higher; world generation threads use the ring alone
        if (server.isSameThread()) return tier <= tierAt(server, pos);
        refreshCenter(server);
        return EnemyRings.allowed(tier, EnemyRings.distance(pos.getX(), pos.getZ(), centerX, centerZ));
    }

    /** Town centre: the middle of the "town" zone, or world spawn if there's no town yet. Checked every 10 seconds. */
    private static void refreshCenter(MinecraftServer server) {
        // World generation can run off the main thread: then use the last centre we saw.
        if (!server.isSameThread() && centerCheckedAt != Long.MIN_VALUE) return;
        long now = server.overworld().getGameTime();
        if (now - centerCheckedAt < 200 && centerCheckedAt != Long.MIN_VALUE) return;
        centerCheckedAt = now;
        Area town = server.isSameThread() ? KingdomData.get(server).zones().get("town") : null;
        if (town != null) {
            centerX = (town.minX() + town.maxX()) / 2;
            centerZ = (town.minZ() + town.maxZ()) / 2;
        } else {
            BlockPos spawn = server.overworld().getSharedSpawnPos();
            centerX = spawn.getX();
            centerZ = spawn.getZ();
        }
    }

    /** The town centre used for the rings (y is 0). */
    public static BlockPos center(MinecraftServer server) {
        refreshCenter(server);
        return new BlockPos(centerX, 0, centerZ);
    }

    /**
     * The enemy tier at this spot: the distance ring's tier, plus one in the two deepest underground layers
     * (world/Depths, person 2026-12-18: "Yes, gently (+1 tier deep)"), at most 5. The safe ring stays 0.
     */
    public static int tierAt(MinecraftServer server, BlockPos pos) {
        int ring = ringTierAt(server, pos);
        if (ring <= 0) return ring;
        return Math.min(5, ring + com.dominiontrademarketing.kingdomcore.world.Depths.tierBonus(server, pos));
    }

    /** The distance ring's tier only (0 in the safe ring), whatever the depth. */
    public static int ringTierAt(MinecraftServer server, BlockPos pos) {
        refreshCenter(server);
        return EnemyRings.tierAt(EnemyRings.distance(pos.getX(), pos.getZ(), centerX, centerZ));
    }

    /** Tells players on the action bar when they cross into a more (or less) dangerous ring. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 40 != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().dimension() != Level.OVERWORLD) {
                LAST_TIER.remove(player.getUUID());
                continue;
            }
            int tier = ringTierAt(server, player.blockPosition());
            Integer last = LAST_TIER.put(player.getUUID(), tier);
            if (last == null || last == tier) continue;
            player.displayClientMessage(ringMessage(tier, tier > last), true);
        }
    }

    private static Component ringMessage(int tier, boolean deeper) {
        String text = switch (tier) {
            case 0 -> "Back in the safe lands around town.";
            case 1 -> deeper ? "Leaving town. Tier 1 lands: pests and petty thieves." : "Tier 1 lands: nearly home.";
            case 2 -> "Tier 2 lands: trolls, elves and ambushes.";
            case 3 -> "Tier 3 lands: real threats. Bring gear and a plan.";
            case 4 -> "Tier 4 lands: elite enemies. Travel in a party.";
            default -> "Tier 5 lands: the far wilds. Few come back.";
        };
        ChatFormatting color = tier <= 1 ? ChatFormatting.GREEN : tier == 2 ? ChatFormatting.YELLOW : tier == 3 ? ChatFormatting.GOLD : ChatFormatting.RED;
        Component msg = Component.literal(text).withStyle(color);
        if (tier <= 0) return msg;
        // player levels: say which level these lands suit
        return Component.empty().append(msg).append(Component.literal("  (Lv " + com.dominiontrademarketing.kingdomcore.data.Definitions.levels().ringLevel(tier) + "+)")
                .withStyle(ChatFormatting.GRAY));
    }

    public static void forget(UUID player) {
        LAST_TIER.remove(player);
    }

    public static void reset() {
        centerCheckedAt = Long.MIN_VALUE;
        LAST_TIER.clear();
    }
}
