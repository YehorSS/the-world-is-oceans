package fleet;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import java.util.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

public class IslandsClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext ctx) {
        try(var game=ctx.worldBuilder().adjustSettings(settings -> {
            var preset=settings.getNormalPresetList().stream()
                .filter(p->p.describePreset().getString().equals(net.minecraft.network.chat.Component.translatable(
                    "generator.tidal_fleet.archipelago").getString())).findFirst().orElseThrow();
            settings.setWorldType(preset);
            settings.setSeed("26");
        }).create()) {
            ctx.runOnClient(mc -> {
                mc.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
                mc.options.renderDistance().set(8);
                mc.options.broadcastOptions();
                mc.getWindow().setWindowed(1366,768);
            });
            ctx.waitTicks(22);
            Map<Integer,BlockPos> harbors=new HashMap<>();
            game.getServer().runOnServer(server -> {
                var world=server.overworld();
                var player=server.getPlayerList().getPlayers().getFirst();
                if(!(world.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator gen)
                        || !gen.stable(HarborFeature.ARCHIPELAGO)) throw new AssertionError("wrong preset");
                var spawn=player.blockPosition();
                System.out.println("Island spawn "+spawn+" seed "+world.getSeed()+" ground "+world.getBlockState(spawn.below()));
                player.setGameMode(GameType.SPECTATOR);
                server.getPlayerList().setViewDistance(8);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                player.teleportTo(53,142,-33);
            });
            ctx.waitTicks(12);
            ctx.runOnClient(mc -> { mc.options.hideGui=true; mc.player.setXRot(70); mc.player.setYRot(-130); });
            ctx.waitTicks(195);
            ctx.takeScreenshot("islands");
            game.getServer().runOnServer(server -> {
                var world=server.overworld();
                var mask=world.getChunkSource().randomState().router().preliminarySurfaceLevel();
                Set<Integer> found=new HashSet<>();
                for(int r=0;r<=10 && found.size()<5;r++) for(int x=-r;x<=r;x++) for(int z=-r;z<=r;z++) {
                    if(Math.max(Math.abs(x),Math.abs(z))!=r) continue;
                    var site=HarborFeature.site(world.getSeed(),x,z);
                    if(found.contains(site.rank())) continue;
                    var pos=new BlockPos(site.x()*16+8,64,site.z()*16+6);
                    if(mask.compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(pos.getX(),63,pos.getZ()))>51) continue;
                    world.getChunk(site.x(),site.z());
                    var state=world.getBlockState(pos);
                    if(!state.is(Fleet.port)) continue;
                    int rank=state.getValue(Port.SIZE);
                    if(found.add(rank)) {
                        harbors.put(rank,pos);
                        System.out.println("Generated harbor rank "+rank+" at "+pos);
                    }
                }
                if(found.size()!=5) throw new AssertionError("Missing natural harbors, found "+found);
            });
            record View(String name,int rank,double x,double y,double z,float yaw,float pitch,int waitTicks){}
            for(var view:List.of(
                    new View("shipyard",1,-7,15,30,-165,25,105),
                    new View("workshops",1,0,6,-23,0,16,45),
                    new View("harbor",3,-12,23,42,-164,23,135),
                    new View("kingdom",5,-16,28,47,-161,22,195),
                    new View("canal",5,0,4,19,180,-9,36),
                    new View("counter",5,-1.25,0,3.8,-162,4,30),
                    new View("palace",5,0,1,-2,180,-26,35),
                    new View("hall",5,0,.2,-11,180,1,25),
                    new View("city",4,8,23,45,170,22,160),
                    new View("night",4,-11,11,39,-164,6,55))) {
                var p=harbors.get(view.rank);
                if(view.name.equals("night")) game.getServer().runOnServer(server ->
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set midnight"));
                game.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .teleportTo(p.getX()+.5+view.x,p.getY()+view.y,p.getZ()+.5+view.z));
                ctx.waitTicks(12);
                ctx.runOnClient(mc -> {
                    mc.options.fov().set(switch(view.name) {
                        case "kingdom","shipyard","city","harbor" -> 52;
                        case "canal" -> 63;
                        default -> 70;
                    });
                    mc.player.setXRot(view.pitch); mc.player.setYRot(view.yaw);
                });
                ctx.waitTicks(view.waitTicks);
                ctx.takeScreenshot(view.name);
                if(view.name.equals("counter")) game.getServer().runOnServer(server -> {
                    var roster=server.overworld().getEntitiesOfClass(HarborNpc.class,
                            new net.minecraft.world.phys.AABB(p).inflate(32),npc->npc.serves(p));
                    if(roster.size()!=8 || roster.stream().map(HarborNpc::job).distinct().count()!=8)
                        throw new AssertionError("Natural kingdom staff "+roster.size());
                });
            }
            // Staged portraits in the disposable test world after documenting natural generation.
            var desk=harbors.get(4);
            List<HarborNpc> actors=new ArrayList<>();
            game.getServer().runOnServer(server -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                var world=server.overworld();
                for(var staff:world.getEntitiesOfClass(HarborNpc.class,new net.minecraft.world.phys.AABB(desk).inflate(32),
                        npc->npc.serves(desk))) {
                    staff.setNoAi(true);
                    staff.snapTo(desk.offset(staff.job().ordinal()-4,0,-7),0,0);
                }
                for(int x=-5;x<=5;x++) for(int z=6;z<=12;z++)
                    world.setBlock(desk.offset(x,-1,z),net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS.defaultBlockState(),2);
                var player=server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(desk.getX()+.5,desk.getY()-.22,desk.getZ()+12.6);
                for(int i=0;i<8;i++) {
                    var npc=new HarborNpc(Fleet.harborNpc,world);
                    npc.setNoAi(true);
                    npc.assign(desk,desk.south(8),2*i+(i%2));
                    npc.snapTo(desk.getX()+.5+(i-3.5)*1.12,desk.getY(),desk.getZ()+8.5,0,0);
                    npc.setYHeadRot(0);
                    npc.setYBodyRot(0);
                    world.addFreshEntity(npc);
                    actors.add(npc);
                }
            });
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> { mc.player.setXRot(6); mc.player.setYRot(180); });
            ctx.waitTicks(24);
            ctx.takeScreenshot("crew");
            game.getServer().runOnServer(server -> {
                for(var npc:actors) npc.assign(desk,desk.south(8),npc.look()^1);
            });
            ctx.waitTicks(14);
            ctx.takeScreenshot("crew_alt");
            ctx.runOnClient(mc -> { mc.options.fov().set(70); mc.options.hideGui=false; });
            game.getServer().runOnServer(server -> {
                var player=server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(actors.get(1).getX(),desk.getY(),desk.getZ()+10.5);
                actors.get(1).mobInteract(player,net.minecraft.world.InteractionHand.MAIN_HAND);
            });
            ctx.waitFor(mc -> mc.screen instanceof PortScreen);
            ctx.waitTicks(6);
            ctx.takeScreenshot("greeting");
            ctx.clickScreenButton("fleet.tab1");
            ctx.waitTicks(4);
            ctx.clickScreenButton("fleet.board");
            ctx.waitFor(mc -> mc.screen instanceof ExchangeScreen);
        }
    }
}

