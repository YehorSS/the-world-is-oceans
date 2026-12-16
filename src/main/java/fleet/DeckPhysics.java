package fleet;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Local-space OBB kinematics solver for entities walking on rotated/tilted ships.
 * Resolves collisions directly against the ship's axis-aligned local block grid
 * so stairs, doorways, and rails never inflate or snag at any heading, roll, or pitch.
 */
public final class DeckPhysics {
    private static final double EPS = 1.0e-5;
    private static final ThreadLocal<Integer> SUPPRESS_DEPTH = ThreadLocal.withInitial(() -> 0);
    public static void pushSuppress() { SUPPRESS_DEPTH.set(SUPPRESS_DEPTH.get() + 1); }
    public static void popSuppress() { SUPPRESS_DEPTH.set(Math.max(0, SUPPRESS_DEPTH.get() - 1)); }
    public static boolean suppressed() { return SUPPRESS_DEPTH.get() > 0; }

    /** Called from EntityDeckMixin after vanilla terrain collision. */
    public static Vec3 collide(Entity entity, Vec3 delta) {
        if (!(entity instanceof LivingEntity || entity instanceof ItemEntity)
                || entity.isSpectator() || entity.isPassenger()) return delta;
        long t0 = PerfDebug.start();
        AABB swept = entity.getBoundingBox().expandTowards(delta).inflate(0.25);
        List<Ship> ships = Ship.intersecting(entity.level(), swept);
        if (ships.isEmpty()) { PerfDebug.deckMixin(t0); return delta; }

        Vec3 resolved = delta;
        for (Ship ship : ships) {
            if (ship.parts.isEmpty()) continue;
            resolved = collideShip(ship, entity, resolved);
        }
        PerfDebug.deckMixin(t0);
        return resolved;
    }

    /** Exact local-space collision resolution against a single ship (also callable from tests). */
    static Vec3 collideShip(Ship ship, Entity entity, Vec3 worldDelta) {
        HullFrame f = ship.frame();
        Vec3 pos = entity.position();
        Vec3 lp = f.local(pos);
        double r = entity.getBbWidth() * 0.5 - 0.002;
        double h = entity.getBbHeight();

        // Keep standing entities planted on a heeled deck (sea-boot friction against pure gravity)
        boolean pureGravity = Math.abs(worldDelta.x) < 1e-7 && Math.abs(worldDelta.z) < 1e-7 && worldDelta.y < 0;
        Vec3 ld = pureGravity ? new Vec3(0, worldDelta.y * f.yy, 0) : f.localDir(worldDelta);

        double bx0 = lp.x - r, bx1 = lp.x + r;
        double by0 = lp.y,     by1 = lp.y + h;
        double bz0 = lp.z - r, bz1 = lp.z + r;

        // Fast broad-phase check in local coordinates
        DeckLayout layout = ship.layout;
        double sMinY = Math.min(by0, by0 + ld.y) - 0.2;
        double sMaxY = Math.max(by1, by1 + ld.y) + 0.7;
        if (sMaxY < layout.bottom || sMinY > layout.top + 1) return worldDelta;

        // Never allow step-up while swimming in water (prevents climbing/glitching up through the hull from outside)
        double stepHeight = (entity instanceof LivingEntity && !entity.isInWater() && entity.onGround())
            ? Math.max(0.6, entity.maxUpStep()) : 0.0;
        double[] res = resolveLocal(layout, bx0, by0, bz0, bx1, by1, bz1, ld.x, ld.y, ld.z, stepHeight, entity.onGround());
        if (res == null) return worldDelta; // no contact with this ship

        double rdx = res[0], rdy = res[1], rdz = res[2];
        boolean hitX = Math.abs(rdx - ld.x) > 1e-7;
        boolean hitY = Math.abs(rdy - ld.y) > 1e-7;
        boolean hitZ = Math.abs(rdz - ld.z) > 1e-7;
        // Return the exact input vector when unobstructed so Entity.move never triggers false collisions from float rounding
        if (!hitX && !hitY && !hitZ) return worldDelta;

        if (pureGravity) {
            // Convert local vertical stop back into world Y delta while preserving world X/Z = 0
            double worldY = rdy / Math.max(0.5, f.yy);
            return new Vec3(0, worldY, 0);
        }
        Vec3 worldOut = f.worldDir(rdx, rdy, rdz);
        if (hitY && !hitX && !hitZ) {
            // Pure floor/ceiling stop while walking: preserve exact world X/Z so tilted decks never cause false horizontalCollision
            double wy = worldOut.y;
            if (ld.y < -EPS && worldDelta.y < -EPS && Math.abs(wy - worldDelta.y) < 1e-6) {
                wy = worldDelta.y * 0.5;
            }
            return new Vec3(worldDelta.x, wy, worldDelta.z);
        }
        if (!hitY) {
            // Pure wall/rail stop: preserve exact world Y so brushing a rail mid-jump never kills upward velocity
            return new Vec3(worldOut.x, worldDelta.y, worldOut.z);
        }
        // Both horizontal and vertical contact: ensure vanilla Entity.move sees verticalCollision when floor stopped fall
        if (ld.y < -EPS && worldDelta.y < -EPS && Math.abs(worldOut.y - worldDelta.y) < 1e-6) {
            worldOut = new Vec3(worldOut.x, worldDelta.y * 0.5, worldOut.z);
        }
        return worldOut;
    }

