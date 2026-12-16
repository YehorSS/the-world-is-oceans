package fleet;

import java.io.InputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Loads Mojang's official built-in Minecraft ship structures (shipwreck/rightsideup_full,
 * shipwreck/with_mast, end_city/ship) directly from the Minecraft JAR and outfits them
 * with our helm, underwater rudder, cannons, masts/gaff masts, and all custom sail rigs.
 */
final class VanillaHulls {
    private static final Map<String, List<Part>> CACHE = new ConcurrentHashMap<>();

    static List<Part> shipwreck(String template, int paletteIdx, Block mainSail, Block secondarySail,
            Block bowSail, boolean foreAndAft, boolean mixedMizzen, int cannonsPerSide, Block cannonType) {
        String key = template + ":" + paletteIdx + ":" + BuiltInRegistries.BLOCK.getKey(mainSail)
            + ":" + (secondarySail == null ? "n" : BuiltInRegistries.BLOCK.getKey(secondarySail))
            + ":" + (bowSail == null ? "n" : BuiltInRegistries.BLOCK.getKey(bowSail))
            + ":" + foreAndAft + ":" + mixedMizzen + ":" + cannonsPerSide;
        return CACHE.computeIfAbsent(key, k -> buildShipwreck(
            template, paletteIdx, mainSail, secondarySail, bowSail, foreAndAft, mixedMizzen, cannonsPerSide, cannonType));
    }

    static List<Part> endShip(Block mainSail, Block bowSail, Block cannonType) {
        String key = "end_ship:" + BuiltInRegistries.BLOCK.getKey(mainSail);
        return CACHE.computeIfAbsent(key, k -> buildEndShip(mainSail, bowSail, cannonType));
    }

