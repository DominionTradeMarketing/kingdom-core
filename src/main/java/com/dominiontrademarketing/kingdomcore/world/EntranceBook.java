package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Every marked cave entrance ever built (where to stand outside it), saved, so "where do I go mining?" has an answer
 * after a restart too: the Jeweler and /kingdom mining point at the nearest one. World generation builds entrances on
 * its own threads, so they are written down here on the main thread each tick. Saved as
 * data/kingdom_core_cave_entrances.dat.
 */
public final class EntranceBook extends SavedData {
    private static final String FILE = KingdomCore.MODID + "_cave_entrances";
    private final Set<Long> spots = new LinkedHashSet<>();

    public static EntranceBook get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(EntranceBook::new, EntranceBook::load, null), FILE);
    }

    /** Main thread, each tick: writes down entrances built since the last tick. */
    static void tick(MinecraftServer server) {
        CaveEntrances.Entrance e;
        EntranceBook book = null;
        while ((e = CaveEntrances.UNSAVED.poll()) != null) {
            if (book == null) book = get(server);
            if (book.spots.add(e.outside().asLong())) {
                book.setDirty();
                CaveLight.entranceFound(server, e.outside());
            }
        }
    }

    /** A closed-up entrance is no longer one. */
    static void forget(MinecraftServer server, BlockPos outside) {
        EntranceBook book = get(server);
        if (book.spots.remove(outside.asLong())) book.setDirty();
        CaveEntrances.forget(outside);
    }

    /** Writes down an entrance found in the world (one built before the book existed). */
    static void remember(MinecraftServer server, BlockPos outside) {
        EntranceBook book = get(server);
        CaveEntrances.KNOWN.add(outside.asLong());
        if (book.spots.add(outside.asLong())) {
            book.setDirty();
            CaveLight.entranceFound(server, outside);
        }
    }

    /** The nearest entrance to {@code pos} (where to stand outside it), or null if none is known. */
    @Nullable
    public static BlockPos nearest(MinecraftServer server, BlockPos pos) {
        tick(server);
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (long l : get(server).spots) {
            BlockPos b = BlockPos.of(l);
            double dx = b.getX() - pos.getX(), dz = b.getZ() - pos.getZ(), d = dx * dx + dz * dz;
            if (d < bd) {
                bd = d;
                best = b;
            }
        }
        return best;
    }

    public static int size(MinecraftServer server) {
        return get(server).spots.size();
    }

    public static List<BlockPos> all(MinecraftServer server) {
        List<BlockPos> out = new ArrayList<>();
        for (long l : get(server).spots) out.add(BlockPos.of(l));
        return out;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("spots", new LongArrayTag(spots.stream().mapToLong(Long::longValue).toArray()));
        return tag;
    }

    private static EntranceBook load(CompoundTag tag, HolderLookup.Provider registries) {
        EntranceBook b = new EntranceBook();
        for (long l : tag.getLongArray("spots")) {
            b.spots.add(l);
            CaveEntrances.KNOWN.add(l);
        }
        return b;
    }
}
