package fleet.mixin;

import fleet.Cargo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class FurnaceMixin {
    // All vanilla cooking logic has run here. A detached furnace must never notify or write
    // to the world at its local hull coordinates. Cargo.tick mirrors its flame to the hull.
    @Inject(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),cancellable=true)
    private static void fleetFlame(ServerLevel level,BlockPos p,BlockState s,AbstractFurnaceBlockEntity be,CallbackInfo ci) {
        if(be instanceof Cargo.Galley) ci.cancel();
    }
    @Inject(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;setChanged(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),cancellable=true)
    private static void fleetChanged(ServerLevel level,BlockPos p,BlockState s,AbstractFurnaceBlockEntity be,CallbackInfo ci) {
        if(be instanceof Cargo.Galley) ci.cancel();
    }
}
