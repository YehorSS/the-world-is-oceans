package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

final class Mooring {
    private record End(ServerLevel world,BlockPos pos,long expires) {}
    private static final Map<ServerPlayer,End> pending=new WeakHashMap<>();
    private final Ship ship;
    BlockPos anchor,hawse,bollard,shore;
    Vec3 iron;
    double rope,chain;
    boolean paid,grounded,raising;
    Mooring(Ship ship) { this.ship=ship; }
    boolean active() { return anchor!=null || shore!=null; }
    static void select(ServerPlayer player,BlockPos pos) {
        if(!player.mayInteract(player.level(),pos)) return;
        pending.put(player,new End(player.level(),pos.immutable(),player.level().getGameTime()+1200));
        player.sendSystemMessage(Component.translatable("fleet.selectPost"));
    }
    void toggleRope(ServerPlayer player,BlockPos post) {
        if(shore!=null) {
            if(post.equals(bollard)) {
                if(paid) player.getInventory().placeItemBackInInventory(new ItemStack(Items.LEAD));
                clearRope();
                player.sendSystemMessage(Component.translatable("fleet.castoff"));
            }
            return;
        }
        var end=pending.get(player);
        var world=player.level();
        var item=player.getMainHandItem();
        if(end==null || end.world!=world || end.expires<world.getGameTime() || !item.is(Items.LEAD) ||
                !world.isLoaded(end.pos) || !player.mayInteract(world,end.pos) || !world.getBlockState(end.pos).is(Fleet.bollard)
                || !end.pos.closerToCenterThan(ship.point(post),24)) {
            Helm.fail(player,"ropeHelp"); return;
        }
        pending.remove(player);
        paid=!player.hasInfiniteMaterials();
        item.consume(1,player);
        shore=end.pos; bollard=post;
        ship.stop();
        rope=ship.point(post).distanceTo(shore.getCenter())+.45;
        ship.linesChanged();
        player.sendSystemMessage(Component.translatable("fleet.tiedUp"));
    }
    private void clearRope() {
        shore=null; bollard=null; paid=false; rope=0;
        ship.linesChanged();
    }
    void toggleAnchor(ServerPlayer player,BlockPos p) {
        if(anchor!=null) {
            if(!p.equals(anchor)) { Helm.fail(player,"tied"); return; }
            raising=!raising; grounded=false;
            player.sendSystemMessage(Component.translatable(raising?"fleet.weigh":"fleet.dropAnchor"));
            ship.linesChanged();
            return;
        }
        var world=player.level();
        for(int r=1;r<=4;r++) for(var dir:Direction.Plane.HORIZONTAL) {
            BlockPos exit=p.relative(dir,r);
            boolean obstructed=false;
            for(int y=ship.layout.bottom;y<=exit.getY();y++)
                if(ship.layout.at.containsKey(new BlockPos(exit.getX(),y,exit.getZ()))) {obstructed=true;break;}
            if(obstructed) continue;
            Vec3 from=ship.point(exit).add(0,.5,0);
            BlockPos down=BlockPos.containing(from);
            if(!world.isLoaded(down)) continue;
            while(down.getY()>world.getMinY() && world.getBlockState(down).isAir()) down=down.below();
            if(!world.getFluidState(down).is(FluidTags.WATER)) continue;
            anchor=p; hawse=exit; iron=from;
            ship.stop();
            chain=0; grounded=false; raising=false;
            ship.linesChanged();
            player.sendSystemMessage(Component.translatable("fleet.dropAnchor"));
            return;
        }
        Helm.fail(player,"edge");
    }

