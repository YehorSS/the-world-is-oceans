package fleet;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

record Maintenance(int action) implements CustomPacketPayload {
    static final Type<Maintenance> TYPE=new Type<>(Fleet.id("maintenance"));
    static final StreamCodec<RegistryFriendlyByteBuf,Maintenance> CODEC=StreamCodec.composite(
        ByteBufCodecs.VAR_INT,Maintenance::action,Maintenance::new);
    @Override public Type<Maintenance> type() { return TYPE; }
    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE,CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE,(request,ctx)->{
            var player=ctx.player();
            var ship=Course.aboard(player);
            if(!player.isSpectator() && ship!=null && ship.ownedBy(player) && request.action>0)
                ship.service(player,request.action);
        });
    }
}
