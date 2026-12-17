package com.dominiontrademarketing.kingdomcore.mount;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Every player's mounts: which they own, which one the whistle calls, coats and the knocked-out timer. Saved with the overworld. */
public final class MountData extends SavedData {
    private static final String FILE = "kingdom_core_mounts";

    /** One player's stable. */
    public static final class Stable {
        public final Set<String> owned = new LinkedHashSet<>();
        /** The mount the whistle calls. */
        public String active = "";
        /** Chosen coat per mount id (missing = the mount's default coat). */
        public final Map<String, String> coats = new LinkedHashMap<>();
        /** Game time when a knocked-out mount can be whistled again. */
        public long readyAt = 0;
        /** Blocks ridden per mount (for mount levels). */
        public final Map<String, Long> ridden = new LinkedHashMap<>();

        public String coat(MountDefinition def) {
            String c = coats.get(def.id());
            return c != null && def.coats().containsKey(c) ? c : def.defaultCoat();
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            ListTag list = new ListTag();
            owned.forEach(id -> list.add(StringTag.valueOf(id)));
            t.put("owned", list);
            t.putString("active", active);
            CompoundTag c = new CompoundTag();
            coats.forEach(c::putString);
            t.put("coats", c);
            t.putLong("readyAt", readyAt);
            CompoundTag r = new CompoundTag();
            ridden.forEach(r::putLong);
            t.put("ridden", r);
            return t;
        }

        static Stable load(CompoundTag t) {
            Stable s = new Stable();
            ListTag list = t.getList("owned", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) s.owned.add(list.getString(i));
            s.active = t.getString("active");
            CompoundTag c = t.getCompound("coats");
            for (String k : c.getAllKeys()) s.coats.put(k, c.getString(k));
            s.readyAt = t.getLong("readyAt");
            CompoundTag r = t.getCompound("ridden");
            for (String k : r.getAllKeys()) s.ridden.put(k, r.getLong(k));
            return s;
        }
    }

    private final Map<UUID, Stable> players = new HashMap<>();

    public static MountData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(MountData::new, MountData::load, null), FILE);
    }

    public Stable of(UUID player) {
        return players.computeIfAbsent(player, k -> new Stable());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag p = new CompoundTag();
        players.forEach((id, s) -> p.put(id.toString(), s.save()));
        tag.put("players", p);
        return tag;
    }

    private static MountData load(CompoundTag tag, HolderLookup.Provider registries) {
        MountData data = new MountData();
        CompoundTag p = tag.getCompound("players");
        for (String key : p.getAllKeys()) {
            try {
                data.players.put(UUID.fromString(key), Stable.load(p.getCompound(key)));
            } catch (IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
        return data;
    }
}
