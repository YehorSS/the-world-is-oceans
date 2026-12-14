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
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

final class Cannon extends Furniture {
    private static final Map<UUID, Long> cooldowns = new WeakHashMap<>();
    private static final Set<String> loaded = new HashSet<>();
    private static final Map<UUID, Gunner> gunners = new HashMap<>();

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

    /** Server -> Client: whether player is currently manning a cannon and if it's loaded. */
    record Sync(boolean active, boolean loaded) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>(Fleet.id("cannon_sync"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, Sync::active, ByteBufCodecs.BOOL, Sync::loaded, Sync::new);
        @Override public Type<Sync> type() { return TYPE; }
    }

    /** Client -> Server: action 1=load cannonball, 2=fire along mouse look, 3=leave cannon. */
    record Action(int action) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(Fleet.id("cannon_act"));
        static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Action::action, Action::new);
        @Override public Type<Action> type() { return TYPE; }
    }

    Cannon(Properties properties) { super(properties); }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(Sync.TYPE, Sync.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Action.TYPE, Action.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Action.TYPE, (req, ctx) -> handleAction(ctx.player(), req.action()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> gunners.remove(handler.player.getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (gunners.isEmpty()) return;
            var it = gunners.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                if (p == null || !p.isAlive() || p.isSpectator() || p.isShiftKeyDown()) {
                    it.remove();
                    if (p != null) sendSync(p, false, false);
                    continue;
                }
                Gunner g = e.getValue();
                Vec3 breech = breechPos(p.level(), g);
                if (breech == null) {
                    it.remove();
                    sendSync(p, false, false);
                    continue;
                }
                if (p.position().distanceToSqr(breech) > 0.04) {
                    p.setPos(breech.x, breech.y, breech.z);
                    p.setDeltaMovement(Vec3.ZERO);
                    p.resetFallDistance();
                }
                if (p.tickCount % 5 == 0) {
                    boolean isLoaded = loaded.contains(g.key()) || p.hasInfiniteMaterials();
                    p.sendOverlayMessage(Component.translatable(isLoaded ? "fleet.cannonHudReady" : "fleet.cannonHudEmpty"));
                }
            }
        });
    }

    private static void sendSync(ServerPlayer player, boolean active, boolean isLoaded) {
        if (ServerPlayNetworking.canSend(player, Sync.TYPE))
            ServerPlayNetworking.send(player, new Sync(active, isLoaded));
    }

    private static Vec3 breechPos(ServerLevel world, Gunner g) {
        if (g.shipId >= 0) {
            if (!(world.getEntity(g.shipId) instanceof Ship s) || !s.isAlive()) return null;
            var part = s.layout.at.get(g.pos);
            if (part == null || !part.state().is(Fleet.cannon)) return null;
            return s.frame().point(g.pos.relative(g.facing.getOpposite())).add(0, 0.05, 0);
        }
        if (!world.isLoaded(g.pos) || !world.getBlockState(g.pos).is(Fleet.cannon)) return null;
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
            mount(sp, -1, pos, state.getValue(FACING));
            if (stack.is(Fleet.cannonball)) handleAction(sp, 1);
        }
        return InteractionResult.SUCCESS;
    }

    static void openOnDeck(Ship ship, ServerPlayer player, Part part) {
        mount(player, ship.getId(), part.pos(), part.state().getValue(FACING));
        if (player.getMainHandItem().is(Fleet.cannonball)) handleAction(player, 1);
    }

    private static void mount(ServerPlayer player, int shipId, BlockPos pos, Direction facing) {
        var g = new Gunner(shipId, pos, facing);
        Vec3 breech = breechPos(player.level(), g);
        if (breech == null) return;
        gunners.put(player.getUUID(), g);
        player.teleportTo(breech.x, breech.y, breech.z);
        boolean isLoaded = loaded.contains(g.key()) || player.hasInfiniteMaterials();
        sendSync(player, true, isLoaded);
        player.sendOverlayMessage(Component.translatable(isLoaded ? "fleet.cannonHudReady" : "fleet.cannonHudEmpty"));
    }

    private static void handleAction(ServerPlayer player, int action) {
        Gunner g = gunners.get(player.getUUID());
        if (g == null) return;
        if (action == 3) {
            gunners.remove(player.getUUID());
            sendSync(player, false, false);
            return;
        }
        ServerLevel world = player.level();
        String key = g.key();
        if (action == 1) {
            if (loaded.contains(key)) return;
            if (!player.hasInfiniteMaterials() && !Port.pay(player, Fleet.cannonball, 1)) {
                Helm.fail(player, "needCannonball");
                return;
            }
            loaded.add(key);
            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.7f);
            sendSync(player, true, true);
            player.sendOverlayMessage(Component.translatable("fleet.cannonHudReady"));
            return;
        }
        if (action == 2) {
            if (!loaded.contains(key) && !player.hasInfiniteMaterials()) {
                Helm.fail(player, "cannonEmpty");
                return;
            }
            Vec3 aimDir = player.getLookAngle().normalize();
            Vec3 muzzle;
            if (g.shipId >= 0 && world.getEntity(g.shipId) instanceof Ship s && s.isAlive()) {
                muzzle = s.frame().point(g.pos).add(0, 0.68, 0).add(aimDir.scale(1.05));
            } else {
                muzzle = Vec3.atCenterOf(g.pos).add(0, 0.18, 0).add(aimDir.scale(1.05));
            }
            if (fireLoaded(world, player, muzzle, aimDir)) {
                loaded.remove(key);
                sendSync(player, true, player.hasInfiniteMaterials());
                player.sendOverlayMessage(Component.translatable(
                    player.hasInfiniteMaterials() ? "fleet.cannonHudReady" : "fleet.cannonHudEmpty"));
            }
        }
    }

    static boolean fireLoaded(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir) {
        long now = world.getGameTime();
        long ready = cooldowns.getOrDefault(player.getUUID(), 0L);
        if (now < ready) return false;
        cooldowns.put(player.getUUID(), now + 24);
        Cannonball ball = new Cannonball(world, player, muzzle);
        ball.setDeltaMovement(dir.scale(1.95));
        world.addFreshEntity(ball);
        world.sendParticles(ParticleTypes.FLAME, muzzle.x, muzzle.y, muzzle.z, 8, 0.12, 0.12, 0.12, 0.08);
        world.sendParticles(ParticleTypes.LARGE_SMOKE, muzzle.x, muzzle.y, muzzle.z, 12, 0.2, 0.2, 0.2, 0.05);
        world.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(),
            SoundSource.BLOCKS, 1.6f, 0.78f + world.getRandom().nextFloat() * 0.18f);
        return true;
    }

    static boolean fire(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir, ItemStack ammo) {
        if (!player.hasInfiniteMaterials()) {
            if (!ammo.is(Fleet.cannonball)) return false;
            ammo.consume(1, player);
        }
        return fireLoaded(world, player, muzzle, dir);
    }
}
