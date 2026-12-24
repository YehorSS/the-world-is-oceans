package fleet;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Pair a walking update with the deck coordinates at the same instant.
 * The server still runs normal movement and collision checks on the resulting step. */
public record DeckStep(int id,Vec3 world,Vec3 local) implements CustomPacketPayload {
    static final Type<DeckStep> TYPE=new Type<>(Fleet.id("deck_step"));
    static final StreamCodec<RegistryFriendlyByteBuf,DeckStep> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,DeckStep::id,Vec3.STREAM_CODEC,DeckStep::world,
            Vec3.STREAM_CODEC,DeckStep::local,DeckStep::new);
    @Override public Type<DeckStep> type() { return TYPE; }
    private static final Map<ServerPlayer,DeckStep> pending=new WeakHashMap<>();
    private record Landing(int id,Vec3 local,long until) {}
    private static final Map<ServerPlayer,Landing> landings=new WeakHashMap<>();
    static void wake(ServerPlayer player,Ship ship,Vec3 at) {
        landings.put(player,new Landing(ship.getId(),ship.frame().local(at),
            player.level().getGameTime()+20));
    }
    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE,CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE,(step,ctx)->pending.put(ctx.player(),step));
    }
    public static ServerboundMovePlayerPacket project(ServerPlayer player,ServerboundMovePlayerPacket move) {
        var step=pending.remove(player);
        // A sleeping or cannon-manning client sees an interpolated ship. Only the server moves its station.
        if((player.isSleeping() && Berths.location(player)!=null || Cannon.isGunner(player)) && move.hasPosition()) {
            return new ServerboundMovePlayerPacket.PosRot(player.position(),move.getYRot(player.getYRot()),
                move.getXRot(player.getXRot()),true,false);
        }
        if(step==null || !move.hasPosition() || player.isSleeping() || player.isPassenger() || player.isSpectator()
            || !(player.level().getEntity(step.id) instanceof Ship ship) || !ship.isAlive()
            || !step.world.equals(new Vec3(move.getX(0),move.getY(0),move.getZ(0)))) return move;
        double velSq = ship.getDeltaMovement().lengthSqr();
        double worldTolSq = Math.max(64.0, velSq * 48.0);
        if(!(step.world.distanceToSqr(player.position()) < worldTolSq)) return move;
        var point=ship.frame().world(step.local);
        // The confirmation of the vanilla wake teleport can arrive several
        // ticks later, when the bed has already sailed past its old location.
        var landing=landings.get(player);
        boolean rejoin=landing!=null && landing.id==step.id && player.level().getGameTime()<=landing.until &&
            landing.local.distanceToSqr(step.local)<2.25 && point.distanceToSqr(player.position())<worldTolSq;
        double localTolSq = Math.max(16.0, velSq * 25.0);
        if(!rejoin && !(point.distanceToSqr(player.position()) < localTolSq)) return move;
        double lf=DeckPhysics.localFloorY(ship.layout,step.local.x,step.local.y,step.local.z,player.getBbWidth()*0.5);
        Vec3 dest;
        if(!Double.isNaN(lf) && (move.isOnGround() || Math.abs(lf-step.local.y)<0.18)) {
            dest=ship.frame().world(step.local.x,lf,step.local.z);
        } else if(ship.aboveDeck(player) || !move.isOnGround()) {
            dest=point;
        } else return move;
        if(!rejoin) landings.remove(player);
        return move.hasRotation() ? new ServerboundMovePlayerPacket.PosRot(dest,move.getYRot(0),move.getXRot(0),
            move.isOnGround(),move.horizontalCollision()) :
            new ServerboundMovePlayerPacket.Pos(dest,move.isOnGround(),move.horizontalCollision());
    }
}
