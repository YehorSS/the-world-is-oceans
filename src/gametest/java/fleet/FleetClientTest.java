package fleet;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

public class FleetClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext ctx) {
        try (var game = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            game.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var level = player.level();
                BlockPos origin = player.blockPosition().above(5);
                for (var p : BlockPos.betweenClosed(origin.offset(-35,-2,-26),origin.offset(29,-1,36)))
                    level.setBlockAndUpdate(p, Blocks.WATER.defaultBlockState());
                if (!HarborFeature.build(level, origin.offset(-20,0,16),2))
                    throw new AssertionError("harbor");
                for (int z=-3; z<=5; z++) {
                    int w = z==5 ? 0 : z==-3 || z==4 ? 1 : 2;
                    for (int x=-w;x<=w;x++) {
                        level.setBlockAndUpdate(origin.offset(x,0,z), Blocks.SPRUCE_PLANKS.defaultBlockState());
                        if (Math.abs(x)==w || z==-3)
                            level.setBlockAndUpdate(origin.offset(x,1,z), Blocks.DARK_OAK_PLANKS.defaultBlockState());
                        if (Math.abs(x)==w && (z<0 || z>=3))
                            level.setBlockAndUpdate(origin.offset(x,2,z), Fleet.rail.defaultBlockState().setValue(Furniture.FACING,net.minecraft.core.Direction.EAST));
                    }
                }
                level.setBlockAndUpdate(origin.above(), Fleet.wheel.defaultBlockState());
                level.setBlockAndUpdate(origin.offset(1,1,0), Fleet.winch.defaultBlockState());
                level.setBlockAndUpdate(origin.offset(-1,1,0), Fleet.pump.defaultBlockState());
                for (int y=1;y<=7;y++)
                    level.setBlockAndUpdate(origin.offset(0,y,2), Fleet.mast.defaultBlockState());
                for (int x=-3;x<=3;x++) {
                    level.setBlockAndUpdate(origin.offset(x,7,3), Fleet.mast.defaultBlockState()
                        .setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.X));
                    if (Math.abs(x)==3) continue;
                    for (int y=3;y<=6;y++)
                        level.setBlockAndUpdate(origin.offset(x,y,3), Fleet.sail.defaultBlockState()
                            .setValue(Sail.FACING, net.minecraft.core.Direction.SOUTH)
                            .setValue(Sail.TOP,y==6).setValue(Sail.BOTTOM,y==3));
                }
                level.setBlockAndUpdate(origin.offset(0,8,2), Fleet.spire.defaultBlockState());
                player.setYRot(0);
                player.teleportTo(origin.getX()+0.5,origin.getY()+1,origin.getZ()-1.5);
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, new Launch(origin.above()));
            });
            ctx.waitFor(mc -> mc.screen != null && mc.screen.getTitle().getString().equals(
                    net.minecraft.network.chat.Component.translatable("block.tidal_fleet.helm").getString()));
            ctx.waitTicks(4);
            ctx.takeScreenshot("letter");
            ctx.clickScreenButton("fleet.launch");
            ctx.waitFor(mc -> mc.player.getVehicle() instanceof Ship);
            ctx.runOnClient(mc -> mc.setScreen(new SailScreen((Ship)mc.player.getVehicle())));
            ctx.waitTicks(4);
            ctx.takeScreenshot("trim");
            ctx.runOnClient(mc -> {
                mc.setScreen(null);
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new Trim(mc.player.getVehicle().getId(),3,30));
            });
            ctx.waitFor(mc -> mc.player.getVehicle() instanceof Ship s && s.angle()==30 && s.drop()==3);
            ctx.runOnClient(mc -> mc.setScreen(new BilgeScreen((Ship)mc.player.getVehicle())));
            ctx.waitTicks(4);
            ctx.takeScreenshot("bilge");
            ctx.runOnClient(mc -> mc.setScreen(null));
            game.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var origin = player.getVehicle().blockPosition();
                player.stopRiding();
                player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                player.teleportTo(origin.getX()+8.5,origin.getY()+4,origin.getZ()-6.5);
            });
            ctx.waitFor(mc -> mc.level != null && !mc.level.getEntitiesOfClass(Ship.class,
                mc.player.getBoundingBox().inflate(20)).isEmpty());
            ctx.waitTicks(12);
            ctx.runOnClient(mc -> {
                mc.options.hideGui = true;
                mc.player.setYRot(45);
                mc.player.setXRot(12);
            });
            ctx.waitTicks(15);
            ctx.takeScreenshot("ship");
            game.getServer().runOnServer(server -> {
                var player=server.getPlayerList().getPlayers().getFirst();
                var level=player.level();
                var ship=new Ship(Fleet.ship,level);
                ship.setVoyage(1);
                var p=player.blockPosition();
                ship.setPos(p.getX()+5,p.getY()-5.4,p.getZ()+6);
                level.addFreshEntity(ship);
                player.teleportTo(p.getX()+21,p.getY()+4,p.getZ()-13);
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                mc.player.setYRot(40);
                mc.player.setXRot(8);
            });
            ctx.waitTicks(10);
            ctx.takeScreenshot("galleon");
            game.getServer().runOnServer(server -> {
                var player=server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                var pos=player.blockPosition().below();
                player.level().setBlockAndUpdate(pos,Fleet.port.defaultBlockState());
                Wallet.change(player,75);
                Port.open(player,pos);
            });
            ctx.runOnClient(mc -> mc.options.hideGui=false);
            ctx.waitFor(mc -> mc.screen instanceof PortScreen);
            ctx.clickScreenButton("fleet.tab2");
            ctx.waitTicks(4);
            ctx.takeScreenshot("office");
            ctx.clickScreenButton("fleet.board");
            ctx.waitFor(mc -> mc.screen instanceof ExchangeScreen);
            ctx.waitTicks(4);
            ctx.takeScreenshot("exchange");
        }
    }
}










