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
    static final int CANNONBALL  = 0;
    static final int LEAD_SHOT   = 1;
    static final int GRAPESHOT   = 2;
    static final int SWIFT_SHOT  = 3;
    static final int HEAVY_SLUG  = 4;
    static final int CHAIN_SHOT  = 5;
    static final int HEAVY_SHELL = 6;

    record Spec(double gravity, double airDrag, double windScale, double waterDrag,
                float damage, double knockback, double speedScale, boolean heavy, boolean breaches, int maxAge) {}

    private static final Spec[] SPECS = {
        new Spec(0.036, 0.997, 0.0012, 0.78, 15.0f, 0.90, 1.00, true,  true,  1500), // 0: CANNONBALL (balanced, 2x range)
        new Spec(0.017, 0.992, 0.0022, 0.72, 11.5f, 0.45, 1.00, false, false, 120), // 1: LEAD_SHOT (balanced)
        new Spec(0.028, 0.962, 0.0035, 0.68,  3.8f, 0.25, 1.00, false, false,  55), // 2: GRAPESHOT (blunderbuss)
        new Spec(0.009, 0.996, 0.0011, 0.76,  8.5f, 0.28, 1.38, false, false, 140), // 3: SWIFT_SHOT (fast, flat, lower dmg)
        new Spec(0.027, 0.986, 0.0026, 0.70, 16.5f, 0.85, 0.72, false, false, 100), // 4: HEAVY_SLUG (slow, arcing, huge dmg)
        new Spec(0.024, 0.9975, 0.0014, 0.78, 10.5f, 0.65, 1.35, true,  false, 1500), // 5: CHAIN_SHOT (fast cannon, 2x range)
        new Spec(0.048, 0.9955, 0.0010, 0.76, 23.5f, 1.35, 0.72, true,  true,  1500)  // 6: HEAVY_SHELL (slow cannon, 2x range)
    };

    static Spec spec(int kind) {
        return SPECS[Math.clamp(kind, 0, SPECS.length - 1)];
    }

    static boolean isCannonAmmo(int kind) {
        return kind == CANNONBALL || kind == CHAIN_SHOT || kind == HEAVY_SHELL;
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

    /**
     * Try a grazing ricochet off a hard surface with normal `n` (unit vector).
     * Returns reflected velocity if impact angle is shallow (< ~20 deg) and speed is sufficient, else null.
     */
    static Vec3 trySolidRicochet(Vec3 vel, Vec3 normal, int ricochets, boolean hardSurface) {
        if (!hardSurface || ricochets >= 2) return null;
        double speed = vel.length();
        if (speed < 0.45) return null;
        double vn = vel.dot(normal);
        if (vn >= 0) return null; // moving away from surface
        double cosAngle = -vn / speed;
        if (cosAngle > 0.34) return null; // steeper than ~20 deg -> penetrate/stop instead of ricochet
        // Reflect with 62% energy retention
        return vel.subtract(normal.scale(2.0 * vn)).scale(0.62);
    }

    /** Scale damage by current kinetic velocity relative to nominal muzzle speed. */
    static float kineticDamage(float baseDamage, double speed, int kind, boolean headshot, boolean submerged) {
        double ref = switch (kind) {
            case CANNONBALL  -> 1.55;
            case CHAIN_SHOT  -> 2.05;
            case HEAVY_SHELL -> 1.15;
            case SWIFT_SHOT  -> 3.60;
            case HEAVY_SLUG  -> 2.00;
            case GRAPESHOT   -> 1.90;
            default          -> 2.80;
        };
        double factor = Math.clamp(speed / ref, 0.45, 1.35);
        float dmg = (float) (baseDamage * factor);
        if (headshot) dmg *= 1.6f;
        if (submerged) dmg *= 0.4f;
        return dmg;
    }
}
