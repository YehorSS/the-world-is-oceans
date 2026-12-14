package fleet;

import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;

final class Mast extends RotatedPillarBlock {
    Mast(Properties properties) { super(properties); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(AXIS)) {
            case X -> box(0,5,5,16,11,11);
            case Y -> box(5,0,5,11,16,11);
            case Z -> box(5,5,0,11,11,16);
        };
    }
}

final class Spire extends Block {
    Spire(Properties properties) { super(properties); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return box(5,0,5,11,16,11);
    }
}

final class Sail extends Block {
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final BooleanProperty TOP = BooleanProperty.create("top");
    static final BooleanProperty BOTTOM = BooleanProperty.create("bottom");

    Sail(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
            .setValue(TOP, true).setValue(BOTTOM, true));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(FACING, TOP, BOTTOM);
    }

    private boolean end(BlockState neighbor, Direction facing) {
        return !neighbor.is(this) || neighbor.getValue(FACING) != facing;
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var facing = ctx.getHorizontalDirection();
        var pos = ctx.getClickedPos();
        return defaultBlockState().setValue(FACING, facing)
            .setValue(TOP, end(ctx.getLevel().getBlockState(pos.above()), facing))
            .setValue(BOTTOM, end(ctx.getLevel().getBlockState(pos.below()), facing));
    }

    @Override protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks,
            BlockPos pos, Direction dir, BlockPos otherPos, BlockState neighbor, RandomSource random) {
        if (dir.getAxis() != Direction.Axis.Y) return state;
        return state.setValue(dir == Direction.UP ? TOP : BOTTOM, end(neighbor, state.getValue(FACING)));
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case NORTH -> box(0,0,2,16,16,9);
            case SOUTH -> box(0,0,7,16,16,14);
            case WEST -> box(2,0,0,9,16,16);
            default -> box(7,0,0,14,16,16);
        };
    }
}
