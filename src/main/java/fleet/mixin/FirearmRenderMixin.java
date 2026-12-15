package fleet.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import fleet.FirearmClient;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
abstract class FirearmRenderMixin {
    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void fleetFirearmAds(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx,
                                 PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (FirearmClient.hideModelInScope(stack, ctx)) {
            ci.cancel();
            return;
        }
        FirearmClient.applyFirstPersonTransform(stack, ctx, poses);
    }
}
