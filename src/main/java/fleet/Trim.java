package fleet;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

record Trim(int id,int drop,int angle) implements CustomPacketPayload {
    static final Type<Trim> TYPE = new Type<>(Fleet.id("trim"));
    static final StreamCodec<RegistryFriendlyByteBuf,Trim> CODEC=StreamCodec.composite(
        ByteBufCodecs.VAR_INT,Trim::id,ByteBufCodecs.VAR_INT,Trim::drop,ByteBufCodecs.VAR_INT,Trim::angle,Trim::new);
    @Override public Type<Trim> type(){ return TYPE; }
    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE,CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE,(request,ctx)->{
            var player=ctx.player();
            if(!(player.level().getEntity(request.id) instanceof Ship ship) || !ship.canTrim(player)) return;
            if(request.drop==-1) { ship.repairSails(player); return; }
            if(request.drop>=-11 && request.drop<=-6) {
                int order = request.drop + 10; // -11..-6 -> telegraph -1..4
                if(order!=0 && ship.mooring.active()) { Helm.fail(player,"tied"); return; }
                if(!ship.powertrain.hasAnyPower()) { Helm.fail(player,"needBoiler"); return; }
                ship.setTelegraph(order);
                player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("fleet.telegraphSet",
                    net.minecraft.network.chat.Component.translatable("fleet.telegraph." + order),
                    ship.steamPressure(), ship.steamTicks / 20));
                return;
            }
            if(request.drop<0 || request.drop>4 || request.angle< -75 || request.angle>75 || request.angle%15!=0) return;
            if(request.drop>0 && ship.mooring.active()) { Helm.fail(player,"tied");return; }
            ship.trim(request.drop,request.angle);
            player.sendOverlayMessage(ship.courseLabel());
        });
    }
}
