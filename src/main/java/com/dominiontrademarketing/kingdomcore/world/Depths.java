package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.DepthLayers;
import com.dominiontrademarketing.kingdomcore.rules.DepthLayers.Layer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Server side of the depth layers ({@link DepthLayers}): which layer a spot is in, the +1 tier deep down, the
 * "Entering the Hollows" line when a player crosses into a layer, and the way out.
 * <p>
 * The way out is the player's own trail (Deep Rock Galactic always shows the way home; getting lost in caves was a
 * worry from the start): a breadcrumb every {@link #CRUMB} blocks from the last spot under the open sky. Walking back
 * along it pops crumbs, and coming near an older crumb (a loop) cuts the trail there, so it is always the shortest
 * known way back the way you came. The HUD ({@code client.DepthHud}) points at the next crumb back, with the path
 * length and how far up the exit is. Teleporting underground starts no trail: the HUD says /hub instead.
 */
public final class Depths {
    /** Blocks between breadcrumbs, and how near counts as being back at one. */
    static final int CRUMB = 6, NEAR = 3;
    /** Longest trail kept (crumbs); past it the trail stops growing (still points back). */
    static final int MAX_CRUMBS = 600;
    /** A jump this far between checks is a teleport, not walking. */
    static final int TELEPORT = 40;

    private static final class Trail {
        final List<BlockPos> crumbs = new ArrayList<>();
        Layer layer = Layer.SURFACE;
        @Nullable BlockPos last;
        String sent = "";
    }

    private static final Map<UUID, Trail> TRAILS = new HashMap<>();

    private Depths() {}

    /** Whether this spot is underground (no sky, a few blocks under the top of the ground). Unloaded = not. */
    public static boolean underground(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        return DepthLayers.underground(pos.getY(), top, level.canSeeSky(pos.above()));
    }

    /** The layer at this spot (SURFACE in other worlds and unloaded chunks). */
    public static Layer layerAt(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return Layer.SURFACE;
        return DepthLayers.at(pos.getY(), underground(level, pos));
    }

    /** Extra enemy tiers at this spot (0 or 1), for {@link EnemySpawns#tierAt}. Main thread only. */
    public static int tierBonus(MinecraftServer server, BlockPos pos) {
        if (!server.isSameThread()) return 0;
        return layerAt(server.overworld(), pos).tierBonus;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 3) return;
        ServerLevel overworld = server.overworld();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Trail t = TRAILS.computeIfAbsent(player.getUUID(), k -> new Trail());
            boolean here = player.level() == overworld && !player.isSpectator() && !DungeonManager.isInRun(player.getUUID());
            Layer layer = here ? layerAt(overworld, player.blockPosition()) : Layer.SURFACE;
            BlockPos pos = player.blockPosition();
            if (!here) {
                t.crumbs.clear();
                t.last = null;
            } else {
                boolean jumped = t.last != null && t.last.distSqr(pos) > TELEPORT * TELEPORT;
                t.last = pos;
                if (layer == Layer.SURFACE) {
                    // the exit: the last place under the open sky
                    t.crumbs.clear();
                    t.crumbs.add(pos);
                } else if (jumped) {
                    t.crumbs.clear(); // teleported in: no known way back on foot
                } else {
                    step(t.crumbs, pos);
                }
            }
            if (layer != t.layer) {
                Layer was = t.layer;
                t.layer = layer;
                if (here) announce(player, was, layer);
            }
            send(player, t, layer);
        }
    }

    /** Adds the player's spot to the trail: back near an older crumb cuts the trail there, far enough on adds one. */
    static void step(List<BlockPos> crumbs, BlockPos pos) {
        if (crumbs.isEmpty()) return;
        int near = -1;
        for (int i = 0; i < crumbs.size(); i++) {
            if (crumbs.get(i).distSqr(pos) <= NEAR * NEAR) {
                near = i;
                break; // the oldest one: the shortest way back
            }
        }
        if (near >= 0) {
            while (crumbs.size() > near + 1) crumbs.remove(crumbs.size() - 1);
            return;
        }
        if (crumbs.get(crumbs.size() - 1).distSqr(pos) >= CRUMB * CRUMB && crumbs.size() < MAX_CRUMBS) crumbs.add(pos);
    }

    /** Where to walk next on the way out (the crumb before the newest), or null with no trail. */
    @Nullable
    static BlockPos next(List<BlockPos> crumbs) {
        if (crumbs.isEmpty()) return null;
        return crumbs.get(Math.max(0, crumbs.size() - 2));
    }

    /** Path length from {@link #next} back to the exit, along the trail. */
    static int rest(List<BlockPos> crumbs) {
        double sum = 0;
        for (int i = Math.max(0, crumbs.size() - 2); i > 0; i--) sum += Math.sqrt(crumbs.get(i).distSqr(crumbs.get(i - 1)));
        return (int) Math.round(sum);
    }

    private static void announce(ServerPlayer player, Layer was, Layer now) {
        int ring = EnemySpawns.ringTierAt(player.server, player.blockPosition());
        if (now == Layer.SURFACE) {
            player.displayClientMessage(Component.literal("Back under the open sky.").withStyle(ChatFormatting.GREEN), true);
            return;
        }
        int tier = DepthLayers.tier(ring, now);
        boolean down = was == Layer.SURFACE || now.ordinal() > was.ordinal();
        ChatFormatting color = now.deep() ? ChatFormatting.GOLD : ChatFormatting.YELLOW;
        Component msg = Component.literal((down ? "Entering " : "Back up to ") + now.title + ". ").withStyle(color)
                .append(Component.literal(now.blurb + ".").withStyle(ChatFormatting.GRAY));
        if (tier > 0) {
            msg = Component.empty().append(msg).append(Component.literal("  Tier " + tier + " (Lv " + Definitions.levels().ringLevel(tier) + "+)")
                    .withStyle(now.deep() && tier > ring ? ChatFormatting.RED : ChatFormatting.GRAY));
        }
        player.displayClientMessage(msg, true);
    }

    /** The HUD's depth line: {} on the surface, else layer, tier and the way out. Sent only when it changes. */
    static JsonObject hud(ServerPlayer player, Trail t, Layer layer) {
        JsonObject o = new JsonObject();
        if (layer == Layer.SURFACE) return o;
        int ring = EnemySpawns.ringTierAt(player.server, player.blockPosition());
        int tier = DepthLayers.tier(ring, layer);
        o.addProperty("layer", layer.id);
        o.addProperty("name", layer.title);
        o.addProperty("tier", tier);
        o.addProperty("deep", layer.deep() && tier > ring);
        if (tier > 0) o.addProperty("lv", Definitions.levels().ringLevel(tier));
        BlockPos next = next(t.crumbs);
        if (next != null) {
            JsonArray a = new JsonArray();
            a.add(next.getX() + 0.5);
            a.add(next.getY());
            a.add(next.getZ() + 0.5);
            o.add("next", a);
            o.addProperty("rest", rest(t.crumbs));
            o.addProperty("exitY", t.crumbs.get(0).getY());
        }
        return o;
    }

    private static void send(ServerPlayer player, Trail t, Layer layer) {
        String json = hud(player, t, layer).toString();
        if (json.equals(t.sent)) return;
        t.sent = json;
        KingdomPayloads.send(player, new KingdomPayloads.Depth(json));
    }

    public static void forget(UUID player) {
        TRAILS.remove(player);
    }

    /**
     * Boot self test in the real world: deep under tier 2 land is tier 3, its surface stays tier 2, under town stays
     * safe, and the trail rules. "OK ..." or "FAIL [...]".
     */
    public static String worldTest(ServerLevel level, BlockPos center) {
        StringBuilder bad = new StringBuilder(selfTest());
        MinecraftServer server = level.getServer();
        BlockPos town = EnemySpawns.center(server);
        BlockPos far = new BlockPos(town.getX() + 800, 0, town.getZ());
        level.getChunk(far.getX() >> 4, far.getZ() >> 4);
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, far.getX(), far.getZ());
        int ring = EnemySpawns.ringTierAt(server, far);
        BlockPos deep = far.atY(-50), up = far.atY(top);
        if (layerAt(level, deep) != Layer.ABYSS) bad.append("y -50 at " + far.getX() + " " + far.getZ() + " is " + layerAt(level, deep) + ", not the Abyss; ");
        if (layerAt(level, up) != Layer.SURFACE) bad.append("the ground top is " + layerAt(level, up) + "; ");
        if (EnemySpawns.tierAt(server, deep) != Math.min(5, ring + 1)) bad.append("deep tier " + EnemySpawns.tierAt(server, deep) + " under ring " + ring + "; ");
        if (EnemySpawns.tierAt(server, up) != ring) bad.append("surface tier " + EnemySpawns.tierAt(server, up) + " in ring " + ring + "; ");
        level.getChunk(town.getX() >> 4, town.getZ() >> 4);
        if (EnemySpawns.tierAt(server, town.atY(-50)) != 0) bad.append("under town isn't safe; ");
        // each cave enemy lives in its own layers. Gloom Slimes are the exception: their gel gates tier 3 mage gear,
        // and a mage found none in an hour when they were Hollows-only (2026-12-18), so they live in any cave at any
        // depth and anywhere at night (checked in the boot check's wild spawns, SmokeTest.gloomSlimes).
        int[][] want = {{0, Integer.MAX_VALUE}, {1, Layer.DEEPROCK.top}, {2, Layer.ABYSS.top}};
        net.minecraft.world.entity.EntityType<?>[] types = {com.dominiontrademarketing.kingdomcore.registry.ModEnemies.TUNNEL_GOBLIN.get(),
                com.dominiontrademarketing.kingdomcore.registry.ModEnemies.DUSKBLADE.get(),
                com.dominiontrademarketing.kingdomcore.registry.ModEnemies.CRYSTAL_GOLEM.get()};
        var gloom = EnemySpawns.info(com.dominiontrademarketing.kingdomcore.registry.ModEnemies.GLOOM_SLIME.get());
        if (gloom == null || gloom.caves()) bad.append("gloom slimes are locked to a cave layer again (they must live in any cave or at night); ");
        for (int[] w : want) {
            var info = EnemySpawns.info(types[w[0]]);
            if (info == null || !info.caves() || info.maxY() != w[1]) bad.append(types[w[0]].getDescriptionId() + " lives down to " + (info == null ? "?" : info.maxY()) + ", not " + w[1] + "; ");
        }
        // vanilla underground shortcuts are gone from new land: no ancient cities or trial chambers, no monster rooms,
        // no Warden from shriekers
        var structures = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
        for (String id : new String[] {"ancient_city", "trial_chambers"}) {
            var st = structures.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(id));
            if (st == null) bad.append("no minecraft:" + id + "; ");
            else if (st.biomes().size() > 0) bad.append(id + " can still generate in " + st.biomes().size() + " biomes; ");
        }
        var plains = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getHolderOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
        for (var set : plains.value().getGenerationSettings().features()) {
            for (var f : set) {
                if (f.unwrapKey().map(k -> k.location().getPath().startsWith("monster_room")).orElse(false)) bad.append("plains still has " + f.unwrapKey().get().location() + "; ");
            }
        }
        var warden = net.minecraft.world.entity.EntityType.WARDEN.create(level);
        if (warden != null) {
            if (!com.dominiontrademarketing.kingdomcore.enemy.VanillaSpawns.blocks(level, warden, net.minecraft.world.entity.MobSpawnType.TRIGGERED)) bad.append("a shrieker can still call the Warden; ");
            warden.discard();
        }
        return (bad.isEmpty() ? "OK" : "FAIL [" + bad + "]") + " ring " + ring + " at " + far.getX() + " " + far.getZ() + ", ground " + top;
    }

    /** Boot self test: the layer rules and the trail (walk in, loop back, walk out). Empty when all pass. */
    public static String selfTest() {
        StringBuilder bad = new StringBuilder(DepthLayers.selfTest());
        List<BlockPos> c = new ArrayList<>();
        c.add(new BlockPos(0, 70, 0));
        for (int x = 1; x <= 60; x++) step(c, new BlockPos(x, 70 - x / 3, 0));
        if (c.size() < 9) bad.append("trail too short walking in (" + c.size() + "); ");
        BlockPos nx = next(c);
        if (nx == null || nx.getX() >= 60) bad.append("next crumb isn't behind the player; ");
        int r = rest(c);
        if (r < 40 || r > 70) bad.append("rest " + r + " not about the path length; ");
        // a loop: walk out sideways and come back to the middle of the trail
        for (int z = 1; z <= 20; z++) step(c, new BlockPos(60, 50, z));
        for (int x = 60; x >= 30; x--) step(c, new BlockPos(x, 60, 20 - (60 - x) * 2 / 3));
        step(c, new BlockPos(30, 60, 0));
        BlockPos last = c.get(c.size() - 1);
        if (last.getX() > 33) bad.append("coming back to the trail didn't cut the loop (last crumb " + last.toShortString() + "); ");
        // walking all the way back leaves just the exit
        for (int x = 30; x >= 0; x--) step(c, new BlockPos(x, 70 - x / 3, 0));
        if (c.size() != 1) bad.append("walking back out left " + c.size() + " crumbs; ");
        return bad.toString();
    }
}
