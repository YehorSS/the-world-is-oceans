package fleet;

import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;

final class Mast extends RotatedPillarBlock {
    static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    static final BooleanProperty EAST = BlockStateProperties.EAST;
    static final BooleanProperty WEST = BlockStateProperties.WEST;
    static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    Mast(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
            .setValue(NORTH, false).setValue(SOUTH, false).setValue(EAST, false).setValue(WEST, false).setValue(DOWN, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(NORTH, SOUTH, EAST, WEST, DOWN);
    }

    static boolean isMast(BlockState state) { return state != null && state.getBlock() instanceof Mast; }

    private static boolean attaches(BlockState neighbor, Direction.Axis selfAxis) {
        return neighbor != null && isMast(neighbor) && neighbor.getValue(AXIS) != selfAxis;
    }

    static BlockState connect(BlockState state, java.util.function.Function<Direction, BlockState> neighbor) {
        Direction.Axis ax = state.getValue(AXIS);
        return state
            .setValue(NORTH, ax != Direction.Axis.Z && attaches(neighbor.apply(Direction.NORTH), ax))
            .setValue(SOUTH, ax != Direction.Axis.Z && attaches(neighbor.apply(Direction.SOUTH), ax))
            .setValue(EAST, ax != Direction.Axis.X && attaches(neighbor.apply(Direction.EAST), ax))
            .setValue(WEST, ax != Direction.Axis.X && attaches(neighbor.apply(Direction.WEST), ax))
            .setValue(DOWN, ax != Direction.Axis.Y && attaches(neighbor.apply(Direction.DOWN), ax));
    }

    static void connectAll(java.util.Map<BlockPos, BlockState> blocks) {
        for (var entry : blocks.entrySet()) {
            BlockPos p = entry.getKey();
            BlockState s = entry.getValue();
            if (s.is(Fleet.rail)) entry.setValue(Rail.connect(s, d -> blocks.get(p.relative(d))));
            else if (isMast(s)) entry.setValue(Mast.connect(s, d -> blocks.get(p.relative(d))));
            else if (s.getBlock() instanceof Machinery.ConduitBlock cb) entry.setValue(cb.connect(s, d -> blocks.get(p.relative(d))));
        }
    }

    static void connectParts(java.util.List<Part> parts) {
        var map = new java.util.HashMap<BlockPos, BlockState>(parts.size() * 2);
        for (var part : parts) map.put(part.pos(), part.state());
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            BlockState s = part.state();
            BlockState updated = s;
            if (s.is(Fleet.rail)) updated = Rail.connect(s, d -> map.get(part.pos().relative(d)));
            else if (isMast(s)) updated = Mast.connect(s, d -> map.get(part.pos().relative(d)));
            else if (s.getBlock() instanceof Machinery.ConduitBlock cb) updated = cb.connect(s, d -> map.get(part.pos().relative(d)));
            else if (Sail.isSail(s)) {
                var f = s.getValue(Sail.FACING);
                var up = map.get(part.pos().above());
                var dn = map.get(part.pos().below());
                updated = s.setValue(Sail.TOP, up == null || !Sail.isSail(up) || up.getValue(Sail.FACING) != f)
                    .setValue(Sail.BOTTOM, dn == null || !Sail.isSail(dn) || dn.getValue(Sail.FACING) != f);
            }
            if (updated != s) parts.set(i, new Part(part.pos(), updated));
        }
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var pos = ctx.getClickedPos();
        return connect(super.getStateForPlacement(ctx), d -> ctx.getLevel().getBlockState(pos.relative(d)));
    }

    @Override protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks,
            BlockPos pos, Direction dir, BlockPos otherPos, BlockState neighbor, RandomSource random) {
        if (dir == Direction.UP) return state;
        return connect(state, d -> d == dir ? neighbor : level.getBlockState(pos.relative(d)));
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState r = super.rotate(state, rotation);
        boolean n = state.getValue(NORTH), s = state.getValue(SOUTH), e = state.getValue(EAST), w = state.getValue(WEST);
        return switch (rotation) {
            case CLOCKWISE_90 -> r.setValue(NORTH, w).setValue(EAST, n).setValue(SOUTH, e).setValue(WEST, s);
            case CLOCKWISE_180 -> r.setValue(NORTH, s).setValue(EAST, w).setValue(SOUTH, n).setValue(WEST, e);
            case COUNTERCLOCKWISE_90 -> r.setValue(NORTH, e).setValue(EAST, s).setValue(SOUTH, w).setValue(WEST, n);
            default -> r;
        };
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return switch (mirror) {
            case LEFT_RIGHT -> state.setValue(NORTH, state.getValue(SOUTH)).setValue(SOUTH, state.getValue(NORTH));
            case FRONT_BACK -> state.setValue(EAST, state.getValue(WEST)).setValue(WEST, state.getValue(EAST));
            default -> state;
        };
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        VoxelShape shape = switch (state.getValue(AXIS)) {
            case X -> box(0,5,5,16,11,11);
            case Y -> box(5,0,5,11,16,11);
            case Z -> box(5,5,0,11,11,16);
        };
        if (state.getValue(NORTH)) shape = Shapes.or(shape, box(5, 5, 0, 11, 11, 6));
        if (state.getValue(SOUTH)) shape = Shapes.or(shape, box(5, 5, 10, 11, 11, 16));
        if (state.getValue(EAST)) shape = Shapes.or(shape, box(10, 5, 5, 16, 11, 11));
        if (state.getValue(WEST)) shape = Shapes.or(shape, box(0, 5, 5, 6, 11, 11));
        if (state.getValue(DOWN)) shape = Shapes.or(shape, box(5, 0, 5, 11, 6, 11));
        return shape;
    }
}

