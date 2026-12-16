package com.dominiontrademarketing.kingdomcore.data;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** Everything Kingdom Core remembers about one player. Stored in {@link KingdomData}. */
public final class PlayerRecord {
    public String classId = "";
    public final Set<String> bossClears = new LinkedHashSet<>();
    public final Set<String> companions = new LinkedHashSet<>();
    public String activeCompanion = "";
    /** True while the active companion should be out with the player. */
    public boolean companionOut = false;
    /** Game time when a knocked-out companion can be called again. */
    public long companionReadyAt = 0;
    /** Active quests: quest id to per-objective counts. */
    public final Map<String, int[]> activeQuests = new LinkedHashMap<>();
    public final Set<String> completedQuests = new LinkedHashSet<>();
    /** Where to send the player back to after a dungeon. Kept until they are home, so a disconnect or restart still returns them. */
    @Nullable
    public ReturnPoint returnPoint;

    public record ReturnPoint(String dimension, double x, double y, double z, float yaw, float pitch) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("dim", dimension);
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            t.putFloat("yaw", yaw);
            t.putFloat("pitch", pitch);
            return t;
        }

        static ReturnPoint load(CompoundTag t) {
            return new ReturnPoint(t.getString("dim"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getFloat("yaw"), t.getFloat("pitch"));
        }
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("class", classId);
        t.put("clears", strings(bossClears));
        t.put("companions", strings(companions));
        t.putString("activeCompanion", activeCompanion);
        t.putBoolean("companionOut", companionOut);
        t.putLong("companionReadyAt", companionReadyAt);
        CompoundTag quests = new CompoundTag();
        activeQuests.forEach((id, counts) -> quests.putIntArray(id, counts));
        t.put("activeQuests", quests);
        t.put("completedQuests", strings(completedQuests));
        if (returnPoint != null) t.put("return", returnPoint.save());
        return t;
    }

    static PlayerRecord load(CompoundTag t) {
        PlayerRecord r = new PlayerRecord();
        r.classId = t.getString("class");
        readStrings(t.getList("clears", Tag.TAG_STRING), r.bossClears);
        readStrings(t.getList("companions", Tag.TAG_STRING), r.companions);
        r.activeCompanion = t.getString("activeCompanion");
        r.companionOut = t.getBoolean("companionOut");
        r.companionReadyAt = t.getLong("companionReadyAt");
        CompoundTag quests = t.getCompound("activeQuests");
        for (String id : quests.getAllKeys()) r.activeQuests.put(id, quests.getIntArray(id));
        readStrings(t.getList("completedQuests", Tag.TAG_STRING), r.completedQuests);
        if (t.contains("return", Tag.TAG_COMPOUND)) r.returnPoint = ReturnPoint.load(t.getCompound("return"));
        return r;
    }

    private static ListTag strings(Set<String> values) {
        ListTag list = new ListTag();
        for (String v : values) list.add(StringTag.valueOf(v));
        return list;
    }

    private static void readStrings(ListTag list, Set<String> into) {
        for (int i = 0; i < list.size(); i++) into.add(list.getString(i));
    }
}