    private static List<Part> buildShipwreck(String template, int paletteIdx, Block mainSail, Block secondarySail,
            Block bowSail, boolean foreAndAft, boolean mixedMizzen, int cannonsPerSide, Block cannonType) {
        // Original shipwreck size: X=0..8 (center 4), Y=0..8 (quarterdeck floor y=7, air y=8), Z=0..27 (bow=0, stern=27)
        // Rotate 180 deg so bow points to +Z, helm at (0,0,0) = orig (4, 8, 23), clear standing space at (0,0,-1)
        Map<BlockPos, BlockState> b = loadNbt("/data/minecraft/structure/shipwreck/" + template + ".nbt",
            paletteIdx, 4, 8, 23);

        // Convert any vanilla log masts/yardarms in with_mast.nbt into our Fleet.mast (and remove stray side yard stubs)
        var converted = new LinkedHashMap<BlockPos, BlockState>(b.size() + 128);
        for (var e : b.entrySet()) {
            BlockPos p = e.getKey();
            BlockState st = e.getValue();
            if ("with_mast".equals(template) && p.getY() >= -2 && st.is(net.minecraft.tags.BlockTags.LOGS)) {
                Direction.Axis ax = st.hasProperty(RotatedPillarBlock.AXIS) ? st.getValue(RotatedPillarBlock.AXIS) : Direction.Axis.Y;
                if (ax == Direction.Axis.Y && p.getX() == 0) {
                    converted.put(p, Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
                }
                continue; // clean horizontal log yardarms so our own yards & sails mount cleanly
            }
            converted.put(p, st);
        }
        b = converted;

        // Seal lower hull bilge (ny = -7..-4, i.e. orig y = 1..4) so Mojang's trapdoors/stair-gaps never flood the hold!
        // Ensures Hydrostatics detects a huge watertight air-pocket hold below the main deck (ny = -4) so main deck floats dry.
        for (int z = 1; z <= 18; z++) {
            for (int x = -3; x <= 3; x++) {
                // Solid watertight main deck at ny = -4 (replaces open trapdoors/gaps)
                BlockPos dp = new BlockPos(x, -4, z);
                BlockState ds = b.get(dp);
                if (Math.abs(x) <= 2 && (ds == null || ds.getBlock() instanceof TrapDoorBlock)) {
                    b.put(dp, Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
                // Solid watertight keel/bilge bottom at ny = -7 so flood-fill never leaks through bottom stairs
                if (Math.abs(x) <= 2 && z >= 4 && z <= 16) {
                    BlockPos kp = new BlockPos(x, -7, z);
                    BlockState ks = b.get(kp);
                    if (ks == null || !ks.isSolidRender()) {
                        b.put(kp, Blocks.DARK_OAK_PLANKS.defaultBlockState());
                    }
                }
            }
            // Watertight side bulwarks below main deck (ny = -6..-5)
            if (z >= 4 && z <= 16) {
                for (int y = -6; y <= -5; y++) {
                    for (int sx : new int[]{-3, 3}) {
                        BlockPos wp = new BlockPos(sx, y, z);
                        BlockState ws = b.get(wp);
                        if (ws == null || !ws.isSolidRender()) {
                            b.put(wp, Blocks.SPRUCE_PLANKS.defaultBlockState());
                        }
                    }
                }
            }
        }
        // Watertight bulkheads closing fore (z=4) & aft (z=16) ends of the sealed hold
        for (int bz : new int[]{4, 16}) {
            for (int y = -6; y <= -5; y++) {
                for (int x = -2; x <= 2; x++) {
                    b.put(new BlockPos(x, y, bz), Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
            }
        }

        // Guarantee solid deck under helm (0,-1,0), clear space behind helm (0,0,-1..-2), and place helm + underwater rudder
        b.put(new BlockPos(0, -1, 0), Blocks.SPRUCE_PLANKS.defaultBlockState());
        b.put(new BlockPos(0, -1, -1), Blocks.SPRUCE_PLANKS.defaultBlockState());
        b.remove(new BlockPos(0, 0, -1));
        b.remove(new BlockPos(0, 1, -1));
        b.remove(new BlockPos(0, 0, -2));
        b.remove(new BlockPos(0, 1, -2));
        b.put(BlockPos.ZERO, Fleet.wheel.defaultBlockState());
        b.put(new BlockPos(1, 0, 1), Fleet.winch.defaultBlockState());
        for (int ry = -7; ry <= -4; ry++) {
            b.put(new BlockPos(0, ry, -4), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));
        }

        // Broadside cannons along midship gunwales (orig y=5 -> ny=-3, x=+-3)
        Block gun = cannonType != null ? cannonType : Fleet.cannon;
        int[] gunZ = {6, 10, 14, 2};
        for (int i = 0; i < Math.min(cannonsPerSide, gunZ.length); i++) {
            int gz = gunZ[i];
            b.put(new BlockPos(-3, -3, gz), gun.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
            b.put(new BlockPos(3, -3, gz), gun.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
        }

        // Lanterns at stern & bow
        b.put(new BlockPos(-2, 0, -3), Blocks.LANTERN.defaultBlockState());
        b.put(new BlockPos(2, 0, -3), Blocks.LANTERN.defaultBlockState());

        // Rig our sails onto the vanilla ship!
        if ("with_mast".equals(template)) {
            // with_mast.nbt already has 3 masts at orig z=7 (nz=16), z=11 (nz=12), z=16 (nz=7)
            // Hang square/studding sails on fore (nz=16) & main (nz=12) masts, and optional fore-and-aft mizzen (nz=7)
            hangSquareOnMast(b, 16, 2, 6, 3, mainSail, secondarySail == Fleet.studdingSail ? Fleet.studdingSail : null);
            hangSquareOnMast(b, 12, 3, 9, 4, mainSail, secondarySail == Fleet.studdingSail ? Fleet.studdingSail : null);
            if (mixedMizzen && secondarySail != null) {
                // Replace mizzen mast upper part with gaff_mast + triangular fore-and-aft mizzen
                for (int y = -2; y <= 10; y++) b.put(new BlockPos(0, y, 7), Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
                for (int x = -4; x <= 4; x++) if (x != 0) b.remove(new BlockPos(x, 6, 8));
                addForeAftSail(b, 7, 1, 5, 6, secondarySail);
            } else {
                hangSquareOnMast(b, 7, 2, 6, 3, mainSail, null);
            }
        } else if (foreAndAft) {
            // rightsideup_full.nbt clean hull: erect our gaff_masts + raised L-booms + triangular/battened sails
            boolean twoMast = mainSail == Fleet.bermudaSail || mainSail == Fleet.crabClawSail;
            int[] mz = twoMast ? new int[]{14, 7} : new int[]{16, 11, 6};
            for (int i = 0; i < mz.length; i++) {
                int z = mz[i];
                int topY = (i == 1 || mz.length == 2 && i == 0) ? 10 : 8;
                int boomLen = (i == 0) ? 4 : 5;
                for (int y = -4; y <= topY; y++) {
                    b.put(new BlockPos(0, y, z), Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
                }
                b.put(new BlockPos(0, topY + 1, z), Fleet.spire.defaultBlockState());
                Block sBlk = (i == mz.length - 1 && secondarySail != null) ? secondarySail : mainSail;
                addForeAftSail(b, z, 0, boomLen, topY - 1, sBlk);
            }
        } else {
            // rightsideup_full.nbt with mixed square fore + fore-and-aft main/mizzen (e.g. Storm Brigantine)
            for (int y = -4; y <= 9; y++) b.put(new BlockPos(0, y, 15), Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
            b.put(new BlockPos(0, 10, 15), Fleet.spire.defaultBlockState());
            hangSquareOnMast(b, 15, 3, 7, 3, mainSail, null);

            for (int y = -4; y <= 10; y++) b.put(new BlockPos(0, y, 8), Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
            b.put(new BlockPos(0, 11, 8), Fleet.spire.defaultBlockState());
            addForeAftSail(b, 8, 1, 5, 7, secondarySail != null ? secondarySail : mainSail);
        }

        // Bowsprit jib / spinnaker at the prow (orig z=0..5 -> nz=18..23)
        if (bowSail != null) {
            if (bowSail == Fleet.spinnakerSail) {
                for (int x = -2; x <= 2; x++) {
                    b.put(new BlockPos(x, 4, 21), Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.X));
                    for (int y = 1; y <= 3; y++) {
                        b.put(new BlockPos(x, y, 21), bowSail.defaultBlockState().setValue(Sail.FACING, Direction.SOUTH));
                    }
                }
            } else {
                // Clean bowsprit gaff_mast boom with smooth triangular jib
                var zBoom = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z);
                for (int k = 0; k < 4; k++) {
                    int z = 19 + k;
                    b.put(new BlockPos(0, 0, z), zBoom);
                    for (int y = 1; y <= 4 - k; y++) {
                        b.put(new BlockPos(0, y, z), bowSail.defaultBlockState().setValue(Sail.FACING, Direction.EAST));
                    }
                }
            }
        }

        return finalizeParts(b);
    }

    private static List<Part> buildEndShip(Block mainSail, Block bowSail, Block cannonType) {
        // Original end_city/ship.nbt: X=0..12 (center 6), Y=0..23, Z=0..28 (dragon head bow=0, stern=28)
        // Rotate 180 deg so bow (+Z) has Dragon Head, helm at (0,0,0) = orig (6, 10, 23)
        Map<BlockPos, BlockState> b = loadNbt("/data/minecraft/structure/end_city/ship.nbt", 0, 6, 10, 23);

        // Seal lower purpur hold (ny = -9..-5, orig y = 1..5) so the End Ship floats high and dry!
        for (int z = 3; z <= 17; z++) {
            for (int x = -3; x <= 3; x++) {
                if (Math.abs(x) <= 2) {
                    BlockPos kp = new BlockPos(x, -9, z);
                    if (!b.containsKey(kp) || !b.get(kp).isSolidRender()) b.put(kp, Blocks.PURPUR_BLOCK.defaultBlockState());
                    BlockPos dp = new BlockPos(x, -5, z);
                    if (!b.containsKey(dp) || !b.get(dp).isSolidRender()) b.put(dp, Blocks.PURPUR_BLOCK.defaultBlockState());
                }
            }
            for (int y = -8; y <= -6; y++) {
                for (int sx : new int[]{-3, 3}) {
                    BlockPos wp = new BlockPos(sx, y, z);
                    if (!b.containsKey(wp) || !b.get(wp).isSolidRender()) b.put(wp, Blocks.PURPUR_BLOCK.defaultBlockState());
                }
            }
        }
        for (int bz : new int[]{3, 17}) {
            for (int y = -8; y <= -6; y++) {
                for (int x = -2; x <= 2; x++) b.put(new BlockPos(x, y, bz), Blocks.PURPUR_BLOCK.defaultBlockState());
            }
        }

        // Ensure dry helm deck & clear standing space behind helm
        b.put(new BlockPos(0, -1, 0), Blocks.PURPUR_BLOCK.defaultBlockState());
        b.put(new BlockPos(0, -1, -1), Blocks.PURPUR_BLOCK.defaultBlockState());
        b.remove(new BlockPos(0, 0, -1));
        b.remove(new BlockPos(0, 1, -1));
        b.remove(new BlockPos(0, 0, -2));
        b.remove(new BlockPos(0, 1, -2));
        b.put(BlockPos.ZERO, Fleet.wheel.defaultBlockState());
        b.put(new BlockPos(1, 0, 1), Fleet.winch.defaultBlockState());

        // Underwater rudder at stern
        for (int ry = -9; ry <= -5; ry++) {
            b.put(new BlockPos(0, ry, -4), Fleet.rudder.defaultBlockState().setValue(Rudder.FACING, Direction.SOUTH));
        }

        // Convert upper central Purpur mast at nz=9 (orig z=14) into Fleet.mast + grand sails
        for (int y = 0; y <= 13; y++) {
            b.put(new BlockPos(0, y, 9), Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
        }
        b.put(new BlockPos(0, 14, 9), Fleet.spire.defaultBlockState());
        hangSquareOnMast(b, 9, 4, 11, 5, mainSail, Fleet.studdingSail);

        // Foremast with spinnaker/bermuda sail behind Dragon Head
        for (int y = -2; y <= 8; y++) {
            b.put(new BlockPos(0, y, 16), Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Y));
        }
        addForeAftSail(b, 16, 1, 4, 6, bowSail != null ? bowSail : Fleet.bermudaSail);

        // Broadside cannons on midship railings
        Block gun = cannonType != null ? cannonType : Fleet.longCannon;
        for (int gz : new int[]{6, 12}) {
            b.put(new BlockPos(-4, -2, gz), gun.defaultBlockState().setValue(Furniture.FACING, Direction.WEST));
            b.put(new BlockPos(4, -2, gz), gun.defaultBlockState().setValue(Furniture.FACING, Direction.EAST));
        }

        return finalizeParts(b);
    }

    private static void hangSquareOnMast(Map<BlockPos, BlockState> b, int z, int bottomY, int yardY, int halfW,
            Block sailBlock, Block studdingBlock) {
        var xMast = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.X);
        var sState = sailBlock.defaultBlockState().setValue(Sail.FACING, Direction.SOUTH);
        for (int x = -halfW; x <= halfW; x++) {
            if (x != 0) b.put(new BlockPos(x, yardY, z), xMast);
            for (int y = bottomY; y < yardY; y++) {
                if (x == 0 && Mast.isMast(b.get(new BlockPos(0, y, z)))) continue;
                b.put(new BlockPos(x, y, z), sState);
            }
        }
        if (studdingBlock != null) {
            var stState = studdingBlock.defaultBlockState().setValue(Sail.FACING, Direction.SOUTH);
            int sx = halfW + 1;
            b.put(new BlockPos(-sx, yardY, z), xMast);
            b.put(new BlockPos(sx, yardY, z), xMast);
            for (int y = bottomY + 1; y < yardY; y++) {
                b.put(new BlockPos(-sx, y, z), stState);
                b.put(new BlockPos(sx, y, z), stState);
            }
        }
    }

    private static void addForeAftSail(Map<BlockPos, BlockState> b, int mastZ, int boomY, int boomLen, int height, Block sailBlock) {
        var zBoom = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, Direction.Axis.Z);
        var sState = sailBlock.defaultBlockState().setValue(Sail.FACING, Direction.EAST);
        for (int k = 1; k <= boomLen; k++) {
            b.put(new BlockPos(0, boomY, mastZ - k), zBoom);
            int maxH = Math.max(1, (int) Math.ceil(height * (1.0 - (k - 1) / (double) boomLen)));
            for (int dy = 1; dy <= maxH; dy++) {
                BlockPos sp = new BlockPos(0, boomY + dy, mastZ - k);
                if (!b.containsKey(sp)) b.put(sp, sState);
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

    private static Map<BlockPos, BlockState> loadNbt(String resourcePath, int paletteIdx, int originX, int originY, int originZ) {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        try (InputStream in = VanillaHulls.class.getResourceAsStream(resourcePath)) {
            if (in == null) return out;
            CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            ListTag palTag;
            var palettesOpt = root.getList("palettes");
            if (palettesOpt.isPresent() && !palettesOpt.get().isEmpty()) {
                ListTag all = palettesOpt.get();
                palTag = all.getList(Math.floorMod(paletteIdx, all.size())).orElseThrow();
            } else {
                palTag = root.getList("palette").orElseThrow();
            }
            BlockState[] palette = new BlockState[palTag.size()];
            for (int i = 0; i < palTag.size(); i++) {
                palette[i] = readState(palTag.getCompound(i).orElse(new CompoundTag()));
            }
            ListTag blocks = root.getList("blocks").orElse(new ListTag());
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag entry = blocks.getCompound(i).orElse(null);
                if (entry == null) continue;
                int stateIdx = entry.getInt("state").orElse(0);
                if (stateIdx < 0 || stateIdx >= palette.length) continue;
                BlockState st = palette[stateIdx];
                if (st.isAir() || st.is(Blocks.STRUCTURE_BLOCK) || st.is(Blocks.JIGSAW) || st.is(Blocks.BARRIER)) continue;
                ListTag posTag = entry.getList("pos").orElse(null);
                if (posTag == null || posTag.size() < 3) continue;
                int x = posTag.getInt(0).orElse(0);
                int y = posTag.getInt(1).orElse(0);
                int z = posTag.getInt(2).orElse(0);
                // Rotate 180 deg around Y so bow (-Z in vanilla NBT) points to +Z
                int nx = originX - x;
                int ny = y - originY;
                int nz = originZ - z;
                out.put(new BlockPos(nx, ny, nz), st.rotate(Rotation.CLOCKWISE_180));
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to load vanilla ship structure " + resourcePath, e);
        }
        return out;
    }

    private static BlockState readState(CompoundTag tag) {
        String name = tag.getString("Name").orElse("minecraft:air");
        Block block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(name)).orElse(Blocks.AIR);
        BlockState st = block.defaultBlockState();
        var propsOpt = tag.getCompound("Properties");
        if (propsOpt.isPresent()) {
            CompoundTag props = propsOpt.get();
            var def = block.getStateDefinition();
            for (String key : props.keySet()) {
                Property<?> prop = def.getProperty(key);
                if (prop != null) st = applyProp(st, prop, props.getString(key).orElse(""));
            }
        }
        return st;
    }

    private static <T extends Comparable<T>> BlockState applyProp(BlockState st, Property<T> prop, String val) {
        return prop.getValue(val).map(v -> st.setValue(prop, v)).orElse(st);
    }
}
