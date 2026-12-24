package fleet.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import fleet.CannonScreen;
import fleet.FirearmClient;
import fleet.Firearms;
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
    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void fleetHideHandsOnCannon(float delta, PoseStack poses, SubmitNodeCollector collector,
                                        net.minecraft.client.player.LocalPlayer player, int light, CallbackInfo ci) {
        if (CannonScreen.isManningAny()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void fleetFirearmAdsStart(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx,
                                      PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (!(stack.getItem() instanceof Firearms.FirearmItem)) return;
        if (FirearmClient.hideModelInScope(stack, ctx)) {
            ci.cancel();
            return;
        }
        poses.pushPose();
        FirearmClient.applyFirstPersonTransform(stack, ctx, poses);
    }

    @Inject(method = "renderItem", at = @At("TAIL"))
    private void fleetFirearmAttachments(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx,
                                         PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (!(stack.getItem() instanceof Firearms.FirearmItem gun)) return;
        ItemInHandRenderer self = (ItemInHandRenderer) (Object) this;
        ItemDisplayContext mountCtx = ctx.firstPerson() ? ItemDisplayContext.HEAD : ctx;
        // Render attached 3D scope & 3D suppressor directly on the weapon's rail and muzzle node
        ItemStack scopeStack = FirearmClient.scopeRenderStack(stack, gun);
        if (!scopeStack.isEmpty()) {
            self.renderItem(entity, scopeStack, mountCtx, poses, collector, light);
        }
        ItemStack supStack = FirearmClient.suppressorRenderStack(stack);
        if (!supStack.isEmpty()) {
            poses.pushPose();
            float scaleZ = ctx.firstPerson() ? 1.04f : 0.90f;
            poses.translate(0.0f, 0.0f, gun.muzzleZ * scaleZ);
            self.renderItem(entity, supStack, mountCtx, poses, collector, light);
            poses.popPose();
        }
        poses.popPose();
    }
}
