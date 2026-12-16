package com.dominiontrademarketing.kingdomcore.data;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** One clan: its King, members and (once planted) the Kingdom Heart that sets its land. Stored in {@link KingdomData}. */
public final class Clan {
    public final String id;
    public String name;
    public UUID king;
    /** Everyone in the clan, the King included. */
    public final Set<UUID> members = new LinkedHashSet<>();
    public String heartDim = "";
    @Nullable
    public BlockPos heart;
    /** 0 = Camp ... 5 = Crown. */
    public int tier = 0;

    public Clan(String id, String name, UUID king) {
        this.id = id;
        this.name = name;
        this.king = king;
        members.add(king);
    }

    public boolean hasHeart() {
        return heart != null;
    }

    /** The clan's land right now, or null before the Heart is planted. */
    @Nullable
    public Area territory() {
        return heart == null ? null : KingdomTiers.territory(heartDim, heart.getX(), heart.getZ(), tier);
    }

    /** The land the clan will own at Crown. Used to keep kingdoms apart. */
    @Nullable
    public Area fullTerritory() {
        return heart == null ? null : KingdomTiers.territory(heartDim, heart.getX(), heart.getZ(), KingdomTiers.MAX_TIER);
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("name", name);
        t.putUUID("king", king);
        ListTag list = new ListTag();
        for (UUID m : members) list.add(StringTag.valueOf(m.toString()));
        t.put("members", list);
        t.putInt("tier", tier);
        if (heart != null) {
            t.putString("heartDim", heartDim);
            t.put("heart", NbtUtils.writeBlockPos(heart));
        }
        return t;
    }

    static Clan load(String id, CompoundTag t) {
        Clan c = new Clan(id, t.getString("name"), t.getUUID("king"));
        for (Tag m : t.getList("members", Tag.TAG_STRING)) {
            try {
                c.members.add(UUID.fromString(m.getAsString()));
            } catch (IllegalArgumentException ignored) {
                // skip a bad entry
            }
        }
        c.tier = t.getInt("tier");
        if (t.contains("heart")) {
            c.heartDim = t.getString("heartDim");
            c.heart = NbtUtils.readBlockPos(t, "heart").orElse(null);
        }
        return c;
    }
}
