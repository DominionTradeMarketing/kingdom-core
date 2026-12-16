package com.dominiontrademarketing.kingdomcore.npc;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Saved town NPC state: which royal bounties each player has claimed. Saved as data/kingdom_core_town.dat. */
public final class TownRecords extends SavedData {
    private static final String FILE = KingdomCore.MODID + "_town";

    private final Map<UUID, Set<String>> bounties = new HashMap<>();

    public static TownRecords get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(TownRecords::new, TownRecords::load, null), FILE);
    }

    /** Bestiary ids of the bosses whose bounty this player has claimed from the King. */
    public Set<String> bounties(UUID player) {
        return bounties.computeIfAbsent(player, k -> new LinkedHashSet<>());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag b = new CompoundTag();
        bounties.forEach((id, set) -> {
            ListTag list = new ListTag();
            for (String s : set) list.add(StringTag.valueOf(s));
            b.put(id.toString(), list);
        });
        tag.put("bounties", b);
        return tag;
    }

    private static TownRecords load(CompoundTag tag, HolderLookup.Provider registries) {
        TownRecords data = new TownRecords();
        CompoundTag b = tag.getCompound("bounties");
        for (String key : b.getAllKeys()) {
            try {
                Set<String> set = data.bounties(UUID.fromString(key));
                ListTag list = b.getList(key, Tag.TAG_STRING);
                for (int i = 0; i < list.size(); i++) set.add(list.getString(i));
            } catch (IllegalArgumentException e) {
                KingdomCore.LOGGER.warn("Skipping bad player entry {} in kingdom_core_town.dat", key);
            }
        }
        return data;
    }
}
