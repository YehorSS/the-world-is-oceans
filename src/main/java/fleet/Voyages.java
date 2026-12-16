package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;

final class Voyages {
    static final String[] NAMES = {
        "sloop", "cutter", "schooner", "brig", "caravel", "galleon", "frigate", "liner",
        "junk", "brigantine", "yacht", "proa", "end_ship"
    };
    private static final int[] LENGTH = {14, 14, 14, 14, 14, 14, 14, 14, 14, 14, 14, 14, 15};

    private static final double[] FLOAT_OFFSET = new double[NAMES.length];

    /** Exact helm Y offset above sea level so each NPC vessel floats at its real Archimedes waterline (dry main deck!). */
    static double floatOffset(int kind) {
        int k = Math.clamp(kind, 0, NAMES.length - 1);
        if (FLOAT_OFFSET[k] == 0.0) {
            var h = new Hydrostatics(model(k));
            FLOAT_OFFSET[k] = Math.max(1.35, -h.equilibriumY() + 0.35);
        }
        return FLOAT_OFFSET[k];
    }

    static List<Part> model(int kind) {
        int k = Math.clamp(kind, 0, NAMES.length - 1);
        return switch (k) {
            // 0: Bermuda Sloop (Vanilla Birch/Oak shipwreck hull + Bermuda sails + Jib)
            case 0 -> VanillaHulls.shipwreck("rightsideup_full", 7, Fleet.bermudaSail, Fleet.bermudaSail, Fleet.jibSail, true, false, 0, Fleet.cannon);
            // 1: Coastal Cutter (Vanilla Oak/Spruce shipwreck hull + Gaff & Staysail + Jib)
            case 1 -> VanillaHulls.shipwreck("rightsideup_full", 4, Fleet.gaffSail, Fleet.staysail, Fleet.jibSail, true, false, 1, Fleet.cannon);
            // 2: Schooner (Vanilla Oak/Spruce shipwreck hull + Gaff & Bermuda + Jib)
            case 2 -> VanillaHulls.shipwreck("rightsideup_full", 0, Fleet.gaffSail, Fleet.bermudaSail, Fleet.jibSail, true, false, 2, Fleet.cannon);
            // 3: Merchant Brig (Vanilla 3-mast shipwreck with_mast + Square + Studding + Jib)
            case 3 -> VanillaHulls.shipwreck("with_mast", 4, Fleet.sail, Fleet.studdingSail, Fleet.jibSail, false, false, 2, Fleet.cannon);
            // 4: Mediterranean Caravel (Vanilla Jungle/Spruce shipwreck + 3 Lateen sails + Jib)
            case 4 -> VanillaHulls.shipwreck("rightsideup_full", 1, Fleet.lateenSail, Fleet.lateenSail, Fleet.jibSail, true, false, 2, Fleet.cannon);
            // 5: Royal Galleon (Vanilla Dark Oak/Spruce with_mast + Square + Lateen mizzen + Culverins)
            case 5 -> VanillaHulls.shipwreck("with_mast", 3, Fleet.sail, Fleet.lateenSail, Fleet.jibSail, false, true, 3, Fleet.longCannon);
            // 6: Naval Frigate (Vanilla Dark Oak/Spruce with_mast + Square + Gaff mizzen + Culverins)
            case 6 -> VanillaHulls.shipwreck("with_mast", 6, Fleet.sail, Fleet.gaffSail, Fleet.jibSail, false, true, 4, Fleet.longCannon);
            // 7: Ship of the Line (Vanilla Dark Oak/Jungle with_mast + Square + Studding + Spinnaker + Heavy Mortars)
            case 7 -> VanillaHulls.shipwreck("with_mast", 2, Fleet.sail, Fleet.studdingSail, Fleet.spinnakerSail, false, false, 4, Fleet.heavyMortar);
            // 8: Eastern War Junk (Vanilla Jungle/Spruce shipwreck + 3 battened Junk sails)
            case 8 -> VanillaHulls.shipwreck("rightsideup_full", 5, Fleet.junkSail, Fleet.junkSail, null, true, false, 2, Fleet.cannon);
            // 9: Nordic Storm Brigantine (Vanilla Dark Oak shipwreck + Square foremast + Storm Sail + Staysail)
            case 9 -> VanillaHulls.shipwreck("rightsideup_full", 3, Fleet.sail, Fleet.stormSail, Fleet.staysail, false, true, 2, Fleet.cannon);
            // 10: Racing Yacht (Vanilla Birch/Oak shipwreck + Bermuda sails + Spinnaker)
            case 10 -> VanillaHulls.shipwreck("rightsideup_full", 7, Fleet.bermudaSail, Fleet.bermudaSail, Fleet.spinnakerSail, true, false, 0, Fleet.cannon);
            // 11: Polynesian Proa (Vanilla Jungle shipwreck + twin Crab-Claw sails)
            case 11 -> VanillaHulls.shipwreck("rightsideup_full", 1, Fleet.crabClawSail, Fleet.crabClawSail, null, true, false, 0, Fleet.cannon);
            // 12: Vanilla End Ship (Mojang end_city/ship.nbt + Dragon Head + Square/Studding + Spinnaker + Culverins)
            default -> VanillaHulls.endShip(Fleet.sail, Fleet.spinnakerSail, Fleet.longCannon);
        };
    }

