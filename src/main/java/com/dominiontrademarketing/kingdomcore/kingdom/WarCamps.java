package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.CampLayout;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Raid war camps (art kingdoms/concept/44): when the war horn sounds, the raiders pitch their themed camp outside the
 * kingdom, facing it, and every wave marches out of it. When the raid ends the camp packs away and the land is put
 * back exactly as it was. The camp only covers natural ground and fills open air, never touches buildings, can't be
 * broken, opened or blown up, and is remembered in the clan's save so a restart mid-raid still clears it.
 */
public final class WarCamps {
    /** Distances from the Heart to try, farthest first. */
    private static final int[] DISTANCES = {40, 34, 28};
    private static final Map<String, Camp> ACTIVE = new HashMap<>();
    private static final Set<Long> PROTECTED = new HashSet<>();

    private WarCamps() {}

    /** One block the camp changed. */
    record Change(BlockPos pos, BlockState before, BlockState after) {}

    static final class Camp {
        final BlockPos center;
        final List<Change> changes;

        Camp(BlockPos center, List<Change> changes) {
            this.center = center;
            this.changes = changes;
        }
    }

    @Nullable
    static Camp active(String clanId) {
        return ACTIVE.get(clanId);
    }

    // ------------------------------------------------------------ pitching

    /**
     * Distances to try: out past the kingdom's walls first (the camp faces the walls, and waves march in through the
     * gates), then the old close-in spots for land where nothing fits out there.
     */
    static int[] distances(Clan clan) {
        var land = clan.territory();
        if (land == null) return DISTANCES;
        int out = (land.maxX() - land.minX() + 1) / 2 + com.dominiontrademarketing.kingdomcore.rules.KingdomTiers.WALL_BAND + 16;
        return new int[] {out + 12, out + 6, out, DISTANCES[0], DISTANCES[1], DISTANCES[2]};
    }

