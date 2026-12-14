package fleet.mixin;

import fleet.ShipFluid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.tags.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class ShipFluidMixin {
    @Shadow protected boolean wasTouchingWater;
    @Shadow protected boolean wasEyeInWater;
    @Unique private double fleetDepth=Double.NaN;

    @Inject(method="updateFluidInteraction",at=@At("HEAD"),cancellable=true)
    private void fleetFluid(CallbackInfoReturnable<Boolean> ci) {
        Entity who=(Entity)(Object)this;
        fleetDepth=ShipFluid.height(who);
        if(Double.isNaN(fleetDepth)) return;
        wasTouchingWater=fleetDepth>.01;
        wasEyeInWater=fleetDepth>who.getEyeHeight()-.11;
        if(wasTouchingWater) who.resetFallDistance();
        ci.setReturnValue(wasTouchingWater);
    }
    @Inject(method="getFluidHeight",at=@At("HEAD"),cancellable=true)
    private void fleetHeight(TagKey<Fluid> type,CallbackInfoReturnable<Double> ci) {
        if(!Double.isNaN(fleetDepth)) ci.setReturnValue(type==FluidTags.WATER?fleetDepth:0d);
    }
    @Inject(method="isEyeInFluid",at=@At("HEAD"),cancellable=true)
    private void fleetEyes(TagKey<Fluid> type,CallbackInfoReturnable<Boolean> ci) {
        if(!Double.isNaN(fleetDepth)) ci.setReturnValue(type==FluidTags.WATER && fleetDepth>((Entity)(Object)this).getEyeHeight()-.11);
    }
}
