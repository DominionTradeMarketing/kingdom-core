package com.dominiontrademarketing.kingdomcore.boss;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Mob;

/**
 * What every rare roaming boss shares: a boss bar, the list of players who helped (anyone who hurt it),
 * and how long it stays in the world before it wanders off. Each boss entity owns one of these.
 */
public final class RareBossCore {
    /** One Minecraft day and night. */
    public static final long LIFETIME_TICKS = 24_000;

    private final Mob boss;
    private final String id;
    private final ServerBossEvent bar;
    private final Set<UUID> helpers = new LinkedHashSet<>();
    /** Rare bosses alive and ticking on the server, so the admin clear command can send them all away. */
    private static final Set<RareBossCore> LIVE = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private long leaveAt;
    private boolean done;

    public RareBossCore(Mob boss, String id, BossEvent.BossBarColor color) {
        this.boss = boss;
        this.id = id;
        this.bar = new ServerBossEvent(boss.getType().getDescription(), color, BossEvent.BossBarOverlay.NOTCHED_10);
        boss.setPersistenceRequired();
    }

    public String id() {
        return id;
    }

    public Set<UUID> helpers() {
        return helpers;
    }

    /** Call every server tick. */
    public void tick() {
        if (!(boss.level() instanceof ServerLevel level)) return;
        if (!done) LIVE.add(this);
        bar.setProgress(boss.getHealth() / boss.getMaxHealth());
        if (leaveAt == 0) leaveAt = level.getGameTime() + LIFETIME_TICKS;
        if (level.getGameTime() > leaveAt && boss.getTarget() == null) leave();
    }

    /** Game time this boss first ticked (about when it appeared), or -1 if it never ticked. */
    private long bornAt() {
        return leaveAt == 0 ? -1 : leaveAt - LIFETIME_TICKS;
    }

    /** The boss wanders off (time's up, or daylight for the night bosses). */
    public void leave() {
        if (done || !(boss.level() instanceof ServerLevel level)) return;
        done = true;
        LIVE.remove(this);
        RareBosses.onLeft(level.getServer(), id, bornAt());
        bar.removeAllPlayers();
        boss.discard();
    }

    /** Admin clear: every rare boss still out vanishes quietly (no "moved on" message, no rewards). Returns how many. */
    public static int sendAllAway() {
        int n = 0;
        for (RareBossCore c : new java.util.ArrayList<>(LIVE)) {
            LIVE.remove(c);
            if (c.done || c.boss.isRemoved()) continue;
            c.done = true;
            c.bar.removeAllPlayers();
            c.boss.discard();
            n++;
        }
        return n;
    }

    /** Remembers who hurt it: players, their arrows and their companions all count. */
    public void onHurt(DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) helpers.add(p.getUUID());
        else if (source.getEntity() instanceof CompanionEntity c && c.owner() != null) helpers.add(c.owner().getUUID());
    }

    public void onDeath() {
        if (done || !(boss.level() instanceof ServerLevel level)) return;
        done = true;
        LIVE.remove(this);
        bar.removeAllPlayers();
        RareBosses.onKilled(level.getServer(), id, helpers, boss, bornAt());
    }

    public void startSeenBy(ServerPlayer player) {
        bar.addPlayer(player);
    }

    public void stopSeenBy(ServerPlayer player) {
        bar.removePlayer(player);
    }

    public void save(CompoundTag tag) {
        tag.putLong("RareBossLeaveAt", leaveAt);
        ListTag list = new ListTag();
        for (UUID u : helpers) list.add(NbtUtils.createUUID(u));
        tag.put("RareBossHelpers", list);
    }

    public void load(CompoundTag tag) {
        leaveAt = tag.getLong("RareBossLeaveAt");
        helpers.clear();
        for (Tag t : tag.getList("RareBossHelpers", Tag.TAG_INT_ARRAY)) helpers.add(NbtUtils.loadUUID(t));
        bar.setName(boss.getDisplayName());
    }
}
