package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The rules of one boss dungeon run: lobby, fight, loot window, end.
 * No Minecraft code. DungeonManager reads the phase and acts on it (teleports, spawning, messages).
 */
public final class DungeonRun {
    public enum Phase { LOBBY, FIGHT, LOOT, ENDED }

    public enum Result { NONE, WIN, WIPE, CANCELLED, ABORTED }

    public enum JoinResult { OK, ALREADY_IN, FULL, LOBBY_CLOSED, PRIVATE }

    private final int id;
    private final String dungeonId;
    private final boolean isPublic;
    private final int maxPlayers;
    private final Set<UUID> members = new LinkedHashSet<>();
    private final Set<UUID> inFight = new LinkedHashSet<>();
    private final Set<UUID> fought = new LinkedHashSet<>();
    private UUID leader;
    private Phase phase = Phase.LOBBY;
    private Result result = Result.NONE;
    private long lobbyEndsAt;
    private long lootEndsAt;

    public DungeonRun(int id, String dungeonId, UUID leader, boolean isPublic, int maxPlayers, long now, long lobbyTicks) {
        this.id = id;
        this.dungeonId = dungeonId;
        this.leader = leader;
        this.isPublic = isPublic;
        this.maxPlayers = maxPlayers;
        this.members.add(leader);
        this.lobbyEndsAt = now + lobbyTicks;
    }

    public JoinResult join(UUID player) {
        if (members.contains(player)) return JoinResult.ALREADY_IN;
        if (phase != Phase.LOBBY) return JoinResult.LOBBY_CLOSED;
        if (!isPublic) return JoinResult.PRIVATE;
        if (members.size() >= maxPlayers) return JoinResult.FULL;
        members.add(player);
        return JoinResult.OK;
    }

    /**
     * A player leaves (by choice or by disconnecting).
     * In the lobby they are removed; if the leader leaves, the next member leads; if nobody is left, the run is cancelled.
     * In the fight they count as out.
     * @return true if they were part of this run
     */
    public boolean leave(UUID player) {
        if (!members.contains(player)) return false;
        if (phase == Phase.LOBBY) {
            members.remove(player);
            if (members.isEmpty()) {
                end(Result.CANCELLED);
            } else if (player.equals(leader)) {
                leader = members.iterator().next();
            }
            return true;
        }
        markOut(player);
        return true;
    }

    /** True when the lobby timer has run out and the fight should begin. */
    public boolean lobbyExpired(long now) {
        return phase == Phase.LOBBY && now >= lobbyEndsAt;
    }

    public long lobbyTicksLeft(long now) {
        return phase == Phase.LOBBY ? Math.max(0, lobbyEndsAt - now) : 0;
    }

    /** Starts the fight with everyone currently in the lobby. */
    public void start() {
        if (phase != Phase.LOBBY) throw new IllegalStateException("Run " + id + " is not in the lobby");
        phase = Phase.FIGHT;
        inFight.addAll(members);
        fought.addAll(members);
    }

    /** A fighter died, disconnected or left. If nobody is left fighting, the run is a wipe. */
    public void markOut(UUID player) {
        if (!inFight.remove(player)) return;
        if (phase == Phase.FIGHT && inFight.isEmpty()) {
            end(Result.WIPE);
        }
    }

    public void bossKilled(long now, long lootTicks) {
        if (phase != Phase.FIGHT) return;
        phase = Phase.LOOT;
        result = Result.WIN;
        lootEndsAt = now + lootTicks;
    }

    public boolean lootExpired(long now) {
        return phase == Phase.LOOT && now >= lootEndsAt;
    }

    public long lootTicksLeft(long now) {
        return phase == Phase.LOOT ? Math.max(0, lootEndsAt - now) : 0;
    }

    /** Ends the run. A win keeps its WIN result. */
    public void end(Result why) {
        if (phase == Phase.ENDED) return;
        if (result != Result.WIN) result = why;
        phase = Phase.ENDED;
    }

    public int id() { return id; }
    public String dungeonId() { return dungeonId; }
    public boolean isPublic() { return isPublic; }
    public int maxPlayers() { return maxPlayers; }
    public UUID leader() { return leader; }
    public Phase phase() { return phase; }
    public Result result() { return result; }
    public Set<UUID> members() { return Collections.unmodifiableSet(members); }
    /** Players still alive and inside the arena. */
    public Set<UUID> inFight() { return Collections.unmodifiableSet(inFight); }
    /** Everyone who started the fight. They all get credit for a win. */
    public Set<UUID> fought() { return Collections.unmodifiableSet(fought); }
    public boolean isMember(UUID player) { return members.contains(player); }
    public boolean isFighting(UUID player) { return inFight.contains(player); }
}
