package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.*;

public final class Berths {
    private record RespawnAnchor(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim,
                                 UUID shipId, BlockPos lastShipPos, BlockPos bedPos) {}
    private static final Map<UUID, RespawnAnchor> shipRespawns = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<UUID> pendingRespawns = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static void setup() {
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (alive) return;
            if (shipRespawns.containsKey(newPlayer.getUUID())) {
                pendingRespawns.add(newPlayer.getUUID());
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (pendingRespawns.isEmpty()) return;
            var it = pendingRespawns.iterator();
            while (it.hasNext()) {
                UUID uid = it.next();
                it.remove();
                ServerPlayer player = server.getPlayerList().getPlayer(uid);
                RespawnAnchor anchor = shipRespawns.get(uid);
                if (player == null || anchor == null) continue;
                ServerLevel targetLevel = server.getLevel(anchor.dim());
                if (targetLevel == null) continue;
                // Force-load the ship's chunk so the Ship entity is guaranteed loaded even 5,000 blocks from world spawn!
                targetLevel.getChunk(anchor.lastShipPos().getX() >> 4, anchor.lastShipPos().getZ() >> 4);
                Entity e = targetLevel.getEntity(anchor.shipId());
                if (e instanceof Ship ship && ship.isAlive() && !ship.parts.isEmpty()) {
                    // Respawn at the bed if intact, otherwise right behind the helm so destroyed ship beds still respawn aboard!
                    BlockPos target = ship.layout.at.containsKey(anchor.bedPos()) ? anchor.bedPos() : new BlockPos(0, 0, -1);
                    Vec3 dest = ship.point(target).add(0, 0.75, 0);
                    player.teleportTo(targetLevel, dest.x, dest.y, dest.z, java.util.Set.of(), ship.getYRot(), 0f, false);
                    player.setDeltaMovement(Vec3.ZERO);
                    player.resetFallDistance();
                    // Refresh anchor with latest ship position
                    shipRespawns.put(uid, new RespawnAnchor(anchor.dim(), anchor.shipId(), ship.blockPosition(), anchor.bedPos()));
                }
            }
        });
    }

    /** Keep saved ship respawn coordinates fresh as the ship sails across chunks. */
    static void trackShip(Ship ship) {
        if (shipRespawns.isEmpty() || ship.tickCount % 40 != 0) return;
        UUID sid = ship.getUUID();
        for (var entry : shipRespawns.entrySet()) {
            var a = entry.getValue();
            if (a.shipId().equals(sid) && !a.lastShipPos().equals(ship.blockPosition())) {
                entry.setValue(new RespawnAnchor(ship.level().dimension(), sid, ship.blockPosition(), a.bedPos()));
            }
        }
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
        // Always bind ship respawn point when using a bed aboard (persists even if the bed is later destroyed!)
        shipRespawns.put(player.getUUID(), new RespawnAnchor(world.dimension(), ship.getUUID(), ship.blockPosition(), p));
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
    // Vanilla wakes at an absolute position. Rejoin the same bunk in the
    // local hull frame, even when the displayed vessel trails the server.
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
