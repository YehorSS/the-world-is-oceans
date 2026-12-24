package fleet;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

/**
 * Real naval-architecture shipwright engine for 15 distinct vessel classes (1..15).
 * Uses authentic shipbuilding construction:
 *  - Full-length keel, raked stempost with 3D cutwater wedges & carved figurehead, sternpost with underwater rudder
 *  - Rib frames (шпангоуты) every 3 blocks + transverse watertight bulkheads creating sealed buoyancy compartments
 *  - Smooth cosine/power hull lines with deadrise at keel, bow flare, and upper-deck tumblehome on heavy ships
 *  - Longitudinal deck sheer (forecastle & quarterdeck/poop castle), cabins with bunks/windows/galleries, cargo holds, gunports
 *  - Helm always placed at local (0, 0, 0) with guaranteed dry standing clearance at (0, 0, -1..-2)
 */
final class NavalArchitect {
    static final int COUNT = 17;
    static final String[] KEYS = {
        "skiff", "sloop", "cutter", "proa", "yacht",
        "schooner", "longship", "xebec", "caravel", "bomb_ketch",
        "brig", "fluyt", "junk", "frigate", "liner", "steam_corvette", "motor_launch"
    };
    private static final int[] PRICES = {
        12, 32, 54, 72, 92,
        115, 138, 162, 188, 215,
        245, 275, 315, 385, 495, 440, 340
    };
    private static final Map<Integer, List<Part>> CACHE = new ConcurrentHashMap<>();

    static int price(int cls) {
        return PRICES[Math.clamp(cls, 1, COUNT) - 1];
    }

    static int maxClassForTier(int tier) {
        return COUNT; // All 15 vessel classes available at every shipyard
    }

    static List<Part> build(int cls) {
        int c = Math.clamp(cls, 1, COUNT);
        return new ArrayList<>(CACHE.computeIfAbsent(c, NavalArchitect::construct));
    }

    /** Exact local Y of the walking surface of the lowest main waist deck for dry-freeboard verification. */
    static double mainDeckTopY(int cls) {
        return switch (Math.clamp(cls, 1, COUNT)) {
            case 6, 8, 10, 11, 14, 16 -> -2.0; // poopDecks == 1 (mainFloorY = -3 -> top = -2.0)
            case 9, 12, 13, 15 -> -4.0;        // poopDecks == 2 (mainFloorY = -5 -> top = -4.0)
            default -> 0.0;                    // poopDecks == 0 (mainFloorY = -1 -> top = 0.0)
        };
    }

    private record Blueprint(
        int halfLen, int maxBeam, int holdDepth, boolean tumblehome, boolean forecastle, int poopDecks,
        boolean figurehead, int bowspritLen,
        Block hull, Block keel, Block frame, Block deck, Block trim, Block stair, Block slab, Block fence,
        int rigStyle, Block mainSail, Block secSail, Block bowSail,
        int broadsidePairs, int lowerGunPairs, Block cannonType, boolean bowMortars, int cargoRole
    ) {}
    // rigStyle: 0=single fore-aft, 1=2-mast fore-aft, 2=3-mast fore-aft (lateen/junk),
    //           3=longship single square+storm, 4=2-mast brig square+studding, 5=2-mast mixed (square+gaff/storm),
    //           6=3-mast full-rigged (square+mizzen), 7=3-mast 1st-rate triple-tier square+studding
    // cargoRole: 0=light/scout, 1=explorer/cabin, 2=merchant cargo hold, 3=warship

