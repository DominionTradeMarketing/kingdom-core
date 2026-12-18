package com.dominiontrademarketing.kingdomcore.town;

import java.io.Reader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Places the generated town (tools/town/town.py) into the world.
 *
 * The town ships as 50x50 structure tiles in data/kingdom_core/structure/town plus a town.json
 * with tile offsets and NPC spots. Building runs a little every tick so the server never freezes:
 * clear the area, fill any gap under it, place the tiles, then put the NPCs and world spawn in.
 */
public final class TownBuilder {
    public static final String NAMESPACE = KingdomCore.MODID;
    private static final ResourceLocation META = ResourceLocation.fromNamespaceAndPath(NAMESPACE, "structure/town/town.json");
    /** Extra air cleared above the town so tall trees from world generation don't poke through. */
    private static final int CLEAR_ABOVE = 40;
    /** How deep to fill under the town where the ground dips. */
    private static final int MAX_FOUNDATION = 48;
    private static final long TICK_BUDGET_NANOS = 30_000_000L;
    /**
     * No shape updates to neighbours while building: the town's blocks are already shaped to fit each other,
     * and an update mid-build would knock off blocks whose support or light isn't there yet (old ladders,
     * crops before the light is worked out) and drop them as items.
     */
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private static Job job;

    private TownBuilder() {}

    /** Parsed town.json. */
    public record Meta(int sizeX, int height, int sizeZ, int groundY, List<Tile> tiles,
                       Map<String, BlockPos> npcs, BlockPos spawn, List<MobSpot> mobs, Map<String, BlockPos> places,
                       List<Label> labels, List<Sign> signs, List<Poster> posters, Map<String, int[]> regions) {}

    /**
     * A big notice the mod puts up as a text display (bounty board posters): {@code x y z} is the middle of its
     * bottom edge, relative to the town corner, flat against a wall facing {@code facing}. {@code background} is
     * ARGB (0 for none). Lines are drawn one under the other.
     */
    public record Poster(double x, double y, double z, String facing, float scale, int background, List<PosterLine> lines) {}

    /** One line of a poster: its text, an RGB color and whether it's bold. */
    public record PosterLine(String text, int color, boolean bold) {}

    /** A sign the mod puts up after the tiles, with its text (quest board notices, crossroads signposts). */
    /** A wall sign the mod writes; {@code color} is a dye name (white by default), {@code glow} glowing text. */
    public record Sign(BlockPos pos, String block, String facing, List<String> lines, String color, boolean glow) {
        public Sign(BlockPos pos, String block, String facing, List<String> lines) {
            this(pos, block, facing, lines, "white", true);
        }
    }

    /** A building name floating at {@code pos}; {@code ground} is where a map waypoint for it goes. */
    public record Label(String name, BlockPos pos, BlockPos ground, @javax.annotation.Nullable BlockPos sign, String signFacing,
            String signKind) {
        public Label(String name, BlockPos pos, BlockPos ground, @javax.annotation.Nullable BlockPos sign, String signFacing) {
            this(name, pos, ground, sign, signFacing, "wall");
        }
    }

    /**
     * A townsperson, guard or animal to spawn once the town is placed. {@code pen} is the fenced pen a farm animal
     * belongs in (x0, z0, x1, z1 relative to the town origin, fence included), or null.
     */
    /**
     * A town mob. {@code pen} is the box it must stay in (farm pen, market stall, or the whole town for villagers;
     * json "pen" or "home"). {@code merchant}: villager profession of a market stall trader that stands still
     * behind its counter facing {@code yaw}.
     */
    public record MobSpot(String type, BlockPos pos, String name, int[] pen, String merchant, float yaw) {
        public MobSpot(String type, BlockPos pos, String name) {
            this(type, pos, name, null, null, 0f);
        }

        public MobSpot(String type, BlockPos pos, String name, int[] pen) {
            this(type, pos, name, pen, null, 0f);
        }

        /** Whether a block column lies strictly inside the pen's fence (null pen: always). */
        public boolean inPen(BlockPos origin, double x, double z) {
            if (pen == null) return true;
            double rx = x - origin.getX(), rz = z - origin.getZ();
            return rx >= pen[0] + 1 && rx < pen[2] && rz >= pen[1] + 1 && rz < pen[3];
        }
    }

    public record Tile(String name, int x, int z) {}

