package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.HallLayout;
import com.dominiontrademarketing.kingdomcore.rules.HallLayout.Kind;
import com.dominiontrademarketing.kingdomcore.rules.HallLayout.Rect;
import com.dominiontrademarketing.kingdomcore.rules.HallDecor;
import com.dominiontrademarketing.kingdomcore.rules.HallRoom;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;

/**
 * The dungeon raid part of a boss dungeon (person 2026-12-17: "fight these enemies before you get to the Naga's room";
 * 2026-12-18: bigger, longer, harder, no open sky, less predictable).
 * <p>
 * Before the boss arena come several roofed rooms built from the arena's theme: a fixed first room, rooms picked at
 * random from the dungeon's pool, a pit with a mid-boss and the guardian's hall. Rooms sit off to either side (a new
 * spread every run) and are joined by turning passages. Walking into a room wakes it; its enemies come in waves from
 * different sides (ahead, behind, the flanks, the ledges), with elites that have one trick each. Ambush rooms close
 * the way back until they're clear. The bars ahead open once the last wave is down. Clearing a room heals everyone,
 * pays coins and moves the comeback point forward. The boss sleeps until someone walks into the arena.
 * <p>
 * References: the "five room dungeon" pacing, MMO trash packs that teach the theme before the boss, Hypixel-style
 * rooms whose doors open when cleared, and dungeon build guides (ribbed vaults, pilasters, height changes, mixed
 * materials) for the looks.
 */
