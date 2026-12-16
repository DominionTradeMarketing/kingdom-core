package com.dominiontrademarketing.kingdomcore.data;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The one saved-data file for Kingdom Core: classes, companions, boss clears, quests and dungeon gates.
 * Saved as data/kingdom_core.dat in the world folder, so it is backed up with the world.
 */
public final class KingdomData extends SavedData {
    private static final String FILE = KingdomCore.MODID;

    private final Map<UUID, PlayerRecord> players = new HashMap<>();
    /** Dungeon id to the gate players walk up to. */
    private final Map<String, GlobalPos> gates = new HashMap<>();

    public static KingdomData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(KingdomData::new, KingdomData::load, null), FILE);
    }

    public PlayerRecord player(UUID id) {
        return players.computeIfAbsent(id, k -> new PlayerRecord());
    }

    public Map<String, GlobalPos> gates() {
        return gates;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag p = new CompoundTag();
        players.forEach((id, record) -> p.put(id.toString(), record.save()));
        tag.put("players", p);
        CompoundTag g = new CompoundTag();
        gates.forEach((id, pos) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dim", pos.dimension().location().toString());
            t.put("pos", NbtUtils.writeBlockPos(pos.pos()));
            g.put(id, t);
        });
        tag.put("gates", g);
        return tag;
    }

    private static KingdomData load(CompoundTag tag, HolderLookup.Provider registries) {
        KingdomData data = new KingdomData();
        CompoundTag p = tag.getCompound("players");
        for (String key : p.getAllKeys()) {
            try {
                data.players.put(UUID.fromString(key), PlayerRecord.load(p.getCompound(key)));
            } catch (IllegalArgumentException e) {
                KingdomCore.LOGGER.warn("Skipping bad player entry {} in kingdom_core.dat", key);
            }
        }
        CompoundTag g = tag.getCompound("gates");
        for (String id : g.getAllKeys()) {
            CompoundTag t = g.getCompound(id);
            ResourceKey<net.minecraft.world.level.Level> dim = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(t.getString("dim")));
            BlockPos pos = NbtUtils.readBlockPos(t, "pos").orElse(BlockPos.ZERO);
            data.gates.put(id, GlobalPos.of(dim, pos));
        }
        return data;
    }
}