    void tick(ServerLevel world) {
        if(shore!=null && world.isLoaded(shore) && !world.getBlockState(shore).is(Fleet.bollard)) {
            if(paid) Block.popResource(world,shore,new ItemStack(Items.LEAD));
            clearRope();
        }
        if(anchor==null) return;
        var start=ship.point(hawse).add(0,.5,0);
        if(grounded && world.isLoaded(BlockPos.containing(iron.add(0,-.1,0))) &&
                world.getBlockState(BlockPos.containing(iron.add(0,-.1,0))).getCollisionShape(world,BlockPos.containing(iron.add(0,-.1,0))).isEmpty())
            grounded=false;
        if(grounded) return;
        if(raising) {
            var delta=start.subtract(iron);
            if(delta.length()<.48) { anchor=null; hawse=null; iron=null; chain=0; raising=false; }
            else iron=iron.add(delta.normalize().scale(.45));
        } else {
            var next=new Vec3(start.x,iron.y-.36,start.z);
            var p=BlockPos.containing(next);
            if(next.y<=world.getMinY() || start.y-next.y>128 || !world.isLoaded(p)) raising=true;
            else {
                var shape=world.getBlockState(p).getCollisionShape(world,p);
                if(!shape.isEmpty() && next.y<=p.getY()+shape.max(Direction.Axis.Y)) {
                    iron=new Vec3(start.x,p.getY()+shape.max(Direction.Axis.Y)+.02,start.z);
                    grounded=true;
                    chain=Math.max(.65,start.y-iron.y+.12);
                } else iron=next;
            }
        }
        ship.linesChanged();
    }
    private boolean fits(Vec3 origin,float angle,BlockPos local,Vec3 fixed,double length) {
        Vec3 now=ship.point(local).add(0,.5,0);
        Vec3 next=new HullFrame(origin,angle,ship.roll(),ship.pitch()).point(local).add(0,.5,0);
        return next.distanceToSqr(fixed)<=Math.max(length*length,now.distanceToSqr(fixed)+1e-8);
    }
    boolean permits(Vec3 origin,float angle) {
        return (!grounded || fits(origin,angle,hawse,iron,chain)) &&
                (shore==null || fits(origin,angle,bollard,shore.getCenter(),rope));
    }
    Vec3 restrain(Vec3 velocity) {
        if(!grounded && shore==null) return velocity;
        if(grounded) velocity=velocity.scale(.72);
        if(permits(ship.position().add(velocity),ship.getYRot())) return velocity;
        double low=0,high=1;
        for(int i=0;i<12;i++) {
            double mid=(low+high)*.5;
            if(permits(ship.position().add(velocity.scale(mid)),ship.getYRot())) low=mid;
            else high=mid;
        }
        return velocity.scale(low);
    }
    CompoundTag snapshot() {
        var tag=new CompoundTag();
        if(anchor!=null) {
            tag.putInt("anchor",HullData.pack(anchor));
            tag.putInt("exit",HullData.pack(hawse));
            tag.putDouble("x",iron.x); tag.putDouble("y",iron.y); tag.putDouble("z",iron.z);
            tag.putBoolean("grounded",grounded); tag.putBoolean("raising",raising);
            tag.putDouble("chain",chain);
        }
        if(shore!=null) {
            tag.putInt("post",HullData.pack(bollard)); tag.putLong("shore",shore.asLong());
            tag.putDouble("rope",rope); tag.putBoolean("paid",paid);
        }
        return tag;
    }
    void read(CompoundTag tag) {
        anchor=hawse=shore=bollard=null; iron=null;
        grounded=raising=paid=false;
        if(tag.contains("anchor")) {
            anchor=HullData.unpack(tag.getIntOr("anchor",0)); hawse=HullData.unpack(tag.getIntOr("exit",0));
            iron=new Vec3(tag.getDoubleOr("x",0),tag.getDoubleOr("y",0),tag.getDoubleOr("z",0));
            grounded=tag.getBooleanOr("grounded",false); raising=tag.getBooleanOr("raising",false);
            chain=tag.getDoubleOr("chain",0);
        }
        if(tag.contains("shore")) {
            bollard=HullData.unpack(tag.getIntOr("post",0)); shore=BlockPos.of(tag.getLongOr("shore",0));
            rope=tag.getDoubleOr("rope",0); paid=tag.getBooleanOr("paid",false);
        }
    }
}