    /** Camera spots from town.json "views" (relative: x, y, z, look x, look y, look z), for the agent play test. */
    public static Map<String, int[]> views(MinecraftServer server) {
        Map<String, int[]> out = new java.util.LinkedHashMap<>();
        Optional<Resource> res = server.getResourceManager().getResource(META);
        if (res.isEmpty()) return out;
        try (Reader reader = res.get().openAsReader()) {
            JsonObject o = JsonParser.parseReader(reader).getAsJsonObject();
            if (!o.has("views")) return out;
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("views").entrySet()) {
                JsonArray a = e.getValue().getAsJsonArray();
                int[] v = new int[6];
                for (int i = 0; i < 6; i++) v[i] = a.get(i).getAsInt();
                out.put(e.getKey(), v);
            }
        } catch (Exception e) {
            KingdomCore.LOGGER.error("Could not read town.json views", e);
        }
        return out;
    }

    public static Meta loadMeta(MinecraftServer server) {
        Optional<Resource> res = server.getResourceManager().getResource(META);
        if (res.isEmpty()) return null;
        try (Reader reader = res.get().openAsReader()) {
            JsonObject o = JsonParser.parseReader(reader).getAsJsonObject();
            JsonArray size = o.getAsJsonArray("size");
            List<Tile> tiles = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("tiles")) {
                JsonObject t = e.getAsJsonObject();
                tiles.add(new Tile(t.get("name").getAsString(), t.get("x").getAsInt(), t.get("z").getAsInt()));
            }
            Map<String, BlockPos> npcs = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("npcs").entrySet()) {
                npcs.put(e.getKey(), pos(e.getValue().getAsJsonArray()));
            }
            Map<String, BlockPos> places = new LinkedHashMap<>();
            if (o.has("places")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("places").entrySet()) {
                    places.put(e.getKey(), pos(e.getValue().getAsJsonArray()));
                }
            }
            List<MobSpot> mobs = new ArrayList<>();
            if (o.has("mobs")) {
                for (JsonElement e : o.getAsJsonArray("mobs")) {
                    JsonObject m = e.getAsJsonObject();
                    int[] pen = null;
                    String penKey = m.has("pen") ? "pen" : m.has("home") ? "home" : null;
                    if (penKey != null) {
                        JsonArray b = m.getAsJsonArray(penKey);
                        pen = new int[] {b.get(0).getAsInt(), b.get(1).getAsInt(), b.get(2).getAsInt(), b.get(3).getAsInt()};
                    }
                    mobs.add(new MobSpot(m.get("type").getAsString(), pos(m.getAsJsonArray("pos")),
                            m.has("name") ? m.get("name").getAsString() : null, pen,
                            m.has("merchant") ? m.get("merchant").getAsString() : null,
                            m.has("yaw") ? m.get("yaw").getAsFloat() : 0f));
                }
            }
            List<Label> labels = new ArrayList<>();
            if (o.has("labels")) {
                for (JsonElement e : o.getAsJsonArray("labels")) {
                    JsonObject l = e.getAsJsonObject();
                    JsonObject sign = l.has("sign") ? l.getAsJsonObject("sign") : null;
                    labels.add(new Label(l.get("name").getAsString(), pos(l.getAsJsonArray("pos")), pos(l.getAsJsonArray("ground")),
                            sign == null ? null : pos(sign.getAsJsonArray("pos")), sign == null ? "" : sign.get("facing").getAsString(),
                            sign != null && sign.has("kind") ? sign.get("kind").getAsString() : "wall"));
                }
            }
            List<Sign> signs = new ArrayList<>();
            if (o.has("signs")) {
                for (JsonElement e : o.getAsJsonArray("signs")) {
                    JsonObject g = e.getAsJsonObject();
                    List<String> lines = new ArrayList<>();
                    for (JsonElement l : g.getAsJsonArray("lines")) lines.add(l.getAsString());
                    signs.add(new Sign(pos(g.getAsJsonArray("pos")), g.get("block").getAsString(), g.get("facing").getAsString(), lines,
                            g.has("color") ? g.get("color").getAsString() : "white", !g.has("glow") || g.get("glow").getAsBoolean()));
                }
            }
            List<Poster> posters = new ArrayList<>();
            if (o.has("posters")) {
                for (JsonElement e : o.getAsJsonArray("posters")) {
                    JsonObject g = e.getAsJsonObject();
                    JsonArray p = g.getAsJsonArray("pos");
                    List<PosterLine> lines = new ArrayList<>();
                    for (JsonElement l : g.getAsJsonArray("lines")) {
                        JsonObject lo = l.getAsJsonObject();
                        lines.add(new PosterLine(lo.get("text").getAsString(), argb(lo.has("color") ? lo.get("color").getAsString() : "#000000") & 0xFFFFFF,
                                lo.has("bold") && lo.get("bold").getAsBoolean()));
                    }
                    posters.add(new Poster(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble(), g.get("facing").getAsString(),
                            g.has("scale") ? g.get("scale").getAsFloat() : 1f, g.has("background") ? argb(g.get("background").getAsString()) : 0, lines));
                }
            }
            Map<String, int[]> regions = new LinkedHashMap<>();
            if (o.has("regions")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("regions").entrySet()) {
                    JsonArray b = e.getValue().getAsJsonArray();
                    regions.put(e.getKey(), new int[] {b.get(0).getAsInt(), b.get(1).getAsInt(), b.get(2).getAsInt(), b.get(3).getAsInt()});
                }
            }
            return new Meta(size.get(0).getAsInt(), size.get(1).getAsInt(), size.get(2).getAsInt(),
                    o.get("ground_y").getAsInt(), tiles, npcs, pos(o.getAsJsonArray("spawn")), mobs, places, labels, signs, posters, regions);
        } catch (Exception e) {
            KingdomCore.LOGGER.error("Could not read town.json", e);
            return null;
        }
    }

    /** "#RRGGBB" (fully opaque) or "#AARRGGBB" as an ARGB int. */
    static int argb(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        long v = Long.parseLong(h, 16);
        return (int) (h.length() <= 6 ? 0xFF000000L | v : v);
    }

    private static BlockPos pos(JsonArray a) {
        return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    public static Optional<StructureTemplate> tile(ServerLevel level, Tile tile) {
        return level.getStructureManager().get(ResourceLocation.fromNamespaceAndPath(NAMESPACE, "town/" + tile.name()));
    }

    /** Town corner (min x, min z, template y 0) so the town's grass lines up with the block under the player. */
    public static BlockPos originFor(ServerPlayer player, Meta meta) {
        BlockPos p = player.blockPosition();
        return new BlockPos(p.getX() - meta.sizeX() / 2, p.getY() - 1 - meta.groundY(), p.getZ() - meta.sizeZ() / 2);
    }

    public static Component preview(ServerPlayer player) {
        Meta meta = loadMeta(player.server);
        if (meta == null) return Chat.error("Town files are missing from the mod.");
        BlockPos o = originFor(player, meta);
        return Component.empty()
                .append(Chat.info("This builds the " + meta.sizeX() + "x" + meta.sizeZ() + " town centered on you, from "
                        + o.getX() + " " + o.getZ() + " to " + (o.getX() + meta.sizeX() - 1) + " " + (o.getZ() + meta.sizeZ() - 1)
                        + ". Everything in that area is replaced and it can't be undone. Stand on flat ground where the market square should be. "))
                .append(Chat.button("Build it here", "/kingdom admin town place confirm", "Start building the town", net.minecraft.ChatFormatting.RED));
    }

    public static Component start(ServerPlayer player) {
        Meta meta = loadMeta(player.server);
        if (meta == null) return Chat.error("Town files are missing from the mod.");
        return start(player.createCommandSourceStack(), player.serverLevel(), originFor(player, meta), meta);
    }

    /**
     * Server console version: centers the town on x z, with its grass on top of the ground found there.
     * Example: /kingdom admin town placeat 0 0
     */
    public static Component startAt(CommandSourceStack source, int x, int z) {
        Meta meta = loadMeta(source.getServer());
        if (meta == null) return Chat.error("Town files are missing from the mod.");
        ServerLevel level = source.getServer().overworld();
        int top = groundFor(level, meta, x, z);
        BlockPos origin = new BlockPos(x - meta.sizeX() / 2, top - meta.groundY(), z - meta.sizeZ() / 2);
        return start(source, level, origin, meta);
    }

    private static Component start(CommandSourceStack source, ServerLevel level, BlockPos origin, Meta meta) {
        if (job != null) return Chat.error("The town is already being built (" + job.progress() + ").");
        for (Tile t : meta.tiles()) {
            if (tile(level, t).isEmpty()) return Chat.error("Town tile " + t.name() + " is missing.");
        }
        if (origin.getY() < level.getMinBuildHeight() + 8
                || origin.getY() + meta.height() + CLEAR_ABOVE > level.getMaxBuildHeight()) {
            return Chat.error("Too high or too low here. Try nearer sea level.");
        }
        job = new Job(level, meta, origin, source);
        // The town becomes a protected zone as soon as it starts building.
        if (level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            com.dominiontrademarketing.kingdomcore.data.KingdomData data = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(level.getServer());
            data.zones().put("town", com.dominiontrademarketing.kingdomcore.land.ZoneAdmin.townArea(origin.getX(), origin.getZ(), meta));
            data.setDirty();
        }
        KingdomCore.LOGGER.info("Town build started at {} by {}", origin, source.getTextName());
        BlockPos gate = origin.offset(meta.spawn());
        return Chat.info("Building the town from " + origin.getX() + " " + origin.getY() + " " + origin.getZ()
                + ". Main gate: " + gate.getX() + " " + gate.getY() + " " + gate.getZ()
                + ". This takes a minute or two; you'll get a message when it's done.");
    }

    public static void tick(MinecraftServer server) {
        sweepTick(server);
        if (job == null) return;
        try {
            if (job.step(System.nanoTime() + TICK_BUDGET_NANOS)) {
                BlockPos gate = job.origin.offset(job.meta.spawn());
                Component done = Chat.info("The town is built. World spawn is now at the main gate ("
                        + gate.getX() + " " + gate.getY() + " " + gate.getZ() + ").");
                if (job.source != null) job.source.sendSystemMessage(done);
                KingdomCore.LOGGER.info("Town build finished at {}", job.origin);
                job = null;
            }
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Town build failed", e);
            if (job.source != null) job.source.sendSystemMessage(Chat.error("Town build failed: " + e.getMessage()));
            job = null;
        }
    }

    /** True while a town build started with place/placeat is still running. */
    public static boolean building() {
        return job != null;
    }

    public static void reset() {
        job = null;
        SWEEPS.clear();
    }

    /** Places one tile right away. Used by the CI boot check. */
    public static boolean placeTile(ServerLevel level, Meta meta, Tile t, BlockPos origin) {
        Optional<StructureTemplate> tpl = tile(level, t);
        if (tpl.isEmpty()) return false;
        BlockPos at = origin.offset(t.x(), 0, t.z());
        return tpl.get().placeInWorld(level, at, at, settings(), RandomSource.create(1216), FLAGS);
    }

    /**
     * Re-places one named part of an already placed town (town.json "regions", e.g. "market") from the current
     * tiles, leaving the rest of the town and everything outside it alone. The part is cleared from the ground up
     * first (containers emptied, nothing drops), then the tiles are placed clipped to it, then building names,
     * signs and posters go back up. Townsfolk left standing inside a new wall or in the water are walked to a
     * free spot nearby. Works from the console. Returns a message for whoever ran it.
     */
    public static Component redo(MinecraftServer server, String name) {
        Meta meta = loadMeta(server);
        if (meta == null) return Chat.error("Town files are missing from the mod.");
        BlockPos origin = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(server).townOrigin();
        if (origin == null) return Chat.error("The town isn't placed yet.");
        if (job != null) return Chat.error("The town is being built right now.");
        return redo(server.overworld(), meta, origin, name);
    }

    /** {@link #redo(MinecraftServer, String)} for a town at {@code origin} in {@code level} (boot check). */
    public static Component redo(ServerLevel level, Meta meta, BlockPos origin, String name) {
        int[] r = meta.regions().get(name);
        if (r == null) return Chat.error("No town part called " + name + ". Parts: " + String.join(", ", meta.regions().keySet()));
        int x0 = origin.getX() + r[0], z0 = origin.getZ() + r[1], x1 = origin.getX() + r[2], z1 = origin.getZ() + r[3];
        int ground = origin.getY() + meta.groundY();
        int top = origin.getY() + meta.height() + CLEAR_ABOVE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                level.getChunk(x >> 4, z >> 4);
                for (int y = origin.getY(); y < top; y++) {
                    m.set(x, y, z);
                    BlockState st = level.getBlockState(m);
                    if (st.isAir()) continue;
                    if (y > ground) remove(level, m);
                    else if (st.hasBlockEntity()) {
                        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(m);
                        if (be != null) emptyQuietly(be);
                    }
                }
            }
        }
        net.minecraft.world.level.levelgen.structure.BoundingBox clip =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(x0, origin.getY(), z0, x1, top, z1);
        int placed = 0;
        for (Tile t : meta.tiles()) {
            int tx0 = origin.getX() + t.x(), tz0 = origin.getZ() + t.z();
            if (tx0 > x1 || tz0 > z1 || tx0 + 50 <= x0 || tz0 + 50 <= z0) continue;
            Optional<StructureTemplate> tpl = tile(level, t);
            if (tpl.isEmpty()) return Chat.error("Town tile " + t.name() + " is missing.");
            BlockPos at = origin.offset(t.x(), 0, t.z());
            if (tpl.get().placeInWorld(level, at, at, settings().setBoundingBox(clip), RandomSource.create(1216), FLAGS)) placed++;
        }
        AABB box = new AABB(x0, origin.getY(), z0, x1 + 1, top, z1 + 1);
        int items = 0, moved = 0;
        for (Entity e : level.getEntities((Entity) null, box, e -> !(e instanceof Player))) {
            if (e instanceof net.minecraft.world.entity.item.ItemEntity) {
                e.discard();
                items++;
            } else if (e instanceof Mob mob && (!level.noCollision(mob) || mob.isInWater())) {
                BlockPos to = TownMobs.dryLand(level, mob.blockPosition(), x0, z0, x1, z1);
                if (to != null) {
                    mob.getNavigation().stop();
                    mob.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
                    moved++;
                }
            }
        }
        TownLabels.place(level, meta, origin);
        KingdomCore.LOGGER.info("Town part {} re-placed: {} tiles, {} mobs moved, {} items cleared", name, placed, moved, items);
        return Chat.info("Rebuilt the town's " + name + " (" + (x1 - x0 + 1) + "x" + (z1 - z0 + 1) + " from " + x0 + " " + z0
                + "). " + moved + " townsfolk moved out of the way.");
    }

    private static StructurePlaceSettings settings() {
        // Shapes (fence and pane connections) are already worked out by the generator.
        return new StructurePlaceSettings().setIgnoreEntities(true).setKnownShape(true);
    }

    /** Ring of land outside the town walls that is sloped to meet the town's ground. */
    public static final int BLEND = com.dominiontrademarketing.kingdomcore.rules.BlendShape.RING;
    /** Width of the strip outside the walls that is shaped a second time after the tiles are placed. */
    private static final int EDGE_PASS = 6;
    private static final int TREE_REACH = 7;

    /** After the town is placed, dropped items in and around it are swept up for a few minutes. */
    private record Sweep(ServerLevel level, AABB box, long until) {}
    /** Dropped items this close to a player are left alone by the after-build sweep. */
    private static final double SWEEP_SPARE = 12;
    private static final List<Sweep> SWEEPS = new ArrayList<>();

    private static void sweepTick(MinecraftServer server) {
        if (SWEEPS.isEmpty() || server.getTickCount() % 100 != 0) return;
        SWEEPS.removeIf(sw -> {
            Map<String, Integer> kinds = new java.util.TreeMap<>();
            // items by a player are theirs (a drop, a kill's loot on its way to the pouch): only stray build drops go
            for (net.minecraft.world.entity.item.ItemEntity it : sw.level().getEntitiesOfClass(
                    net.minecraft.world.entity.item.ItemEntity.class, sw.box(),
                    e -> sw.level().getNearestPlayer(e, SWEEP_SPARE) == null)) {
                kinds.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it.getItem().getItem()).getPath()
                        + "@" + it.blockPosition().toShortString(), 1, Integer::sum);
                it.discard();
            }
            if (!kinds.isEmpty()) KingdomCore.LOGGER.info("TOWN_SWEEP removed dropped items: {}", kinds);
            return sw.level().getGameTime() > sw.until();
        });
    }

    /** The town's own columns (its walls included), from bedrock to sky. */
    public static net.minecraft.world.level.levelgen.structure.BoundingBox footprint(Meta meta, BlockPos origin) {
        return new net.minecraft.world.level.levelgen.structure.BoundingBox(origin.getX(), -2048, origin.getZ(),
                origin.getX() + meta.sizeX() - 1, 2048, origin.getZ() + meta.sizeZ() - 1);
    }

    /** Ground height for a town centered on x z: the median of the natural land just outside its walls. */
    public static int groundFor(ServerLevel level, Meta meta, int cx, int cz) {
        List<Integer> hs = new ArrayList<>();
        int hx = meta.sizeX() / 2 + 12, hz = meta.sizeZ() / 2 + 12;
        for (int i = -hx; i <= hx; i += 8) {
            hs.add(naturalTop(level, cx + i, cz - hz));
            hs.add(naturalTop(level, cx + i, cz + hz));
        }
        for (int i = -hz; i <= hz; i += 8) {
            hs.add(naturalTop(level, cx - hx, cz + i));
            hs.add(naturalTop(level, cx + hx, cz + i));
        }
        hs.sort(Integer::compare);
        return Math.max(hs.get(hs.size() / 2), level.getSeaLevel());
    }

    /** Top solid (or water) block of a column, ignoring leaves and plants. */
    /**
     * Height a column should have to fit the land around it: a column more than 3 blocks above the second
     * highest of its four neighbours is a pillar (cut to one above it), more than 3 below the second lowest is
     * a pit (filled to one below it). Water and the land under it are left alone. Returns {@code top} when it fits.
     */
    static int bumpFit(ServerLevel level, int x, int z, int top) {
        if (!level.getBlockState(new BlockPos(x, top, z)).getFluidState().isEmpty()) return top;
        int[] n = {naturalTop(level, x + 1, z), naturalTop(level, x - 1, z),
                naturalTop(level, x, z + 1), naturalTop(level, x, z - 1)};
        java.util.Arrays.sort(n);
        if (top > n[2] + 3) return n[2] + 1;
        if (top < n[1] - 3) return n[1] - 1;
        return top;
    }

    static int naturalTop(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        while (y > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(m.setY(y));
            if (!s.is(net.minecraft.tags.BlockTags.LOGS) && !s.is(net.minecraft.tags.BlockTags.LEAVES)
                    && !s.canBeReplaced()) break;
            if (!s.getFluidState().isEmpty()) break;
            y--;
        }
        return y;
    }

    static boolean isTree(BlockState s) {
        return s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(net.minecraft.tags.BlockTags.LEAVES)
                || s.is(Blocks.VINE) || s.is(Blocks.BEE_NEST) || s.is(Blocks.COCOA);
    }

    /** Removes a block without dropping anything (containers are emptied first). */
    static void remove(ServerLevel level, BlockPos pos) {
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(pos);
        if (be != null) emptyQuietly(be);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
    }

    /** Empties a container, including loot it hasn't rolled yet (a ruin chest would roll and spill it on removal). */
    private static void emptyQuietly(net.minecraft.world.level.block.entity.BlockEntity be) {
        if (be instanceof net.minecraft.world.RandomizableContainer rc) rc.setLootTable(null);
        net.minecraft.world.Clearable.tryClear(be);
    }

    /** Sets a block without the old one dropping anything (a chest from a ruin would spill its loot). */
    static void setQuiet(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockState(pos).hasBlockEntity()) {
            net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(pos);
            if (be != null) emptyQuietly(be);
        }
        level.setBlock(pos, state, FLAGS);
    }

    /** Removes the rest of a tree we cut into, so its leaves don't hang in the air and decay into drops. */
    static int removeTree(ServerLevel level, BlockPos start) {
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        java.util.HashSet<BlockPos> seen = new java.util.HashSet<>();
        q.add(start);
        seen.add(start);
        int n = 0;
        while (!q.isEmpty() && n < 3000) {
            BlockPos p = q.poll();
            if (!isTree(level.getBlockState(p))) continue;
            remove(level, p);
            n++;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos o = p.relative(d);
                if (Math.abs(o.getX() - start.getX()) > TREE_REACH || Math.abs(o.getZ() - start.getZ()) > TREE_REACH
                        || o.getY() < start.getY() - 2 || o.getY() > start.getY() + 32) continue;
                if (seen.add(o) && isTree(level.getBlockState(o))) q.add(o);
            }
        }
        return n;
    }

    private static final class Job {
        final ServerLevel level;
        final Meta meta;
        final BlockPos origin;
        @javax.annotation.Nullable final CommandSourceStack source;
        int phase;      // 0 clear + foundation, 1 blend the land around, 2 tiles, 3 edges, 4 floating trees, 5 plants, 6 npcs + spawn, 7 outskirts
        int column;
        int tileIndex;
        final int ringX0, ringZ0, ringW, ringD;
        private boolean startCleared;
        /** Items that dropped during this build (after the old ones were cleared at the start). */
        int droppedWhileBuilding;
        /** Columns outside the walls whose height was changed (BlockPos.asLong(x, 0, z)); planted afterwards. */
        final java.util.Set<Long> reshaped = new java.util.HashSet<>();
        /** Phase 7: the outskirts, built a piece at a time. */
        List<Runnable> outskirts = List.of();
        int outskirtsStep;
        final List<OutskirtsBuilder.Built> outskirtsBuilt = new ArrayList<>();

        Job(ServerLevel level, Meta meta, BlockPos origin, @javax.annotation.Nullable CommandSourceStack source) {
            this.level = level;
            this.meta = meta;
            this.origin = origin;
            this.source = source;
            ringX0 = origin.getX() - BLEND;
            ringZ0 = origin.getZ() - BLEND;
            ringW = meta.sizeX() + 2 * BLEND;
            ringD = meta.sizeZ() + 2 * BLEND;
        }

        String progress() {
            return switch (phase) {
                case 0 -> "clearing " + (100 * column / (meta.sizeX() * meta.sizeZ())) + "%";
                case 1 -> "shaping the land around it " + (100 * column / (ringW * ringD)) + "%";
                case 2 -> "placing " + tileIndex + "/" + meta.tiles().size();
                default -> "finishing";
            };
        }

        AABB area(int margin) {
            return new AABB(origin.getX() - margin, origin.getY() - MAX_FOUNDATION, origin.getZ() - margin,
                    origin.getX() + meta.sizeX() + margin, origin.getY() + meta.height() + CLEAR_ABOVE + 64,
                    origin.getZ() + meta.sizeZ() + margin);
        }

        /** Re-placing the town: remove the old townsfolk, animals, NPCs and dropped items first. */
        /** Removes old entities; returns how many dropped items it found. */
        private int clearOldEntities() {
            Map<String, Integer> items = new java.util.TreeMap<>();
            // players' pets (a friend's dogs left sitting in town) are kept, and moved out of anything built on them
            for (Entity e : level.getEntities((Entity) null, area(BLEND + 8), e -> !(e instanceof Player))) {
                if (com.dominiontrademarketing.kingdomcore.qol.Pets.isPet(e)) {
                    if (e instanceof Mob pet && !level.noCollision(pet)) {
                        BlockPos to = TownMobs.dryLand(level, pet.blockPosition(), Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
                        if (to != null) pet.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
                    }
                    continue;
                }
                if (e instanceof net.minecraft.world.entity.item.ItemEntity it) {
                    items.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it.getItem().getItem()).getPath()
                            + "@" + it.blockPosition().subtract(origin).toShortString(), 1, Integer::sum);
                }
                e.discard();
            }
            if (!items.isEmpty()) KingdomCore.LOGGER.info("TOWN_SWEEP items on the ground while building (relative to the town corner): {}", items);
            return items.values().stream().mapToInt(Integer::intValue).sum();
        }

        private void spawnNpc(String spot, NpcManager.Role role) {
            spawnNpc(spot, role, 0, 0);
        }

        /** Spawns {@code role} at a town spot, moved by dx/dz (for a second NPC next to the same spot). */
        private void spawnNpc(String spot, NpcManager.Role role, int dx, int dz) {
            BlockPos at = meta.npcs().get(spot);
            if (at == null) return;
            BlockPos p = origin.offset(at).offset(dx, 0, dz);
            NpcManager.spawn(level, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, role);
        }

        private void clearColumn(int x, int z) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            int ground = origin.getY() + meta.groundY();
            int top = Math.max(origin.getY() + meta.height() + CLEAR_ABOVE,
                    level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
            for (int y = ground + 1; y < top; y++) {
                m.set(x, y, z);
                BlockState s = level.getBlockState(m);
                if (s.isAir()) continue;
                if (isTree(s)) removeTree(level, m.immutable());
                else remove(level, m);
            }
            // the tiles overwrite everything from the town's floor up to its ground: empty containers there first
            for (int y = origin.getY(); y <= ground; y++) {
                m.set(x, y, z);
                if (level.getBlockState(m).hasBlockEntity()) {
                    net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(m);
                    if (be != null) emptyQuietly(be);
                }
            }
            // foundation: fill down to solid ground so nothing floats
            for (int y = origin.getY() - 1, n = 0; n < MAX_FOUNDATION; y--, n++) {
                m.set(x, y, z);
                BlockState s = level.getBlockState(m);
                if (!s.isAir() && s.getFluidState().isEmpty() && s.isCollisionShapeFullBlock(level, m)) break;
                setQuiet(level, m, n < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState());
            }
        }

        /** Slopes the land just outside the walls from the town's ground level to the natural height. */
        private boolean blendColumn(int x, int z) {
            int ox0 = origin.getX(), oz0 = origin.getZ();
            int ox1 = ox0 + meta.sizeX() - 1, oz1 = oz0 + meta.sizeZ() - 1;
            int dx = Math.max(0, Math.max(ox0 - x, x - ox1));
            int dz = Math.max(0, Math.max(oz0 - z, z - oz1));
            if (dx == 0 && dz == 0) return false;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > BLEND) return false;
            int ground = origin.getY() + meta.groundY();
            int natural = naturalTop(level, x, z);
            int target = com.dominiontrademarketing.kingdomcore.rules.BlendShape.target(x, z, d, ground, natural);
            if (target == natural) return false;
            reshaped.add(BlockPos.asLong(x, 0, z));
            reshapeColumn(x, z, natural, target);
            return true;
        }

        /** Moves the top of the land at x z from {@code natural} to {@code target}, keeping its surface block. */
        private void reshapeColumn(int x, int z, int natural, int target) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, natural, z);
            BlockState top = level.getBlockState(m);
            BlockState surface = (!top.getFluidState().isEmpty() || top.is(net.minecraft.tags.BlockTags.LOGS)
                    || top.canBeReplaced()) ? Blocks.GRASS_BLOCK.defaultBlockState() : top;
            if (natural > target) {
                int roof = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1;
                for (int y = target + 1; y < roof; y++) {
                    m.setY(y);
                    BlockState s = level.getBlockState(m);
                    if (s.isAir()) continue;
                    if (isTree(s)) removeTree(level, m.immutable());
                    else remove(level, m);
                }
            } else {
                // plants on the old surface go first, then fill up
                for (int y = natural + 1; y <= target + 2; y++) {
                    m.setY(y);
                    BlockState s = level.getBlockState(m);
                    if (isTree(s)) removeTree(level, m.immutable());
                    else if (!s.isAir() && (s.canBeReplaced() || !s.getFluidState().isEmpty())) remove(level, m);
                }
                for (int y = natural; y < target; y++) {
                    setQuiet(level, m.setY(y), target - y > 4 ? Blocks.STONE.defaultBlockState() : Blocks.DIRT.defaultBlockState());
                }
            }
            setQuiet(level, m.setY(target), surface);
            if (surface.is(Blocks.GRASS_BLOCK) || surface.is(Blocks.PODZOL) || surface.is(Blocks.MYCELIUM)) {
                setQuiet(level, m.setY(target - 1), Blocks.DIRT.defaultBlockState());
            }
        }

        /**
         * Play test 2026-12-17: a lone dirt pillar stood in the slope by the north wall. Any column of the ring
         * that sticks up out of (or sinks into) the land around it is cut down (or filled up) to fit. Two
         * passes, so a pillar two blocks wide goes too. Logs what it fixed.
         */
        private void smoothBumps() {
            int fixed = 0;
            String example = "";
            for (int pass = 0; pass < 2; pass++) {
                for (int x = ringX0; x < ringX0 + ringW; x++) {
                    for (int z = ringZ0; z < ringZ0 + ringD; z++) {
                        if (inFootprint(x, z)) {
                            z = origin.getZ() + meta.sizeZ() - 1; // inside the town: jump to its far edge
                            continue;
                        }
                        int natural = naturalTop(level, x, z);
                        int fit = bumpFit(level, x, z, natural);
                        if (fit == natural) continue;
                        reshaped.add(BlockPos.asLong(x, 0, z));
                        reshapeColumn(x, z, natural, fit);
                        fixed++;
                        if (example.isEmpty()) example = " e.g. " + x + "," + z + " was " + natural + " now " + fit;
                    }
                }
            }
            if (fixed > 0) KingdomCore.LOGGER.info("TOWN_BLEND smoothed {} pillars and pits{}", fixed, example);
        }

        private boolean inFootprint(int x, int z) {
            return x >= origin.getX() && x < origin.getX() + meta.sizeX()
                    && z >= origin.getZ() && z < origin.getZ() + meta.sizeZ();
        }

        /**
         * Second pass over the land right next to the walls, after the tiles are in. Terrain next to the
         * town can still change after the first pass (chunks around it finishing generation, trees we cut),
         * so the strip that must meet the town's ground is shaped again. Logs what it had to fix.
         */
        private void reblendEdges() {
            int x0 = origin.getX() - EDGE_PASS, z0 = origin.getZ() - EDGE_PASS;
            int x1 = origin.getX() + meta.sizeX() - 1 + EDGE_PASS, z1 = origin.getZ() + meta.sizeZ() - 1 + EDGE_PASS;
            int fixed = 0;
            String example = "";
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    if (x > x0 + EDGE_PASS - 1 && x < x1 - EDGE_PASS + 1 && z > z0 + EDGE_PASS - 1 && z < z1 - EDGE_PASS + 1) {
                        z = z1 - EDGE_PASS; // inside the town: jump to its far edge
                        continue;
                    }
                    int before = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                    if (blendColumn(x, z)) {
                        fixed++;
                        if (example.isEmpty()) example = " e.g. " + x + "," + z + " was " + before + " now "
                                + (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1);
                    }
                }
            }
            if (fixed > 0) KingdomCore.LOGGER.info("TOWN_BLEND second pass reshaped {} edge columns{}", fixed, example);
        }

        /** Returns true when finished. */
        boolean step(long deadline) {
            int cols = meta.sizeX() * meta.sizeZ();
            if (phase == 0 && column == 0 && !startCleared) {
                // animals from an old town or the wild would be buried by the new one and drop their loot
                clearOldEntities();
                startCleared = true;
            }
            while (phase == 0 && System.nanoTime() < deadline) {
                if (column >= cols) {
                    phase = 1;
                    column = 0;
                    break;
                }
                clearColumn(origin.getX() + column % meta.sizeX(), origin.getZ() + column / meta.sizeX());
                column++;
            }
            while (phase == 1 && System.nanoTime() < deadline) {
                if (column >= ringW * ringD) {
                    phase = 2;
                    break;
                }
                blendColumn(ringX0 + column % ringW, ringZ0 + column / ringW);
                column++;
            }
            while (phase == 2 && System.nanoTime() < deadline) {
                if (tileIndex >= meta.tiles().size()) {
                    phase = 3;
                    break;
                }
                placeTile(level, meta, meta.tiles().get(tileIndex), origin);
                tileIndex++;
            }
            // the slow land work runs one step per tick so the server keeps answering players
            if (phase == 3) {
                reblendEdges();
                smoothBumps();
                phase = 4;
                return false;
            }
            if (phase == 4) {
                // tree tops we cut the trunks out from under, left hanging over the slope
                java.util.List<String> examples = new java.util.ArrayList<>();
                TownLand.floatingTrees(level, origin.getX() - BLEND - 8, origin.getZ() - BLEND - 8,
                        origin.getX() + meta.sizeX() + BLEND + 8, origin.getZ() + meta.sizeZ() + BLEND + 8,
                        footprint(meta, origin), true, examples);
                phase = 5;
                return false;
            }
            if (phase == 5) {
                TownLand.dress(level, origin, meta.sizeX(), meta.sizeZ(), reshaped, BLEND);
                phase = 6;
                return false;
            }
            if (phase == 6) {
                droppedWhileBuilding = clearOldEntities();
                int gen = TownMobs.newGeneration(level);
                for (int i = 0; i < meta.mobs().size(); i++) TownMobs.spawn(level, origin, meta.mobs().get(i), i, gen);
                BlockPos spawn = origin.offset(meta.spawn());
                level.setDefaultSpawnPos(spawn, 180f);
                for (String spot : meta.npcs().keySet()) {
                    NpcManager.Role role = TownNpcSpots.roleForSpot(spot);
                    if (role != null) spawnNpc(spot, role);
                }
                if (!meta.npcs().containsKey("quest_board")) spawnNpc("market_trader", NpcManager.Role.QUEST_BOARD, 4, 0);
                if (!meta.npcs().containsKey("stablemaster") && meta.npcs().containsKey("gate_guard")) {
                    BlockPos p = TownNpcSpots.standable(level, origin.offset(meta.npcs().get("gate_guard"))
                            .offset(TownNpcSpots.STABLE_DX, 0, TownNpcSpots.STABLE_DZ));
                    NpcManager.spawn(level, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, NpcManager.Role.STABLEMASTER);
                }
                TownLabels.place(level, meta, origin);
                SWEEPS.add(new Sweep(level, area(BLEND + 8), level.getGameTime() + 20 * 60 * 5));
                outskirts = OutskirtsBuilder.steps(level, meta, origin, OutskirtsBuilder.load(level.getServer()), outskirtsBuilt);
                phase = 7;
                return false;
            }
            if (phase == 7) {
                // roads, signposts and the farmstead, lumber camp and quarry yard: one piece per tick
                if (outskirtsStep < outskirts.size()) {
                    outskirts.get(outskirtsStep++).run();
                    return false;
                }
                return true;
            }
            return false;
        }
    }

    /** Builds the whole town right now (boot check): same steps as the in-game build, no tick budget. Returns items dropped while building. */
    public static int buildNow(ServerLevel level, Meta meta, BlockPos origin) {
        Job j = new Job(level, meta, origin, null);
        while (!j.step(Long.MAX_VALUE)) {
            // runs every phase to the end
        }
        return j.droppedWhileBuilding;
    }

    /** Dropped items in and around a placed town right now (boot check). */
    public static int itemsAround(ServerLevel level, Meta meta, BlockPos origin) {
        AABB box = new AABB(origin.getX() - BLEND - 8, origin.getY() - MAX_FOUNDATION, origin.getZ() - BLEND - 8,
                origin.getX() + meta.sizeX() + BLEND + 8, origin.getY() + meta.height() + CLEAR_ABOVE + 64,
                origin.getZ() + meta.sizeZ() + BLEND + 8);
        return level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box).size();
    }
}
