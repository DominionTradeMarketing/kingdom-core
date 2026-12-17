package com.dominiontrademarketing.kingdomcore.wild;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a Wild Cache remembers: which site it belongs to, who found it, who took their share (and what they left in
 * it), and its guards. Saved with the chunk, so nothing about a site lives anywhere else.
 */
public class WildCacheBlockEntity extends BlockEntity {
    public static final int SIZE = 27;

    String site = "travelers_camp";
    final Set<UUID> found = new LinkedHashSet<>();
    final Set<UUID> looted = new LinkedHashSet<>();
    /** What each player left in their share. */
    final Map<UUID, NonNullList<ItemStack>> shares = new HashMap<>();
    final List<UUID> guards = new ArrayList<>();
    /** Game time the guards may come out again (after the last ones were beaten). */
    long guardsReadyAt = 0;

    public WildCacheBlockEntity(BlockPos pos, BlockState state) {
        super(WildBlocks.WILD_CACHE_ENTITY.get(), pos, state);
    }

    public String site() {
        return site;
    }

    public void setSite(String site) {
        this.site = site;
        setChanged();
    }

    public boolean hasLooted(UUID player) {
        return looted.contains(player);
    }

    public boolean hasFound(UUID player) {
        return found.contains(player);
    }

    /** This player's share (empty slots for a share never rolled). */
    NonNullList<ItemStack> share(UUID player) {
        return shares.computeIfAbsent(player, id -> NonNullList.withSize(SIZE, ItemStack.EMPTY));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("site", site);
        tag.put("found", uuids(found));
        tag.put("looted", uuids(looted));
        tag.put("guards", uuids(guards));
        tag.putLong("guardsReadyAt", guardsReadyAt);
        CompoundTag sh = new CompoundTag();
        shares.forEach((id, items) -> {
            if (items.stream().anyMatch(s -> !s.isEmpty())) {
                CompoundTag t = new CompoundTag();
                ContainerHelper.saveAllItems(t, items, registries);
                sh.put(id.toString(), t);
            }
        });
        tag.put("shares", sh);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("site", Tag.TAG_STRING)) site = tag.getString("site");
        readUuids(tag.getList("found", Tag.TAG_INT_ARRAY), found);
        readUuids(tag.getList("looted", Tag.TAG_INT_ARRAY), looted);
        List<UUID> g = new ArrayList<>();
        readUuids(tag.getList("guards", Tag.TAG_INT_ARRAY), g);
        guards.clear();
        guards.addAll(g);
        guardsReadyAt = tag.getLong("guardsReadyAt");
        shares.clear();
        CompoundTag sh = tag.getCompound("shares");
        for (String key : sh.getAllKeys()) {
            try {
                NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(sh.getCompound(key), items, registries);
                shares.put(UUID.fromString(key), items);
            } catch (IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
    }

    private static ListTag uuids(java.util.Collection<UUID> ids) {
        ListTag list = new ListTag();
        for (UUID id : ids) list.add(NbtUtils.createUUID(id));
        return list;
    }

    private static void readUuids(ListTag list, java.util.Collection<UUID> into) {
        into.clear();
        for (Tag t : list) {
            try {
                into.add(NbtUtils.loadUUID(t));
            } catch (IllegalArgumentException ignored) {
                // skip a broken entry
            }
        }
    }
}
