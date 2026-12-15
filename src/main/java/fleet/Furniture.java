package fleet;

import net.minecraft.core.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.*;

class Furniture extends Block {
    static final net.minecraft.world.level.block.state.properties.EnumProperty<Direction> FACING=BlockStateProperties.HORIZONTAL_FACING;
    Furniture(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING,ctx.getHorizontalDirection().getOpposite());
    }
    @Override protected BlockState rotate(BlockState state,Rotation rotation) {
        return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));
    }
    @Override protected BlockState mirror(BlockState state,Mirror mirror) {
        return state.setValue(FACING,mirror.mirror(state.getValue(FACING)));
    }
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,
            net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.world.entity.player.Player player,
            net.minecraft.world.phys.BlockHitResult hit) {
        if (this == Fleet.pump) {
            if (level instanceof net.minecraft.server.level.ServerLevel srv) {
                int drained = drainWaterAround(srv, pos, 5);
                srv.playSound(null, pos, net.minecraft.sounds.SoundEvents.BUCKET_EMPTY,
                    net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, drained > 0 ? 1.15f : 0.75f);
                srv.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                    pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 14, 0.35, 0.4, 0.35, 0.12);
            }
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    static int drainWaterAround(net.minecraft.server.level.ServerLevel srv, BlockPos center, int radius) {
        int drained = 0;
        for (var p : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius))) {
            if (p.distSqr(center) > radius * radius) continue;
            var st = srv.getBlockState(p);
            if (st.is(Blocks.WATER)) {
                srv.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                if (++drained >= 96) break;
            } else if (st.hasProperty(BlockStateProperties.WATERLOGGED) && st.getValue(BlockStateProperties.WATERLOGGED)) {
                srv.setBlock(p, st.setValue(BlockStateProperties.WATERLOGGED, false), 3);
                if (++drained >= 96) break;
            }
        }
        return drained;
    }

    @Override protected net.minecraft.world.InteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,
            BlockState state,net.minecraft.world.level.Level level,BlockPos pos,net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand,net.minecraft.world.phys.BlockHitResult hit) {
        if(this==Fleet.bollard && stack.is(net.minecraft.world.item.Items.LEAD)) {
            if(player instanceof net.minecraft.server.level.ServerPlayer server) Mooring.select(server,pos);
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        return super.useItemOn(stack,state,level,pos,player,hand,hit);
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if(this==Fleet.bollard) return box(1,0,1,15,12.6,15);
        if(this==Fleet.anchor) return box(1,0,1,15,16,15);
        if(this==Fleet.harborSign) return state.getValue(FACING).getAxis()==Direction.Axis.X ?
                box(5.5,2,.5,10.5,16,15.5) : box(.5,2,5.5,15.5,16,10.5);
        if(this==Fleet.gallery || this==Fleet.wheel || this==Fleet.winch) return Shapes.block();
        return state.getValue(FACING).getAxis()==Direction.Axis.X ? box(5,0,0,11,16,16) : box(0,0,5,16,16,11);
    }
}

final class Rail extends Furniture {
    static final net.minecraft.world.level.block.state.properties.BooleanProperty NORTH = BlockStateProperties.NORTH;
    static final net.minecraft.world.level.block.state.properties.BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    static final net.minecraft.world.level.block.state.properties.BooleanProperty EAST = BlockStateProperties.EAST;
    static final net.minecraft.world.level.block.state.properties.BooleanProperty WEST = BlockStateProperties.WEST;

