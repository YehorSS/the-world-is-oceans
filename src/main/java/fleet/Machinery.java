package fleet;

import java.util.*;
import java.util.function.Function;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;

/**
 * Modular Ship Powertrain & Piping System:
 * - 6-way auto-connecting Fuel Supply Pipe (fuel_pipe) and Mechanical Drive Shaft (drive_shaft)
 * - Fuel Tanks (fuel_tank) & Coal Bunkers (coal_bunker)
 * - Steam (steam_boiler + steam_engine + large smokestack), Gas (gas_engine + slim exhaust_pipe),
 *   and Petrol (petrol_engine + slim exhaust_pipe) marine powerplants!
 */
final class Machinery {
    private Machinery() {}

    static final int UPGRADE_SLOTS = 6;
    static final int UPGRADE_COUNT = 10;

    static boolean isEngine(BlockState s) {
        if (s == null) return false;
        return (Fleet.steamEngine != null && s.is(Fleet.steamEngine))
            || (Fleet.gasEngine != null && s.is(Fleet.gasEngine))
            || (Fleet.petrolEngine != null && s.is(Fleet.petrolEngine))
            || (Fleet.dieselEngine != null && s.is(Fleet.dieselEngine))
            || (Fleet.v8Engine != null && s.is(Fleet.v8Engine))
            || (Fleet.steamTurbine != null && s.is(Fleet.steamTurbine))
            || (Fleet.electricMotor != null && s.is(Fleet.electricMotor))
            || (Fleet.radialEngine != null && s.is(Fleet.radialEngine));
    }

    static boolean isBoilerOrEngine(BlockState s) {
        return isEngine(s) || (s != null && Fleet.steamBoiler != null && s.is(Fleet.steamBoiler));
    }

    static boolean isScrewPropeller(BlockState s) {
        if (s == null) return false;
        return (Fleet.propeller != null && s.is(Fleet.propeller))
            || (Fleet.brassPropeller != null && s.is(Fleet.brassPropeller))
            || (Fleet.twinPropeller != null && s.is(Fleet.twinPropeller))
            || (Fleet.heavyPropeller != null && s.is(Fleet.heavyPropeller));
    }

    static boolean isPropulsor(BlockState s) {
        if (s == null) return false;
        return isScrewPropeller(s) || (Fleet.paddleWheel != null && s.is(Fleet.paddleWheel));
    }

    static double propellerThrustBonus(BlockState s) {
        if (s == null) return 0.40;
        if (Fleet.heavyPropeller != null && s.is(Fleet.heavyPropeller)) return 0.72;
        if (Fleet.twinPropeller != null && s.is(Fleet.twinPropeller)) return 0.62;
        if (Fleet.brassPropeller != null && s.is(Fleet.brassPropeller)) return 0.52;
        return 0.40;
    }

    static float propellerSpinSpeed(BlockState s) {
        if (s == null) return 2.6f;
        if (Fleet.twinPropeller != null && s.is(Fleet.twinPropeller)) return 3.6f;
        if (Fleet.brassPropeller != null && s.is(Fleet.brassPropeller)) return 3.0f;
        if (Fleet.heavyPropeller != null && s.is(Fleet.heavyPropeller)) return 2.1f;
        return 2.6f;
    }

    static double engineBasePower(BlockState s) {
        if (s == null) return 0.0;
        if (Fleet.radialEngine != null && s.is(Fleet.radialEngine)) return 2.85;
        if (Fleet.v8Engine != null && s.is(Fleet.v8Engine)) return 2.45;
        if (Fleet.steamTurbine != null && s.is(Fleet.steamTurbine)) return 2.30;
        if (Fleet.dieselEngine != null && s.is(Fleet.dieselEngine)) return 2.10;
        if (Fleet.electricMotor != null && s.is(Fleet.electricMotor)) return 1.80;
        if (Fleet.petrolEngine != null && s.is(Fleet.petrolEngine)) return 1.65;
        if (Fleet.gasEngine != null && s.is(Fleet.gasEngine)) return 1.35;
        if (Fleet.steamEngine != null && s.is(Fleet.steamEngine)) return 1.25;
        return 0.0;
    }

    static boolean isSteamDriven(BlockState s) {
        return s != null && ((Fleet.steamBoiler != null && s.is(Fleet.steamBoiler))
            || (Fleet.steamEngine != null && s.is(Fleet.steamEngine))
            || (Fleet.steamTurbine != null && s.is(Fleet.steamTurbine)));
    }

