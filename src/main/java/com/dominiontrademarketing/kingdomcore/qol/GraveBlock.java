package com.dominiontrademarketing.kingdomcore.qol;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A small mossy headstone on a mound of earth. Its contents live in KingdomData; see {@link Graves}. */
public class GraveBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape MOUND = Block.box(1, 0, 1, 15, 2, 15);
    private static final VoxelShape NS = Shapes.or(MOUND, Block.box(3, 2, 10, 13, 14, 13));
    private static final VoxelShape EW = Shapes.or(MOUND, Block.box(10, 2, 3, 13, 14, 13));
    private static final VoxelShape SN = Shapes.or(MOUND, Block.box(3, 2, 3, 13, 14, 6));
    private static final VoxelShape WE = Shapes.or(MOUND, Block.box(3, 2, 3, 6, 14, 13));

    public GraveBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // the headstone stands at the back, the side away from where the grave faces
        return switch (state.getValue(FACING)) {
            case NORTH -> NS;
            case SOUTH -> SN;
            case WEST -> EW;
            default -> WE;
        };
    }
}
