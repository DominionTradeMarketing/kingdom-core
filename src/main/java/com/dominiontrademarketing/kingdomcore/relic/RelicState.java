package com.dominiontrademarketing.kingdomcore.relic;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Where every relic is, saved with the world: who holds it (nobody = it rests at its site), where its site is, and
 * each player's clue pages. This is the one source of truth; a relic item is only real while its serial matches.
 */
public final class RelicState extends SavedData {
    static final String FILE = "kingdom_core_relics";

    /** One relic's whereabouts. */
    public static final class Entry {
        @Nullable public UUID holder;
        public String holderName = "";
        /** Goes up every time the item is handed out again, so a copy left in a chest stops being the relic. */
        public int serial = 0;
        /** Real time (ms) the holder was last seen playing, and when they took it. */
        public long lastSeen = 0;
        public long heldSince = 0;
        /** Real time (ms) the relic's power may be used again. */
        public long readyAt = 0;
        /** The site: chosen once per world, then built when a player first comes near. */
        public boolean placed = false;
        public boolean built = false;
        public int x, y, z;
        /** How many times it has been claimed. */
        public int claims = 0;

        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }

        public boolean home() {
            return holder == null;
        }
    }

    final Map<String, Entry> relics = new LinkedHashMap<>();
    /** Clue pages by player, then relic id (0..3). */
    final Map<UUID, Map<String, Integer>> clues = new HashMap<>();
    /** Wild Caches a player opened since their last clue. */
    final Map<UUID, Integer> misses = new HashMap<>();

    public static RelicState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(RelicState::new, RelicState::load, null), FILE);
    }

    public Entry entry(String relic) {
        return relics.computeIfAbsent(relic, id -> new Entry());
    }

    public Map<String, Integer> cluesOf(UUID player) {
        return clues.computeIfAbsent(player, id -> new LinkedHashMap<>());
    }

    public int clues(UUID player, String relic) {
        Map<String, Integer> m = clues.get(player);
        return m == null ? 0 : m.getOrDefault(relic, 0);
    }

    /** The relic this player holds, or null. */
    @Nullable
    public String heldBy(UUID player) {
        for (Map.Entry<String, Entry> e : relics.entrySet()) if (player.equals(e.getValue().holder)) return e.getKey();
        return null;
    }

    static RelicState load(CompoundTag tag, HolderLookup.Provider registries) {
        RelicState s = new RelicState();
        CompoundTag rel = tag.getCompound("relics");
        for (String id : rel.getAllKeys()) {
            CompoundTag t = rel.getCompound(id);
            Entry e = new Entry();
            if (t.hasUUID("holder")) e.holder = t.getUUID("holder");
            e.holderName = t.getString("holderName");
            e.serial = t.getInt("serial");
            e.lastSeen = t.getLong("lastSeen");
            e.heldSince = t.getLong("heldSince");
            e.readyAt = t.getLong("readyAt");
            e.placed = t.getBoolean("placed");
            e.built = t.getBoolean("built");
            e.x = t.getInt("x");
            e.y = t.getInt("y");
            e.z = t.getInt("z");
            e.claims = t.getInt("claims");
            s.relics.put(id, e);
        }
        CompoundTag cl = tag.getCompound("clues");
        for (String key : cl.getAllKeys()) {
            try {
                UUID id = UUID.fromString(key);
                CompoundTag t = cl.getCompound(key);
                Map<String, Integer> m = new LinkedHashMap<>();
                for (String r : t.getAllKeys()) m.put(r, t.getInt(r));
                s.clues.put(id, m);
            } catch (IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
        CompoundTag ms = tag.getCompound("misses");
        for (String key : ms.getAllKeys()) {
            try {
                s.misses.put(UUID.fromString(key), ms.getInt(key));
            } catch (IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag rel = new CompoundTag();
        relics.forEach((id, e) -> {
            CompoundTag t = new CompoundTag();
            if (e.holder != null) t.putUUID("holder", e.holder);
            t.putString("holderName", e.holderName);
            t.putInt("serial", e.serial);
            t.putLong("lastSeen", e.lastSeen);
            t.putLong("heldSince", e.heldSince);
            t.putLong("readyAt", e.readyAt);
            t.putBoolean("placed", e.placed);
            t.putBoolean("built", e.built);
            t.putInt("x", e.x);
            t.putInt("y", e.y);
            t.putInt("z", e.z);
            t.putInt("claims", e.claims);
            rel.put(id, t);
        });
        tag.put("relics", rel);
        CompoundTag cl = new CompoundTag();
        clues.forEach((id, m) -> {
            CompoundTag t = new CompoundTag();
            m.forEach(t::putInt);
            cl.put(id.toString(), t);
        });
        tag.put("clues", cl);
        CompoundTag ms = new CompoundTag();
        misses.forEach((id, n) -> ms.putInt(id.toString(), n));
        tag.put("misses", ms);
        return tag;
    }
}
