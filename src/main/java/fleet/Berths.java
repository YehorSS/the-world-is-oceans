package fleet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.*;

public final class Berths {
    record RespawnAnchor(ResourceKey<Level> dim, UUID shipId, BlockPos lastShipPos, BlockPos bedPos) {
        static final Codec<RespawnAnchor> CODEC = RecordCodecBuilder.create(i -> i.group(
            Level.RESOURCE_KEY_CODEC.fieldOf("dim").forGetter(RespawnAnchor::dim),
            UUIDUtil.STRING_CODEC.fieldOf("ship").forGetter(RespawnAnchor::shipId),
            BlockPos.CODEC.fieldOf("pos").forGetter(RespawnAnchor::lastShipPos),
            BlockPos.CODEC.fieldOf("bed").forGetter(RespawnAnchor::bedPos)
        ).apply(i, RespawnAnchor::new));
    }

    /** Persistent saved data so ship bed respawn points survive server and client restarts! */
    static final class Store extends SavedData {
        static final SavedDataType<Store> TYPE = new SavedDataType<>(Fleet.id("berths"), Store::new,
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, RespawnAnchor.CODEC).xmap(Store::new, s -> s.anchors), null);
        final Map<UUID, RespawnAnchor> anchors = new HashMap<>();
        Store() {}
        Store(Map<UUID, RespawnAnchor> loaded) { anchors.putAll(loaded); }
        static Store get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
        }
    }

    private static final Map<UUID, Integer> pendingRespawns = new java.util.concurrent.ConcurrentHashMap<>();

    static void setup() {
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (alive) return;
            var store = Store.get(newPlayer.level());
            var anchor = store.anchors.get(newPlayer.getUUID());
            if (anchor != null) {
                ServerLevel targetLevel = newPlayer.level().getServer().getLevel(anchor.dim());
                if (targetLevel != null) {
                    targetLevel.getChunkSource().addTicketWithRadius(TicketType.PORTAL, new ChunkPos(anchor.lastShipPos().getX() >> 4, anchor.lastShipPos().getZ() >> 4), 2);
                }
                pendingRespawns.put(newPlayer.getUUID(), 40);
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (pendingRespawns.isEmpty()) return;
            var store = Store.get(server.overworld());
            var it = pendingRespawns.entrySet().iterator();
            while (it.hasNext()) {
                var pending = it.next();
                UUID uid = pending.getKey();
                int triesLeft = pending.getValue() - 1;
                ServerPlayer player = server.getPlayerList().getPlayer(uid);
                RespawnAnchor anchor = store.anchors.get(uid);
                if (player == null || anchor == null) { it.remove(); continue; }
                ServerLevel targetLevel = server.getLevel(anchor.dim());
                if (targetLevel == null) { it.remove(); continue; }
                targetLevel.getChunkSource().addTicketWithRadius(TicketType.PORTAL, new ChunkPos(anchor.lastShipPos().getX() >> 4, anchor.lastShipPos().getZ() >> 4), 2);
                Entity e = targetLevel.getEntity(anchor.shipId());
                if (e instanceof Ship ship && ship.isAlive() && !ship.parts.isEmpty()) {
                    BlockPos target = ship.layout.at.containsKey(anchor.bedPos()) ? anchor.bedPos() : new BlockPos(0, 0, -1);
                    Vec3 dest = ship.point(target).add(0, 0.75, 0);
                    player.teleportTo(targetLevel, dest.x, dest.y, dest.z, java.util.Set.of(), ship.getYRot(), 0f, false);
                    player.setDeltaMovement(Vec3.ZERO);
                    player.resetFallDistance();
                    store.anchors.put(uid, new RespawnAnchor(anchor.dim(), anchor.shipId(), ship.blockPosition(), anchor.bedPos()));
                    store.setDirty();
                    it.remove();
                } else if (triesLeft <= 0) {
                    // Entity section finished loading and ship is gone (sunk/sold) -> clear stale anchor
                    store.anchors.remove(uid);
                    store.setDirty();
                    it.remove();
                } else {
                    pending.setValue(triesLeft);
                }
            }
        });
    }

    /** Keep saved ship respawn coordinates fresh as the ship sails across chunks. */
    static void trackShip(Ship ship) {
        if (!(ship.level() instanceof ServerLevel srv) || ship.tickCount % 40 != 0) return;
        var store = Store.get(srv);
        if (store.anchors.isEmpty()) return;
        UUID sid = ship.getUUID();
        boolean dirty = false;
        for (var entry : store.anchors.entrySet()) {
            var a = entry.getValue();
            if (a.shipId().equals(sid) && !a.lastShipPos().equals(ship.blockPosition())) {
                entry.setValue(new RespawnAnchor(ship.level().dimension(), sid, ship.blockPosition(), a.bedPos()));
                dirty = true;
            }
        }
        if (dirty) store.setDirty();
    }

    static void bindRespawn(ServerPlayer player, Ship ship, BlockPos bedLocal) {
        var store = Store.get(player.level());
        store.anchors.put(player.getUUID(), new RespawnAnchor(player.level().dimension(), ship.getUUID(), ship.blockPosition(), bedLocal));
        store.setDirty();
    }

    static boolean hasRespawn(ServerPlayer player, Ship ship) {
        var a = Store.get(player.level()).anchors.get(player.getUUID());
        return a != null && a.shipId().equals(ship.getUUID());
    }

    private final Ship ship;
    private final Map<UUID,BlockPos> sleepers=new HashMap<>();
    private static final Map<LivingEntity,Berths> active=new WeakHashMap<>();
    Berths(Ship ship) { this.ship=ship; }
    boolean empty() { return sleepers.isEmpty(); }
    static BlockPos head(Part bed) {
        return bed.state().getValue(BedBlock.PART)==BedPart.HEAD?bed.pos():
                bed.pos().relative(bed.state().getValue(BedBlock.FACING));
    }
    void sleep(ServerPlayer player,Part bed) {
        var world=player.level();
        var p=head(bed);
        var pos=BlockPos.containing(ship.point(p));
        bindRespawn(player, ship, p);
        if(!world.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE,pos).canSleep(world) ||
            !world.canSleepThroughNights() || player.isPassenger() || player.isSleeping() ||
            !world.getEntitiesOfClass(Monster.class,new AABB(pos).inflate(8,5,8)).isEmpty()) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("block.minecraft.set_spawn"));
            return;
        }
        if(sleepers.containsValue(p) || ship.layout.at.containsKey(p.above()) ||
                !ship.layout.at.containsKey(p) || world.getBlockState(pos).getBlock() instanceof BedBlock) {
            Helm.fail(player,"space");return;
        }
        sleepers.put(player.getUUID(),p);
        active.put(player,this);
        ship.sleepersChanged();
        player.startSleeping(pos);
        carry(player,p);
        world.updateSleepingPlayerList();
    }
    CompoundTag snapshot() {
        var tag=new CompoundTag();
        sleepers.forEach((id,pos)->tag.putInt(id.toString(),HullData.pack(pos)));
        return tag;
    }
    void read(CompoundTag tag) {
        sleepers.forEach((id,p)->{
            if(!tag.contains(id.toString())) wake(ship.level().getPlayerByUUID(id),p);
        });
        sleepers.clear();
        for(var id:tag.keySet()) sleepers.put(UUID.fromString(id),HullData.unpack(tag.getIntOr(id,0)));
    }
    private void wake(LivingEntity who,BlockPos p) {
        if(who==null || !who.isAlive() || who.level()!=ship.level() || who.isPassenger() || who.isSpectator()) return;
        var at=ship.point(p).add(0,.5625,0);
        if(who.position().distanceToSqr(at)>16) return;
        if(who instanceof ServerPlayer player) DeckStep.wake(player,ship,at);
        who.setPos(at);
        who.setDeltaMovement(Vec3.ZERO);
        who.setOnGround(true);
        who.resetFallDistance();
    }
    void clientTick() {
        if(sleepers.isEmpty()) return;
        sleepers.forEach((id,p)->{
            var who=ship.level().getPlayerByUUID(id);
            if(who!=null && who.isSleeping()) {
                who.setPos(ship.point(p).add(0,.5625,0));
                who.setDeltaMovement(Vec3.ZERO);
            }
        });
    }
    private void carry(ServerPlayer player,BlockPos p) {
        Vec3 at=ship.point(p);
        var pos=BlockPos.containing(at);
        if(!player.getSleepingPos().filter(pos::equals).isPresent()) player.setSleepingPos(pos);
        player.setPos(at.x,at.y+.5625,at.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }
    private static Berths find(LivingEntity who) {
        if(!who.isSleeping()) return null;
        Berths berths=null;
        if(who.level().isClientSide()) {
            for(var vessel:who.level().getEntitiesOfClass(Ship.class,who.getBoundingBox().inflate(HullData.SEARCH)))
                if(vessel.berths.sleepers.containsKey(who.getUUID())) { berths=vessel.berths; break; }
        } else berths=active.get(who);
        if(berths==null || !berths.ship.isAlive() || berths.ship.level()!=who.level()) return null;
        return berths;
    }
    public static Vec3 location(LivingEntity who) {
        var berths=find(who);
        if(berths==null) return null;
        var pos=berths.sleepers.get(who.getUUID());
        return pos==null?null:berths.ship.point(pos).add(0,.5625,0);
    }
    public static Direction direction(LivingEntity who) {
        var berths=find(who);
        if(berths==null) return null;
        var part=berths.ship.layout.at.get(berths.sleepers.get(who.getUUID()));
        if(part==null || !(part.state().getBlock() instanceof BedBlock)) return null;
        return part.rotate(Math.round(berths.ship.getYRot()/90f)).state().getValue(BedBlock.FACING);
    }
    void tick() {
        var iterator=sleepers.entrySet().iterator();
        while(iterator.hasNext()) {
            var entry=iterator.next();
            var sleeper=((ServerLevel)ship.level()).getPlayerByUUID(entry.getKey());
            if(!(sleeper instanceof ServerPlayer player) || !player.isAlive() || !player.isSleeping()
                    || player.level()!=ship.level() || active.get(player)!=this) {
                if(sleeper!=null && active.remove(sleeper,this) && !sleeper.isSleeping()) wake(sleeper,entry.getValue());
                iterator.remove();
                ship.sleepersChanged();
                continue;
            }
            if(ship.bilge.wet.containsKey(entry.getValue().above()) || direction(player)==null)
                player.stopSleepInBed(true,true);
            else carry(player,entry.getValue());
        }
    }
}
