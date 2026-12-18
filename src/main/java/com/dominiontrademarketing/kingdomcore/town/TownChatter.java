package com.dominiontrademarketing.kingdomcore.town;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.quest.BossPath;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.ChatterSettings;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;

import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Townsfolk chatter: now and then a town villager near a player says a short line in a speech bubble over their
 * head (a text display riding the villager, gone after a few seconds) and turns to look at them. Lines come from
 * kingdom_settings/chatter.json: the time of day, rain, the villager's trade, and rumours pointing at the player's
 * next boss with a real direction and distance from where they stand. Only in town, only villagers placed by the
 * town (tagged), never NPCs or merchants mid-trade, never a sleeping villager. Bubbles are never saved: one loaded
 * from disk (server stopped mid-line) is dropped.
 */
public final class TownChatter {
    public static final String BUBBLE_TAG = "kingdom_core_chatter";
    /** A villager the self test spawns (not a town mob, so the town's clean-up leaves it alone). */
    private static final String TEST_TAG = "kingdom_core_chatter_test";
    private static final int CHECK_EVERY = 20;

    private static final Map<UUID, Long> playerNext = new HashMap<>();
    private static final Map<UUID, Long> villagerNext = new HashMap<>();
    /** Bubble entity id -> game time it goes away. */
    private static final Map<UUID, Long> bubbles = new HashMap<>();
    private static final Random RNG = new Random();

