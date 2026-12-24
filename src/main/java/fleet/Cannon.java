package fleet;

import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.util.Mth;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.*;

final class Cannon extends Furniture {
    static final BooleanProperty LONG_BARREL = BooleanProperty.create("long_barrel");
    static final BooleanProperty RIFLED_BREECH = BooleanProperty.create("rifled_breech");
    static final BooleanProperty HEAVY_CHAMBER = BooleanProperty.create("heavy_chamber");

    static final int MOD_BARREL = 1;  // +32% muzzle velocity/range, -22% traverse arc
    static final int MOD_BREECH = 2;  // -65% spread, +1.5x optic zoom, -15% reload cooldown
    static final int MOD_CHAMBER = 4; // +35% damage & crater radius, +25% recoil, -12% traverse arc

    private static final Map<UUID, Long> cooldowns = new WeakHashMap<>();
    private static final Map<String, Integer> loaded = new HashMap<>();
    private static final Map<UUID, Gunner> gunners = new HashMap<>();

    static boolean isMannedByPlayer(int shipId, BlockPos pos) {
        for (Gunner g : gunners.values()) if (g.shipId == shipId && g.pos.equals(pos)) return true;
        return false;
    }

    static boolean isGunner(ServerPlayer player) {
        return player != null && gunners.containsKey(player.getUUID());
    }

    static int modMask(BlockState state) {
        if (state == null || !isCannon(state)) return 0;
        int m = 0;
        if (state.getValue(LONG_BARREL)) m |= MOD_BARREL;
        if (state.getValue(RIFLED_BREECH)) m |= MOD_BREECH;
        if (state.getValue(HEAVY_CHAMBER)) m |= MOD_CHAMBER;
        return m;
    }

    static BlockState withModMask(BlockState state, int mask) {
        return state
            .setValue(LONG_BARREL, (mask & MOD_BARREL) != 0)
            .setValue(RIFLED_BREECH, (mask & MOD_BREECH) != 0)
            .setValue(HEAVY_CHAMBER, (mask & MOD_CHAMBER) != 0);
    }

    /** Horizontal traverse arc (degrees from center) scales directly with cannon range & barrel length! */
    static float maxTraverseDeg(int kind, int mods) {
        float base = switch (kind) {
            case 1 -> 58.0f; // Long Culverin: long-range turret carriage -> wide +-58 deg sector
            case 2 -> 28.0f; // Heavy Bombard: short-range heavy mortar -> narrow +-28 deg sector
            default -> 38.0f; // Standard Naval Cannon: close/mid-range carriage -> +-38 deg sector
        };
        if ((mods & MOD_BARREL) != 0) base *= 1.25f; // Long-range barrel extension widens tracking arc (+25%)
        return Math.clamp(Math.round(base * 10f) / 10f, 18.0f, 75.0f);
    }

    static float maxElevationDeg(int kind) {
        return kind == 2 ? 55.0f : 34.0f;
    }

    static double effectiveMuzzleSpeed(double baseSpeed, int mods) {
        return baseSpeed * ((mods & MOD_BARREL) != 0 ? 1.32 : 1.0);
    }

    static double effectiveSpread(double baseSpread, int mods) {
        return baseSpread * ((mods & MOD_BREECH) != 0 ? 0.35 : 1.0);
    }

    static double effectivePower(double basePower, int mods) {
        return basePower * ((mods & MOD_CHAMBER) != 0 ? 1.35 : 1.0);
    }

    /** Clamp world-space firing vector to the cannon's range-dependent horizontal traverse cone and elevation stops. */
    static Vec3 clampAimToSector(Vec3 rawAim, float worldFacingYaw, int kind, int mods) {
        double horiz = Math.hypot(rawAim.x, rawAim.z);
        float rawYaw = horiz > 1e-5 ? (float) Math.toDegrees(Math.atan2(-rawAim.x, rawAim.z)) : worldFacingYaw;
        float rawElev = (float) Math.toDegrees(Math.atan2(rawAim.y, Math.max(1e-5, horiz)));
        float maxYaw = maxTraverseDeg(kind, mods);
        float relYaw = Mth.clamp(Mth.wrapDegrees(rawYaw - worldFacingYaw), -maxYaw, maxYaw);
        float clampedYaw = worldFacingYaw + relYaw;
        float clampedElev = Mth.clamp(rawElev, -20.0f, maxElevationDeg(kind));
        double yawRad = Math.toRadians(clampedYaw);
        double elevRad = Math.toRadians(clampedElev);
        double cosE = Math.cos(elevRad);
        return new Vec3(-Math.sin(yawRad) * cosE, Math.sin(elevRad), Math.cos(yawRad) * cosE).normalize();
    }

