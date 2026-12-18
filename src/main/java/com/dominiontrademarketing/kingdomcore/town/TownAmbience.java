package com.dominiontrademarketing.kingdomcore.town;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.TownClock;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;

/**
 * Town sounds and its evening (town life plan item 6). Everything is heard only near its source, at a low volume,
 * on the sound sliders players expect (bell and forge on Blocks, the bard on Jukebox/Note Blocks):
 * <ul>
 *   <li>the market bell tolls at dawn, dusk (3 strokes) and midnight (1);</li>
 *   <li>the smith's hammer rings on the anvil by day while someone is near the forge;</li>
 *   <li>the bard plays folk tunes on the tavern garden stage in the evening while someone is near;</li>
 *   <li>the night watch (the Gate Guard) calls the hour at night in a speech bubble.</li>
 * </ul>
 * Spots come from town.json "life" (bell, forge, bard) and "npcs" (gate_guard). Nothing is saved: after a restart
 * it just carries on with the clock. A watch bubble left over from a restart is removed when its chunk loads.
 */
public final class TownAmbience {
    public static final String BUBBLE_TAG = "kingdom_core_watch_call";
    private static final ResourceLocation META = ResourceLocation.fromNamespaceAndPath(TownBuilder.NAMESPACE, "structure/town/town.json");
    private static final double BARD_RANGE = 40, FORGE_RANGE = 24, WATCH_RANGE = 48;
    private static final int BUBBLE_TICKS = 100;

    /** Town spots (relative to the town corner) by name: bell, forge, bard, gate_guard. */
    private static Map<String, BlockPos> spots;
    private static MinecraftServer loadedFor;
    private static long lastDayTime = Long.MIN_VALUE;
    /** Sounds waiting to play, by game time. */
    private static final List<Object[]> QUEUE = new ArrayList<>();   // {Long at, Runnable}
    private static long bardFreeAt, forgeNextAt;
    private static final Map<UUID, Long> BUBBLES = new HashMap<>();
    private static final RandomSource RNG = RandomSource.create();

    private TownAmbience() {}

    public static void reset() {
        spots = null;
        loadedFor = null;
        lastDayTime = Long.MIN_VALUE;
        QUEUE.clear();
        BUBBLES.clear();
        bardFreeAt = 0;
        forgeNextAt = 0;
    }

