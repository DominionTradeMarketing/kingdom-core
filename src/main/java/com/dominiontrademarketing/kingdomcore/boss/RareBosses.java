package com.dominiontrademarketing.kingdomcore.boss;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.registry.ModBosses;
import com.dominiontrademarketing.kingdomcore.registry.ModItems;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

/**
 * Rare roaming bosses (Draft): about every 3 hours of server time, with someone online, one boss appears in its
 * biome somewhere out from a random player. A server message hints at it (direction from town, no coordinates).
 * It stays for one Minecraft day (night bosses leave at dawn). Everyone who helped kill it, plus their party
 * members nearby, gets its secret item and some coins.
 */
public final class RareBosses {
    public static final long INTERVAL_TICKS = 3 * 60 * 60 * 20;
    public static final long JITTER_TICKS = 20 * 60 * 20;
    public static final long RETRY_TICKS = 5 * 60 * 20;
    public static final int REWARD_COINS = 150;

    /** A boss: where it lives, when it comes out, its hint and its secret item. */
    public record Boss(String id, String name, Supplier<? extends EntityType<? extends Mob>> type,
                       @Nullable TagKey<Biome> biome, boolean nightOnly, String hint, String item, boolean underground) {
        public Boss(String id, String name, Supplier<? extends EntityType<? extends Mob>> type,
                    @Nullable TagKey<Biome> biome, boolean nightOnly, String hint, String item) {
            this(id, name, type, biome, nightOnly, hint, item, false);
        }
    }

    public static final List<Boss> BOSSES = List.of(
            new Boss("grimtooth", "Grimtooth, the Toll Troll", ModBosses.GRIMTOOTH, BiomeTags.IS_RIVER, false,
                    "Travellers say a troll is charging a toll on the river to the %s...", "tollbreaker_maul"),
            new Boss("mother_gloam", "Mother Gloam", ModBosses.MOTHER_GLOAM, Tags.Biomes.IS_SWAMP, false,
                    "The swamps to the %s have gone quiet...", "gelheart_chestplate"),
            new Boss("crimson_countess", "The Crimson Countess", ModBosses.CRIMSON_COUNTESS, null, true,
                    "A blood moon rises. Candles flicker in a ruined hall to the %s...", "crimson_kiss"),
            new Boss("pale_alpha", "The Pale Alpha", ModBosses.PALE_ALPHA, null, true,
                    "A great howl rolls in from the %s. The Pale Alpha hunts tonight.", "moonhide_hood"),
            new Boss("hollow_stag", "The Hollow Stag", ModBosses.HOLLOW_STAG, BiomeTags.IS_FOREST, true,
                    "Fog gathers in the woods to the %s. Something pale walks there tonight.", "hollowhorn"),
            new Boss("ilvrae", "Ilvrae, the Dusk Matriarch", ModBosses.ILVRAE, null, false,
                    "Purple light glows deep underground to the %s. The Dusk Matriarch holds court.", "veilstep_boots", true),
            new Boss("cinderwing", "Cinderwing", ModBosses.CINDERWING, BiomeTags.IS_BADLANDS, false,
                    "Smoke rises over the badlands to the %s. A young dragon is hunting.", "wyrmscale_shield"));

    private RareBosses() {}

