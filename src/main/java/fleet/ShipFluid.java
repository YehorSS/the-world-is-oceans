package fleet;

import java.util.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;

/** Fluid sampling for living entities in moving rooms, without writing water to world chunks. */
public final class ShipFluid {
    private static final ThreadLocal<WeakHashMap<Ship,Boolean>> ships=ThreadLocal.withInitial(WeakHashMap::new);
    static void watch(Ship ship) { ships.get().put(ship,Boolean.TRUE); }
    public static double height(Entity e) {
        if(!(e instanceof LivingEntity) || e.isSpectator()) return Double.NaN;
        for(var ship:ships.get().keySet()) {
            if(ship.level()!=e.level() || !ship.isAlive() || ship.bilge==null ||
                    ship.hydro.rooms.isEmpty() && ship.bilge.wet.isEmpty() || !ship.extent().contains(e.position())) continue;
            var local=ship.frame().local(e.position().add(0,.01,0));
            var p=net.minecraft.core.BlockPos.containing(local.x+.5,local.y,local.z+.5);
            if(!ship.hydro.roomAt.containsKey(p) && !ship.bilge.wet.containsKey(p)) continue;
            double surface=0;
            for(int i=0;i<4;i++) {
                var cell=p.above(i);
                double amount=ship.bilge.wet.getOrDefault(cell,0d);
                if(amount==0) break;
                surface=Math.max(0,ship.height(cell)+amount+ship.getY()-e.getY());
                if(amount<.99999) break;
            }
            return surface;
        }
        return Double.NaN;
    }
}