final class DungeonHalls {
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final int FLOOR = ArenaBuilder.FLOOR_Y;
    /** Up to the highest invisible wall any theme uses (the Ur-Ghast's tower), for clearing old builds. */
    private static final int CLEAR_HEIGHT = 66;
    private static final int CLEAR_DEPTH = 7;
    /** Most rooms any run can have (see DungeonDefinition). */
    private static final int MAX_ROOMS = 6;
    private static final ResourceLocation GUARDIAN_HEALTH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "hall_guardian");
    /** The level this room's enemies fight at (BossPower: the strongest fighter, never below the dungeon's ready level). */
    private int power = 1;
    private static final ResourceLocation ELITE_HEALTH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "hall_elite");
    /** Enemies left in the last wave when they start to glow, so nobody hunts for the last one. */
    private static final int GLOW_AT = 3;
    /** The next wave comes in when this many of the current one are left. */
    private static final int NEXT_WAVE_AT = 1;

    /** Where a wave comes from. */
    enum From { AHEAD, BEHIND, FLANKS, LEDGES, CENTER }

    /** An elite's trick: a name and an effect it keeps. */
    private record Trick(String name, Holder<MobEffect> effect, int amplifier) {}

    private static final List<Trick> TRICKS = List.of(
            new Trick("Swift", MobEffects.MOVEMENT_SPEED, 1),
            new Trick("Brutal", MobEffects.DAMAGE_BOOST, 1),
            new Trick("Ironhide", MobEffects.DAMAGE_RESISTANCE, 1),
            new Trick("Undying", MobEffects.REGENERATION, 1));

    final DungeonDefinition def;
    /** This run's rooms, in the order they're fought. */
    final List<HallRoom> rooms;
    final HallLayout layout;
    final BlockPos c;
    private final String token;
    /** The room being fought (or next to fight). rooms.size() when every room is cleared. */
    int current;
    /** True while the current room's enemies are up. */
    boolean active;
    boolean bossAwake;
    private int wave;
    private int partySize = 1;
    private boolean entranceShut;
    /** The current room's enemies. Kept as references so a check works even where nobody has the chunk loaded. */
    private final Map<UUID, Mob> mobs = new HashMap<>();
    private int total;
    private final boolean[] supplied;
    private final ServerBossEvent bar;
    private final RandomSource random;

    DungeonHalls(DungeonDefinition def, BlockPos center, String token) {
        this.def = def;
        this.c = center;
        this.token = token;
        Random pick = new Random(center.asLong() ^ token.hashCode());
        this.rooms = List.copyOf(def.pickHalls(pick));
        List<Kind> kinds = new ArrayList<>();
        for (HallRoom r : rooms) kinds.add(r.kind());
        this.layout = new HallLayout(def.arenaRadius(), kinds, HallLayout.randomShifts(rooms.size(), pick));
        this.supplied = new boolean[rooms.size()];
        this.random = RandomSource.create(pick.nextLong());
        this.bar = new ServerBossEvent(Component.literal(def.name()), BossEvent.BossBarColor.GREEN, BossEvent.BossBarOverlay.PROGRESS);
    }

    HallRoom room(int i) {
        return rooms.get(i);
    }

    int roomCount() {
        return rooms.size();
    }

    boolean allCleared() {
        return current >= rooms.size();
    }

    /** This run's room names in order, for the welcome message. */
    List<String> roomNames() {
        return rooms.stream().map(HallRoom::name).toList();
    }

    /** Space the rooms, passages and tunnel can take up (for clearing entities). */
    static AABB bounds(BlockPos center, int radius) {
        int half = HallLayout.maxHalfWidth() + 3;
        return new AABB(center.getX() - half, FLOOR - CLEAR_DEPTH, center.getZ() + radius - 2,
                center.getX() + half + 1, FLOOR + CLEAR_HEIGHT, center.getZ() + HallLayout.maxBackWall(radius, MAX_ROOMS) + 3);
    }

    // ================================================================ building

    /**
     * Removes anything left from an earlier run in this slot (any dungeon, any layout). Call before building the arena.
     * Skips chunk sections that are only air, so it stays quick even though the box is big.
     */
    static void clearSlot(ServerLevel level, BlockPos center) {
        int half = HallLayout.maxHalfWidth() + 3;
        int x0 = center.getX() - half;
        int x1 = center.getX() + half;
        int z0 = center.getZ() + 6;
        int z1 = center.getZ() + HallLayout.maxBackWall(60, MAX_ROOMS) + 3;
        int y0 = FLOOR - CLEAR_DEPTH;
        int y1 = FLOOR + CLEAR_HEIGHT;
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    int index = chunk.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= chunk.getSections().length) continue;
                    LevelChunkSection section = chunk.getSection(index);
                    if (section.hasOnlyAir()) continue;
                    for (int x = Math.max(x0, cx << 4); x <= Math.min(x1, (cx << 4) + 15); x++) {
                        for (int z = Math.max(z0, cz << 4); z <= Math.min(z1, (cz << 4) + 15); z++) {
                            for (int y = Math.max(y0, sy << 4); y <= Math.min(y1, (sy << 4) + 15); y++) {
                                p.set(x, y, z);
                                if (!level.getBlockState(p).isAir()) level.setBlock(p, air, FLAGS);
                            }
                        }
                    }
                }
            }
        }
    }

    /** Builds the tunnel, the rooms, the passages and the entry room. Call after the arena is built. */
    void build(ServerLevel level) {
        new Builder(level).build();
    }

    private final class Builder {
        final ServerLevel level;
        final ArenaTheme t;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        final int r;
        final boolean frozen;

        Builder(ServerLevel level) {
            this.level = level;
            this.t = ArenaTheme.get(def.theme());
            this.r = layout.arenaRadius();
            this.frozen = def.theme().equals("alpha_yeti") || def.theme().equals("snow_queen");
        }

        void set(int dx, int y, int dz, BlockState state) {
            level.setBlock(pos.set(c.getX() + dx, y, c.getZ() + dz), state, FLAGS);
        }

        BlockState get(int dx, int y, int dz) {
            return level.getBlockState(pos.set(c.getX() + dx, y, c.getZ() + dz));
        }

        BlockState pick(BlockState[] states) {
            return states[random.nextInt(states.length)];
        }

        /** Inside the arena's circle and edge ring, which the arena builder owns. */
        boolean arenaOwns(int dx, int dz, int extra) {
            int rr = r + extra;
            return dx * dx + dz * dz <= rr * rr;
        }

        void build() {
            List<Rect> all = layout.all();
            // Shell everything first, then carve, so overlapping shells never fill a neighbour's inside.
            for (Rect rect : all) shell(rect);
            for (Rect rect : all) carve(rect);
            for (int i = 0; i < layout.rooms(); i++) {
                doorway(layout.room(i).cx(), layout.exitZ(i));
                doorway(layout.room(i).cx(), layout.entranceZ(i));
            }
            doorway(layout.entry().cx(), layout.entry().z0() - 1);
            tunnel();
            for (int i = 0; i < layout.rooms(); i++) decorate(i);
            entry();
            for (int i = 0; i < layout.rooms(); i++) seal(level, i, true);
            setArenaGap(level, true);
        }

        /** A solid box around a room: walls, a floor bed, a roof and an invisible layer over the roof. */
        void shell(Rect rect) {
            for (int dx = rect.x0() - 1; dx <= rect.x1() + 1; dx++) {
                for (int dz = rect.z0() - 1; dz <= rect.z1() + 1; dz++) {
                    if (arenaOwns(dx, dz, 3)) continue;
                    boolean edge = dx == rect.x0() - 1 || dx == rect.x1() + 1 || dz == rect.z0() - 1 || dz == rect.z1() + 1;
                    for (int y = -3; y < 0; y++) set(dx, FLOOR + y, dz, t.base);
                    for (int y = 0; y < rect.height(); y++) {
                        if (edge) set(dx, FLOOR + y, dz, y == 0 ? t.pillarBase : pick(t.wall));
                        else if (get(dx, FLOOR + y, dz).isAir()) set(dx, FLOOR + y, dz, t.base);
                    }
                    if (get(dx, FLOOR + rect.height(), dz).isAir() || edge) {
                        set(dx, FLOOR + rect.height(), dz, random.nextInt(5) == 0 ? t.base : pick(t.wall));
                    }
                    // Only into open space: a low passage or tunnel's lid would otherwise punch an invisible (see-through)
                    // slot in the taller room wall it meets, right above the barred doorway.
                    if (get(dx, FLOOR + rect.height() + 1, dz).isAir()) {
                        set(dx, FLOOR + rect.height() + 1, dz, Blocks.BARRIER.defaultBlockState());
                    }
                }
            }
        }

        /** Hollows a room out and lays its floor. */
        void carve(Rect rect) {
            for (int dx = rect.x0(); dx <= rect.x1(); dx++) {
                for (int dz = rect.z0(); dz <= rect.z1(); dz++) {
                    if (arenaOwns(dx, dz, 3)) continue;
                    for (int y = 0; y < rect.height(); y++) set(dx, FLOOR + y, dz, Blocks.AIR.defaultBlockState());
                    boolean aisle = Math.abs(dx - rect.cx()) <= 1;
                    set(dx, FLOOR - 1, dz, aisle || random.nextInt(100) < 60 ? pick(t.path) : pick(t.top));
                    set(dx, FLOOR - 2, dz, t.under);
                    set(dx, FLOOR - 3, dz, t.base);
                }
            }
        }

        /** A doorway 3 wide and 4 tall in a wall row, with a lintel over it and a light each side. */
        void doorway(int cx, int dz) {
            for (int dx = cx - 1; dx <= cx + 1; dx++) {
                for (int y = 0; y < HallLayout.DOOR_HEIGHT; y++) set(dx, FLOOR + y, dz, Blocks.AIR.defaultBlockState());
                set(dx, FLOOR + HallLayout.DOOR_HEIGHT, dz, t.pillarBase);
                set(dx, FLOOR - 1, dz, t.plazaEdge);
            }
            // Pillars framing the doorway on the wall row.
            for (int y = 0; y < HallLayout.DOOR_HEIGHT; y++) {
                set(cx - 2, FLOOR + y, dz, t.pillar);
                set(cx + 2, FLOOR + y, dz, t.pillar);
            }
            torch(cx - 2, dz + 1, Direction.SOUTH, 2);
            torch(cx + 2, dz + 1, Direction.SOUTH, 2);
            torch(cx - 2, dz - 1, Direction.NORTH, 2);
            torch(cx + 2, dz - 1, Direction.NORTH, 2);
        }

        /** A wall torch (soul torch with soul lanterns) on the face of the block behind it, if there's room. */
        void torch(int dx, int dz, Direction facing, int y) {
            if (!get(dx, FLOOR + y, dz).isAir()) return;
            BlockState s = t.wallLight != null && random.nextInt(3) == 0 ? t.wallLight
                    : t.light.is(Blocks.SOUL_LANTERN) ? Blocks.SOUL_WALL_TORCH.defaultBlockState() : Blocks.WALL_TORCH.defaultBlockState();
            if (s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) s = s.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            else if (s.hasProperty(BlockStateProperties.FACING)) s = s.setValue(BlockStateProperties.FACING, facing);
            pos.set(c.getX() + dx, FLOOR + y, c.getZ() + dz);
            if (s.canSurvive(level, pos)) level.setBlock(pos, s, FLAGS);
            else if (!s.is(Blocks.WALL_TORCH)) {
                BlockState plain = Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
                if (plain.canSurvive(level, pos)) level.setBlock(pos, plain, FLAGS);
            }
        }

        /** A light hanging from the ceiling on a chain (sea lanterns sit flush in the ceiling instead). */
        void hangingLight(int dx, int dz, int height) {
            if (!t.light.hasProperty(BlockStateProperties.HANGING)) {
                set(dx, FLOOR + height, dz, t.light);
                return;
            }
            int chain = height >= 10 ? 3 : height >= 7 ? 1 : 0;
            for (int y = 0; y < chain; y++) set(dx, FLOOR + height - 1 - y, dz, Blocks.CHAIN.defaultBlockState());
            set(dx, FLOOR + height - 1 - chain, dz, t.light.setValue(BlockStateProperties.HANGING, true));
        }

        /** From the arena's edge to the boss door: a roofed tunnel with lights. */
        void tunnel() {
            Rect tu = layout.tunnel();
            for (int dz = tu.z0() + 2; dz <= tu.z1() - 1; dz += 4) {
                if (arenaOwns(tu.x0(), dz, 4)) continue;
                torch(tu.x0(), dz, Direction.EAST, 2);
                torch(tu.x1(), dz, Direction.WEST, 2);
            }
        }

        void decorate(int i) {
            Rect room = layout.room(i);
            Kind kind = layout.kind(i);
            switch (kind) {
                case HALL -> pillarRows(room, room.x0() + 4, room.x1() - 4, 6);
                case GREAT_HALL -> greatHall(room);
                case PIT -> pit(room);
                case FLOODED -> flooded(room);
                case AMBUSH -> ambush(room);
                case GUARDIAN -> guardian(room);
                default -> {}
            }
            if (kind != Kind.AMBUSH) ribs(room, kind);
            else for (int dz = room.z0() + 6; dz < room.z1(); dz += 12) hangingLight(room.cx(), dz, room.height());
            rubble(room);
            plants(room);
            if (t.bush != null && room.height() >= 9) roots(room);
        }

        /** Arched ribs across the ceiling every 6 blocks, pilasters down the walls, lights between. */
        void ribs(Rect room, Kind kind) {
            int h = room.height();
            for (int dz = room.z0() + 3; dz <= room.z1() - 3; dz += 6) {
                for (int dx = room.x0(); dx <= room.x1(); dx++) set(dx, FLOOR + h - 1, dz, t.pillarBase);
                for (int side = 0; side < 2; side++) {
                    int wx = side == 0 ? room.x0() : room.x1();
                    int in = side == 0 ? 1 : -1;
                    // Chamfered corners make the beam read as an arch.
                    set(wx, FLOOR + h - 2, dz, t.pillarBase);
                    if (h >= 10) {
                        set(wx + in, FLOOR + h - 2, dz, t.pillarBase);
                        set(wx, FLOOR + h - 3, dz, t.pillarBase);
                    }
                    if (kind != Kind.GREAT_HALL) {
                        for (int y = 0; y < h - 2; y++) set(wx, FLOOR + y, dz, random.nextInt(5) == 0 ? t.pillarAlt : t.pillar);
                    }
                }
                int mid = dz + 3;
                if (mid > room.z1() - 2) continue;
                hangingLight(room.cx(), mid, h);
                if (room.x1() - room.x0() >= 22) {
                    hangingLight(room.cx() - 8, mid, h);
                    hangingLight(room.cx() + 8, mid, h);
                }
                torch(room.x0(), mid, Direction.EAST, 3);
                torch(room.x1(), mid, Direction.WEST, 3);
            }
        }

        /** Two rows of full-height pillars to fight around. */
        void pillarRows(Rect room, int west, int east, int step) {
            for (int dz = room.z0() + 4; dz <= room.z1() - 4; dz += step) {
                column(west, dz, room.height());
                column(east, dz, room.height());
            }
        }

        void column(int dx, int dz, int height) {
            set(dx, FLOOR - 1, dz, t.pillarBase);
            for (int y = 0; y < height; y++) {
                BlockState s = y == 0 || y == height - 1 ? t.pillarBase : random.nextInt(5) == 0 ? t.pillarAlt : t.pillar;
                set(dx, FLOOR + y, dz, s);
            }
        }

        /** Raised side ledges (for archers, and a high place to fight from), steps up, a wide aisle and pillars. */
        void greatHall(Rect room) {
            for (int dz = room.z0() + 2; dz <= room.z1() - 2; dz++) {
                for (int w = 0; w < 3; w++) {
                    for (int y = 0; y < 3; y++) {
                        set(room.x0() + w, FLOOR + y, dz, y == 2 ? pick(t.plaza) : pick(t.wall));
                        set(room.x1() - w, FLOOR + y, dz, y == 2 ? pick(t.plaza) : pick(t.wall));
                    }
                }
            }
            for (int dz : new int[] {room.z0() + 6, room.cz(), room.z1() - 6}) {
                for (int side = -1; side <= 1; side += 2) {
                    int edge = side < 0 ? room.x0() + 3 : room.x1() - 3;
                    set(edge, FLOOR, dz, t.plazaEdge);
                    set(edge, FLOOR + 1, dz, t.plazaEdge);
                    set(edge - side, FLOOR, dz, t.plazaEdge);
                    set(edge, FLOOR, dz + 1, t.plazaEdge);
                    set(edge, FLOOR + 1, dz + 1, t.plazaEdge);
                    set(edge - side, FLOOR, dz + 1, t.plazaEdge);
                }
            }
            for (int dz = room.z0(); dz <= room.z1(); dz++) {
                for (int dx = room.cx() - 2; dx <= room.cx() + 2; dx++) set(dx, FLOOR - 1, dz, Math.abs(dx - room.cx()) == 2 ? t.plazaEdge : pick(t.plaza));
            }
            pillarRows(room, room.cx() - 7, room.cx() + 7, 8);
            for (int dz = room.z0() + 5; dz <= room.z1() - 5; dz += 8) {
                set(room.x0() + 1, FLOOR + 3, dz, t.light);
                set(room.x1() - 1, FLOOR + 3, dz, t.light);
            }
        }

        /** A sunken round pit with stepped sides and a ring of pillars: the mid-boss room. */
        void pit(Rect room) {
            int cx = room.cx();
            int cz = room.cz();
            int rp = Math.min(room.x1() - room.x0(), room.z1() - room.z0()) / 2 - 3;
            for (int dx = -rp; dx <= rp; dx++) {
                for (int dz = -rp; dz <= rp; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d > rp) continue;
                    int depth = d < rp - 4 ? 3 : d < rp - 2 ? 2 : 1;
                    for (int y = 1; y <= depth; y++) set(cx + dx, FLOOR - y, cz + dz, Blocks.AIR.defaultBlockState());
                    BlockState top = d < 3 ? pick(t.plaza) : depth < 3 ? t.plazaEdge : pick(t.path);
                    set(cx + dx, FLOOR - 1 - depth, cz + dz, top);
                    set(cx + dx, FLOOR - 2 - depth, cz + dz, t.under);
                    set(cx + dx, FLOOR - 3 - depth, cz + dz, t.base);
                }
            }
            for (int k = 0; k < 8; k++) {
                double a = Math.PI * 2 * k / 8 + Math.PI / 8;
                int px = cx + (int) Math.round(Math.cos(a) * (rp + 2));
                int pz = cz + (int) Math.round(Math.sin(a) * (rp + 2));
                if (Math.abs(px - cx) <= 2) continue; // keep the walkway past the pit clear
                column(px, pz, room.height());
                set(px + (px < cx ? 1 : -1), FLOOR, pz, t.light);
            }
        }

        /** Two water channels down the room with bridges across (ice in the frozen dungeons). */
        void flooded(Rect room) {
            int off = (room.x1() - room.x0()) / 4 + 1;
            for (int side = -1; side <= 1; side += 2) {
                int mid = room.cx() + side * off;
                for (int dz = room.z0() + 1; dz <= room.z1() - 1; dz++) {
                    boolean bridge = (dz - room.z0()) % 8 == 4;
                    for (int dx = mid - 1; dx <= mid + 1; dx++) {
                        if (frozen) {
                            set(dx, FLOOR - 1, dz, bridge ? t.plazaEdge : Blocks.PACKED_ICE.defaultBlockState());
                            continue;
                        }
                        set(dx, FLOOR - 3, dz, t.base);
                        set(dx, FLOOR - 2, dz, Blocks.WATER.defaultBlockState());
                        set(dx, FLOOR - 1, dz, bridge ? t.plazaEdge : Blocks.WATER.defaultBlockState());
                        if (!bridge && random.nextInt(9) == 0) {
                            pos.set(c.getX() + dx, FLOOR, c.getZ() + dz);
                            BlockState pad = Blocks.LILY_PAD.defaultBlockState();
                            if (pad.canSurvive(level, pos)) level.setBlock(pos, pad, FLAGS);
                        }
                    }
                    if (bridge) {
                        set(mid - 2, FLOOR, dz - 1, t.light);
                        set(mid + 2, FLOOR, dz + 1, t.light);
                    }
                }
            }
            pillarRows(room, room.x0() + 2, room.x1() - 2, 8);
        }

        /** A long, narrow, dim gallery with alcoves on both sides where enemies wait. */
        void ambush(Rect room) {
            for (int dz = room.z0(); dz <= room.z1(); dz++) {
                boolean alcove = (dz - room.z0()) % 7 >= 2 && (dz - room.z0()) % 7 <= 4 && dz > room.z0() + 1 && dz < room.z1() - 1;
                for (int w = 0; w < 2; w++) {
                    for (int y = 0; y < room.height(); y++) {
                        if (alcove && y < 3) continue;
                        BlockState s = y == 3 && alcove ? t.pillarBase : pick(t.wall);
                        set(room.x0() + w, FLOOR + y, dz, s);
                        set(room.x1() - w, FLOOR + y, dz, s);
                    }
                }
            }
        }

        /** A raised round dais at the far end for the room's guardian, and pillars. */
        void guardian(Rect room) {
            int cx = room.cx();
            int cz = room.z0() + 8;
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d > 6) continue;
                    set(cx + dx, FLOOR, cz + dz, d > 5 ? t.plazaEdge : pick(t.plaza));
                }
            }
            for (int dx = -2; dx <= 2; dx++) set(cx + dx, FLOOR + 1, room.z0(), t.pillarBase);
            set(cx, FLOOR + 2, room.z0(), t.pillarBase);
            set(cx - 5, FLOOR + 1, cz, t.light);
            set(cx + 5, FLOOR + 1, cz, t.light);
            pillarRows(room, room.x0() + 3, room.x1() - 3, 6);
        }

        /**
         * A little fallen stone tucked against the side walls, never out on the fighting floor (person 2026-12-18:
         * too much random stuff on dungeon floors).
         */
        void rubble(Rect room) {
            for (int dz = room.z0(); dz <= room.z1(); dz++) {
                for (int dx = room.x0(); dx <= room.x1(); dx++) {
                    if (!HallDecor.againstWall(dx, room.x0(), room.x1()) || random.nextInt(100) >= HallDecor.RUBBLE_PERCENT) continue;
                    if (!get(dx, FLOOR, dz).isAir() || get(dx, FLOOR - 1, dz).isAir() || !get(dx, FLOOR - 1, dz).getFluidState().isEmpty()) continue;
                    set(dx, FLOOR, dz, random.nextInt(3) == 0 ? t.pillarBroken : pick(t.pillarSlabs));
                }
            }
        }

        /** A few plants along the side walls only, so the floor you fight on stays clear. */
        void plants(Rect room) {
            if (t.plants.length == 0) return;
            for (int dz = room.z0(); dz <= room.z1(); dz++) {
                for (int dx = room.x0(); dx <= room.x1(); dx++) {
                    if (!HallDecor.nearWall(dx, room.x0(), room.x1()) || random.nextInt(100) >= HallDecor.PLANT_PERCENT) continue;
                    if (!get(dx, FLOOR, dz).isAir()) continue;
                    BlockState plant = pick(t.plants);
                    if (plant.is(Blocks.COBWEB)) continue; // webs in a fight are no fun
                    pos.set(c.getX() + dx, FLOOR, c.getZ() + dz);
                    if (plant.canSurvive(level, pos)) level.setBlock(pos, plant, FLAGS);
                }
            }
        }

        /** Leaves and roots creeping through cracks in high ceilings. */
        void roots(Rect room) {
            int h = room.height();
            for (int dz = room.z0(); dz <= room.z1(); dz++) {
                for (int dx = room.x0(); dx <= room.x1(); dx++) {
                    if (random.nextInt(100) >= 3 || !get(dx, FLOOR + h - 1, dz).isAir()) continue;
                    set(dx, FLOOR + h - 1, dz, t.bush);
                    if (random.nextBoolean() && get(dx, FLOOR + h - 2, dz).isAir()) set(dx, FLOOR + h - 2, dz, t.bush);
                }
            }
        }

        /** The room where the party arrives: a small plaza with lights, the way on ahead. */
        void entry() {
            Rect e = layout.entry();
            for (int dz = e.z0(); dz <= e.z1(); dz++) {
                for (int dx = e.x0(); dx <= e.x1(); dx++) {
                    double d = Math.sqrt(Math.pow(dx - e.cx(), 2) + Math.pow(dz - e.cz(), 2));
                    if (d < 4) set(dx, FLOOR - 1, dz, d > 3 ? t.plazaEdge : pick(t.plaza));
                }
            }
            column(e.x0() + 1, e.z0() + 1, e.height());
            column(e.x1() - 1, e.z0() + 1, e.height());
            set(e.x0() + 1, FLOOR, e.z1() - 1, t.light);
            set(e.x1() - 1, FLOOR, e.z1() - 1, t.light);
            hangingLight(e.cx(), e.cz(), e.height());
            torch(e.x0(), e.cz(), Direction.EAST, 3);
            torch(e.x1(), e.cz(), Direction.WEST, 3);
        }
    }

    // ================================================================ gates

    private static BlockState bars() {
        return Blocks.IRON_BARS.defaultBlockState().setValue(IronBarsBlock.EAST, true).setValue(IronBarsBlock.WEST, true);
    }

    private void gate(ServerLevel level, int cx, int dz, boolean closed) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = cx - 1; dx <= cx + 1; dx++) {
            for (int y = 0; y < HallLayout.DOOR_HEIGHT; y++) {
                level.setBlock(pos.set(c.getX() + dx, FLOOR + y, c.getZ() + dz), closed ? bars() : Blocks.AIR.defaultBlockState(), FLAGS);
            }
        }
        double x = c.getX() + cx + 0.5;
        double z = c.getZ() + dz + 0.5;
        level.sendParticles(ParticleTypes.CLOUD, x, FLOOR + 1.5, z, 30, 1.2, 1.0, 0.2, 0.02);
        level.playSound(null, x, FLOOR + 1, z, closed ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.2f, 0.7f);
    }

    /** Closes (iron bars) or opens the exit doorway of room {@code i}. */
    void seal(ServerLevel level, int i, boolean closed) {
        gate(level, layout.room(i).cx(), layout.exitZ(i), closed);
    }

    /**
     * Opens or closes the arena's south edge where the tunnel meets it. Open (with the tunnel's roof over it) while the
     * party fights the rooms, closed (edge wall and invisible wall) as soon as the boss wakes.
     */
    void setArenaGap(ServerLevel level, boolean open) {
        ArenaTheme t = ArenaTheme.get(def.theme());
        int r = layout.arenaRadius();
        int r2 = r * r;
        int edge = (r + 2) * (r + 2);
        int outer = (r + 3) * (r + 3);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -HallLayout.TUNNEL_HALF; dx <= HallLayout.TUNNEL_HALF; dx++) {
            for (int dz = r - 2; dz <= r + 4; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= r2 || d2 > outer) continue;
                for (int y = 0; y < Math.max(t.barrierHeight, 30); y++) {
                    BlockState s;
                    if (d2 <= edge) s = y < t.edgeHeight ? t.edge : Blocks.AIR.defaultBlockState();
                    else s = y < t.barrierHeight ? Blocks.BARRIER.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    if (open && y < HallLayout.PASSAGE_HEIGHT) s = Blocks.AIR.defaultBlockState();
                    else if (open && y == HallLayout.PASSAGE_HEIGHT) s = t.wall[0];
                    level.setBlock(pos.set(c.getX() + dx, FLOOR + y, c.getZ() + dz), s, FLAGS);
                }
            }
        }
    }

    // ================================================================ the fight

    /**
     * Every second while the rooms are being fought.
     * @param fighters the run's fighters (alive, not spirits) who are in the dungeon
     * @param watchers everyone in the run who is in the dungeon (fighters and spirits), who see the room's bar
     * @return true when someone has stepped into the arena and the boss should wake
     */
    boolean tick(ServerLevel level, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers) {
        syncBar(watchers);
        if (active) {
            mobs.entrySet().removeIf(entry -> gone(level, entry));
            leash(level);
            HallRoom room = room(current);
            int left = mobs.size();
            boolean lastWave = wave >= room.waveCount() - 1;
            if (!lastWave && left <= NEXT_WAVE_AT) {
                spawnWave(level, wave + 1, fighters, watchers);
                left = mobs.size();
            } else if (left == 0) {
                cleared(level, fighters, watchers);
                return false;
            }
            String waves = room.waveCount() > 1 ? " (wave " + (wave + 1) + "/" + room.waveCount() + ")" : "";
            bar.setName(Component.literal(room.name() + waves + ": " + left + (left == 1 ? " enemy" : " enemies") + " left"));
            bar.setProgress(total == 0 ? 0f : Math.max(0f, Math.min(1f, left / (float) total)));
            if (wave >= room.waveCount() - 1 && left > 0 && left <= GLOW_AT) {
                for (Mob m : mobs.values()) if (!m.hasGlowingTag()) m.setGlowingTag(true);
            }
            return false;
        }
        if (!allCleared()) {
            for (ServerPlayer p : fighters) {
                if (layout.triggers(current, p.getX() - c.getX() - 0.5, p.getZ() - c.getZ() - 0.5)) {
                    startRoom(level, fighters, watchers);
                    break;
                }
            }
            return false;
        }
        for (ServerPlayer p : fighters) {
            if (layout.inArena(p.getX() - c.getX() - 0.5, p.getZ() - c.getZ() - 0.5)) return true;
        }
        return false;
    }

    /** True once an enemy is dead or discarded. One that was only unloaded with its chunk still counts. */
    private static boolean gone(ServerLevel level, Map.Entry<UUID, Mob> entry) {
        Entity now = level.getEntity(entry.getKey());
        if (now instanceof Mob m && m != entry.getValue()) entry.setValue(m); // reloaded from disk as a new object
        Mob m = entry.getValue();
        if (m.isRemoved()) {
            Entity.RemovalReason why = m.getRemovalReason();
            return why == null || why.shouldDestroy();
        }
        return !m.isAlive();
    }

    private void syncBar(Collection<ServerPlayer> watchers) {
        boolean show = active;
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) {
            if (!show || !watchers.contains(p)) bar.removePlayer(p);
        }
        if (show) for (ServerPlayer p : watchers) bar.addPlayer(p);
    }

    /** Wakes the current room: its first wave (and its guardian) appears and comes for the party. */
    void startRoom(ServerLevel level, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers) {
        HallRoom room = room(current);
        partySize = Math.max(1, fighters.size());
        power = com.dominiontrademarketing.kingdomcore.rules.BossPower.powerLevel(def.tier(), PowerScaling.strongestOf(fighters));
        mobs.clear();
        active = true;
        wave = -1;
        if (layout.kind(current) == Kind.AMBUSH) {
            // The way back slams shut. Anyone still behind is brought in first, so nobody is locked out.
            int[] at = layout.checkpoint(current);
            for (ServerPlayer p : fighters) {
                if (layout.hallAt(p.getX() - c.getX() - 0.5, p.getZ() - c.getZ() - 0.5) != current) {
                    p.teleportTo(level, c.getX() + at[0] + 0.5, FLOOR, c.getZ() + at[1] + 0.5 - 2, 180f, 0f);
                }
            }
            gate(level, layout.room(current).cx(), layout.entranceZ(current), true);
            entranceShut = true;
        }
        if (room.hasGuardian()) {
            int[] spot = guardianSpot();
            Mob g = spawn(level, room.guardian(), spot[0], spot[1]);
            if (g != null) {
                boost(g, GUARDIAN_HEALTH, room.guardianHealthFor(partySize));
                if (!room.guardianName().isEmpty()) {
                    g.setCustomName(Component.literal(room.guardianName()).withStyle(ChatFormatting.GOLD));
                    g.setCustomNameVisible(true);
                }
                g.setGlowingTag(true);
                mobs.put(g.getUUID(), g);
            }
        }
        boolean ambush = layout.kind(current) == Kind.AMBUSH;
        for (ServerPlayer p : watchers) {
            title(p, Component.literal(ambush ? "Ambush!" : room.name()).withStyle(ambush ? ChatFormatting.RED : ChatFormatting.GOLD),
                    Component.literal(ambush ? room.name() + ": the way back is shut" : "Room " + (current + 1) + " of " + rooms.size())
                            .withStyle(ChatFormatting.GRAY));
            p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.5f, 1.2f);
        }
        spawnWave(level, 0, fighters, List.of());
        if (mobs.isEmpty()) KingdomCore.LOGGER.error("Dungeon {}: room {} spawned no enemies", def.id(), room.name());
        syncBar(watchers);
    }

    /** Spawns wave {@code w} of the current room from one side of it (the first wave always comes from ahead). */
    private void spawnWave(ServerLevel level, int w, Collection<ServerPlayer> fighters, Collection<ServerPlayer> announce) {
        HallRoom room = room(current);
        wave = w;
        From from = from(layout.kind(current), w);
        for (String id : room.spawnList(w, partySize)) {
            int[] spot = spot(from);
            Mob m = spawn(level, id, spot[0], spot[1]);
            if (m != null) mobs.put(m.getUUID(), m);
        }
        for (String id : room.eliteList(w)) {
            int[] spot = spot(from);
            Mob m = spawn(level, id, spot[0], spot[1]);
            if (m == null) continue;
            elite(m);
            mobs.put(m.getUUID(), m);
        }
        total = mobs.size();
        for (Mob m : mobs.values()) {
            ServerPlayer target = nearest(m, fighters);
            if (target != null && m.getTarget() == null) m.setTarget(target);
        }
        if (w > 0) {
            String where = switch (from) {
                case BEHIND -> "Behind you!";
                case FLANKS -> "From the sides!";
                case LEDGES -> "On the ledges!";
                case CENTER -> "In the middle!";
                case AHEAD -> "Ahead!";
            };
            for (ServerPlayer p : announce) {
                title(p, Component.literal("Wave " + (w + 1)).withStyle(ChatFormatting.RED), Component.literal(where).withStyle(ChatFormatting.GOLD));
                p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.4f, 1.5f);
            }
        }
    }

    /** Where a room's waves come from: the first from ahead (or its alcoves, or the pit), later ones from a random side. */
    private From from(Kind kind, int w) {
        From[] later = switch (kind) {
            case GREAT_HALL -> new From[] {From.LEDGES, From.FLANKS, From.BEHIND};
            case PIT -> new From[] {From.FLANKS, From.BEHIND, From.AHEAD};
            case AMBUSH -> new From[] {From.BEHIND, From.AHEAD};
            case FLOODED -> new From[] {From.BEHIND, From.FLANKS};
            case GUARDIAN -> new From[] {From.FLANKS, From.BEHIND};
            default -> new From[] {From.BEHIND, From.FLANKS, From.AHEAD};
        };
        if (w > 0) return later[random.nextInt(later.length)];
        return switch (kind) {
            case GREAT_HALL -> random.nextBoolean() ? From.LEDGES : From.AHEAD;
            case PIT -> From.CENTER;
            case AMBUSH -> From.FLANKS;
            default -> From.AHEAD;
        };
    }

    /** A rough spot (offsets from the arena center) in the current room on the given side. */
    private int[] spot(From from) {
        Rect r = layout.room(current);
        int w = r.x1() - r.x0();
        int len = r.z1() - r.z0();
        int x = r.x0() + 1 + random.nextInt(Math.max(1, w - 1));
        int z = r.z0() + 1 + random.nextInt(Math.max(1, len - 1));
        return switch (from) {
            case AHEAD -> new int[] {x, r.z0() + 1 + random.nextInt(Math.max(1, len / 3))};
            case BEHIND -> new int[] {x, r.z1() - random.nextInt(Math.max(1, len / 4))};
            case FLANKS, LEDGES -> new int[] {random.nextBoolean() ? r.x0() + random.nextInt(3) : r.x1() - random.nextInt(3), z};
            case CENTER -> new int[] {r.cx() + random.nextInt(7) - 3, r.cz() + random.nextInt(7) - 3};
        };
    }

    /** Where the guardian stands: its dais, or the middle of the room. */
    private int[] guardianSpot() {
        Rect r = layout.room(current);
        return layout.kind(current) == Kind.GUARDIAN ? new int[] {r.cx(), r.z0() + 8} : new int[] {r.cx(), r.cz()};
    }

    /** An elite: twice the health, glowing, named for its trick, and it keeps that trick. */
    private void elite(Mob m) {
        Trick trick = TRICKS.get(random.nextInt(TRICKS.size()));
        boost(m, ELITE_HEALTH, 2.0);
        m.addEffect(new MobEffectInstance(trick.effect(), MobEffectInstance.INFINITE_DURATION, trick.amplifier(), false, true));
        m.setCustomName(Component.literal(trick.name() + " ").append(m.getType().getDescription()).withStyle(ChatFormatting.YELLOW));
        m.setCustomNameVisible(true);
        m.setGlowingTag(true);
    }

    private static void boost(Mob m, ResourceLocation id, double times) {
        AttributeInstance health = m.getAttribute(Attributes.MAX_HEALTH);
        if (health == null || times <= 1) return;
        health.addOrReplacePermanentModifier(new AttributeModifier(id, times - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        m.setHealth(m.getMaxHealth());
    }

    /**
     * The highest spot in a column of the current room where a mob can stand (a ledge, the floor, an alcove or the
     * bottom of the pit), or null if it's all blocked or water.
     */
    @Nullable
    private BlockPos stand(ServerLevel level, int dx, int dz) {
        Rect r = layout.room(current);
        for (int y = FLOOR + r.height() - 2; y >= FLOOR - 4; y--) {
            BlockPos p = new BlockPos(c.getX() + dx, y, c.getZ() + dz);
            BlockState below = level.getBlockState(p.below());
            if (below.getCollisionShape(level, p.below()).isEmpty()) continue;
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) continue;
            if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
            if (!level.getBlockState(p).getFluidState().isEmpty() || !below.getFluidState().isEmpty()) return null;
            if (below.is(Blocks.BARRIER)) continue;
            return p;
        }
        return null;
    }

    @Nullable
    private Mob spawn(ServerLevel level, String id, int dx, int dz) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type == null) {
            KingdomCore.LOGGER.error("Dungeon {}: unknown room enemy {}", def.id(), id);
            return null;
        }
        Entity e = type.create(level);
        if (!(e instanceof Mob mob)) {
            if (e != null) e.discard();
            KingdomCore.LOGGER.error("Dungeon {}: room enemy {} isn't a mob", def.id(), id);
            return null;
        }
        Rect r = layout.room(current);
        // Find open ground near the wanted spot (pillars, ledges and water are in the way sometimes).
        BlockPos at = null;
        for (int tries = 0; tries < 16 && at == null; tries++) {
            int x = Math.max(r.x0(), Math.min(r.x1(), dx + (tries == 0 ? 0 : random.nextInt(5) - 2)));
            int z = Math.max(r.z0(), Math.min(r.z1(), dz + (tries == 0 ? 0 : random.nextInt(5) - 2)));
            at = stand(level, x, z);
        }
        if (at == null) at = stand(level, r.cx(), r.cz());
        if (at == null) at = new BlockPos(c.getX() + r.cx(), FLOOR, c.getZ() + r.cz());
        mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, random.nextFloat() * 360f, 0f);
        EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null);
        mob.setPersistenceRequired();
        PowerScaling.hall(mob, power);
        mob.addTag(DungeonManager.RUN_TAG);
        mob.addTag(DungeonManager.TOKEN_PREFIX + token);
        mob.restrictTo(new BlockPos(c.getX() + r.cx(), FLOOR, c.getZ() + r.cz()), Math.max(r.x1() - r.x0(), r.z1() - r.z0()) / 2 + 4);
        if (!level.addFreshEntity(mob)) return null;
        level.sendParticles(ParticleTypes.POOF, mob.getX(), mob.getY() + 0.8, mob.getZ(), 12, 0.3, 0.5, 0.3, 0.02);
        return mob;
    }

    /** Enemies that wander off (out of the rooms, into another room, the tunnel or the arena) are put back. */
    private void leash(ServerLevel level) {
        Rect r = layout.room(current);
        for (Mob e : mobs.values()) {
            if (e.isRemoved()) continue;
            int at = layout.hallAt(e.getX() - c.getX() - 0.5, e.getZ() - c.getZ() - 0.5);
            boolean away = at == HallLayout.OUTSIDE || at == HallLayout.TUNNEL || (at >= 0 && at != current);
            if (away || e.getY() < FLOOR - 7 || e.getY() > FLOOR + r.height() + 1) {
                BlockPos p = stand(level, r.cx(), r.cz());
                if (p == null) p = new BlockPos(c.getX() + r.cx(), FLOOR, c.getZ() + r.cz());
                e.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            }
        }
    }

    @Nullable
    private static ServerPlayer nearest(Entity from, Collection<ServerPlayer> players) {
        ServerPlayer best = null;
        double bestD = Double.MAX_VALUE;
        for (ServerPlayer p : players) {
            double d = p.distanceToSqr(from);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    /** The last wave is down: open the way on (and back), heal everyone, pay out, maybe leave supplies. */
    private void cleared(ServerLevel level, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers) {
        HallRoom room = room(current);
        active = false;
        seal(level, current, false);
        if (entranceShut) {
            gate(level, layout.room(current).cx(), layout.entranceZ(current), false);
            entranceShut = false;
        }
        boolean last = current == rooms.size() - 1;
        if (room.supplies()) supplies(fighters);
        for (ServerPlayer p : watchers) {
            title(p, Component.literal(room.name() + " cleared").withStyle(ChatFormatting.GREEN),
                    Component.literal(last ? "The way to the " + def.name() + " is open" : "The gate opens").withStyle(ChatFormatting.GRAY));
            p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.1f);
        }
        for (ServerPlayer p : fighters) {
            p.setHealth(p.getMaxHealth());
            p.removeEffect(MobEffects.POISON);
            p.removeEffect(MobEffects.WITHER);
            if (room.coinReward() > 0) Coins.give(p, room.coinReward(), room.name() + " cleared");
            if (room.supplies()) p.sendSystemMessage(Chat.info("Supplies from " + room.name() + " are in your bag: a healing potion and food"
                    + (com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo.isArcher(p) ? "." : ", and arrows.")));
        }
        current++;
        bar.removeAllPlayers();
        if (last) {
            for (ServerPlayer p : watchers) {
                p.sendSystemMessage(Component.literal("Every room is clear. Walk into the arena when your party is ready: the "
                        + def.name() + " wakes as soon as someone steps in, and everyone else is pulled in with you.").withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
    }

    /** Supplies for each fighter, straight into their bag (no shared chest to fight over): healing, food, arrows. */
    private void supplies(Collection<ServerPlayer> fighters) {
        supplied[current] = true;
        for (ServerPlayer p : fighters) {
            // Archers shoot free arrows (skills/ArcherAmmo), so they get none to carry around.
            boolean archer = com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo.isArcher(p);
            List<ItemStack> kit = new java.util.ArrayList<>(List.of(
                    PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING),
                    new ItemStack(Items.COOKED_BEEF, 4)));
            if (!archer) kit.add(new ItemStack(Items.ARROW, 16));
            com.dominiontrademarketing.kingdomcore.qol.SharedLoot.give(p, kit);
        }
    }

    static void title(ServerPlayer p, Component title, Component subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 30, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        p.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    /** The boss wakes: close the arena behind the party. */
    void wake(ServerLevel level) {
        bossAwake = true;
        active = false;
        bar.removeAllPlayers();
        setArenaGap(level, false);
    }

    // ================================================================ spots

    /** Where player {@code i} of {@code count} arrives: the entry room, facing north. */
    double[] start(int i, int count) {
        double x = (i - (count - 1) / 2.0) * 1.5;
        return new double[] {c.getX() + 0.5 + layout.startX() + Math.max(-4, Math.min(4, x)), c.getZ() + 0.5 + layout.startZ()};
    }

    /** Where a fallen raider comes back before the boss wakes: just inside the room being fought (or the boss door). */
    double[] comeback() {
        if (allCleared()) return new double[] {c.getX() + 0.5, c.getZ() + 0.5 + layout.bossDoorZ() - 2};
        int[] at = layout.checkpoint(current);
        return new double[] {c.getX() + 0.5 + at[0], c.getZ() + 0.5 + at[1]};
    }

    /** True when a spot is somewhere a raider (or a watching spirit) may be. */
    boolean inside(double x, double z) {
        return layout.inside(x - c.getX() - 0.5, z - c.getZ() - 0.5);
    }

    // ================================================================ admin and cleanup

    /**
     * For admins and the play test: wakes the next room if nobody has yet (and moves the caller to its entrance),
     * otherwise downs the wave being fought. With {@code all}, clears every room and moves the caller into the arena.
     */
    Component skip(ServerLevel level, ServerPlayer caller, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers, boolean all) {
        if (bossAwake) return Chat.info("The " + def.name() + " is already awake.");
        if (all) {
            int guard = 0;
            while (!allCleared() && guard++ < 64) {
                if (!active) startRoom(level, fighters, watchers);
                killRoom();
                tick(level, fighters, watchers);
            }
            caller.teleportTo(level, c.getX() + 0.5, FLOOR, c.getZ() + 0.5 + layout.arenaRadius() - 4, 180f, 0f);
            return Chat.info("Skipped every room. Into the arena.");
        }
        if (allCleared()) return Chat.info("Every room is already clear. Walk into the arena.");
        if (!active) {
            int i = current;
            int[] at = layout.checkpoint(i);
            caller.teleportTo(level, c.getX() + at[0] + 0.5, FLOOR, c.getZ() + at[1] + 0.5, 180f, 0f);
            startRoom(level, fighters, watchers);
            return Chat.info("Woke room " + (i + 1) + ": " + room(i).name() + ".");
        }
        String name = room(current).name();
        int w = wave + 1;
        killRoom();
        tick(level, fighters, watchers);
        return Chat.info("Downed wave " + w + " of " + name + ".");
    }

    /** Removes every enemy of the room's current wave (admin skip and checks). */
    void killRoom() {
        for (Mob m : mobs.values()) m.discard();
        mobs.clear();
    }

    /** The run is over: take the bar off everyone. The arena clean-up removes the enemies. */
    void end() {
        bar.removeAllPlayers();
        mobs.clear();
    }

    /** How many room enemies are up right now (for checks). */
    int enemiesUp(ServerLevel level) {
        int n = 0;
        for (Mob m : mobs.values()) if (m.isAlive()) n++;
        return n;
    }

    /** The current room's enemies that are up (for checks). */
    List<Mob> mobsUp() {
        return mobs.values().stream().filter(Mob::isAlive).toList();
    }

    int wave() {
        return wave;
    }

    /** True when room {@code i}'s exit is closed with bars (for checks). */
    boolean sealed(ServerLevel level, int i) {
        return level.getBlockState(new BlockPos(c.getX() + layout.room(i).cx(), FLOOR + 1, c.getZ() + layout.exitZ(i))).is(Blocks.IRON_BARS);
    }

    /** True when room {@code i}'s way back is closed with bars (ambush rooms, while they're fought). */
    boolean entranceSealed(ServerLevel level, int i) {
        return level.getBlockState(new BlockPos(c.getX() + layout.room(i).cx(), FLOOR + 1, c.getZ() + layout.entranceZ(i))).is(Blocks.IRON_BARS);
    }

    /** True once room {@code i} handed out its supplies (for checks). */
    boolean supplied(int i) {
        return supplied[i];
    }

    /**
     * Holes in the shell (for checks): any air or invisible barrier in a room's or the entry's walls or roof, other
     * than its doorways, and in the roof over the passages and tunnel. Players see the sky through either.
     */
    List<String> shellHoles(ServerLevel level) {
        List<String> out = new ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int r = layout.arenaRadius() + 4;
        List<Rect> boxes = new ArrayList<>();
        for (int i = 0; i < layout.rooms(); i++) boxes.add(layout.room(i));
        boxes.add(layout.entry());
        for (Rect box : boxes) {
            String name = box == layout.entry() ? "entry" : room(boxes.indexOf(box)).name();
            for (int dx = box.x0() - 1; dx <= box.x1() + 1; dx++) {
                for (int dz = box.z0() - 1; dz <= box.z1() + 1; dz++) {
                    boolean edge = dx == box.x0() - 1 || dx == box.x1() + 1 || dz == box.z0() - 1 || dz == box.z1() + 1;
                    boolean doorRow = dz == box.z0() - 1 || dz == box.z1() + 1;
                    for (int y = edge ? 0 : box.height(); y <= box.height(); y++) {
                        if (doorRow && Math.abs(dx - box.cx()) <= 1 && y < HallLayout.DOOR_HEIGHT) continue;
                        if (hole(level, p, dx, y, dz)) out.add(name + " @" + dx + "," + y + "," + dz);
                    }
                }
            }
        }
        List<Rect> ways = new ArrayList<>(layout.passages());
        ways.add(layout.tunnel());
        for (Rect w : ways) {
            for (int dx = w.x0(); dx <= w.x1(); dx++) {
                for (int dz = w.z0(); dz <= w.z1(); dz++) {
                    if (dx * dx + dz * dz <= r * r) continue; // the arena builder owns this end
                    if (hole(level, p, dx, w.height(), dz)) out.add((w == layout.tunnel() ? "tunnel" : "passage") + " roof @" + dx + "," + dz);
                }
            }
        }
        return out;
    }

    private boolean hole(ServerLevel level, BlockPos.MutableBlockPos p, int dx, int y, int dz) {
        BlockState s = level.getBlockState(p.set(c.getX() + dx, FLOOR + y, c.getZ() + dz));
        return s.isAir() || s.is(Blocks.BARRIER);
    }

    /** True when the arena's south edge is open to the tunnel (for checks). */
    boolean tunnelOpen(ServerLevel level) {
        int z = layout.arenaRadius() + 3;
        return level.getBlockState(new BlockPos(c.getX(), FLOOR + 1, c.getZ() + z)).isAir()
                && level.getBlockState(new BlockPos(c.getX(), FLOOR + 1, c.getZ() + z - 1)).isAir();
    }

    /** Short status for /kingdom dungeon (admins) and checks. */
    String status(ServerLevel level) {
        if (bossAwake) return "boss awake";
        if (allCleared()) return "rooms clear, boss asleep";
        return "room " + (current + 1) + "/" + rooms.size() + " " + room(current).name()
                + (active ? " (wave " + (wave + 1) + ", " + enemiesUp(level) + " up)" : " (waiting)");
    }

    /** Gives a short protection after coming back so a raider isn't hit the moment they land. */
    static void protect(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false, true));
    }
}
