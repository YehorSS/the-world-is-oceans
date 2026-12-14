package fleet;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.player.Player;

record Course(int id,int bearing) implements CustomPacketPayload {
    static final Type<Course> TYPE=new Type<>(Fleet.id("course"));
    static final StreamCodec<RegistryFriendlyByteBuf,Course> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,Course::id,ByteBufCodecs.VAR_INT,Course::bearing,Course::new);
    @Override public Type<Course> type() { return TYPE; }
    static Ship aboard(Player player) {
        return frame(player,false);
    }
    static Ship frame(Player player,boolean jumping) {
        if(player.getVehicle() instanceof Ship ship) return ship;
        if(player.isPassenger() || player.isSpectator()) return null;
        var feet=player.getBoundingBox().inflate(0,.2,0);
        for(var ship:player.level().getEntitiesOfClass(Ship.class,feet.inflate(HullData.SEARCH),
            s->s.voyage<0 && s.extent().intersects(feet))) {
            if(jumping && ship.aboveDeck(player) ||
                    !Double.isNaN(ship.layout.query(feet,ship.position(),ship.getYRot(),ship.roll(),ship.pitch(),null,player.getY())))
                return ship;
        }
        return null;
    }
    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE,CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE,(request,ctx)->{
            var player=ctx.player();
            if(player.isSpectator() || player.isSleeping() || request.bearing< -1 || request.bearing>=360) return;
            var ship=aboard(player);
            if(ship==null || ship.getId()!=request.id || !ship.ownedBy(player)) return;
            if(request.bearing>=0 && ship.mooring.active()) { Helm.fail(player,"tied");return; }
            if(request.bearing<0) ship.stop();
            else ship.course(request.bearing);
            player.sendOverlayMessage(ship.courseLabel());
        });
    }
}
