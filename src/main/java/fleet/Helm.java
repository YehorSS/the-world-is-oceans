package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;

class Helm extends Furniture {
    Helm(Properties properties) { super(properties); }

    static boolean isHelm(BlockState state) {
        return state != null && state.getBlock() instanceof Helm;
    }

    static InteractionResult fail(Player player, String key) {
        player.sendSystemMessage(Component.translatable("fleet." + key));
        return InteractionResult.FAIL;
    }

    static boolean editable(ServerLevel level, Player player, BlockPos pos) {
        return player.mayBuild() && level.isInWorldBounds(pos) && level.isLoaded(pos)
            && level.getWorldBorder().isWithinBounds(pos) && player.mayInteract(level, pos);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (!(world instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)
            net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(serverPlayer, new Launch(pos));
        return InteractionResult.SUCCESS;
    }

    static InteractionResult launch(ServerLevel level, Player player, BlockPos origin) {
        if (player.isPassenger() || !isHelm(level.getBlockState(origin)))
            return fail(player, "base");
        if (!level.getBlockState(origin.above()).isAir() || !level.getBlockState(origin.above(2)).isAir())
            return fail(player, "space");

        int turns = Math.round(player.getYRot()/90f);
        List<Part> hull = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(origin);
        int supports = 0;
        while (!queue.isEmpty()) {
            BlockPos p = queue.remove();
            if (!visited.add(p)) continue;
            if (!level.isLoaded(p)) return fail(player, "space");
            var state = level.getBlockState(p);
            if (state.hasBlockEntity() && !Part.allowed(state) || state.is(BlockTags.BEDS) &&
                state.getValue(BedBlock.OCCUPIED)) return fail(player,"attached");
            if (!Part.allowed(state)) continue;
            if (isHelm(state) && !p.equals(origin)) return fail(player, "size");
            BlockPos offset = p.subtract(origin);
            if(hull.size()>=HullData.LIMIT || !HullData.fits(offset)) return fail(player,"size");
            if (!editable(level, player, p)) return fail(player, "space");
            if (level.getFluidState(p.below()).is(FluidTags.WATER)) supports++;
            var captured = state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                ? state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false)
                : state;
            hull.add(new Part(offset, captured).rotate(-turns));
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        int m = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                        if (m == 1 || m == 2) queue.add(p.offset(dx, dy, dz));
                    }
        }
        if (supports < 2 || hull.size() < 3) return fail(player, "base");
        Ship ship = new Ship(Fleet.ship, level);
        ship.owner = player.getStringUUID();
        ship.setHull(hull);
        ship.setPos(origin.getX()+0.5, origin.getY(), origin.getZ()+0.5);
        ship.setYRot(turns*90f);
        if(!ship.cargo.capture(level,origin,turns,player)) return fail(player,"attached");
        if (!level.addFreshEntity(ship)) return fail(player, "space");
        if (!player.startRiding(ship, true, true)) {
            ship.discard();
            return fail(player, "space");
        }
        int flags=Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        var removed=new ArrayList<Part>();
        for(var part:hull) {
            Part original=part.rotate(turns);
            BlockPos wp = origin.offset(original.pos());
            var prev = level.getBlockState(wp);
            var replacement = prev.getFluidState().is(FluidTags.WATER)
                ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
            if(!level.setBlock(wp,replacement,flags)) {
                for(var restore:removed) level.setBlock(origin.offset(restore.pos()),restore.state(),flags);
                ship.cargo.restore(level,origin,turns);
                player.stopRiding();
                ship.discard();
                return fail(player,"space");
            }
            removed.add(new Part(original.pos(), prev));
        }
        for (Part part : hull) level.updateNeighborsAt(origin.offset(part.rotate(turns).pos()), part.state().getBlock());
        player.sendSystemMessage(Component.translatable("fleet.sail", hull.size()));
        return InteractionResult.SUCCESS;
    }
}