    /**
     * Pure local-space swept AABB solver with automatic stair step-up.
     * Returns null if no ship block lies in the swept region (fast path).
     */
    static double[] resolveLocal(DeckLayout layout,
            double x0, double y0, double z0, double x1, double y1, double z1,
            double dx, double dy, double dz, double stepHeight, boolean onGround) {
        double sweepMinX = Math.min(x0, x0 + dx) - 0.1;
        double sweepMaxX = Math.max(x1, x1 + dx) + 0.1;
        double sweepMinY = Math.min(y0, y0 + dy) - 0.1;
        double sweepMaxY = Math.max(y1, y1 + dy) + stepHeight + 0.1;
        double sweepMinZ = Math.min(z0, z0 + dz) - 0.1;
        double sweepMaxZ = Math.max(z1, z1 + dz) + 0.1;

        if (!hasBlocks(layout, sweepMinX, sweepMinY, sweepMinZ, sweepMaxX, sweepMaxY, sweepMaxZ)) return null;

        double ry = sweepY(layout, x0, y0, z0, x1, y1, z1, dy);
        double ny0 = y0 + ry, ny1 = y1 + ry;

        boolean zFirst = Math.abs(dx) < Math.abs(dz);
        double rx, rz;
        if (zFirst) {
            rz = sweepZ(layout, x0, ny0, z0, x1, ny1, z1, dz);
            rx = sweepX(layout, x0, ny0, z0 + rz, x1, ny1, z1 + rz, dx);
        } else {
            rx = sweepX(layout, x0, ny0, z0, x1, ny1, z1, dx);
            rz = sweepZ(layout, x0 + rx, ny0, z0, x1 + rx, ny1, z1, dz);
        }

        boolean hitHoriz = Math.abs(rx - dx) > EPS || Math.abs(rz - dz) > EPS;
        boolean grounded = onGround || (dy < -EPS && Math.abs(ry - dy) > EPS);
        if (stepHeight > 0.05 && hitHoriz && grounded) {
            // Try stepping up stairs/slabs in local coordinates
            double upY = sweepY(layout, x0, y0, z0, x1, y1, z1, stepHeight);
            if (upY > 0.05) {
                double sy0 = y0 + upY, sy1 = y1 + upY;
                double sx, sz;
                if (zFirst) {
                    sz = sweepZ(layout, x0, sy0, z0, x1, sy1, z1, dz);
                    sx = sweepX(layout, x0, sy0, z0 + sz, x1, sy1, z1 + sz, dx);
                } else {
                    sx = sweepX(layout, x0, sy0, z0, x1, sy1, z1, dx);
                    sz = sweepZ(layout, x0 + sx, sy0, z0, x1 + sx, sy1, z1, dz);
                }
                if (sx * sx + sz * sz > rx * rx + rz * rz + 1e-6) {
                    double downY = sweepY(layout, x0 + sx, sy0, z0 + sz, x1 + sx, sy1, z1 + sz, -upY + Math.min(0, dy));
                    return new double[]{sx, upY + downY, sz};
                }
            }
        }
        return new double[]{rx, ry, rz};
    }

