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
        "junk", "brigantine", "yacht", "proa"
    };
    private static final int[] LENGTH = {6, 8, 10, 11, 12, 14, 15, 16, 12, 11, 9, 8};

    static List<Part> model(int kind) {
        int k = Math.clamp(kind, 0, NAMES.length - 1);
        return switch (k) {
            // 0: Bermuda Sloop (birch/oak, triangular Bermuda sail + Jib)
            case 0 -> Shipyard.buildVessel(5, 2, 1, 1, 0, new Shipyard.VesselSpec(
                Blocks.STRIPPED_BIRCH_WOOD, Blocks.OAK_LOG, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.LIGHT_BLUE_TERRACOTTA,
                Fleet.bermudaSail, Fleet.bermudaSail, Fleet.jibSail, true, false, false, false, Fleet.cannon), false);
            // 1: Fast Cutter (dark oak & cyan, Gaff sail + Jib, 1 cannon/side)
            case 1 -> Shipyard.buildVessel(7, 2, 2, 1, 1, new Shipyard.VesselSpec(
                Blocks.STRIPPED_SPRUCE_WOOD, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.CYAN_TERRACOTTA,
                Fleet.gaffSail, Fleet.staysail, Fleet.jibSail, true, false, false, false, Fleet.cannon), false);
            // 2: Two-Mast Schooner (white & spruce, Gaff + Bermuda fore-and-aft + Jib, quarterdeck)
            case 2 -> Shipyard.buildVessel(9, 3, 2, 2, 2, new Shipyard.VesselSpec(
                Blocks.STRIPPED_OAK_WOOD, Blocks.SPRUCE_LOG, Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.WHITE_TERRACOTTA,
                Fleet.gaffSail, Fleet.bermudaSail, Fleet.jibSail, true, false, true, false, Fleet.cannon), false);
            // 3: Merchant Brig (oak & gold-ochre, Square + Studding sails + Jib, crow's nest)
            case 3 -> Shipyard.buildVessel(10, 3, 2, 2, 2, new Shipyard.VesselSpec(
                Blocks.STRIPPED_OAK_WOOD, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.YELLOW_TERRACOTTA,
                Fleet.sail, Fleet.studdingSail, Fleet.jibSail, false, false, true, true, Fleet.cannon), false);
            // 4: Mediterranean Caravel (acacia & terracotta, 3 Lateen sails, ornate stern castle)
            case 4 -> Shipyard.buildVessel(11, 3, 2, 3, 2, new Shipyard.VesselSpec(
                Blocks.STRIPPED_ACACIA_WOOD, Blocks.ACACIA_LOG, Blocks.OAK_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.TERRACOTTA,
                Fleet.lateenSail, Fleet.lateenSail, Fleet.jibSail, true, false, true, false, Fleet.cannon), false);
            // 5: Royal Galleon (dark oak & crimson/gold, Square + Studding + Lateen mizzen + Culverins)
            case 5 -> Shipyard.buildVessel(13, 4, 3, 3, 3, new Shipyard.VesselSpec(
                Blocks.STRIPPED_DARK_OAK_WOOD, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.RED_TERRACOTTA,
                Fleet.sail, Fleet.lateenSail, Fleet.jibSail, false, true, true, true, Fleet.longCannon), false);
            // 6: Naval Frigate (navy blue & dark oak, Square + Studding + Gaff mizzen + Long Culverins)
            case 6 -> Shipyard.buildVessel(14, 4, 3, 3, 4, new Shipyard.VesselSpec(
                Blocks.STRIPPED_SPRUCE_WOOD, Blocks.DARK_OAK_LOG, Blocks.OAK_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.BLUE_TERRACOTTA,
                Fleet.sail, Fleet.gaffSail, Fleet.jibSail, false, true, true, true, Fleet.longCannon), false);
            // 7: Ship of the Line (flagship: black/gold hull, Square + Studding + Spinnaker bow + Heavy Mortars)
            case 7 -> Shipyard.buildVessel(15, 4, 3, 3, 4, new Shipyard.VesselSpec(
                Blocks.DARK_OAK_PLANKS, Blocks.POLISHED_DEEPSLATE, Blocks.SPRUCE_PLANKS, Blocks.DEEPSLATE_BRICKS, Blocks.GOLD_BLOCK,
                Fleet.sail, Fleet.studdingSail, Fleet.spinnakerSail, false, false, true, true, Fleet.heavyMortar), false);
            // 8: Eastern War Junk (mangrove & red/gold, 3 battened Junk sails)
            case 8 -> Shipyard.buildVessel(11, 3, 2, 3, 2, new Shipyard.VesselSpec(
                Blocks.STRIPPED_MANGROVE_WOOD, Blocks.MANGROVE_LOG, Blocks.ACACIA_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.RED_TERRACOTTA,
                Fleet.junkSail, Fleet.junkSail, null, true, false, true, false, Fleet.cannon), false);
            // 9: Nordic Storm Brigantine (deepslate & spruce, Square foremast + reinforced Storm Sail + Staysail)
            case 9 -> Shipyard.buildVessel(10, 3, 2, 2, 2, new Shipyard.VesselSpec(
                Blocks.SPRUCE_PLANKS, Blocks.DEEPSLATE_BRICKS, Blocks.DARK_OAK_PLANKS, Blocks.POLISHED_DEEPSLATE, Blocks.ORANGE_TERRACOTTA,
                Fleet.sail, Fleet.stormSail, Fleet.staysail, false, true, true, true, Fleet.cannon), false);
            // 10: Racing Yacht (white quartz/birch & cyan, tall Bermuda sail + ballooning Spinnaker)
            case 10 -> Shipyard.buildVessel(8, 2, 2, 1, 0, new Shipyard.VesselSpec(
                Blocks.QUARTZ_BLOCK, Blocks.STRIPPED_BIRCH_WOOD, Blocks.BIRCH_PLANKS, Blocks.SMOOTH_QUARTZ, Blocks.CYAN_TERRACOTTA,
                Fleet.bermudaSail, Fleet.bermudaSail, Fleet.spinnakerSail, true, false, false, false, Fleet.cannon), false);
            // 11: Polynesian Proa (jungle/bamboo & sand-gold, twin exotic Crab-Claw sails)
            default -> Shipyard.buildVessel(8, 2, 1, 2, 0, new Shipyard.VesselSpec(
                Blocks.STRIPPED_JUNGLE_WOOD, Blocks.BAMBOO_BLOCK, Blocks.BAMBOO_PLANKS, Blocks.JUNGLE_PLANKS, Blocks.YELLOW_TERRACOTTA,
                Fleet.crabClawSail, Fleet.crabClawSail, null, true, false, false, false, Fleet.cannon), false);
        };
    }

    /** Spawn purposeful, rarer merchant/patrol vessels (4-6x rarer than 1.3.0; tied to real ports when available). */
    static void trySpawn(ServerLevel level, BlockPos near) {
        var random = level.getRandom();
        if (random.nextInt(4) != 0) return;
        if (Math.abs(near.getY() - level.getSeaLevel()) > 45 ||
            !level.getEntitiesOfClass(Ship.class, new AABB(near).inflate(260), s -> s.voyage >= 0).isEmpty()) return;

        var eco = Economy.get(level);
        BlockPos destPort = null;
        int cargoGood = random.nextInt(Economy.GOODS);
        if (!eco.towns.isEmpty()) {
            var ports = new ArrayList<>(eco.towns.keySet());
            long targetKey = ports.get(random.nextInt(ports.size()));
            BlockPos cand = BlockPos.of(targetKey);
            if (cand.distSqr(near) > 80 * 80) destPort = cand;
        }

        for (int n = 0; n < 6; n++) {
            double a = random.nextDouble() * 2 * Math.PI;
            var p = new BlockPos(near.getX() + (int) (Math.cos(a) * 76), level.getSeaLevel(),
                near.getZ() + (int) (Math.sin(a) * 76));
            if (!level.isLoaded(p) || !level.getBlockState(p.below()).is(Blocks.WATER)) continue;
            int kind = random.nextInt(NAMES.length);
            float yaw = destPort != null
                ? (float) Math.toDegrees(Math.atan2(-(destPort.getX() - p.getX()), destPort.getZ() - p.getZ()))
                : random.nextInt(4) * 90;
            if (!navigable(level, p.getCenter(), yaw, kind)) continue;
            Ship s = new Ship(Fleet.ship, level);
            s.setVoyage(kind);
            s.setPos(p.getX() + 0.5, p.getY() + 1.35, p.getZ() + 0.5);
            s.setYRot(yaw);
            if (destPort != null) {
                s.caravanDest = destPort;
                s.caravanId = "trader:" + cargoGood;
                s.setCustomName(Component.translatable("fleet.traderName",
                    Component.translatable("fleet." + NAMES[kind]),
                    Component.translatable("fleet.good" + cargoGood)));
            } else {
                s.setCustomName(Component.translatable("fleet.patrolName",
                    Component.translatable("fleet." + NAMES[kind])));
            }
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
                s.setPos(p.getX() + 0.5, p.getY() + 1.35, p.getZ() + 0.5);
                s.setYRot(heading);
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
        double rise = ((front + back + port + starboard) / 4 - ship.voyageHeave) * .13;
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
