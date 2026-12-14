package fleet.mixin;

import fleet.DeckClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
}
