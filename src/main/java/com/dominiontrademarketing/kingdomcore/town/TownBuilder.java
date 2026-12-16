package com.dominiontrademarketing.kingdomcore.town;

import java.io.Reader;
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
    private static final int CLEAR_ABOVE = 24;
    /** How deep to fill under the town where the ground dips. */
    private static final int MAX_FOUNDATION = 48;
    private static final long TICK_BUDGET_NANOS = 30_000_000L;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private static Job job;

    private TownBuilder() {}

    /** Parsed town.json. */
    public record Meta(int sizeX, int height, int sizeZ, int groundY, List<Tile> tiles,
                       Map<String, BlockPos> npcs, BlockPos spawn, List<MobSpot> mobs, Map<String, BlockPos> places) {}

    /** A townsperson, guard or animal to spawn once the town is placed. */
    public record MobSpot(String type, BlockPos pos, String name) {}

    public record Tile(String name, int x, int z) {}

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
                    mobs.add(new MobSpot(m.get("type").getAsString(), pos(m.getAsJsonArray("pos")),
                            m.has("name") ? m.get("name").getAsString() : null));
                }
            }
            return new Meta(size.get(0).getAsInt(), size.get(1).getAsInt(), size.get(2).getAsInt(),
                    o.get("ground_y").getAsInt(), tiles, npcs, pos(o.getAsJsonArray("spawn")), mobs, places);
        } catch (Exception e) {
            KingdomCore.LOGGER.error("Could not read town.json", e);
            return null;
        }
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
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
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
        if (job == null) return;
        try {
            if (job.step(System.nanoTime() + TICK_BUDGET_NANOS)) {
                BlockPos gate = job.origin.offset(job.meta.spawn());
                Component done = Chat.info("The town is built. World spawn is now at the main gate ("
                        + gate.getX() + " " + gate.getY() + " " + gate.getZ() + ").");
                job.source.sendSystemMessage(done);
                KingdomCore.LOGGER.info("Town build finished at {}", job.origin);
                job = null;
            }
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Town build failed", e);
            job.source.sendSystemMessage(Chat.error("Town build failed: " + e.getMessage()));
            job = null;
        }
    }

    public static void reset() {
        job = null;
    }

    /** Places one tile right away. Used by the CI boot check. */
    public static boolean placeTile(ServerLevel level, Meta meta, Tile t, BlockPos origin) {
        Optional<StructureTemplate> tpl = tile(level, t);
        if (tpl.isEmpty()) return false;
        BlockPos at = origin.offset(t.x(), 0, t.z());
        return tpl.get().placeInWorld(level, at, at, settings(), RandomSource.create(1216), FLAGS);
    }

    private static StructurePlaceSettings settings() {
        // Shapes (fence and pane connections) are already worked out by the generator.
        return new StructurePlaceSettings().setIgnoreEntities(true).setKnownShape(true);
    }

    private static final class Job {
        final ServerLevel level;
        final Meta meta;
        final BlockPos origin;
        final CommandSourceStack source;
        int phase;      // 0 clear + foundation, 1 tiles, 2 npcs + spawn
        int column;
        int tileIndex;

        Job(ServerLevel level, Meta meta, BlockPos origin, CommandSourceStack source) {
            this.level = level;
            this.meta = meta;
            this.origin = origin;
            this.source = source;
        }

        String progress() {
            int cols = meta.sizeX() * meta.sizeZ();
            return switch (phase) {
                case 0 -> "clearing " + (100 * column / cols) + "%";
                case 1 -> "placing " + tileIndex + "/" + meta.tiles().size();
                default -> "finishing";
            };
        }

        /** Re-placing the town: remove the old townsfolk, animals, NPCs and dropped items first. */
        private void clearOldEntities() {
            AABB box = new AABB(origin.getX(), origin.getY() - 8, origin.getZ(),
                    origin.getX() + meta.sizeX(), origin.getY() + meta.height() + CLEAR_ABOVE, origin.getZ() + meta.sizeZ());
            for (Entity e : level.getEntities((Entity) null, box, e -> !(e instanceof Player))) {
                e.discard();
            }
        }

        private void spawnMob(MobSpot m) {
            Optional<EntityType<?>> type = EntityType.byString(m.type());
            if (type.isEmpty()) return;
            Entity e = type.get().create(level);
            if (e == null) return;
            BlockPos p = origin.offset(m.pos());
            e.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
            if (e instanceof Mob mob) {
                mob.setPersistenceRequired();
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(p), MobSpawnType.STRUCTURE, null);
            }
            if (m.name() != null) {
                e.setCustomName(Component.literal(m.name()));
            }
            level.addFreshEntity(e);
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

        /** Returns true when finished. */
        boolean step(long deadline) {
            BlockState air = Blocks.AIR.defaultBlockState();
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            int cols = meta.sizeX() * meta.sizeZ();
            int top = origin.getY() + meta.height() + CLEAR_ABOVE;
            int ground = origin.getY() + meta.groundY();
            while (phase == 0 && System.nanoTime() < deadline) {
                if (column >= cols) {
                    phase = 1;
                    break;
                }
                int x = origin.getX() + column % meta.sizeX();
                int z = origin.getZ() + column / meta.sizeX();
                for (int y = ground + 1; y < top; y++) {
                    m.set(x, y, z);
                    if (!level.getBlockState(m).isAir()) level.setBlock(m, air, FLAGS);
                }
                // foundation: fill down to solid ground so nothing floats
                for (int y = origin.getY() - 1, n = 0; n < MAX_FOUNDATION; y--, n++) {
                    m.set(x, y, z);
                    BlockState s = level.getBlockState(m);
                    if (!s.isAir() && s.getFluidState().isEmpty() && s.isCollisionShapeFullBlock(level, m)) break;
                    level.setBlock(m, n < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState(), FLAGS);
                }
                column++;
            }
            while (phase == 1 && System.nanoTime() < deadline) {
                if (tileIndex >= meta.tiles().size()) {
                    phase = 2;
                    break;
                }
                placeTile(level, meta, meta.tiles().get(tileIndex), origin);
                tileIndex++;
            }
            if (phase == 2) {
                clearOldEntities();
                for (MobSpot spot : meta.mobs()) spawnMob(spot);
                BlockPos spawn = origin.offset(meta.spawn());
                level.setDefaultSpawnPos(spawn, 180f);
                for (String spot : meta.npcs().keySet()) {
                    NpcManager.Role role = TownNpcSpots.roleForSpot(spot);
                    if (role != null) spawnNpc(spot, role);
                }
                spawnNpc("market_trader", NpcManager.Role.QUEST_BOARD, 4, 0);
                return true;
            }
            return false;
        }
    }
}
