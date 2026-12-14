package fleet;

import com.mojang.serialization.Codec;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.*;

final class Costumes extends SavedData {
    static final int NONE = 0, CAPTAIN = 1, PIRATE = 2, SAILOR = 3;

    static Item itemFor(int id) {
        return switch (id) {
            case CAPTAIN -> Fleet.captainCoat;
            case PIRATE -> Fleet.pirateCoat;
            case SAILOR -> Fleet.sailorCoat;
            default -> Items.AIR;
        };
    }

    static Identifier textureFor(int id) {
        return switch (id) {
            case CAPTAIN -> Fleet.id("textures/entity/costume/captain.png");
            case PIRATE -> Fleet.id("textures/entity/costume/pirate.png");
            case SAILOR -> Fleet.id("textures/entity/costume/sailor.png");
            default -> null;
        };
    }

    static String keyFor(int id) {
        return switch (id) {
            case CAPTAIN -> "item.tidal_fleet.captain_coat";
            case PIRATE -> "item.tidal_fleet.pirate_coat";
            case SAILOR -> "item.tidal_fleet.sailor_coat";
            default -> "fleet.costumeNone";
        };
    }

    record Sync(String uuid, int costume) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>(Fleet.id("costume_sync"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(40), Sync::uuid,
            ByteBufCodecs.VAR_INT, Sync::costume,
            Sync::new);
        @Override public Type<Sync> type() { return TYPE; }
    }

    record Unequip() implements CustomPacketPayload {
        static final Type<Unequip> TYPE = new Type<>(Fleet.id("costume_unequip"));
        static final StreamCodec<RegistryFriendlyByteBuf, Unequip> CODEC = StreamCodec.unit(new Unequip());
        @Override public Type<Unequip> type() { return TYPE; }
    }

    static final SavedDataType<Costumes> TYPE = new SavedDataType<>(Fleet.id("costumes"), Costumes::new,
        Codec.unboundedMap(Codec.STRING, Codec.INT).xmap(Costumes::new, c -> c.worn), null);

    final Map<String, Integer> worn = new HashMap<>();
    Costumes() {}
    Costumes(Map<String, Integer> loaded) { worn.putAll(loaded); }

    static Costumes get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static int of(ServerPlayer player) {
        return get(player.level()).worn.getOrDefault(player.getStringUUID(), NONE);
    }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(Sync.TYPE, Sync.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Unequip.TYPE, Unequip.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var data = get(server.overworld());
            for (var e : data.worn.entrySet())
                if (e.getValue() > 0) sender.sendPacket(new Sync(e.getKey(), e.getValue()));
        });
        ServerPlayNetworking.registerGlobalReceiver(Unequip.TYPE, (req, ctx) -> unequip(ctx.player()));
    }

    static void broadcast(ServerLevel world, String uuid, int costume) {
        var packet = new Sync(uuid, costume);
        for (var p : world.getServer().getPlayerList().getPlayers())
            if (ServerPlayNetworking.canSend(p, Sync.TYPE)) ServerPlayNetworking.send(p, packet);
    }

    static void equip(ServerPlayer player, int id, ItemStack used) {
        var world = player.level();
        var data = get(world);
        String uid = player.getStringUUID();
        int prev = data.worn.getOrDefault(uid, NONE);
        if (prev == id) {
            unequip(player);
            return;
        }
        if (!player.hasInfiniteMaterials()) used.consume(1, player);
        if (prev > NONE && !player.hasInfiniteMaterials())
            player.getInventory().placeItemBackInInventory(new ItemStack(itemFor(prev)));
        data.worn.put(uid, id);
        data.setDirty();
        broadcast(world, uid, id);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.9f, 1.05f);
        player.sendSystemMessage(Component.translatable("fleet.costumeEquipped", Component.translatable(keyFor(id))));
    }

    static void unequip(ServerPlayer player) {
        var world = player.level();
        var data = get(world);
        String uid = player.getStringUUID();
        int prev = data.worn.remove(uid) instanceof Integer v ? v : NONE;
        if (prev <= NONE) return;
        data.setDirty();
        if (!player.hasInfiniteMaterials())
            player.getInventory().placeItemBackInInventory(new ItemStack(itemFor(prev)));
        broadcast(world, uid, NONE);
        player.sendSystemMessage(Component.translatable("fleet.costumeRemoved"));
    }

    static final class CostumeItem extends Item {
        final int costumeId;
        CostumeItem(int costumeId, Properties props) {
            super(props.stacksTo(1));
            this.costumeId = costumeId;
        }
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (player instanceof ServerPlayer sp) equip(sp, costumeId, player.getItemInHand(hand));
            return InteractionResult.SUCCESS;
        }
    }
}
