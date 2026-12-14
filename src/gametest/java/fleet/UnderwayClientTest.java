package fleet;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;
import java.util.concurrent.atomic.AtomicReference;

public class UnderwayClientTest implements FabricClientGameTest {
    private void use(ClientGameTestContext ctx,BlockPos target) {
        ctx.runOnClient(mc->{
            var ship=Course.aboard(mc.player);
            if(ship==null) throw new AssertionError("not on deck at "+mc.player.position());
            var d=ship.point(target).add(0,.35,0).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
            mc.player.setXRot((float)Math.toDegrees(Math.atan2(-d.y,d.horizontalDistance())));
        });
        ctx.waitTicks(4);
        ctx.runOnClient(mc->{
            var hit=DeckActions.aim(mc.player);
            if(hit==null || !hit.part().pos().equals(target)) throw new AssertionError("aim "+target+" got "+hit);
        });
        ctx.getInput().pressMouse(1);
    }
    @Override public void runTest(ClientGameTestContext ctx) {
        try(var game=ctx.worldBuilder().create()) {
            var reference=new AtomicReference<Ship>();
            var bunk=new BlockPos(-2,0,-1);
            var locker=new BlockPos(2,0,-2);
            var stove=new BlockPos(2,0,-1);
            var anchor=new BlockPos(-3,0,1);
            var post=new BlockPos(3,0,0);
            ctx.waitTicks(22);
            var resources=ctx.computeOnClient(mc->{
                mc.getWindow().setWindowed(1366,768);
                mc.getLanguageManager().setSelected("ru_ru");
                return mc.reloadResourcePacks();
            });
            ctx.waitFor(mc->resources.isDone() && mc.getOverlay()==null);
            game.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                var world=player.level();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                var o=player.blockPosition().above(16);
                for(var p:BlockPos.betweenClosed(o.offset(-25,-6,-25),o.offset(25,-2,115)))
                    world.setBlock(p,(p.getY()==o.getY()-5?Blocks.STONE:Blocks.WATER).defaultBlockState(),2);
                for(int x=-3;x<=3;x++) for(int z=-5;z<=6;z++) {
                    int width=z==6?1:z==5 || z==-5?2:3;
                    if(Math.abs(x)>width) continue;
                    world.setBlock(o.offset(x,-1,z),Blocks.SPRUCE_PLANKS.defaultBlockState(),2);
                    if(Math.abs(x)==width && (z>=2 || z<=-2))
                        world.setBlock(o.offset(x,0,z),Fleet.rail.defaultBlockState()
                            .setValue(Furniture.FACING,Direction.EAST),2);
                }
                world.setBlock(o,Fleet.wheel.defaultBlockState(),2);
                world.setBlock(o.offset(-1,0,1),Fleet.winch.defaultBlockState(),2);
                world.setBlock(o.offset(stove),Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING,Direction.WEST),2);
                world.setBlock(o.offset(locker),Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.WEST),2);
                world.setBlock(o.offset(anchor),Fleet.anchor.defaultBlockState(),2);
                world.setBlock(o.offset(post),Fleet.bollard.defaultBlockState(),2);
                var bed=Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.NORTH);
                world.setBlock(o.offset(bunk),bed.setValue(BedBlock.PART,BedPart.HEAD),18);
                world.setBlock(o.offset(bunk.south()),bed.setValue(BedBlock.PART,BedPart.FOOT),18);
                for(int y=0;y<7;y++) world.setBlock(o.offset(0,y,3),Fleet.mast.defaultBlockState(),2);
                world.setBlock(o.offset(0,7,3),Fleet.spire.defaultBlockState(),2);
                for(int x=-2;x<=2;x++) {
                    if(x!=0) world.setBlock(o.offset(x,6,3),Fleet.mast.defaultBlockState().setValue(Mast.AXIS,Direction.Axis.X),2);
                    for(int y=3;y<=6;y++) world.setBlock(o.offset(x,y,4),Fleet.sail.defaultBlockState()
                            .setValue(Sail.TOP,y==6).setValue(Sail.BOTTOM,y==3),2);
                }
                ((Container)world.getBlockEntity(o.offset(locker))).setItem(4,new ItemStack(Items.EMERALD,32));
                var furnace=(Container)world.getBlockEntity(o.offset(stove));
                furnace.setItem(0,new ItemStack(Items.IRON_ORE,3)); furnace.setItem(1,new ItemStack(Items.COAL,2));
                player.teleportTo(o.getX()+.5,o.getY()+1,o.getZ()+.5);
                player.setYRot(0);
                if(Helm.launch(world,player,o)!=InteractionResult.SUCCESS) throw new AssertionError("underway launch");
                reference.set((Ship)player.getVehicle());
            });
            ctx.waitFor(mc->mc.player.getVehicle() instanceof Ship s && s.parts.size()>90);
            ctx.waitTicks(18);
            ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_R);
            ctx.waitFor(mc->mc.screen instanceof SailScreen,40);
            ctx.clickScreenButton("fleet.catch");
            ctx.waitTicks(4);
            ctx.takeScreenshot("sailing");
            ctx.clickScreenButton("fleet.settrim");
            ctx.waitFor(mc->mc.player.getVehicle() instanceof Ship s && s.drop()==4 && !s.holding(),40);
            ctx.waitTicks(20);
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                if(ship.holding() || ship.area(ship.drop())!=20 || ship.getDeltaMovement().horizontalDistance()<.04)
                    throw new AssertionError("wind did not drive ship without heading input");
            });
            ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_C);
            ctx.waitFor(mc->mc.screen instanceof CourseScreen,40);
            ctx.waitTicks(5);
            ctx.takeScreenshot("course");
            ctx.clickScreenButton("fleet.engage");
            ctx.waitFor(mc->mc.player.getVehicle() instanceof Ship s && s.holding() && s.drop()==4);
            ctx.waitTicks(10);
            ctx.getInput().holdKeyFor(o->o.keyShift,3);
            ctx.waitFor(mc->!mc.player.isPassenger(),40);
            ctx.waitTicks(10);
            var walkStart=ctx.computeOnClient(mc->{
                mc.player.setYRot(0);mc.player.setXRot(17);mc.options.hideGui=true;
                var s=Course.aboard(mc.player);
                if(s==null || !mc.player.onGround()) throw new AssertionError("expected grounded on deck before walk");
                return s.frame().local(mc.player.position());
            });
            ctx.getInput().holdKeyFor(o->o.keyDown,5);
            ctx.runOnClient(mc->{
                var s=Course.aboard(mc.player);
                if(s==null) throw new AssertionError("lost ship while walking");
                var after=s.frame().local(mc.player.position());
                if(after.z>walkStart.z-.55 || !mc.player.onGround())
                    throw new AssertionError("deck walk blocked: start="+walkStart+" after="+after+" onGround="+mc.player.onGround());
            });
            ctx.waitTicks(18);
            // Verify zero sub-tick sawtooth jitter between player camera and moving ship across partialTick [0..1]
            ctx.runOnClient(mc->{
                var s=Course.aboard(mc.player);
                if(s==null) throw new AssertionError("lost ship after walk");
                var off0=mc.player.getPosition(0f).subtract(s.getPosition(0f));
                var off5=mc.player.getPosition(0.5f).subtract(s.getPosition(0.5f));
                var off1=mc.player.getPosition(1f).subtract(s.getPosition(1f));
                double jitter=Math.max(off0.distanceTo(off1),off0.distanceTo(off5));
                if(jitter>0.03) throw new AssertionError("high-speed sub-tick jitter="+jitter+" off0="+off0+" off1="+off1);
            });
            ctx.takeScreenshot("deck");
            ctx.runOnClient(mc->mc.options.hideGui=false);
            ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_R);
            ctx.waitFor(mc->mc.screen instanceof SailScreen,40);
            ctx.clickScreenButton("fleet.furl");
            ctx.waitFor(mc->Course.aboard(mc.player)!=null && Course.aboard(mc.player).drop()==0,40);
            game.getServer().runOnServer(server->{
                if(!reference.get().holding() || reference.get().getDeltaMovement().horizontalDistance()<=0)
                    throw new AssertionError("furling should preserve course and inertia");
            });
            ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_R);
            ctx.waitFor(mc->mc.screen instanceof SailScreen,40);
            ctx.clickScreenButton("fleet.catch");
            ctx.clickScreenButton("fleet.settrim");
            ctx.waitFor(mc->Course.aboard(mc.player)!=null && Course.aboard(mc.player).drop()==4,40);
            var before=ctx.computeOnClient(mc->mc.player.position().subtract(Course.aboard(mc.player).position()));
            ctx.getInput().holdKeyFor(o->o.keyJump,2);
            ctx.waitTicks(3);
            ctx.runOnClient(mc->{
                var ship=mc.level.getEntitiesOfClass(Ship.class,mc.player.getBoundingBox().inflate(10)).getFirst();
                if(mc.player.getY()-ship.getY()<before.y+.6) throw new AssertionError("jump did not leave deck");
            });
            ctx.waitTicks(15);
            ctx.runOnClient(mc->{
                var ship=Course.aboard(mc.player);
                if(ship==null || mc.player.position().subtract(ship.position()).distanceTo(before)>.25)
                    throw new AssertionError("jump drift "+mc.player.position()+" initial "+before);
            });
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                var player=server.getPlayerList().getPlayers().getFirst();
                if(player.distanceToSqr(ship)>28 || !ship.holding() || ship.drop()!=4 || ship.isVehicle()) throw new AssertionError("deck drift "+player.position()+" vs "+ship.position());
            });
            use(ctx,locker);
            ctx.waitFor(mc->mc.screen instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen,50);
            ctx.waitTicks(6);
            ctx.takeScreenshot("cargo");
            ctx.runOnClient(mc->mc.screen.onClose());
            ctx.waitTicks(6);
            use(ctx,stove);
            ctx.waitFor(mc->mc.screen instanceof net.minecraft.client.gui.screens.inventory.FurnaceScreen,50);
            ctx.waitTicks(6);
            ctx.takeScreenshot("galley");
            ctx.runOnClient(mc->mc.screen.onClose());
            ctx.waitTicks(5);
            var start=new AtomicReference<Vec3>();
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                var player=server.getPlayerList().getPlayers().getFirst();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set midnight");
            });
            ctx.waitTicks(6);
            use(ctx,bunk);
            ctx.waitFor(mc->mc.player.isSleeping(),40);
            game.getServer().runOnServer(server->start.set(reference.get().position()));
            ctx.waitTicks(38);
            ctx.runOnClient(mc->{
                var ship=mc.level.getEntitiesOfClass(Ship.class,mc.player.getBoundingBox().inflate(10)).getFirst();
                if(mc.player.position().distanceTo(ship.point(bunk))>1.3 || mc.player.getBedOrientation()!=Direction.NORTH)
                    throw new AssertionError("client bed frame "+mc.player.position()+" vs "+ship.point(bunk)
                        +" direction="+mc.player.getBedOrientation()+" sleeping="+mc.player.isSleeping()+" id="+mc.player.getUUID()
                        +" beds="+ship.berths.snapshot()+" state="+ship.layout.at.get(bunk));
            });
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                var player=server.getPlayerList().getPlayers().getFirst();
                double sailed=ship.position().subtract(start.get()).horizontalDistance();
                System.out.println("Underway sleeping distance "+sailed+" at "+ship.area(ship.drop())+" m2, mass "+ship.mass()+" t");
                if(!player.isSleeping() || sailed<.5 || player.position().distanceTo(ship.point(bunk))>1.3)
                    throw new AssertionError("sleep drift "+player.position()+" berth "+ship.point(bunk));
            });
            ctx.waitFor(mc->!mc.player.isSleeping(),110);
            ctx.waitTicks(20);
            ctx.runOnClient(mc->{
                var ship=mc.level.getEntitiesOfClass(Ship.class,mc.player.getBoundingBox().inflate(16)).getFirst();
                if(Course.aboard(mc.player)!=ship || mc.player.position().distanceTo(ship.point(bunk))>1.3)
                    throw new AssertionError("client wake "+mc.player.position()+" vs "+ship.point(bunk));
            });
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                var player=server.getPlayerList().getPlayers().getFirst();
                System.out.println("Dawn on deck after "+ship.position().subtract(start.get()).horizontalDistance()+" blocks");
                if(Course.aboard(player)!=ship || !ship.holding() || ship.drop()!=4 || !ship.berths.empty())
                    throw new AssertionError("wake "+player.position()+" bed "+ship.point(bunk)+" supported="+(Course.aboard(player)==ship)
                        +" sail="+ship.drop()+" empty="+ship.berths.empty());
            });
            use(ctx,anchor);
            ctx.waitFor(mc->Course.aboard(mc.player)!=null && Course.aboard(mc.player).mooring.grounded,60);
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                var player=server.getPlayerList().getPlayers().getFirst();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                player.setGameMode(GameType.SPECTATOR);
                var where=ship.position().add(7,5,-8);
                player.teleportTo(where.x,where.y,where.z);
            });
            ctx.waitTicks(15);
            ctx.runOnClient(mc->{mc.player.setYRot(41);mc.player.setXRot(19);mc.options.hideGui=true;});
            ctx.waitTicks(30);
            ctx.takeScreenshot("anchored");
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                if(!ship.mooring.grounded || ship.holding() || ship.drop()!=0) throw new AssertionError("failed to anchor");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"weather thunder");
                ship.level().setRainLevel(1);
                ship.level().setThunderLevel(1);
            });
            ctx.waitTicks(45);
            ctx.takeScreenshot("swell");
            ctx.runOnClient(mc->mc.options.hideGui=false);
            game.getServer().runOnServer(server->{
                var ship=reference.get();
                if(!ship.mooring.grounded || ship.weather()<.5 || Math.abs(ship.getDeltaMovement().y)>.3)
                    throw new AssertionError("anchor in storm");
            });
        }
    }
}
