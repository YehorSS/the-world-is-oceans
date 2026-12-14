package fleet.mixin;
import fleet.Ship;

import java.util.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityGetter.class)
public interface DeckMixin {
    @Inject(method = "getEntityCollisions", at = @At("RETURN"), cancellable = true)
    private void tidalFleetDeck(Entity moving, AABB area, CallbackInfoReturnable<List<VoxelShape>> result) {
        if (!(moving instanceof LivingEntity || moving instanceof net.minecraft.world.entity.item.ItemEntity)
                || moving.isSpectator() || moving.isPassenger()) return;
        var ships = ((EntityGetter)this).getEntitiesOfClass(Ship.class, area.inflate(60),s->s.extent().intersects(area));
        if (ships.isEmpty()) return;
        var shapes = new ArrayList<>(result.getReturnValue());
        for (Ship ship : ships) ship.addDeckShapes(area, shapes);
        result.setReturnValue(shapes);
    }
}