    static int moduleBitForItem(ItemStack stack) {
        if (Fleet.cannonLongBarrel != null && stack.is(Fleet.cannonLongBarrel)) return MOD_BARREL;
        if (Fleet.cannonRifledBreech != null && stack.is(Fleet.cannonRifledBreech)) return MOD_BREECH;
        if (Fleet.cannonHeavyChamber != null && stack.is(Fleet.cannonHeavyChamber)) return MOD_CHAMBER;
        return 0;
    }

    static Item itemForModuleBit(int bit) {
        return switch (bit) {
            case MOD_BARREL -> Fleet.cannonLongBarrel;
            case MOD_BREECH -> Fleet.cannonRifledBreech;
            case MOD_CHAMBER -> Fleet.cannonHeavyChamber;
            default -> null;
        };
    }

    static void refundModules(ServerPlayer player, BlockState state) {
        if (player.hasInfiniteMaterials() || !isCannon(state)) return;
        int m = modMask(state);
        for (int bit : new int[]{MOD_BARREL, MOD_BREECH, MOD_CHAMBER}) {
            if ((m & bit) != 0) {
                Item it = itemForModuleBit(bit);
                if (it != null) player.getInventory().placeItemBackInInventory(new ItemStack(it));
            }
        }
    }

    static boolean tryAttachModuleItem(Ship ship, BlockPos pos, BlockState state, ServerPlayer player, ItemStack held) {
        int bit = moduleBitForItem(held);
        if (bit == 0) return false;
        if (ship != null && !ship.canBuild(player)) { Helm.fail(player, "owner"); return true; }
        int cur = modMask(state);
        if ((cur & bit) != 0) return false;
        Component modName = held.getHoverName();
        if (!player.hasInfiniteMaterials()) held.shrink(1);
        BlockState next = withModMask(state, cur | bit);
        if (ship != null) ship.changeState(pos, next);
        else player.level().setBlock(pos, next, 3);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7f, 1.3f);
        player.sendSystemMessage(Component.translatable("fleet.cannonModAttached", modName));
        return true;
    }

    static boolean isShell(ItemStack stack) {
        return stack.is(Fleet.cannonball) || stack.is(Fleet.chainShot) || stack.is(Fleet.heavyShell);
    }

    static int shellKind(ItemStack stack) {
        if (stack.is(Fleet.chainShot)) return Ballistics.CHAIN_SHOT;
        if (stack.is(Fleet.heavyShell)) return Ballistics.HEAVY_SHELL;
        return Ballistics.CANNONBALL;
    }

    private static int consumeShell(ServerPlayer player, Ship carrier) {
        ItemStack main = player.getMainHandItem();
        if (isShell(main)) {
            int k = shellKind(main);
            if (!player.hasInfiniteMaterials()) main.shrink(1);
            return k;
        }
        ItemStack off = player.getOffhandItem();
        if (isShell(off)) {
            int k = shellKind(off);
            if (!player.hasInfiniteMaterials()) off.shrink(1);
            return k;
        }
        if (player.hasInfiniteMaterials()) return Ballistics.CANNONBALL;
        if (Port.pay(player, Fleet.heavyShell, 1)) return Ballistics.HEAVY_SHELL;
        if (Port.pay(player, Fleet.chainShot, 1)) return Ballistics.CHAIN_SHOT;
        if (Port.pay(player, Fleet.cannonball, 1)) return Ballistics.CANNONBALL;
        if (carrier != null) {
            var fromHold = carrier.cargo.consumeMatching(Cannon::isShell);
            if (!fromHold.isEmpty()) return shellKind(fromHold);
        }
        return -1;
    }

    static final class Gunner {
        final int shipId;
        final BlockPos pos;
        final Direction facing;
        Gunner(int shipId, BlockPos pos, Direction facing) {
            this.shipId = shipId;
            this.pos = pos.immutable();
            this.facing = facing;
        }
        String key() { return shipId + ":" + pos.asLong(); }
    }

    /** Server -> Client: cannon manning state, kind, installed module bitmask (0..7), and base facing yaw. */
    record Sync(boolean active, boolean loaded, int shipId, BlockPos pos, int kind, int mods, float facingYaw) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>(Fleet.id("cannon_sync"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = StreamCodec.of(
            (buf, s) -> {
                ByteBufCodecs.BOOL.encode(buf, s.active);
                ByteBufCodecs.BOOL.encode(buf, s.loaded);
                ByteBufCodecs.VAR_INT.encode(buf, s.shipId);
                BlockPos.STREAM_CODEC.encode(buf, s.pos);
                ByteBufCodecs.VAR_INT.encode(buf, s.kind);
                ByteBufCodecs.VAR_INT.encode(buf, s.mods);
                ByteBufCodecs.FLOAT.encode(buf, s.facingYaw);
            },
            buf -> new Sync(
                ByteBufCodecs.BOOL.decode(buf),
                ByteBufCodecs.BOOL.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                BlockPos.STREAM_CODEC.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.FLOAT.decode(buf)));
        @Override public Type<Sync> type() { return TYPE; }
    }

    /** Client -> Server: toggle a cannon upgrade module bit (1=long_barrel, 2=rifled_breech, 4=heavy_chamber) from M-menu. */
    record ModAction(int bit) implements CustomPacketPayload {
        static final Type<ModAction> TYPE = new Type<>(Fleet.id("cannon_mod"));
        static final StreamCodec<RegistryFriendlyByteBuf, ModAction> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ModAction::bit, ModAction::new);
        @Override public Type<ModAction> type() { return TYPE; }
    }

    static int kindOf(BlockState state) {
        if (state == null) return 0;
        if (state.is(Fleet.longCannon)) return 1;
        if (state.is(Fleet.heavyMortar)) return 2;
        return 0;
    }

    /** Client -> Server: action 1=load cannonball, 2=fire along mouse look, 3=leave cannon. */
    record Action(int action) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(Fleet.id("cannon_act"));
        static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Action::action, Action::new);
        @Override public Type<Action> type() { return TYPE; }
    }

    final double muzzleSpeed, spread, powerMult, recoilMult;
    final int cooldownTicks;

    Cannon(Properties properties) {
        this(properties, 2.95, 0.012, 1.0, 1.0, 24);
    }

    Cannon(Properties properties, double muzzleSpeed, double spread, double powerMult, double recoilMult, int cooldownTicks) {
        super(properties);
        this.muzzleSpeed = muzzleSpeed;
        this.spread = spread;
        this.powerMult = powerMult;
        this.recoilMult = recoilMult;
        this.cooldownTicks = cooldownTicks;
        registerDefaultState(defaultBlockState()
            .setValue(FACING, Direction.NORTH)
            .setValue(LONG_BARREL, false)
            .setValue(RIFLED_BREECH, false)
            .setValue(HEAVY_CHAMBER, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LONG_BARREL, RIFLED_BREECH, HEAVY_CHAMBER);
    }

    @Override public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (player instanceof ServerPlayer sp) refundModules(sp, state);
        return super.playerWillDestroy(level, pos, state, player);
    }

    static boolean isCannon(BlockState state) {
        return state != null && state.getBlock() instanceof Cannon;
    }

    @Override public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection());
    }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(Sync.TYPE, Sync.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Action.TYPE, Action.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ModAction.TYPE, ModAction.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Action.TYPE, (req, ctx) -> handleAction(ctx.player(), req.action()));
        ServerPlayNetworking.registerGlobalReceiver(ModAction.TYPE, (req, ctx) -> handleModToggle(ctx.player(), req.bit()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> gunners.remove(handler.player.getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (gunners.isEmpty()) return;
            var it = gunners.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                Gunner g = e.getValue();
                if (p == null || !p.isAlive() || p.isSpectator() || p.isShiftKeyDown()) {
                    it.remove();
                    if (p != null) {
                        if (g.shipId >= 0 && p.level().getEntity(g.shipId) instanceof Ship sh && sh.isAlive()) {
                            Vec3 wakeAt = breechPos(p.level(), g);
                            if (wakeAt != null) DeckStep.wake(p, sh, wakeAt);
                        }
                        sendSync(p, false, false, -1, BlockPos.ZERO, 0, 0, 0f);
                    }
                    continue;
                }
                Vec3 breech = breechPos(p.level(), g);
                if (breech == null) {
                    it.remove();
                    sendSync(p, false, false, -1, BlockPos.ZERO, 0, 0, 0f);
                    continue;
                }
                // Server owns gunner breech position (DeckStep.project mirrors Berths so multiplayer ping never rubberbands).
                p.setPos(breech.x, breech.y, breech.z);
                p.setDeltaMovement(Vec3.ZERO);
                p.resetFallDistance();
                if (p.tickCount % 5 == 0) {
                    boolean isLoaded = loaded.containsKey(g.key()) || p.hasInfiniteMaterials();
                    p.sendOverlayMessage(Component.translatable(isLoaded ? "fleet.cannonHudReady" : "fleet.cannonHudEmpty"));
                }
            }
        });
    }

    private static void sendSync(ServerPlayer player, boolean active, boolean isLoaded, int shipId, BlockPos pos, int kind, int mods, float facingYaw) {
        if (ServerPlayNetworking.canSend(player, Sync.TYPE))
            ServerPlayNetworking.send(player, new Sync(active, isLoaded, shipId, pos, kind, mods, facingYaw));
    }

    private static BlockState gunnerState(ServerLevel world, Gunner g) {
        if (g.shipId >= 0 && world.getEntity(g.shipId) instanceof Ship s) {
            var part = s.layout.at.get(g.pos);
            return part != null ? part.state() : null;
        }
        return world.isLoaded(g.pos) ? world.getBlockState(g.pos) : null;
    }

    private static float gunnerWorldYaw(ServerLevel world, Gunner g) {
        if (g.shipId >= 0 && world.getEntity(g.shipId) instanceof Ship s) {
            return s.getYRot() + g.facing.toYRot();
        }
        return g.facing.toYRot();
    }

    private static Vec3 breechPos(ServerLevel world, Gunner g) {
        if (g.shipId >= 0) {
            if (!(world.getEntity(g.shipId) instanceof Ship s) || !s.isAlive()) return null;
            var part = s.layout.at.get(g.pos);
            if (part == null || !isCannon(part.state())) return null;
            return s.frame().point(g.pos.relative(g.facing.getOpposite())).add(0, 0.05, 0);
        }
        if (!world.isLoaded(g.pos) || !isCannon(world.getBlockState(g.pos))) return null;
        return Vec3.atBottomCenterOf(g.pos.relative(g.facing.getOpposite()));
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) mount(sp, -1, pos, state.getValue(FACING));
        return InteractionResult.SUCCESS;
    }

    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                                    BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            if (player.isShiftKeyDown() && tryAttachModuleItem(null, pos, state, sp, stack)) {
                return InteractionResult.SUCCESS;
            }
            mount(sp, -1, pos, state.getValue(FACING));
            if (isShell(stack)) handleAction(sp, 1);
        }
        return InteractionResult.SUCCESS;
    }

    static void openOnDeck(Ship ship, ServerPlayer player, Part part) {
        mount(player, ship.getId(), part.pos(), part.state().getValue(FACING));
        if (isShell(player.getMainHandItem())) handleAction(player, 1);
    }

    private static void mount(ServerPlayer player, int shipId, BlockPos pos, Direction facing) {
        var g = new Gunner(shipId, pos, facing);
        ServerLevel world = player.level();
        Vec3 breech = breechPos(world, g);
        if (breech == null) return;
        gunners.put(player.getUUID(), g);
        player.teleportTo(breech.x, breech.y, breech.z);
        boolean isLoaded = loaded.containsKey(g.key()) || player.hasInfiniteMaterials();
        BlockState st = gunnerState(world, g);
        sendSync(player, true, isLoaded, shipId, pos, kindOf(st), modMask(st), gunnerWorldYaw(world, g));
        player.sendOverlayMessage(Component.translatable(isLoaded ? "fleet.cannonHudReady" : "fleet.cannonHudEmpty"));
    }

    private static void handleModToggle(ServerPlayer player, int bit) {
        if (bit != MOD_BARREL && bit != MOD_BREECH && bit != MOD_CHAMBER) return;
        Gunner g = gunners.get(player.getUUID());
        if (g == null) return;
        ServerLevel world = player.level();
        Ship ship = g.shipId >= 0 && world.getEntity(g.shipId) instanceof Ship s && s.isAlive() ? s : null;
        if (ship != null && !ship.canBuild(player)) { Helm.fail(player, "owner"); return; }
        if (ship == null && !Helm.editable(world, player, g.pos)) { Helm.fail(player, "owner"); return; }

        BlockState st = gunnerState(world, g);
        if (st == null || !isCannon(st)) return;
        int cur = modMask(st);
        Item modItem = itemForModuleBit(bit);
        if (modItem == null) return;

        int nextMask;
        if ((cur & bit) != 0) {
            nextMask = cur & ~bit;
            if (!player.hasInfiniteMaterials()) player.getInventory().placeItemBackInInventory(new ItemStack(modItem));
        } else {
            if (!player.hasInfiniteMaterials() && !Port.pay(player, modItem, 1)) {
                Helm.fail(player, "needModule");
                return;
            }
            nextMask = cur | bit;
        }
        BlockState nextState = withModMask(st, nextMask);
        if (ship != null) ship.changeState(g.pos, nextState);
        else world.setBlock(g.pos, nextState, 3);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7f, (nextMask & bit) != 0 ? 1.3f : 0.9f);
        boolean isLoaded = loaded.containsKey(g.key()) || player.hasInfiniteMaterials();
        sendSync(player, true, isLoaded, g.shipId, g.pos, kindOf(nextState), nextMask, gunnerWorldYaw(world, g));
    }

    private static void handleAction(ServerPlayer player, int action) {
        Gunner g = gunners.get(player.getUUID());
        if (g == null) return;
        if (action == 3) {
            gunners.remove(player.getUUID());
            sendSync(player, false, false, -1, BlockPos.ZERO, 0, 0, 0f);
            return;
        }
        ServerLevel world = player.level();
        String key = g.key();
        Ship carrier = g.shipId >= 0 && world.getEntity(g.shipId) instanceof Ship s && s.isAlive() ? s : null;
        BlockState st = gunnerState(world, g);
        int kind = kindOf(st);
        int mods = modMask(st);
        float worldYaw = gunnerWorldYaw(world, g);

        if (action == 1) {
            if (loaded.containsKey(key)) return;
            int ammoKind = consumeShell(player, carrier);
            if (ammoKind < 0) {
                Helm.fail(player, "needCannonball");
                return;
            }
            loaded.put(key, ammoKind);
            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.7f);
            sendSync(player, true, true, g.shipId, g.pos, kind, mods, worldYaw);
            player.sendOverlayMessage(Component.translatable("fleet.cannonHudReady"));
            return;
        }
        if (action == 2) {
            Integer ammoKind = loaded.get(key);
            if (ammoKind == null) {
                if (!player.hasInfiniteMaterials()) {
                    Helm.fail(player, "cannonEmpty");
                    return;
                }
                ammoKind = isShell(player.getMainHandItem()) ? shellKind(player.getMainHandItem())
                    : isShell(player.getOffhandItem()) ? shellKind(player.getOffhandItem())
                    : Ballistics.CANNONBALL;
            }
            // Enforce range-dependent horizontal traverse arc & elevation limits!
            Vec3 aimDir = clampAimToSector(player.getLookAngle().normalize(), worldYaw, kind, mods);
            Vec3 muzzle;
            Cannon cannonBlock = (st != null && st.getBlock() instanceof Cannon c) ? c : (Cannon) Fleet.cannon;
            double barrelReach = (mods & MOD_BARREL) != 0 ? 1.45 : 1.05;
            if (carrier != null) {
                muzzle = carrier.frame().point(g.pos).add(0, 0.68, 0).add(aimDir.scale(barrelReach));
            } else {
                muzzle = Vec3.atCenterOf(g.pos).add(0, 0.18, 0).add(aimDir.scale(barrelReach));
            }
            if (fireLoaded(world, player, muzzle, aimDir, carrier, g.pos, ammoKind, cannonBlock, mods)) {
                loaded.remove(key);
                sendSync(player, true, player.hasInfiniteMaterials(), g.shipId, g.pos, kind, mods, worldYaw);
                player.sendOverlayMessage(Component.translatable(
                    player.hasInfiniteMaterials() ? "fleet.cannonHudReady" : "fleet.cannonHudEmpty"));
            }
        }
    }

    static boolean fireLoaded(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir) {
        return fireLoaded(world, player, muzzle, dir, null, BlockPos.ZERO, Ballistics.CANNONBALL, (Cannon) Fleet.cannon, 0);
    }

    static boolean fireLoaded(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir, Ship carrier, BlockPos cannonPos, int ammoKind, Cannon cannonBlock) {
        return fireLoaded(world, player, muzzle, dir, carrier, cannonPos, ammoKind, cannonBlock, 0);
    }

    static boolean fireLoaded(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir, Ship carrier, BlockPos cannonPos, int ammoKind, Cannon cannonBlock, int mods) {
        long now = world.getGameTime();
        if (player != null) {
            long ready = cooldowns.getOrDefault(player.getUUID(), 0L);
            if (now < ready) return false;
            double breechCd = (mods & MOD_BREECH) != 0 ? 0.85 : 1.0;
            int cd = Math.max(8, (int) Math.round(cannonBlock.cooldownTicks * breechCd * Crew.cannonReloadScale(carrier)));
            cooldowns.put(player.getUUID(), now + cd);
        }
        return spawnShot(world, player, muzzle, dir, carrier, cannonPos, ammoKind, cannonBlock, mods);
    }

    /** Shared ballistic cannon shot spawner used by players, ship crew gunners, NPC warships, and coastal forts! */
    static boolean spawnShot(ServerLevel world, Entity shooter, Vec3 muzzle, Vec3 dir, Ship carrier, BlockPos cannonPos, int ammoKind, Cannon cannonBlock, int mods) {
        Ballistics.Spec spec = Ballistics.spec(ammoKind);
        Vec3 carrierVel = carrier != null ? carrier.getDeltaMovement() : (shooter instanceof LivingEntity le ? Ballistics.carrierVelocity(le) : Vec3.ZERO);
        int ignoreId = carrier != null ? carrier.getId() : -1;
        double pwr = effectivePower(cannonBlock.powerMult, mods);
        double spd = effectiveMuzzleSpeed(cannonBlock.muzzleSpeed, mods) * spec.speedScale();
        double spr = effectiveSpread(cannonBlock.spread, mods);
        float dmg = (float) (spec.damage() * pwr);
        Cannonball ball = new Cannonball(world, shooter instanceof LivingEntity le ? le : null, muzzle, ammoKind, dmg, ignoreId)
            .withPower((float) pwr);
        if (carrier != null) ball.sourceShipId = carrier.getId();
        ball.setDeltaMovement(Ballistics.launchVelocity(dir, spd, carrierVel, spr, world.getRandom()));
        world.addFreshEntity(ball);
        if (carrier != null && carrier.voyage < 0) {
            double recMult = cannonBlock.recoilMult * ((mods & MOD_CHAMBER) != 0 ? 1.25 : 1.0);
            carrier.applyRecoil(cannonPos, dir, (ammoKind == Ballistics.HEAVY_SHELL ? 19.0 : 14.0) * recMult);
        }
        boolean bigBlast = pwr > 1.3;
        world.sendParticles(ParticleTypes.FLAME, muzzle.x, muzzle.y, muzzle.z, bigBlast ? 15 : 8, 0.15, 0.15, 0.15, 0.08);
        world.sendParticles(ParticleTypes.LARGE_SMOKE, muzzle.x, muzzle.y, muzzle.z, bigBlast ? 20 : 12, 0.24, 0.24, 0.24, 0.05);
        world.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(),
            SoundSource.BLOCKS, bigBlast ? 2.0f : 1.6f,
            (bigBlast ? 0.56f : 0.78f) + world.getRandom().nextFloat() * 0.16f);
        return true;
    }

    static boolean fire(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir, ItemStack ammo) {
        int ammoKind = shellKind(ammo);
        if (!player.hasInfiniteMaterials()) {
            if (!isShell(ammo)) return false;
            ammo.consume(1, player);
        }
        return fireLoaded(world, player, muzzle, dir, null, BlockPos.ZERO, ammoKind, (Cannon) Fleet.cannon, 0);
    }
}