    @Nullable
    public static Boss byId(String id) {
        for (Boss b : BOSSES) if (b.id().equals(id)) return b;
        return null;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 200 != 0) return;
        ServerLevel level = server.overworld();
        KingdomData data = KingdomData.get(server);
        long now = level.getGameTime();
        if (data.rareBossNextAt == 0) {
            data.rareBossNextAt = now + INTERVAL_TICKS;
            data.setDirty();
            return;
        }
        if (!data.rareBoss.isEmpty()) {
            checkLost(server, now);
            return;
        }
        if (now < data.rareBossNextAt) return;
        List<ServerPlayer> players = level.players().stream().filter(p -> !p.isSpectator()).toList();
        if (players.isEmpty()) return;
        String spawned = spawnRandom(level, players.get(level.getRandom().nextInt(players.size())));
        if (spawned == null) {
            data.rareBossNextAt = now + RETRY_TICKS;
            data.setDirty();
        }
    }

    /** How long after a boss's lifetime the slot is freed if the boss never came back (its chunk was left behind). */
    public static final long LOST_GRACE_TICKS = 10 * 60 * 20;

    /**
     * A boss in a chunk nobody is near never ticks, so it never leaves and would block every later boss.
     * While a boss is out, rareBossNextAt holds when it appeared; once its lifetime and a grace period have passed, free the slot.
     * @return true if the slot was freed
     */
    public static boolean checkLost(MinecraftServer server, long now) {
        KingdomData data = KingdomData.get(server);
        if (data.rareBoss.isEmpty() || now <= data.rareBossNextAt + RareBossCore.LIFETIME_TICKS + LOST_GRACE_TICKS) return false;
        KingdomCore.LOGGER.info("Rare boss {} was left far away and never came back; freeing the slot", data.rareBoss);
        clear(server);
        return true;
    }

    /** True if this boss entity is the one the slot is waiting on (not an old one that was given up on and loaded again later). */
    static boolean isCurrent(KingdomData data, String id, long bornAt) {
        return data.rareBoss.equals(id) && (bornAt < 0 || bornAt >= data.rareBossNextAt);
    }

    /** Tries each boss that fits right now (in random order) near this player. @return the boss id, or null */
    @Nullable
    public static String spawnRandom(ServerLevel level, ServerPlayer near) {
        List<Boss> order = new ArrayList<>(BOSSES);
        java.util.Collections.shuffle(order, new java.util.Random(level.getRandom().nextLong()));
        for (Boss b : order) {
            if (b.nightOnly() && !level.isNight()) continue;
            BlockPos at = findSpot(level, near.blockPosition(), b);
            if (at != null && spawn(level, b, at, true) != null) return b.id();
        }
        return null;
    }

    /** A random spot 120 to 320 blocks out, in the boss's biome, outside protected land and outside the safe zone. */
    @Nullable
    public static BlockPos findSpot(ServerLevel level, BlockPos from, Boss boss) {
        RandomSource r = level.getRandom();
        for (int i = 0; i < 48; i++) {
            double angle = r.nextDouble() * Math.PI * 2;
            int dist = 120 + r.nextInt(200);
            int x = from.getX() + (int) (Math.cos(angle) * dist);
            int z = from.getZ() + (int) (Math.sin(angle) * dist);
            BlockPos probe = new BlockPos(x, 64, z);
            var biome = level.getBiome(probe);
            if (boss.biome() != null ? !biome.is(boss.biome()) : biome.is(BiomeTags.IS_OCEAN)) continue;
            if (EnemySpawns.tierAt(level.getServer(), probe) < 1) continue;
            if (Land.ownerAt(level.getServer(), Level.OVERWORLD, probe) != null) continue;
            level.getChunk(x >> 4, z >> 4); // generate/load it so the boss has ground to stand on
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (boss.underground()) {
                BlockPos cave = caveFloor(level, x, z, y);
                if (cave == null) continue;
                return cave;
            }
            // Dry ground only (play test 2026-12-18: Grimtooth stood stuck in a river). River bosses take the bank.
            BlockPos dry = dryGround(level, x, z, 16, boss.type().get());
            if (dry != null) return dry;
        }
        return null;
    }

    /**
     * The nearest dry spot within {@code radius} of a column: solid, non-liquid ground, no water at the feet, and room
     * for the mob's body. Null if there is none.
     */
    @Nullable
    public static BlockPos dryGround(ServerLevel level, int x0, int z0, int radius, net.minecraft.world.entity.EntityType<?> type) {
        for (int r = 0; r <= radius; r += 2) {
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = x0 + dx, z = z0 + dz;
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;
                    BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                    var below = level.getBlockState(p.below());
                    if (!below.isSolid() || !below.getFluidState().isEmpty() || !level.getFluidState(p).isEmpty()) continue;
                    if (!level.noCollision(type.getSpawnAABB(x + 0.5, p.getY(), z + 0.5))) continue;
                    if (level.containsAnyLiquid(type.getSpawnAABB(x + 0.5, p.getY(), z + 0.5))) continue;
                    return p;
                }
            }
        }
        return null;
    }

    /** A cave floor under this column with three blocks of air above it, or null. */
    @Nullable
    static BlockPos caveFloor(ServerLevel level, int x, int z, int surface) {
        for (int y = Math.min(surface - 12, 40); y > level.getMinBuildHeight() + 5; y--) {
            BlockPos p = new BlockPos(x, y, z);
            if (level.getBlockState(p.below()).isSolid() && level.getBlockState(p).isAir()
                    && level.getBlockState(p.above()).isAir() && level.getBlockState(p.above(2)).isAir()) {
                return p;
            }
        }
        return null;
    }

    /** Spawns the boss and (if {@code announce}) tells everyone, with a direction from town. */
    @Nullable
    public static Mob spawn(ServerLevel level, Boss boss, BlockPos at, boolean announce) {
        if (announce && boss.id().equals("grimtooth")) { // he guards a toll bridge (person 2026-12-18)
            BlockPos bridge = Grimtooth.buildBridge(level, at);
            if (bridge != null) at = bridge;
        }
        Mob mob = boss.type().get().spawn(level, at, MobSpawnType.EVENT);
        if (mob == null) return null;
        KingdomData data = KingdomData.get(level.getServer());
        data.rareBoss = boss.id();
        data.rareBossNextAt = level.getGameTime(); // while it's out: when it appeared
        data.setDirty();
        KingdomCore.LOGGER.info("Rare boss {} appeared at {}", boss.id(), at);
        if (announce) {
            String dir = direction(EnemySpawns.center(level.getServer()), at);
            broadcast(level.getServer(), Component.literal(String.format(boss.hint(), dir)).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
        }
        return mob;
    }

    /** "north-east" etc., from the town centre to the spot. */
    static String direction(BlockPos from, BlockPos to) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double deg = (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360; // 0 = north (-z)
        String[] names = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        return names[(int) Math.round(deg / 45.0) % 8];
    }

    static void onLeft(MinecraftServer server, String id, long bornAt) {
        Boss b = byId(id);
        if (!isCurrent(KingdomData.get(server), id, bornAt)) return; // an old lost boss: the slot already moved on
        clear(server);
        if (b != null) broadcast(server, Component.literal(b.name() + " has moved on. Maybe next time...").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
    }

    static void onKilled(MinecraftServer server, String id, Collection<UUID> hitters, Mob boss, long bornAt) {
        Boss b = byId(id);
        // an old lost boss found and killed later still pays out, but doesn't touch the current slot
        if (isCurrent(KingdomData.get(server), id, bornAt)) clear(server);
        if (b == null) return;
        // Everyone who hit it, plus their party members within 64 blocks.
        Set<UUID> helpers = new LinkedHashSet<>(hitters);
        for (UUID u : hitters) {
            for (UUID m : PartyManager.members(u)) {
                ServerPlayer p = server.getPlayerList().getPlayer(m);
                if (p != null && p.level() == boss.level() && p.distanceTo(boss) < 64) helpers.add(m);
            }
        }
        // Everyone helping also gets their own roll of the boss's drops (the killer gets the ones on the ground).
        if (boss.getLastHurtByMob() instanceof ServerPlayer killer) com.dominiontrademarketing.kingdomcore.qol.SharedLoot.claim(boss, killer.getUUID());
        for (UUID u : helpers) {
            ServerPlayer p = server.getPlayerList().getPlayer(u);
            if (p != null) com.dominiontrademarketing.kingdomcore.qol.SharedLoot.share(boss, boss.damageSources().generic(), p);
        }
        Item item = ModItems.drop(b.item());
        List<String> names = new ArrayList<>();
        for (UUID u : helpers) {
            ServerPlayer p = server.getPlayerList().getPlayer(u);
            if (p == null) continue;
            names.add(p.getGameProfile().getName());
            ItemStack stack = new ItemStack(item);
            if (!p.getInventory().add(stack)) p.drop(stack, false);
            Coins.give(p, REWARD_COINS, "defeated " + b.name());
            com.dominiontrademarketing.kingdomcore.level.Levels.onRareBoss(p, b.name());
            com.dominiontrademarketing.kingdomcore.mount.Mounts.onRareBossKilled(p, b.id());
            com.dominiontrademarketing.kingdomcore.skills.SpinOffs.onRareBossKilled(p,
                    net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType()).toString());
        }
        if (names.isEmpty()) return;
        broadcast(server, Component.literal(String.join(", ", names) + " defeated " + b.name() + "! Each found a "
                + new ItemStack(item).getHoverName().getString() + ".").withStyle(ChatFormatting.GOLD));
    }

    private static void clear(MinecraftServer server) {
        KingdomData data = KingdomData.get(server);
        data.rareBoss = "";
        data.rareBossNextAt = server.overworld().getGameTime() + INTERVAL_TICKS
                + (long) ((server.overworld().getRandom().nextDouble() * 2 - 1) * JITTER_TICKS);
        data.setDirty();
    }

    private static void broadcast(MinecraftServer server, Component msg) {
        server.getPlayerList().broadcastSystemMessage(msg, false);
    }

    /** Admin: make the next boss come now (or forget a boss that got lost). */
    public static Component status(MinecraftServer server) {
        KingdomData data = KingdomData.get(server);
        long left = Math.max(0, data.rareBossNextAt - server.overworld().getGameTime());
        return Component.literal(data.rareBoss.isEmpty()
                ? "No rare boss out. Next one in about " + (left / 20 / 60) + " minutes (if someone is online)."
                : "Out now: " + data.rareBoss + ". Use /kingdom admin rareboss clear if it got lost.").withStyle(ChatFormatting.YELLOW);
    }

    public static Component clearCommand(MinecraftServer server) {
        int gone = RareBossCore.sendAllAway();
        clear(server);
        return Component.literal("Rare boss slot cleared" + (gone > 0 ? " and " + gone + " rare boss" + (gone == 1 ? "" : "es") + " sent away" : "")
                + "; the next one comes in about 3 hours.").withStyle(ChatFormatting.YELLOW);
    }
}