    private TownChatter() {}

    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        long now = level.getGameTime();
        if (!bubbles.isEmpty()) expire(level, now);
        if (server.getTickCount() % CHECK_EVERY != 0) return;
        KingdomData data = KingdomData.get(server);
        Area town = data.zones().get("town");
        if (town == null || data.townMobGen() == 0) return;
        ChatterSettings s = Definitions.chatter();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !town.contains(Area.OVERWORLD, p.getBlockX(), p.getBlockZ())) continue;
            if (now < playerNext.getOrDefault(p.getUUID(), 0L)) continue;
            Villager v = speaker(level, p, s.radius(), now, false);
            if (v == null) continue;
            String line = line(server, data, p, v, s);
            if (line.isEmpty()) continue;
            say(level, v, p, line, now + s.showSeconds() * 20L);
            playerNext.put(p.getUUID(), now + s.playerCooldownSeconds() * 20L);
            villagerNext.put(v.getUUID(), now + s.villagerCooldownSeconds() * 20L);
        }
        if (villagerNext.size() > 512) villagerNext.values().removeIf(t -> t < now);
    }

    /** The nearest town villager to the player that may speak now. */
    @Nullable
    private static Villager speaker(ServerLevel level, ServerPlayer p, int radius, long now, boolean anyTime) {
        Villager best = null;
        double bestD = Double.MAX_VALUE;
        for (Villager v : level.getEntitiesOfClass(Villager.class, p.getBoundingBox().inflate(radius),
                v -> v.isAlive() && (v.getTags().contains(TownMobs.TAG) || v.getTags().contains(TEST_TAG)) && !v.isSleeping() && v.getTradingPlayer() == null
                        && !v.isVehicle() && !v.isBaby())) {
            if (!anyTime && (now < villagerNext.getOrDefault(v.getUUID(), 0L) || !v.hasLineOfSight(p))) continue;
            double d = v.distanceToSqr(p);
            if (d < bestD) {
                bestD = d;
                best = v;
            }
        }
        return best;
    }

    static String line(MinecraftServer server, KingdomData data, ServerPlayer p, Villager v, ChatterSettings s) {
        PlayerRecord r = data.player(p.getUUID());
        DungeonDefinition next = BossPath.current(r);
        String boss = null, dir = null;
        int dist = 0;
        if (next != null) {
            GlobalPos gate = data.gates().get(next.id());
            if (gate != null && gate.dimension().equals(Level.OVERWORLD)) {
                boss = next.name();
                dir = ChatterSettings.compass(p.getX(), p.getZ(), gate.pos().getX(), gate.pos().getZ());
                dist = (int) Math.sqrt(p.blockPosition().distSqr(gate.pos()));
            }
        }
        String prof = BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession()).getPath();
        if ("none".equals(prof)) prof = null;
        ServerLevel level = (ServerLevel) v.level();
        return s.pick(RNG, ChatterSettings.timeOf(level.getDayTime()), level.isRainingAt(v.blockPosition()), prof,
                boss, dir, dist, p.getGameProfile().getName(), next == null && !r.bossClears.isEmpty());
    }

    private static void say(ServerLevel level, Villager v, ServerPlayer p, String line, long until) {
        Entity e = EntityType.loadEntityRecursive(bubble(level, line, v), level, x -> x);
        if (e == null) return;
        e.addTag(BUBBLE_TAG);
        if (!level.addFreshEntity(e)) return;
        e.startRiding(v, true);
        bubbles.put(e.getUUID(), until);
        v.getLookControl().setLookAt(p, 30f, 30f);
        level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.VILLAGER_AMBIENT, SoundSource.NEUTRAL, 0.6f,
                0.9f + RNG.nextFloat() * 0.2f);
    }

    /** A speech bubble: white text on a dark paper-like background, always facing the viewer, lit at night. */
    private static CompoundTag bubble(ServerLevel level, String line, Villager v) {
        CompoundTag t = new CompoundTag();
        t.putString("id", "minecraft:text_display");
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(v.getX()));
        pos.add(DoubleTag.valueOf(v.getY() + v.getBbHeight() + 0.3));
        pos.add(DoubleTag.valueOf(v.getZ()));
        t.put("Pos", pos);
        t.putString("text", Component.Serializer.toJson(Component.literal(line), level.registryAccess()));
        t.putString("billboard", "center");
        t.putString("alignment", "center");
        t.putInt("background", 0xB0201810);
        t.putInt("line_width", 160);
        t.putFloat("view_range", 0.5f);
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 15);
        t.put("brightness", light);
        CompoundTag tr = new CompoundTag();
        tr.put("left_rotation", floats(0, 0, 0, 1));
        tr.put("right_rotation", floats(0, 0, 0, 1));
        tr.put("translation", floats(0, 0.35f, 0));
        tr.put("scale", floats(0.8f, 0.8f, 0.8f));
        t.put("transformation", tr);
        return t;
    }

    private static ListTag floats(float... v) {
        ListTag l = new ListTag();
        for (float f : v) l.add(FloatTag.valueOf(f));
        return l;
    }

    private static void expire(ServerLevel level, long now) {
        Iterator<Map.Entry<UUID, Long>> it = bubbles.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> en = it.next();
            Entity e = level.getEntity(en.getKey());
            if (e == null || !e.isAlive()) {
                it.remove();
            } else if (now >= en.getValue() || e.getVehicle() == null) {
                e.discard();
                it.remove();
            }
        }
    }

    /** Bubbles are never meant to be saved: drop any that load from disk. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity().getTags().contains(BUBBLE_TAG)) event.setCanceled(true);
    }

    /** How many bubbles are up now (play test). */
    public static int activeBubbles() {
        return bubbles.size();
    }

    /** Makes the nearest town villager speak to the player now, ignoring cooldowns. For the play test. */
    @Nullable
    public static String forceSay(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Villager v = speaker(level, p, 16, level.getGameTime(), true);
        if (v == null) return null;
        String line = line(p.server, KingdomData.get(p.server), p, v, Definitions.chatter());
        say(level, v, p, line, level.getGameTime() + Definitions.chatter().showSeconds() * 20L);
        return line;
    }

    /**
     * Boot check: a villager by the hero speaks, the bubble rides it with the line as its text, the line is filled in
     * (no "{...}" left), the bubble goes away when its time is up, and every shipped line fits in two bubble lines.
     */
    public static String selfTest(ServerLevel level, ServerPlayer hero, net.minecraft.core.BlockPos center) {
        java.util.List<String> bad = new java.util.ArrayList<>();
        ChatterSettings s = Definitions.chatter();
        java.util.List<String> all = new java.util.ArrayList<>(s.general());
        s.times().values().forEach(all::addAll);
        all.addAll(s.rain());
        s.professions().values().forEach(all::addAll);
        all.addAll(s.rumors());
        all.addAll(s.done());
        if (all.size() < 40) bad.add("only " + all.size() + " lines loaded (chatter.json not read?)");
        for (String l : all) if (l.length() > 64) bad.add("line too long for the bubble: " + l);
        Villager v = EntityType.VILLAGER.create(level);
        if (v == null) return "FAIL no villager";
        v.moveTo(center.getX() + 2.5, center.getY(), center.getZ() + 0.5, 0, 0);
        v.setNoAi(true);
        v.addTag(TEST_TAG);
        level.addFreshEntity(v);
        try {
            hero.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0, 0);
            String line = forceSay(hero);
            if (line == null) return "FAIL no villager spoke";
            if (line.isEmpty() || line.contains("{") || line.contains("}")) bad.add("bad line '" + line + "'");
            Entity bubble = v.getPassengers().stream().filter(e -> e.getTags().contains(BUBBLE_TAG)).findFirst().orElse(null);
            if (bubble == null) {
                bad.add("no bubble over the villager");
            } else {
                String text = bubble.saveWithoutId(new CompoundTag()).getString("text");
                if (!text.contains(line.split(" ")[0])) bad.add("bubble text " + text + " for '" + line + "'");
                expire(level, Long.MAX_VALUE);
                if (bubble.isAlive()) bad.add("bubble still up after its time");
            }
            return (bad.isEmpty() ? "OK" : "FAIL " + bad) + " lines=" + all.size() + " said='" + line + "'";
        } finally {
            v.ejectPassengers();
            v.discard();
        }
    }
}
