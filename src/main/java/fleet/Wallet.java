package fleet;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

record Wallet(long amount) implements CustomPacketPayload {
    static final Type<Wallet> TYPE = new Type<>(Fleet.id("wallet"));
    static final StreamCodec<RegistryFriendlyByteBuf,Wallet> CODEC =
        StreamCodec.composite(ByteBufCodecs.VAR_LONG,Wallet::amount,Wallet::new);
    @Override public Type<Wallet> type() { return TYPE; }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE,CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server) ->
            sender.sendPacket(new Wallet(balance(handler.player))));
    }

    private static Economy bank(ServerPlayer player) {
        return Economy.get(player.level().getServer().overworld());
    }

    static long balance(ServerPlayer player) {
        return bank(player).accounts.getOrDefault(player.getStringUUID(),0L);
    }

    static void credit(net.minecraft.server.level.ServerLevel world,String id,long amount) {
        var online=world.getServer().getPlayerList().getPlayer(java.util.UUID.fromString(id));
        if (online!=null) { change(online,amount); return; }
        var bank=Economy.get(world.getServer().overworld());
        bank.accounts.merge(id,amount,Math::addExact);
        bank.setDirty();
    }

    static boolean change(ServerPlayer player,long delta) {
        long next = Math.addExact(balance(player),delta);
        if (next<0) return false;
        Economy bank=bank(player);
        bank.accounts.put(player.getStringUUID(),next);
        bank.setDirty();
        if (ServerPlayNetworking.canSend(player,TYPE)) ServerPlayNetworking.send(player,new Wallet(next));
        ShipRegistry.sync(player);
        return true;
    }
}

