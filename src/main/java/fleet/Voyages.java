package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

final class Voyages {
    static final String[] NAMES={"caravel","galleon","fluyt","brig","frigate","liner"};
    private static final int[] LENGTH={7,10,9,8,11,12};

    // Local +Z points forward. Raised stern galleries and stepped sails distinguish the silhouettes.
    static List<Part> model(int kind) {
        Map<BlockPos,BlockState> b=new LinkedHashMap<>();
        int l=LENGTH[kind], w=kind==1 || kind==5 || kind==2 ? 3 : 2;
        int decks=kind==5 ? 3 : kind==1 || kind==4 ? 2 : 1;
        Block trim=switch(kind) {
            case 0 -> Blocks.RED_TERRACOTTA;
            case 1 -> Blocks.YELLOW_TERRACOTTA;
            case 2 -> Blocks.CYAN_TERRACOTTA;
            case 3 -> Blocks.STRIPPED_BIRCH_WOOD;
            default -> Blocks.BLUE_TERRACOTTA;
        };
        for(int z=-l;z<=l;z++) {
            int radius=Math.max(0,Math.min(w,Math.min(l-z,l+z+1)));
            int deck=decks+(z< -l+3 ? (kind==1?3:1) : 0);
            for(int x=-radius;x<=radius;x++) {
                b.put(new BlockPos(x,deck,z),Blocks.SPRUCE_PLANKS.defaultBlockState());
                if (Math.abs(x)==radius || z==-l) {
                    for(int y=0;y<deck;y++)
                        b.put(new BlockPos(x,y,z),(y==0 ? Blocks.DARK_OAK_PLANKS :
                            z==-l && y==deck-1 ? Blocks.LIGHT_BLUE_STAINED_GLASS :
                            z%3==0 ? Blocks.POLISHED_BLACKSTONE : Blocks.STRIPPED_OAK_WOOD).defaultBlockState());
                    b.put(new BlockPos(x,deck+1,z),trim.defaultBlockState());
                    if (z< -l+3 && Math.abs(x)==radius && z!=-l) {
                        b.put(new BlockPos(x,deck-1,z), Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
                        b.put(new BlockPos(x,deck,z),Blocks.STRIPPED_BIRCH_WOOD.defaultBlockState());
                    }
                    Direction outward=z==-l ? Direction.NORTH : x<0 ? Direction.WEST : Direction.EAST;
                    if(z< -l+3) {
                        b.put(new BlockPos(x,deck-1,z),Fleet.gallery.defaultBlockState().setValue(Furniture.FACING,outward));
                        if(kind==1) b.put(new BlockPos(x,deck-2,z),Fleet.gallery.defaultBlockState().setValue(Furniture.FACING,outward));
                    }
                    if(z> -l+2 && z<l-2 && z%4==0)
                        b.put(new BlockPos(x,deck,z),Fleet.gallery.defaultBlockState().setValue(Furniture.FACING,outward));
                    b.put(new BlockPos(x,deck+1,z),Fleet.rail.defaultBlockState().setValue(Furniture.FACING,outward));
                    if(z==-l && Math.abs(x)==radius || z==l-2) {
                        b.put(new BlockPos(x,deck+1,z),Blocks.DARK_OAK_FENCE.defaultBlockState());
                        b.put(new BlockPos(x,deck+2,z),Blocks.LANTERN.defaultBlockState());
                    }
                    if(z!=-l && deck>=2) b.put(new BlockPos(x,1,z),trim.defaultBlockState());
                }
            }
        }
        int aft=decks+(kind==1?3:1);
        b.put(new BlockPos(0,aft+1,-l+1),Fleet.wheel.defaultBlockState());
        b.put(new BlockPos(1,aft+1,-l+1),Fleet.winch.defaultBlockState());
        for(int x=-w+1;x<w;x++) b.put(new BlockPos(x,aft-1,-l),
            Fleet.gallery.defaultBlockState());
        for(int i=1;i<=4;i++) b.put(new BlockPos(0,decks+1+i/3,l+i),
            Fleet.mast.defaultBlockState().setValue(Mast.AXIS,Direction.Axis.Z));
        int[] masts=kind==0 || kind==3 ? new int[]{-3,3}:new int[]{-l+4,0,l-4};
        for(int z:masts) {
            int h=decks+10+(z==0?4:z<0?0:1)+(kind==5?2:0);
            for(int y=decks+1;y<h;y++) b.put(new BlockPos(0,y,z),Fleet.mast.defaultBlockState());
            b.put(new BlockPos(0,h,z),Fleet.spire.defaultBlockState());
            for(int side:new int[]{-1,1}) for(int y=decks+1;y<h-2;y++) {
                int dx=Math.max(1,(h-y)*w/(h-decks));
                b.put(new BlockPos(side*dx,y,z),Fleet.shroud.defaultBlockState().setValue(Furniture.FACING,Direction.EAST));
            }
            int row=0;
            for(int y=h-1;y>=decks+5;y-=4) {
                int span=Math.min(w+1,2+row++);
                for(int x=-span-1;x<=span+1;x++) {
                    b.put(new BlockPos(x,y,z+1),Fleet.mast.defaultBlockState().setValue(Mast.AXIS,Direction.Axis.X));
                    if(Math.abs(x)>span) continue;
                    for(int dy=1;dy<=3;dy++) {
                        var cloth=Fleet.sail.defaultBlockState().setValue(Sail.TOP,dy==1).setValue(Sail.BOTTOM,dy==3);
                        b.put(new BlockPos(x,y-dy,z+1),cloth);
                    }
                }
            }
        }
        return b.entrySet().stream().map(e->new Part(e.getKey(),e.getValue())).toList();
    }

    static void trySpawn(ServerLevel level,BlockPos near) {
        if(Math.abs(near.getY()-level.getSeaLevel())>45 ||
            !level.getEntitiesOfClass(Ship.class,new AABB(near).inflate(110),s->s.voyage>=0).isEmpty()) return;
        var random=level.getRandom();
        for(int n=0;n<6;n++) {
            double a=random.nextDouble()*2*Math.PI;
            var p=new BlockPos(near.getX()+(int)(Math.cos(a)*57),level.getSeaLevel(),near.getZ()+(int)(Math.sin(a)*57));
            if(!level.isLoaded(p) || !level.getBlockState(p.below()).is(Blocks.WATER)) continue;
            int kind=random.nextInt(6);
            float yaw=random.nextInt(4)*90;
            if(!navigable(level,p.getCenter(),yaw,kind)) continue;
            Ship s=new Ship(Fleet.ship,level);
            s.setVoyage(kind);
            s.setPos(p.getX()+0.5,p.getY()-0.45,p.getZ()+0.5);
            s.setYRot(yaw);
            s.setCustomName(Component.translatable("fleet."+NAMES[kind]));
            level.addFreshEntity(s);
            return;
        }
    }

    static Ship spawnCaravan(ServerLevel level, BlockPos from, BlockPos to, Economy.Route route) {
        int kind = 2; // Fluyt merchant vessel
        float heading = (float) Math.toDegrees(Math.atan2(-(to.getX() - from.getX()), to.getZ() - from.getZ()));
        for (int dist : new int[]{28, 36, 44}) {
            for (int deg = 0; deg < 360; deg += 45) {
                double rad = Math.toRadians(heading + deg);
                var p = new BlockPos(from.getX() + (int) (-Math.sin(rad) * dist), level.getSeaLevel(),
                    from.getZ() + (int) (Math.cos(rad) * dist));
                if (!level.isLoaded(p) || !level.getBlockState(p.below()).is(Blocks.WATER)) continue;
                if (!navigable(level, p.getCenter(), heading, kind)) continue;
                Ship s = new Ship(Fleet.ship, level);
                s.setVoyage(kind);
                s.caravanId = route.id;
                s.caravanDest = to;
                s.setPos(p.getX() + 0.5, p.getY() - 0.45, p.getZ() + 0.5);
                s.setYRot(heading);
                s.setCustomName(Component.translatable("fleet.caravanName",
                    Component.translatable("fleet.good" + route.good)));
                level.addFreshEntity(s);
                return s;
            }
        }
        return null;
    }

    static boolean navigable(ServerLevel world,Vec3 at,float yaw,int kind) {
        for(int z=-LENGTH[kind];z<=LENGTH[kind]+4;z+=2) for(int x=-3;x<=3;x+=3) {
            Vec3 v=at.add(new Vec3(x,0,z).yRot((float)-Math.toRadians(yaw)));
            var p=BlockPos.containing(v.x,world.getSeaLevel(),v.z);
            if(!world.isLoaded(p) || !world.getWorldBorder().isWithinBounds(p) ||
                !world.getBlockState(p.below()).is(Blocks.WATER) || !world.getBlockState(p).isAir()
                || !world.getBlockState(p.above(2)).isAir()) return false;
        }
        return true;
    }

    static void advance(Ship ship,ServerLevel world) {
        if(!ship.caravanId.isEmpty() && ship.caravanDest!=null) {
            double distSq = ship.position().distanceToSqr(ship.caravanDest.getCenter());
            if(distSq <= 32 * 32) {
                var eco = Economy.get(world);
                eco.routes.stream().filter(r -> ship.caravanId.equals(r.id)).findFirst()
                    .ifPresent(r -> eco.completeCaravan(world, r));
                ship.discard();
                return;
            }
        }
        if(ship.tickCount%200==0 && world.getNearestPlayer(ship,124)==null) { ship.discard(); return; }
        float yaw=ship.getYRot();
        Vec3 forward=new Vec3(0,0,1).yRot((float)-Math.toRadians(yaw));
        var sea=new SeaState(world.getGameTime(),ship.wind(),ship.weather());
        var pos=ship.position();
        var bow=forward.scale(LENGTH[ship.voyage]*.64);
        var beam=new Vec3(forward.z*2,0,-forward.x*2);
        double front=sea.height(pos.x+bow.x,pos.z+bow.z),back=sea.height(pos.x-bow.x,pos.z-bow.z);
        double port=sea.height(pos.x+beam.x,pos.z+beam.z),starboard=sea.height(pos.x-beam.x,pos.z-beam.z);
        double rise=((front+back+port+starboard)/4-ship.voyageHeave)*.13;
        ship.voyageHeave+=rise;
        ship.setPos(pos.add(0,rise,0));
        ship.attitude((float)Math.clamp(ship.roll()*.86+.14*(port-starboard)/4,-.17,.17),
                (float)Math.clamp(ship.pitch()*.86+.14*(front-back)/(2*bow.length()),-.17,.17));
        if(ship.tickCount%10==0) {
            boolean open=navigable(world,ship.position().add(forward.scale(4)),yaw,ship.voyage);
            ship.turning=!open;
            if (!open && ++ship.stuck>100) { ship.discard(); return; }
            if(open) ship.stuck=0;
        }
        var wind=ship.wind();
        if(ship.turning) {
            ship.setDeltaMovement(Vec3.ZERO);
            ship.setYRot(yaw+1.5f);
            return;
        }
        // Caravans steer toward their destination port; ambient vessels avoid headwinds.
        if(!ship.caravanId.isEmpty() && ship.caravanDest!=null) {
            float targetYaw = (float) Math.toDegrees(Math.atan2(-(ship.caravanDest.getX() - pos.x), ship.caravanDest.getZ() - pos.z));
            float diff = net.minecraft.util.Mth.wrapDegrees(targetYaw - yaw);
            ship.setYRot(yaw + Math.clamp(diff, -2.0f, 2.0f));
        } else {
            var offWind=wind.relative(yaw+180d);
            if(Math.abs(offWind)>115) ship.setYRot(yaw+Math.copySign(1.25f,(float)offWind));
        }
        int yard=wind.bestYard(ship.bearing());
        ship.trim(4,yard);
        double goal=wind.speedPerTick(ship.bearing(),yard,ship.area(ship.drop()),ship.mass());
        double speed=ship.getDeltaMovement().horizontalDistance();
        speed+=(goal*sea.resistance(pos,Math.toRadians(yaw))-speed)*Sailing.response(ship.mass(),3);
        var movement=forward.scale(speed);
        ship.setDeltaMovement(movement);
        ship.setPos(ship.position().add(movement));
    }
}



