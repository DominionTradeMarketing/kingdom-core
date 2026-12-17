package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.HallLayout;
import com.dominiontrademarketing.kingdomcore.rules.HallRoom;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;

/**
 * The dungeon raid part of a boss dungeon (person 2026-12-17: "fight these enemies before you get to the Naga's room").
 * Before the boss arena come a few halls built from the arena's theme. Walking into a hall wakes its enemies and closes
 * nothing behind you; the gate ahead (iron bars) opens once every enemy in the hall is down. Clearing a hall heals
 * everyone, pays a few coins and moves the comeback point forward. The boss sleeps until someone walks into the arena;
 * then the arena closes and anyone still behind is pulled in.
 * <p>
 * References: the "five room dungeon" pacing (entrance guardian, build-up, a big fight, the climax, the reward),
 * MMO trash packs that teach the theme before the boss, and Hypixel-style rooms whose doors open when cleared.
 */
final class DungeonHalls {
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final int WALL_HEIGHT = 7;
    /** Everything the halls can take up, cleared before every build since slots are shared between dungeons. */
    private static final int CLEAR_HALF = HallLayout.HALF + 3;
    /** Up to the highest invisible wall any theme uses (the Ur-Ghast's tower). */
    private static final int CLEAR_HEIGHT = 66;
    private static final ResourceLocation GUARDIAN_HEALTH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "hall_guardian");
    /** Enemies left in a hall when they start to glow, so nobody hunts for the last one. */
    private static final int GLOW_AT = 3;

    final DungeonDefinition def;
    final HallLayout layout;
    final BlockPos c;
    private final String token;
    /** The hall being fought (or next to fight). halls() when every hall is cleared. */
    int current;
    /** True while the current hall's enemies are up. */
    boolean active;
    boolean bossAwake;
    /** The current hall's enemies. Kept as references so a check works even where nobody has the chunk loaded. */
    private final Map<UUID, Mob> mobs = new HashMap<>();
    private int total;
    private final ServerBossEvent bar;
    private final RandomSource random;

    DungeonHalls(DungeonDefinition def, BlockPos center, String token) {
        this.def = def;
        this.layout = new HallLayout(def.arenaRadius(), def.halls().size());
        this.c = center;
        this.token = token;
        this.random = RandomSource.create(center.asLong() ^ token.hashCode());
        this.bar = new ServerBossEvent(Component.literal(def.name()), BossEvent.BossBarColor.GREEN, BossEvent.BossBarOverlay.PROGRESS);
    }

    HallRoom room(int i) {
        return def.halls().get(i);
    }

    boolean allCleared() {
        return current >= layout.halls();
    }

    /** Space the halls, corridor and entry room take up (for clearing entities). */
    static AABB bounds(BlockPos center, int radius) {
        HallLayout max = new HallLayout(radius, 5);
        return new AABB(center.getX() - CLEAR_HALF, ArenaBuilder.FLOOR_Y - 4, center.getZ() + radius - 2,
                center.getX() + CLEAR_HALF + 1, ArenaBuilder.FLOOR_Y + CLEAR_HEIGHT, center.getZ() + max.backWall() + 2);
    }

    // ================================================================ building

    /** Removes any halls left from an earlier run in this slot (any dungeon). Call before building the arena. */
    static void clearSlot(ServerLevel level, BlockPos center) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        // From the smallest arena's edge to the back of the biggest halls.
        int from = 8 - 2;
        int to = new HallLayout(60, 5).backWall() + 2;
        for (int dz = from; dz <= to; dz++) {
            for (int dx = -CLEAR_HALF; dx <= CLEAR_HALF; dx++) {
                for (int y = ArenaBuilder.FLOOR_Y - 4; y < ArenaBuilder.FLOOR_Y + CLEAR_HEIGHT; y++) {
                    p.set(center.getX() + dx, y, center.getZ() + dz);
                    if (!level.getBlockState(p).isAir()) level.setBlock(p, air, FLAGS);
                }
            }
        }
    }

    /** Builds the corridor, the halls and the entry room for this dungeon. Call after the arena is built. */
    void build(ServerLevel level) {
        new Builder(level).build();
    }

    private final class Builder {
        final ServerLevel level;
        final ArenaTheme t;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        final BlockState barrier = Blocks.BARRIER.defaultBlockState();

        Builder(ServerLevel level) {
            this.level = level;
            this.t = ArenaTheme.get(def.theme());
        }

        void set(int dx, int y, int dz, BlockState state) {
            level.setBlock(pos.set(c.getX() + dx, y, c.getZ() + dz), state, FLAGS);
        }

        BlockState get(int dx, int y, int dz) {
            return level.getBlockState(pos.set(c.getX() + dx, y, c.getZ() + dz));
        }

        BlockState pick(BlockState[] states) {
            return states[random.nextInt(states.length)];
        }

        void build() {
            corridor();
            for (int i = 0; i < layout.halls(); i++) hall(i);
            entry();
            for (int i = 0; i < layout.halls(); i++) seal(level, i, true);
            setArenaGap(level, true);
        }

        void floor(int dx, int dz, BlockState top) {
            set(dx, ArenaBuilder.FLOOR_Y - 1, dz, top);
            set(dx, ArenaBuilder.FLOOR_Y - 2, dz, t.under);
            set(dx, ArenaBuilder.FLOOR_Y - 3, dz, t.base);
        }

        /** A wall column: theme wall blocks, a ragged top, then an invisible wall up to the arena's barrier height. */
        void wall(int dx, int dz, int height) {
            for (int y = 0; y < height; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, pick(t.wall));
            int top = height;
            if (t.edgeTop != null && random.nextInt(4) == 0) set(dx, ArenaBuilder.FLOOR_Y + top++, dz, t.edgeTop);
            for (int y = top; y < t.barrierHeight; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, barrier);
            set(dx, ArenaBuilder.FLOOR_Y - 1, dz, t.base);
            set(dx, ArenaBuilder.FLOOR_Y - 2, dz, t.base);
            set(dx, ArenaBuilder.FLOOR_Y - 3, dz, t.base);
        }

        /** From the arena's south edge to the boss door: a narrow walled path through the scenery. */
        void corridor() {
            int r = layout.arenaRadius();
            int door = layout.bossDoorZ();
            for (int dz = r - 2; dz < door; dz++) {
                for (int dx = -HallLayout.CORRIDOR_HALF - 1; dx <= HallLayout.CORRIDOR_HALF + 1; dx++) {
                    boolean side = Math.abs(dx) == HallLayout.CORRIDOR_HALF + 1;
                    if (dx * dx + dz * dz <= r * r) continue; // the arena floor stays as it is
                    if (side) {
                        // Only past the arena's edge ring: inside it the ring itself is the wall.
                        if (dx * dx + dz * dz > (r + 3) * (r + 3)) {
                            for (int y = 0; y < CLEAR_HEIGHT; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, Blocks.AIR.defaultBlockState());
                            wall(dx, dz, 5);
                        }
                        continue;
                    }
                    for (int y = 0; y < CLEAR_HEIGHT; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, Blocks.AIR.defaultBlockState());
                    floor(dx, dz, dx == 0 || random.nextInt(4) != 0 ? pick(t.path) : pick(t.top));
                }
            }
            // Lights along the corridor walls.
            for (int dz = r + 6; dz < door; dz += 5) {
                set(-HallLayout.CORRIDOR_HALF, ArenaBuilder.FLOOR_Y, dz, t.light);
                set(HallLayout.CORRIDOR_HALF, ArenaBuilder.FLOOR_Y, dz, t.light);
            }
        }

        void hall(int i) {
            int north = layout.northWall(i);
            int south = layout.southWall(i);
            HallRoom room = room(i);
            int half = HallLayout.HALF;
            // Floor: worn paving with the theme's ground showing through.
            for (int dz = north + 1; dz < south; dz++) {
                for (int dx = -half; dx <= half; dx++) {
                    for (int y = 0; y < CLEAR_HEIGHT; y++) {
                        if (!get(dx, ArenaBuilder.FLOOR_Y + y, dz).isAir()) set(dx, ArenaBuilder.FLOOR_Y + y, dz, Blocks.AIR.defaultBlockState());
                    }
                    floor(dx, dz, Math.abs(dx) <= 1 || random.nextInt(100) < 55 ? pick(t.path) : pick(t.top));
                }
            }
            // Side walls and the two cross walls (shared with the neighbours) with their doorways.
            for (int dz = north; dz <= south; dz++) {
                wall(-half - 1, dz, WALL_HEIGHT);
                wall(half + 1, dz, WALL_HEIGHT);
            }
            crossWall(north, half);
            crossWall(south, half);

            if (room.hasGuardian()) {
                // A round plaza in the middle where the guardian stands.
                int mid = layout.middle(i);
                for (int dx = -5; dx <= 5; dx++) {
                    for (int dz = -5; dz <= 5; dz++) {
                        double d = Math.sqrt(dx * dx + dz * dz);
                        if (d <= 5) set(dx, ArenaBuilder.FLOOR_Y - 1, mid + dz, d >= 4.2 ? t.plazaEdge : pick(t.plaza));
                    }
                }
            }
            // Two rows of pillars, lights at their feet, so archers and melee have something to fight around.
            for (int dz = north + 5; dz <= south - 4; dz += 7) {
                for (int side = -1; side <= 1; side += 2) pillar(side * 6, dz);
            }
            // Torches on the side walls.
            if (t.wallLight != null) {
                for (int dz = north + 3; dz < south; dz += 6) {
                    wallLight(-half, dz, Direction.EAST);
                    wallLight(half, dz, Direction.WEST);
                }
            }
            // Bushes in the corners of every other hall, and a little growth on the floor.
            if (t.bush != null && i % 2 == 1) {
                bush(-half + 1, north + 2);
                bush(half - 1, south - 2);
            }
            plants(north + 1, south - 1, half);
        }

        void crossWall(int dz, int half) {
            for (int dx = -half - 1; dx <= half + 1; dx++) {
                if (Math.abs(dx) <= 1) {
                    // Doorway: open below, the wall carries on above it.
                    for (int y = 0; y < HallLayout.DOOR_HEIGHT; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, Blocks.AIR.defaultBlockState());
                    for (int y = HallLayout.DOOR_HEIGHT; y < WALL_HEIGHT; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, pick(t.wall));
                    for (int y = WALL_HEIGHT; y < t.barrierHeight; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, barrier);
                    floor(dx, dz, t.plazaEdge);
                } else {
                    wall(dx, dz, WALL_HEIGHT);
                }
            }
            // A lamp each side of the doorway, on both faces.
            set(-2, ArenaBuilder.FLOOR_Y + HallLayout.DOOR_HEIGHT - 1, dz, t.pillarBase);
            set(2, ArenaBuilder.FLOOR_Y + HallLayout.DOOR_HEIGHT - 1, dz, t.pillarBase);
        }

        void pillar(int dx, int dz) {
            for (int bx = -1; bx <= 1; bx++) {
                for (int bz = -1; bz <= 1; bz++) set(dx + bx, ArenaBuilder.FLOOR_Y - 1, dz + bz, t.pillarBase);
            }
            boolean broken = random.nextInt(4) == 0;
            int height = broken ? 2 + random.nextInt(2) : 5;
            for (int y = 0; y < height; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, random.nextInt(4) == 0 ? t.pillarAlt : t.pillar);
            if (!broken && t.pillarHead != null) {
                BlockState head = t.pillarHead.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                        ? t.pillarHead.setValue(BlockStateProperties.HORIZONTAL_FACING, dx < 0 ? Direction.EAST : Direction.WEST)
                        : t.pillarHead;
                set(dx, ArenaBuilder.FLOOR_Y + height, dz, head);
            }
            set(dx + (dx < 0 ? 1 : -1), ArenaBuilder.FLOOR_Y, dz, t.light);
        }

        void wallLight(int dx, int dz, Direction facing) {
            BlockState s = t.wallLight;
            if (s.hasProperty(BlockStateProperties.FACING)) s = s.setValue(BlockStateProperties.FACING, facing);
            else if (s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) s = s.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            pos.set(c.getX() + dx, ArenaBuilder.FLOOR_Y + 3, c.getZ() + dz);
            if (s.canSurvive(level, pos)) level.setBlock(pos, s, FLAGS);
        }

        void bush(int dx, int dz) {
            for (int bx = -1; bx <= 1; bx++) {
                for (int bz = -1; bz <= 1; bz++) {
                    for (int y = 0; y < 2; y++) {
                        if (y == 1 && (bx != 0 && bz != 0)) continue;
                        if (Math.abs(dx + bx) > HallLayout.HALF || get(dx + bx, ArenaBuilder.FLOOR_Y + y, dz + bz).isAir() == false) continue;
                        set(dx + bx, ArenaBuilder.FLOOR_Y + y, dz + bz, t.bush);
                    }
                }
            }
        }

        void plants(int fromZ, int toZ, int half) {
            if (t.plants.length == 0) return;
            for (int dz = fromZ; dz <= toZ; dz++) {
                for (int dx = -half; dx <= half; dx++) {
                    if (Math.abs(dx) <= 1 || random.nextInt(100) >= 12) continue;
                    if (!get(dx, ArenaBuilder.FLOOR_Y, dz).isAir()) continue;
                    BlockState plant = pick(t.plants);
                    if (plant.is(Blocks.COBWEB)) continue; // webs in a fight are no fun
                    pos.set(c.getX() + dx, ArenaBuilder.FLOOR_Y, c.getZ() + dz);
                    if (plant.canSurvive(level, pos)) level.setBlock(pos, plant, FLAGS);
                }
            }
        }

        /** The small room where the party arrives, with the way into the first hall ahead. */
        void entry() {
            int from = layout.southWall(0) + 1;
            int back = layout.backWall();
            int half = HallLayout.ENTRY_HALF;
            for (int dz = from; dz < back; dz++) {
                for (int dx = -half; dx <= half; dx++) {
                    for (int y = 0; y < CLEAR_HEIGHT; y++) set(dx, ArenaBuilder.FLOOR_Y + y, dz, Blocks.AIR.defaultBlockState());
                    double d = Math.sqrt(dx * dx + Math.pow(dz - (from + back) / 2.0, 2));
                    floor(dx, dz, d < 3 ? pick(t.plaza) : pick(t.path));
                }
                wall(-half - 1, dz, 5);
                wall(half + 1, dz, 5);
            }
            for (int dx = -half - 1; dx <= half + 1; dx++) wall(dx, back, 5);
            set(-half, ArenaBuilder.FLOOR_Y, from + 1, t.light);
            set(half, ArenaBuilder.FLOOR_Y, from + 1, t.light);
            set(-half, ArenaBuilder.FLOOR_Y, back - 1, t.light);
            set(half, ArenaBuilder.FLOOR_Y, back - 1, t.light);
        }
    }

    // ================================================================ gates

    /** Closes (iron bars) or opens the exit doorway of hall {@code i}. */
    void seal(ServerLevel level, int i, boolean closed) {
        int dz = layout.northWall(i);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int y = 0; y < HallLayout.DOOR_HEIGHT; y++) {
                pos.set(c.getX() + dx, ArenaBuilder.FLOOR_Y + y, c.getZ() + dz);
                BlockState s = closed ? Blocks.IRON_BARS.defaultBlockState().setValue(IronBarsBlock.EAST, true).setValue(IronBarsBlock.WEST, true)
                        : Blocks.AIR.defaultBlockState();
                level.setBlock(pos, s, FLAGS);
            }
        }
        if (!closed) {
            double x = c.getX() + 0.5;
            double z = c.getZ() + dz + 0.5;
            level.sendParticles(ParticleTypes.CLOUD, x, ArenaBuilder.FLOOR_Y + 1.5, z, 30, 1.2, 1.0, 0.2, 0.02);
            level.playSound(null, x, ArenaBuilder.FLOOR_Y + 1, z, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.2f, 0.7f);
        }
    }

    /**
     * Opens or closes the arena's south edge where the corridor meets it. Open while the party fights the halls,
     * closed (edge wall and invisible wall) as soon as the boss wakes.
     */
    void setArenaGap(ServerLevel level, boolean open) {
        ArenaTheme t = ArenaTheme.get(def.theme());
        int r = layout.arenaRadius();
        int r2 = r * r;
        int edge = (r + 2) * (r + 2);
        int outer = (r + 3) * (r + 3);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -HallLayout.CORRIDOR_HALF; dx <= HallLayout.CORRIDOR_HALF; dx++) {
            for (int dz = r - 2; dz <= r + 4; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= r2 || d2 > outer) continue;
                for (int y = 0; y < Math.max(t.barrierHeight, 30); y++) {
                    BlockState s;
                    if (open) s = Blocks.AIR.defaultBlockState();
                    else if (d2 <= edge) s = y < t.edgeHeight ? t.edge : Blocks.AIR.defaultBlockState();
                    else s = y < t.barrierHeight ? Blocks.BARRIER.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    level.setBlock(pos.set(c.getX() + dx, ArenaBuilder.FLOOR_Y + y, c.getZ() + dz), s, FLAGS);
                }
            }
        }
    }

    // ================================================================ the fight

    /**
     * Every second while the halls are being fought.
     * @param fighters the run's fighters (alive, not spirits) who are in the dungeon
     * @param watchers everyone in the run who is in the dungeon (fighters and spirits), who see the hall's bar
     * @return true when someone has stepped into the arena and the boss should wake
     */
    boolean tick(ServerLevel level, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers) {
        syncBar(watchers);
        if (active) {
            mobs.entrySet().removeIf(entry -> gone(level, entry));
            leash(level);
            int left = mobs.size();
            bar.setName(Component.literal(room(current).name() + ": " + left + (left == 1 ? " enemy" : " enemies") + " left"));
            bar.setProgress(total == 0 ? 0f : Math.max(0f, Math.min(1f, left / (float) total)));
            if (left > 0 && left <= GLOW_AT) {
                for (Mob m : mobs.values()) if (!m.hasGlowingTag()) m.setGlowingTag(true);
            }
            if (left == 0) cleared(level, fighters, watchers);
            return false;
        }
        if (!allCleared()) {
            for (ServerPlayer p : fighters) {
                if (layout.triggers(current, p.getX() - c.getX() - 0.5, p.getZ() - c.getZ() - 0.5)) {
                    startHall(level, fighters, watchers);
                    break;
                }
            }
            return false;
        }
        for (ServerPlayer p : fighters) {
            if (layout.inArena(p.getX() - c.getX() - 0.5, p.getZ() - c.getZ() - 0.5)) return true;
        }
        return false;
    }

    /** True once a hall enemy is dead or discarded. One that was only unloaded with its chunk still counts. */
    private static boolean gone(ServerLevel level, Map.Entry<UUID, Mob> entry) {
        Entity now = level.getEntity(entry.getKey());
        if (now instanceof Mob m && m != entry.getValue()) entry.setValue(m); // reloaded from disk as a new object
        Mob m = entry.getValue();
        if (m.isRemoved()) {
            Entity.RemovalReason why = m.getRemovalReason();
            return why == null || why.shouldDestroy();
        }
        return !m.isAlive();
    }

    private void syncBar(Collection<ServerPlayer> watchers) {
        boolean show = active;
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) {
            if (!show || !watchers.contains(p)) bar.removePlayer(p);
        }
        if (show) for (ServerPlayer p : watchers) bar.addPlayer(p);
    }

    /** Wakes the current hall: its enemies appear in the far half and come for the party. */
    void startHall(ServerLevel level, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers) {
        HallRoom room = room(current);
        int players = Math.max(1, fighters.size());
        List<String> list = room.spawnList(players);
        mobs.clear();
        int north = layout.northWall(current);
        int i = 0;
        if (room.hasGuardian()) {
            Mob g = spawn(level, room.guardian(), 0, layout.middle(current) - 3);
            if (g != null) {
                AttributeInstance health = g.getAttribute(Attributes.MAX_HEALTH);
                if (health != null) {
                    health.addOrReplacePermanentModifier(new AttributeModifier(GUARDIAN_HEALTH, room.guardianHealthFor(players) - 1,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                    g.setHealth(g.getMaxHealth());
                }
                if (!room.guardianName().isEmpty()) {
                    g.setCustomName(Component.literal(room.guardianName()).withStyle(ChatFormatting.GOLD));
                    g.setCustomNameVisible(true);
                }
                g.setGlowingTag(true);
                mobs.put(g.getUUID(), g);
            }
        }
        for (String id : list) {
            // Spread through the northern half of the hall, away from the doorway the party comes in by.
            int dx = (i % 5 - 2) * 3 + random.nextInt(3) - 1;
            int dz = north + 3 + (i / 5) * 3 + random.nextInt(3);
            Mob m = spawn(level, id, dx, dz);
            if (m != null) mobs.put(m.getUUID(), m);
            i++;
        }
        total = mobs.size();
        active = true;
        for (Mob m : mobs.values()) {
            ServerPlayer target = nearest(m, fighters);
            if (target != null) m.setTarget(target);
        }
        for (ServerPlayer p : watchers) {
            title(p, Component.literal(room.name()).withStyle(ChatFormatting.GOLD),
                    Component.literal("Hall " + (current + 1) + " of " + layout.halls()).withStyle(ChatFormatting.GRAY));
            p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.5f, 1.2f);
        }
        if (total == 0) KingdomCore.LOGGER.error("Dungeon {}: hall {} spawned no enemies", def.id(), room.name());
        syncBar(watchers);
    }

    @Nullable
    private Mob spawn(ServerLevel level, String id, int dx, int dz) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type == null) {
            KingdomCore.LOGGER.error("Dungeon {}: unknown hall enemy {}", def.id(), id);
            return null;
        }
        Entity e = type.create(level);
        if (!(e instanceof Mob mob)) {
            if (e != null) e.discard();
            KingdomCore.LOGGER.error("Dungeon {}: hall enemy {} isn't a mob", def.id(), id);
            return null;
        }
        // Find open floor near the wanted spot (pillars and bushes are in the way sometimes).
        BlockPos at = null;
        for (int tries = 0; tries < 12 && at == null; tries++) {
            int x = Math.max(-HallLayout.HALF + 1, Math.min(HallLayout.HALF - 1, dx + (tries == 0 ? 0 : random.nextInt(5) - 2)));
            int z = dz + (tries == 0 ? 0 : random.nextInt(5) - 2);
            BlockPos p = new BlockPos(c.getX() + x, ArenaBuilder.FLOOR_Y, c.getZ() + z);
            if (level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                    && !level.getBlockState(p.below()).isAir()) at = p;
        }
        if (at == null) at = new BlockPos(c.getX(), ArenaBuilder.FLOOR_Y, c.getZ() + dz);
        mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f); // yaw 0 faces south, toward the party
        EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null);
        mob.setPersistenceRequired();
        mob.addTag(DungeonManager.RUN_TAG);
        mob.addTag(DungeonManager.TOKEN_PREFIX + token);
        mob.restrictTo(new BlockPos(c.getX(), ArenaBuilder.FLOOR_Y, c.getZ() + layout.middle(current)), HallLayout.HALL_LENGTH / 2 + 2);
        if (!level.addFreshEntity(mob)) return null;
        return mob;
    }

    /** Hall enemies that wander off (out of the halls, or into the arena) are put back in their hall. */
    private void leash(ServerLevel level) {
        for (Mob e : mobs.values()) {
            if (e.isRemoved()) continue;
            double x = e.getX() - c.getX() - 0.5;
            double z = e.getZ() - c.getZ() - 0.5;
            int at = layout.hallAt(x, z);
            if (at == HallLayout.OUTSIDE || at == HallLayout.CORRIDOR || e.getY() < ArenaBuilder.FLOOR_Y - 3 || e.getY() > ArenaBuilder.FLOOR_Y + 16) {
                e.teleportTo(c.getX() + 0.5, ArenaBuilder.FLOOR_Y, c.getZ() + layout.middle(current) + 0.5);
            }
        }
    }

    @Nullable
    private static ServerPlayer nearest(Entity from, Collection<ServerPlayer> players) {
        ServerPlayer best = null;
        double bestD = Double.MAX_VALUE;
        for (ServerPlayer p : players) {
            double d = p.distanceToSqr(from);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    /** Every enemy in the hall is down: open the way on, heal everyone, pay out, maybe leave supplies. */
    private void cleared(ServerLevel level, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers) {
        HallRoom room = room(current);
        active = false;
        seal(level, current, false);
        boolean last = current == layout.halls() - 1;
        if (room.supplies()) supplies(level, Math.max(1, fighters.size()));
        for (ServerPlayer p : watchers) {
            title(p, Component.literal(room.name() + " cleared").withStyle(ChatFormatting.GREEN),
                    Component.literal(last ? "The way to the " + def.name() + " is open" : "The gate opens").withStyle(ChatFormatting.GRAY));
            p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.1f);
        }
        for (ServerPlayer p : fighters) {
            p.setHealth(p.getMaxHealth());
            p.getFoodData().eat(6, 0.6f);
            p.removeEffect(MobEffects.POISON);
            p.removeEffect(MobEffects.WITHER);
            if (room.coinReward() > 0) Coins.give(p, room.coinReward(), room.name() + " cleared");
            if (room.supplies()) p.sendSystemMessage(Chat.info("A supply chest was left in the middle of the hall. Take what you need."));
        }
        current++;
        bar.removeAllPlayers();
        if (last) {
            for (ServerPlayer p : watchers) {
                p.sendSystemMessage(Component.literal("Every hall is clear. Walk into the arena when your party is ready: the "
                        + def.name() + " wakes as soon as someone steps in, and everyone else is pulled in with you.").withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
    }

    /** A chest in the middle of the hall: a healing potion, food and arrows for each fighter. */
    private void supplies(ServerLevel level, int players) {
        BlockPos at = new BlockPos(c.getX(), ArenaBuilder.FLOOR_Y, c.getZ() + layout.middle(current));
        level.setBlock(at, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        if (!(level.getBlockEntity(at) instanceof ChestBlockEntity chest)) return;
        int slot = 0;
        for (int i = 0; i < players && slot + 3 <= chest.getContainerSize(); i++) {
            chest.setItem(slot++, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
            chest.setItem(slot++, new ItemStack(Items.COOKED_BEEF, 4));
            chest.setItem(slot++, new ItemStack(Items.ARROW, 16));
        }
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 20, 0.6, 0.6, 0.6, 0.05);
    }

    static void title(ServerPlayer p, Component title, Component subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(8, 50, 12));
        p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        p.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    /** The boss wakes: close the arena behind the party. */
    void wake(ServerLevel level) {
        bossAwake = true;
        active = false;
        bar.removeAllPlayers();
        setArenaGap(level, false);
    }

    // ================================================================ spots

    /** Where player {@code i} of {@code count} arrives: the entry room, facing north. */
    double[] start(int i, int count) {
        double x = (i - (count - 1) / 2.0) * 1.5;
        return new double[] {c.getX() + 0.5 + Math.max(-3, Math.min(3, x)), c.getZ() + 0.5 + layout.startZ()};
    }

    /** Where a fallen raider comes back before the boss wakes: just inside the hall being fought (or the boss door). */
    double[] comeback() {
        int z = allCleared() ? layout.bossDoorZ() - 2 : layout.checkpointZ(current);
        return new double[] {c.getX() + 0.5, c.getZ() + 0.5 + z};
    }

    /** True when a spot is somewhere a raider (or a watching spirit) may be. */
    boolean inside(double x, double z) {
        return layout.inside(x - c.getX() - 0.5, z - c.getZ() - 0.5);
    }

    // ================================================================ admin and cleanup

    /**
     * For admins and the play test: wakes the next hall if nobody has yet (and moves the caller to its entrance),
     * otherwise clears the hall being fought. With {@code all}, clears every hall and moves the caller into the arena.
     */
    Component skip(ServerLevel level, ServerPlayer caller, Collection<ServerPlayer> fighters, Collection<ServerPlayer> watchers, boolean all) {
        if (bossAwake) return Chat.info("The " + def.name() + " is already awake.");
        if (all) {
            while (!allCleared()) {
                if (!active) startHall(level, fighters, watchers);
                killHall(level);
                cleared(level, fighters, watchers);
            }
            caller.teleportTo(level, c.getX() + 0.5, ArenaBuilder.FLOOR_Y, c.getZ() + 0.5 + layout.arenaRadius() - 4, 180f, 0f);
            return Chat.info("Skipped every hall. Into the arena.");
        }
        if (allCleared()) return Chat.info("Every hall is already clear. Walk into the arena.");
        if (!active) {
            int hall = current;
            caller.teleportTo(level, c.getX() + 0.5, ArenaBuilder.FLOOR_Y, c.getZ() + 0.5 + layout.checkpointZ(hall), 180f, 0f);
            startHall(level, fighters, watchers);
            return Chat.info("Woke hall " + (hall + 1) + ": " + room(hall).name() + ".");
        }
        String name = room(current).name();
        killHall(level);
        cleared(level, fighters, watchers);
        return Chat.info("Cleared " + name + ".");
    }

    void killHall(ServerLevel level) {
        for (Mob m : mobs.values()) m.discard();
        mobs.clear();
    }

    /** The run is over: take the bar off everyone. The arena clean-up removes the enemies. */
    void end() {
        bar.removeAllPlayers();
        mobs.clear();
    }

    /** How many hall enemies are up right now (for checks). */
    int enemiesUp(ServerLevel level) {
        int n = 0;
        for (Mob m : mobs.values()) if (m.isAlive()) n++;
        return n;
    }

    /** The current hall's enemies that are up (for checks). */
    List<Mob> mobsUp() {
        return mobs.values().stream().filter(Mob::isAlive).toList();
    }

    /** True when hall {@code i}'s exit is closed with bars (for checks). */
    boolean sealed(ServerLevel level, int i) {
        return level.getBlockState(new BlockPos(c.getX(), ArenaBuilder.FLOOR_Y + 1, c.getZ() + layout.northWall(i))).is(Blocks.IRON_BARS);
    }

    /** True when the arena's south edge is open to the corridor (for checks). */
    boolean gapOpen(ServerLevel level) {
        int z = layout.arenaRadius() + 3;
        return level.getBlockState(new BlockPos(c.getX(), ArenaBuilder.FLOOR_Y + 1, c.getZ() + z)).isAir()
                && level.getBlockState(new BlockPos(c.getX(), ArenaBuilder.FLOOR_Y + 1, c.getZ() + z - 1)).isAir();
    }

    /** Short status for /kingdom dungeon (admins) and checks. */
    String status(ServerLevel level) {
        if (bossAwake) return "boss awake";
        if (allCleared()) return "halls clear, boss asleep";
        return "hall " + (current + 1) + "/" + layout.halls() + " " + room(current).name() + (active ? " (" + enemiesUp(level) + " up)" : " (waiting)");
    }

    /** Gives a short protection after coming back so a raider isn't hit the moment they land. */
    static void protect(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false, true));
    }
}
