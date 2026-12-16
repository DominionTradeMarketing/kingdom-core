package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ModuleShape;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Turns a module's role tokens into real block states for a theme, a rotation and a spot in the world.
 */
public final class ModuleBlocks {
    private static final Rotation[] ROTATIONS = {Rotation.NONE, Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180, Rotation.COUNTERCLOCKWISE_90};
    private static final Map<String, Optional<BlockState>> PARSED = new HashMap<>();

    private ModuleBlocks() {}

    /** "minecraft:oak_stairs[facing=north]" to a block state. States the block doesn't have are skipped. Null if the block is unknown. */
    @Nullable
    public static BlockState parse(String text) {
        return PARSED.computeIfAbsent(text, ModuleBlocks::parseUncached).orElse(null);
    }

    private static Optional<BlockState> parseUncached(String text) {
        int bracket = text.indexOf('[');
        String head = bracket < 0 ? text : text.substring(0, bracket);
        ResourceLocation id = ResourceLocation.tryParse(head);
        if (id == null) return Optional.empty();
        Optional<Block> block = BuiltInRegistries.BLOCK.getOptional(id);
        if (block.isEmpty()) {
            KingdomCore.LOGGER.warn("Kingdom module uses unknown block {}", head);
            return Optional.empty();
        }
        BlockState state = block.get().defaultBlockState();
        if (bracket >= 0) {
            for (Map.Entry<String, String> e : ThemeDefinition.parseStates(text.substring(bracket + 1, text.length() - 1)).entrySet()) {
                Property<?> p = state.getBlock().getStateDefinition().getProperty(e.getKey());
                if (p != null) state = with(state, p, e.getValue());
            }
        }
        return Optional.of(state);
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        Optional<T> v = property.getValue(value);
        return v.isPresent() ? state.setValue(property, v.get()) : state;
    }

    public static Rotation rotation(int rot) {
        return ROTATIONS[rot & 3];
    }

    /** The block for one token in a theme, turned. Unknown blocks become air. */
    public static BlockState state(ThemeDefinition theme, String token, int rot) {
        String resolved = theme.resolve(token);
        if (resolved == null) return Blocks.AIR.defaultBlockState();
        BlockState s = parse(resolved);
        if (s == null) return Blocks.AIR.defaultBlockState();
        return s.rotate(rotation(rot));
    }

    /** The world position of local x y z for a module placed at origin with this rotation. */
    public static BlockPos toWorld(ModuleDefinition def, BlockPos origin, int rot, int x, int y, int z) {
        int[] o = ModuleShape.rotate(x, z, def.sizeX(), def.sizeZ(), rot);
        return origin.offset(o[0], y, o[1]);
    }

    /** Every block a module sets at a level, by world position, bottom layer first. Air is included (it clears). */
    public static Map<BlockPos, BlockState> blocks(ModuleDefinition def, ThemeDefinition theme, int level, BlockPos origin, int rot) {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        Map<String, BlockState> byToken = new HashMap<>();
        def.level(level).shape(theme.roof()).forEach((x, y, z, token) -> {
            BlockState s = byToken.computeIfAbsent(token, t -> state(theme, t, rot));
            out.put(toWorld(def, origin, rot, x, y, z), s);
        });
        return out;
    }

    public static Map<BlockPos, BlockState> blocks(Clan.PlacedModule m) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = theme(m.theme);
        if (def == null || theme == null) return Map.of();
        return blocks(def, theme, m.level, m.origin, m.rot);
    }

    /** The block the module's template put at pos, or null if the template leaves pos alone (or pos is outside it). */
    @Nullable
    public static BlockState templateAt(Clan.PlacedModule m, BlockPos pos) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = theme(m.theme);
        if (def == null || theme == null) return null;
        int ox = pos.getX() - m.origin.getX();
        int oz = pos.getZ() - m.origin.getZ();
        int y = pos.getY() - m.origin.getY();
        int w = ModuleShape.width(def.sizeX(), def.sizeZ(), m.rot);
        int d = ModuleShape.depth(def.sizeX(), def.sizeZ(), m.rot);
        if (ox < 0 || oz < 0 || ox >= w || oz >= d || y < 0) return null;
        int[] local = ModuleShape.unrotate(ox, oz, def.sizeX(), def.sizeZ(), m.rot);
        String token = def.level(m.level).shape(theme.roof()).at(local[0], y, local[1]);
        return token == null ? null : state(theme, token, m.rot);
    }

    @Nullable
    public static ThemeDefinition theme(String id) {
        ThemeDefinition t = Definitions.themes().get(id);
        if (t == null && !Definitions.themes().isEmpty()) t = Definitions.themes().values().iterator().next();
        return t;
    }

    /**
     * A module's material cost as item ids. Roles (WALL, BEAM, WINDOW) become the theme's block item,
     * so a Dread wall costs blackstone and a Dwarven one costs deepslate bricks.
     */
    public static Map<String, Integer> materials(Map<String, Integer> cost, ThemeDefinition theme) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : cost.entrySet()) {
            String id = theme == null ? e.getKey() : theme.blockOf(e.getKey());
            if (id == null) continue;
            Item item = itemOf(id);
            if (item == null || item == Items.AIR) continue;
            out.merge(BuiltInRegistries.ITEM.getKey(item).toString(), e.getValue(), Integer::sum);
        }
        return out;
    }

    /** An item by id, or the item form of a block id. Null if neither exists. */
    @Nullable
    public static Item itemOf(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return null;
        Optional<Item> item = BuiltInRegistries.ITEM.getOptional(rl);
        if (item.isPresent() && item.get() != Items.AIR) return item.get();
        Optional<Block> block = BuiltInRegistries.BLOCK.getOptional(rl);
        if (block.isPresent() && block.get().asItem() != Items.AIR) return block.get().asItem();
        return null;
    }

    public static String itemName(String id) {
        Item item = itemOf(id);
        return item == null ? id : item.getDescription().getString();
    }
}
