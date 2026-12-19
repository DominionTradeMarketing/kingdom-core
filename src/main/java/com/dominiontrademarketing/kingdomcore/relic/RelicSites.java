package com.dominiontrademarketing.kingdomcore.relic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Guardian;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Relic;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Where relics rest and how they are won.
 * <ul>
 * <li><b>The site</b> of each relic is chosen once per world (a spot in its ring around the town, in a biome that
 * suits it) and built the first time a player comes near: a small themed place with the relic's pedestal.</li>
 * <li><b>The trial</b> starts when a worthy player (boss beaten, no relic of their own) right-clicks the pedestal:
 * nothing more for Excalibur, an offering for the Philosopher's Stone, guardians wave by wave for the rest.
 * Everyone who stood in the fight may take the relic; the first to do so holds it.</li>
 * </ul>
 */
public final class RelicSites {
    private RelicSites() {}

    static final String GUARD_TAG = "kc_relic_guard";
    static final String DISPLAY_TAG = "kc_relic_display";
    static final ResourceLocation GUARD_HEALTH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "relic_guardian");
    private static final Random RANDOM = new Random();
    /** Relic sites keep this far from each other. */
    static final int SPACING = 200;
    /** A player this close (flat) gets the site built and its relic shown. */
    static final int NEAR = 96;
    static final String[] CUPS = {"A plain wooden cup", "A golden cup set with rubies", "A silver chalice, finely worked"};

    /** A trial in progress at one pedestal. Not saved: after a restart the trial starts over. */
    static final class Trial {
        final String relic;
        final BlockPos pos;
        int wave = -1;
        final List<UUID> alive = new ArrayList<>();
        long nextWaveAt = -1;
        /** Game tick the last wave fell, or -1 while fighting. */
        long wonAt = -1;
        final Set<UUID> fighters = new LinkedHashSet<>();
        long lastNear;
        /** Where the true cup stands (1..3) in this trial's order. */
        int[] cupOrder = {0, 1, 2};

        Trial(String relic, BlockPos pos, long now) {
            this.relic = relic;
            this.pos = pos;
            this.lastNear = now;
        }
    }

    static final Map<String, Trial> TRIALS = new HashMap<>();

    // ------------------------------------------------------------ choosing the site

    /** The relic's site (its pedestal once built), choosing it now if nobody has yet. */
    static BlockPos ensurePlaced(MinecraftServer server, String relicId) {
        RelicState st = Relics.state(server);
        RelicState.Entry e = st.entry(relicId);
        Relic r = Relics.settings().relic(relicId);
        if (!e.placed && r != null) {
            int[] at = choose(server.overworld(), r, st);
            e.x = at[0];
            e.y = at[1];
            e.z = at[2];
            e.placed = true;
            st.setDirty();
            KingdomCore.LOGGER.info("RELIC site chosen: {} at {} {} {}", relicId, e.x, e.y, e.z);
        }
        return e.pos();
    }

    /**
     * A dry spot in the relic's ring around the town, in a biome it likes when there is one, away from other relic
     * sites. Worked out from the terrain noise, so no chunk is loaded. The same world always gives the same spot.
     */
    static int[] choose(ServerLevel level, Relic r, RelicState st) {
        BlockPos town = EnemySpawns.center(level.getServer());
        var gen = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        int sea = gen.getSeaLevel();
        Random rnd = new Random(level.getSeed() ^ (r.id().hashCode() * 0x9E3779B97F4A7C15L));
        int[] fallback = null;
        for (int i = 0; i < 64; i++) {
            double angle = rnd.nextDouble() * Math.PI * 2;
            double dist = r.ringMin() + rnd.nextDouble() * (r.ringMax() - r.ringMin());
            int x = town.getX() + (int) Math.round(Math.cos(angle) * dist), z = town.getZ() + (int) Math.round(Math.sin(angle) * dist);
            boolean crowded = false;
            for (RelicState.Entry o : st.relics.values()) {
                if (o.placed && Math.hypot(o.x - x, o.z - z) < SPACING) crowded = true;
            }
            if (crowded) continue;
            int floor = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
            if (floor <= sea) continue;
            Holder<Biome> biome = gen.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(floor), QuartPos.fromBlock(z), random.sampler());
            if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_BEACH)) continue;
            if (fallback == null) fallback = new int[] {x, floor, z};
            if (r.biomes().isEmpty() || biomeFits(biome, r.biomes())) return new int[] {x, floor, z};
        }
        if (fallback != null) return fallback;
        int x = town.getX() + r.ringMin(), z = town.getZ();
        return new int[] {x, Math.max(sea, gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random)), z};
    }

    /** True if the biome is one of {@code wanted}: "#namespace:tag" for a biome tag, otherwise a biome id. */
    static boolean biomeFits(Holder<Biome> biome, List<String> wanted) {
        for (String w : wanted) {
            boolean tag = w.startsWith("#");
            ResourceLocation id = ResourceLocation.tryParse(tag ? w.substring(1) : w);
            if (id == null) continue;
            if (tag ? biome.is(TagKey.create(Registries.BIOME, id)) : biome.is(id)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------ upkeep

    static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % 20 == 7) tickTrials(server, t);
        if (t % 40 != 17) return;
        ServerLevel level = server.overworld();
        RelicState st = Relics.state(server);
        for (Relic r : Relics.settings().relics().values()) {
            RelicState.Entry e = st.relics.get(r.id());
            if (e == null || !e.placed || !playerNear(level, e.x, e.z, NEAR)) continue;
            if (!e.built) {
                if (loaded(level, e.x - 24, e.z - 24, e.x + 24, e.z + 24)) buildAt(level, r, e, st);
            } else if (loaded(level, e.x, e.z, e.x, e.z)) {
                showRelic(level, r.id(), e);
            }
        }
    }

    /** The players in this level (and, in tests, the fake ones standing in it). */
    static List<ServerPlayer> players(ServerLevel level) {
        if (Relics.TEST_PLAYERS.isEmpty()) return level.players();
        List<ServerPlayer> all = new ArrayList<>(level.players());
        for (ServerPlayer p : Relics.TEST_PLAYERS) if (p.level() == level) all.add(p);
        return all;
    }

    static boolean playerNear(ServerLevel level, int x, int z, int range) {
        for (ServerPlayer p : players(level)) {
            if (!p.isSpectator() && Math.hypot(p.getX() - x, p.getZ() - z) <= range) return true;
        }
        return false;
    }

    static boolean loaded(ServerLevel level, int x0, int z0, int x1, int z1) {
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
        }
        return true;
    }

    static void buildAt(ServerLevel level, Relic r, RelicState.Entry e, RelicState st) {
        BlockPos ped = build(level, r, e.x, e.z);
        level.setBlock(ped, RelicItems.PEDESTAL.get().defaultBlockState(), 3);
        if (level.getBlockEntity(ped) instanceof RelicItems.PedestalBlockEntity be) be.setRelic(r.id());
        e.x = ped.getX();
        e.y = ped.getY();
        e.z = ped.getZ();
        e.built = true;
        st.setDirty();
        showRelic(level, r.id(), e);
        KingdomCore.LOGGER.info("RELIC site built: {} ({}) pedestal at {}", r.id(), r.site(), ped.toShortString());
    }

    // ------------------------------------------------------------ the relic on show

    static List<Display.ItemDisplay> displays(ServerLevel level, BlockPos ped) {
        return level.getEntitiesOfClass(Display.ItemDisplay.class, new AABB(ped).inflate(1.5, 3, 1.5), d -> d.getTags().contains(DISPLAY_TAG));
    }

    /** Shows the relic floating over its pedestal while it rests there, and takes it down while someone holds it. */
    static void showRelic(ServerLevel level, String relicId, RelicState.Entry e) {
        BlockPos ped = e.pos();
        List<Display.ItemDisplay> have = displays(level, ped);
        if (!e.home()) {
            have.forEach(Entity::discard);
            return;
        }
        if (!have.isEmpty()) {
            for (int i = 1; i < have.size(); i++) have.get(i).discard();
            return;
        }
        boolean sword = "excalibur".equals(relicId);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:item_display");
        tag.put("item", new ItemStack(RelicItems.item(relicId)).save(level.registryAccess()));
        tag.putString("billboard", sword ? "fixed" : "vertical");
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 15);
        tag.put("brightness", light);
        // the sword stands point down in the stone: its icon runs corner to corner, so turn it 135 degrees
        CompoundTag tr = new CompoundTag();
        tr.put("left_rotation", floats(0f, 0f, sword ? 0.9239f : 0f, sword ? 0.3827f : 1f));
        tr.put("right_rotation", floats(0f, 0f, 0f, 1f));
        tr.put("translation", floats(0f, 0f, 0f));
        float scale = sword ? 1.3f : 1.0f;
        tr.put("scale", floats(scale, scale, scale));
        tag.put("transformation", tr);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(DISPLAY_TAG));
        tag.put("Tags", tags);
        double up = sword ? 1.25 : 1.5;
        Entity made = EntityType.loadEntityRecursive(tag, level, en -> {
            en.moveTo(ped.getX() + 0.5, ped.getY() + up, ped.getZ() + 0.5, 0f, 0f);
            return en;
        });
        if (made != null) level.addFreshEntity(made);
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) list.add(FloatTag.valueOf(v));
        return list;
    }

    /** After a relic changed hands: put it on show again, or take it down, if its site is loaded. */
    static void refreshDisplay(MinecraftServer server, String relicId) {
        RelicState.Entry e = Relics.state(server).relics.get(relicId);
        ServerLevel level = server.overworld();
        if (e != null && e.built && loaded(level, e.x, e.z, e.x, e.z)) showRelic(level, relicId, e);
        if (e != null && !e.home()) TRIALS.remove(relicId);
    }

    // ------------------------------------------------------------ building

    private static void set(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, 2);
    }

    private static BlockState pick(Random rnd, BlockState... states) {
        return states[rnd.nextInt(states.length)];
    }

    /** The first free block above solid ground at x, z (trees and plants don't count as ground). */
    static int ground(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y - 1, z);
        while (p.getY() > level.getMinBuildHeight() + 2) {
            BlockState s = level.getBlockState(p);
            boolean soft = s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || (s.getFluidState().isEmpty() && !s.isSolidRender(level, p));
            if (!soft) break;
            p.move(Direction.DOWN);
        }
        return p.getY() + 1;
    }

    /** One floor block with what's needed under it, and clear air above. */
    private static void floor(ServerLevel level, int x, int y0, int z, BlockState top, BlockState under) {
        set(level, x, y0 - 1, z, top);
        for (int y = y0 - 2; y >= y0 - 9; y--) {
            BlockPos p = new BlockPos(x, y, z);
            if (level.getBlockState(p).isSolidRender(level, p)) break;
            level.setBlock(p, under, 2);
        }
        for (int y = y0; y <= y0 + 8; y++) {
            BlockPos p = new BlockPos(x, y, z);
            if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    private static void disc(ServerLevel level, Random rnd, int cx, int y0, int cz, double radius, BlockState under, BlockState... top) {
        int r = (int) Math.ceil(radius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (Math.hypot(dx, dz) <= radius) floor(level, cx + dx, y0, cz + dz, pick(rnd, top), under);
            }
        }
    }

    private static void rect(ServerLevel level, Random rnd, int x0, int z0, int x1, int z1, int y0, BlockState under, BlockState... top) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) floor(level, x, y0, z, pick(rnd, top), under);
    }

    private static void pillar(ServerLevel level, int x, int y0, int z, int height, BlockState body, BlockState cap) {
        for (int y = y0; y < y0 + height; y++) set(level, x, y, z, body);
        set(level, x, y0 + height, z, cap);
    }

    /** Builds the relic's resting place around x, z and returns where its pedestal goes. */
    static BlockPos build(ServerLevel level, Relic r, int x, int z) {
        Random rnd = new Random(level.getSeed() ^ r.id().hashCode());
        return switch (r.id()) {
            case "golden_fleece" -> grove(level, rnd, x, z);
            case "excalibur" -> pool(level, rnd, x, z);
            case "holy_grail" -> chapel(level, rnd, x, z);
            case "mjolnir" -> peak(level, rnd, x, z);
            case "pandoras_box" -> vault(level, rnd, x, z);
            case "philosophers_stone" -> laboratory(level, rnd, x, z);
            case "gjallarhorn" -> watch(level, rnd, x, z);
            default -> dais(level, rnd, x, z);
        };
    }

    private static BlockPos dais(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        disc(level, rnd, cx, y0, cz, 4.2, Blocks.STONE.defaultBlockState(), Blocks.STONE_BRICKS.defaultBlockState(),
                Blocks.MOSSY_STONE_BRICKS.defaultBlockState(), Blocks.CRACKED_STONE_BRICKS.defaultBlockState());
        return new BlockPos(cx, y0, cz);
    }

    /** The Fleece Grove: a mossy clearing under an old oak. */
    private static BlockPos grove(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        disc(level, rnd, cx, y0, cz, 5.3, Blocks.DIRT.defaultBlockState(), Blocks.MOSS_BLOCK.defaultBlockState(), Blocks.MOSS_BLOCK.defaultBlockState(),
                Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.MOSSY_COBBLESTONE.defaultBlockState());
        for (int sx : new int[] {-3, 3}) {
            for (int sz : new int[] {-3, 3}) {
                pillar(level, cx + sx, y0, cz + sz, 2, Blocks.MOSSY_STONE_BRICKS.defaultBlockState(), Blocks.LANTERN.defaultBlockState());
            }
        }
        int tx = cx, tz = cz - 3;
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx * dx + dy * dy * 2 + dz * dz <= 9 + rnd.nextInt(2)) set(level, tx + dx, y0 + 6 + dy, tz + dz, leaves);
                }
            }
        }
        for (int y = y0; y <= y0 + 6; y++) set(level, tx, y, tz, Blocks.OAK_LOG.defaultBlockState());
        set(level, cx, y0 - 1, cz, Blocks.GOLD_BLOCK.defaultBlockState());
        return new BlockPos(cx, y0, cz);
    }

    /** The Sword in the Stone: a still pool with a rock in the middle. */
    private static BlockPos pool(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int dx = -9; dx <= 9; dx++) {
            for (int dz = -9; dz <= 9; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > 8.6) continue;
                int x = cx + dx, z = cz + dz;
                if (d > 7.2 || d <= 1.6) {
                    // the rim that holds the water, and the rock in the middle
                    floor(level, x, y0, z, pick(rnd, stone, Blocks.MOSSY_COBBLESTONE.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState()), stone);
                    set(level, x, y0 - 2, z, stone);
                    set(level, x, y0 - 3, z, stone);
                } else {
                    floor(level, x, y0 - 2, z, pick(rnd, Blocks.GRAVEL.defaultBlockState(), Blocks.CLAY.defaultBlockState(), Blocks.SAND.defaultBlockState()), stone);
                    level.setBlock(new BlockPos(x, y0 - 2, z), Blocks.WATER.defaultBlockState(), 3);
                    level.setBlock(new BlockPos(x, y0 - 1, z), Blocks.WATER.defaultBlockState(), 3);
                }
            }
        }
        // stepping stones from the south bank
        for (int dz = 3; dz <= 6; dz += 3) {
            set(level, cx, y0 - 2, cz + dz, stone);
            set(level, cx, y0 - 1, cz + dz, Blocks.MOSSY_COBBLESTONE.defaultBlockState());
        }
        return new BlockPos(cx, y0, cz);
    }

    /** The Lost Chapel: a small stone chapel with the altar at the far end. */
    private static BlockPos chapel(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        BlockState brick = Blocks.STONE_BRICKS.defaultBlockState(), mossy = Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
                cracked = Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
        rect(level, rnd, cx - 4, cz - 5, cx + 4, cz + 5, y0, Blocks.STONE.defaultBlockState(), brick, brick, mossy, cracked);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                boolean wall = Math.abs(dx) == 3 || Math.abs(dz) == 4;
                for (int y = y0; y <= y0 + 3; y++) {
                    if (!wall) continue;
                    boolean door = dx == 0 && dz == 4 && y <= y0 + 1;
                    boolean window = Math.abs(dx) == 3 && (dz == -1 || dz == 2) && y == y0 + 1;
                    if (!door && !window) set(level, cx + dx, y, cz + dz, pick(rnd, brick, brick, mossy, cracked));
                }
                set(level, cx + dx, y0 + 4, cz + dz, Blocks.DARK_OAK_PLANKS.defaultBlockState());
                if (Math.abs(dx) <= 1) set(level, cx + dx, y0 + 5, cz + dz, Blocks.DARK_OAK_SLAB.defaultBlockState());
            }
        }
        for (int dz = -1; dz <= 3; dz++) set(level, cx, y0, cz + dz, Blocks.RED_CARPET.defaultBlockState());
        set(level, cx - 2, y0, cz - 3, Blocks.LANTERN.defaultBlockState());
        set(level, cx + 2, y0, cz - 3, Blocks.LANTERN.defaultBlockState());
        return new BlockPos(cx, y0, cz - 2);
    }

    /** The Storm Peak: a dark stone ring on the highest ground around. */
    private static BlockPos peak(ServerLevel level, Random rnd, int x, int z) {
        int cx = x, cz = z, best = Integer.MIN_VALUE;
        for (int dx = -18; dx <= 18; dx += 2) {
            for (int dz = -18; dz <= 18; dz += 2) {
                int y = ground(level, x + dx, z + dz);
                if (y > best) {
                    best = y;
                    cx = x + dx;
                    cz = z + dz;
                }
            }
        }
        int y0 = best;
        disc(level, rnd, cx, y0, cz, 4.2, Blocks.BLACKSTONE.defaultBlockState(), Blocks.SMOOTH_BASALT.defaultBlockState(),
                Blocks.BLACKSTONE.defaultBlockState(), Blocks.POLISHED_BLACKSTONE.defaultBlockState());
        for (int sx : new int[] {-3, 3}) {
            for (int sz : new int[] {-3, 3}) {
                floor(level, cx + sx, y0, cz + sz, Blocks.BLACKSTONE.defaultBlockState(), Blocks.BLACKSTONE.defaultBlockState());
                pillar(level, cx + sx, y0, cz + sz, 3, Blocks.BASALT.defaultBlockState(), Blocks.LIGHTNING_ROD.defaultBlockState());
            }
        }
        return new BlockPos(cx, y0, cz);
    }

    /**
     * The Sealed Vault: a room in the Abyss. One shaft drops into a pool of water; a bubble column behind a door
     * carries you back up.
     */
    private static BlockPos vault(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        int yv = Math.max(level.getMinBuildHeight() + 6, -44);
        if (y0 - yv < 14) yv = y0 - 14;
        BlockState brick = Blocks.DEEPSLATE_BRICKS.defaultBlockState(), tile = Blocks.DEEPSLATE_TILES.defaultBlockState(),
                cracked = Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
        rect(level, rnd, cx - 5, cz - 5, cx + 5, cz + 5, y0, brick, brick, tile, tile, cracked);
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int y = yv; y <= yv + 6; y++) {
                    boolean inside = Math.abs(dx) <= 4 && Math.abs(dz) <= 4 && y > yv && y < yv + 6;
                    set(level, cx + dx, y, cz + dz, inside ? Blocks.AIR.defaultBlockState() : pick(rnd, brick, brick, tile, cracked));
                }
            }
        }
        // the way down: an open shaft into one block of water
        int sx = cx + 3, sz = cz + 3;
        for (int y = yv + 6; y <= y0 - 1; y++) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) set(level, sx + dx, y, sz + dz, dx == 0 && dz == 0 ? Blocks.AIR.defaultBlockState() : brick);
        }
        set(level, sx, yv - 1, sz, brick);
        level.setBlock(new BlockPos(sx, yv, sz), Blocks.WATER.defaultBlockState(), 3);
        // the way up: a bubble column behind a door
        int ux = cx - 3, uz = cz - 3;
        for (int y = yv + 1; y <= y0 - 1; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0) set(level, ux + dx, y, uz + dz, brick);
            }
        }
        set(level, ux, yv, uz, Blocks.SOUL_SAND.defaultBlockState());
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.WEST);
        set(level, ux + 1, yv + 1, uz, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(level, ux + 1, yv + 2, uz, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        for (int y = yv + 1; y <= y0 - 1; y++) level.setBlock(new BlockPos(ux, y, uz), Blocks.WATER.defaultBlockState(), 3);
        level.scheduleTick(new BlockPos(ux, yv, uz), Blocks.SOUL_SAND, 20);
        set(level, cx + 4, yv + 1, cz - 4, Blocks.SOUL_LANTERN.defaultBlockState());
        set(level, cx - 4, yv + 1, cz + 4, Blocks.SOUL_LANTERN.defaultBlockState());
        set(level, cx - 2, y0, cz + 2, Blocks.SOUL_LANTERN.defaultBlockState());
        set(level, cx + 2, y0, cz - 2, Blocks.SOUL_LANTERN.defaultBlockState());
        return new BlockPos(cx, yv + 1, cz);
    }

    /** The Hidden Laboratory: a small hut with an alchemist's things. */
    private static BlockPos laboratory(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        rect(level, rnd, cx - 4, cz - 4, cx + 4, cz + 4, y0, Blocks.COBBLESTONE.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState(),
                Blocks.MOSSY_COBBLESTONE.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                boolean wall = Math.abs(dx) == 3 || Math.abs(dz) == 3;
                boolean corner = Math.abs(dx) == 3 && Math.abs(dz) == 3;
                for (int y = y0; y <= y0 + 2 && wall; y++) {
                    boolean door = dx == 0 && dz == 3 && y <= y0 + 1;
                    boolean window = (Math.abs(dx) == 3 && dz == 0 || dz == -3 && dx == 0) && y == y0 + 1;
                    if (!door && !window) set(level, cx + dx, y, cz + dz, corner ? Blocks.SPRUCE_LOG.defaultBlockState() : Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
            }
        }
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) set(level, cx + dx, y0 + 3, cz + dz, Blocks.SPRUCE_SLAB.defaultBlockState());
        set(level, cx - 2, y0, cz - 2, Blocks.BREWING_STAND.defaultBlockState());
        set(level, cx + 2, y0, cz - 2, Blocks.CAULDRON.defaultBlockState());
        set(level, cx - 2, y0, cz + 1, Blocks.BOOKSHELF.defaultBlockState());
        set(level, cx - 2, y0 + 1, cz + 1, Blocks.BOOKSHELF.defaultBlockState());
        set(level, cx + 2, y0, cz + 2, Blocks.LANTERN.defaultBlockState());
        return new BlockPos(cx, y0, cz);
    }

    /** The Frozen Watch: an old post of stone and ice with a low wall. */
    private static BlockPos watch(ServerLevel level, Random rnd, int cx, int cz) {
        int y0 = ground(level, cx, cz);
        disc(level, rnd, cx, y0, cz, 5.6, Blocks.STONE.defaultBlockState(), Blocks.STONE_BRICKS.defaultBlockState(), Blocks.CRACKED_STONE_BRICKS.defaultBlockState(),
                Blocks.PACKED_ICE.defaultBlockState(), Blocks.SNOW_BLOCK.defaultBlockState());
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                double d = Math.hypot(dx, dz);
                if (d < 4.6 || d > 5.6 || Math.abs(dx) <= 1 || Math.abs(dz) <= 1) continue;
                set(level, cx + dx, y0, cz + dz, pick(rnd, Blocks.COBBLESTONE.defaultBlockState(), Blocks.STONE_BRICKS.defaultBlockState(), Blocks.PACKED_ICE.defaultBlockState()));
            }
        }
        for (int sx : new int[] {-3, 3}) {
            for (int sz : new int[] {-3, 3}) pillar(level, cx + sx, y0, cz + sz, 2, Blocks.STONE_BRICKS.defaultBlockState(), Blocks.LANTERN.defaultBlockState());
        }
        set(level, cx, y0 - 1, cz, Blocks.BLUE_ICE.defaultBlockState());
        return new BlockPos(cx, y0, cz);
    }

    // ------------------------------------------------------------ the pedestal

    private static void say(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** Right-click on a pedestal. */
    static void click(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        if (!(level.getBlockEntity(pos) instanceof RelicItems.PedestalBlockEntity be)) return;
        Relic r = Relics.settings().relic(be.relic());
        if (r == null) {
            say(p, "An empty pedestal.");
            return;
        }
        RelicState st = Relics.state(p.server);
        RelicState.Entry e = st.entry(r.id());
        if (!e.home()) {
            say(p, p.getUUID().equals(e.holder) ? "You carry " + r.name() + ". This is where it rests." : "The pedestal is empty. " + e.holderName + " holds " + r.name() + ".");
            return;
        }
        String other = st.heldBy(p.getUUID());
        if (other != null) {
            p.sendSystemMessage(Component.literal("You already carry " + Relics.name(other) + ". A traveler may hold one relic. ").withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(Chat.button("[Give it back]", "/kingdom relic return", "Send " + Relics.name(other) + " home, then come back", ChatFormatting.AQUA)));
            return;
        }
        PlayerRecord rec = KingdomData.get(p.server).player(p.getUUID());
        String lock = r.lock(rec.level, rec.bossClears);
        if (lock != null) {
            say(p, "You are not worthy of " + r.name() + " yet. " + lock + ".");
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.4f, 0.6f);
            return;
        }
        switch (r.trial().type()) {
            case WORTHY -> take(p, r);
            case OFFERING -> {
                ItemStack held = p.getMainHandItem();
                String id = held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
                if (!r.trial().offering().contains(id)) {
                    say(p, "The pedestal asks a price. Hold " + r.trial().offeringName() + " and right-click.");
                    return;
                }
                held.shrink(1);
                level.sendParticles(ParticleTypes.ENCHANT, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 40, 0.4, 0.4, 0.4, 0.5);
                take(p, r);
            }
            case WAVES -> wavesClick(p, r, pos);
        }
    }

    private static void wavesClick(ServerPlayer p, Relic r, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        Trial t = TRIALS.get(r.id());
        if (t == null) {
            t = new Trial(r.id(), pos, p.server.getTickCount());
            List<Integer> order = new ArrayList<>(List.of(0, 1, 2));
            java.util.Collections.shuffle(order, RANDOM);
            for (int i = 0; i < 3; i++) t.cupOrder[i] = order.get(i);
            TRIALS.put(r.id(), t);
            t.fighters.add(p.getUUID());
            for (ServerPlayer near : players(level)) {
                if (near.distanceToSqr(Vec3.atCenterOf(pos)) <= 32 * 32) {
                    near.sendSystemMessage(Component.literal("⚔ The trial of " + r.name() + " begins. " + r.how()).withStyle(ChatFormatting.LIGHT_PURPLE));
                }
            }
            level.playSound(null, pos, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 1f, 0.8f);
            nextWave(level, r, t);
            return;
        }
        if (t.wonAt < 0) {
            t.fighters.add(p.getUUID());
            say(p, "The trial is not over: " + t.alive.size() + " guardian" + (t.alive.size() == 1 ? "" : "s") + " left.");
            return;
        }
        if (!t.fighters.contains(p.getUUID())) {
            say(p, "You did not stand in this trial. It can be fought again when the pedestal is quiet.");
            return;
        }
        if (r.trial().choice()) openCups(p, r, t);
        else take(p, r);
    }

    private static void take(ServerPlayer p, Relic r) {
        String why = Relics.claim(p, r.id());
        if (why != null) {
            say(p, why + ".");
            return;
        }
        TRIALS.remove(r.id());
        RelicState.Entry e = Relics.state(p.server).entry(r.id());
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.END_ROD, e.x + 0.5, e.y + 1.5, e.z + 0.5, 60, 0.3, 0.8, 0.3, 0.08);
    }

    // ------------------------------------------------------------ the three cups

    private static void openCups(ServerPlayer p, Relic r, Trial t) {
        ClientSync.Dialog d = new ClientSync.Dialog("The Lost Chapel", RelicItems.itemId(r.id()));
        d.subtitle("Three cups stand on the altar");
        d.greet("Choose, traveler. Only one is the Grail.");
        for (int i = 0; i < 3; i++) {
            d.action("minecraft:flower_pot", CUPS[t.cupOrder[i]], "Take this cup", "kingdom relic cup " + (i + 1));
        }
        d.close("Step back");
        ClientSync.openDialog(p, d);
    }

    /** /kingdom relic cup n: the plain cup is the Grail. A wrong cup wakes the last keepers again. */
    static Component chooseCup(ServerPlayer p, int n) {
        Relic r = Relics.settings().relic("holy_grail");
        Trial t = TRIALS.get("holy_grail");
        if (r == null || t == null || t.wonAt < 0 || !t.fighters.contains(p.getUUID())
                || p.distanceToSqr(Vec3.atCenterOf(t.pos)) > 12 * 12 || p.serverLevel() != p.server.overworld()) {
            return Chat.error("There are no cups in front of you.");
        }
        if (t.cupOrder[n - 1] == 0) {
            take(p, r);
            return Component.empty();
        }
        ServerLevel level = p.serverLevel();
        level.playSound(null, t.pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1f, 0.6f);
        p.sendSystemMessage(Component.literal("The cup crumbles to dust. You chose poorly, and the last keepers rise again.").withStyle(ChatFormatting.RED));
        t.wonAt = -1;
        t.wave = r.trial().waves().size() - 2;
        nextWave(level, r, t);
        return Component.empty();
    }

    // ------------------------------------------------------------ trials

    /** Brings out the next wave of guardians. Returns how many came. */
    static int nextWave(ServerLevel level, Relic r, Trial t) {
        t.wave++;
        t.nextWaveAt = -1;
        List<Guardian> wave = r.trial().waves().get(Math.min(t.wave, r.trial().waves().size() - 1));
        int spawned = 0;
        for (Guardian g : wave) {
            for (int i = 0; i < g.count(); i++) {
                Mob m = guardian(level, t, g);
                if (m != null) spawned++;
            }
        }
        int total = r.trial().waves().size();
        for (ServerPlayer p : players(level)) {
            if (p.distanceToSqr(Vec3.atCenterOf(t.pos)) <= 40 * 40) {
                p.displayClientMessage(Component.literal("⚔ " + r.name() + ": wave " + (t.wave + 1) + " of " + total).withStyle(ChatFormatting.RED), true);
            }
        }
        return spawned;
    }

    @Nullable
    private static Mob guardian(ServerLevel level, Trial t, Guardian g) {
        ResourceLocation id = ResourceLocation.tryParse(g.id());
        EntityType<?> type = id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
        Entity e = type == null ? null : type.create(level);
        if (!(e instanceof Mob mob)) {
            if (e != null) e.discard();
            KingdomCore.LOGGER.warn("Relic guardian {} is not a mob", g.id());
            return null;
        }
        // in a room under the ground, stay on its floor: a cave next door would strand the guardian
        Relic relic = Relics.settings().relic(t.relic);
        boolean room = relic != null && relic.underground();
        BlockPos at = spot(level, t.pos, room ? 4 : 5, room ? 0 : 4);
        mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, RANDOM.nextFloat() * 360f, 0f);
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null);
        mob.addTag(GUARD_TAG);
        mob.setPersistenceRequired();
        if (mob instanceof PathfinderMob pm) pm.restrictTo(t.pos, 16);
        if (g.health() > 1) {
            AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) {
                health.addOrReplacePermanentModifier(new AttributeModifier(GUARD_HEALTH, g.health() - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            mob.setHealth(mob.getMaxHealth());
        }
        if (!g.name().isEmpty()) {
            mob.setCustomName(Component.literal(g.name()).withStyle(ChatFormatting.GOLD));
            mob.setCustomNameVisible(true);
        }
        if (!level.addFreshEntity(mob)) return null;
        // enemy scaling may raise max health as the guardian joins the world: it starts the fight whole
        mob.setHealth(mob.getMaxHealth());
        t.alive.add(mob.getUUID());
        ServerPlayer target = null;
        for (ServerPlayer p : players(level)) {
            if (t.fighters.contains(p.getUUID()) && (target == null || p.distanceToSqr(mob) < target.distanceToSqr(mob))) target = p;
        }
        if (target != null) mob.setTarget(target);
        level.sendParticles(ParticleTypes.POOF, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 10, 0.3, 0.5, 0.3, 0.02);
        return mob;
    }

    /**
     * A place to stand within {@code radius} of {@code center} and at most {@code maxDy} above or below it: solid
     * floor, two blocks of air.
     */
    static BlockPos spot(ServerLevel level, BlockPos center, int radius, int maxDy) {
        for (int i = 0; i < 40; i++) {
            int x = center.getX() + RANDOM.nextInt(radius * 2 + 1) - radius, z = center.getZ() + RANDOM.nextInt(radius * 2 + 1) - radius;
            if (Math.abs(x - center.getX()) < 2 && Math.abs(z - center.getZ()) < 2) continue;
            for (int dy = 0; dy <= maxDy; dy++) {
                for (int sign : new int[] {1, -1}) {
                    BlockPos p = new BlockPos(x, center.getY() + dy * sign, z);
                    if (standable(level, p)) return p;
                }
            }
        }
        return center.above();
    }

    private static boolean standable(ServerLevel level, BlockPos p) {
        return level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) != null
                && level.getBlockState(p.below()).isSolidRender(level, p.below())
                && level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty()
                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty();
    }

    static void tickTrials(MinecraftServer server, long now) {
        if (TRIALS.isEmpty()) return;
        ServerLevel level = server.overworld();
        for (Trial t : List.copyOf(TRIALS.values())) {
            Relic r = Relics.settings().relic(t.relic);
            if (r == null) {
                TRIALS.remove(t.relic);
                continue;
            }
            boolean near = false;
            for (ServerPlayer p : players(level)) {
                if (!p.isSpectator() && p.isAlive() && p.distanceToSqr(Vec3.atCenterOf(t.pos)) <= 48 * 48) {
                    near = true;
                    if (t.wonAt < 0 && p.distanceToSqr(Vec3.atCenterOf(t.pos)) <= 32 * 32) t.fighters.add(p.getUUID());
                }
            }
            if (near) t.lastNear = now;
            if (t.wonAt >= 0) {
                if (now - t.wonAt > Relics.settings().trialMinutes() * 1200L) end(level, t, null);
                continue;
            }
            if (now - t.lastNear > 20 * 30) {
                end(level, t, "The guardians of " + r.name() + " return to their rest.");
                continue;
            }
            if (!near) continue;
            t.alive.removeIf(id -> !(level.getEntity(id) instanceof LivingEntity l) || !l.isAlive());
            if (!t.alive.isEmpty()) continue;
            if (t.wave + 1 < r.trial().waves().size()) {
                if (t.nextWaveAt < 0) t.nextWaveAt = now + 60;
                else if (now >= t.nextWaveAt) nextWave(level, r, t);
                continue;
            }
            win(level, r, t, now);
        }
    }

    private static void win(ServerLevel level, Relic r, Trial t, long now) {
        t.wonAt = now;
        level.playSound(null, t.pos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
        if (r.trial().storm()) {
            level.setWeatherParameters(0, 20 * 60 * 5, true, true);
            RelicPowers.bolt(level, Vec3.atCenterOf(t.pos).add(0, 1, 0));
        }
        String text = r.trial().storm() ? "The storm breaks! Lift " + r.name() + " from the pedestal."
                : r.trial().choice() ? "The keepers kneel. Go to the altar and choose." : "The trial is won. Take " + r.name() + " from the pedestal.";
        for (ServerPlayer p : players(level)) {
            if (t.fighters.contains(p.getUUID())) p.sendSystemMessage(Component.literal("✦ " + text).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        }
    }

    /** Ends a trial: its guardians go, and the pedestal is quiet again. */
    static void end(ServerLevel level, Trial t, @Nullable String say) {
        for (UUID id : t.alive) {
            Entity e = level.getEntity(id);
            if (e != null) e.discard();
        }
        TRIALS.remove(t.relic);
        if (say == null) return;
        for (ServerPlayer p : players(level)) {
            if (t.fighters.contains(p.getUUID())) p.sendSystemMessage(Component.literal(say).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Guardians, ghost warriors and ambushers left over from before a restart fade as they load. */
    static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk()) return;
        Entity e = event.getEntity();
        Set<String> tags = e.getTags();
        if (tags.contains(RelicPowers.GHOST_TAG) && !RelicPowers.liveGhost(e.getUUID())) event.setCanceled(true);
        else if (tags.contains(RelicPowers.AMBUSH_TAG) && !RelicPowers.liveAmbusher(e.getUUID())) event.setCanceled(true);
        else if (tags.contains(GUARD_TAG)) {
            for (Trial t : TRIALS.values()) if (t.alive.contains(e.getUUID())) return;
            event.setCanceled(true);
        }
    }

    // ------------------------------------------------------------ admin

    /** Admin: go to a relic's site (choosing it if needed). The site builds as you arrive. */
    static Component adminGoto(ServerPlayer p, String relicId) {
        Relic r = Relics.settings().relic(relicId);
        if (r == null) return Chat.error("No such relic.");
        BlockPos site = ensurePlaced(p.server, relicId);
        ServerLevel level = p.server.overworld();
        RelicState.Entry e = Relics.state(p.server).entry(relicId);
        int y = e.built ? e.y : level.getHeight(Heightmap.Types.MOTION_BLOCKING, site.getX(), site.getZ() + 3) + 1;
        p.teleportTo(level, site.getX() + 0.5, y, site.getZ() + 3.5, 180f, 0f);
        return Chat.info(r.site() + ": " + site.getX() + " " + y + " " + site.getZ() + (e.built ? "" : " (it builds in a moment)"));
    }

    /** Admin: move a relic's site to where you stand and build it now. */
    static Component adminHere(ServerPlayer p, String relicId) {
        Relic r = Relics.settings().relic(relicId);
        if (r == null) return Chat.error("No such relic.");
        if (p.serverLevel() != p.server.overworld()) return Chat.error("Relic sites are in the overworld.");
        BlockPos ped = moveSite(p.serverLevel(), r, p.blockPosition());
        return Chat.info(r.site() + " built. Pedestal at " + ped.toShortString() + ".");
    }

    /** Puts the relic's site at {@code at} and builds it now (the old pedestal goes if it is loaded). */
    static BlockPos moveSite(ServerLevel level, Relic r, BlockPos at) {
        RelicState st = Relics.state(level.getServer());
        RelicState.Entry e = st.entry(r.id());
        if (e.built && loaded(level, e.x, e.z, e.x, e.z)) {
            displays(level, e.pos()).forEach(Entity::discard);
            if (level.getBlockState(e.pos()).is(RelicItems.PEDESTAL.get())) level.setBlock(e.pos(), Blocks.AIR.defaultBlockState(), 3);
        }
        Trial t = TRIALS.get(r.id());
        if (t != null) end(level, t, null);
        e.x = at.getX();
        e.y = at.getY();
        e.z = at.getZ();
        e.placed = true;
        e.built = false;
        buildAt(level, r, e, st);
        return e.pos();
    }

    /** For tests. */
    static void reset(ServerLevel level) {
        for (Trial t : List.copyOf(TRIALS.values())) end(level, t, null);
    }
}
