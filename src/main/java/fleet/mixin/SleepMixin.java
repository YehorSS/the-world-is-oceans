package fleet.mixin;

import fleet.Berths;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class SleepMixin {
    @Inject(method="setPosToBed",at=@At("HEAD"),cancellable=true)
    private void fleetPosition(net.minecraft.core.BlockPos pos,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        var sleeper=(LivingEntity)(Object)this;
        var at=Berths.location(sleeper);
        if(at!=null) {
            sleeper.setPos(at);
            ci.cancel();
        }
    }
    @Inject(method="checkBedExists",at=@At("HEAD"),cancellable=true)
    private void fleetBed(CallbackInfoReturnable<Boolean> ci) {
        if(Berths.direction((LivingEntity)(Object)this)!=null) ci.setReturnValue(true);
    }
    @Inject(method="getBedOrientation",at=@At("HEAD"),cancellable=true)
    private void fleetOrientation(CallbackInfoReturnable<Direction> ci) {
        var facing=Berths.direction((LivingEntity)(Object)this);
        if(facing!=null) ci.setReturnValue(facing);
    }
}