    static boolean isInstantStart(BlockState s) {
        return s != null && ((Fleet.petrolEngine != null && s.is(Fleet.petrolEngine))
            || (Fleet.v8Engine != null && s.is(Fleet.v8Engine))
            || (Fleet.electricMotor != null && s.is(Fleet.electricMotor))
            || (Fleet.radialEngine != null && s.is(Fleet.radialEngine)));
    }

    static int upgradeId(net.minecraft.world.item.ItemStack st) {
        if (st == null || st.isEmpty()) return 0;
        for (int i = 1; i <= UPGRADE_COUNT; i++) {
            var it = upgradeItem(i);
            if (it != null && st.is(it)) return i;
        }
        return 0;
    }

    static net.minecraft.world.item.Item upgradeItem(int id) {
        return switch (id) {
            case 1 -> Fleet.upgOilFilter;
            case 2 -> Fleet.upgTurbocharger;
            case 3 -> Fleet.upgSparkPlugs;
            case 4 -> Fleet.upgIntercooler;
            case 5 -> Fleet.upgFuelInjector;
            case 6 -> Fleet.upgForgedPistons;
            case 7 -> Fleet.upgFlywheel;
            case 8 -> Fleet.upgExhaustManifold;
            case 9 -> Fleet.upgSupercharger;
            case 10 -> Fleet.upgEcuChip;
            default -> null;
        };
    }

    static double upgradePowerBonus(int id) {
        return switch (id) {
            case 2 -> 0.24; // Turbocharger
            case 3 -> 0.14; // Spark Plugs
            case 4 -> 0.10; // Intercooler
            case 5 -> 0.10; // Fuel Injector
            case 6 -> 0.20; // Forged Pistons
            case 8 -> 0.16; // Exhaust Manifold
            case 9 -> 0.28; // Supercharger
            case 10 -> 0.12; // ECU Chip
            default -> 0.0;
        };
    }

    static double upgradeEconomyBonus(int id) {
        return switch (id) {
            case 1 -> 0.15; // Oil Filter
            case 4 -> 0.20; // Intercooler
            case 5 -> 0.18; // Fuel Injector
            case 10 -> 0.12; // ECU Chip
            default -> 0.0;
        };
    }

    static double upgradeRpmBonus(int id) {
        return switch (id) {
            case 2 -> 0.15; // Turbocharger
            case 3 -> 0.10; // Spark Plugs
            case 7 -> 0.18; // Flywheel
            case 10 -> 0.10; // ECU Chip
            default -> 0.0;
        };
    }

    record UpgradeStats(double powerMult, double economyMult, double rpmMult, int totalInstalled, boolean hasTurbo) {
        static final UpgradeStats NONE = new UpgradeStats(1.0, 1.0, 1.0, 0, false);
    }

    static UpgradeStats summarizeUpgrades(Map<BlockPos, int[]> map) {
        if (map == null || map.isEmpty()) return UpgradeStats.NONE;
        double p = 0.0, e = 0.0, r = 0.0;
        int count = 0;
        boolean turbo = false;
        for (int[] slots : map.values()) {
            if (slots == null) continue;
            for (int id : slots) {
                if (id <= 0 || id > UPGRADE_COUNT) continue;
                count++;
                p += upgradePowerBonus(id);
                e += upgradeEconomyBonus(id);
                r += upgradeRpmBonus(id);
                if (id == 2 || id == 9) turbo = true;
            }
        }
        return new UpgradeStats(1.0 + Math.min(2.5, p), 1.0 + Math.min(1.5, e), 1.0 + Math.min(1.2, r), count, turbo);
    }

