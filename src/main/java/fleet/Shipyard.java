package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.AABB;

final class Shipyard {
    static List<Part> design(int size) {
        var hull = new ArrayList<Part>();
        int half = size+1;
        for (int z=-half;z<=half;z++) {
            int width = (size==3 ? 2 : 1) - (Math.abs(z)==half ? 1 : 0);
            for (int x=-width;x<=width;x++) {
                hull.add(new Part(new BlockPos(x,-1,z), Blocks.SPRUCE_PLANKS.defaultBlockState()));
                if (size>1 && Math.abs(x)==width && Math.abs(z)>1)
                    hull.add(new Part(new BlockPos(x,0,z),Blocks.DARK_OAK_PLANKS.defaultBlockState()));
            }
        }
        hull.add(new Part(BlockPos.ZERO,Fleet.wheel.defaultBlockState()));
        if (size>1) {
            hull.add(new Part(new BlockPos(1,0,0),Fleet.winch.defaultBlockState()));
            int height = size+3;
            for (int y=0;y<=height;y++)
                hull.add(new Part(new BlockPos(0,y,1),Fleet.mast.defaultBlockState()));
            hull.add(new Part(new BlockPos(0,height+1,1),Fleet.spire.defaultBlockState()));
            for (int x=1-size;x<size;x++) {
                hull.add(new Part(new BlockPos(x,height,2), Fleet.mast.defaultBlockState().setValue(Mast.AXIS,Direction.Axis.X)));
                for (int y=2;y<height;y++) hull.add(new Part(new BlockPos(x,y,2),
                    Fleet.sail.defaultBlockState().setValue(Sail.TOP,y==height-1).setValue(Sail.BOTTOM,y==2)));
            }
        }
        return hull;
    }

    static Ship prepare(ServerPlayer player, BlockPos desk, int size) {
        var world = player.level();
        int y = desk.getY()-1;
        for (int r=8;r<=20;r+=2) for (int i=0;i<16;i++) {
            double angle = i*Math.PI/8;
            var center = new BlockPos(desk.getX()+(int)Math.round(r*Math.sin(angle)),y,
                desk.getZ()+(int)Math.round(r*Math.cos(angle)));
            int width = size==3 ? 2 : 1;
            var low = center.offset(-width,0,-size-1);
            var high = center.offset(width,size==1 ? 2 : size+5,size+1);
            if (!world.isLoaded(low) || !world.isLoaded(high) || !world.getWorldBorder().isWithinBounds(low)
                || !world.getWorldBorder().isWithinBounds(high)) continue;
            boolean ok = true;
            for (var p : BlockPos.betweenClosed(low,high)) {
                if (!world.getBlockState(p).isAir() || (p.getY()==y && !world.getBlockState(p.below()).is(Blocks.WATER))) {
                    ok = false; break;
                }
            }
            if (!ok || !world.getEntitiesOfClass(Ship.class,new AABB(center).inflate(9)).isEmpty()) continue;
            Ship ship = new Ship(Fleet.ship,world);
            ship.owner = player.getStringUUID();
            ship.registered = true;
            ship.setHull(design(size));
            ship.setPos(center.getX()+0.5,y+1,center.getZ()+0.5);
            return ship;
        }
        return null;
    }
}

