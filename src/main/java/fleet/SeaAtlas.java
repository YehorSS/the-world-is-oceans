package fleet;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;

/** Network sync for the interactive Sea Atlas chart (ports, exports/imports, kingdoms, wind, ships & friends). */
final class SeaAtlas {
    record Request() implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Fleet.id("atlas_req"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.unit(new Request());
        @Override public Type<Request> type() { return TYPE; }
    }

    record PortMark(int x, int z, int stage, int culture, int exportGood, int importGood, int relation, boolean corsair) {
        static final StreamCodec<RegistryFriendlyByteBuf, PortMark> CODEC = StreamCodec.of(
            (b, m) -> {
                ByteBufCodecs.VAR_INT.encode(b, m.x);
                ByteBufCodecs.VAR_INT.encode(b, m.z);
                ByteBufCodecs.VAR_INT.encode(b, m.stage);
                ByteBufCodecs.VAR_INT.encode(b, m.culture);
                ByteBufCodecs.VAR_INT.encode(b, m.exportGood);
                ByteBufCodecs.VAR_INT.encode(b, m.importGood);
                ByteBufCodecs.VAR_INT.encode(b, m.relation);
                ByteBufCodecs.BOOL.encode(b, m.corsair);
            },
            b -> new PortMark(
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.VAR_INT.decode(b),
                ByteBufCodecs.BOOL.decode(b)));
    }

    record VesselMark(String label, int x, int z, int kind) { // kind: 0=my ship, 1=co-op friend, 2=pirate
        static final StreamCodec<RegistryFriendlyByteBuf, VesselMark> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(48), VesselMark::label,
            ByteBufCodecs.VAR_INT, VesselMark::x,
            ByteBufCodecs.VAR_INT, VesselMark::z,
            ByteBufCodecs.VAR_INT, VesselMark::kind,
            VesselMark::new);
    }

    record Snapshot(int windToDeg, float windSpeed, int wantedStars, List<PortMark> ports, List<VesselMark> vessels) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(Fleet.id("atlas_snap"));
        static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Snapshot::windToDeg,
            ByteBufCodecs.FLOAT, Snapshot::windSpeed,
            ByteBufCodecs.VAR_INT, Snapshot::wantedStars,
            PortMark.CODEC.apply(ByteBufCodecs.list()), Snapshot::ports,
            VesselMark.CODEC.apply(ByteBufCodecs.list()), Snapshot::vessels,
            Snapshot::new);
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Snapshot.TYPE, Snapshot.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (req, ctx) -> sendTo(ctx.player()));
    }

    static void sendTo(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, Snapshot.TYPE)) return;
        ServerLevel world = player.level();
        var eco = Economy.get(world);
        String uid = player.getStringUUID();
        BlockPos pPos = player.blockPosition();

        var portEntries = new ArrayList<>(eco.towns.entrySet());
        portEntries.sort(Comparator.comparingDouble(e -> BlockPos.of(e.getKey()).distSqr(pPos)));

        var ports = new ArrayList<PortMark>();
        for (int i = 0; i < Math.min(64, portEntries.size()); i++) {
            var entry = portEntries.get(i);
            BlockPos desk = BlockPos.of(entry.getKey());
            var city = entry.getValue();
            city.ensure(entry.getKey());
            int culture = Kingdoms.cultureAt(desk);
            int rel = Kingdoms.playerRelation(world, player, desk);
            boolean corsair = Piracy.isCorsairPort(world, desk, uid);
            ports.add(new PortMark(desk.getX(), desk.getZ(), city.stage, culture,
                city.exportGood, city.importGood, rel, corsair));
        }

        var vessels = new ArrayList<VesselMark>();
        var reg = ShipRegistry.get(world);
        for (var rec : reg.records) {
            if (!uid.equals(rec.owner()) || rec.lost()) continue;
            int sx = rec.lastX(), sz = rec.lastZ();
            try {
                var e = world.getEntity(UUID.fromString(rec.id()));
                if (e instanceof Ship live && live.isAlive()) {
                    sx = live.blockPosition().getX();
                    sz = live.blockPosition().getZ();
                }
            } catch (IllegalArgumentException ignored) {}
            vessels.add(new VesselMark("⚓ " + rec.code(), sx, sz, 0));
        }
        for (ServerPlayer other : world.players()) {
            if (other.getUUID().equals(player.getUUID()) || other.isSpectator()) continue;
            vessels.add(new VesselMark("✦ " + other.getName().getString(), other.blockPosition().getX(), other.blockPosition().getZ(), 1));
        }
        for (Ship pirate : world.getEntitiesOfClass(Ship.class, player.getBoundingBox().inflate(320), s -> s.isAlive() && s.pirate)) {
            vessels.add(new VesselMark("☠ Пират", pirate.blockPosition().getX(), pirate.blockPosition().getZ(), 2));
        }

        double weather = world.getRainLevel(1) * 0.3 + world.getThunderLevel(1) * 0.7;
        var wind = Sailing.sample(world.getGameTime(), weather);
        ServerPlayNetworking.send(player, new Snapshot(
            wind.to(), (float) wind.speed(), Piracy.wantedStars(player), ports, vessels));
    }
}