    /** Server -> Client: open Engine Customization screen for a specific engine block on a ship. */
    record OpenUpgrade(int shipId, BlockPos pos, List<Integer> slots) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        static final Type<OpenUpgrade> TYPE = new Type<>(Fleet.id("engine_upgrade_open"));
        static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, OpenUpgrade> CODEC =
            net.minecraft.network.codec.StreamCodec.composite(
                net.minecraft.network.codec.ByteBufCodecs.VAR_INT, OpenUpgrade::shipId,
                BlockPos.STREAM_CODEC, OpenUpgrade::pos,
                net.minecraft.network.codec.ByteBufCodecs.VAR_INT.apply(net.minecraft.network.codec.ByteBufCodecs.list()), OpenUpgrade::slots,
                OpenUpgrade::new);
        @Override public Type<OpenUpgrade> type() { return TYPE; }
    }

    /** Client -> Server: install or remove an upgrade item in one of the 6 slots of an engine. */
    record UpgradeAction(int shipId, BlockPos pos, int slot, int upgradeId) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        static final Type<UpgradeAction> TYPE = new Type<>(Fleet.id("engine_upgrade_act"));
        static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, UpgradeAction> CODEC =
            net.minecraft.network.codec.StreamCodec.composite(
                net.minecraft.network.codec.ByteBufCodecs.VAR_INT, UpgradeAction::shipId,
                BlockPos.STREAM_CODEC, UpgradeAction::pos,
                net.minecraft.network.codec.ByteBufCodecs.VAR_INT, UpgradeAction::slot,
                net.minecraft.network.codec.ByteBufCodecs.VAR_INT, UpgradeAction::upgradeId,
                UpgradeAction::new);
        @Override public Type<UpgradeAction> type() { return TYPE; }
    }

    static void setup() {
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay().register(OpenUpgrade.TYPE, OpenUpgrade.CODEC);
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay().register(UpgradeAction.TYPE, UpgradeAction.CODEC);
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(UpgradeAction.TYPE, (msg, ctx) -> {
            var player = ctx.player();
            if (!(player.level().getEntity(msg.shipId()) instanceof Ship ship)) return;
            if (!ship.canUse(player) || msg.slot() < 0 || msg.slot() >= UPGRADE_SLOTS) return;
            Part part = ship.layout.at.get(msg.pos());
            if (part == null || !isEngine(part.state())) return;
            if (ship.point(msg.pos()).distanceToSqr(player.getEyePosition()) > 64) return;
            int[] slots = ship.engineUpgrades.computeIfAbsent(msg.pos(), k -> new int[UPGRADE_SLOTS]);
            int cur = slots[msg.slot()];
            if (msg.upgradeId() == 0) {
                if (cur > 0) {
                    slots[msg.slot()] = 0;
                    var item = upgradeItem(cur);
                    if (item != null && !player.hasInfiniteMaterials())
                        player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(item));
                    player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                        net.minecraft.sounds.SoundEvents.ANVIL_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, 1.35f);
                }
            } else if (msg.upgradeId() >= 1 && msg.upgradeId() <= UPGRADE_COUNT) {
                var item = upgradeItem(msg.upgradeId());
                if (item == null) return;
                if (!player.hasInfiniteMaterials() && !Port.pay(player, item, 1)) {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.needEngineUpgrade"));
                    return;
                }
                if (cur > 0 && !player.hasInfiniteMaterials()) {
                    var oldItem = upgradeItem(cur);
                    if (oldItem != null) player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(oldItem));
                }
                slots[msg.slot()] = msg.upgradeId();
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    net.minecraft.sounds.SoundEvents.ANVIL_USE, net.minecraft.sounds.SoundSource.BLOCKS, 0.55f, 1.25f);
            }
            sendUpgradeScreen(player, ship, msg.pos());
        });
    }

    static void sendUpgradeScreen(net.minecraft.server.level.ServerPlayer player, Ship ship, BlockPos pos) {
        int[] slots = ship.engineUpgrades.getOrDefault(pos, new int[UPGRADE_SLOTS]);
        var list = new ArrayList<Integer>(UPGRADE_SLOTS);
        for (int v : slots) list.add(v);
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, new OpenUpgrade(ship.getId(), pos, list));
    }

    static boolean isFuelTankOrBunker(BlockState s) {
        if (s == null) return false;
        return (Fleet.fuelTank != null && s.is(Fleet.fuelTank))
            || (Fleet.coalBunker != null && s.is(Fleet.coalBunker));
    }

    static boolean isConduit(BlockState s) {
        return s != null && s.getBlock() instanceof ConduitBlock;
    }

    /** 6-way auto-connecting thin pipe (fuel_pipe) or transmission axle with bevel-gear corner hub (drive_shaft). */
    static final class ConduitBlock extends Block {
        static final BooleanProperty NORTH = BlockStateProperties.NORTH;
        static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
        static final BooleanProperty EAST  = BlockStateProperties.EAST;
        static final BooleanProperty WEST  = BlockStateProperties.WEST;
        static final BooleanProperty UP    = BlockStateProperties.UP;
        static final BooleanProperty DOWN  = BlockStateProperties.DOWN;

        private static final VoxelShape CORE_PIPE  = Block.box(5.5, 5.5, 5.5, 10.5, 10.5, 10.5);
        private static final VoxelShape CORE_SHAFT = Block.box(4.5, 4.5, 4.5, 11.5, 11.5, 11.5);

        final boolean shaft;

        ConduitBlock(Properties props, boolean shaft) {
            super(props);
            this.shaft = shaft;
            registerDefaultState(defaultBlockState()
                .setValue(NORTH, false).setValue(SOUTH, false)
                .setValue(EAST, false).setValue(WEST, false)
                .setValue(UP, false).setValue(DOWN, false));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(NORTH, SOUTH, EAST, WEST, UP, DOWN);
        }

        static BooleanProperty propFor(Direction d) {
            return switch (d) {
                case NORTH -> NORTH;
                case SOUTH -> SOUTH;
                case EAST  -> EAST;
                case WEST  -> WEST;
                case UP    -> UP;
                case DOWN  -> DOWN;
            };
        }

        boolean attachesTo(BlockState neighbor) {
            if (neighbor == null || neighbor.isAir()) return false;
            if (shaft) {
                return neighbor.is(this) || isEngine(neighbor) || isPropulsor(neighbor);
            } else {
                return neighbor.is(this) || isBoilerOrEngine(neighbor) || isFuelTankOrBunker(neighbor) || Cargo.holds(neighbor);
            }
        }

        BlockState connect(BlockState state, Function<Direction, BlockState> neighborFn) {
            BlockState out = state;
            for (Direction d : Direction.values()) {
                out = out.setValue(propFor(d), attachesTo(neighborFn.apply(d)));
            }
            return out;
        }

        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            BlockPos pos = ctx.getClickedPos();
            Level lvl = ctx.getLevel();
            return connect(defaultBlockState(), d -> lvl.getBlockState(pos.relative(d)));
        }

        @Override protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks,
                BlockPos pos, Direction dir, BlockPos otherPos, BlockState neighbor, RandomSource random) {
            return state.setValue(propFor(dir), attachesTo(neighbor));
        }

        @Override protected BlockState rotate(BlockState state, Rotation rot) {
            boolean n = state.getValue(NORTH), s = state.getValue(SOUTH), e = state.getValue(EAST), w = state.getValue(WEST);
            return switch (rot) {
                case CLOCKWISE_90 -> state.setValue(NORTH, w).setValue(EAST, n).setValue(SOUTH, e).setValue(WEST, s);
                case CLOCKWISE_180 -> state.setValue(NORTH, s).setValue(SOUTH, n).setValue(EAST, w).setValue(WEST, e);
                case COUNTERCLOCKWISE_90 -> state.setValue(NORTH, e).setValue(EAST, s).setValue(SOUTH, w).setValue(WEST, n);
                default -> state;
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
            VoxelShape shape = shaft ? CORE_SHAFT : CORE_PIPE;
            double lo = shaft ? 5.0 : 5.8, hi = shaft ? 11.0 : 10.2;
            if (state.getValue(NORTH)) shape = Shapes.or(shape, Block.box(lo, lo, 0, hi, hi, lo));
            if (state.getValue(SOUTH)) shape = Shapes.or(shape, Block.box(lo, lo, hi, hi, hi, 16));
            if (state.getValue(WEST))  shape = Shapes.or(shape, Block.box(0, lo, lo, lo, hi, hi));
            if (state.getValue(EAST))  shape = Shapes.or(shape, Block.box(hi, lo, lo, 16, hi, hi));
            if (state.getValue(DOWN))  shape = Shapes.or(shape, Block.box(lo, 0, lo, hi, lo, hi));
            if (state.getValue(UP))    shape = Shapes.or(shape, Block.box(lo, hi, lo, hi, 16, hi));
            return shape;
        }
    }

    /** Precomputed ship powertrain topology (recomputed only when ship blocks change). */
    record Powertrain(
        int boilers, int steamEngines, int gasEngines, int petrolEngines,
        int dieselEngines, int v8Engines, int steamTurbines, int electricMotors, int radialEngines,
        int fuelTanks, int coalBunkers, int pipedEngines, int matchedExhausts, int mergedShaftEngines,
        List<BlockPos> pipedFuelContainers,
        Set<BlockPos> shaftCoupledPropulsors,
        List<BlockPos> steamExhaustTips,
        List<BlockPos> icExhaustTips
    ) {
        static final Powertrain EMPTY = new Powertrain(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of(), Set.of(), List.of(), List.of());

        boolean hasAnyPower() {
            return boilers > 0 || gasEngines > 0 || petrolEngines > 0
                || dieselEngines > 0 || v8Engines > 0 || electricMotors > 0 || radialEngines > 0;
        }

        boolean hasIcEngines() {
            return gasEngines > 0 || petrolEngines > 0 || dieselEngines > 0 || v8Engines > 0 || radialEngines > 0;
        }

        boolean hasInstantStart() {
            return petrolEngines > 0 || v8Engines > 0 || electricMotors > 0 || radialEngines > 0;
        }

        int totalEngines() {
            return steamEngines + gasEngines + petrolEngines + dieselEngines + v8Engines + steamTurbines + electricMotors + radialEngines;
        }
    }

    static Powertrain analyze(List<Part> parts, Map<BlockPos, Part> at) {
        if (parts.isEmpty()) return Powertrain.EMPTY;
        int boilers = 0, steamE = 0, gasE = 0, petrolE = 0, dieselE = 0, v8E = 0, turbE = 0, elecE = 0, radE = 0;
        int fTanks = 0, cBunkers = 0;
        var powerNodes = new ArrayList<Part>();
        var mechEngines = new ArrayList<BlockPos>();
        var fuelStores = new LinkedHashSet<BlockPos>();
        var steamStacks = new LinkedHashSet<BlockPos>();
        var icStacks = new LinkedHashSet<BlockPos>();

        for (Part p : parts) {
            BlockState s = p.state();
            if (Fleet.steamBoiler != null && s.is(Fleet.steamBoiler)) { boilers++; powerNodes.add(p); }
            else if (Fleet.steamEngine != null && s.is(Fleet.steamEngine)) { steamE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.gasEngine != null && s.is(Fleet.gasEngine)) { gasE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.petrolEngine != null && s.is(Fleet.petrolEngine)) { petrolE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.dieselEngine != null && s.is(Fleet.dieselEngine)) { dieselE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.v8Engine != null && s.is(Fleet.v8Engine)) { v8E++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.steamTurbine != null && s.is(Fleet.steamTurbine)) { turbE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.electricMotor != null && s.is(Fleet.electricMotor)) { elecE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.radialEngine != null && s.is(Fleet.radialEngine)) { radE++; powerNodes.add(p); mechEngines.add(p.pos()); }
            else if (Fleet.fuelTank != null && s.is(Fleet.fuelTank)) { fTanks++; fuelStores.add(p.pos()); }
            else if (Fleet.coalBunker != null && s.is(Fleet.coalBunker)) { cBunkers++; fuelStores.add(p.pos()); }
            else if (Cargo.holds(s)) { fuelStores.add(p.pos()); }
        }

        if (powerNodes.isEmpty()) return Powertrain.EMPTY;

        // 1. Trace fuel_pipe network from all boilers & engines to fuel_tank / coal_bunker / cargo containers
        int pipedCount = 0;
        var reachedFuel = new LinkedHashSet<BlockPos>();
        for (Part node : powerNodes) {
            boolean connected = false;
            var visited = new HashSet<BlockPos>();
            var queue = new ArrayDeque<BlockPos>();
            visited.add(node.pos());
            queue.add(node.pos());
            while (!queue.isEmpty() && visited.size() <= 48) {
                BlockPos cur = queue.poll();
                for (Direction d : Direction.values()) {
                    BlockPos nbPos = cur.relative(d);
                    Part nb = at.get(nbPos);
                    if (nb == null) continue;
                    if (fuelStores.contains(nbPos)) {
                        connected = true;
                        reachedFuel.add(nbPos);
                    } else if (Fleet.fuelPipe != null && nb.state().is(Fleet.fuelPipe) && visited.add(nbPos)) {
                        queue.add(nbPos);
                    }
                }
            }
            if (connected) pipedCount++;
        }
        // Put dedicated fuel_tank & coal_bunker first in priority before general chests!
        var orderedFuel = new ArrayList<BlockPos>(reachedFuel.size());
        for (BlockPos fp : reachedFuel) {
            Part pt = at.get(fp);
            if (pt != null && isFuelTankOrBunker(pt.state())) orderedFuel.add(fp);
        }
        for (BlockPos fp : reachedFuel) {
            Part pt = at.get(fp);
            if (pt != null && !isFuelTankOrBunker(pt.state())) orderedFuel.add(fp);
        }

        // 2. Trace connected drive_shaft components from engines to propellers & paddlewheels
        //    Also detects merged dual/multi-engine shafts driving a shared gearbox/propeller!
        var coupledProps = new HashSet<BlockPos>();
        int mergedShafts = 0;
        var globalVisited = new HashSet<BlockPos>();
        for (BlockPos startEng : mechEngines) {
            if (!globalVisited.add(startEng)) continue;
            var queue = new ArrayDeque<BlockPos>();
            queue.add(startEng);
            int enginesInNet = 1;
            int propsInNet = 0;
            while (!queue.isEmpty() && globalVisited.size() <= 192) {
                BlockPos cur = queue.poll();
                for (Direction d : Direction.values()) {
                    BlockPos nbPos = cur.relative(d);
                    Part nb = at.get(nbPos);
                    if (nb == null) continue;
                    if (isPropulsor(nb.state())) {
                        coupledProps.add(nbPos);
                        propsInNet++;
                    } else if (Fleet.driveShaft != null && nb.state().is(Fleet.driveShaft) && globalVisited.add(nbPos)) {
                        queue.add(nbPos);
                    } else if (isEngine(nb.state()) && globalVisited.add(nbPos)) {
                        enginesInNet++;
                        queue.add(nbPos);
                    }
                }
            }
            if (propsInNet > 0 && enginesInNet >= 2) mergedShafts += (enginesInNet - 1);
        }

        // 3. Trace exhaust stacks above or adjacent to each boiler/engine:
        int matchedEx = 0;
        for (Part node : powerNodes) {
            BlockState s = node.state();
            if (Fleet.electricMotor != null && s.is(Fleet.electricMotor)) { matchedEx++; continue; } // Electric motor needs no exhaust!
            boolean isSteam = isSteamDriven(s);
            BlockPos foundTip = null;
            for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                BlockPos start = node.pos().relative(d);
                Part adj = at.get(start);
                if (adj == null) continue;
                boolean validStack = isSteam
                    ? (Fleet.smokestack != null && adj.state().is(Fleet.smokestack))
                    : ((Fleet.exhaustPipe != null && adj.state().is(Fleet.exhaustPipe))
                        || (Fleet.smokestack != null && adj.state().is(Fleet.smokestack)));
                if (validStack) {
                    Block stackBlock = adj.state().getBlock();
                    BlockPos tip = start;
                    while (true) {
                        Part up = at.get(tip.above());
                        if (up != null && up.state().is(stackBlock)) tip = tip.above();
                        else break;
                    }
                    foundTip = tip;
                    break;
                }
            }
            if (foundTip != null) {
                matchedEx++;
                if (isSteam) steamStacks.add(foundTip);
                else icStacks.add(foundTip);
            } else {
                if (isSteam && s.is(Fleet.steamBoiler)) steamStacks.add(node.pos());
                else if (!isSteam) icStacks.add(node.pos());
            }
        }

        return new Powertrain(
            boilers, steamE, gasE, petrolE, dieselE, v8E, turbE, elecE, radE,
            fTanks, cBunkers, pipedCount, matchedEx, mergedShafts,
            List.copyOf(orderedFuel), Set.copyOf(coupledProps),
            List.copyOf(steamStacks), List.copyOf(icStacks));
    }

    /** Fuel Tank / Coal Bunker block with 5-stage visual fill-level gauge (0=empty .. 4=full). */
    static final class FuelTankBlock extends Furniture {
        static final IntegerProperty LEVEL = IntegerProperty.create("level", 0, 4);

        FuelTankBlock(Properties props) {
            super(props);
            registerDefaultState(defaultBlockState().setValue(LEVEL, 0));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(LEVEL);
        }
    }

    /** Seabed crude oil seep deposit block: RMB with an empty bucket extracts a Crude Oil Bucket. */
    static final class OilDepositBlock extends Block {
        OilDepositBlock(Properties props) { super(props); }

        @Override protected net.minecraft.world.InteractionResult useItemOn(
                net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand,
                net.minecraft.world.phys.BlockHitResult hit) {
            if (!stack.is(net.minecraft.world.item.Items.BUCKET)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
            if (!level.isClientSide()) {
                if (!player.hasInfiniteMaterials()) stack.shrink(1);
                player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(Fleet.crudeOilBucket));
                level.playSound(null, pos, net.minecraft.sounds.SoundEvents.BUCKET_FILL, net.minecraft.sounds.SoundSource.BLOCKS, 0.9f, 0.7f);
                player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.oilExtracted"));
            }
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
    }

    /** Offshore oil pump / derrick block: extracts crude oil from seabed oil_deposit or deep ocean water. */
    static final class OilPumpBlock extends Furniture {
        OilPumpBlock(Properties props) { super(props); }

        @Override protected net.minecraft.world.InteractionResult useItemOn(
                net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand,
                net.minecraft.world.phys.BlockHitResult hit) {
            if (stack.is(net.minecraft.world.item.Items.BUCKET)) {
                if (!level.isClientSide()) useOilPump(level, pos, player, stack);
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
    }

    /** Fuel Refinery block: refines Crude Oil Bucket -> 2x Petrol Canisters + 1x Gas Cylinder, or 3x Coal -> 1x Gas Cylinder. */
    static final class RefineryBlock extends Furniture {
        RefineryBlock(Properties props) { super(props); }

        @Override protected net.minecraft.world.InteractionResult useItemOn(
                net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand,
                net.minecraft.world.phys.BlockHitResult hit) {
            if (stack.is(Fleet.crudeOilBucket) || stack.is(net.minecraft.world.item.Items.COAL) || stack.is(net.minecraft.world.item.Items.CHARCOAL)) {
                if (!level.isClientSide()) useRefinery(level, pos, player, stack);
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
    }

    static boolean useOilPump(Level level, BlockPos pos, net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack hand) {
        if (!hand.is(net.minecraft.world.item.Items.BUCKET)) return false;
        boolean foundOil = false;
        int waterDepth = 0;
        for (int dy = 1; dy <= 44; dy++) {
            BlockPos below = pos.below(dy);
            if (!level.isInWorldBounds(below)) break;
            BlockState st = level.getBlockState(below);
            if (st.is(Fleet.oilDeposit)) { foundOil = true; break; }
            if (st.is(Blocks.WATER)) waterDepth++;
            for (int dx = -2; dx <= 2 && !foundOil; dx += 2) {
                for (int dz = -2; dz <= 2 && !foundOil; dz += 2) {
                    if (dx == 0 && dz == 0) continue;
                    if (level.getBlockState(below.offset(dx, 0, dz)).is(Fleet.oilDeposit)) foundOil = true;
                }
            }
            if (foundOil) break;
        }
        if (!foundOil && waterDepth < 8) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.oilPumpNeedOcean"));
            return true;
        }
        if (!player.hasInfiniteMaterials()) hand.shrink(1);
        player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(Fleet.crudeOilBucket));
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.BUCKET_FILL, net.minecraft.sounds.SoundSource.BLOCKS, 0.9f, 0.65f);
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.oilExtracted"));
        return true;
    }

    static boolean useRefinery(Level level, BlockPos pos, net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack hand) {
        if (hand.is(Fleet.crudeOilBucket)) {
            if (!player.hasInfiniteMaterials()) {
                hand.shrink(1);
                player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUCKET));
            }
            player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(Fleet.fuelCanister, 2));
            player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(Fleet.gasCylinder, 1));
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.BREWING_STAND_BREW, net.minecraft.sounds.SoundSource.BLOCKS, 0.9f, 0.95f);
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.refinedOil"));
            return true;
        }
        if ((hand.is(net.minecraft.world.item.Items.COAL) || hand.is(net.minecraft.world.item.Items.CHARCOAL)) && (hand.getCount() >= 3 || player.hasInfiniteMaterials())) {
            if (!player.hasInfiniteMaterials()) hand.shrink(3);
            player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(Fleet.gasCylinder, 1));
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.BREWING_STAND_BREW, net.minecraft.sounds.SoundSource.BLOCKS, 0.85f, 1.15f);
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.refinedGas"));
            return true;
        }
        return false;
    }
}
