package fleet;

import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Unified hydrodynamic engine shared by ships, projectiles, and splash effects.
 * Caches SeaState per (level, gameTime) so every ship and projectile in a tick
 * evaluates the exact same wave field with zero redundant allocations.
 */
final class SeaPhysics {
    private record Cached(long tick, double weather, SeaState state) {}
    private static final WeakHashMap<Level, Cached> CACHE = new WeakHashMap<>();

    static SeaState forLevel(Level level) {
        long tick = level.getGameTime();
        double weather = level.isThundering() ? 1.0 : level.isRaining() ? 0.45 : 0.0;
        Cached c = CACHE.get(level);
        if (c != null && c.tick == tick && Math.abs(c.weather - weather) < 1e-4) return c.state;
        SeaState state = new SeaState(tick, Sailing.sample(tick, weather), weather);
        CACHE.put(level, new Cached(tick, weather, state));
        return state;
    }

    /** Exact wave-displaced water surface Y at (x, z) near hintY, or Double.NaN if not over water. */
    static double surfaceAt(Level level, SeaState sea, double x, double hintY, double z) {
        BlockPos p = BlockPos.containing(x, hintY, z);
        if (!level.isLoaded(p)) return Double.NaN;
        BlockPos top = p;
        if (!level.getFluidState(top).is(FluidTags.WATER)) {
            if (!level.getFluidState(top.below()).is(FluidTags.WATER)) return Double.NaN;
            top = top.below();
        } else {
            for (int i = 0; i < 6 && level.getFluidState(top.above()).is(FluidTags.WATER); i++) top = top.above();
        }
        return sea.surface(level, top, x, z);
    }

    /** Unit surface normal of the wave field at (x, z) via central differences. */
    static Vec3 waveNormal(SeaState sea, double x, double z) {
        double eps = 0.5;
        double dhdx = (sea.height(x + eps, z) - sea.height(x - eps, z)) / (2.0 * eps);
        double dhdz = (sea.height(x, z + eps) - sea.height(x, z - eps)) / (2.0 * eps);
        return new Vec3(-dhdx, 1.0, -dhdz).normalize();
    }

    /**
     * Evaluate hydrodynamic response when a projectile enters or skips across the sea surface.
     * Returns the reflected velocity if it ricochets, or null if it plunges underwater.
     */
    static Vec3 tryRicochet(SeaState sea, Vec3 pos, Vec3 vel, boolean heavyShot, int ricochets) {
        if (!heavyShot || ricochets >= 3 || vel.y >= 0) return null;
        double horiz = vel.horizontalDistance();
        if (horiz < 0.72) return null;
        // Grazing angle check (< ~16 deg relative to wave surface)
        Vec3 n = waveNormal(sea, pos.x, pos.z);
        double vn = vel.dot(n); // negative when moving into surface
        if (vn >= 0) return null;
        double sinAngle = Math.abs(vn) / Math.max(1e-6, vel.length());
        if (sinAngle > 0.29) return null;
        // Reflect off wave normal with hydrodynamic energy loss
        Vec3 reflected = vel.subtract(n.scale(2.0 * vn));
        double retain = 0.74 - 0.08 * ricochets;
        return new Vec3(reflected.x * retain, Math.clamp(reflected.y * 0.58, 0.10, 0.38), reflected.z * retain);
    }

    /** Hydrodynamic water drag & buoyancy acceleration for a submerged projectile. */
    static Vec3 submergedStep(Vec3 vel, double drag, double sinkAccel) {
        return new Vec3(vel.x * drag, vel.y * drag - sinkAccel, vel.z * drag);
    }
}
