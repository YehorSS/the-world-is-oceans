package fleet.mixin;

import fleet.DeckClient;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class DeckWalkMixin {
    @Inject(method="sendPosition",at=@At("HEAD"))
    private void fleetWalk(CallbackInfo ci) {
        DeckClient.walk((LocalPlayer)(Object)this);
    }
}
