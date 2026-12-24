package fleet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.AABB;

final class ShipRegistry extends SavedData {
    private static final String[] SAILOR_NAMES = {
        "Томас", "Мира", "Генрих", "Клара", "Оливер", "Агнесса", "Виктор", "София", "Бернард", "Елена"
    };
    private static final String[] SAILOR_ROLES = {"Матрос", "Боцман", "Плотник"};

    static String assignCrewMember(Ship ship, int index) {
        int seed = Math.abs(ship.getStringUUID().hashCode() + index * 31);
        String name = SAILOR_NAMES[seed % SAILOR_NAMES.length];
        String role = SAILOR_ROLES[Math.min(index, SAILOR_ROLES.length - 1)];
        return name + " · " + role;
    }

    static List<String> ensureCrewNames(Ship ship) {
        ship.ensureCrewFromLegacy();
        return List.copyOf(ship.crewNames);
    }

    record Record(String id, String code, String owner, List<Part> hull, List<String> crew,
                  int value, boolean insured, boolean lost, int lastX, int lastZ, int sunk,
                  net.minecraft.nbt.CompoundTag cargo, net.minecraft.nbt.CompoundTag upgrades, int steamTicks) {
        static final Codec<Record> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("id").forGetter(Record::id),
            Codec.STRING.fieldOf("code").forGetter(Record::code),
            Codec.STRING.fieldOf("owner").forGetter(Record::owner),
            Part.CODEC.listOf().fieldOf("hull").forGetter(Record::hull),
            Codec.STRING.listOf().optionalFieldOf("crew", List.of()).forGetter(Record::crew),
            Codec.INT.optionalFieldOf("value", 10).forGetter(Record::value),
            Codec.BOOL.optionalFieldOf("insured", false).forGetter(Record::insured),
            Codec.BOOL.optionalFieldOf("lost", false).forGetter(Record::lost),
            Codec.INT.optionalFieldOf("lastX", 0).forGetter(Record::lastX),
            Codec.INT.optionalFieldOf("lastZ", 0).forGetter(Record::lastZ),
            Codec.INT.optionalFieldOf("sunk", 0).forGetter(Record::sunk),
            net.minecraft.nbt.CompoundTag.CODEC.optionalFieldOf("cargo", new net.minecraft.nbt.CompoundTag()).forGetter(Record::cargo),
            net.minecraft.nbt.CompoundTag.CODEC.optionalFieldOf("upgrades", new net.minecraft.nbt.CompoundTag()).forGetter(Record::upgrades),
            Codec.INT.optionalFieldOf("steamTicks", 0).forGetter(Record::steamTicks)
        ).apply(i, Record::new));

        int restoreCost() { return insured ? 0 : Math.max(5, value / 3); }
    }

    record Entry(String code, int blocks, boolean lost, boolean insured, int restoreCost,
                 int lastX, int lastZ, int sunk, List<String> crew) {
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(32), Entry::code,
            ByteBufCodecs.VAR_INT, Entry::blocks,
            ByteBufCodecs.BOOL, Entry::lost,
            ByteBufCodecs.BOOL, Entry::insured,
            ByteBufCodecs.VAR_INT, Entry::restoreCost,
            ByteBufCodecs.VAR_INT, Entry::lastX,
            ByteBufCodecs.VAR_INT, Entry::lastZ,
            ByteBufCodecs.VAR_INT, Entry::sunk,
            ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list()), Entry::crew,
            Entry::new);
    }

    record Summary(long crowns, int debt, int fleetRoutes, List<Entry> ships) implements CustomPacketPayload {
        static final Type<Summary> TYPE = new Type<>(Fleet.id("fleet_summary"));
        static final StreamCodec<RegistryFriendlyByteBuf, Summary> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, Summary::crowns,
            ByteBufCodecs.VAR_INT, Summary::debt,
            ByteBufCodecs.VAR_INT, Summary::fleetRoutes,
            Entry.CODEC.apply(ByteBufCodecs.list()), Summary::ships,
            Summary::new);
        @Override public Type<Summary> type() { return TYPE; }
    }

    record Restore(String code) implements CustomPacketPayload {
        static final Type<Restore> TYPE = new Type<>(Fleet.id("fleet_restore"));
        static final StreamCodec<RegistryFriendlyByteBuf, Restore> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(32), Restore::code, Restore::new);
        @Override public Type<Restore> type() { return TYPE; }
    }

    /** Client -> Server: register or rename the nearest player-owned ship right from inventory UI (ignores obstacles). */
    public record RegisterShip(String customName) implements CustomPacketPayload {
        static final Type<RegisterShip> TYPE = new Type<>(Fleet.id("fleet_register_ui"));
        static final StreamCodec<RegistryFriendlyByteBuf, RegisterShip> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(32), RegisterShip::customName, RegisterShip::new);
        @Override public Type<RegisterShip> type() { return TYPE; }
    }

    /** Client -> Server: 1 = toggle level ship edit mode, 2 = repair sails & restore missing hull blocks from blueprint. */
    public record DockAction(int action) implements CustomPacketPayload {
        static final Type<DockAction> TYPE = new Type<>(Fleet.id("fleet_dock_action"));
        static final StreamCodec<RegistryFriendlyByteBuf, DockAction> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DockAction::action, DockAction::new);
        @Override public Type<DockAction> type() { return TYPE; }
    }

    record Beacon(String code, int x, int y, int z) implements CustomPacketPayload {
        static final Type<Beacon> TYPE = new Type<>(Fleet.id("ship_beacon"));
        static final StreamCodec<RegistryFriendlyByteBuf, Beacon> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(32), Beacon::code,
            ByteBufCodecs.VAR_INT, Beacon::x,
            ByteBufCodecs.VAR_INT, Beacon::y,
            ByteBufCodecs.VAR_INT, Beacon::z,
            Beacon::new);
        @Override public Type<Beacon> type() { return TYPE; }
    }

    static void guide(ServerPlayer player, Ship ship) {
        BlockPos bp = ship.blockPosition();
        if (ServerPlayNetworking.canSend(player, Beacon.TYPE)) {
            ServerPlayNetworking.send(player, new Beacon(ship.number(), bp.getX(), bp.getY(), bp.getZ()));
        }
        // Launch an immediate vertical flare of golden particles over the ship so it is visible across the harbor
        ServerLevel srv = player.level();
        for (int dy = 2; dy <= 20; dy += 2) {
            srv.sendParticles(player, net.minecraft.core.particles.ParticleTypes.END_ROD, true, false,
                bp.getX() + 0.5, bp.getY() + dy, bp.getZ() + 0.5, 3, 0.25, 0.4, 0.25, 0.01);
        }
    }

    static final SavedDataType<ShipRegistry> TYPE = new SavedDataType<>(Fleet.id("registry"), ShipRegistry::new,
        Record.CODEC.listOf().xmap(ShipRegistry::new, r -> r.records), null);

    final List<Record> records = new ArrayList<>();
    ShipRegistry() {}
    ShipRegistry(List<Record> loaded) { records.addAll(loaded); }

    static ShipRegistry get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(Summary.TYPE, Summary.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Beacon.TYPE, Beacon.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Restore.TYPE, Restore.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RegisterShip.TYPE, RegisterShip.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DockAction.TYPE, DockAction.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            sync(handler.player));
        ServerPlayNetworking.registerGlobalReceiver(Restore.TYPE, (req, ctx) -> {
            var player = ctx.player();
            if (!player.isSpectator()) restore(player, req.code());
        });
        ServerPlayNetworking.registerGlobalReceiver(RegisterShip.TYPE, (req, ctx) -> {
            var player = ctx.player();
            if (!player.isSpectator()) registerFromUi(player, req.customName());
        });
        ServerPlayNetworking.registerGlobalReceiver(DockAction.TYPE, (req, ctx) -> {
            var player = ctx.player();
            if (!player.isSpectator()) dockAction(player, req.action());
        });
    }

    static void sync(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, Summary.TYPE)) return;
        ServerLevel world = player.level();
        String uid = player.getStringUUID();
        var eco = Economy.get(world);
        var reg = get(world);
        long crowns = Wallet.balance(player);
        int debt = eco.loans.getOrDefault(uid, 0);
        int fleetRoutes = (int) eco.routes.stream().filter(r -> uid.equals(r.owner)).count();
        var entries = new ArrayList<Entry>();
        boolean keepInv = Ship.keepShipInventory(world);
        for (var rec : reg.records) {
            if (!uid.equals(rec.owner)) continue;
            entries.add(new Entry(rec.code, rec.hull.size(), rec.lost, rec.insured,
                keepInv ? 0 : rec.restoreCost(), rec.lastX, rec.lastZ, rec.sunk, rec.crew));
        }
        ServerPlayNetworking.send(player, new Summary(crowns, debt, fleetRoutes, entries));
    }

    static void syncByUuid(ServerLevel world, String ownerUuid) {
        if (ownerUuid == null || ownerUuid.isEmpty()) return;
        try {
            var p = world.getServer().getPlayerList().getPlayer(UUID.fromString(ownerUuid));
            if (p != null) sync(p);
        } catch (IllegalArgumentException ignored) {}
    }

    static void registerOrUpdate(ServerLevel world, Ship ship) {
        if (!ship.registered || ship.owner.isEmpty() || ship.parts.isEmpty()) return;
        var reg = get(world);
        String code = ship.registryCode.isEmpty() ? ship.number() : ship.registryCode;
        ship.registryCode = code;
        var crew = ensureCrewNames(ship);
        int idx = -1;
        for (int i = 0; i < reg.records.size(); i++) {
            var r = reg.records.get(i);
            if (r.code.equals(code) && r.owner.equals(ship.owner)) { idx = i; break; }
        }
        // Never overwrite the saved intact hull shape with a combat-damaged hull during battle/crew/tank updates!
        List<Part> hullToSave = (idx >= 0 && ship.combatDamaged && reg.records.get(idx).hull.size() > ship.parts.size())
            ? reg.records.get(idx).hull
            : List.copyOf(ship.parts);
        var emptyTag = new net.minecraft.nbt.CompoundTag();
        var updated = new Record(ship.getStringUUID(), code, ship.owner, hullToSave,
            crew, Port.value(ship), ship.insured, false, ship.blockPosition().getX(), ship.blockPosition().getZ(), ship.sunkCount,
            emptyTag, emptyTag, 0);
        if (idx >= 0) reg.records.set(idx, updated);
        else reg.records.add(updated);
        reg.setDirty();
        syncByUuid(world, ship.owner);
    }

    private static Ship findNearestManaged(ServerPlayer player, boolean requireOwner) {
        ServerLevel world = player.level();
        Ship target = player.getVehicle() instanceof Ship v && (requireOwner ? v.ownedBy(player) : v.canBuild(player)) ? v : Course.aboard(player);
        if (target != null && !(requireOwner ? target.ownedBy(player) : target.canBuild(player))) target = null;
        if (target == null) {
            target = world.getEntitiesOfClass(Ship.class, player.getBoundingBox().inflate(24),
                    s -> s.isAlive() && !s.parts.isEmpty() && (requireOwner ? s.ownedBy(player) : s.canBuild(player)))
                .stream().min(Comparator.comparingDouble(s -> s.distanceToSqr(player))).orElse(null);
        }
        return target;
    }

    static boolean dockAction(ServerPlayer player, int action) {
        boolean ownerOnly = action == 3 || action == 4;
        Ship target = findNearestManaged(player, ownerOnly);
        if (target == null) {
            Helm.fail(player, "noShipNearby");
            return false;
        }
        if (action == 3) {
            ShipAccess.setPublic(player, !target.publicAccess);
            return true;
        }
        if (action == 4) {
            ServerPlayer friend = player.level().players().stream()
                .filter(p -> !p.getUUID().equals(player.getUUID()) && !p.isSpectator()
                    && p.distanceToSqr(player) <= 32 * 32)
                .min(Comparator.comparingDouble(p -> p.distanceToSqr(player)))
                .orElse(null);
            if (friend == null) {
                Helm.fail(player, "noFriendNearby");
                return false;
            }
            ShipAccess.invite(player, friend, ShipAccess.CO_OWNER);
            return true;
        }
        if (action == 1) {
            boolean next = !target.editing();
            target.editing(next);
            player.sendSystemMessage(Component.translatable(next ? "fleet.editModeOn" : "fleet.editModeOff", target.number()));
            return true;
        }
        if (action == 2) {
            ServerLevel world = player.level();
            int restoredBlocks = 0;
            String code = target.registryCode.isEmpty() ? target.number() : target.registryCode;
            var reg = get(world);
            Record saved = null;
            for (var r : reg.records) {
                if (r.owner.equals(target.owner) && (r.code.equals(code) || r.id.equals(target.getStringUUID()))) {
                    saved = r; break;
                }
            }
            if (saved != null && saved.hull.size() > target.parts.size()) {
                int missing = saved.hull.size() - target.parts.size();
                int cost = player.hasInfiniteMaterials() ? 0 : Math.max(1, (missing + 3) / 4);
                if (cost > 0 && !Wallet.change(player, -cost)) {
                    Helm.fail(player, "payment");
                    return false;
                }
                target.setHull(new ArrayList<>(saved.hull), false);
                restoredBlocks = missing;
            }
            target.combatDamaged = false;
            target.sailDamage(0);
            if (target.bilge != null) {
                Arrays.fill(target.bilge.amounts, 0);
                target.bilge.water = 0;
                target.bilge.holes.clear();
                target.bilge.breach = null;
                target.syncWater();
            }
            world.playSound(null, target.getX(), target.getY() + 1, target.getZ(),
                net.minecraft.sounds.SoundEvents.ANVIL_USE, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.15f);
            player.sendSystemMessage(Component.translatable("fleet.shipRepaired", target.number(), restoredBlocks));
            return true;
        }
        return false;
    }

    static boolean registerFromUi(ServerPlayer player, String rawName) {
        ServerLevel world = player.level();
        Ship target = findNearestManaged(player, true);
        if (target == null) {
            Helm.fail(player, "noShipNearby");
            return false;
        }
        String clean = rawName == null ? "" : rawName.trim();
        if (clean.length() > 24) clean = clean.substring(0, 24);
        String oldCode = target.registryCode.isEmpty() ? target.number() : target.registryCode;
        target.registered = true;
        if (!clean.isEmpty()) {
            // Update registry key if renamed from an earlier code/name
            var reg = get(world);
            String ownerId = target.owner;
            String targetId = target.getStringUUID();
            reg.records.removeIf(r -> r.owner.equals(ownerId) && (r.code.equals(oldCode) || r.id.equals(targetId)));
            target.registryCode = clean;
        }
        registerOrUpdate(world, target);
        player.sendSystemMessage(Component.translatable("fleet.registered", target.number()));
        return true;
    }

    static void markLost(ServerLevel world, Ship ship) {
        if (!ship.registered || ship.owner.isEmpty()) return;
        var reg = get(world);
        String code = ship.registryCode.isEmpty() ? ship.number() : ship.registryCode;
        boolean keepInv = Ship.keepShipInventory(world);
        for (int i = 0; i < reg.records.size(); i++) {
            var r = reg.records.get(i);
            if (r.code.equals(code) && r.owner.equals(ship.owner)) {
                var savedCargo = keepInv ? ship.cargo.snapshotTag() : new net.minecraft.nbt.CompoundTag();
                var savedUpg = keepInv ? ship.snapshotUpgradesTag() : new net.minecraft.nbt.CompoundTag();
                int savedFuel = keepInv ? ship.steamTicks : 0;
                reg.records.set(i, new Record(r.id, r.code, r.owner, r.hull, r.crew,
                    r.value, r.insured, true, ship.blockPosition().getX(), ship.blockPosition().getZ(),
                    Math.max(r.sunk, ship.sunkCount), savedCargo, savedUpg, savedFuel));
                reg.setDirty();
                syncByUuid(world, ship.owner);
                return;
            }
        }
    }

    static void remove(ServerLevel world, Ship ship) {
        if (ship.owner.isEmpty()) return;
        var reg = get(world);
        String code = ship.registryCode.isEmpty() ? ship.number() : ship.registryCode;
        if (reg.records.removeIf(r -> r.code.equals(code) && r.owner.equals(ship.owner))) {
            reg.setDirty();
            syncByUuid(world, ship.owner);
        }
    }

    static boolean restore(ServerPlayer player, String code) {
        ServerLevel world = player.level();
        String uid = player.getStringUUID();
        var reg = get(world);
        int idx = -1;
        for (int i = 0; i < reg.records.size(); i++) {
            var r = reg.records.get(i);
            if (r.code.equals(code) && r.owner.equals(uid)) { idx = i; break; }
        }
        if (idx < 0) return false;
        var rec = reg.records.get(idx);

        // Prevent duplicating ANY vessel that has not been marked lost — even when its chunk is unloaded!
        if (!rec.lost) {
            Ship alive = null;
            try {
                var existing = world.getEntity(UUID.fromString(rec.id));
                if (existing instanceof Ship s && s.isAlive()) alive = s;
            } catch (IllegalArgumentException ignored) {}
            if (alive != null) {
                guide(player, alive);
                player.sendSystemMessage(Component.translatable("fleet.shipStillAlive",
                    rec.code, alive.blockPosition().getX(), alive.blockPosition().getZ()));
            } else {
                if (ServerPlayNetworking.canSend(player, Beacon.TYPE)) {
                    ServerPlayNetworking.send(player, new Beacon(rec.code, rec.lastX, world.getSeaLevel() + 1, rec.lastZ));
                }
                player.sendSystemMessage(Component.translatable("fleet.shipStillAlive",
                    rec.code, rec.lastX, rec.lastZ));
            }
            return false;
        }

        int cost = Ship.keepShipInventory(world) ? 0 : rec.restoreCost();
        BlockPos berth = findWaterBerth(world, player.blockPosition(), rec.hull);
        if (berth == null) {
            Helm.fail(player, "restoreWater");
            return false;
        }
        if (cost > 0 && !Wallet.change(player, -cost)) {
            Helm.fail(player, "payment");
            return false;
        }

        Ship ship = new Ship(Fleet.ship, world);
        ship.owner = uid;
        ship.registered = true;
        ship.registryCode = rec.code;
        ship.sunkCount = rec.sunk;
        ship.sailors = rec.crew.size();
        ship.crewNames.addAll(rec.crew);
        ship.ensureCrewFromLegacy();
        ship.combatDamaged = false;
        ship.setHull(rec.hull, false);
        if (!rec.cargo.isEmpty()) ship.cargo.restoreFromTag(rec.cargo);
        if (!rec.upgrades.isEmpty()) ship.restoreUpgradesTag(rec.upgrades);
        if (rec.steamTicks > 0) ship.steamTicks = rec.steamTicks;
        ship.setPos(berth.getX() + 0.5, berth.getY() + 1, berth.getZ() + 0.5);
        if (!world.addFreshEntity(ship)) {
            if (cost > 0) Wallet.change(player, cost);
            Helm.fail(player, "restoreWater");
            return false;
        }

        var emptyTag = new net.minecraft.nbt.CompoundTag();
        reg.records.set(idx, new Record(ship.getStringUUID(), rec.code, uid, rec.hull, rec.crew,
            rec.value, false, false, berth.getX(), berth.getZ(), rec.sunk, emptyTag, emptyTag, 0));
        reg.setDirty();
        sync(player);
        guide(player, ship);
        player.sendSystemMessage(Component.translatable("fleet.restored",
            rec.code, berth.getX(), berth.getZ()));
        return true;
    }

    private static BlockPos findWaterBerth(ServerLevel world, BlockPos around, List<Part> hull) {
        int minX = 0, maxX = 0, minY = 0, maxY = 0, minZ = 0, maxZ = 0;
        for (var p : hull) {
            minX = Math.min(minX, p.pos().getX()); maxX = Math.max(maxX, p.pos().getX());
            minY = Math.min(minY, p.pos().getY()); maxY = Math.max(maxY, p.pos().getY());
            minZ = Math.min(minZ, p.pos().getZ()); maxZ = Math.max(maxZ, p.pos().getZ());
        }
        int clearance = Math.max(4, Math.max(maxX - minX, maxZ - minZ) / 2 + 2);
        int baseY = world.getSeaLevel();
        int[] ys = {baseY, around.getY(), around.getY() - 1, around.getY() - 2};
        for (int y : ys) {
            for (int r = 4; r <= 24; r += 2) {
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8;
                    var c = new BlockPos(around.getX() + (int) Math.round(r * Math.sin(a)), y,
                        around.getZ() + (int) Math.round(r * Math.cos(a)));
                    var low = c.offset(minX, 0, minZ);
                    var high = c.offset(maxX, Math.max(2, maxY - minY + 1), maxZ);
                    if (!world.isLoaded(low) || !world.isLoaded(high) || !world.getWorldBorder().isWithinBounds(low)
                        || !world.getWorldBorder().isWithinBounds(high)) continue;
                    boolean ok = true;
                    for (int x = minX; x <= maxX && ok; x++) {
                        for (int z = minZ; z <= maxZ && ok; z++) {
                            if (!world.getBlockState(c.offset(x, -1, z)).is(Blocks.WATER)) ok = false;
                            if (!world.getBlockState(c.offset(x, 0, z)).isAir()
                                || !world.getBlockState(c.offset(x, 1, z)).isAir()) ok = false;
                        }
                    }
                    if (ok && world.getEntitiesOfClass(Ship.class, new AABB(c).inflate(clearance)).isEmpty())
                        return c;
                }
            }
        }
        return null;
    }
}
