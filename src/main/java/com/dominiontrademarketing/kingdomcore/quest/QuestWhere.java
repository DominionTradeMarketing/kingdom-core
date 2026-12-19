package com.dominiontrademarketing.kingdomcore.quest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.ContractSettings;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.EnemyRings;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Where every quest objective is done, so the HUD can always point (play test 2026-12-18: "Its still not showing me
 * where to go for this quest", a companion quest with Twilight Forest redcaps and boss scales and no arrow).
 * <p>
 * Like WoW and FFXIV quest markers (every objective has a map area and an arrow) and Wynncraft's compass (always points
 * at the next spot): each objective gets one of
 * <ul>
 * <li>{@link Kind#GATE}: a boss, the arrow points at its gate;</li>
 * <li>{@link Kind#PREY}: a creature (or what it drops), the arrow points at the nearest one, else out to its ring, and
 * the hunt helper brings some near;</li>
 * <li>{@link Kind.NPC}: an item a town NPC sells, the arrow points at that NPC;</li>
 * <li>{@link Kind#BLOCK}: something mined or chopped, the arrow points at the nearest block of it.</li>
 * </ul>
 * Anything else has no guidance, and the boot check ({@link #problems()}) fails on it, so a quest file can't ship one.
 */
public final class QuestWhere {
    private QuestWhere() {}

    public enum Kind { GATE, PREY, NPC, BLOCK }

    /**
     * How an objective is guided: the kind, a short "Where:" line for the HUD and quest log, and the creature, shop NPC
     * or blocks the arrow uses.
     */
    public record Plan(Kind kind, String where, @Nullable EntityType<?> prey, @Nullable NpcManager.Role npc,
            @Nullable Predicate<BlockState> blocks) {}

    /** How far the block finder looks for ore, logs and the like. */
    public static final int BLOCK_RANGE = 48;
    /** Ticks a block search result is kept before looking again. */
    private static final long BLOCK_REFRESH = 40;

    /** Items that come from blocks that aren't the item itself (ores and such), with where to look. */
    private record Source(Predicate<BlockState> blocks, String where) {}

    private static final Map<Item, Source> SOURCES = new HashMap<>();

    private static void ore(String where, Block[] blocks, Item... items) {
        java.util.Set<Block> set = java.util.Set.of(blocks);
        for (Item item : items) SOURCES.put(item, new Source(s -> set.contains(s.getBlock()), where));
    }

    static {
        ore("Coal ore: cliffs and caves", new Block[] {Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE}, Items.COAL);
        ore("Iron ore: caves and cliffs (smelt it for ingots)", new Block[] {Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE},
                Items.RAW_IRON, Items.IRON_INGOT);
        ore("Copper ore: caves (smelt it for ingots)", new Block[] {Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE},
                Items.RAW_COPPER, Items.COPPER_INGOT);
        ore("Gold ore: deep caves (smelt it for ingots)", new Block[] {Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE},
                Items.RAW_GOLD, Items.GOLD_INGOT);
        ore("Redstone ore: deep caves", new Block[] {Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE}, Items.REDSTONE);
        ore("Lapis ore: deep caves", new Block[] {Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE}, Items.LAPIS_LAZULI);
        ore("Diamond ore: the deepest caves", new Block[] {Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE}, Items.DIAMOND);
        ore("Emerald ore: inside mountains", new Block[] {Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE}, Items.EMERALD);
        ore("On cave walls, deep underground", new Block[] {Blocks.GLOW_LICHEN}, Items.GLOW_LICHEN);
    }

    @Nullable
    static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return null;
        Item item = BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
        return item == Items.AIR ? null : item;
    }

    /** The town NPC whose shop sells this item, or null. */
    @Nullable
    static NpcManager.Role seller(String itemId) {
        for (ShopDefinition shop : Definitions.shops().values()) {
            NpcManager.Role role = NpcManager.Role.byId(shop.npc());
            if (role == null) continue;
            for (ShopDefinition.Entry e : shop.entries()) {
                if (e.item().equals(itemId) && e.potion().isEmpty()) return role;
            }
        }
        return null;
    }

    /** "600+ blocks from town, at night" for a creature with our spawn rules; animals live just outside town. */
    public static String creatureWhere(EntityType<?> type) {
        EnemySpawns.SpawnInfo info = EnemySpawns.info(type);
        if (info == null) return "Grassy lands outside town";
        String note = EnemySpawns.note(type);
        if (note != null) return EnemyRings.start(info.tier()) + "+ blocks from town, " + note;
        if (info.caves() && info.maxY() <= com.dominiontrademarketing.kingdomcore.rules.DepthLayers.Layer.DEEPROCK.top) {
            // the deep layers are one tier harder, so deep enemies live one ring closer to town (quest/QuestGuide)
            return EnemyRings.start(Math.max(1, info.tier() - 1)) + "+ blocks from town, " + info.depthHint();
        }
        if (info.caves() && info.maxY() != Integer.MAX_VALUE) return EnemyRings.start(info.tier()) + "+ blocks from town, " + info.depthHint();
        return EnemyRings.start(info.tier()) + "+ blocks from town" + (info.caves() ? ", in caves" : info.night() ? ", at night" : "");
    }

    /** True when the hunt helper can bring this creature to the player: our enemies, and plain animals. */
    public static boolean huntable(EntityType<?> type) {
        return EnemySpawns.info(type) != null || type.getCategory() == MobCategory.CREATURE;
    }

    /** How this objective is guided, or null when nothing can point at it (the boot check fails then). */
    @Nullable
    public static Plan plan(QuestDefinition.Objective o) {
        switch (o.type()) {
            case BOSS -> {
                DungeonDefinition d = Definitions.dungeons().get(o.target());
                return d == null ? null : new Plan(Kind.GATE, "The " + d.name() + "'s gate (follow the arrow)", null, null, null);
            }
            case VISIT -> {
                NpcManager.Role r = NpcManager.Role.byId(o.target());
                return r == null ? null : new Plan(Kind.NPC, "In town: the " + r.title(), null, r, null);
            }
            case KILL -> {
                EntityType<?> type = QuestHunt.type(o.target());
                return type == null || !huntable(type) ? null : new Plan(Kind.PREY, creatureWhere(type), type, null, null);
            }
            case DELIVER -> {
                if (!o.from().isEmpty()) {
                    EntityType<?> type = QuestHunt.type(o.from());
                    return type == null || !huntable(type) ? null
                            : new Plan(Kind.PREY, "Dropped by " + type.getDescription().getString() + ": " + creatureWhere(type), type, null, null);
                }
                NpcManager.Role shop = seller(o.target());
                if (shop != null) return new Plan(Kind.NPC, "Sold by the " + shop.title() + " in town", null, shop, null);
                Item item = item(o.target());
                if (item == null) return null;
                Source src = SOURCES.get(item);
                if (src != null) return new Plan(Kind.BLOCK, src.where(), null, null, src.blocks());
                if (item instanceof BlockItem bi && bi.getBlock().defaultBlockState().is(BlockTags.LOGS)) {
                    Block log = bi.getBlock();
                    return new Plan(Kind.BLOCK, "Chop " + item.getDescription().getString() + " from trees outside town", null, null,
                            s -> s.is(log));
                }
                return null;
            }
        }
        return null;
    }

    /** Every quest objective with no guidance, as "quest #n (target): why". Empty when all are fine. */
    public static List<String> problems() {
        List<String> out = new ArrayList<>();
        for (QuestDefinition q : Definitions.quests().values()) {
            for (int i = 0; i < q.objectives().size(); i++) {
                QuestDefinition.Objective o = q.objectives().get(i);
                if (plan(o) == null) {
                    out.add(q.id() + " #" + (i + 1) + " (" + o.type().name().toLowerCase(java.util.Locale.ROOT) + " " + o.target()
                            + (o.from().isEmpty() ? "" : " from " + o.from()) + "): nothing can point a player at it");
                }
            }
        }
        for (ContractSettings.Template t : Definitions.contracts().contracts()) {
            if (contractWhere(t).isEmpty()) out.add("daily contract " + t.id() + ": no Where line");
        }
        return out;
    }

    // ------------------------------------------------------------ daily contracts

    /** A "Where:" line for a daily contract (shown under it in the quest log), or "" if there isn't one. */
    public static String contractWhere(ContractSettings.Template t) {
        return switch (t.type()) {
            case KILL -> {
                if (t.target().equals("monster")) yield EnemyRings.start(1) + "+ blocks from town, any enemy";
                List<EntityType<?>> types = new ArrayList<>();
                if (t.target().startsWith("#")) {
                    ResourceLocation rl = ResourceLocation.tryParse(t.target().substring(1));
                    if (rl != null) {
                        TagKey<EntityType<?>> tag = TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE, rl);
                        BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(tag).forEach(h -> types.add(h.value()));
                    }
                } else {
                    EntityType<?> type = QuestHunt.type(t.target());
                    if (type != null) types.add(type);
                }
                int tier = 9;
                boolean allNight = !types.isEmpty();
                for (EntityType<?> type : types) {
                    EnemySpawns.SpawnInfo info = EnemySpawns.info(type);
                    if (info == null) continue;
                    tier = Math.min(tier, info.tier());
                    allNight &= info.night();
                }
                yield tier == 9 ? "" : EnemyRings.start(tier) + "+ blocks from town" + (allNight ? ", at night" : "");
            }
            case KILL_FAR -> {
                int tier;
                try {
                    tier = Integer.parseInt(t.target().trim());
                } catch (NumberFormatException e) {
                    tier = 2;
                }
                yield EnemyRings.start(Math.max(1, tier)) + "+ blocks from town";
            }
            case MINE -> t.target().contains("logs") ? "Trees outside town"
                    : t.target().contains("gem") ? "Deep caves: gem ores (the Jeweler buys them)" : "Caves and cliffs: any ore";
            case HARVEST -> "Ripe crops: any farm plot, or plant your own";
            case BOUNTY -> "Bounty Master, at the market in town";
        };
    }

    // ------------------------------------------------------------ block finder

    private record Found(long at, @Nullable BlockPos pos) {}

    private static final Map<UUID, Map<String, Found>> FOUND = new HashMap<>();

    public static void forget(UUID player) {
        FOUND.remove(player);
    }

    /** The nearest block for this objective around the player (kept for 2 seconds), or null if none in range. */
    @Nullable
    public static BlockPos nearestBlock(ServerPlayer player, String key, Predicate<BlockState> want) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Map<String, Found> mine = FOUND.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        Found f = mine.get(key);
        if (f != null && now - f.at() < BLOCK_REFRESH && now >= f.at()
                && (f.pos() == null || want.test(level.getBlockState(f.pos())))) return f.pos();
        BlockPos pos = find(level, player.blockPosition(), want, BLOCK_RANGE);
        mine.put(key, new Found(now, pos));
        return pos;
    }

    /**
     * Nearest matching block within {@code range} (a cube), loaded chunks only. Sections whose palette can't hold the
     * block are skipped, and sections are searched nearest first, stopping once nothing closer can be left.
     */
    @Nullable
    public static BlockPos find(ServerLevel level, BlockPos at, Predicate<BlockState> want, int range) {
        int cx0 = (at.getX() - range) >> 4, cx1 = (at.getX() + range) >> 4;
        int cz0 = (at.getZ() - range) >> 4, cz1 = (at.getZ() + range) >> 4;
        int minY = Math.max(level.getMinBuildHeight(), at.getY() - range), maxY = Math.min(level.getMaxBuildHeight() - 1, at.getY() + range);
        record Sec(LevelChunkSection section, int x, int y, int z, double d) {}
        List<Sec> secs = new ArrayList<>();
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int sy = level.getSectionIndex(minY); sy <= level.getSectionIndex(maxY); sy++) {
                    LevelChunkSection s = chunk.getSection(sy);
                    if (s.hasOnlyAir() || !s.maybeHas(want)) continue;
                    int bx = cx << 4, by = level.getSectionYFromSectionIndex(sy) << 4, bz = cz << 4;
                    double dx = Math.max(0, Math.max(bx - at.getX(), at.getX() - (bx + 15)));
                    double dy = Math.max(0, Math.max(by - at.getY(), at.getY() - (by + 15)));
                    double dz = Math.max(0, Math.max(bz - at.getZ(), at.getZ() - (bz + 15)));
                    secs.add(new Sec(s, bx, by, bz, dx * dx + dy * dy + dz * dz));
                }
            }
        }
        secs.sort(java.util.Comparator.comparingDouble(Sec::d));
        BlockPos best = null;
        double bestD = (double) range * range;
        for (Sec s : secs) {
            if (s.d() > bestD) break;
            for (int y = 0; y < 16; y++) {
                int wy = s.y() + y;
                if (wy < minY || wy > maxY) continue;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (!want.test(s.section().getBlockState(x, y, z))) continue;
                        double dx = s.x() + x - at.getX(), dy = wy - at.getY(), dz = s.z() + z - at.getZ();
                        double d = dx * dx + dy * dy + dz * dz;
                        if (d < bestD) {
                            bestD = d;
                            best = new BlockPos(s.x() + x, wy, s.z() + z);
                        }
                    }
                }
            }
        }
        return best;
    }
}
