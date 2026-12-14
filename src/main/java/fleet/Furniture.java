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
