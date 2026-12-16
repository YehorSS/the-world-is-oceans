package fleet.mixin;

import fleet.CannonScreen;
import fleet.FirearmClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class FirearmAttackMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void fleetFirearmShoot(CallbackInfoReturnable<Boolean> cir) {
        if (CannonScreen.isManningAny()) {
            CannonScreen.handleClick(true);
            cir.setReturnValue(false);
            return;
        }
        if (FirearmClient.handleLeftClick((Minecraft) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void fleetFirearmNoBreak(boolean leftClick, CallbackInfo ci) {
        if (CannonScreen.isManningAny() || FirearmClient.isHoldingFirearm((Minecraft) (Object) this)) {
            ci.cancel();
        }
    }
}
