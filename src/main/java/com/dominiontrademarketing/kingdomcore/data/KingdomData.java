package com.dominiontrademarketing.kingdomcore.data;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.Area;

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
    /** NPC role id to where that NPC stands, for the HUD's "go here" arrow. */
    private final Map<String, GlobalPos> npcs = new HashMap<>();
    /** NPC role id to the one NPC that plays it. Any other NPC with that role is a leftover copy and is removed. */
    private final Map<String, UUID> npcIds = new HashMap<>();
    /** Corner of the main town in the overworld (template y 0), or null before it's placed. */
    @Nullable
    private BlockPos townOrigin;
    /** Clan id (lower case name) to clan. */
    private final Map<String, Clan> clans = new LinkedHashMap<>();
    /** Protected zones nobody can build in or claim: "town" plus any an admin adds. */
    private final Map<String, Area> zones = new LinkedHashMap<>();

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

    public Map<String, GlobalPos> npcs() {
        return npcs;
    }

    @Nullable
    public BlockPos townOrigin() {
        return townOrigin;
    }

    public void setTownOrigin(BlockPos origin) {
        townOrigin = origin;
        setDirty();
    }

    /** Goes up each time the town's floating names are put up; older names are removed when their chunk loads. */
    private int labelGen;

    public int nextLabelGen() {
        labelGen++;
        setDirty();
        return labelGen;
    }

    public int labelGen() {
        return labelGen;
    }

    /** Goes up each time the town's townsfolk and animals are spawned; older copies are removed when they load. */
    private int townMobGen;
    /** Town mob spot index (town.json "mobs") to the mob standing there now. Dropped when it dies. */
    private final Map<Integer, UUID> townMobIds = new HashMap<>();
    /** Chunk (packed) to the game tick its untagged old town mobs were cleared; see TownMobs. */
    private final Map<Long, Long> townMobPurged = new HashMap<>();

    public int nextTownMobGen() {
        townMobGen++;
        townMobIds.clear();
        townMobPurged.clear();
        setDirty();
        return townMobGen;
    }

    public int townMobGen() {
        return townMobGen;
    }

    public Map<Integer, UUID> townMobIds() {
        return townMobIds;
    }

    public Map<Long, Long> townMobPurged() {
        return townMobPurged;
    }

    public Map<String, UUID> npcIds() {
        return npcIds;
    }

    public Map<String, Clan> clans() {
        return clans;
    }

    /** Rare roaming boss: the one out in the world now ("" if none) and when the next one may appear (game time). */
    public String rareBoss = "";
    public long rareBossNextAt;

    public Map<String, Area> zones() {
        return zones;
    }

    /** The clan this player belongs to, or null. */
    @Nullable
    public Clan clanOf(UUID player) {
        for (Clan c : clans.values()) {
            if (c.members.contains(player)) return c;
        }
        return null;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag p = new CompoundTag();
        players.forEach((id, record) -> p.put(id.toString(), record.save()));
        tag.put("players", p);
        tag.put("gates", writePlaces(gates));
        tag.put("npcs", writePlaces(npcs));
        CompoundTag ids = new CompoundTag();
        npcIds.forEach((role, id) -> ids.putUUID(role, id));
        tag.put("npc_ids", ids);
        tag.putInt("label_gen", labelGen);
        tag.putInt("town_mob_gen", townMobGen);
        CompoundTag tm = new CompoundTag();
        townMobIds.forEach((i, id) -> tm.putUUID(Integer.toString(i), id));
        tag.put("town_mob_ids", tm);
        long[] purged = new long[townMobPurged.size() * 2];
        int k = 0;
        for (Map.Entry<Long, Long> e : townMobPurged.entrySet()) {
            purged[k++] = e.getKey();
            purged[k++] = e.getValue();
        }
        tag.putLongArray("town_mob_purged", purged);
        if (townOrigin != null) tag.putIntArray("town_origin", new int[] {townOrigin.getX(), townOrigin.getY(), townOrigin.getZ()});
        CompoundTag c = new CompoundTag();
        clans.forEach((id, clan) -> c.put(id, clan.save()));
        tag.put("clans", c);
        CompoundTag z = new CompoundTag();
        zones.forEach((id, area) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dim", area.dim());
            t.putIntArray("box", new int[] {area.minX(), area.minZ(), area.maxX(), area.maxZ()});
            z.put(id, t);
        });
        tag.put("zones", z);
        tag.putString("rareBoss", rareBoss);
        tag.putLong("rareBossNextAt", rareBossNextAt);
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
        readPlaces(tag.getCompound("gates"), data.gates);
        readPlaces(tag.getCompound("npcs"), data.npcs);
        CompoundTag ids = tag.getCompound("npc_ids");
        for (String role : ids.getAllKeys()) {
            if (ids.hasUUID(role)) data.npcIds.put(role, ids.getUUID(role));
        }
        data.labelGen = tag.getInt("label_gen");
        data.townMobGen = tag.getInt("town_mob_gen");
        CompoundTag tm = tag.getCompound("town_mob_ids");
        for (String key : tm.getAllKeys()) {
            try {
                if (tm.hasUUID(key)) data.townMobIds.put(Integer.parseInt(key), tm.getUUID(key));
            } catch (NumberFormatException e) {
                KingdomCore.LOGGER.warn("Skipping bad town mob entry {}", key);
            }
        }
        long[] purged = tag.getLongArray("town_mob_purged");
        for (int k = 0; k + 1 < purged.length; k += 2) data.townMobPurged.put(purged[k], purged[k + 1]);
        int[] to = tag.getIntArray("town_origin");
        if (to.length == 3) data.townOrigin = new BlockPos(to[0], to[1], to[2]);
        CompoundTag c = tag.getCompound("clans");
        for (String id : c.getAllKeys()) {
            try {
                data.clans.put(id, Clan.load(id, c.getCompound(id)));
            } catch (RuntimeException e) {
                KingdomCore.LOGGER.warn("Skipping bad clan entry {} in kingdom_core.dat", id);
            }
        }
        CompoundTag z = tag.getCompound("zones");
        for (String id : z.getAllKeys()) {
            CompoundTag t = z.getCompound(id);
            int[] b = t.getIntArray("box");
            if (b.length == 4) data.zones.put(id, new Area(t.getString("dim"), b[0], b[1], b[2], b[3]));
        }
        data.rareBoss = tag.getString("rareBoss");
        data.rareBossNextAt = tag.getLong("rareBossNextAt");
        return data;
    }

    private static CompoundTag writePlaces(Map<String, GlobalPos> places) {
        CompoundTag g = new CompoundTag();
        places.forEach((id, pos) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dim", pos.dimension().location().toString());
            t.put("pos", NbtUtils.writeBlockPos(pos.pos()));
            g.put(id, t);
        });
        return g;
    }

    private static void readPlaces(CompoundTag g, Map<String, GlobalPos> into) {
        for (String id : g.getAllKeys()) {
            CompoundTag t = g.getCompound(id);
            ResourceLocation dimId = ResourceLocation.tryParse(t.getString("dim"));
            if (dimId == null) continue;
            ResourceKey<net.minecraft.world.level.Level> dim = ResourceKey.create(Registries.DIMENSION, dimId);
            BlockPos pos = NbtUtils.readBlockPos(t, "pos").orElse(BlockPos.ZERO);
            into.put(id, GlobalPos.of(dim, pos));
        }
    }
}