    /** Pitches the theme's camp near the given angle (radians, from the Heart). Returns its centre, or null if no ground fits. */
    @Nullable
    public static BlockPos pitch(ServerLevel level, Clan clan, String theme, double angle) {
        if (clan.heart == null || ACTIVE.containsKey(clan.id)) return null;
        CampLayout layout = Definitions.camps().get(theme);
        if (layout == null) layout = Definitions.camps().get("stone");
        if (layout == null) return null;
        int[] tries = distances(clan);
        for (int t = 0; t < tries.length; t++) {
            int dist = tries[t];
            boolean outside = t < tries.length - DISTANCES.length;
            for (int k = 0; k < 8; k++) {
                double a = angle + (k % 2 == 0 ? 1 : -1) * ((k + 1) / 2) * Math.PI / 4;
                BlockPos c = new BlockPos(clan.heart.getX() + (int) Math.round(Math.cos(a) * dist), 0,
                        clan.heart.getZ() + (int) Math.round(Math.sin(a) * dist));
                int rot = CampLayout.rotationToward(clan.heart.getX() - c.getX(), clan.heart.getZ() - c.getZ());
                if (outside && touchesWalls(clan, layout, c, rot)) continue;
                Integer base = baseIfFits(level, clan, layout, c, rot);
                if (base == null) continue;
                BlockPos center = new BlockPos(c.getX(), base, c.getZ());
                List<Change> changes = build(level, clan, layout, center, rot);
                if (changes.isEmpty()) continue;
                Camp camp = new Camp(center, changes);
                ACTIVE.put(clan.id, camp);
                for (Change ch : changes) PROTECTED.add(ch.pos().asLong());
                clan.camp = save(camp);
                KingdomData.get(level.getServer()).setDirty();
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, center.getX() + 0.5, center.getY() + 2, center.getZ() + 0.5, 20, 3, 1, 3, 0.01);
                return center;
            }
        }
        return null;
    }

    /** True if any corner of the camp would stand on the kingdom's land or its wall band. */
    static boolean touchesWalls(Clan clan, CampLayout layout, BlockPos c, int rot) {
        var walled = clan.walledLand();
        if (walled == null) return false;
        int[][] corners = {{0, 0}, {layout.sizeX() - 1, 0}, {0, layout.sizeZ() - 1}, {layout.sizeX() - 1, layout.sizeZ() - 1}};
        for (int[] k : corners) {
            int[] o = layout.offset(k[0], k[1], rot);
            if (walled.grow(2).contains(clan.heartDim, c.getX() + o[0], c.getZ() + o[1])) return true;
        }
        return false;
    }

    /** The ground height (first open block) to build on, if most of the camp's ground is natural, level and free. */
    @Nullable
    static Integer baseIfFits(ServerLevel level, Clan clan, CampLayout layout, BlockPos c, int rot) {
        int[][] corners = {{0, 0}, {layout.sizeX() - 1, 0}, {0, layout.sizeZ() - 1}, {layout.sizeX() - 1, layout.sizeZ() - 1}};
        for (int[] k : corners) {
            int[] o = layout.offset(k[0], k[1], rot);
            BlockPos p = c.offset(o[0], 0, o[1]);
            if (!level.isLoaded(p)) return null;
        }
        int base = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.getX(), c.getZ());
        int total = 0;
        int good = 0;
        for (int x = 0; x < layout.sizeX(); x++) {
            for (int z = 0; z < layout.sizeZ(); z++) {
                if (layout.shape().at(x, 0, z) == null) continue;
                total++;
                int[] o = layout.offset(x, z, rot);
                int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.getX() + o[0], c.getZ() + o[1]);
                BlockPos g = new BlockPos(c.getX() + o[0], h - 1, c.getZ() + o[1]);
                if (Math.abs(h - base) <= 1 && natural(level.getBlockState(g)) && Kingdoms.templateOwner(clan, level, g) == null) good++;
            }
        }
        return total > 0 && good * 4 >= total * 3 ? base : null;
    }

    /** Ground the camp may cover: dirt, grass, sand, stone and the like (never a block with contents). */
    static boolean natural(BlockState s) {
        return !s.hasBlockEntity() && (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.CLAY));
    }

    /** Open air the camp may fill: air, grass, flowers and snow, but not water, not tall plants, not kingdom blocks. */
    static boolean open(BlockState s) {
        return s.canBeReplaced() && s.getFluidState().isEmpty() && !s.hasBlockEntity()
                && !s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF);
    }

    static List<Change> build(ServerLevel level, Clan clan, CampLayout layout, BlockPos center, int rot) {
        List<Change> changes = new ArrayList<>();
        var rotation = ModuleBlocks.rotation(rot);
        // ground heights before anything is built (the camp itself raises them)
        int[][] cols = new int[layout.sizeX()][layout.sizeZ()];
        for (int x = 0; x < layout.sizeX(); x++) {
            for (int z = 0; z < layout.sizeZ(); z++) {
                int[] o = layout.offset(x, z, rot);
                cols[x][z] = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + o[0], center.getZ() + o[1]);
            }
        }
        layout.shape().forEach((x, y, z, token) -> {
            BlockState want = ModuleBlocks.parse(token);
            if (want == null || want.isAir()) return;
            want = want.rotate(rotation);
            int[] o = layout.offset(x, z, rot);
            int col = cols[x][z];
            BlockPos p = new BlockPos(center.getX() + o[0], center.getY() - 1 + y, center.getZ() + o[1]);
            BlockState now = level.getBlockState(p);
            if (y == 0) {
                // ground cover only on the surface itself
                if (col != center.getY() || !natural(now) || !open(level.getBlockState(p.above()))) return;
            } else {
                if (col < center.getY() || col > center.getY() + 1 || !open(now)) return;
                if (y == 1 && col != center.getY()) return;
            }
            if (Kingdoms.templateOwner(clan, level, p) != null) return;
            if (level.setBlock(p, want, Block.UPDATE_CLIENTS)) changes.add(new Change(p.immutable(), now, want));
        });
        // fences, walls and bars join up with their neighbours as the camp goes up: remember what each block became
        changes.replaceAll(ch -> new Change(ch.pos(), ch.before(), level.getBlockState(ch.pos())));
        return changes;
    }

    // ------------------------------------------------------------ packing away

    /** Packs the clan's camp away and puts the land back. True when nothing is left to undo. */
    public static boolean strike(ServerLevel level, String clanId, @Nullable Clan clan) {
        Camp camp = ACTIVE.get(clanId);
        if (camp == null && clan != null && clan.camp != null) camp = load(level, clan.camp);
        if (camp == null) {
            if (clan != null && clan.camp != null) clan.camp = null;
            return true;
        }
        for (Change ch : camp.changes) {
            if (!level.isLoaded(ch.pos())) return false;
        }
        // top down, so nothing is left hanging while it packs
        for (int i = camp.changes.size() - 1; i >= 0; i--) {
            Change ch = camp.changes.get(i);
            BlockState now = level.getBlockState(ch.pos());
            if (now.is(ch.after().getBlock()) || open(now)) level.setBlock(ch.pos(), ch.before(), Block.UPDATE_CLIENTS);
            PROTECTED.remove(ch.pos().asLong());
        }
        level.sendParticles(ParticleTypes.POOF, camp.center.getX() + 0.5, camp.center.getY() + 1, camp.center.getZ() + 0.5, 30, 4, 1, 3, 0.02);
        ACTIVE.remove(clanId);
        if (clan != null) {
            clan.camp = null;
            KingdomData.get(level.getServer()).setDirty();
        }
        return true;
    }

    /** Camps left from before a restart are guarded again and packed away once their ground is loaded. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 200 != 13) return;
        ServerLevel level = server.overworld();
        for (Clan clan : KingdomData.get(server).clans().values()) {
            if (clan.camp == null || Raids.active(clan.id) != null) continue;
            if (!ACTIVE.containsKey(clan.id)) {
                Camp camp = load(level, clan.camp);
                if (camp == null) {
                    clan.camp = null;
                    continue;
                }
                ACTIVE.put(clan.id, camp);
                for (Change ch : camp.changes) PROTECTED.add(ch.pos().asLong());
            }
            strike(level, clan.id, clan);
        }
    }

    static CompoundTag save(Camp camp) {
        CompoundTag t = new CompoundTag();
        t.putLong("center", camp.center.asLong());
        ListTag list = new ListTag();
        for (Change ch : camp.changes) {
            CompoundTag c = new CompoundTag();
            c.putLong("p", ch.pos().asLong());
            c.put("b", NbtUtils.writeBlockState(ch.before()));
            c.put("a", NbtUtils.writeBlockState(ch.after()));
            list.add(c);
        }
        t.put("changes", list);
        return t;
    }

    @Nullable
    static Camp load(ServerLevel level, CompoundTag t) {
        var blocks = level.holderLookup(Registries.BLOCK);
        List<Change> changes = new ArrayList<>();
        for (Tag x : t.getList("changes", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            changes.add(new Change(BlockPos.of(c.getLong("p")), NbtUtils.readBlockState(blocks, c.getCompound("b")),
                    NbtUtils.readBlockState(blocks, c.getCompound("a"))));
        }
        return changes.isEmpty() ? null : new Camp(BlockPos.of(t.getLong("center")), changes);
    }

    // ------------------------------------------------------------ guarding

    static boolean guarded(BlockPos pos) {
        return !PROTECTED.isEmpty() && PROTECTED.contains(pos.asLong());
    }

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!guarded(event.getPos())) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer p) {
            p.displayClientMessage(Component.literal("That's the raiders' camp. It packs away when the siege ends.").withStyle(ChatFormatting.GRAY), true);
        }
    }

    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide() && guarded(event.getPos())) event.setCanceled(true);
    }

    public static void onExplode(ExplosionEvent.Detonate event) {
        if (!PROTECTED.isEmpty()) event.getAffectedBlocks().removeIf(WarCamps::guarded);
    }

    /** Which way the camp lies from the Heart, as a compass word. */
    public static String direction(BlockPos heart, BlockPos camp) {
        double deg = Math.toDegrees(Math.atan2(camp.getZ() - heart.getZ(), camp.getX() - heart.getX()));
        String[] names = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
        return names[(int) Math.floorMod(Math.round(deg / 45.0), 8)];
    }
}
