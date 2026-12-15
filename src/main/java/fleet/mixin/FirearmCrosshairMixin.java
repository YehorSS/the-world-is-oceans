package fleet.mixin;

import fleet.FirearmClient;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class FirearmCrosshairMixin {
    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void fleetHideCrosshair(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        if (FirearmClient.hideCrosshair()) ci.cancel();
    }
}
