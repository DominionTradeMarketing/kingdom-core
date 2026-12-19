package com.dominiontrademarketing.kingdomcore.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
    /** Clan coins (separate from each player's own coins). */
    public long bank = 0;
    /** Coins the Steward made selling produced goods since the clan was last told (not saved). */
    public transient long producedCoins = 0;
    /** The clan's crest (art kingdoms/concept/47), one of Kingdoms.CRESTS, or "" for none yet. */
    public String crest = "";
    /** Themes the clan can build in. The first one is free. */
    public final Set<String> themes = new LinkedHashSet<>();
    /** A raid's war camp still standing: the blocks to put back (kingdom/WarCamps). */
    @Nullable
    public CompoundTag camp;
    /** The clan stock: item id to count. Production fills it; station crafting (and any item cost) takes from here first. */
    public final Map<String, Integer> stock = new LinkedHashMap<>();
    /** Every module placed in the kingdom. */
    public final List<PlacedModule> modules = new ArrayList<>();
    /**
     * The kingdom's own wall ring (walls, a gatehouse on each side, corner towers), built for free just outside the
     * land and grown with the tier (kingdom/KingdomWalls). Kept apart from {@link #modules}: not the players' buildings.
     */
    public final List<PlacedModule> walls = new ArrayList<>();
    /** The tier and theme the wall ring was last built for (-1 / "" = none yet). */
    public int wallTier = -1;
    public String wallTheme = "";
    /** Which way of building the ring it was last built with (KingdomWalls.BUILD): an older ring is rebuilt once. */
    public int wallBuild;
    /** Road and lamp blocks the builders laid (kingdom/KingdomRoads): packed position to what was laid there. */
    public final Map<Long, Byte> roads = new LinkedHashMap<>();
    public int nextModuleId = 1;
    /** Hired clan NPCs (the Steward is free and not listed). */
    public final List<Hire> hires = new ArrayList<>();
    /** Week number (Monday weeks) wages were last settled for, 0 = never. */
    public long lastWageWeek = 0;
    /** True if a clan member played since the last wage day. Wages are paused in weeks nobody played. */
    public boolean activeWeek = false;
    /** True when the last wages couldn't be paid: NPCs stop working until the bank can pay. */
    public boolean unpaid = false;
    /** Real time (ms) the next monster raid is due, 0 = not scheduled yet. */
    public long nextRaidAt = 0;
    public int raidsWon = 0;
    public int raidsLost = 0;
    /** Chronicle steps finished, per theme. */
    public final Map<String, Integer> chronicles = new LinkedHashMap<>();

    /** One hired NPC. */
    public static final class Hire {
        public final String role;
        public final long hiredAt;
        /** Real time (ms) an expedition ends, 0 = at home. */
        public long awayUntil;
        /** Boss id of the expedition, or empty. */
        public String trip = "";

        public Hire(String role, long hiredAt) {
            this.role = role;
            this.hiredAt = hiredAt;
        }

        public boolean away() {
            return !trip.isEmpty();
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("role", role);
            t.putLong("hiredAt", hiredAt);
            t.putLong("awayUntil", awayUntil);
            t.putString("trip", trip);
            return t;
        }

        static Hire load(CompoundTag t) {
            Hire h = new Hire(t.getString("role"), t.getLong("hiredAt"));
            h.awayUntil = t.getLong("awayUntil");
            h.trip = t.getString("trip");
            return h;
        }
    }

    /** How many NPCs of this role are hired. */
    public int hired(String role) {
        int n = 0;
        for (Hire h : hires) if (h.role.equals(role)) n++;
        return n;
    }

    /** One placed kingdom module: which one, its theme and level, and where it stands. */
    public static final class PlacedModule {
        public final int uid;
        public String module;
        public String theme;
        public int level;
        public BlockPos origin;
        public int rot;
        /** Game time it was placed, for demolish refunds. */
        public long placedAt;
        /** What was paid in total (coins and materials), for refunds. */
        public long paidCoins;
        public final Map<String, Integer> paidMaterials = new LinkedHashMap<>();
        /** Real time (ms) production last ran for this module, 0 = not yet. */
        public long lastProduced;
        /** Part-made items carried over between production runs. */
        public final Map<String, Double> carry = new LinkedHashMap<>();
        /** Stamp of the blueprint its blocks were last brought up to (0 = before stamps); see Kingdoms.refreshOutdated. */
        public int blueprint;
        /** True once the ground round its plot was sloped to meet it (kingdom/KingdomRoads, once per building). */
        public boolean blended;

        public PlacedModule(int uid, String module, String theme, int level, BlockPos origin, int rot, long placedAt) {
            this.uid = uid;
            this.module = module;
            this.theme = theme;
            this.level = level;
            this.origin = origin;
            this.rot = rot;
            this.placedAt = placedAt;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("uid", uid);
            t.putString("module", module);
            t.putString("theme", theme);
            t.putInt("level", level);
            t.put("origin", NbtUtils.writeBlockPos(origin));
            t.putInt("rot", rot);
            t.putLong("placedAt", placedAt);
            t.putLong("paidCoins", paidCoins);
            t.put("paidMaterials", writeCounts(paidMaterials));
            t.putLong("lastProduced", lastProduced);
            CompoundTag c = new CompoundTag();
            carry.forEach(c::putDouble);
            t.put("carry", c);
            t.putInt("blueprint", blueprint);
            t.putBoolean("blended", blended);
            return t;
        }

        static PlacedModule load(CompoundTag t) {
            PlacedModule m = new PlacedModule(t.getInt("uid"), t.getString("module"), t.getString("theme"), Math.max(1, t.getInt("level")),
                    NbtUtils.readBlockPos(t, "origin").orElse(BlockPos.ZERO), t.getInt("rot"), t.getLong("placedAt"));
            m.paidCoins = t.getLong("paidCoins");
            readCounts(t.getCompound("paidMaterials"), m.paidMaterials);
            m.lastProduced = t.getLong("lastProduced");
            CompoundTag c = t.getCompound("carry");
            for (String k : c.getAllKeys()) m.carry.put(k, c.getDouble(k));
            m.blueprint = t.getInt("blueprint");
            m.blended = t.getBoolean("blended");
            return m;
        }
    }

    @Nullable
    public PlacedModule module(int uid) {
        for (PlacedModule m : modules) if (m.uid == uid) return m;
        return null;
    }

    @Nullable
    public PlacedModule firstOf(String moduleId) {
        for (PlacedModule m : modules) if (m.module.equals(moduleId)) return m;
        return null;
    }

    public boolean has(String moduleId) {
        return firstOf(moduleId) != null;
    }

    /** Highest level of any built module of this kind, or 0 if none is built. */
    public int levelOf(String moduleId) {
        int best = 0;
        for (PlacedModule m : modules) if (m.module.equals(moduleId)) best = Math.max(best, m.level);
        return best;
    }

    static CompoundTag writeCounts(Map<String, Integer> counts) {
        CompoundTag t = new CompoundTag();
        counts.forEach(t::putInt);
        return t;
    }

    static void readCounts(CompoundTag t, Map<String, Integer> into) {
        for (String k : t.getAllKeys()) {
            int v = t.getInt(k);
            if (v > 0) into.put(k, v);
        }
    }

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

    /** The land plus the wall band around it: what the clan owns and protects (the walls stand in the band). */
    @Nullable
    public Area walledLand() {
        Area t = territory();
        return t == null ? null : t.grow(KingdomTiers.WALL_BAND);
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
        t.putLong("bank", bank);
        ListTag th = new ListTag();
        for (String id : themes) th.add(StringTag.valueOf(id));
        t.put("themes", th);
        t.put("stock", writeCounts(stock));
        ListTag mods = new ListTag();
        for (PlacedModule m : modules) mods.add(m.save());
        t.put("modules", mods);
        t.putInt("nextModuleId", nextModuleId);
        ListTag ws = new ListTag();
        for (PlacedModule m : walls) ws.add(m.save());
        t.put("walls", ws);
        t.putInt("wallTier", wallTier);
        t.putString("wallTheme", wallTheme);
        t.putInt("wallBuild", wallBuild);
        long[] rp = new long[roads.size()];
        byte[] rk = new byte[roads.size()];
        int ri = 0;
        for (Map.Entry<Long, Byte> e : roads.entrySet()) {
            rp[ri] = e.getKey();
            rk[ri++] = e.getValue();
        }
        t.putLongArray("roadPos", rp);
        t.putByteArray("roadKind", rk);
        ListTag hs = new ListTag();
        for (Hire h : hires) hs.add(h.save());
        t.put("hires", hs);
        t.putLong("lastWageWeek", lastWageWeek);
        t.putBoolean("activeWeek", activeWeek);
        t.putBoolean("unpaid", unpaid);
        t.putLong("nextRaidAt", nextRaidAt);
        t.putInt("raidsWon", raidsWon);
        t.putInt("raidsLost", raidsLost);
        t.put("chronicles", writeCounts(chronicles));
        if (camp != null) t.put("warCamp", camp);
        t.putString("crest", crest);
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
        c.bank = t.getLong("bank");
        for (Tag x : t.getList("themes", Tag.TAG_STRING)) c.themes.add(x.getAsString());
        readCounts(t.getCompound("stock"), c.stock);
        for (Tag x : t.getList("modules", Tag.TAG_COMPOUND)) c.modules.add(PlacedModule.load((CompoundTag) x));
        c.nextModuleId = Math.max(1, t.getInt("nextModuleId"));
        for (Tag x : t.getList("walls", Tag.TAG_COMPOUND)) c.walls.add(PlacedModule.load((CompoundTag) x));
        c.wallTier = t.contains("wallTier") ? t.getInt("wallTier") : -1;
        c.wallTheme = t.getString("wallTheme");
        c.wallBuild = t.getInt("wallBuild");
        long[] rp = t.getLongArray("roadPos");
        byte[] rk = t.getByteArray("roadKind");
        for (int i = 0; i < rp.length && i < rk.length; i++) c.roads.put(rp[i], rk[i]);
        for (PlacedModule m : c.modules) c.nextModuleId = Math.max(c.nextModuleId, m.uid + 1);
        for (PlacedModule m : c.walls) c.nextModuleId = Math.max(c.nextModuleId, m.uid + 1);
        for (Tag x : t.getList("hires", Tag.TAG_COMPOUND)) c.hires.add(Hire.load((CompoundTag) x));
        c.lastWageWeek = t.getLong("lastWageWeek");
        c.activeWeek = t.getBoolean("activeWeek");
        c.unpaid = t.getBoolean("unpaid");
        c.nextRaidAt = t.getLong("nextRaidAt");
        c.raidsWon = t.getInt("raidsWon");
        c.raidsLost = t.getInt("raidsLost");
        readCounts(t.getCompound("chronicles"), c.chronicles);
        if (t.contains("warCamp")) c.camp = t.getCompound("warCamp");
        c.crest = t.getString("crest");
        if (t.contains("heart")) {
            c.heartDim = t.getString("heartDim");
            c.heart = NbtUtils.readBlockPos(t, "heart").orElse(null);
        }
        return c;
    }
}