    static Map<String, BlockPos> spots(MinecraftServer server) {
        if (spots != null && loadedFor == server) return spots;
        Map<String, BlockPos> out = new HashMap<>();
        Optional<Resource> res = server.getResourceManager().getResource(META);
        if (res.isPresent()) {
            try (Reader reader = res.get().openAsReader()) {
                JsonObject o = JsonParser.parseReader(reader).getAsJsonObject();
                if (o.has("life")) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("life").entrySet()) out.put(e.getKey(), pos(e.getValue()));
                }
                if (o.has("npcs") && o.getAsJsonObject("npcs").has("gate_guard")) {
                    out.put("gate_guard", pos(o.getAsJsonObject("npcs").get("gate_guard")));
                }
            } catch (Exception e) {
                KingdomCore.LOGGER.error("Could not read town.json life spots", e);
            }
        }
        spots = out;
        loadedFor = server;
        return out;
    }

    private static BlockPos pos(JsonElement e) {
        var a = e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        long now = level.getGameTime();
        // queued notes and hammer strokes
        if (!QUEUE.isEmpty()) {
            Iterator<Object[]> it = QUEUE.iterator();
            List<Runnable> due = new ArrayList<>();
            while (it.hasNext()) {
                Object[] q = it.next();
                if ((long) q[0] <= now) {
                    due.add((Runnable) q[1]);
                    it.remove();
                }
            }
            due.forEach(Runnable::run);
        }
        if (!BUBBLES.isEmpty()) {
            BUBBLES.entrySet().removeIf(b -> {
                if (b.getValue() > now) return false;
                Entity e = level.getEntity(b.getKey());
                if (e != null) e.discard();
                return true;
            });
        }
        if (now % 10 != 0) return;
        BlockPos origin = KingdomData.get(server).townOrigin();
        if (origin == null || TownBuilder.building()) return;
        Map<String, BlockPos> s = spots(server);
        long day = level.getDayTime();
        long prev = lastDayTime;
        lastDayTime = day;
        if (prev != Long.MIN_VALUE) {
            for (int[] bell : TownClock.BELL) {
                if (TownClock.crossed(prev, day, bell[0]) && s.containsKey("bell")) toll(level, origin.offset(s.get("bell")), bell[1], now);
            }
            for (int w : TownClock.WATCH) {
                if (TownClock.crossed(prev, day, w)) watchCall(level, origin, s, TownClock.watchCall(TownClock.hour(w)));
            }
        }
        if (s.containsKey("forge") && TownClock.forgeHours(day) && now >= forgeNextAt) {
            BlockPos f = origin.offset(s.get("forge"));
            forgeNextAt = now + 60 + RNG.nextInt(100);
            if (anyoneNear(level, f, FORGE_RANGE)) {
                int strokes = 1 + RNG.nextInt(3);
                for (int i = 0; i < strokes; i++) {
                    float pitch = 0.9f + RNG.nextFloat() * 0.2f;
                    later(now + i * 9L, () -> play(level, f, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.3f, pitch));
                }
            }
        }
        if (s.containsKey("bard") && TownClock.bardHours(day) && now >= bardFreeAt) {
            BlockPos b = origin.offset(s.get("bard"));
            if (anyoneNear(level, b, BARD_RANGE)) {
                List<TownClock.Note> tune = TownClock.TUNES.get(RNG.nextInt(TownClock.TUNES.size()));
                for (TownClock.Note n : tune) {
                    SoundEvent sound = n.bass() ? SoundEvents.NOTE_BLOCK_BASS.value() : SoundEvents.NOTE_BLOCK_HARP.value();
                    float vol = n.bass() ? 0.6f : 0.9f;
                    later(now + n.at(), () -> play(level, b, sound, SoundSource.RECORDS, vol, n.pitch()));
                }
                // a pause between tunes, like a real player taking a sip
                bardFreeAt = now + TownClock.length(tune) + 200 + RNG.nextInt(400);
            } else {
                bardFreeAt = now + 100;
            }
        }
    }

    private static void later(long at, Runnable r) {
        QUEUE.add(new Object[] {at, r});
    }

    private static void play(ServerLevel level, BlockPos at, SoundEvent sound, SoundSource source, float volume, float pitch) {
        level.playSound(null, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, sound, source, volume, pitch);
    }

    private static boolean anyoneNear(ServerLevel level, BlockPos at, double range) {
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && p.distanceToSqr(at.getX() + 0.5, at.getY(), at.getZ() + 0.5) <= range * range) return true;
        }
        return false;
    }

    /** The market bell: {@code strokes} tolls a second and a half apart, heard across the town. */
    static void toll(ServerLevel level, BlockPos bell, int strokes, long now) {
        for (int i = 0; i < strokes; i++) later(now + i * 30L, () -> play(level, bell, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 4.0f, 1.0f));
    }

    /** The Gate Guard calls the hour in a speech bubble (and a short horn of breath), heard by those near. */
    static boolean watchCall(ServerLevel level, BlockPos origin, Map<String, BlockPos> s, String text) {
        BlockPos spot = s.containsKey("gate_guard") ? origin.offset(s.get("gate_guard")) : null;
        if (spot == null || !anyoneNear(level, spot, WATCH_RANGE)) return false;
        Entity guard = null;
        for (Entity e : level.getEntities((Entity) null, new AABB(spot).inflate(32), NpcManager::isNpc)) {
            if (NpcManager.roleOf(e) == NpcManager.Role.GATE_GUARD) {
                guard = e;
                break;
            }
        }
        if (guard == null) return false;
        CompoundTag t = new CompoundTag();
        t.putString("id", "minecraft:text_display");
        t.putString("text", Component.Serializer.toJson(Component.literal(text).withStyle(ChatFormatting.WHITE), level.registryAccess()));
        t.putString("billboard", "center");
        t.putString("alignment", "center");
        t.putInt("background", 0xA0000000);
        t.putInt("line_width", 160);
        Entity bubble = EntityType.loadEntityRecursive(t, level, v -> v);
        if (bubble == null) return false;
        bubble.moveTo(guard.getX(), guard.getY() + guard.getBbHeight() + 0.6, guard.getZ());
        bubble.addTag(BUBBLE_TAG);
        level.addFreshEntity(bubble);
        BUBBLES.put(bubble.getUUID(), level.getGameTime() + BUBBLE_TICKS);
        play(level, guard.blockPosition(), SoundEvents.VILLAGER_AMBIENT, SoundSource.NEUTRAL, 0.8f, 0.8f);
        return true;
    }

    /** Bubbles saved with their chunk before a restart are dropped when they load. */
    public static void onEntityJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!event.getLevel().isClientSide() && e.getTags().contains(BUBBLE_TAG) && !BUBBLES.containsKey(e.getUUID())) {
            event.setCanceled(true);
        }
    }

    /** Boot check: the spots exist in town.json, the bell and the anvil stand where they should, the watch calls. */
    public static String selfTest(ServerLevel level, BlockPos origin) {
        Map<String, BlockPos> s = spots(level.getServer());
        List<String> problems = new ArrayList<>();
        for (String k : List.of("bell", "forge", "bard", "gate_guard")) if (!s.containsKey(k)) problems.add("no " + k + " spot");
        if (s.containsKey("bell") && !level.getBlockState(origin.offset(s.get("bell"))).is(net.minecraft.world.level.block.Blocks.BELL)) {
            problems.add("no bell at the bell spot");
        }
        if (s.containsKey("forge") && !level.getBlockState(origin.offset(s.get("forge"))).is(net.minecraft.tags.BlockTags.ANVIL)) {
            problems.add("no anvil at the forge spot");
        }
        // the watch call needs the Gate Guard and a player near; the boot check has neither, so only the text is checked
        String call = TownClock.watchCall(TownClock.hour(TownClock.WATCH[0]));
        if (call.isBlank()) problems.add("empty watch call");
        return (problems.isEmpty() ? "OK" : "FAIL " + problems) + " spots=" + s.keySet();
    }
}
