package com.dominiontrademarketing.kingdomcore.storage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Saved data for storage: each player's Vault (full item stacks, so rolled and named gear keeps everything) and each
 * clan's storage log (who put in or took what). Kept apart from KingdomData so other work on players and clans never
 * clashes with it. The clan storage itself is {@code Clan.stock}, which production, stations and raids already use.
 */
public final class StorageData extends SavedData {
    private static final String FILE = "kingdom_core_storage";
    /** Log lines kept per clan. */
    public static final int LOG_MAX = 40;

    /** One player's vault: the stacks (no gaps) and how many times it was expanded. */
    public static final class VaultBox {
        public final List<ItemStack> items = new ArrayList<>();
        public int expansions = 0;
    }

    /** A log line: when (ms), who, the item id and how many (+ put in, - taken out). */
    public record LogEntry(long at, String who, String item, int count) {}

    private final Map<UUID, VaultBox> vaults = new HashMap<>();
    private final Map<String, Deque<LogEntry>> logs = new HashMap<>();
    /** Per clan: how much of each item members put in by hand. The Steward never sells these (only produced goods). */
    private final Map<String, Map<String, Integer>> kept = new HashMap<>();

    public static StorageData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(StorageData::new, StorageData::load, null), FILE);
    }

    public VaultBox vault(UUID player) {
        return vaults.computeIfAbsent(player, k -> new VaultBox());
    }

    /** The clan's log, newest first. */
    public Deque<LogEntry> log(String clanId) {
        return logs.computeIfAbsent(clanId, k -> new ArrayDeque<>());
    }

    /** The clan's hand-deposited counts (item id to count). */
    public Map<String, Integer> kept(String clanId) {
        return kept.computeIfAbsent(clanId, k -> new HashMap<>());
    }

    public void addLog(String clanId, String who, String item, int count) {
        if (count == 0) return;
        Deque<LogEntry> l = log(clanId);
        LogEntry first = l.peekFirst();
        // a burst of the same thing by the same person (clicking a stack at a time) is one line
        if (first != null && first.who().equals(who) && first.item().equals(item) && Integer.signum(first.count()) == Integer.signum(count)
                && System.currentTimeMillis() - first.at() < 60_000) {
            l.pollFirst();
            l.addFirst(new LogEntry(System.currentTimeMillis(), who, item, first.count() + count));
        } else {
            l.addFirst(new LogEntry(System.currentTimeMillis(), who, item, count));
        }
        while (l.size() > LOG_MAX) l.pollLast();
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag v = new CompoundTag();
        vaults.forEach((id, box) -> {
            if (box.items.isEmpty() && box.expansions == 0) return;
            CompoundTag t = new CompoundTag();
            ListTag list = new ListTag();
            for (ItemStack s : box.items) if (!s.isEmpty()) list.add(s.save(registries));
            t.put("items", list);
            t.putInt("expansions", box.expansions);
            v.put(id.toString(), t);
        });
        tag.put("vaults", v);
        CompoundTag lg = new CompoundTag();
        logs.forEach((clan, entries) -> {
            ListTag list = new ListTag();
            for (LogEntry e : entries) {
                CompoundTag t = new CompoundTag();
                t.putLong("at", e.at());
                t.putString("who", e.who());
                t.putString("item", e.item());
                t.putInt("count", e.count());
                list.add(t);
            }
            lg.put(clan, list);
        });
        tag.put("logs", lg);
        CompoundTag kp = new CompoundTag();
        kept.forEach((clan, counts) -> {
            if (counts.isEmpty()) return;
            CompoundTag t = new CompoundTag();
            counts.forEach(t::putInt);
            kp.put(clan, t);
        });
        tag.put("kept", kp);
        return tag;
    }

    static StorageData load(CompoundTag tag, HolderLookup.Provider registries) {
        StorageData d = new StorageData();
        CompoundTag v = tag.getCompound("vaults");
        for (String key : v.getAllKeys()) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            CompoundTag t = v.getCompound(key);
            VaultBox box = d.vault(id);
            box.expansions = t.getInt("expansions");
            ListTag list = t.getList("items", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                ItemStack.parse(registries, list.getCompound(i)).filter(s -> !s.isEmpty()).ifPresent(box.items::add);
            }
        }
        CompoundTag lg = tag.getCompound("logs");
        for (String clan : lg.getAllKeys()) {
            ListTag list = lg.getList(clan, Tag.TAG_COMPOUND);
            Deque<LogEntry> l = d.log(clan);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                l.addLast(new LogEntry(t.getLong("at"), t.getString("who"), t.getString("item"), t.getInt("count")));
            }
        }
        CompoundTag kp = tag.getCompound("kept");
        for (String clan : kp.getAllKeys()) {
            CompoundTag t = kp.getCompound(clan);
            for (String item : t.getAllKeys()) if (t.getInt(item) > 0) d.kept(clan).put(item, t.getInt(item));
        }
        return d;
    }
}
