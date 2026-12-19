package com.dominiontrademarketing.kingdomcore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.dungeon.BossGates;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.town.TownBuilder;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * CI agent play test, server half (real NeoForge server started with -Dkingdom_core.playtest=&lt;file&gt;). Does what an
 * admin does on a fresh world: places the town on land with the real build job, builds every boss gate, then writes
 * where everything is (town, NPCs, gates, a wild spot for a clan) to the file so the play test client can walk it.
 * Players who join are made operators so the client can use admin commands. Does nothing without the property.
 */
public final class PlaytestServer {
    private static final String PREFIX = "KINGDOM_CORE_PLAYTEST_SERVER: ";
    /** Give up on gates that can't find a site after this long and report what was built. */
    private static final int GATE_TIMEOUT_TICKS = 20 * 60 * 6;

    private static Path out;
    private static int phase; // 0 town building, 1 gates building, 2 ready
    private static int gatesStarted;

    private PlaytestServer() {}

    /** True on the CI play test server: lets fights report why a test hit did nothing. */
    public static boolean active() {
        return out != null;
    }

    public static void register(IEventBus bus) {
        String file = System.getProperty("kingdom_core.playtest");
        if (file == null || file.isBlank()) return;
        out = Path.of(file);
        bus.addListener(PlaytestServer::onStarted);
        bus.addListener(PlaytestServer::onTick);
        bus.addListener(PlaytestServer::onLogin);
        bus.addListener(PlaytestServer::onDeath);
        bus.addListener(PlaytestServer::onLeave);
    }