    private static List<Part> construct(int cls) {
        if (cls == 4) return buildCatamaran();
        if (cls == 17) return buildMotorLaunch();
        Blueprint bp = switch (cls) {
            // 1: Fishing Skiff (8x3 compact workboat with 3D cutwater prow, sprit sail & catch barrel)
            case 1 -> new Blueprint(4, 1, 1, false, false, 0, false, 0,
                Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_LOG, Blocks.OAK_PLANKS, Blocks.SPRUCE_LOG,
                Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE,
                0, Fleet.spritSail, null, null, 0, 0, Fleet.cannon, false, 0);
            // 2: Dispatch Sloop (15x5, tall Bermuda sail + jib)
            case 2 -> new Blueprint(7, 2, 2, false, false, 0, false, 3,
                Blocks.BIRCH_PLANKS, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS,
                Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE,
                0, Fleet.bermudaSail, null, Fleet.jibSail, 0, 0, Fleet.cannon, false, 1);
            // 3: Revenue Cutter (19x7, Gaff + Staysail + Jib, 2 cannons)
            case 3 -> new Blueprint(9, 3, 2, false, true, 0, false, 4,
                Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_PLANKS, Blocks.OAK_PLANKS, Blocks.DARK_OAK_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_FENCE,
                0, Fleet.gaffSail, Fleet.staysail, Fleet.jibSail, 1, 0, Fleet.cannon, false, 3);
            // 5: Regatta Yacht (23x7, white/birch sleek hull, deep keel, Bermuda + Spinnaker)
            case 5 -> new Blueprint(11, 3, 3, false, false, 0, true, 4,
                Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_LOG, Blocks.STRIPPED_BIRCH_LOG, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS,
                Blocks.BIRCH_STAIRS, Blocks.BIRCH_SLAB, Blocks.BIRCH_FENCE,
                0, Fleet.bermudaSail, null, Fleet.spinnakerSail, 0, 0, Fleet.cannon, false, 1);
            // 6: Topsail Schooner (25x7, 2-mast Gaff + Bermuda + Jib, quarterdeck cabin, 4 cannons)
            case 6 -> new Blueprint(12, 3, 2, false, true, 1, true, 4,
                Blocks.OAK_PLANKS, Blocks.SPRUCE_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_PLANKS,
                Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE,
                1, Fleet.gaffSail, Fleet.bermudaSail, Fleet.jibSail, 2, 0, Fleet.cannon, false, 1);
            // 7: Nordic Longship (29x7, high dragon-like stem & stern, single wide Square + Storm sail, 4 cannons)
            case 7 -> new Blueprint(14, 3, 2, false, true, 0, true, 2,
                Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.CRIMSON_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE,
                3, Fleet.sail, Fleet.stormSail, null, 2, 0, Fleet.cannon, false, 3);
            // 8: Corsair Xebec (29x7, sleek acacia hull, overhanging stern, 3 Lateen sails, 6 long culverins)
            case 8 -> new Blueprint(14, 3, 2, false, true, 1, true, 5,
                Blocks.ACACIA_PLANKS, Blocks.DARK_OAK_LOG, Blocks.ACACIA_LOG, Blocks.OAK_PLANKS, Blocks.JUNGLE_PLANKS,
                Blocks.ACACIA_STAIRS, Blocks.ACACIA_SLAB, Blocks.ACACIA_FENCE,
                2, Fleet.lateenSail, Fleet.lateenSail, Fleet.jibSail, 3, 0, Fleet.longCannon, false, 3);
            // 9: Explorer Caravel (29x9, high 2-tier stern castle with gallery, 3 Lateen sails + jib, 4 cannons)
            case 9 -> new Blueprint(14, 4, 3, true, true, 2, true, 4,
                Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_LOG, Blocks.OAK_PLANKS, Blocks.DARK_OAK_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_FENCE,
                2, Fleet.lateenSail, Fleet.lateenSail, Fleet.jibSail, 2, 0, Fleet.cannon, false, 1);
            // 10: Siege Bomb Ketch (29x9, heavy dark-oak hull, 2 bow Heavy Mortars + 4 cannons, Storm + Staysail)
            case 10 -> new Blueprint(14, 4, 3, true, false, 1, true, 4,
                Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.STRIPPED_DARK_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.OAK_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE,
                5, Fleet.stormSail, Fleet.gaffSail, Fleet.staysail, 2, 0, Fleet.cannon, true, 3);
            // 11: Naval Brig (31x9, 2-mast double square + studding sails + jib, crow's nests, 8 cannons)
            case 11 -> new Blueprint(15, 4, 3, false, true, 1, true, 5,
                Blocks.OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.OAK_SLAB, Blocks.DARK_OAK_FENCE,
                4, Fleet.sail, Fleet.studdingSail, Fleet.jibSail, 4, 0, Fleet.cannon, false, 3);
            // 12: Dutch Merchant Fluyt (33x11, wide bulbous cargo hold with strong tumblehome, 12 cargo chests, 3 square masts)
            case 12 -> new Blueprint(16, 5, 3, true, true, 2, true, 4,
                Blocks.SPRUCE_PLANKS, Blocks.OAK_LOG, Blocks.DARK_OAK_LOG, Blocks.BIRCH_PLANKS, Blocks.OAK_PLANKS,
                Blocks.OAK_STAIRS, Blocks.SPRUCE_SLAB, Blocks.OAK_FENCE,
                6, Fleet.sail, Fleet.gaffSail, Fleet.jibSail, 2, 0, Fleet.cannon, false, 2);
            // 13: Imperial Treasure Junk (35x11, mangrove & bamboo hull, pagoda stern castle, 3 battened Junk sails, 8 cannons)
            case 13 -> new Blueprint(17, 5, 3, false, true, 2, true, 2,
                Blocks.MANGROVE_PLANKS, Blocks.MANGROVE_LOG, Blocks.CRIMSON_STEM, Blocks.BAMBOO_PLANKS, Blocks.CRIMSON_PLANKS,
                Blocks.MANGROVE_STAIRS, Blocks.BAMBOO_SLAB, Blocks.MANGROVE_FENCE,
                2, Fleet.junkSail, Fleet.junkSail, null, 4, 0, Fleet.cannon, false, 2);
            // 14: Heavy 36-Gun Frigate (39x11, gun deck + quarterdeck, gallery salon, figurehead, 10 Long Culverins)
            case 14 -> new Blueprint(19, 5, 3, true, true, 1, true, 6,
                Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_LOG, Blocks.OAK_PLANKS, Blocks.BIRCH_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_FENCE,
                6, Fleet.sail, Fleet.gaffSail, Fleet.jibSail, 3, 2, Fleet.longCannon, false, 3);
            // 15: First-Rate Ship of the Line (43x13, multi-deck flagship, 2 gun tiers + bow mortars = 16 guns, 2-story gold gallery)
            case 15 -> new Blueprint(21, 6, 4, true, true, 2, true, 7,
                Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.CRIMSON_PLANKS,
                Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE,
                7, Fleet.sail, Fleet.studdingSail, Fleet.spinnakerSail, 4, 3, Fleet.longCannon, true, 3);
            // 16: Armored Steam Paddle-Screw Corvette (35x9, twin boilers + twin steam engines, twin funnels, side paddlewheels + stern propellers, auxiliary storm sails, 6 long culverins)
            default -> new Blueprint(17, 4, 3, false, true, 1, true, 4,
                Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.WAXED_COPPER_BLOCK,
                Blocks.DARK_OAK_STAIRS, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_FENCE,
                1, Fleet.stormSail, Fleet.gaffSail, Fleet.staysail, 3, 0, Fleet.longCannon, false, 3);
        };
        return loftMonohull(cls, bp);
    }

    /**
     * Class 17: Patrol Motor Launch (Моторный патрульный катер, 21x7, pure internal-combustion vessel):
     * Built directly around the Bridge Helm Console + Fuel Tank -> Fuel Pipe -> Petrol Engine ->
     * 90-degree vertical Drive Shaft drop -> underwater Screw Propeller + slim Exhaust Pipe!
     */
    private static List<Part> buildMotorLaunch() {
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();
        var hull = Blocks.SPRUCE_PLANKS.defaultBlockState();
        var keel = Blocks.DARK_OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        var deck = Blocks.BIRCH_PLANKS.defaultBlockState();
        var trim = Blocks.WAXED_COPPER_BLOCK.defaultBlockState();
        var glass = Blocks.GLASS_PANE.defaultBlockState();
        var cut = Fleet.cutwater.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH);

        // Watertight hull from z = -7..+10, y = -3 (keel/bottom) .. -1 (main deck, top = 0.0!)
        for (int z = -7; z <= 10; z++) {
            int hw = z >= 9 ? 1 : (z >= 7 || z <= -6 ? 2 : 3);
            b.put(new BlockPos(0, -3, z), keel);
            for (int x = -hw; x <= hw; x++) {
                if (x != 0) b.put(new BlockPos(x, -3, z), hull);
                // Sealed hollow air hold at y = -2!
                if (Math.abs(x) == hw || z == -7 || z == 10 || z == 1) {
                    b.put(new BlockPos(x, -2, z), hull);
                }
                b.put(new BlockPos(x, -1, z), Math.abs(x) == hw ? trim : deck);
            }
            if (z > -7 && z < 9 && (z < -2 || z > 3)) {
                b.put(new BlockPos(-hw, 0, z), Fleet.rail.defaultBlockState());
                b.put(new BlockPos(hw, 0, z), Fleet.rail.defaultBlockState());
            }
        }
        // Raked 3D cutwater bow stem
        b.put(new BlockPos(0, -2, 11), cut);
        b.put(new BlockPos(0, -1, 11), hull);
        b.put(new BlockPos(0, -1, 12), cut);
        b.put(new BlockPos(0, 0, 12), cut);