final class Spire extends Block {
    Spire(Properties properties) { super(properties); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return box(5,0,5,11,16,11);
    }
}

final class Sail extends Block {
    record Spec(boolean foreAft, double downwind, double upwind, double maxAngle, double stormResist) {}
    static final Spec SQUARE_SPEC = new Spec(false, 1.05, 0.0, 135.0, 0.0);

    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final BooleanProperty TOP = BooleanProperty.create("top");
    static final BooleanProperty BOTTOM = BooleanProperty.create("bottom");
    final Spec spec;

    Sail(Properties properties) { this(properties, SQUARE_SPEC); }
    Sail(Properties properties, Spec spec) {
        super(properties);
        this.spec = spec;
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
            .setValue(TOP, true).setValue(BOTTOM, true));
    }

    static boolean isSail(BlockState state) { return state != null && state.getBlock() instanceof Sail; }
    static Spec specOf(BlockState state) { return state != null && state.getBlock() instanceof Sail s ? s.spec : SQUARE_SPEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(FACING, TOP, BOTTOM);
    }

    private boolean end(BlockState neighbor, Direction facing) {
        return !isSail(neighbor) || neighbor.getValue(FACING) != facing;
    }

    /** Compute smart facing for fore-and-aft sails placed on a gaff_mast (auto-aligns lengthwise!). */
    static Direction autoFacing(BlockState state, Direction clickedFace, BlockState clickedAgainst, Direction fallback) {
        if (!specOf(state).foreAft() || clickedAgainst == null || !clickedAgainst.is(Fleet.gaffMast)) return fallback;
        Direction.Axis mastAxis = clickedAgainst.getValue(Mast.AXIS);
        if (mastAxis == Direction.Axis.Z) return Direction.EAST;
        if (mastAxis == Direction.Axis.X) return Direction.SOUTH;
        // Clicked on the side of a vertical gaff_mast -> align sail along that horizontal boom direction
        if (clickedFace != null && clickedFace.getAxis().isHorizontal()) return clickedFace.getClockWise();
        return fallback;
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var pos = ctx.getClickedPos();
        var clickedFace = ctx.getClickedFace();
        var against = ctx.getLevel().getBlockState(pos.relative(clickedFace.getOpposite()));
        var facing = autoFacing(defaultBlockState(), clickedFace, against, ctx.getHorizontalDirection());
        return defaultBlockState().setValue(FACING, facing)
            .setValue(TOP, end(ctx.getLevel().getBlockState(pos.above()), facing))
            .setValue(BOTTOM, end(ctx.getLevel().getBlockState(pos.below()), facing));
    }

    @Override protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks,
            BlockPos pos, Direction dir, BlockPos otherPos, BlockState neighbor, RandomSource random) {
        if (dir.getAxis() != Direction.Axis.Y) return state;
        return state.setValue(dir == Direction.UP ? TOP : BOTTOM, end(neighbor, state.getValue(FACING)));
    }

    static boolean isTriangular(Block b) {
        return b == Fleet.bermudaSail || b == Fleet.staysail || b == Fleet.jibSail || b == Fleet.lateenSail;
    }

    /**
     * Detect an L-shaped or Г-shaped gaff_mast frame touching `start` and return all extra sail
     * positions to auto-fill the entire 2D sail (rectangle under a Г-gaff, tapered triangle above an L-boom).
     */
    static java.util.List<BlockPos> fillGaffFrame(BlockPos start, BlockState state,
            java.util.function.Function<BlockPos, BlockState> getBlock) {
        var result = new java.util.ArrayList<BlockPos>();
        if (!specOf(state).foreAft()) return result;

        BlockPos poleRef = null;
        Direction boomDir = null;
        boolean lShape = false; // true = bottom boom (L), false = top gaff (Г)

        BlockState upSt = getBlock.apply(start.above());
        BlockState dnSt = getBlock.apply(start.below());
        if (upSt != null && upSt.is(Fleet.gaffMast) && upSt.getValue(Mast.AXIS) != Direction.Axis.Y) {
            // Clicked underneath a top horizontal gaff (Г-shape)
            Direction.Axis ax = upSt.getValue(Mast.AXIS);
            for (Direction d : ax == Direction.Axis.X ? new Direction[]{Direction.EAST, Direction.WEST} : new Direction[]{Direction.NORTH, Direction.SOUTH}) {
                for (int i = 1; i <= 16; i++) {
                    BlockPos p = start.above().relative(d, i);
                    BlockState s = getBlock.apply(p);
                    if (s == null || !s.is(Fleet.gaffMast)) break;
                    if (s.getValue(Mast.AXIS) == Direction.Axis.Y) { poleRef = p; boomDir = d.getOpposite(); break; }
                }
                if (poleRef != null) break;
            }
        } else if (dnSt != null && dnSt.is(Fleet.gaffMast) && dnSt.getValue(Mast.AXIS) != Direction.Axis.Y) {
            // Clicked above a bottom horizontal boom (L-shape)
            lShape = true;
            Direction.Axis ax = dnSt.getValue(Mast.AXIS);
            for (Direction d : ax == Direction.Axis.X ? new Direction[]{Direction.EAST, Direction.WEST} : new Direction[]{Direction.NORTH, Direction.SOUTH}) {
                for (int i = 1; i <= 16; i++) {
                    BlockPos p = start.below().relative(d, i);
                    BlockState s = getBlock.apply(p);
                    if (s == null || !s.is(Fleet.gaffMast)) break;
                    if (s.getValue(Mast.AXIS) == Direction.Axis.Y) { poleRef = p; boomDir = d.getOpposite(); break; }
                }
                if (poleRef != null) break;
            }
        } else {
            // Clicked on the side of a vertical gaff_mast pole
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockState s = getBlock.apply(start.relative(d));
                if (s != null && s.is(Fleet.gaffMast) && s.getValue(Mast.AXIS) == Direction.Axis.Y) {
                    poleRef = start.relative(d);
                    boomDir = d.getOpposite();
                    break;
                }
            }
        }
        if (poleRef == null || boomDir == null) return result;

        // Measure vertical gaff_mast pole [yBot..yTop]
        int yTop = poleRef.getY(), yBot = poleRef.getY();
        while (yTop - poleRef.getY() < 16) {
            BlockState s = getBlock.apply(new BlockPos(poleRef.getX(), yTop + 1, poleRef.getZ()));
            if (s != null && s.is(Fleet.gaffMast) && s.getValue(Mast.AXIS) == Direction.Axis.Y) yTop++;
            else break;
        }
        while (poleRef.getY() - yBot < 16) {
            BlockState s = getBlock.apply(new BlockPos(poleRef.getX(), yBot - 1, poleRef.getZ()));
            if (s != null && s.is(Fleet.gaffMast) && s.getValue(Mast.AXIS) == Direction.Axis.Y) yBot--;
            else break;
        }

        // Measure horizontal gaff (at yTop) or raised/bottom boom (at ANY height yBot..yTop-1) along boomDir
        int topLen = 0, botLen = 0, boomY = yBot;
        for (int i = 1; i <= 16; i++) {
            BlockState s = getBlock.apply(new BlockPos(poleRef.getX(), yTop, poleRef.getZ()).relative(boomDir, i));
            if (s != null && s.is(Fleet.gaffMast) && s.getValue(Mast.AXIS) == boomDir.getAxis()) topLen = i;
            else break;
        }
        // Scan all heights below yTop to find a raised L-boom (e.g. 1-2 blocks above deck as in real yachts!)
        for (int y = yBot; y < yTop; y++) {
            int len = 0;
            for (int i = 1; i <= 16; i++) {
                BlockState s = getBlock.apply(new BlockPos(poleRef.getX(), y, poleRef.getZ()).relative(boomDir, i));
                if (s != null && s.is(Fleet.gaffMast) && s.getValue(Mast.AXIS) == boomDir.getAxis()) len = i;
                else break;
            }
            if (len > botLen) { botLen = len; boomY = y; }
        }

        if (topLen > 0 && (!lShape || botLen == 0)) {
            // Г-shape (or closed [ ] frame): full 2D sail under top gaff, or hanging triangle for triangular sails
            int fillMinY = botLen > 0 ? boomY + 1 : yBot;
            int fillMaxY = yTop - 1;
            int h = Math.max(1, fillMaxY - fillMinY + 1);
            boolean tri = botLen == 0 && isTriangular(state.getBlock());
            for (int y = fillMaxY; y >= fillMinY; y--) {
                int rowLen = tri ? Math.max(1, (int) Math.round(topLen * (double) (y - fillMinY + 1) / h)) : topLen;
                for (int i = 1; i <= rowLen; i++) {
                    BlockPos p = new BlockPos(poleRef.getX(), y, poleRef.getZ()).relative(boomDir, i);
                    if (!p.equals(start)) result.add(p);
                }
            }
        } else if (botLen > 0) {
            // L-shape / raised boom (e.g. 5x5 vertical pole + boom 1-2 blocks above deck): auto-fill crisp 5-4-3-2-1 triangle!
            int fillMinY = boomY + 1;
            int fillMaxY = yTop;
            int h = Math.max(1, fillMaxY - fillMinY + 1);
            for (int y = fillMinY; y <= fillMaxY; y++) {
                int rowLen = Math.max(1, (int) Math.round(botLen * (double) (fillMaxY - y + 1) / h));
                for (int i = 1; i <= rowLen; i++) {
                    BlockPos p = new BlockPos(poleRef.getX(), y, poleRef.getZ()).relative(boomDir, i);
                    if (!p.equals(start)) result.add(p);
                }
            }
        } else {
            // Plain vertical gaff_mast without boom/gaff: fill vertical strip along the pole
            for (int y = yTop; y >= yBot; y--) {
                BlockPos p = new BlockPos(poleRef.getX(), y, poleRef.getZ()).relative(boomDir, 1);
                if (!p.equals(start)) result.add(p);
            }
        }
        return result;
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state,
            net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        if (level.isClientSide() || !(placer instanceof net.minecraft.world.entity.player.Player player) || player.isShiftKeyDown()) return;
        // 1. L-shaped or Г-shaped gaff_mast frame -> 1-click full 2D fore-and-aft sail fill!
        var gaffCells = fillGaffFrame(pos, state, level::getBlockState);
        if (!gaffCells.isEmpty()) {
            for (BlockPos target : gaffCells) {
                if (!level.getBlockState(target).canBeReplaced()) continue;
                if (!consumeSail(player, stack)) break;
                BlockState placed = state
                    .setValue(TOP, end(level.getBlockState(target.above()), state.getValue(FACING)))
                    .setValue(BOTTOM, end(level.getBlockState(target.below()), state.getValue(FACING)));
                level.setBlock(target, placed, 3);
            }
            // Refresh TOP/BOTTOM seams across the filled sail
            var all = new java.util.ArrayList<BlockPos>(gaffCells.size() + 1);
            all.add(pos); all.addAll(gaffCells);
            for (BlockPos target : all) {
                BlockState cur = level.getBlockState(target);
                if (isSail(cur)) {
                    BlockState fixed = cur
                        .setValue(TOP, end(level.getBlockState(target.above()), cur.getValue(FACING)))
                        .setValue(BOTTOM, end(level.getBlockState(target.below()), cur.getValue(FACING)));
                    if (fixed != cur) level.setBlock(target, fixed, 3);
                }
            }
            return;
        }
        // 2. Classic horizontal yardarm fill
        var above = level.getBlockState(pos.above());
        boolean underYard = Mast.isMast(above) && above.getValue(Mast.AXIS) != Direction.Axis.Y;
        Direction.Axis spanAxis = underYard ? above.getValue(Mast.AXIS)
            : isSail(above) ? state.getValue(FACING).getClockWise().getAxis() : null;
        if (spanAxis != null) {
            Direction[] dirs = spanAxis == Direction.Axis.X
                ? new Direction[]{Direction.EAST, Direction.WEST}
                : new Direction[]{Direction.NORTH, Direction.SOUTH};
            for (Direction dir : dirs) {
                for (int i = 1; i <= 16; i++) {
                    BlockPos target = pos.relative(dir, i);
                    BlockState up = level.getBlockState(target.above());
                    boolean match = underYard ? (Mast.isMast(up) && up.getValue(Mast.AXIS) == spanAxis) : isSail(up);
                    if (!match) break;
                    if (!level.getBlockState(target).canBeReplaced()) continue;
                    if (!consumeSail(player, stack)) return;
                    BlockState placed = state
                        .setValue(TOP, end(up, state.getValue(FACING)))
                        .setValue(BOTTOM, end(level.getBlockState(target.below()), state.getValue(FACING)));
                    level.setBlock(target, placed, 3);
                }
            }
        }
    }

    static boolean consumeSail(net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack held) {
        if (player.hasInfiniteMaterials()) return true;
        var targetItem = held.getItem();
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var s = inv.getItem(i);
            if (s.is(targetItem) && s.getCount() > (s == held ? 1 : 0)) {
                s.shrink(1);
                return true;
            }
        }
        return false;
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case NORTH -> box(0,0,2,16,16,9);
            case SOUTH -> box(0,0,7,16,16,14);
            case WEST -> box(2,0,0,9,16,16);
            default -> box(7,0,0,14,16,16);
        };
    }
}
