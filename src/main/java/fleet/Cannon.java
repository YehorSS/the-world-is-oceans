package fleet;

import java.util.*;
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
    private static final Map<String, State> states = new HashMap<>();

    static final class State {
        boolean loaded;
        int yaw;   // -45..45 degrees relative to cannon facing
        int pitch = 10; // -15..45 degrees elevation
    }

    /** Server -> Client: open cannon aiming & loading screen. */
    record Open(int shipId, BlockPos pos, boolean loaded, int yaw, int pitch) implements CustomPacketPayload {
        static final Type<Open> TYPE = new Type<>(Fleet.id("cannon_open"));
        static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Open::shipId, BlockPos.STREAM_CODEC, Open::pos,
            ByteBufCodecs.BOOL, Open::loaded, ByteBufCodecs.VAR_INT, Open::yaw,
            ByteBufCodecs.VAR_INT, Open::pitch, Open::new);
        @Override public Type<Open> type() { return TYPE; }
    }

    /** Client -> Server: action 0=aim only, 1=load cannonball, 2=fire! */
    record Control(int shipId, BlockPos pos, int action, int yaw, int pitch) implements CustomPacketPayload {
        static final Type<Control> TYPE = new Type<>(Fleet.id("cannon_ctrl"));
        static final StreamCodec<RegistryFriendlyByteBuf, Control> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Control::shipId, BlockPos.STREAM_CODEC, Control::pos,
            ByteBufCodecs.VAR_INT, Control::action, ByteBufCodecs.VAR_INT, Control::yaw,
            ByteBufCodecs.VAR_INT, Control::pitch, Control::new);
        @Override public Type<Control> type() { return TYPE; }
    }

    Cannon(Properties properties) { super(properties); }

    private static String key(int shipId, BlockPos pos) { return shipId + ":" + pos.asLong(); }
    static State stateOf(int shipId, BlockPos pos) { return states.computeIfAbsent(key(shipId, pos), k -> new State()); }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(Open.TYPE, Open.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Control.TYPE, Control.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Control.TYPE, (req, ctx) -> handleControl(ctx.player(), req));
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) openFor(sp, -1, pos, state.getValue(FACING), null);
        return InteractionResult.SUCCESS;
    }

    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                                    BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) openFor(sp, -1, pos, state.getValue(FACING), null);
        return InteractionResult.SUCCESS;
    }

    static void openOnDeck(Ship ship, ServerPlayer player, Part part) {
        openFor(player, ship.getId(), part.pos(), part.state().getValue(FACING), ship);
    }

    private static void openFor(ServerPlayer player, int shipId, BlockPos pos, Direction facing, Ship ship) {
        // Position the gunner neatly behind the breech (opposite of facing), not on top of the cannon
        Vec3 breech;
        if (ship != null) {
            breech = ship.frame().point(pos.relative(facing.getOpposite())).add(0, 0.05, 0);
        } else {
            breech = Vec3.atBottomCenterOf(pos.relative(facing.getOpposite()));
        }
        if (player.position().distanceToSqr(breech) < 9.0 && player.level().getBlockState(BlockPos.containing(breech)).isAir()) {
            player.teleportTo(breech.x, breech.y, breech.z);
        }
        var st = stateOf(shipId, pos);
        if (ServerPlayNetworking.canSend(player, Open.TYPE)) {
            ServerPlayNetworking.send(player, new Open(shipId, pos, st.loaded, st.yaw, st.pitch));
        }
    }

    private static void handleControl(ServerPlayer player, Control req) {
        ServerLevel world = player.level();
        int yaw = Math.clamp(req.yaw, -45, 45);
        int pitch = Math.clamp(req.pitch, -15, 45);
        Ship ship = null;
        BlockState blockState;
        if (req.shipId >= 0) {
            if (!(world.getEntity(req.shipId) instanceof Ship s) || !s.isAlive()) return;
            var part = s.layout.at.get(req.pos);
            if (part == null || !part.state().is(Fleet.cannon)) return;
            if (s.point(req.pos).distanceToSqr(player.position()) > 64) return;
            ship = s;
            blockState = part.state();
        } else {
            if (!req.pos.closerToCenterThan(player.position(), 8)) return;
            blockState = world.getBlockState(req.pos);
            if (!blockState.is(Fleet.cannon)) return;
        }
        var st = stateOf(req.shipId, req.pos);
        st.yaw = yaw;
        st.pitch = pitch;

        if (req.action == 1) {
            if (st.loaded) return;
            if (!player.hasInfiniteMaterials() && !Port.pay(player, Fleet.cannonball, 1)) {
                Helm.fail(player, "needCannonball");
                return;
            }
            st.loaded = true;
            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.7f);
            if (ServerPlayNetworking.canSend(player, Open.TYPE))
                ServerPlayNetworking.send(player, new Open(req.shipId, req.pos, st.loaded, st.yaw, st.pitch));
            return;
        }

        if (req.action == 2) {
            if (!st.loaded && !player.hasInfiniteMaterials()) {
                Helm.fail(player, "cannonEmpty");
                return;
            }
            Direction facing = blockState.getValue(FACING);
            Vec3 muzzle;
            Vec3 baseDir;
            if (ship != null) {
                var frame = ship.frame();
                Vec3 base = frame.point(req.pos).add(0, 0.62, 0);
                Vec3 ahead = frame.point(req.pos.relative(facing)).add(0, 0.62, 0);
                baseDir = ahead.subtract(base).normalize();
                muzzle = base.add(baseDir.scale(0.95));
            } else {
                baseDir = new Vec3(facing.getStepX(), 0, facing.getStepZ());
                muzzle = Vec3.atCenterOf(req.pos).add(baseDir.scale(0.85)).add(0, 0.14, 0);
            }
            // Apply gunner yaw & pitch aiming
            Vec3 horizontal = new Vec3(baseDir.x, 0, baseDir.z).normalize().yRot((float) Math.toRadians(-yaw));
            double pRad = Math.toRadians(pitch);
            Vec3 aimDir = new Vec3(horizontal.x * Math.cos(pRad), Math.sin(pRad), horizontal.z * Math.cos(pRad)).normalize();
            if (fireLoaded(world, player, muzzle, aimDir)) {
                st.loaded = false;
                if (ServerPlayNetworking.canSend(player, Open.TYPE))
                    ServerPlayNetworking.send(player, new Open(req.shipId, req.pos, false, st.yaw, st.pitch));
            }
        }
    }

    static boolean fireLoaded(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir) {
        long now = world.getGameTime();
        long ready = cooldowns.getOrDefault(player.getUUID(), 0L);
        if (now < ready) return false;
        cooldowns.put(player.getUUID(), now + 24);
        Cannonball ball = new Cannonball(world, player, muzzle);
        ball.setDeltaMovement(dir.scale(1.9));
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
