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
    private record RespawnAnchor(UUID shipId, BlockPos bedPos) {}
    private static final Map<UUID, RespawnAnchor> shipRespawns = new java.util.concurrent.ConcurrentHashMap<>();

    static void setup() {
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (alive) return;
            RespawnAnchor anchor = shipRespawns.get(newPlayer.getUUID());
            if (anchor == null) return;
            var srv = newPlayer.level();
            Entity e = srv.getEntity(anchor.shipId());
            if (!(e instanceof Ship ship) || !ship.isAlive() || ship.parts.isEmpty()) return;
            // Respawn at the bed if intact, otherwise right behind the helm so destroyed ship beds still respawn aboard!
            BlockPos target = ship.layout.at.containsKey(anchor.bedPos()) ? anchor.bedPos() : new BlockPos(0, 0, -1);
            Vec3 dest = ship.point(target).add(0, 0.65, 0);
            newPlayer.teleportTo(dest.x, dest.y, dest.z);
            newPlayer.setDeltaMovement(Vec3.ZERO);
            newPlayer.resetFallDistance();
        });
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
        shipRespawns.put(player.getUUID(), new RespawnAnchor(ship.getUUID(), p));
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
