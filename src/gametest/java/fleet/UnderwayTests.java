package fleet;

import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;

public class UnderwayTests {
    private static Ship reload(Ship from) {
        var out=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,from.registryAccess());
        from.addAdditionalSaveData(out);
        var copy=new Ship(Fleet.ship,from.level());
        copy.readAdditionalSaveData(TagValueInput.create(ProblemReporter.DISCARDING,from.registryAccess(),out.buildResult()));
        copy.snapTo(from.position(),from.getYRot(),0);
        return copy;
    }
    private static void fill(ServerLevel world,BlockPos low,BlockPos high,Block block) {
        for(var p:BlockPos.betweenClosed(low,high)) world.setBlock(p,block.defaultBlockState(),2|Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
    }
    @GameTest public void fullHull(GameTestHelper t) {
        var world=t.getLevel();
        var ship=new Ship(Fleet.ship,world);
        var pieces=new ArrayList<Part>();
        for(int x=-32;x<32;x++) for(int z=-32;z<32;z++) pieces.add(new Part(new BlockPos(x,0,z),
                (x==0 && z==0?Fleet.wheel:Blocks.SPRUCE_PLANKS).defaultBlockState()));
        ship.setHull(pieces);
        if(!pieces.equals(ship.parts) || reload(ship).parts.size()!=4096) throw new AssertionError("4096 round trip");
        var pos=t.absolutePos(new BlockPos(2,69,2));
        ship.setPos(pos.getCenter());
        ship.setYRot(47);
        var p=new BlockPos(-32,0,-32);
        var collision=new ArrayList<net.minecraft.world.phys.shapes.VoxelShape>();
        ship.addDeckShapes(AABB.ofSize(ship.point(p).add(0,.95,0),.2,.3,.2),collision);
        if(collision.isEmpty()) throw new AssertionError("far corner collision");
        if(!HullData.fits(new BlockPos(-HullData.RADIUS,-HullData.DOWN,HullData.RADIUS)) || HullData.fits(new BlockPos(0,HullData.UP+1,0))) throw new AssertionError("limits");
        t.succeed();
    }
    @GameTest public void cargoVoyage(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,44,3));
        fill(w,o.offset(-2,-1,-2),o.offset(2,-1,2),Blocks.WATER);
        fill(w,o.offset(-2,0,-2),o.offset(2,0,2),Blocks.OAK_PLANKS);
        var chest=o.offset(-1,1,1);
        var furnace=o.offset(1,1,1);
        var barrel=o.offset(0,1,-1);
        w.setBlock(o,Fleet.wheel.defaultBlockState(),2);
        w.setBlock(chest,Blocks.CHEST.defaultBlockState(),2);
        w.setBlock(barrel,Blocks.BARREL.defaultBlockState(),2);
        w.setBlock(furnace,Blocks.FURNACE.defaultBlockState(),2);
        ((Container)w.getBlockEntity(chest)).setItem(10,new ItemStack(Items.DIAMOND,29));
        ((Container)w.getBlockEntity(barrel)).setItem(7,new ItemStack(Items.APPLE,8));
        ((Container)w.getBlockEntity(furnace)).setItem(0,new ItemStack(Items.IRON_ORE,1));
        ((Container)w.getBlockEntity(furnace)).setItem(1,new ItemStack(Items.COAL,2));
        var player=t.makeMockServerPlayerInLevel();
        player.setYRot(0);
        player.setPos(o.getCenter().add(0,.5,0));
        Helm.launch(w,player,o);
        if(!(player.getVehicle() instanceof Ship ship)) throw new AssertionError("cargo launch");
        player.stopRiding();
        if(!w.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new AABB(o).inflate(4)).isEmpty())
            throw new AssertionError("cargo dropped during assembly");
        for(int i=0;i<80;i++) ship.cargo.tick(w);
        var second=reload(ship);
        ship.discard();
        w.addFreshEntity(second);
        for(int i=0;i<130;i++) second.cargo.tick(w);
        if(!second.cargo.boxes.get(furnace.subtract(o)).getItem(2).is(Items.IRON_INGOT))
            throw new AssertionError("cooking progress lost");
        second.setYRot(90);
        if(second.dock(w,player)!=InteractionResult.SUCCESS) throw new AssertionError("return to berth");
        for(var p:List.of(chest,barrel,furnace)) {
            var target=o.offset(p.subtract(o).rotate(Rotation.CLOCKWISE_90));
            var inventory=(Container)w.getBlockEntity(target);
            int count=p==chest?inventory.countItem(Items.DIAMOND):p==furnace?inventory.countItem(Items.IRON_INGOT):inventory.countItem(Items.APPLE);
            if(count!=(p==chest?29:p==furnace?1:8)) throw new AssertionError("inventory "+target);
        }
        t.succeed();
    }
    @GameTest public void compartments(GameTestHelper t) {
        var ship=new Ship(Fleet.ship,t.getLevel());
        var hull=new ArrayList<Part>();
        for(var p:BlockPos.betweenClosed(-2,0,-1,2,3,1)) {
            if(Math.abs(p.getX())==1 && p.getZ()==0 && (p.getY()==1 || p.getY()==2)) continue;
            hull.add(new Part(p.immutable(),Blocks.OAK_PLANKS.defaultBlockState()));
        }
        ship.setHull(hull);
        if(ship.bilge.tanks.size()!=2) throw new AssertionError("partition");
        ship.setPos(t.absolutePos(new BlockPos(2,55,2)).getCenter());
        var sailor=t.makeMockServerPlayerInLevel();
        sailor.setPos(ship.point(new BlockPos(-1,1,0)));
        if(ShipFluid.height(sailor)!=0) throw new AssertionError("dry hold");
        var port=new BlockPos(-2,1,0); var starboard=new BlockPos(2,1,0);
        ship.bilge.puncture(port);
        for(int i=0;i<45;i++) ship.bilge.tick(p->3,0,0);
        if(ship.bilge.amounts[ship.bilge.tank(port)]<=1 || ship.bilge.amounts[ship.bilge.tank(starboard)]!=0 ||
                !ship.bilge.wet.containsKey(new BlockPos(-1,2,0))) throw new AssertionError("rising water");
        if(!(ShipFluid.height(sailor)>1)) throw new AssertionError("wet feet");
        sailor.setPos(ship.point(new BlockPos(1,1,0)));
        if(ShipFluid.height(sailor)!=0) throw new AssertionError("leaking partition");
        ship.bilge.puncture(starboard);
        for(int i=0;i<8;i++) ship.bilge.tick(p->2,0,0);
        var saved=reload(ship);
        if(!Arrays.equals(saved.bilge.amounts,ship.bilge.amounts) || saved.bilge.holes.size()!=2)
            throw new AssertionError("water persistence");
        saved.bilge.repair(port); saved.bilge.bail(saved.bilge.tank(port),2);
        if(saved.bilge.holes.size()!=1 || saved.bilge.water<=0 || saved.bilge.water>=1)
            throw new AssertionError("independent pumping");
        t.succeed();
    }
    private static List<Part> rigged() {
        var hull=Shipyard.design(1);
        for(int y=0;y<4;y++) hull.add(new Part(new BlockPos(0,y,1),Fleet.mast.defaultBlockState()));
        for(int y=2;y<4;y++) for(int x=-1;x<=1;x++)
            hull.add(new Part(new BlockPos(x,y,2),Fleet.sail.defaultBlockState()));
        return hull;
    }
    @GameTest public void windAndTacks(GameTestHelper t) {
        var wind=new Sailing.Wind(180,80);
        double down=wind.speedPerTick(180,0,20,40);
        double beam=wind.speedPerTick(90,45,20,40);
        double close=wind.speedPerTick(60,60,20,40);
        if(!(down>beam && beam>close && close>0) || wind.speedPerTick(90,-45,20,40)!=0 ||
                wind.speedPerTick(90,0,20,40)!=0 || wind.speedPerTick(0,75,20,40)!=0 ||
                wind.speedPerTick(180,0,0,40)!=0 || new Sailing.Wind(180,0).speedPerTick(180,0,20,40)!=0)
            throw new AssertionError("wind polar");
        for(int side:new int[]{-1,1}) {
            int heading=wind.tack(side);
            if(wind.drive(heading,wind.bestYard(heading))<=0 || Math.cos(Math.toRadians(heading))<=0)
                throw new AssertionError("cannot tack toward north");
        }
        if(wind.bestYard(90)!=45 || wind.bestYard(270)!=-45 || new Sailing.Wind(2,80).relative(358)!=4 ||
                Sailing.sample(1200,1).speed()<=Sailing.sample(1200,0).speed() ||
                Sailing.sample(2400,0).to()==Sailing.sample(0,0).to()) throw new AssertionError("wind change");
        t.succeed();
    }

    record Trial(double initial,double finalSpeed,double mass) {}
    record Motion(double heave,double roll,double pitch) {}
    private static Motion motion(ServerLevel world,BlockPos o,double weather) {
        var ship=new Ship(Fleet.ship,world);
        ship.setHull(Shipyard.design(2));
        ship.setPos(o.getCenter());
        double low=1e9,high=-1e9,left=1,right=-1,fore=1,aft=-1;
        for(int tick=0;tick<380;tick++) {
            ship.simulate(Input.EMPTY,new SeaState(tick,Sailing.sample(tick,weather),weather));
            if(tick<80) continue;
            low=Math.min(low,ship.getY()); high=Math.max(high,ship.getY());
            left=Math.min(left,ship.roll()); right=Math.max(right,ship.roll());
            fore=Math.min(fore,ship.pitch()); aft=Math.max(aft,ship.pitch());
            if(ship.getDeltaMovement().horizontalDistance()>.0001) throw new AssertionError("free engine");
        }
        return new Motion(high-low,right-left,aft-fore);
    }
    @GameTest public void seaKeeping(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,124,3));
        fill(w,o.offset(-6,-6,-6),o.offset(6,-1,6),Blocks.WATER);
        var clear=motion(w,o,0);
        var storm=motion(w,o,1);
        System.out.println("Sea keeping: clear "+clear+" thunder "+storm);
        if(clear.heave<.07 || clear.roll<.012 || clear.pitch<.012 || storm.heave<clear.heave*1.35 ||
                storm.roll<clear.roll || storm.pitch<clear.pitch) throw new AssertionError("wave response");
        var sea=new SeaState(77,new Sailing.Wind(140,90),.7);
        double variability=0;
        for(int i=1;i<100;i++) variability=Math.max(variability,Math.abs(sea.resistance(new Vec3(i,0,i),0)-1));
        if(variability<.1) throw new AssertionError("no wave drag");
        t.succeed();
    }
    @GameTest public void tiltedHull(GameTestHelper t) {
        var ship=new Ship(Fleet.ship,t.getLevel());
        ship.setHull(Shipyard.design(2));
        ship.setPos(t.absolutePos(new BlockPos(3,135,3)).getCenter());
        ship.setYRot(127);
        ship.attitude(.13f,-.15f);
        var mast=new BlockPos(0,5,2);
        var root=new BlockPos(0,0,2);
        var pos=ship.point(mast);
        if(Math.abs(pos.distanceTo(ship.point(root))-5)>.00001 || pos.subtract(ship.point(root)).horizontalDistance()<.7 ||
            ship.frame().local(pos).distanceTo(new Vec3(0,5,2))>.00001) throw new AssertionError("rigid mast");
        var eye=ship.frame().world(0,5.5,-1);
        var hit=ship.layout.ray(ship,eye,ship.frame().world(0,5.5,2.3));
        if(hit==null || !hit.part().pos().equals(mast)) throw new AssertionError("tilted ray "+hit);
        var saved=reload(ship);
        if(saved.point(mast).distanceTo(pos)>.00001) throw new AssertionError("tilt persistence");
        t.succeed();
    }
    private static Trial trial(ServerLevel world,BlockPos origin,int panels,int quarters,boolean ballast,boolean load) {
        var ship=new Ship(Fleet.ship,world);
        var hull=new ArrayList<Part>();
        for(int x=-3;x<=3;x++) for(int z=-4;z<=4;z++)
            hull.add(new Part(new BlockPos(x,-1,z),Blocks.SPRUCE_PLANKS.defaultBlockState()));
        hull.add(new Part(BlockPos.ZERO,Fleet.wheel.defaultBlockState()));
        for(int y=0;y<=6;y++) hull.add(new Part(new BlockPos(0,y,2),Fleet.mast.defaultBlockState()));
        for(int n=0;n<panels;n++)
            hull.add(new Part(new BlockPos(n%5-2,6-n/5,3),Fleet.sail.defaultBlockState()));
        if(ballast) for(int x:new int[]{-1,1}) for(int z:new int[]{-1,1})
            hull.add(new Part(new BlockPos(x,0,z),Blocks.IRON_BLOCK.defaultBlockState()));
        var barrel=new Part(BlockPos.ZERO.north(2),Blocks.BARREL.defaultBlockState());
        hull.add(barrel);
        ship.setHull(hull);
        var box=ship.cargo.create(barrel);
        if(load) for(int i=0;i<4;i++) box.setItem(i,new ItemStack(Items.IRON_BLOCK,64));
        ship.setPos(origin.getCenter());
        ship.trim(quarters,0);
        for(int i=0;i<16;i++) ship.tick();
        double initial=ship.getDeltaMovement().horizontalDistance()*Sailing.KNOTS;
        for(int i=16;i<180;i++) ship.tick();
        double speed=ship.getDeltaMovement().horizontalDistance()*Sailing.KNOTS;
        if(ship.holding() || ship.getFirstPassenger()!=null || ship.area(ship.drop())!=panels*quarters/4d)
            throw new AssertionError("rig in trial");
        System.out.printf(Locale.ROOT,"Sea trial: wind %.1f m/s, %.1f m2, %.2f t, after 16 ticks %.3f kn, 180 ticks %.3f kn%n",
            ship.wind().speed(),ship.area(ship.drop()),ship.mass(),initial,speed);
        return new Trial(initial,speed,ship.mass());
    }
    @GameTest public void sailAreaAndDisplacement(GameTestHelper t) {
        var world=t.getLevel();
        var o=t.absolutePos(new BlockPos(2,175,2));
        for (int x = -16; x <= 16; x += 16) for (int z = -16; z <= 144; z += 16) world.getChunkAt(o.offset(x, 0, z));
        fill(world,o.offset(-5,-3,-5),o.offset(5,-1,132),Blocks.WATER);
        fill(world,o.offset(-5,0,-5),o.offset(5,7,132),Blocks.AIR);
        var small=trial(world,o,5,4,false,false);
        var full=trial(world,o,20,4,false,false);
        var reefed=trial(world,o,20,1,false,false);
        var iron=trial(world,o,20,4,true,false);
        var cargo=trial(world,o,20,4,false,true);
        for(var slower:List.of(small,reefed,iron,cargo)) {
            if(!(slower.initial>0 && slower.initial<full.initial && slower.finalSpeed<full.finalSpeed))
                throw new AssertionError("sailing speed "+slower+" vs "+full);
        }
        if(Math.abs(iron.mass-full.mass-14)>.01 || Math.abs(cargo.mass-iron.mass)>.01)
            throw new AssertionError("ballast mass");
        t.succeed();
    }
    @GameTest public void windOnly(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,111,3));
        fill(w,o.offset(-6,-4,-7),o.offset(6,-1,18),Blocks.WATER);
        var ship=new Ship(Fleet.ship,w);
        ship.setPos(o.getCenter());
        ship.sailors=3;
        ship.setHull(rigged());
        ship.course(180);
        for(int i=0;i<12;i++) ship.tick();
        if(ship.getDeltaMovement().horizontalDistance()>0) throw new AssertionError("course is not a motor");
        ship.setYRot(180);
        ship.course(0);
        ship.trim(4,60);
        for(int i=0;i<12;i++) ship.tick();
        if(ship.getDeltaMovement().horizontalDistance()>0) throw new AssertionError("direct headwind");
        ship.setYRot(0);
        ship.course(-1);
        ship.trim(4,0);
        for(int i=0;i<20;i++) ship.tick();
        double run=ship.getDeltaMovement().horizontalDistance();
        ship.trim(0,0); ship.tick();
        double coast=ship.getDeltaMovement().horizontalDistance();
        if(!(run>coast && coast>0)) throw new AssertionError("inertia");
        ship.setHull(Shipyard.design(1));
        for(int i=0;i<100;i++) ship.tick();
        if(ship.getDeltaMovement().horizontalDistance()>.001) throw new AssertionError("crew propelled bare raft");
        t.succeed();
    }
    @GameTest public void editAtSea(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,62,3));
        fill(w,o.offset(-5,-4,-5),o.offset(5,-1,12),Blocks.WATER);
        var p=t.makeMockServerPlayerInLevel();
        var ship=new Ship(Fleet.ship,w);
        ship.owner=p.getStringUUID();
        ship.setHull(rigged());
        ship.setPos(o.getCenter());
        w.addFreshEntity(ship);
        ship.course(180); ship.trim(3,0);
        var station=new BlockPos(-1,0,-1);
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.setPos(ship.point(station));
        for(int i=0;i<14;i++) ship.tick();
        var spot=station.south(2);
        var deck=spot.below();
        p.setYRot(0); p.setXRot(39);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.BARREL));
        var hit=DeckActions.aim(p);
        if(hit==null || !hit.part().pos().equals(deck)) throw new AssertionError("moving ray "+hit);
        DeckActions.interact(p,hit,false);
        var box=ship.cargo.boxes.get(spot);
        if(box==null || !p.getMainHandItem().isEmpty()) throw new AssertionError("place barrel "+ship.cargo.boxes.keySet()
            +" hand="+p.getMainHandItem()+" dir="+hit.local().getDirection()+" clear="+DeckActions.clear(ship,spot)
            +" editable="+Helm.editable(w,p,BlockPos.containing(ship.point(spot)))+" creative="+p.isCreative()
            +" allowed="+Part.allowed(Blocks.BARREL.defaultBlockState()));
        box.setItem(0,new ItemStack(Items.DIAMOND));
        for(int i=0;i<6;i++) ship.tick();
        p.setXRot(29);
        hit=DeckActions.aim(p);
        if(hit==null || !hit.part().pos().equals(spot)) throw new AssertionError("locate barrel");
        DeckActions.interact(p,hit,true);
        if(!ship.layout.at.containsKey(spot) || box.isEmpty()) throw new AssertionError("removed full barrel");
        box.clearContent();
        DeckActions.interact(p,hit,true);
        if(ship.layout.at.containsKey(spot) || ship.cargo.boxes.containsKey(spot) ||
            p.getInventory().countItem(Items.BARREL)!=1 || ship.drop()!=3 || !ship.holding()) throw new AssertionError("remove barrel "
                +ship.layout.at.get(spot)+" cargo="+ship.cargo.boxes.keySet()+" returned="+p.getInventory().countItem(Items.BARREL)
                +" sail="+ship.drop()+" locked="+box.isLocked()+" empty="+box.isEmpty()
                +" hand="+p.getMainHandItem()+" tool="+p.hasCorrectToolForDrops(Blocks.BARREL.defaultBlockState()));
        ship.discard();t.succeed();
    }
    @GameTest public void courseAndDeck(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,22,3));
        fill(w,o.offset(-5,-4,-5),o.offset(5,-1,20),Blocks.WATER);
        var p=t.makeMockServerPlayerInLevel();
        var ship=new Ship(Fleet.ship,w);
        ship.owner=p.getStringUUID();
        ship.setHull(rigged());
        ship.setPos(o.getCenter());
        w.addFreshEntity(ship);
        p.startRiding(ship,true,true);
        p.setLastClientInput(new Input(true,false,false,false,false,false,false));
        ship.tick();
        if(ship.drop()!=4 || ship.holding()) throw new AssertionError("latch");
        p.stopRiding();
        var st=new BlockPos(1,-1,0);
        p.setPos(ship.point(st).add(0,1,0));
        double z=ship.getZ();
        for(int i=0;i<28;i++) ship.tick();
        if(ship.getZ()<z+1 || p.position().distanceTo(ship.point(st).add(0,1,0))>.12)
            throw new AssertionError("deck slip "+p.position()+" hull "+ship.position());
        ship.course(216); ship.trim(3,-15);
        for(int i=0;i<32;i++) ship.tick();
        if(Math.abs(ship.bearing()-216)>2 || p.position().distanceTo(ship.point(st).add(0,1,0))>.14)
            throw new AssertionError("course turn "+ship.bearing());
        var copy=reload(ship);
        if(copy.target()!=216 || copy.drop()!=3 || copy.angle()!=-15 || !copy.holding()) throw new AssertionError("lost orders");
        ship.discard();t.succeed();
    }
    @GameTest public void autonomousStop(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,78,3));
        fill(w,o.offset(-4,-4,-4),o.offset(4,-1,12),Blocks.WATER);
        fill(w,o.offset(-4,-4,8),o.offset(4,3,8),Blocks.STONE);
        var ship=new Ship(Fleet.ship,w);
        ship.setHull(rigged());
        ship.setPos(o.getCenter());
        ship.setDeltaMovement(new Vec3(0,0,.32));
        ship.course(180); ship.trim(4,0);
        for(int i=0;i<36;i++) ship.tick();
        double advance=ship.getZ()-o.getCenter().z;
        if(advance<3 || advance>4.05 || ship.drop()!=0 || ship.holding() || ship.getDeltaMovement().horizontalDistance()>.0001)
            throw new AssertionError("autonomous collision "+advance+" sail="+ship.drop());
        t.succeed();
    }
    @GameTest public void anchorAndRope(GameTestHelper t) {
        var w=t.getLevel();
        var o=t.absolutePos(new BlockPos(3,35,3));
        fill(w,o.offset(-6,-5,-6),o.offset(6,-1,6),Blocks.WATER);
        fill(w,o.offset(-6,-6,-6),o.offset(6,-6,6),Blocks.STONE);
        var p=t.makeMockServerPlayerInLevel();
        var ship=new Ship(Fleet.ship,w);
        ship.owner=p.getStringUUID();
        var hull=rigged();
        var anchor=BlockPos.ZERO.east();
        var bollard=BlockPos.ZERO.west();
        hull.add(new Part(anchor,Fleet.anchor.defaultBlockState()));
        hull.add(new Part(bollard,Fleet.bollard.defaultBlockState()));
        ship.setHull(hull);
        ship.setPos(o.getCenter());
        ship.course(180); ship.trim(4,0);
        ship.mooring.toggleAnchor(p,anchor);
        for(int i=0;i<22;i++) ship.mooring.tick(w);
        if(ship.drop()!=0 || ship.holding() || !ship.mooring.grounded || Math.abs(ship.mooring.iron.y-o.getY()+5)>.1 ||
                ship.mooring.permits(ship.position().add(4,0,0),0)) throw new AssertionError("anchor at seabed");
        ship.mooring.toggleAnchor(p,anchor);
        for(int i=0;i<24;i++) ship.mooring.tick(w);
        if(ship.mooring.active()) throw new AssertionError("cannot weigh");
        var dock=o.west(5);
        w.setBlock(dock,Fleet.bollard.defaultBlockState(),2);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.LEAD));
        Mooring.select(p,dock);
        ship.mooring.toggleRope(p,bollard);
        if(!ship.mooring.active() || reload(ship).mooring.permits(ship.position().add(2,0,0),0))
            throw new AssertionError("slip rope");
        ship.mooring.toggleRope(p,bollard);
        if(ship.mooring.active() || p.getInventory().countItem(Items.LEAD)!=1) throw new AssertionError("lead lost");
        t.succeed();
    }
}