    /** Exact local-space floor height (in local Y) under an entity's footprint, or NaN if not supported. */
    static double localFloorY(DeckLayout layout, double lx, double ly, double lz, double r) {
        double x0 = lx - r, x1 = lx + r, z0 = lz - r, z1 = lz + r;
        int ix0 = (int) Math.floor(x0 + 0.5), ix1 = (int) Math.floor(x1 + 0.5);
        int iz0 = (int) Math.floor(z0 + 0.5), iz1 = (int) Math.floor(z1 + 0.5);
        int iy0 = Math.max(layout.bottom, (int) Math.floor(ly - 1.1));
        int iy1 = Math.min(layout.top, (int) Math.floor(ly + 0.6));
        double best = Double.NaN;
        var key = new BlockPos.MutableBlockPos();
        for (int x = ix0; x <= ix1; x++) {
            for (int z = iz0; z <= iz1; z++) {
                for (int y = iy0; y <= iy1; y++) {
                    var part = layout.at.get(key.set(x, y, z));
                    if (part == null) continue;
                    var boxes = layout.shapes.get(part.state());
                    if (boxes == null || boxes.isEmpty()) continue;
                    for (var b : boxes) {
                        double bx0 = x - 0.5 + b.minX, bx1 = x - 0.5 + b.maxX;
                        double bz0 = z - 0.5 + b.minZ, bz1 = z - 0.5 + b.maxZ;
                        if (x1 <= bx0 + EPS || x0 >= bx1 - EPS || z1 <= bz0 + EPS || z0 >= bz1 - EPS) continue;
                        double top = y + b.maxY;
                        if (top >= ly - 0.38 && top <= ly + 0.54 && (Double.isNaN(best) || top > best)) {
                            // Verify standing headroom above this floor so entities underneath/beside hull walls never snap up through textures
                            if (!hasSolidOverlap(layout, x0 + 0.04, top + 0.06, z0 + 0.04, x1 - 0.04, top + 1.55, z1 - 0.04)) {
                                best = top;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    private static boolean hasSolidOverlap(DeckLayout layout,
            double x0, double y0, double z0, double x1, double y1, double z1) {
        if (x1 <= x0 || z1 <= z0) return false;
        int ix0 = (int) Math.floor(x0 + 0.5), ix1 = (int) Math.floor(x1 + 0.5);
        int iz0 = (int) Math.floor(z0 + 0.5), iz1 = (int) Math.floor(z1 + 0.5);
        int iy0 = Math.max(layout.bottom, (int) Math.floor(y0));
        int iy1 = Math.min(layout.top, (int) Math.floor(y1));
        var key = new BlockPos.MutableBlockPos();
        for (int x = ix0; x <= ix1; x++) {
            for (int z = iz0; z <= iz1; z++) {
                for (int y = iy0; y <= iy1; y++) {
                    var part = layout.at.get(key.set(x, y, z));
                    if (part == null) continue;
                    for (var b : layout.shapes.get(part.state())) {
                        double bx0 = x - 0.5 + b.minX, bx1 = x - 0.5 + b.maxX;
                        double by0 = y + b.minY, by1 = y + b.maxY;
                        double bz0 = z - 0.5 + b.minZ, bz1 = z - 0.5 + b.maxZ;
                        if (x1 > bx0 + EPS && x0 < bx1 - EPS && y1 > by0 + EPS && y0 < by1 - EPS && z1 > bz0 + EPS && z0 < bz1 - EPS) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasBlocks(DeckLayout layout,
            double x0, double y0, double z0, double x1, double y1, double z1) {
        int ix0 = (int) Math.floor(x0 + 0.5), ix1 = (int) Math.floor(x1 + 0.5);
        int iz0 = (int) Math.floor(z0 + 0.5), iz1 = (int) Math.floor(z1 + 0.5);
        int iy0 = Math.max(layout.bottom, (int) Math.floor(y0));
        int iy1 = Math.min(layout.top, (int) Math.floor(y1));
        var key = new BlockPos.MutableBlockPos();
        for (int x = ix0; x <= ix1; x++) {
            for (int z = iz0; z <= iz1; z++) {
                for (int y = iy0; y <= iy1; y++) {
                    var part = layout.at.get(key.set(x, y, z));
                    if (part != null && !layout.shapes.get(part.state()).isEmpty()) return true;
                }
            }
        }
        return false;
    }

    private static double sweepY(DeckLayout layout,
            double x0, double y0, double z0, double x1, double y1, double z1, double dy) {
        int ix0 = (int) Math.floor(x0 + 0.5), ix1 = (int) Math.floor(x1 + 0.5);
        int iz0 = (int) Math.floor(z0 + 0.5), iz1 = (int) Math.floor(z1 + 0.5);
        int iy0 = Math.max(layout.bottom, (int) Math.floor(Math.min(y0, y0 + dy) - 0.2));
        int iy1 = Math.min(layout.top, (int) Math.floor(Math.max(y1, y1 + dy)));
        var key = new BlockPos.MutableBlockPos();
        for (int x = ix0; x <= ix1; x++) {
            for (int z = iz0; z <= iz1; z++) {
                for (int y = iy0; y <= iy1; y++) {
                    var part = layout.at.get(key.set(x, y, z));
                    if (part == null) continue;
                    for (var b : layout.shapes.get(part.state())) {
                        double bx0 = x - 0.5 + b.minX, bx1 = x - 0.5 + b.maxX;
                        double bz0 = z - 0.5 + b.minZ, bz1 = z - 0.5 + b.maxZ;
                        if (x1 <= bx0 + EPS || x0 >= bx1 - EPS || z1 <= bz0 + EPS || z0 >= bz1 - EPS) continue;
                        double by0 = y + b.minY, by1 = y + b.maxY;
                        if (dy > 0 && y1 <= by0 + EPS) {
                            double d = by0 - y1;
                            if (d < dy) dy = d;
                        } else if (dy <= 0 && y0 >= by1 - 0.14) {
                            double d = by1 - y0;
                            if (d > dy) dy = d;
                        }
                    }
                }
            }
        }
        return dy;
    }

    private static double sweepX(DeckLayout layout,
            double x0, double y0, double z0, double x1, double y1, double z1, double dx) {
        if (Math.abs(dx) < 1e-7) return 0;
        int ix0 = (int) Math.floor(Math.min(x0, x0 + dx) + 0.5);
        int ix1 = (int) Math.floor(Math.max(x1, x1 + dx) + 0.5);
        int iz0 = (int) Math.floor(z0 + 0.5), iz1 = (int) Math.floor(z1 + 0.5);
        int iy0 = Math.max(layout.bottom, (int) Math.floor(y0));
        int iy1 = Math.min(layout.top, (int) Math.floor(y1));
        var key = new BlockPos.MutableBlockPos();
        for (int x = ix0; x <= ix1; x++) {
            for (int z = iz0; z <= iz1; z++) {
                for (int y = iy0; y <= iy1; y++) {
                    var part = layout.at.get(key.set(x, y, z));
                    if (part == null) continue;
                    for (var b : layout.shapes.get(part.state())) {
                        double by0 = y + b.minY, by1 = y + b.maxY;
                        double bz0 = z - 0.5 + b.minZ, bz1 = z - 0.5 + b.maxZ;
                        if (y1 <= by0 + EPS || y0 >= by1 - 0.025 || z1 <= bz0 + EPS || z0 >= bz1 - EPS) continue;
                        double bx0 = x - 0.5 + b.minX, bx1 = x - 0.5 + b.maxX;
                        if (dx > 0 && x1 <= bx0 + EPS) {
                            double d = bx0 - x1;
                            if (d < dx) dx = d;
                        } else if (dx < 0 && x0 >= bx1 - EPS) {
                            double d = bx1 - x0;
                            if (d > dx) dx = d;
                        }
                    }
                }
            }
        }
        return dx;
    }

    private static double sweepZ(DeckLayout layout,
            double x0, double y0, double z0, double x1, double y1, double z1, double dz) {
        if (Math.abs(dz) < 1e-7) return 0;
        int ix0 = (int) Math.floor(x0 + 0.5), ix1 = (int) Math.floor(x1 + 0.5);
        int iz0 = (int) Math.floor(Math.min(z0, z0 + dz) + 0.5);
        int iz1 = (int) Math.floor(Math.max(z1, z1 + dz) + 0.5);
        int iy0 = Math.max(layout.bottom, (int) Math.floor(y0));
        int iy1 = Math.min(layout.top, (int) Math.floor(y1));
        var key = new BlockPos.MutableBlockPos();
        for (int x = ix0; x <= ix1; x++) {
            for (int z = iz0; z <= iz1; z++) {
                for (int y = iy0; y <= iy1; y++) {
                    var part = layout.at.get(key.set(x, y, z));
                    if (part == null) continue;
                    for (var b : layout.shapes.get(part.state())) {
                        double by0 = y + b.minY, by1 = y + b.maxY;
                        double bx0 = x - 0.5 + b.minX, bx1 = x - 0.5 + b.maxX;
                        if (y1 <= by0 + EPS || y0 >= by1 - 0.025 || x1 <= bx0 + EPS || x0 >= bx1 - EPS) continue;
                        double bz0 = z - 0.5 + b.minZ, bz1 = z - 0.5 + b.maxZ;
                        if (dz > 0 && z1 <= bz0 + EPS) {
                            double d = bz0 - z1;
                            if (d < dz) dz = d;
                        } else if (dz < 0 && z0 >= bz1 - EPS) {
                            double d = bz1 - z0;
                            if (d > dz) dz = d;
                        }
                    }
                }
            }
        }
        return dz;
    }
}
