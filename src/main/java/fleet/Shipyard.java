package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

final class Shipyard {
    static final int CLASSES = 7;

    static int maxClassForTier(int tier) {
        return switch (Math.clamp(tier, 1, 3)) {
            case 1 -> 2; // Raft, Sloop
            case 2 -> 4; // + Cutter, Schooner
            default -> 7; // + Brig, Caravel, Galleon
        };
    }

    static int price(int cls) {
        return switch (cls) {
            case 1 -> 12;   // Raft
            case 2 -> 28;   // Sloop
            case 3 -> 48;   // Cutter
            case 4 -> 75;   // Schooner
            case 5 -> 110;  // Brig
            case 6 -> 145;  // Caravel
            default -> 195; // Galleon
        };
    }

    /** Symmetric, detailed hull designs with clear space behind the helm (local 0,0,0) and underwater rudders. */
    static List<Part> design(int size) {
        if (size <= 1) return raft();
        // Classes 5-7 (Brig, Caravel, Galleon) use Mojang's real vanilla Minecraft ship hulls rigged with our sails!
        if (size == 5) return VanillaHulls.shipwreck("with_mast", 4, Fleet.sail, Fleet.studdingSail, Fleet.jibSail, false, false, 2, Fleet.cannon);
        if (size == 6) return VanillaHulls.shipwreck("rightsideup_full", 1, Fleet.lateenSail, Fleet.lateenSail, Fleet.jibSail, true, false, 2, Fleet.cannon);
        if (size >= 7) return VanillaHulls.shipwreck("with_mast", 3, Fleet.sail, Fleet.lateenSail, Fleet.jibSail, false, true, 3, Fleet.longCannon);
        int halfLen = switch (size) {
            case 2 -> 5;  // Sloop 11x5
            case 3 -> 7;  // Cutter 15x5
            default -> 9; // Schooner 19x7
        };
        int beam = size <= 3 ? 2 : 3;
        int depth = size <= 2 ? 1 : 2;
        int masts = size <= 3 ? 1 : 2;
        int cannonsPerSide = size <= 2 ? 0 : size == 3 ? 1 : 2;
        return buildVessel(halfLen, beam, depth, masts, cannonsPerSide, size, true);
    }

