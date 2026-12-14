package fleet.mixin;
import fleet.PerfDebug;
import fleet.Ship;

import java.util.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityGetter.class)
public interface DeckMixin {
    @Inject(method = "getEntityCollisions", at = @At("RETURN"), cancellable = true)
    private void tidalFleetDeck(Entity moving, AABB area, CallbackInfoReturnable<List<VoxelShape>> result) {
        if (fleet.DeckPhysics.SUPPRESS_AABB.get()
                || !(this instanceof Level level)
                || !(moving instanceof LivingEntity || moving instanceof net.minecraft.world.entity.item.ItemEntity)
                || moving.isSpectator() || moving.isPassenger()) return;
        long t0 = PerfDebug.start();
        List<Ship> ships = Ship.intersecting(level, area);
        if (ships.isEmpty()) { PerfDebug.deckMixin(t0); return; }
        var shapes = new ArrayList<>(result.getReturnValue());
        for (Ship ship : ships) ship.addDeckShapes(area, shapes);
        result.setReturnValue(shapes);
        PerfDebug.deckMixin(t0);
    }
}


