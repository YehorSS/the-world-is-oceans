package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.AABB;

final class Shipyard {
    static final int CLASSES = NavalArchitect.COUNT;

    static int maxClassForTier(int tier) {
        return NavalArchitect.maxClassForTier(tier);
    }

    static int price(int cls) {
        return NavalArchitect.price(cls);
    }

    /** 15 detailed ship classes built using real naval-architecture hull lofting & dedicated 3D bow blocks. */
    static List<Part> design(int size) {
        return NavalArchitect.build(size);
    }

    static Ship prepare(ServerPlayer player, BlockPos desk, int size) {
        var world = player.level();
        var hull = design(size);
        int minX = 0, maxX = 0, minZ = 0, maxZ = 0, maxY = 2;
        for (var p : hull) {
            minX = Math.min(minX, p.pos().getX()); maxX = Math.max(maxX, p.pos().getX());
            minZ = Math.min(minZ, p.pos().getZ()); maxZ = Math.max(maxZ, p.pos().getZ());
            maxY = Math.max(maxY, p.pos().getY());
        }
        int y = desk.getY() - 1;
        for (int r = 10; r <= 68; r += 4) for (int i = 0; i < 16; i++) {
            double angle = i * Math.PI / 8;
            var center = new BlockPos(desk.getX() + (int) Math.round(r * Math.sin(angle)), y,
                desk.getZ() + (int) Math.round(r * Math.cos(angle)));
            var low = center.offset(minX, 0, minZ);
            var high = center.offset(maxX, maxY + 2, maxZ);
            if (!world.isLoaded(low) || !world.isLoaded(high) || !world.getWorldBorder().isWithinBounds(low)
                || !world.getWorldBorder().isWithinBounds(high)) continue;
            boolean ok = true;
            for (int x = minX; x <= maxX && ok; x++) {
                for (int z = minZ; z <= maxZ && ok; z++) {
                    if (!world.getBlockState(center.offset(x, -1, z)).is(Blocks.WATER)
                            || !world.getBlockState(center.offset(x, 0, z)).isAir()
                            || !world.getBlockState(center.offset(x, 1, z)).isAir()) {
                        ok = false;
                    }
                }
            }
            if (!ok || !world.getEntitiesOfClass(Ship.class, new AABB(center).inflate(Math.max(9, maxZ / 2 + 4))).isEmpty())
                continue;
            Ship ship = new Ship(Fleet.ship, world);
            ship.owner = player.getStringUUID();
            ship.registered = true;
            ship.setHull(hull);
            double floatH = ship.hydro != null ? Math.max(1.4, -ship.hydro.equilibriumY() + 0.35) : 1.6;
            ship.setPos(center.getX() + 0.5, y + floatH, center.getZ() + 0.5);
            return ship;
        }
        return null;
    }
}
