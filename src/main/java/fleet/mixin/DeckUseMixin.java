package fleet.mixin;

import fleet.DeckClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class DeckUseMixin {
    @Shadow private int rightClickDelay;
    @Inject(method="startUseItem",at=@At("HEAD"),cancellable=true)
    private void fleetUse(CallbackInfo ci) {
        if(DeckClient.use((Minecraft)(Object)this,false)) {
            rightClickDelay=5;
            ci.cancel();
        }
    }
    @Inject(method="startAttack",at=@At("HEAD"),cancellable=true)
    private void fleetAttack(CallbackInfoReturnable<Boolean> cir) {
        if(DeckClient.use((Minecraft)(Object)this,true)) {
            cir.setReturnValue(true);
        }
    }
}
