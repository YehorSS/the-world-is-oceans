package fleet;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Unified ballistic simulation core for naval cannons and handheld firearms:
 * Galilean carrier-ship velocity inheritance, aerodynamic drag & wind drift,
 * swept continuous ship-hull raycast (zero tunneling), and hydrodynamic water ricochet/drag.
 */
final class Ballistics {
    static final int CANNONBALL = 0;
    static final int LEAD_SHOT  = 1;
    static final int GRAPESHOT  = 2;

    record Spec(double gravity, double airDrag, double windScale, double waterDrag,
                float damage, double knockback, boolean heavy, boolean breaches, int maxAge) {}

    private static final Spec[] SPECS = {
        new Spec(0.036, 0.994, 0.0012, 0.78, 15.0f, 0.90, true,  true,  220), // CANNONBALL
        new Spec(0.017, 0.992, 0.0022, 0.72, 11.5f, 0.45, false, false, 120), // LEAD_SHOT
        new Spec(0.028, 0.962, 0.0035, 0.68,  3.8f, 0.25, false, false,  55)  // GRAPESHOT
    };

    static Spec spec(int kind) {
        return SPECS[Math.clamp(kind, 0, SPECS.length - 1)];
    }

    /** Velocity of the ship carrying a shooter (riding or standing on deck), or Vec3.ZERO. */
    static Vec3 carrierVelocity(LivingEntity shooter) {
        if (shooter == null) return Vec3.ZERO;
        if (shooter.getVehicle() instanceof Ship ship && ship.isAlive()) return ship.getDeltaMovement();
        if (shooter instanceof net.minecraft.world.entity.player.Player p) {
            Ship aboard = Course.aboard(p);
            if (aboard != null && aboard.isAlive()) return aboard.getDeltaMovement();
        }
        return Vec3.ZERO;
    }

    /** Compute initial world velocity including carrier ship velocity and optional spread. */
    static Vec3 launchVelocity(Vec3 dir, double muzzleSpeed, Vec3 carrierVel,
                               double spread, net.minecraft.util.RandomSource rand) {
        Vec3 d = dir.normalize();
        if (spread > 0 && rand != null) {
            d = d.add(
                (rand.nextDouble() - 0.5) * 2.0 * spread,
                (rand.nextDouble() - 0.5) * 2.0 * spread,
                (rand.nextDouble() - 0.5) * 2.0 * spread
            ).normalize();
        }
        return d.scale(muzzleSpeed).add(carrierVel);
    }

    /** Pure ballistic velocity integration step in air (wind drift + air drag + gravity). */
    static Vec3 stepAir(Vec3 vel, Spec spec, Sailing.Wind wind) {
        double rad = Math.toRadians(wind.to());
        double wx = Math.sin(rad) * wind.speed() * spec.windScale;
        double wz = -Math.cos(rad) * wind.speed() * spec.windScale;
        return new Vec3(
            (vel.x + wx) * spec.airDrag,
            (vel.y - spec.gravity) * spec.airDrag,
            (vel.z + wz) * spec.airDrag
        );
    }

    /** Continuous swept raycast against all active ships intersecting segment [from -> to]. */
    static DeckLayout.Hit sweepShips(Level level, Vec3 from, Vec3 to, Entity ignoreShip) {
        AABB seg = new AABB(from, to).inflate(0.25);
        DeckLayout.Hit best = null;
        for (Ship ship : Ship.intersecting(level, seg)) {
            if (ship == ignoreShip || ship.parts.isEmpty()) continue;
            DeckLayout.Hit hit = ship.layout.ray(ship, from, to);
            if (hit != null && (best == null || hit.distance() < best.distance())) best = hit;
        }
        return best;
    }
}
