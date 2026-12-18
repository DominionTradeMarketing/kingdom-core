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
    /** Fallen fighters waiting to rejoin: the game tick they may come back. */
    private final java.util.Map<UUID, Long> downed = new java.util.LinkedHashMap<>();
    private final java.util.Map<UUID, Integer> falls = new java.util.HashMap<>();
    /** How often each player may fall and come back in one run (Draft; Monster Hunter-style "faints"). */
    public static final int REJOINS = 3;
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

    /**
     * A fighter disconnected, left, or fell with no rejoins left. If nobody is left standing in the fight (only
     * fallen spirits, or nobody at all), the run is a wipe.
     */
    public void markOut(UUID player) {
        boolean was = inFight.remove(player) | downed.remove(player) != null;
        if (!was) return;
        if (phase == Phase.FIGHT && inFight.isEmpty()) {
            end(Result.WIPE);
        }
    }

    /**
     * A fighter fell. While someone else is still standing and they have rejoins left, they wait {@code waitTicks}
     * and may come back (the boss keeps its damage). When every fighter is down the run is over (person 2026-12-18:
     * "if all participants die in a dungeon, it ends"); everyone keeps what they picked up.
     * @return true if they can rejoin
     */
    public boolean fall(UUID player, long now, long waitTicks) {
        if (!inFight.contains(player)) return false;
        int n = falls.merge(player, 1, Integer::sum);
        if (n > REJOINS || (phase != Phase.FIGHT && phase != Phase.LOOT)) {
            markOut(player);
            return false;
        }
        inFight.remove(player);
        downed.put(player, now + waitTicks);
        if (phase == Phase.FIGHT && inFight.isEmpty()) {
            end(Result.WIPE);
            return false;
        }
        return true;
    }

    /** Back in the fight (or the loot window) once the wait is over. */
    public boolean rejoin(UUID player, long now) {
        Long at = downed.get(player);
        if (at == null || now < at || (phase != Phase.FIGHT && phase != Phase.LOOT)) return false;
        downed.remove(player);
        inFight.add(player);
        return true;
    }

    public boolean isDowned(UUID player) { return downed.containsKey(player); }

    /**
     * The boss is down: a fallen fighter stands up again for the loot window, with no wait and no rejoin used
     * (play test 2026-12-18: a friend who fell stayed "still fighting the boss" after the win).
     * @return true if they were waiting as a spirit
     */
    public boolean revive(UUID player) {
        if (phase != Phase.LOOT || downed.remove(player) == null) return false;
        inFight.add(player);
        return true;
    }

    /**
     * True while the player is really taking part: waiting in the lobby, fighting, or down and able to come back.
     * Someone who left, was sent home or ran out of rejoins stays a member (they share the win) but is free to do
     * anything else: travel, join another fight, follow their own quests.
     */
    public boolean isActive(UUID player) {
        if (phase == Phase.ENDED) return false;
        if (phase == Phase.LOBBY) return members.contains(player);
        return inFight.contains(player) || downed.containsKey(player);
    }

    /** True in the loot window once nobody is left in the dungeon to use it. */
    public boolean lootAbandoned() {
        return phase == Phase.LOOT && inFight.isEmpty() && downed.isEmpty();
    }

    /**
     * The tracker's one line for someone taking part, or null for anyone else.
     * @param bossName the boss as players know it ("Hydra")
     * @param inHalls the party is still in the rooms before the boss
     */
    public String goal(UUID player, String bossName, boolean inHalls) {
        if (!isActive(player)) return null;
        return switch (phase) {
            case LOBBY -> "The " + bossName + " fight starts soon";
            case FIGHT -> downed.containsKey(player) ? "You fell. Rejoin the fight or leave"
                    : inHalls ? "Clear the rooms to reach the " + bossName : "Defeat the " + bossName + "!";
            case LOOT -> bossName + " defeated! Heading back soon";
            case ENDED -> null;
        };
    }

    /** Ticks until a fallen player may rejoin (0 when they can now, -1 if they aren't waiting). */
    public long rejoinTicksLeft(UUID player, long now) {
        Long at = downed.get(player);
        return at == null ? -1 : Math.max(0, at - now);
    }

    /** The tick a fallen player may rejoin, or -1. */
    public long rejoinAt(UUID player) {
        Long at = downed.get(player);
        return at == null ? -1 : at;
    }

    public int rejoinsLeft(UUID player) {
        return Math.max(0, REJOINS - falls.getOrDefault(player, 0));
    }

    public Set<UUID> downed() { return Collections.unmodifiableSet(downed.keySet()); }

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