    /** Spawn purposeful, rarer merchant/patrol vessels (4-6x rarer than 1.3.0; tied to real ports when available). */
    static void trySpawn(ServerLevel level, BlockPos near) {
        var random = level.getRandom();
        if (random.nextInt(4) != 0) return;
        if (Math.abs(near.getY() - level.getSeaLevel()) > 45 ||
            !level.getEntitiesOfClass(Ship.class, new AABB(near).inflate(260), s -> s.voyage >= 0).isEmpty()) return;

        var eco = Economy.get(level);
        if (eco.towns.isEmpty()) return; // NPC ships ONLY sail on real trade routes between ports (never aimless wandering)
        BlockPos destPort = null;
        int cargoGood = random.nextInt(Economy.GOODS);
        var ports = new ArrayList<>(eco.towns.keySet());
        for (int tries = 0; tries < 4 && destPort == null; tries++) {
            long targetKey = ports.get(random.nextInt(ports.size()));
            BlockPos cand = BlockPos.of(targetKey);
            if (cand.distSqr(near) > 80 * 80) destPort = cand;
        }
        if (destPort == null) return;

        for (int n = 0; n < 6; n++) {
            double a = random.nextDouble() * 2 * Math.PI;
            var p = new BlockPos(near.getX() + (int) (Math.cos(a) * 76), level.getSeaLevel(),
                near.getZ() + (int) (Math.sin(a) * 76));
            if (!level.isLoaded(p) || !level.getBlockState(p.below()).is(Blocks.WATER)) continue;
            int kind = random.nextInt(NAMES.length);
            float yaw = (float) Math.toDegrees(Math.atan2(-(destPort.getX() - p.getX()), destPort.getZ() - p.getZ()));
            if (!navigable(level, p.getCenter(), yaw, kind)) continue;
            Ship s = new Ship(Fleet.ship, level);
            s.setVoyage(kind);
            s.setPos(p.getX() + 0.5, p.getY() + floatOffset(kind), p.getZ() + 0.5);
            s.setYRot(yaw);
            // Populate NPC vessel with a visible living crew (Captain + Sailors)
            s.crew.add(Crew.Member.hire(s, Crew.Role.CAPTAIN, 0));
            s.crew.add(Crew.Member.hire(s, Crew.Role.SAILOR, 1));
            s.crew.add(Crew.Member.hire(s, Crew.Role.GUNNER, 2));
            s.caravanDest = destPort;
            s.caravanId = "trader:" + cargoGood;
            s.setCustomName(Component.translatable("fleet.traderName",
                Component.translatable("fleet." + NAMES[kind]),
                Component.translatable("fleet.good" + cargoGood)));
            level.addFreshEntity(s);
            return;
        }
    }

    static Ship spawnCaravan(ServerLevel level, BlockPos from, BlockPos to, Economy.Route route) {
        int kind = 3; // Merchant Brig
        float heading = (float) Math.toDegrees(Math.atan2(-(to.getX() - from.getX()), to.getZ() - from.getZ()));
        for (int dist : new int[]{32, 42, 52}) {
            for (int deg = 0; deg < 360; deg += 45) {
                double rad = Math.toRadians(heading + deg);
                var p = new BlockPos(from.getX() + (int) (-Math.sin(rad) * dist), level.getSeaLevel(),
                    from.getZ() + (int) (Math.cos(rad) * dist));
                if (!level.isLoaded(p) || !level.getBlockState(p.below()).is(Blocks.WATER)) continue;
                if (!navigable(level, p.getCenter(), heading, kind)) continue;
                Ship s = new Ship(Fleet.ship, level);
                s.setVoyage(kind);
                s.caravanId = route.id;
                s.caravanDest = to;
                s.setPos(p.getX() + 0.5, p.getY() + floatOffset(kind), p.getZ() + 0.5);
                s.setYRot(heading);
                s.crew.add(Crew.Member.hire(s, Crew.Role.CAPTAIN, 0));
                s.crew.add(Crew.Member.hire(s, Crew.Role.SAILOR, 1));
                s.setCustomName(Component.translatable("fleet.caravanName",
                    Component.translatable("fleet.good" + route.good)));
                level.addFreshEntity(s);
                return s;
            }
        }
        return null;
    }