    private static List<Part> raft() {
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();
        for (int z = -3; z <= 3; z++) {
            for (int x = -1; x <= 1; x++) {
                Block deck = Math.abs(x) == 1 ? Blocks.SPRUCE_LOG : Blocks.SPRUCE_PLANKS;
                b.put(new BlockPos(x, -1, z), deck.defaultBlockState());
            }
        }
        // Helm at (0,0,0), clear standing deck at (0,0,-1) and (0,0,-2)
        b.put(BlockPos.ZERO, Fleet.wheel.defaultBlockState());
        b.put(new BlockPos(-1, 0, 2), Blocks.BARREL.defaultBlockState());
        b.put(new BlockPos(1, 0, 2), Fleet.bollard.defaultBlockState());
        b.put(new BlockPos(0, -2, -3), Fleet.rudder.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
        return toList(b);
    }

    /** Architectural & rigging profile for distinct ship classes (wood palette, sail rig, cannons, superstructure). */
    record VesselSpec(
        Block hullWood, Block hullFrame, Block deckPlank, Block keelPlank, Block trim,
        Block mainSail, Block upperSail, Block bowSail,
        boolean foreAftMain, boolean mixedMizzen, boolean quarterdeck, boolean crowsNest, Block cannonBlock
    ) {}

    /** Shared symmetric hull builder used for both player Shipyard classes and NPC vessels. */
    static List<Part> buildVessel(int halfLen, int beam, int depth, int mastCount, int cannonsPerSide, int style, boolean playerShip) {
        Block trim = switch (Math.floorMod(style, 6)) {
            case 0 -> Blocks.RED_TERRACOTTA;
            case 1 -> Blocks.YELLOW_TERRACOTTA;
            case 2 -> Blocks.CYAN_TERRACOTTA;
            case 3 -> Blocks.STRIPPED_BIRCH_WOOD;
            case 4 -> Blocks.BLUE_TERRACOTTA;
            default -> Blocks.WHITE_TERRACOTTA;
        };
        var spec = new VesselSpec(
            Blocks.STRIPPED_OAK_WOOD, Blocks.DARK_OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS, trim,
            Fleet.sail, mastCount >= 2 ? Fleet.studdingSail : Fleet.sail, mastCount >= 2 ? Fleet.jibSail : null,
            false, mastCount >= 3, depth >= 2 && halfLen >= 10, mastCount >= 2 && depth >= 2, Fleet.cannon
        );
        return buildVessel(halfLen, beam, depth, mastCount, cannonsPerSide, spec, playerShip);
    }

    static List<Part> buildVessel(int halfLen, int beam, int depth, int mastCount, int cannonsPerSide, VesselSpec spec, boolean playerShip) {
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();

        // Helm is always at local (0, 0, 0). Shift hull Z so stern is behind the helm with 2+ clear blocks behind (0,0,0)!
        int helmDeckY = -1;
        int zMin = -3; // 3 blocks behind helm: z=-1,-2 are clear standing deck, z=-3 is stern rail!
        int zMax = zMin + halfLen * 2;
        int zMid = (zMin + zMax) / 2;

        // 1. Symmetric hull shell, keel, lower hold floor, and main deck at y = -1
        for (int z = zMin; z <= zMax; z++) {
            int distFromEnd = Math.min(z - zMin, zMax - z);
            int halfW = Math.min(beam, Math.max(0, distFromEnd));
            // Keep stern slightly fuller for comfortable helm deck
            if (z <= zMin + 2 && halfW < Math.max(1, beam - 1)) halfW = Math.max(1, beam - 1);
            int keelY = helmDeckY - depth;

            for (int x = -halfW; x <= halfW; x++) {
                boolean side = Math.abs(x) == halfW;
                boolean stern = z == zMin;
                boolean bow = z == zMax;

                // Keel & hold floor
                b.put(new BlockPos(x, keelY, z), spec.keelPlank().defaultBlockState());
                // Hull sides up to main deck — strictly solid sealing blocks so the hold is 100% watertight!
                for (int y = keelY + 1; y < helmDeckY; y++) {
                    if (side || stern || bow) {
                        Block wall = (y == helmDeckY - 1 && !bow) ? spec.trim()
                            : (z % 4 == 0 ? spec.hullFrame() : spec.hullWood());
                        b.put(new BlockPos(x, y, z), wall.defaultBlockState());
                    }
                }
                // Main deck at y = -1 (solid sealing planks)
                b.put(new BlockPos(x, helmDeckY, z), spec.deckPlank().defaultBlockState());

                // Carved bulwarks / rails around perimeter (y = 0)
                if (side || stern || bow) {
                    Direction outward = stern ? Direction.NORTH : bow ? Direction.SOUTH : x < 0 ? Direction.WEST : Direction.EAST;
                    if (stern && depth >= 2 && Math.abs(x) <= Math.max(1, beam - 2)) {
                        b.put(new BlockPos(x, 0, z),
                            Fleet.gallery.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
                    } else if (!bow) {
                        b.put(new BlockPos(x, 0, z), Fleet.rail.defaultBlockState().setValue(Furniture.FACING, outward));
                    } else {
                        b.put(new BlockPos(x, 0, z), spec.keelPlank().defaultBlockState());
                    }
                }
            }
        }

        // 1b. Optional ornate stern castle / captain's cabin trim & bow figurehead detail on larger ships
        int sternHalf = Math.max(1, beam - 1);
        if (spec.quarterdeck() && beam >= 3) {
            for (int x = -sternHalf; x <= sternHalf; x++) {
                boolean corner = Math.abs(x) == sternHalf;
                b.put(new BlockPos(x, 1, zMin), corner ? spec.hullFrame().defaultBlockState()
                    : Fleet.gallery.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
                b.put(new BlockPos(x, 2, zMin), corner ? Blocks.LANTERN.defaultBlockState()
                    : Fleet.rail.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH));
            }
            b.put(new BlockPos(0, 2, zMin), Blocks.LANTERN.defaultBlockState());
            // Side stern walls framing the quarterdeck
            for (int s : new int[]{-1, 1}) {
                b.put(new BlockPos(s * sternHalf, 1, zMin + 1), spec.trim().defaultBlockState());
                b.put(new BlockPos(s * sternHalf, 2, zMin + 1), Fleet.rail.defaultBlockState().setValue(Furniture.FACING, s < 0 ? Direction.WEST : Direction.EAST));
            }
        } else {
            for (int s : new int[]{-1, 1}) {
                b.put(new BlockPos(s * sternHalf, 1, zMin), Blocks.DARK_OAK_FENCE.defaultBlockState());
                b.put(new BlockPos(s * sternHalf, 2, zMin), Blocks.LANTERN.defaultBlockState());
            }
        }

        // 2. Symmetric level bowsprit + optional bowsprit Jib / Spinnaker sail!
        int bowLen = Math.min(5, 2 + mastCount);
        Block bowMast = spec.bowSail() != null && Sail.specOf(spec.bowSail().defaultBlockState()).foreAft() ? Fleet.gaffMast : Fleet.mast;
        for (int i = 1; i <= bowLen; i++) {
            b.put(new BlockPos(0, 0, zMax + i), bowMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z));
        }
        if (spec.bowSail() != null && bowLen >= 3) {
            boolean isForeAftBow = Sail.specOf(spec.bowSail().defaultBlockState()).foreAft();
            if (isForeAftBow) {
                // Triangular bowsprit jib rising cleanly above the bowsprit
                for (int dy = 1; dy <= 3; dy++) {
                    int rowLen = 4 - dy;
                    for (int i = 1; i <= rowLen; i++) {
                        b.put(new BlockPos(0, dy, zMax + i), spec.bowSail().defaultBlockState()
                            .setValue(Sail.FACING, Direction.EAST)
                            .setValue(Sail.TOP, dy == 3)
                            .setValue(Sail.BOTTOM, dy == 1));
                    }
                }
            } else {
                // Ballooning spinnaker / spritsail at the bow
                for (int x = -1; x <= 1; x++) {
                    b.put(new BlockPos(x, 3, zMax + 2), Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.X));
                    for (int dy = 1; dy <= 2; dy++) {
                        b.put(new BlockPos(x, 3 - dy, zMax + 2), spec.bowSail().defaultBlockState()
                            .setValue(Sail.FACING, Direction.NORTH)
                            .setValue(Sail.TOP, dy == 1)
                            .setValue(Sail.BOTTOM, dy == 2));
                    }
                }
            }
        }

        // Deck cargo & furnishings so NPC ships look lived-in and detailed
        if (beam >= 2 && zMax - zMin >= 10) {
            b.put(new BlockPos(-Math.max(1, beam - 1), 0, zMid - 1), Blocks.BARREL.defaultBlockState());
            b.put(new BlockPos(Math.max(1, beam - 1), 0, zMid - 1), Blocks.BARREL.defaultBlockState());
            if (beam >= 3) {
                b.put(new BlockPos(-1, 0, zMax - 2), Blocks.BARREL.defaultBlockState());
                b.put(new BlockPos(1, 0, zMax - 2), Fleet.bollard.defaultBlockState());
                b.put(new BlockPos(0, 0, zMax - 1), Blocks.LANTERN.defaultBlockState());
            }
        }

        // 3. Underwater rudder(s) under the stern keel
        int rudderY = helmDeckY - depth - 1;
        b.put(new BlockPos(0, rudderY, zMin), Fleet.rudder.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
        if (beam >= 3) {
            b.put(new BlockPos(0, rudderY + 1, zMin - 1), Fleet.rudder.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH));
        }

        // 4. Helm at (0, 0, 0) with GUARANTEED clear space at (0, 0, -1), (0, 0, -2), (-1..1, 0, -1)
        b.put(BlockPos.ZERO, Fleet.wheel.defaultBlockState());
        b.put(new BlockPos(1, 0, 0), Fleet.winch.defaultBlockState());
        if (playerShip) {
            b.put(new BlockPos(-1, 0, 1), Fleet.anchor.defaultBlockState());
            b.put(new BlockPos(Math.min(beam, 2), 0, zMax - 2), Fleet.bollard.defaultBlockState());
            if (depth >= 2) {
                b.put(new BlockPos(-1, 0, 2), Fleet.pump.defaultBlockState());
                b.put(new BlockPos(-1, helmDeckY - 1, zMid), Blocks.CHEST.defaultBlockState());
                b.put(new BlockPos(1, helmDeckY - 1, zMid), Blocks.BARREL.defaultBlockState());
                b.put(new BlockPos(0, helmDeckY - 1, zMid + 1), Blocks.FURNACE.defaultBlockState());
            } else {
                b.put(new BlockPos(-1, 0, zMax - 2), Blocks.CHEST.defaultBlockState());
            }
        }

        // 5. Broadside naval cannons (mounted symmetrically on both sides)
        if (cannonsPerSide > 0) {
            int startZ = Math.max(3, zMid - cannonsPerSide);
            for (int i = 0; i < cannonsPerSide; i++) {
                int cz = Math.min(zMax - 3, startZ + i * 3);
                int sideX = Math.min(beam, Math.max(1, Math.min(cz - zMin, zMax - cz)));
                if (sideX >= 2) {
                    b.put(new BlockPos(-sideX, 0, cz), spec.cannonBlock().defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
                    b.put(new BlockPos(sideX, 0, cz), spec.cannonBlock().defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
                }
            }
        }

        // 6. Symmetric masts, horizontal yards, billowing sails, ratlines & mast finials
        int[] mastZ = switch (mastCount) {
            case 1 -> new int[]{Math.max(2, zMid)};
            case 2 -> new int[]{Math.max(3, zMid - 3), Math.min(zMax - 3, zMid + 4)};
            default -> new int[]{Math.max(3, zMid - 5), zMid + 1, Math.min(zMax - 3, zMid + 7)};
        };
        for (int idx = 0; idx < mastZ.length; idx++) {
            int mz = mastZ[idx];
            int mastH = 6 + depth * 2 + (idx == mastZ.length / 2 ? 2 : 0);
            boolean useForeAft = spec.foreAftMain() || (spec.mixedMizzen() && idx == 0);
            Block mastBlock = useForeAft ? Fleet.gaffMast : Fleet.mast;
            for (int y = 0; y < mastH; y++) b.put(new BlockPos(0, y, mz), mastBlock.defaultBlockState());
            b.put(new BlockPos(0, mastH, mz), Fleet.spire.defaultBlockState());

            // Crow's nest lookout platform near top of main masts on larger ships
            if (spec.crowsNest() && mastH >= 10 && !useForeAft) {
                int nestY = mastH - 2;
                for (int nx = -1; nx <= 1; nx++) for (int nz = -1; nz <= 1; nz++) {
                    if (nx == 0 && nz == 0) continue;
                    b.put(new BlockPos(nx, nestY, mz + nz), spec.deckPlank().defaultBlockState());
                }
            }

            // Shrouds on both sides
            int shroudX = Math.max(1, beam - 1);
            for (int side : new int[]{-1, 1}) {
                for (int y = 0; y < mastH - 2; y++) {
                    b.put(new BlockPos(side * shroudX, y, mz),
                        Fleet.shroud.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
                }
            }

            if (useForeAft) {
                // Fore-and-aft rig on gaff_mast: raised boom at y=2 + triangular/gaff/lateen/junk/storm/crab-claw sail!
                Block faSail = (spec.mixedMizzen() && !spec.foreAftMain()) ? spec.upperSail() : spec.mainSail();
                int boomY = 2;
                int boomLen = Math.min(5, Math.max(3, (mastH - boomY) - 1));
                int maxAft = mz - Math.max(zMin + 1, 1);
                boomLen = Math.min(boomLen, Math.max(2, maxAft));
                // Horizontal boom extending aft (-Z) from the gaff_mast
                for (int i = 1; i <= boomLen; i++) {
                    b.put(new BlockPos(0, boomY, mz - i), Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z));
                }
                int sailTopY = mastH - 1;
                int h = Math.max(1, sailTopY - boomY);
                boolean tri = Sail.isTriangular(faSail) || faSail == Fleet.crabClawSail;
                for (int y = boomY + 1; y <= sailTopY; y++) {
                    int rowLen = tri ? Math.max(1, (int) Math.round(boomLen * (double) (sailTopY - y + 1) / h)) : boomLen;
                    for (int i = 1; i <= rowLen; i++) {
                        b.put(new BlockPos(0, y, mz - i), faSail.defaultBlockState()
                            .setValue(Sail.FACING, Direction.EAST)
                            .setValue(Sail.TOP, y == sailTopY)
                            .setValue(Sail.BOTTOM, y == boomY + 1));
                    }
                }
            } else {
                // Square rig: 1-2 tiers of yards with mainSail on lower yard & upperSail (e.g. studding/royal) on top yard
                int tiers = mastH >= 11 ? 2 : 1;
                for (int t = 0; t < tiers; t++) {
                    int yardY = mastH - 1 - t * 4;
                    int span = Math.min(beam + 1, 2 + t);
                    Block tierSail = (t == 0 && tiers >= 2) ? spec.upperSail() : spec.mainSail();
                    for (int x = -span; x <= span; x++) {
                        b.put(new BlockPos(x, yardY, mz + 1),
                            Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.X));
                        int sailRows = 3;
                        for (int dy = 1; dy <= sailRows; dy++) {
                            if (yardY - dy < 1) continue;
                            var cloth = tierSail.defaultBlockState()
                                .setValue(Sail.TOP, dy == 1)
                                .setValue(Sail.BOTTOM, dy == sailRows);
                            b.put(new BlockPos(x, yardY - dy, mz + 1), cloth);
                        }
                    }
                }
            }
        }

        // Guarantee clear space behind the helm & directly above helm
        b.remove(new BlockPos(0, 0, -1));
        b.remove(new BlockPos(0, 1, -1));
        b.remove(new BlockPos(0, 0, -2));
        b.remove(new BlockPos(0, 1, 0));
        b.remove(new BlockPos(0, 2, 0));
        return toList(b);
    }

    private static List<Part> toList(Map<BlockPos, BlockState> map) {
        Mast.connectAll(map);
        var list = new ArrayList<Part>(map.size());
        for (var e : map.entrySet()) list.add(new Part(e.getKey(), e.getValue()));
        return list;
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
        for (int r = 10; r <= 28; r += 3) for (int i = 0; i < 16; i++) {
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
            ship.setPos(center.getX() + 0.5, y + 1.6, center.getZ() + 0.5);
            return ship;
        }
        return null;
    }
}