        // Glazed wheelhouse bridge cabin around (0, 0, 0) with Modern Bridge Helm Console!
        for (int x = -2; x <= 2; x++) {
            b.put(new BlockPos(x, 0, 2), glass);
            b.put(new BlockPos(x, 1, 2), glass);
            for (int z = -2; z <= 2; z++) {
                if (Math.abs(x) == 2 && z >= -1) {
                    b.put(new BlockPos(x, 0, z), glass);
                    b.put(new BlockPos(x, 1, z), glass);
                }
                b.put(new BlockPos(x, 2, z), Blocks.DARK_OAK_SLAB.defaultBlockState());
            }
        }
        b.put(new BlockPos(0, 2, 1), Blocks.LANTERN.defaultBlockState());
        b.put(BlockPos.ZERO, Fleet.bridgeHelm.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));

        // Exact Schematic Powertrain aft of wheelhouse:
        // Fuel Tank (z=7..bow tank at x=0, y=0, z=5) -> Fuel Pipe (z=4 -> z=-3? Wait: keep wheelhouse clear at z=-2..0!)
        // Place Fuel Tank at (-2, 0, -4), Fuel Pipes (-1, 0, -4) -> Petrol Engine at (0, 0, -4),
        // Slim Exhaust Pipe rising from Petrol Engine (0, 1..3, -4),
        // Drive Shaft going aft from Petrol Engine (0, 0, -5) -> (0, 0, -6) -> turning 90-deg DOWN (-1,-2,-3 at z=-6..z=-8) -> Underwater Propeller at (0, -2, -8)!
        b.put(new BlockPos(-2, 0, -4), Fleet.fuelTank.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
        b.put(new BlockPos(2, 0, -4), Fleet.fuelTank.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
        b.put(new BlockPos(-1, 0, -4), Fleet.fuelPipe.defaultBlockState());
        b.put(new BlockPos(1, 0, -4), Fleet.fuelPipe.defaultBlockState());
        b.put(new BlockPos(0, 0, -4), Fleet.petrolEngine.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
        for (int ey = 1; ey <= 3; ey++) {
            b.put(new BlockPos(0, ey, -4), Fleet.exhaustPipe.defaultBlockState());
        }
        // Horizontal Drive Shaft aft from engine -> 90-deg elbow downward through stern -> underwater Propeller!
        b.put(new BlockPos(0, 0, -5), Fleet.driveShaft.defaultBlockState());
        b.put(new BlockPos(0, 0, -6), Fleet.driveShaft.defaultBlockState());
        b.put(new BlockPos(0, 0, -7), Fleet.driveShaft.defaultBlockState());
        b.put(new BlockPos(0, 0, -8), Fleet.driveShaft.defaultBlockState());
        b.put(new BlockPos(0, -1, -8), Fleet.driveShaft.defaultBlockState());
        b.put(new BlockPos(0, -2, -8), Fleet.propeller.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
        // Twin offset stern rudders flanking the central propeller shaft
        b.put(new BlockPos(-1, -2, -8), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));
        b.put(new BlockPos(1, -2, -8), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));

        // Bow patrol culverins & deck pump
        b.put(new BlockPos(-2, 0, 5), Fleet.longCannon.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
        b.put(new BlockPos(2, 0, 5), Fleet.longCannon.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
        b.put(new BlockPos(0, 0, 7), Fleet.pump.defaultBlockState());

        return finalizeParts(b);
    }

    /** Class 4: Twin-Hull Polynesian Ocean Catamaran / Proa with bridged deck and twin Crab-Claw sails. */
    private static List<Part> buildCatamaran() {
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();
        var hull = Blocks.JUNGLE_PLANKS.defaultBlockState();
        var keel = Blocks.STRIPPED_JUNGLE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        var deck = Blocks.BAMBOO_PLANKS.defaultBlockState();
        var beam = Blocks.BAMBOO_BLOCK.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        var cut = Fleet.cutwater.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH);

        // Two sleek watertight pontoon hulls centered at x = -3 and x = +3 (z = -9..+9, y = -3..-1)
        for (int cx : new int[]{-3, 3}) {
            for (int z = -8; z <= 8; z++) {
                int hw = Math.abs(z) >= 7 ? 0 : 1;
                b.put(new BlockPos(cx, -3, z), keel);
                for (int x = cx - hw; x <= cx + hw; x++) {
                    if (Math.abs(x - cx) == hw || Math.abs(z) >= 7) {
                        b.put(new BlockPos(x, -2, z), hull);
                    } // interior (cx, -2, -6..6) remains empty sealed air chamber!
                    b.put(new BlockPos(x, -1, z), deck);
                }
            }
            // Raked 3D cutwater bows on BOTH twin hulls!
            b.put(new BlockPos(cx, -3, 9), cut);
            b.put(new BlockPos(cx, -2, 9), cut);
            b.put(new BlockPos(cx, -2, 10), cut);
            b.put(new BlockPos(cx, -1, 10), cut);
            // Dual underwater rudders behind each hull
            b.put(new BlockPos(cx, -3, -9), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));
            b.put(new BlockPos(cx, -2, -9), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));
        }

        // Crossbeam outrigger akas & central bamboo bridge platform (z = -5..+5, x = -2..+2, y = -1)
        for (int z = -5; z <= 5; z++) {
            boolean aka = (z == -5 || z == 0 || z == 5);
            for (int x = -2; x <= 2; x++) {
                b.put(new BlockPos(x, -1, z), aka ? beam : deck);
            }
            if (Math.abs(z) < 5) {
                b.put(new BlockPos(-4, 0, z), Fleet.rail.defaultBlockState());
                b.put(new BlockPos(4, 0, z), Fleet.rail.defaultBlockState());
            }
        }
        // Explorer supplies, lantern, winch & helm at (0, 0, 0)
        b.put(BlockPos.ZERO, Fleet.wheel.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
        b.put(new BlockPos(1, 0, 1), Fleet.winch.defaultBlockState());
        b.put(new BlockPos(-1, 0, 1), Blocks.BARREL.defaultBlockState());
        b.put(new BlockPos(-2, 0, -4), Blocks.LANTERN.defaultBlockState());
        b.put(new BlockPos(2, 0, -4), Blocks.LANTERN.defaultBlockState());

        // Twin exotic Crab-Claw rigs on gaff_masts (fore z=4, aft z=-2 -> offset so (0,0,-1..-2) stays clear!)
        rigForeAftMast(b, 4, -1, 8, 4, Fleet.crabClawSail);
        rigForeAftMast(b, -3, -1, 7, 3, Fleet.crabClawSail);
        // Ensure (0,0,-1) & (0,0,-2) behind helm are completely open!
        b.remove(new BlockPos(0, 0, -1));
        b.remove(new BlockPos(0, 1, -1));
        b.remove(new BlockPos(0, 0, -2));
        b.remove(new BlockPos(0, 1, -2));

        return finalizeParts(b);
    }

    private static List<Part> loftMonohull(int cls, Blueprint bp) {
        Map<BlockPos, BlockState> b = new LinkedHashMap<>(1024);
        int L = bp.halfLen;
        // Helm sits on the raised quarterdeck/poop if poopDecks > 0, else on main deck.
        // We first build relative to mainDeckFloorY, then shift so Helm = (0, 0, 0)!
        int helmDeckY = bp.poopDecks * 2; // main waist deck floor is at y = -1 - helmDeckY -> when helmDeckY=0, main deck = -1!
        int mainFloorY = -1 - helmDeckY;
        int keelY = mainFloorY - bp.holdDepth - 1;

        var hullSt = bp.hull.defaultBlockState();
        var keelSt = bp.keel.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        var ribSt = bp.frame.defaultBlockState().hasProperty(RotatedPillarBlock.AXIS)
            ? bp.frame.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y)
            : bp.frame.defaultBlockState();
        var deckSt = bp.deck.defaultBlockState();
        var trimSt = bp.trim.defaultBlockState();
        var cutSt = Fleet.cutwater.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH);

        int zStern = cls == 1 ? -3 : -L + 2;
        int zBow = cls == 1 ? 2 : L - 2;

        // 1. Loft watertight hull shell, keel, deadrise bottom, rib frames, and watertight bulkheads
        for (int z = zStern; z <= zBow; z++) {
            double u = (z - zStern) / (double) Math.max(1, zBow - zStern); // 0.0 at stern -> 1.0 at bow
            // Authentic naval waterline beam: fuller midships & aft-quarter, fine sharp entry forward
            double shape = Math.pow(Math.sin(Math.PI * Math.clamp(0.06 + 0.88 * (1.0 - Math.pow(u, 1.25)), 0.05, 0.96)), 0.62);
            if (u < 0.18) shape = Math.max(shape, 0.58 + u * 1.4); // transom stern breadth
            int deckHalfW = Math.max(1, (int) Math.round(bp.maxBeam * shape));
            if (z >= zBow - 1) deckHalfW = Math.min(deckHalfW, 1);

            // Keel spine
            if (z <= zBow - 1) {
                b.put(new BlockPos(0, keelY, z), keelSt);
            }

            boolean isBulkhead = (bp.holdDepth >= 2) && (z == zStern + 3 || z == zBow - 3 || z == 0);
            boolean isRib = (z % 3 == 0);

            for (int y = keelY; y <= mainFloorY; y++) {
                double v = (y - keelY) / (double) Math.max(1, mainFloorY - keelY); // 0 at keel -> 1 at main deck
                // Deadrise narrowing near keel + optional bow flare
                int hw = (y == keelY) ? Math.max(0, deckHalfW - 2)
                    : (v < 0.45 ? Math.max(1, deckHalfW - 1) : deckHalfW);
                if (bp.tumblehome && y == mainFloorY && hw >= 4 && u > 0.2 && u < 0.82) {
                    hw = Math.max(2, hw - 1); // classic 17th-century tumblehome inward curve
                }
                for (int x = -hw; x <= hw; x++) {
                    BlockPos p = new BlockPos(x, y, z);
                    boolean outerWall = (Math.abs(x) == hw) || (z == zStern) || (z == zBow) || (y == keelY);
                    if (y == mainFloorY) {
                        // Watertight main deck planking with contrasting trim gunwale
                        b.put(p, Math.abs(x) == hw ? trimSt : deckSt);
                    } else if (outerWall) {
                        if (x == 0 && y == keelY) b.put(p, keelSt);
                        else b.put(p, (isRib && Math.abs(x) == hw) ? ribSt : hullSt);
                    } else if (isBulkhead) {
                        // Transverse watertight bulkhead dividing hold into multiple sealed buoyancy chambers!
                        b.put(p, hullSt);
                    }
                }
            }

            // Bulwarks / railings along main waist deck (where not covered by forecastle or quarterdeck)
            boolean inPoop = bp.poopDecks > 0 && z <= zStern + Math.max(5, L / 2);
            boolean inFore = bp.forecastle && z >= zBow - Math.max(3, L / 4);
            if (cls != 1 && !inPoop && !inFore && z > zStern && z < zBow) {
                int railW = (bp.tumblehome && deckHalfW >= 4 && u > 0.2 && u < 0.82) ? deckHalfW - 1 : deckHalfW;
                b.put(new BlockPos(-railW, mainFloorY + 1, z), bp.maxBeam >= 4 ? trimSt : Fleet.rail.defaultBlockState());
                b.put(new BlockPos(railW, mainFloorY + 1, z), bp.maxBeam >= 4 ? trimSt : Fleet.rail.defaultBlockState());
                if (bp.maxBeam >= 4) {
                    b.put(new BlockPos(-railW, mainFloorY + 2, z), Fleet.rail.defaultBlockState());
                    b.put(new BlockPos(railW, mainFloorY + 2, z), Fleet.rail.defaultBlockState());
                }
            }
        }

        // 2. Raked 3D Bow Stempost (Форштевень) using our dedicated 3D `cutwater` & `figurehead` blocks!
        int prowTopY = mainFloorY + (bp.forecastle ? 2 : 1) + (cls == 7 ? 2 : 0); // Nordic Longship has high curved stem
        for (int y = keelY + 1; y <= prowTopY; y++) {
            int rake = (y - (keelY + 1)) / 2;
            int pz = zBow + 1 + rake;
            // Solid backing block joining hull to raked cutwater
            if (pz - 1 > zBow) {
                b.put(new BlockPos(0, y, pz - 1), hullSt);
            }
            b.put(new BlockPos(0, y, pz), cutSt);
        }
        int tipZ = zBow + 1 + (prowTopY - (keelY + 1)) / 2;
        if (bp.figurehead) {
            // Mount carved figurehead directly beneath the bowsprit spar on the raked prow!
            b.put(new BlockPos(0, prowTopY - 1, tipZ + 1),
                Fleet.figurehead.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
        }

        // 3. Bowsprit spar jutting forward from the prow
        if (bp.bowspritLen > 0) {
            var zSpar = (bp.rigStyle <= 2 ? Fleet.gaffMast : Fleet.mast).defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z);
            for (int k = 0; k < bp.bowspritLen; k++) {
                int sy = prowTopY + (k >= 3 ? 1 : 0);
                b.put(new BlockPos(0, sy, tipZ + k), zSpar);
            }
        }

        // 4. Raised Forecastle (Носовой бак) with stairs down to waist deck
        if (bp.forecastle) {
            int fStart = zBow - Math.max(3, L / 4);
            int fFloorY = mainFloorY + 1;
            for (int z = fStart; z <= zBow; z++) {
                int hw = z >= zBow - 1 ? 1 : Math.max(1, bp.maxBeam - 2);
                for (int x = -hw; x <= hw; x++) {
                    b.put(new BlockPos(x, fFloorY, z), Math.abs(x) == hw ? trimSt : deckSt);
                }
                if (z < zBow) {
                    b.put(new BlockPos(-hw, fFloorY + 1, z), Fleet.rail.defaultBlockState());
                    b.put(new BlockPos(hw, fFloorY + 1, z), Fleet.rail.defaultBlockState());
                }
            }
            if (bp.maxBeam >= 3) {
                b.put(new BlockPos(-1, fFloorY, fStart - 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
                b.put(new BlockPos(1, fFloorY, fStart - 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
            }
            // Anchor & bollard on forecastle
            b.put(new BlockPos(-1, fFloorY + 1, zBow - 1), Fleet.anchor.defaultBlockState());
            if (bp.maxBeam >= 3) b.put(new BlockPos(1, fFloorY + 1, zBow - 1), Fleet.bollard.defaultBlockState());
        }

        // 5. Raised Quarterdeck / Poop Castle (Кормовая надстройка с каютой капитана, койкой и витражной галереей!)
        int sternPostZ = zStern - 1;
        if (bp.poopDecks > 0) {
            int qEnd = zStern + Math.max(5, L / 2);
            int qW = Math.max(2, bp.maxBeam - 1);
            // Tier 1 Quarterdeck cabin (floor = mainFloorY + 2)
            int q1Y = mainFloorY + 2;
            for (int z = zStern; z <= qEnd; z++) {
                for (int x = -qW; x <= qW; x++) {
                    // Cabin walls at mainFloorY + 1
                    boolean wall = (Math.abs(x) == qW) || (z == zStern) || (z == qEnd && Math.abs(x) >= 2);
                    if (wall) {
                        BlockState ws = (z == zStern && Math.abs(x) <= qW - 1)
                            ? Fleet.gallery.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH)
                            : (Math.abs(x) == qW && (z + L) % 2 == 0 ? Blocks.GLASS_PANE.defaultBlockState() : hullSt);
                        b.put(new BlockPos(x, mainFloorY + 1, z), ws);
                    }
                    b.put(new BlockPos(x, q1Y, z), Math.abs(x) == qW ? trimSt : deckSt);
                }
                if (bp.poopDecks == 1 && z > zStern && z < qEnd) {
                    b.put(new BlockPos(-qW, q1Y + 1, z), Fleet.rail.defaultBlockState());
                    b.put(new BlockPos(qW, q1Y + 1, z), Fleet.rail.defaultBlockState());
                }
            }
            // Captain's cabin furnishings inside quarterdeck (bed, chest, lantern, crafting table!)
            if (qW >= 2 && qEnd - zStern >= 4) {
                BlockPos foot = new BlockPos(-qW + 1, mainFloorY + 1, zStern + 1);
                BlockPos head = foot.south();
                b.put(foot, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.FOOT));
                b.put(head, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.HEAD));
                b.put(new BlockPos(qW - 1, mainFloorY + 1, zStern + 1), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
                b.put(new BlockPos(qW - 1, mainFloorY + 1, zStern + 2), Blocks.CRAFTING_TABLE.defaultBlockState());
                b.put(new BlockPos(0, mainFloorY + 1, zStern + 1), Blocks.LANTERN.defaultBlockState());
            }
            // Twin companionway stairs up to quarterdeck
            b.put(new BlockPos(-qW + 1, mainFloorY + 1, qEnd + 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
            b.put(new BlockPos(-qW + 1, q1Y, qEnd), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
            b.put(new BlockPos(qW - 1, mainFloorY + 1, qEnd + 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
            b.put(new BlockPos(qW - 1, q1Y, qEnd), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));

            // Optional Tier 2 Poop Deck (Caravel, Fluyt, Imperial Junk, 1st-Rate Liner!)
            if (bp.poopDecks >= 2) {
                int pEnd = zStern + Math.max(4, L / 3);
                int pW = Math.max(2, qW - (bp.maxBeam >= 5 ? 1 : 0));
                int p2Y = mainFloorY + 4;
                for (int z = zStern; z <= pEnd; z++) {
                    for (int x = -pW; x <= pW; x++) {
                        boolean wall = (Math.abs(x) == pW) || (z == zStern) || (z == pEnd && Math.abs(x) >= 2);
                        if (wall) {
                            BlockState ws = (z == zStern && Math.abs(x) <= pW - 1)
                                ? Fleet.gallery.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH)
                                : hullSt;
                            b.put(new BlockPos(x, q1Y + 1, z), ws);
                        }
                        b.put(new BlockPos(x, p2Y, z), Math.abs(x) == pW ? trimSt : deckSt);
                    }
                    if (z > zStern && z < pEnd) {
                        b.put(new BlockPos(-pW, p2Y + 1, z), Fleet.rail.defaultBlockState());
                        b.put(new BlockPos(pW, p2Y + 1, z), Fleet.rail.defaultBlockState());
                    }
                }
                b.put(new BlockPos(-pW + 1, q1Y + 1, pEnd + 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
                b.put(new BlockPos(pW - 1, q1Y + 1, pEnd + 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
                // Ornate stern taffrail & lanterns
                for (int x = -pW; x <= pW; x++) b.put(new BlockPos(x, p2Y + 1, zStern), Fleet.rail.defaultBlockState());
                b.put(new BlockPos(-pW, p2Y + 2, zStern), Blocks.LANTERN.defaultBlockState());
                b.put(new BlockPos(pW, p2Y + 2, zStern), Blocks.LANTERN.defaultBlockState());
                b.put(new BlockPos(0, p2Y + 2, zStern), Blocks.LANTERN.defaultBlockState());
            } else {
                for (int x = -qW; x <= qW; x++) b.put(new BlockPos(x, q1Y + 1, zStern), Fleet.rail.defaultBlockState());
                b.put(new BlockPos(-qW, q1Y + 2, zStern), Blocks.LANTERN.defaultBlockState());
                b.put(new BlockPos(qW, q1Y + 2, zStern), Blocks.LANTERN.defaultBlockState());
            }
        } else {
            // Open-deck craft stern lantern & Nordic high dragon tail on Longship
            b.put(new BlockPos(0, mainFloorY + 1, zStern), trimSt);
            if (cls == 7) {
                b.put(new BlockPos(0, mainFloorY + 2, zStern - 1), trimSt);
                b.put(new BlockPos(0, mainFloorY + 3, zStern - 1), bp.stair.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
                sternPostZ = zStern - 1;
            }
            b.put(new BlockPos(0, mainFloorY + 2, zStern), Blocks.LANTERN.defaultBlockState());
        }

        // 6. Underwater Sternpost Rudder
        for (int y = keelY; y <= mainFloorY - 1; y++) {
            b.put(new BlockPos(0, y, sternPostZ), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));
        }

        // 7. Determine exact Helm Z position so helm sits at y = 0 with solid floor & clear space behind
        int helmZ = bp.poopDecks >= 2 ? (zStern + 3) : (bp.poopDecks == 1 ? (zStern + 3) : (zStern + 3));
        // Shift map at the end by -helmZ so helm lands at (0, 0, 0)!

        // 8. Broadside Ordnance, Lower Gunports, Bow Siege Mortars & Role-Specific Deck Equipment
        int waistStart = bp.poopDecks > 0 ? (zStern + Math.max(5, L / 2) + 2) : (zStern + 3);
        int waistEnd = bp.forecastle ? (zBow - Math.max(3, L / 4) - 1) : (zBow - 2);
        if (bp.broadsidePairs > 0 && waistEnd >= waistStart) {
            int gunW = Math.max(2, (bp.tumblehome && bp.maxBeam >= 4) ? bp.maxBeam - 2 : bp.maxBeam - 1);
            for (int i = 0; i < bp.broadsidePairs; i++) {
                int gz = bp.broadsidePairs == 1 ? (waistStart + waistEnd) / 2
                    : waistStart + i * (waistEnd - waistStart) / (bp.broadsidePairs - 1);
                b.put(new BlockPos(-gunW, mainFloorY + 1, gz), bp.cannonType.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
                b.put(new BlockPos(gunW, mainFloorY + 1, gz), bp.cannonType.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
            }
        }
        // Lower-deck framed gunports on Heavy Frigate & 1st-Rate Ship of the Line
        if (bp.lowerGunPairs > 0 && waistEnd >= waistStart) {
            int lowW = bp.maxBeam;
            for (int i = 0; i < bp.lowerGunPairs; i++) {
                int gz = waistStart + 1 + i * Math.max(2, (waistEnd - waistStart - 1) / Math.max(1, bp.lowerGunPairs - 1));
                b.put(new BlockPos(-lowW, mainFloorY, gz), Fleet.cannon.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
                b.put(new BlockPos(lowW, mainFloorY, gz), Fleet.cannon.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
            }
        }
        // Siege Bomb Ketch & 1st-Rate Liner heavy bow mortars
        if (bp.bowMortars) {
            int mz = zBow - 3;
            int my = (bp.forecastle ? mainFloorY + 2 : mainFloorY + 1);
            b.put(new BlockPos(-1, my, mz), Fleet.heavyMortar.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
            b.put(new BlockPos(1, my, mz), Fleet.heavyMortar.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
        }

        // Deck pump, winch & cargo/explorer fittings
        int midZ = (waistStart + waistEnd) / 2;
        if (bp.maxBeam >= 3) {
            b.put(new BlockPos(1, mainFloorY + 1, midZ - 1), Fleet.pump.defaultBlockState());
            b.put(new BlockPos(-1, mainFloorY + 1, midZ - 1), Fleet.winch.defaultBlockState());
        } else {
            b.put(new BlockPos(0, mainFloorY + 1, zBow - 2), Fleet.winch.defaultBlockState());
        }
        if (bp.cargoRole == 2) {
            // Merchant Fluyt & Imperial Junk: rich visible deck cargo (barrels & chests)
            for (int cz = waistStart; cz <= waistEnd; cz += 2) {
                if (Math.abs(cz - midZ) <= 1) continue;
                b.put(new BlockPos(-2, mainFloorY + 1, cz), (cz % 4 == 0 ? Blocks.CHEST : Blocks.BARREL).defaultBlockState());
                b.put(new BlockPos(2, mainFloorY + 1, cz), (cz % 4 == 0 ? Blocks.BARREL : Blocks.CHEST).defaultBlockState());
            }
        } else if (cls == 1) {
            b.put(new BlockPos(-1, mainFloorY + 1, 2), Blocks.BARREL.defaultBlockState());
            b.put(new BlockPos(1, mainFloorY + 1, 2), Blocks.LANTERN.defaultBlockState());
        } else if (cls == 16) {
            // Steam Corvette machinery: coal bunkers -> fuel pipes -> twin boilers & steam engines -> drive shafts -> twin stern screws & side paddlewheels!
            b.put(new BlockPos(-1, mainFloorY + 1, midZ), Fleet.steamBoiler.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
            b.put(new BlockPos(1, mainFloorY + 1, midZ), Fleet.steamBoiler.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
            b.put(new BlockPos(-1, mainFloorY + 1, midZ + 1), Fleet.steamEngine.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
            b.put(new BlockPos(1, mainFloorY + 1, midZ + 1), Fleet.steamEngine.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
            b.put(new BlockPos(-2, mainFloorY + 1, midZ + 2), Fleet.coalBunker.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
            b.put(new BlockPos(2, mainFloorY + 1, midZ + 2), Fleet.coalBunker.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
            b.put(new BlockPos(-2, mainFloorY + 1, midZ + 1), Fleet.fuelPipe.defaultBlockState());
            b.put(new BlockPos(-2, mainFloorY + 1, midZ), Fleet.fuelPipe.defaultBlockState());
            b.put(new BlockPos(2, mainFloorY + 1, midZ + 1), Fleet.fuelPipe.defaultBlockState());
            b.put(new BlockPos(2, mainFloorY + 1, midZ), Fleet.fuelPipe.defaultBlockState());
            for (int fy = mainFloorY + 2; fy <= mainFloorY + 4; fy++) {
                b.put(new BlockPos(-1, fy, midZ), Fleet.smokestack.defaultBlockState());
                b.put(new BlockPos(1, fy, midZ), Fleet.smokestack.defaultBlockState());
            }
            b.put(new BlockPos(-bp.maxBeam - 1, mainFloorY - 1, midZ), Fleet.paddleWheel.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
            b.put(new BlockPos(bp.maxBeam + 1, mainFloorY - 1, midZ), Fleet.paddleWheel.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
            b.put(new BlockPos(-1, keelY + 1, sternPostZ), Fleet.propeller.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
            b.put(new BlockPos(1, keelY + 1, sternPostZ), Fleet.propeller.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
        }

        // 9. Masts, Shrouds, Crow's Nests & Diverse Sail Rigs
        rigVessel(b, cls, bp, mainFloorY, zStern, zBow, tipZ, prowTopY);

        // 10. Translate all coordinates by -helmZ along Z so Helm sits at (0, 0, 0) with guaranteed clearance!
        Map<BlockPos, BlockState> shifted = new LinkedHashMap<>(b.size() + 8);
        for (var e : b.entrySet()) {
            BlockPos op = e.getKey();
            shifted.put(new BlockPos(op.getX(), op.getY(), op.getZ() - helmZ), e.getValue());
        }
        shifted.put(new BlockPos(0, -1, 0), deckSt);
        shifted.put(new BlockPos(0, -1, -1), deckSt);
        shifted.put(new BlockPos(0, -1, -2), deckSt);
        for (int cz : new int[]{-1, -2}) {
            shifted.remove(new BlockPos(0, 0, cz));
            shifted.remove(new BlockPos(0, 1, cz));
        }
        shifted.put(BlockPos.ZERO, Fleet.wheel.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));

        return finalizeParts(shifted);
    }

    private static void rigVessel(Map<BlockPos, BlockState> b, int cls, Blueprint bp,
            int mainFloorY, int zStern, int zBow, int tipZ, int prowTopY) {
        int L = bp.halfLen;
        switch (bp.rigStyle) {
            case 0 -> { // Single fore-and-aft mast (Skiff, Sloop, Cutter, Yacht)
                if (cls == 1) {
                    rigForeAftMast(b, 2, mainFloorY, mainFloorY + 6, 1, bp.mainSail);
                } else if (cls == 2) {
                    // Place mainmast at helmZ + 2 (so local z = +2!) with forward-raked Bermuda & jib leaving helm sightline clear!
                    int helmZ = zStern + 3;
                    int mz = helmZ + 2;
                    var vMast = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y);
                    var zBoom = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z);
                    var sSt = bp.mainSail.defaultBlockState().setValue(Sail.FACING, Direction.EAST);
                    int topY = mainFloorY + 10;
                    for (int y = mainFloorY + 1; y <= topY; y++) b.put(new BlockPos(0, y, mz), vMast);
                    b.put(new BlockPos(0, topY + 1, mz), Fleet.spire.defaultBlockState());
                    for (int k = 1; k <= 4; k++) {
                        b.put(new BlockPos(0, mainFloorY + 2, mz + k), zBoom);
                        int colH = Math.max(2, 7 - k);
                        for (int dy = 1; dy <= colH; dy++) b.put(new BlockPos(0, mainFloorY + 2 + dy, mz + k), sSt);
                    }
                } else {
                    int mz = 2;
                    int topY = mainFloorY + (cls == 5 ? 13 : 10);
                    int boomLen = cls == 5 ? 6 : 5;
                    rigForeAftMast(b, mz, mainFloorY, topY, boomLen, bp.mainSail);
                    if (bp.secSail == Fleet.staysail) {
                        addTriangularHeadSail(b, mz + 2, mainFloorY + 2, 3, 5, bp.secSail);
                    }
                }
            }
            case 1 -> { // 2-mast Schooner (fore + main gaff/bermuda)
                rigForeAftMast(b, 5, mainFloorY, mainFloorY + 11, 4, bp.mainSail);
                rigForeAftMast(b, -2, mainFloorY, mainFloorY + 13, 5, bp.secSail != null ? bp.secSail : bp.mainSail);
            }
            case 2 -> { // 3-mast Lateen (Xebec, Caravel) or 3-mast Imperial Junk
                int[] mzs = {zBow - 5, 1, zStern + 6};
                int[] hs = {10, 13, 9};
                for (int i = 0; i < 3; i++) {
                    int base = (i == 2 && bp.poopDecks > 0) ? mainFloorY + 2 : mainFloorY;
                    rigForeAftMast(b, mzs[i], base, base + hs[i], i == 1 ? 5 : 4, bp.mainSail);
                }
            }
            case 3 -> { // Nordic Longship: single stout central mast with broad square + storm sail
                rigSquareMast(b, 1, mainFloorY, 10, 4, 1, bp.mainSail, null, bp.maxBeam, false);
                if (bp.secSail != null) addTriangularHeadSail(b, 5, mainFloorY + 2, 3, 4, bp.secSail);
            }
            case 4 -> { // 2-mast Naval Brig: double-tier square + studding sails + crow's nests + shrouds
                rigSquareMast(b, 6, mainFloorY, 13, 4, 2, bp.mainSail, bp.secSail, bp.maxBeam, true);
                rigSquareMast(b, -3, mainFloorY, 15, 4, 2, bp.mainSail, bp.secSail, bp.maxBeam, true);
            }
            case 5 -> { // 2-mast Bomb Ketch: aft mainmast (midships) + mizzen fore-and-aft leaving bow clear for mortars!
                rigSquareMast(b, 1, mainFloorY, 13, 4, 2, bp.mainSail, null, bp.maxBeam, true);
                int mzBase = bp.poopDecks > 0 ? mainFloorY + 2 : mainFloorY;
                rigForeAftMast(b, zStern + 6, mzBase, mzBase + 10, 4, bp.secSail != null ? bp.secSail : Fleet.gaffSail);
            }
            case 6 -> { // 3-mast Fluyt / Heavy Frigate: 2 double-tier square masts + fore-and-aft gaff mizzen
                int foreZ = zBow - 6;
                int mainZ = 1;
                int mizZ = zStern + 6;
                Block stud = cls == 14 ? Fleet.studdingSail : null;
                rigSquareMast(b, foreZ, mainFloorY, 15, 4, 2, bp.mainSail, stud, bp.maxBeam, true);
                rigSquareMast(b, mainZ, mainFloorY, 17, 5, 2, bp.mainSail, stud, bp.maxBeam, true);
                int mzBase = bp.poopDecks > 0 ? mainFloorY + 2 : mainFloorY;
                rigForeAftMast(b, mizZ, mzBase, mzBase + 11, 4, bp.secSail != null ? bp.secSail : Fleet.gaffSail);
            }
            default -> { // 7: First-Rate Ship of the Line: 3 towering masts, triple-tier square + studding + crow's nests!
                rigSquareMast(b, zBow - 6, mainFloorY + 1, 18, 5, 3, bp.mainSail, bp.secSail, bp.maxBeam, true);
                rigSquareMast(b, 2, mainFloorY, 21, 6, 3, bp.mainSail, bp.secSail, bp.maxBeam, true);
                int mzBase = mainFloorY + 4;
                rigSquareMast(b, zStern + 6, mzBase, 14, 4, 2, bp.mainSail, null, bp.maxBeam - 1, true);
            }
        }

        // Bowsprit headsail (Jib / Staysail / Ballooning Spinnaker)
        if (bp.bowSail != null && bp.bowspritLen >= 2) {
            if (bp.bowSail == Fleet.spinnakerSail) {
                int sz = tipZ + bp.bowspritLen - 1;
                int yTop = prowTopY + 6;
                var xYard = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.X);
                var spSt = Fleet.spinnakerSail.defaultBlockState().setValue(Sail.FACING, Direction.SOUTH);
                for (int x = -2; x <= 2; x++) {
                    b.put(new BlockPos(x, yTop, sz), xYard);
                    for (int y = prowTopY + 1; y < yTop; y++) b.put(new BlockPos(x, y, sz), spSt);
                }
            } else {
                addTriangularHeadSail(b, tipZ + 1, prowTopY + 1, Math.min(4, bp.bowspritLen), 5, bp.bowSail);
            }
        }
    }

    private static void rigForeAftMast(Map<BlockPos, BlockState> b, int z, int deckY, int topY, int boomLen, Block sailBlock) {
        var vMast = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y);
        var zBoom = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z);
        var sSt = sailBlock.defaultBlockState().setValue(Sail.FACING, Direction.EAST);
        for (int y = deckY + 1; y <= topY; y++) b.put(new BlockPos(0, y, z), vMast);
        b.put(new BlockPos(0, topY + 1, z), Fleet.spire.defaultBlockState());
        int boomY = deckY + 3;
        int h = Math.max(2, topY - boomY);
        boolean fullBatten = (sailBlock == Fleet.junkSail || sailBlock == Fleet.gaffSail || sailBlock == Fleet.spritSail);
        for (int k = 1; k <= boomLen; k++) {
            b.put(new BlockPos(0, boomY, z - k), zBoom);
            if (fullBatten) b.put(new BlockPos(0, topY - (k / 2), z - k), zBoom); // upper gaff spar
            int colH = fullBatten ? Math.max(2, h - (k / 2))
                : Math.max(1, (int) Math.ceil(h * (1.0 - (k - 1) / (double) boomLen)));
            for (int dy = 1; dy <= colH; dy++) {
                BlockPos sp = new BlockPos(0, boomY + dy, z - k);
                if (!b.containsKey(sp)) b.put(sp, sSt);
            }
        }
    }

    private static void rigSquareMast(Map<BlockPos, BlockState> b, int z, int deckY, int height,
            int halfW, int tiers, Block sailBlock, Block studdingBlock, int hullBeam, boolean crowsNest) {
        var vMast = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y);
        var xYard = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.X);
        var sSt = sailBlock.defaultBlockState().setValue(Sail.FACING, Direction.SOUTH);
        int topY = deckY + height;
        for (int y = deckY + 1; y <= topY; y++) b.put(new BlockPos(0, y, z), vMast);
        b.put(new BlockPos(0, topY + 1, z), Fleet.spire.defaultBlockState());

        // Crow's nest fighting top & rope shrouds down to the gunwales
        if (crowsNest && height >= 12) {
            int nestY = deckY + (height * 2) / 3;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    b.put(new BlockPos(dx, nestY, z + dz), Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
                }
            }
            int sw = Math.max(2, hullBeam - 1);
            for (int sy = deckY + 2; sy <= deckY + 5; sy++) {
                b.put(new BlockPos(-sw, sy, z), Fleet.shroud.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
                b.put(new BlockPos(sw, sy, z), Fleet.shroud.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
            }
        }

        // 1, 2, or 3 tiers of square yards + optional studding sails on the main courses
        int avail = height - 3;
        int tierSpan = Math.max(3, avail / tiers);
        for (int t = 0; t < tiers; t++) {
            int yardY = topY - t * tierSpan;
            int botY = Math.max(deckY + 3, yardY - tierSpan + 1);
            int w = Math.max(2, halfW - (tiers - 1 - t)); // royal/topgallant narrower at top, main course widest below!
            // Actually t=0 is top tier (narrowest), t=tiers-1 is lowest main course (widest)
            w = Math.max(2, halfW - (tiers - 1 - t));
            if (tiers >= 2) w = Math.max(2, halfW - (tiers - 1 == 0 ? 0 : (tiers - 1 - (tiers - 1 - t))));
            // Explicit clean taper: top tier = halfW - (tiers-1), bottom tier = halfW
            w = Math.max(2, halfW - (tiers - 1) + t);
            for (int x = -w; x <= w; x++) {
                if (x != 0) b.put(new BlockPos(x, yardY, z), xYard);
                for (int y = botY; y < yardY; y++) {
                    if (x == 0) continue; // vertical mast occupies x=0
                    b.put(new BlockPos(x, y, z), sSt);
                }
            }
            if (studdingBlock != null && t >= tiers - 2) {
                var stSt = studdingBlock.defaultBlockState().setValue(Sail.FACING, Direction.SOUTH);
                int sx = w + 1;
                b.put(new BlockPos(-sx, yardY, z), xYard);
                b.put(new BlockPos(sx, yardY, z), xYard);
                for (int y = botY + 1; y < yardY; y++) {
                    b.put(new BlockPos(-sx, y, z), stSt);
                    b.put(new BlockPos(sx, y, z), stSt);
                }
            }
        }
    }

    private static void addTriangularHeadSail(Map<BlockPos, BlockState> b, int startZ, int baseY, int len, int maxH, Block sailBlock) {
        var sSt = sailBlock.defaultBlockState().setValue(Sail.FACING, Direction.EAST);
        for (int k = 0; k < len; k++) {
            int h = Math.max(1, maxH - k);
            for (int dy = 0; dy < h; dy++) {
                BlockPos p = new BlockPos(0, baseY + dy, startZ + k);
                if (!b.containsKey(p)) b.put(p, sSt);
            }
        }
    }

    private static List<Part> finalizeParts(Map<BlockPos, BlockState> b) {
        var list = new ArrayList<Part>(b.size());
        for (var e : b.entrySet()) {
            if (HullData.fits(e.getKey()) && !e.getValue().isAir()) {
                list.add(new Part(e.getKey(), e.getValue()));
            }
        }
        Mast.connectParts(list);
        return List.copyOf(list);
    }
}