    Rail(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState()
            .setValue(NORTH, false).setValue(SOUTH, false).setValue(EAST, false).setValue(WEST, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(NORTH, SOUTH, EAST, WEST);
    }

    static boolean attaches(BlockState neighbor) {
        return neighbor != null && (neighbor.is(Fleet.rail) || neighbor.is(Fleet.gallery) || neighbor.isSolidRender());
    }

    static BlockState connect(BlockState state, java.util.function.Function<Direction, BlockState> neighbor) {
        return state
            .setValue(NORTH, attaches(neighbor.apply(Direction.NORTH)))
            .setValue(SOUTH, attaches(neighbor.apply(Direction.SOUTH)))
            .setValue(EAST, attaches(neighbor.apply(Direction.EAST)))
            .setValue(WEST, attaches(neighbor.apply(Direction.WEST)));
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var pos = ctx.getClickedPos();
        return connect(super.getStateForPlacement(ctx), d -> ctx.getLevel().getBlockState(pos.relative(d)));
    }

    @Override protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level,
            net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction dir, BlockPos otherPos,
            BlockState neighbor, net.minecraft.util.RandomSource random) {
        if (!dir.getAxis().isHorizontal()) return state;
        return connect(state, d -> d == dir ? neighbor : level.getBlockState(pos.relative(d)));
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState r = super.rotate(state, rotation);
        boolean n = state.getValue(NORTH), s = state.getValue(SOUTH), e = state.getValue(EAST), w = state.getValue(WEST);
        return switch (rotation) {
            case CLOCKWISE_90 -> r.setValue(NORTH, w).setValue(EAST, n).setValue(SOUTH, e).setValue(WEST, s);
            case CLOCKWISE_180 -> r.setValue(NORTH, s).setValue(EAST, w).setValue(SOUTH, n).setValue(WEST, e);
            case COUNTERCLOCKWISE_90 -> r.setValue(NORTH, e).setValue(EAST, s).setValue(SOUTH, w).setValue(WEST, n);
            default -> r;
        };
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        BlockState m = super.mirror(state, mirror);
        return switch (mirror) {
            case LEFT_RIGHT -> m.setValue(NORTH, state.getValue(SOUTH)).setValue(SOUTH, state.getValue(NORTH));
            case FRONT_BACK -> m.setValue(EAST, state.getValue(WEST)).setValue(WEST, state.getValue(EAST));
            default -> m;
        };
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        boolean n = state.getValue(NORTH), s = state.getValue(SOUTH), e = state.getValue(EAST), w = state.getValue(WEST);
        if (!n && !s && !e && !w) return super.getShape(state, level, pos, ctx);
        VoxelShape shape = box(5.3, 0, 5.3, 10.7, 15, 10.7);
        if (n) shape = Shapes.or(shape, box(5.3, 0, 0, 10.7, 15, 8));
        if (s) shape = Shapes.or(shape, box(5.3, 0, 8, 10.7, 15, 16));
        if (e) shape = Shapes.or(shape, box(8, 0, 5.3, 16, 15, 10.7));
        if (w) shape = Shapes.or(shape, box(0, 0, 5.3, 8, 15, 10.7));
        return shape;
    }
}

final class Rudder extends Furniture implements SimpleWaterloggedBlock {
    static final net.minecraft.world.level.block.state.properties.BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    Rudder(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(WATERLOGGED);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var level = ctx.getLevel();
        var pos = ctx.getClickedPos();
        boolean wet = level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER);
        Direction face = ctx.getClickedFace();
        Direction facing = null;
        if (face.getAxis().isHorizontal()) {
            facing = face.getOpposite();
        } else {
            // Stacking above/below another rudder inherits its hull attachment direction first
            var below = level.getBlockState(pos.below());
            var above = level.getBlockState(pos.above());
            if (below.is(Fleet.rudder)) facing = below.getValue(FACING);
            else if (above.is(Fleet.rudder)) facing = above.getValue(FACING);
            else {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    if (level.getBlockState(pos.relative(d)).isSolidRender()) { facing = d; break; }
                }
            }
        }
        if (facing == null) facing = ctx.getHorizontalDirection();
        return defaultBlockState().setValue(FACING, facing).setValue(WATERLOGGED, wet);
    }

    @Override protected net.minecraft.world.level.material.FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? net.minecraft.world.level.material.Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level,
            net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction dir, BlockPos otherPos,
            BlockState neighbor, net.minecraft.util.RandomSource random) {
        if (state.getValue(WATERLOGGED)) {
            ticks.scheduleTick(pos, net.minecraft.world.level.material.Fluids.WATER,
                net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, level, ticks, pos, dir, otherPos, neighbor, random);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(FACING).getAxis() == Direction.Axis.Z
            ? box(5.5, 0, 0, 10.5, 16, 16)
            : box(0, 0, 5.5, 16, 16, 10.5);
    }
}
