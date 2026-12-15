package fleet.mixin;

import fleet.FirearmClient;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
abstract class FirearmFovMixin {
    @Inject(method = "getFieldOfViewModifier", at = @At("RETURN"), cancellable = true)
    private void fleetFirearmZoom(boolean firstPerson, float fovEffectScale, CallbackInfoReturnable<Float> cir) {
        float mult = FirearmClient.fovMultiplier((AbstractClientPlayer) (Object) this);
        if (mult != 1.0f) cir.setReturnValue(cir.getReturnValue() * mult);
    }
}
