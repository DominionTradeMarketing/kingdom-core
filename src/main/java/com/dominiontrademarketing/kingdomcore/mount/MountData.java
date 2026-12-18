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
import net.minecraft.core.NonNullList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** Every player's mounts: which they own, which one the whistle calls, coats, the knocked-out timer, blocks ridden, Stable upgrades and saddlebags. Saved with the overworld. */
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
        /** Player setting: the mount stays where you step off instead of going home after leave_seconds. */
        public boolean stay = false;
        /** Blocks ridden per mount (for mount levels). */
        public final Map<String, Long> ridden = new LinkedHashMap<>();
        /** Stable upgrade ranks (horseshoes, barding, saddlebags), shared by every mount the player owns. */
        public final Map<String, Integer> upgrades = new LinkedHashMap<>();
        /** What's in the saddlebags (27 slots; only rank x 9 of them can be opened). Never lost, even if the mount is knocked out. */
        public final NonNullList<ItemStack> bags = NonNullList.withSize(MountBags.MAX_SLOTS, ItemStack.EMPTY);
        /** Roost mounts an operator gave with /kingdom mount give (kept even without a clan Roost, for trying them out). */
        public final Set<String> given = new LinkedHashSet<>();

        public int upgrade(MountUpgrade u) {
            return upgrades.getOrDefault(u.id(), 0);
        }

        public long ridden(MountDefinition def) {
            return ridden.getOrDefault(def.id(), 0L);
        }

        public String coat(MountDefinition def) {
            String c = coats.get(def.id());
            return c != null && def.coats().containsKey(c) ? c : def.defaultCoat();
        }

        CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = new CompoundTag();
            ListTag list = new ListTag();
            owned.forEach(id -> list.add(StringTag.valueOf(id)));
            t.put("owned", list);
            t.putString("active", active);
            CompoundTag c = new CompoundTag();
            coats.forEach(c::putString);
            t.put("coats", c);
            t.putLong("readyAt", readyAt);
            t.putBoolean("stay", stay);
            CompoundTag r = new CompoundTag();
            ridden.forEach(r::putLong);
            t.put("ridden", r);
            CompoundTag u = new CompoundTag();
            upgrades.forEach(u::putInt);
            t.put("upgrades", u);
            CompoundTag b = new CompoundTag();
            ContainerHelper.saveAllItems(b, bags, registries);
            t.put("bags", b);
            ListTag g = new ListTag();
            given.forEach(id -> g.add(StringTag.valueOf(id)));
            t.put("given", g);
            return t;
        }

        static Stable load(CompoundTag t, HolderLookup.Provider registries) {
            Stable s = new Stable();
            ListTag list = t.getList("owned", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) s.owned.add(list.getString(i));
            s.active = t.getString("active");
            CompoundTag c = t.getCompound("coats");
            for (String k : c.getAllKeys()) s.coats.put(k, c.getString(k));
            s.readyAt = t.getLong("readyAt");
            s.stay = t.getBoolean("stay");
            CompoundTag r = t.getCompound("ridden");
            for (String k : r.getAllKeys()) s.ridden.put(k, r.getLong(k));
            CompoundTag u = t.getCompound("upgrades");
            for (String k : u.getAllKeys()) s.upgrades.put(k, u.getInt(k));
            ContainerHelper.loadAllItems(t.getCompound("bags"), s.bags, registries);
            ListTag g = t.getList("given", Tag.TAG_STRING);
            for (int i = 0; i < g.size(); i++) s.given.add(g.getString(i));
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
        players.forEach((id, s) -> p.put(id.toString(), s.save(registries)));
        tag.put("players", p);
        return tag;
    }

    private static MountData load(CompoundTag tag, HolderLookup.Provider registries) {
        MountData data = new MountData();
        CompoundTag p = tag.getCompound("players");
        for (String key : p.getAllKeys()) {
            try {
                data.players.put(UUID.fromString(key), Stable.load(p.getCompound(key), registries));
            } catch (IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
        return data;
    }
}