    private static void onStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        try {
            Files.deleteIfExists(out);
        } catch (Exception ignored) {
            // written again when ready
        }
        if (KingdomData.get(server).townOrigin() != null) {
            // CI's saved test world: the town and gates are already built, so it's ready as soon as the gates check out
            KingdomCore.LOGGER.info("{}saved world: the town is already built", PREFIX);
            return;
        }
        int[] spot = landNear(server.overworld(), server.overworld().getSharedSpawnPos(), 0);
        KingdomCore.LOGGER.info("{}placing the town at {} {}", PREFIX, spot[0], spot[1]);
        var msg = TownBuilder.startAt(server.createCommandSourceStack(), spot[0], spot[1]);
        KingdomCore.LOGGER.info("{}{}", PREFIX, msg.getString());
    }

    private static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (phase == 0 && !TownBuilder.building()) {
            phase = 1;
            gatesStarted = server.getTickCount();
            KingdomCore.LOGGER.info("{}town built; {}", PREFIX, BossGates.buildMissing(server, null).getString());
        } else if (phase == 1) {
            Map<String, GlobalPos> gates = KingdomData.get(server).gates();
            boolean all = com.dominiontrademarketing.kingdomcore.data.Definitions.dungeons().values().stream()
                    .filter(d -> d.gateDistance() > 0).allMatch(d -> gates.containsKey(d.id()));
            if (all || server.getTickCount() - gatesStarted > GATE_TIMEOUT_TICKS) {
                phase = 2;
                write(server, all);
            }
        }
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !p.server.getPlayerList().isOp(p.getGameProfile())) {
            p.server.getPlayerList().op(p.getGameProfile());
        }
    }

    /** Says how the play test's summoned enemies die or vanish, so a missing one can be traced. */
    private static void onDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity().getTags().contains("pt_enemy")) {
            KingdomCore.LOGGER.info("{}{} died: {} at {}", PREFIX, event.getEntity().getType().getDescriptionId(),
                    event.getSource().getMsgId(), event.getEntity().blockPosition().toShortString());
        }
    }

    private static void onLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity().getTags().contains("pt_enemy")) {
            KingdomCore.LOGGER.info("{}{} left the world ({}) at {}", PREFIX, event.getEntity().getType().getDescriptionId(),
                    event.getEntity().getRemovalReason(), event.getEntity().blockPosition().toShortString());
        }
    }

    /** First spot (center first, then rings of 160 blocks) that isn't ocean, river or beach. Returns {x, z}. */
    private static int[] landNear(ServerLevel level, BlockPos from, int minDist) {
        for (int r = minDist; r <= minDist + 4000; r += 160) {
            int steps = r == 0 ? 1 : 16;
            for (int i = 0; i < steps; i++) {
                double a = Math.PI * 2 * i / steps;
                int x = from.getX() + (int) Math.round(Math.cos(a) * r);
                int z = from.getZ() + (int) Math.round(Math.sin(a) * r);
                var biome = level.getBiome(new BlockPos(x, 64, z));
                if (!biome.is(BiomeTags.IS_OCEAN) && !biome.is(BiomeTags.IS_RIVER) && !biome.is(BiomeTags.IS_BEACH)
                        && !biome.is(BiomeTags.IS_DEEP_OCEAN)) {
                    return new int[] {x, z};
                }
            }
        }
        return new int[] {from.getX(), from.getZ()};
    }

    private static void write(MinecraftServer server, boolean allGates) {
        ServerLevel level = server.overworld();
        KingdomData data = KingdomData.get(server);
        JsonObject o = new JsonObject();
        o.addProperty("ready", true);
        o.addProperty("allGates", allGates);
        int[] c = BossGates.townCenter(server);
        level.getChunk(c[0] >> 4, c[1] >> 4); // getHeight answers the world bottom for chunks that aren't loaded
        o.add("center", pos(new BlockPos(c[0], level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c[0], c[1]), c[1])));
        o.add("spawn", pos(level.getSharedSpawnPos()));
        JsonObject npcs = new JsonObject();
        data.npcs().forEach((role, at) -> npcs.add(role, pos(at.pos())));
        o.add("npcs", npcs);
        JsonObject gates = new JsonObject();
        data.gates().forEach((id, at) -> {
            JsonArray a = pos(at.pos());
            a.add(at.dimension().location().toString());
            gates.add(id, a);
        });
        o.add("gates", gates);
        // camera spots in town for screenshots (market, bounty board, castle entrance, throne room...)
        JsonObject views = new JsonObject();
        BlockPos origin = data.townOrigin();
        if (origin != null) {
            com.dominiontrademarketing.kingdomcore.town.TownBuilder.views(server).forEach((name, v) -> {
                JsonArray a = new JsonArray();
                a.add(origin.getX() + v[0]);
                a.add(origin.getY() + v[1]);
                a.add(origin.getZ() + v[2]);
                a.add(origin.getX() + v[3]);
                a.add(origin.getY() + v[4]);
                a.add(origin.getZ() + v[5]);
                views.add(name, a);
            });
        }
        o.add("views", views);
        // a spot where a clan may plant its Heart: land, far enough from the town and every boss site
        Map<String, com.dominiontrademarketing.kingdomcore.rules.Area> zones = new java.util.LinkedHashMap<>();
        Land.protectedZones(server).forEach((k, v) -> zones.put(Land.zoneLabel(k), v));
        BlockPos wild = null;
        for (int r = 900; r <= 4000 && wild == null; r += 300) {
            for (int i = 0; i < 24 && wild == null; i++) {
                double a = Math.PI * 2 * i / 24;
                int x = c[0] + (int) Math.round(Math.cos(a) * r);
                int z = c[1] + (int) Math.round(Math.sin(a) * r);
                var biome = level.getBiome(new BlockPos(x, 64, z));
                if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_BEACH)) continue;
                if (KingdomTiers.plantProblem("minecraft:overworld", x, z, zones, java.util.List.of()) != null) continue;
                level.getChunk(x >> 4, z >> 4); // generate it, so the height is real
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                // open ground: no tree overhead, not water
                if (y != level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)) continue;
                if (!level.getFluidState(new BlockPos(x, y - 1, z)).isEmpty() || y <= level.getSeaLevel() - 2) continue;
                wild = new BlockPos(x, y, z);
            }
        }
        if (wild != null) o.add("wild", pos(wild));
        try {
            Path tmp = out.resolveSibling(out.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            KingdomCore.LOGGER.error("{}couldn't write {}", PREFIX, out, e);
        }
        KingdomCore.LOGGER.info("{}ready: {}", PREFIX, o);
    }

    private static JsonArray pos(BlockPos p) {
        JsonArray a = new JsonArray();
        a.add(p.getX());
        a.add(p.getY());
        a.add(p.getZ());
        return a;
    }
}
