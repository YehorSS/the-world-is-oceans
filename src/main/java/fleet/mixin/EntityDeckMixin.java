package fleet.mixin;

import fleet.DeckPhysics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityDeckMixin {
    @Inject(method = "collide", at = @At("HEAD"))
    private void fleetLocalDeckStart(Vec3 movement, CallbackInfoReturnable<Vec3> cir) {
        DeckPhysics.SUPPRESS_AABB.set(Boolean.TRUE);
    }

    @Inject(method = "collide", at = @At("RETURN"), cancellable = true)
    private void fleetLocalDeckCollide(Vec3 movement, CallbackInfoReturnable<Vec3> cir) {
        DeckPhysics.SUPPRESS_AABB.set(Boolean.FALSE);
        Vec3 terrainSafe = cir.getReturnValue();
        Vec3 deckSafe = DeckPhysics.collide((Entity) (Object) this, terrainSafe);
        if (deckSafe != terrainSafe) cir.setReturnValue(deckSafe);
    }
}