    static boolean navigable(ServerLevel world, Vec3 at, float yaw, int kind) {
        int len = LENGTH[Math.clamp(kind, 0, LENGTH.length - 1)];
        for (int z = -4; z <= len * 2; z += 3) for (int x = -3; x <= 3; x += 3) {
            Vec3 v = at.add(new Vec3(x, 0, z).yRot((float) -Math.toRadians(yaw)));
            var p = BlockPos.containing(v.x, world.getSeaLevel(), v.z);
            if (!world.isLoaded(p) || !world.getWorldBorder().isWithinBounds(p) ||
                !world.getBlockState(p.below()).is(Blocks.WATER) || !world.getBlockState(p).isAir()
                || !world.getBlockState(p.above(2)).isAir()) return false;
        }
        return true;
    }

    static void advance(Ship ship, ServerLevel world) {
        if (!ship.caravanId.isEmpty() && ship.caravanDest != null) {
            double distSq = ship.position().distanceToSqr(ship.caravanDest.getCenter());
            if (distSq <= 34 * 34) {
                var eco = Economy.get(world);
                if (ship.caravanId.startsWith("trader:")) {
                    int g = Math.clamp(Integer.parseInt(ship.caravanId.substring(7)), 0, Economy.GOODS - 1);
                    var city = eco.towns.get(ship.caravanDest.asLong());
                    if (city != null) {
                        city.ensure(ship.caravanDest.asLong());
                        city.stock[g] = Math.min(city.cap(), city.stock[g] + 2);
                        city.trade++;
                        eco.setDirty();
                    }
                } else {
                    eco.routes.stream().filter(r -> ship.caravanId.equals(r.id)).findFirst()
                        .ifPresent(r -> eco.completeCaravan(world, r));
                }
                ship.discard();
                return;
            }
        }
        if (ship.tickCount % 200 == 0 && world.getNearestPlayer(ship, 160) == null) { ship.discard(); return; }
        float yaw = ship.getYRot();
        Vec3 forward = new Vec3(0, 0, 1).yRot((float) -Math.toRadians(yaw));
        var sea = SeaPhysics.forLevel(world);
        var pos = ship.position();
        int len = LENGTH[Math.clamp(ship.voyage, 0, LENGTH.length - 1)];
        var bow = forward.scale(len * .64);
        var beam = new Vec3(forward.z * 2, 0, -forward.x * 2);
        double front = sea.height(pos.x + bow.x, pos.z + bow.z), back = sea.height(pos.x - bow.x, pos.z - bow.z);
        double port = sea.height(pos.x + beam.x, pos.z + beam.z), starboard = sea.height(pos.x - beam.x, pos.z - beam.z);
        double targetY = world.getSeaLevel() + floatOffset(ship.voyage) + (front + back + port + starboard) / 4;
        double rise = (targetY - pos.y) * .13;
        ship.voyageHeave += rise;
        ship.setPos(pos.add(0, rise, 0));
        ship.attitude((float) Math.clamp(ship.roll() * .86 + .14 * (port - starboard) / 4, -.17, .17),
            (float) Math.clamp(ship.pitch() * .86 + .14 * (front - back) / (2 * bow.length()), -.17, .17));
        if (ship.tickCount % 10 == 0) {
            boolean open = navigable(world, ship.position().add(forward.scale(4)), yaw, ship.voyage);
            ship.turning = !open;
            if (!open && ++ship.stuck > 100) { ship.discard(); return; }
            if (open) ship.stuck = 0;
        }
        var wind = ship.wind();
        if (ship.turning) {
            ship.setDeltaMovement(Vec3.ZERO);
            ship.setYRot(yaw + 1.5f);
            return;
        }
        if (!ship.caravanId.isEmpty() && ship.caravanDest != null) {
            float targetYaw = (float) Math.toDegrees(Math.atan2(-(ship.caravanDest.getX() - pos.x), ship.caravanDest.getZ() - pos.z));
            float diff = net.minecraft.util.Mth.wrapDegrees(targetYaw - yaw);
            ship.setYRot(yaw + Math.clamp(diff, -2.0f, 2.0f));
        } else {
            var offWind = wind.relative(yaw + 180d);
            if (Math.abs(offWind) > 115) ship.setYRot(yaw + Math.copySign(1.25f, (float) offWind));
        }
        int yard = wind.bestYard(ship.bearing());
        ship.trim(4, yard);
        double goal = wind.speedPerTick(ship.bearing(), yard, ship.area(ship.drop()), ship.mass());
        double speed = ship.getDeltaMovement().horizontalDistance();
        speed += (goal * sea.resistance(pos, Math.toRadians(yaw)) - speed) * Sailing.response(ship.mass(), 3);
        var movement = forward.scale(speed);
        ship.setDeltaMovement(movement);
        ship.setPos(ship.position().add(movement));
    }
}
