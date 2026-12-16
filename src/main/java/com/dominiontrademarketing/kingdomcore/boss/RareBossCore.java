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
        RareBosses.onLeft(level.getServer(), id, bornAt());
        bar.removeAllPlayers();
        boss.discard();
    }

    /** Remembers who hurt it: players, their arrows and their companions all count. */
    public void onHurt(DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) helpers.add(p.getUUID());
        else if (source.getEntity() instanceof CompanionEntity c && c.owner() != null) helpers.add(c.owner().getUUID());
    }

    public void onDeath() {
        if (done || !(boss.level() instanceof ServerLevel level)) return;
        done = true;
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
