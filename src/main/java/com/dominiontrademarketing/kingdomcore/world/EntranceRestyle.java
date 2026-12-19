package com.dominiontrademarketing.kingdomcore.world;

import java.util.Queue;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Cave entrances built before they got lined walls (2026-12-18 morning) get the lined look when their chunk next
 * loads: each old chunk is searched once for an entrance's lamp post (a lantern on two spruce fences beside stone
 * brick stairs), the entrance is worked out from its stairs ({@link CaveEntrances#infer}) and its walls are lined
 * ({@link CaveEntrances#restyle}). Found entrances also go into the {@link EntranceBook}. Saved per chunk as
 * {@link WorldGen#STYLE_PASS}. A couple of milliseconds a tick at most.
 */
public final class EntranceRestyle {
    /** 4: also closes up entrances that crowd another, sit by town or were cut by a road; lines up to the grass. */
    public static final int VERSION = 5;
    private static final long BUDGET_NS = 2_000_000L;
    private static final Queue<Long> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Set<Long> QUEUED = ConcurrentHashMap.newKeySet();
    private static final Set<Long> DONE = ConcurrentHashMap.newKeySet();
    static final AtomicLong RESTYLED = new AtomicLong(), REMOVED = new AtomicLong();

    private EntranceRestyle() {}

    public static void register(IEventBus bus) {
        bus.addListener(EntranceRestyle::onLoad);
        bus.addListener(EntranceRestyle::onTick);
        bus.addListener((ServerStoppingEvent e) -> {
            QUEUE.clear();
            QUEUED.clear();
            DONE.clear();
        });
    }

    private static void onLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (chunk.getData(WorldGen.STYLE_PASS.get()) >= VERSION) return;
        if (event.isNewChunk()) {
            mark(chunk); // its entrances (if any) are built lined
            return;
        }
        long key = chunk.getPos().toLong();
        if (QUEUED.add(key)) QUEUE.add(key);
    }

    private static void mark(LevelChunk chunk) {
        chunk.setData(WorldGen.STYLE_PASS.get(), VERSION);
        chunk.setUnsaved(true);
    }

    private static void onTick(ServerTickEvent.Post event) {
        if (QUEUE.isEmpty()) return;
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        long t0 = System.nanoTime();
        int tries = QUEUE.size();
        Long key;
        while (tries-- > 0 && System.nanoTime() - t0 < BUDGET_NS && (key = QUEUE.poll()) != null) {
            ChunkPos cp = new ChunkPos(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
            if (chunk == null || chunk.getData(WorldGen.STYLE_PASS.get()) >= VERSION) {
                QUEUED.remove(key);
                continue;
            }
            boolean ready = true;
            for (int dx = -2; dx <= 2 && ready; dx++) {
                for (int dz = -2; dz <= 2 && ready; dz++) if (level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz) == null) ready = false;
            }
            if (!ready) {
                QUEUE.add(key);
                continue;
            }
            QUEUED.remove(key);
            check(level, chunk);
        }
    }

    /** Whether an entrance is in the ring round town where none should be (built before that rule, or the town moved). */
    /**
     * Admin/play test: closes up the entrance whose outside spot is {@code outside} the way an unwanted old one is
     * closed ("CAVE_CLOSED x y z blocks=N", or "CAVE_CLOSED none ..." when no entrance starts there).
     */
    public static String closeAt(ServerLevel level, BlockPos outside) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            CaveEntrances.Entrance e = CaveEntrances.inferFromStair(level, outside.relative(d, 5).below(4));
            if (e == null || !e.outside().equals(outside)) continue;
            int changed = CaveEntrances.remove(level, e);
            EntranceBook.forget(level.getServer(), e.outside());
            REMOVED.incrementAndGet();
            return "CAVE_CLOSED " + outside.getX() + " " + outside.getY() + " " + outside.getZ() + " blocks=" + changed;
        }
        return "CAVE_CLOSED none at " + outside.toShortString();
    }

    static boolean nearTown(ServerLevel level, BlockPos outside) {
        BlockPos town = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.center(level.getServer());
        return Math.hypot(outside.getX() - town.getX(), outside.getZ() - town.getZ()) < CaveEntrances.TOWN_GAP;
    }

    /** Closes an entrance up if it shouldn't be there: crowding a kept one, on kingdom land, by town, broken, or by a site. */
    private static boolean closeIfUnwanted(ServerLevel level, CaveEntrances.Entrance e) {
        if (!CaveEntrances.crowded(e.outside().getX(), e.outside().getZ(), e.outside()) && !RavineFill.onKingdomLand(level, e.outside())
                && !nearTown(level, e.outside()) && !broken(level, e) && !CaveEntrances.nearStructure(level, e.outside(), 1)) return false;
        CaveEntrances.remove(level, e);
        EntranceBook.forget(level.getServer(), e.outside());
        REMOVED.incrementAndGet();
        return true;
    }

    /**
     * Whether a road, a building or anything else has cut the way down since it was built (person 2026-12-19,
     * -4353 72 -1677: a road ran over the stairs). Only judged when the whole stairway's land is loaded.
     */
    static boolean broken(ServerLevel level, CaveEntrances.Entrance e) {
        BlockPos far = e.outside().relative(e.dir(), e.steps() + CaveEntrances.LANDING + 4);
        BlockPos side = far.relative(e.turn(), CaveEntrances.GAP + 2);
        if (!level.hasChunkAt(e.outside()) || !level.hasChunkAt(far) || !level.hasChunkAt(side)) return false;
        // walls standing out of a hillside (built on a slope before the slope check): closed up too
        return RavineFill.walkable(level, e) != null || CaveEntrances.exposed(level, e) != null;
    }

    /** Looks for old-style entrances in one chunk and lines them. Returns how many. */
    static int check(ServerLevel level, LevelChunk chunk) {
        mark(chunk);
        int n = 0;
        ChunkPos cp = chunk.getPos();
        LevelChunkSection[] sections = chunk.getSections();
        // An entrance may have lost its lamp posts to the roads and outskirts built later (person 2026-12-19 04:36
        // UTC, screenshots at -4262 70 -1658 and -4353 72 -1677: half-buried stairways with a road over them). It is
        // found by its stairs instead (a three-wide run of the entrance's stone brick steps going down), and closed
        // up if it is broken, crowded, by town or on kingdom land; one that is fine is left as it is.
        {
            for (int i = 0; i < sections.length; i++) {
                LevelChunkSection section = sections[i];
                if (section.hasOnlyAir() || !section.getStates().maybeHas((BlockState st) -> st.is(Blocks.STONE_BRICK_STAIRS))) continue;
                int baseY = level.getSectionYFromSectionIndex(i) << 4;
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            if (!section.getBlockState(x, y, z).is(Blocks.STONE_BRICK_STAIRS)) continue;
                            CaveEntrances.Entrance e = CaveEntrances.inferFromStair(level, new BlockPos(cp.getMinBlockX() + x, baseY + y, cp.getMinBlockZ() + z));
                            if (e == null || !DONE.add(e.outside().asLong())) continue;
                            if (closeIfUnwanted(level, e)) KingdomCore.LOGGER.info("Closed up a cave entrance at {} (found by its stairs)", e.outside().toShortString());
                        }
                    }
                }
            }
        }
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.getStates().maybeHas((BlockState st) -> st.is(Blocks.LANTERN))
                    || !section.getStates().maybeHas((BlockState st) -> st.is(Blocks.SPRUCE_FENCE))) continue;
            int baseY = level.getSectionYFromSectionIndex(i) << 4;
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        if (!section.getBlockState(x, y, z).is(Blocks.LANTERN)) continue;
                        BlockPos lamp = new BlockPos(cp.getMinBlockX() + x, baseY + y, cp.getMinBlockZ() + z);
                        if (!level.getBlockState(lamp.below()).is(Blocks.SPRUCE_FENCE) || !level.getBlockState(lamp.below(2)).is(Blocks.SPRUCE_FENCE)) continue;
                        CaveEntrances.Entrance e = CaveEntrances.infer(level, lamp);
                        if (e == null || !DONE.add(e.outside().asLong())) continue;
                        // too many entrances (person 2026-12-18 20:37 UTC): one that crowds another already kept, or
                        // that a kingdom was built around, is closed up again instead of kept
                        if (closeIfUnwanted(level, e)) continue;
                        CaveEntrances.restyle(level, e);
                        EntranceBook.remember(level.getServer(), e.outside());
                        RESTYLED.incrementAndGet();
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /**
     * Boot self test on an entrance built this run: its lamp post leads back to the same entrance (so old ones can be
     * found), and its walls under the ground are lined (no dirt). "OK ..." or "FAIL [...]"; "OK no entrance" if none.
     */
    public static String selfTest(ServerLevel level) {
        var built = CaveEntrances.placed();
        if (built.isEmpty()) return "OK no entrance built yet";
        java.util.List<String> bad = new java.util.ArrayList<>();
        int checked = 0;
        for (CaveEntrances.Entrance e : built) {
            if (checked >= 3) break;
            if (!level.hasChunkAt(e.outside())) continue;
            BlockPos lamp = null;
            for (BlockPos p : BlockPos.betweenClosed(e.outside().offset(-3, -2, -3), e.outside().offset(3, 4, 3))) {
                if (level.getBlockState(p).is(Blocks.LANTERN) && level.getBlockState(p.below()).is(Blocks.SPRUCE_FENCE)
                        && level.getBlockState(p.below(2)).is(Blocks.SPRUCE_FENCE)) {
                    lamp = p.immutable();
                    break;
                }
            }
            if (lamp == null) continue; // both posts can be left off on uneven ground
            checked++;
            CaveEntrances.Entrance found = CaveEntrances.infer(level, lamp);
            if (found == null) bad.add("lamp post at " + lamp.toShortString() + " leads to no entrance (built " + e + ")");
            else if (!found.outside().equals(e.outside()) || found.dir() != e.dir() || found.steps() != e.steps() || found.steps2() != e.steps2()
                    || (e.steps2() > 0 && found.turn() != e.turn())) bad.add("lamp post leads to " + found + ", built " + e);
            // the first flight's walls, under the ground: no dirt or bare stone left
            Direction d = e.dir(), cw = e.steps2() > 0 ? e.turn() : d.getClockWise();
            BlockPos step0 = e.outside().relative(d, 2).below();
            int raw = 0, all = 0;
            for (int i = 4; i <= e.steps(); i++) {
                for (int w : new int[] {-2, 2}) {
                    BlockPos col = step0.relative(d, i).relative(cw, w);
                    int surf = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, col.getX(), col.getZ()) - 1;
                    for (int y = step0.getY() - i; y <= Math.min(step0.getY() - i + 4, surf - 2); y++) {
                        BlockState st = level.getBlockState(col.atY(y));
                        all++;
                        if (st.is(net.minecraft.tags.BlockTags.DIRT) || st.is(Blocks.STONE) || st.is(Blocks.GRAVEL)) raw++;
                    }
                }
            }
            // a few blocks may differ (ground that changed after it was built, the edge of what could be touched)
            if (raw * 10 > all) bad.add(raw + " of " + all + " wall blocks are raw dirt/stone in " + e);
        }
        return bad.isEmpty() ? "OK " + checked + " entrances found from their lamp posts, walls lined" : "FAIL " + bad;
    }
    /**
     * Boot self test of "not so many entrances": no two known entrances are closer than the gap, and one built far out
     * and closed up again leaves no pit, lamp posts or stairs, and is forgotten. "OK ..." or "FAIL [...]".
     */
    public static String thinSelfTest(ServerLevel level, BlockPos center) {
        java.util.List<String> bad = new java.util.ArrayList<>();
        var built = CaveEntrances.placed();
        int gap = CaveEntrances.GAP_BETWEEN;
        for (int a = 0; a < built.size(); a++) {
            for (int b = a + 1; b < built.size(); b++) {
                BlockPos p = built.get(a).outside(), q = built.get(b).outside();
                double dx = p.getX() - q.getX(), dz = p.getZ() - q.getZ();
                if (dx * dx + dz * dz < (gap - 12) * (gap - 12)) bad.add("entrances " + p.toShortString() + " and " + q.toShortString() + " are closer than " + gap);
            }
        }
        RavineFill.Zones zones = new RavineFill.Zones(level.getServer());
        CaveEntrances.Entrance e = null;
        for (int t = 0; t < 24 && e == null; t++) {
            ChunkPos cp = new ChunkPos((center.getX() >> 4) + 60 + (t % 6) * 4, (center.getZ() >> 4) - 60 - (t / 6) * 4);
            for (int ax = -2; ax <= 2; ax++) for (int az = -2; az <= 2; az++) level.getChunk(cp.x + ax, cp.z + az);
            e = RavineFill.placeEntrance(level, cp, net.minecraft.util.RandomSource.create(cp.toLong()), zones);
        }
        if (e == null) return bad.isEmpty() ? "OK " + built.size() + " entrances keep their distance; no spot to close one up" : "FAIL " + bad;
        if (!CaveEntrances.crowded(e.outside().getX() + 20, e.outside().getZ(), null)) bad.add("a new entrance is not counted for the gap rule");
        // one that lost its lamp posts is still found, by any of its steps
        BlockPos step3 = e.outside().relative(e.dir(), 5).below(4);
        CaveEntrances.Entrance byStair = CaveEntrances.inferFromStair(level, step3);
        if (byStair == null || !byStair.outside().equals(e.outside()) || byStair.dir() != e.dir()) {
            bad.add("entrance " + e + " not found again from its step at " + step3.toShortString() + " (got " + byStair + ")");
        }
        // a freshly built one sits in the ground: not taken for one whose walls stand out of a hillside
        String bare = CaveEntrances.exposed(level, e);
        if (bare != null) bad.add("new entrance " + e + " counted as standing out of the land: " + bare);
        int changed = CaveEntrances.remove(level, e);
        EntranceBook.forget(level.getServer(), e.outside());
        Direction d = e.dir(), side = e.steps2() > 0 ? e.turn() : d.getClockWise();
        BlockPos step0 = e.outside().relative(d, 2).below();
        int holes = 0, left = 0;
        for (int i = -3; i <= e.steps(); i++) {
            for (int w = -2; w <= 2; w++) {
                BlockPos col = step0.relative(d, i).relative(side, w);
                int fy = step0.getY() - Math.max(0, i);
                for (int y = fy; y <= step0.getY() + 5; y++) {
                    BlockState st = level.getBlockState(col.atY(y));
                    if (st.is(Blocks.LANTERN) || st.is(Blocks.SPRUCE_FENCE) || st.is(Blocks.STONE_BRICK_STAIRS) || st.is(Blocks.MOSSY_STONE_BRICK_STAIRS)
                            || st.is(Blocks.STRIPPED_SPRUCE_LOG) || st.is(Blocks.DIRT_PATH)) left++;
                    if (i >= 6 && Math.abs(w) <= 1 && y <= fy + 1 && st.isAir()) holes++;
                }
            }
        }
        if (left > 0) bad.add(left + " entrance blocks left after closing " + e);
        if (holes > 2) bad.add(holes + " holes left in the filled stairway of " + e);
        if (changed == 0) bad.add("closing " + e + " changed nothing");
        if (CaveEntrances.crowded(e.outside().getX() + 20, e.outside().getZ(), null)) bad.add("a closed entrance still counts for the gap rule");
        for (CaveEntrances.Entrance p : CaveEntrances.placed()) if (p.outside().equals(e.outside())) bad.add("a closed entrance is still listed");
        if (EntranceBook.all(level.getServer()).contains(e.outside())) bad.add("a closed entrance is still in the entrance book");
        return bad.isEmpty() ? "OK " + built.size() + " entrances keep their distance (" + gap + " blocks); one closed up again (" + changed + " blocks), nothing left"
                : "FAIL " + bad;
    }
}
