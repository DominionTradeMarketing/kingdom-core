package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.Locale;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The Kingdom Heart's pedestal (art kingdoms/concept/48): a carved block with a glowing socket, one look per theme.
 * It can't be broken or pushed; only picking the Heart up (/kingdom clan heart remove) takes it away.
 * Old kingdoms may still have a lodestone Heart: {@link #isHeart} accepts both.
 */
public final class HeartPedestal {
    public enum Look implements StringRepresentable {
        STONE, DREAD, SYLVAN, DWARVEN, ARCANE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Look of(String theme) {
            for (Look l : values()) if (l.getSerializedName().equals(theme)) return l;
            return STONE;
        }
    }

    public static final EnumProperty<Look> THEME = EnumProperty.create("theme", Look.class);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(KingdomCore.MODID);

    public static final DeferredBlock<Block> BLOCK = BLOCKS.register("heart_pedestal", () -> new Block(BlockBehaviour.Properties.of()
            .mapColor(MapColor.STONE).strength(-1.0F, 3_600_000.0F).noLootTable().lightLevel(s -> 10)
            .sound(SoundType.LODESTONE).pushReaction(PushReaction.BLOCK)) {
        {
            registerDefaultState(stateDefinition.any().setValue(THEME, Look.STONE));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(THEME);
        }
    });

    private HeartPedestal() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
    }

    /** The pedestal in a theme's look. */
    public static BlockState state(String theme) {
        return BLOCK.get().defaultBlockState().setValue(THEME, Look.of(theme));
    }

    /** A Kingdom Heart block: the pedestal, or the lodestone older kingdoms used. */
    public static boolean isHeart(BlockState s) {
        return s.is(BLOCK.get()) || s.is(Blocks.LODESTONE);
    }
}
