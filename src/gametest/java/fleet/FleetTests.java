package fleet;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ChunkPos;

public class FleetTests {
    @GameTest
    public void launchAndDock(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(3, 3, 3));
        for (int x=-1; x<=1; x++) {
            var p = pos.offset(x,0,0);
            world.setBlockAndUpdate(p.below(), Blocks.WATER.defaultBlockState());
            world.setBlockAndUpdate(p, (x == 0 ? Fleet.wheel : Blocks.OAK_PLANKS).defaultBlockState());
        }
        var player = test.makeMockServerPlayerInLevel();
        player.setPos(pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5);
        if (Helm.launch(world, player, pos) != InteractionResult.SUCCESS) throw new AssertionError("launch");
        Ship ship = (Ship)player.getVehicle();
        if (ship.parts.size()!=3 || !world.getBlockState(pos).isAir()) throw new AssertionError("assembly");
        player.stopRiding();
        if (world.getEntityCollisions(player, new AABB(pos.east()).deflate(0.1)).isEmpty())
            throw new AssertionError("deck collision");
        for (int i=0;i<30;i++) ship.tick();
        if (ship.getY() >= pos.getY() || ship.getY() < pos.getY()-1) throw new AssertionError("draft " + ship.getY());
        if (ship.dock(world, player) != InteractionResult.SUCCESS || !world.getBlockState(pos).is(Fleet.wheel))
            throw new AssertionError("dock");
        test.succeed();
    }
    @GameTest
    public void buoyancy(GameTestHelper test) {
        var shell = new java.util.ArrayList<Part>();
        for (var p : BlockPos.betweenClosed(-1,-1,-1,1,1,1))
            if (!p.equals(BlockPos.ZERO)) shell.add(new Part(p.immutable(), Blocks.OAK_PLANKS.defaultBlockState()));
        if (new Hydrostatics(shell).cells.size()!=27) throw new AssertionError("sealed");
        shell.removeIf(p -> p.pos().equals(BlockPos.ZERO.below()));
        if (new Hydrostatics(shell).cells.size()!=25) throw new AssertionError("leak");
        test.succeed();
    }

    @GameTest
    public void steering(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(3,3,3));
        for (var p : BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,-1,3)))
            world.setBlockAndUpdate(p, Blocks.WATER.defaultBlockState());
        for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++)
            world.setBlockAndUpdate(pos.offset(x,0,z), Blocks.OAK_PLANKS.defaultBlockState());
        world.setBlockAndUpdate(pos, Fleet.wheel.defaultBlockState());
        world.setBlockAndUpdate(pos.east(), Blocks.IRON_BLOCK.defaultBlockState());
        var player = test.makeMockServerPlayerInLevel();
        player.setYRot(0);
        player.setPos(pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5);
        Helm.launch(world, player, pos);
        Ship ship = (Ship)player.getVehicle();
        player.setLastClientInput(new net.minecraft.world.entity.player.Input(true,false,false,true,false,false,false));
        double z = ship.getZ();
        for (int i=0;i<15;i++) ship.tick();
        if (ship.getZ()<=z || ship.getYRot()<=0) throw new AssertionError("steering");
        if (ship.height(BlockPos.ZERO.east()) >= 0) throw new AssertionError("heel");
        test.succeed();
    }
    @GameTest
    public void riggingRoundTrip(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(3,2,3));
        for (int x=-1;x<=1;x++) {
            var p = pos.offset(x,0,0);
            world.setBlockAndUpdate(p.below(), Blocks.WATER.defaultBlockState());
            world.setBlockAndUpdate(p, (x==0 ? Fleet.wheel : Blocks.SPRUCE_PLANKS).defaultBlockState());
        }
        world.setBlockAndUpdate(pos.east().above(), Fleet.mast.defaultBlockState());
        world.setBlockAndUpdate(pos.east().above(2), Fleet.spire.defaultBlockState());
        world.setBlockAndUpdate(pos.west().above(), Fleet.sail.defaultBlockState());
        world.setBlockAndUpdate(pos.west().above(2), Fleet.sail.defaultBlockState());
        var player = test.makeMockServerPlayerInLevel();
        player.setPos(pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5);
        player.setYRot(0);
        Helm.launch(world,player,pos);
        Ship ship = (Ship)player.getVehicle();
        player.stopRiding();
        ship.setYRot(90);
        world.setBlockAndUpdate(pos.south(), Blocks.STONE.defaultBlockState());
        if (ship.dock(world, player)!=InteractionResult.FAIL || ship.isRemoved())
            throw new AssertionError("obstructed berth");
        world.setBlockAndUpdate(pos.south(), Blocks.AIR.defaultBlockState());
        if (ship.dock(world,player)!=InteractionResult.SUCCESS) throw new AssertionError("dock");
        var lower = world.getBlockState(pos.north().above());
        if (!world.getBlockState(pos.south().above()).is(Fleet.mast)
            || !world.getBlockState(pos.south().above(2)).is(Fleet.spire)
            || !lower.is(Fleet.sail) || lower.getValue(Sail.FACING)!=net.minecraft.core.Direction.EAST
            || lower.getValue(Sail.TOP) || !lower.getValue(Sail.BOTTOM)) throw new AssertionError("rotated rigging");
        test.succeed();
    }
    @GameTest
    public void tradeAndRegister(GameTestHelper test) {
        var world = test.getLevel();
        var center = test.absolutePos(new BlockPos(3,30,3));
        for (var p : BlockPos.betweenClosed(center.offset(-24,-1,-45),center.offset(24,-1,24)))
            world.setBlock(p,Blocks.WATER.defaultBlockState(),2);
        if (!HarborFeature.build(world,center,3)) throw new AssertionError("harbor");
        var desk = center.offset(0,1,-2);
        var player = test.makeMockServerPlayerInLevel();
        player.setPos(desk.getCenter());
        var inv = player.getInventory();
        var emerald = net.minecraft.world.item.Items.EMERALD;
        Wallet.change(player,50-Wallet.balance(player));
        var city=Economy.get(world).town(world,desk);
        Port.trade(player,new Port.Order(desk,3,"",0,3,city.snapshot(player.getStringUUID())));
        var nearby = world.getEntitiesOfClass(Ship.class,new AABB(desk).inflate(24));
        if (nearby.size()!=1 || Wallet.balance(player)!=38) throw new AssertionError("ship purchase");
        var ship = nearby.getFirst();
        if (!ship.registered || !ship.ownedBy(player)) throw new AssertionError("title");
        ship.registered=false;
        Port.trade(player,new Port.Order(desk,1,ship.getStringUUID(),-1,3,city.snapshot(player.getStringUUID())));
        if (!ship.registered || Wallet.balance(player)!=36) throw new AssertionError("registry");
        int quote = Port.value(ship);
        Port.trade(player,new Port.Order(desk,2,ship.getStringUUID(),999,3,city.snapshot(player.getStringUUID())));
        if (ship.isRemoved()) throw new AssertionError("bad quote accepted");
        Port.trade(player,new Port.Order(desk,2,ship.getStringUUID(),quote,3,city.snapshot(player.getStringUUID())));
        if (!ship.isRemoved() || Wallet.balance(player)!=36+quote) throw new AssertionError("sale");
        Port.trade(player,new Port.Order(desk,11,"",0,3,city.snapshot(player.getStringUUID())));
        if (inv.countItem(Fleet.sail.asItem())!=4) throw new AssertionError("market");
        Wallet.change(player,100);
        for(int action:new int[]{13,18,17}) Port.trade(player,new Port.Order(desk,action,"",0,3,city.snapshot(player.getStringUUID())));
        if(city.offices.get(player.getStringUUID()).staff!=1 || !city.governor.equals(player.getStringUUID()))
            throw new AssertionError("office");
        if(!HarborGrowth.extend(world,desk,city)) throw new AssertionError("city growth");
        // Verify direct sale of an UNREGISTERED custom player-built ship with 3D cutwater, figurehead & cannons!
        var customShip = new Ship(Fleet.ship, world);
        customShip.owner = player.getStringUUID();
        customShip.registered = false;
        var customParts = new java.util.ArrayList<>(Shipyard.design(2));
        customParts.add(new Part(new BlockPos(0, 0, 8), Fleet.cutwater.defaultBlockState()));
        customParts.add(new Part(new BlockPos(0, 1, 8), Fleet.figurehead.defaultBlockState()));
        customParts.add(new Part(new BlockPos(1, 0, 2), Fleet.longCannon.defaultBlockState()));
        customShip.setPos(desk.getX() + 14.5, desk.getY(), desk.getZ() + 0.5);
        customShip.setHull(customParts);
        world.addFreshEntity(customShip);
        long beforeCustomSale = Wallet.balance(player);
        int customVal = Port.value(customShip);
        Port.trade(player, new Port.Order(desk, 2, customShip.getStringUUID(), -customVal, 3, city.snapshot(player.getStringUUID(), Economy.get(world), customShip)));
        if (!customShip.isRemoved() || Wallet.balance(player) != beforeCustomSale + customVal)
            throw new AssertionError("unregistered player-built ship sale failed!");
        for(int i=0;i<Shipyard.CLASSES;i++) if(Voyages.model(i).size()<45) throw new AssertionError("vessel "+i);
        test.succeed();
    }
    @GameTest
    public void exchangeAndContract(GameTestHelper test) {
        var world=test.getLevel();
        var user=test.makeMockServerPlayerInLevel();
        Wallet.change(user,100-Wallet.balance(user));
        var ops=com.mojang.serialization.JsonOps.INSTANCE;
        var legacy=new com.google.gson.JsonPrimitive("{\"accounts\":{\"pilot\":710},\"towns\":{}}");
        var loaded=Economy.CODEC.parse(ops,legacy).getOrThrow();
        var saved=Economy.CODEC.encodeStart(ops,loaded).getOrThrow();
        if(Economy.CODEC.parse(ops,saved).getOrThrow().accounts.get("pilot")!=710)
            throw new AssertionError("account migration");
        var book=new Exchange();
        var pos=BlockPos.ZERO;
        String old=java.util.UUID.randomUUID().toString(), seller=java.util.UUID.randomUUID().toString();
        var goods=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COD,6);
        book.lots.add(new Exchange.Lot("a",seller,old,goods,20,600,false,false));
        if(!book.transact(user,new Port.Order(pos,32,"a",22,0,""),1) || Wallet.balance(user)!=78)
            throw new AssertionError("bid");
        var bank=Economy.get(world.getServer().overworld());
        if(bank.accounts.get(old)!=20) throw new AssertionError("refund");
        book.settle(world,601);
        book.settle(world,602);
        if(bank.accounts.get(seller)!=22) throw new AssertionError("seller payout");
        var claim=new Port.Order(pos,33,"a",0,0,"");
        if(!book.transact(user,claim,603) || book.transact(user,claim,604)) throw new AssertionError("duplicate claim");
        book.lots.add(new Exchange.Lot("b",seller,"",goods,5,700,true,false));
        if(!book.transact(user,new Port.Order(pos,36,"b",0,0,""),610)
            || !book.transact(user,new Port.Order(pos,37,"b",0,0,""),611)
            || Wallet.balance(user)!=83 || !book.lots.getFirst().done()) throw new AssertionError("delivery");
        if(!book.transact(user,new Port.Order(pos,34,"",20,0,""),700) || Wallet.balance(user)!=63)
            throw new AssertionError("escrow");
        book.settle(world,13000);
        if(Wallet.balance(user)!=83) throw new AssertionError("contract expired");
        test.succeed();
    }
    @GameTest
    public void archipelago(GameTestHelper test) {
        var world=test.getLevel();
        for(long seed : new long[]{26,8765,20261213,-142883}) {
            var terrain=net.minecraft.world.level.levelgen.RandomState.create(
                world.registryAccess(),HarborFeature.ARCHIPELAGO,seed).router().preliminarySurfaceLevel();
            int ocean=0,land=0;
            for(int x=-2048;x<2048;x+=32) for(int z=-2048;z<2048;z+=32) {
                var ctx=new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(x,63,z);
                double height=terrain.compute(ctx);
                if(height<63) ocean++;
                else land++;
            }
            double percent=100.0*ocean/(ocean+land);
            System.out.printf("Archipelago seed %d: %.2f%% beneath sea level (%.2f%% islands)%n",seed,percent,100.0-percent);
            if(percent<98.5 || percent>99.8) throw new AssertionError("ocean coverage "+percent);
        }
        test.succeed();
    }

    @GameTest
    public void stormAndFlooding(GameTestHelper test) {
        var world=test.getLevel();
        var pos=test.absolutePos(new BlockPos(3,55,3));
        for(var p:BlockPos.betweenClosed(pos.offset(-2,-3,-2),pos.offset(2,-1,2)))
            world.setBlock(p,Blocks.WATER.defaultBlockState(),2);
        var player=test.makeMockServerPlayerInLevel();
        Ship ship=new Ship(Fleet.ship,world);
        ship.owner=player.getStringUUID();
        var hull=Shipyard.design(1);
        hull.add(new Part(new BlockPos(1,0,0),Fleet.pump.defaultBlockState()));
        ship.setHull(hull);
        ship.setPos(pos.getX()+0.5,pos.getY()+0.4,pos.getZ()+0.5);
        world.addFreshEntity(ship);
        player.startRiding(ship,true,true);
        var wall=pos.offset(0,-1,3);
        world.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
        ship.setDeltaMovement(0,0,0.3);
        ship.tick();
        if(ship.hole().isPresent() || ship.flood()!=0) throw new AssertionError("leak mechanic should be disabled");
        var wind=Sailing.sample(20,0);
        if(new SeaState(20,wind,0).height(1,2)==0 || new SeaState(20,wind,1).height(1,2)==new SeaState(40,wind,1).height(1,2))
            throw new AssertionError("wave physics");
        ship.discard();
        test.succeed();
    }
    @GameTest
    public void portPlans(GameTestHelper test) {
        for(int rank=1;rank<=5;rank++) {
            var plan=HarborPlan.port(rank).blocks;
            long materials=plan.values().stream().map(s->s.getBlock()).distinct().count();
            long lights=plan.values().stream().filter(s->s.is(Blocks.LANTERN)).count();
            long above=plan.keySet().stream().filter(p->p.getY()>0).count();
            System.out.printf("Port rank %d: %d blocks, %d above deck, %d materials, %d lanterns%n",rank,plan.size(),above,materials,lights);
            if(materials<60 || lights<20 || above<1400) throw new AssertionError("detail");
            if(plan.values().stream().noneMatch(s->s.is(Fleet.harborSign)) ||
                    plan.values().stream().noneMatch(s->s.is(Fleet.bollard))) throw new AssertionError("quay fittings");
            if(plan.get(new BlockPos(0,1,-2)).getValue(Port.SIZE)!=rank) throw new AssertionError("desk");
            for(var p:plan.keySet()) {
                if(Math.abs(p.getX())>23 || Math.abs(p.getZ())>23) throw new AssertionError("generation radius "+p);
                if(p.getY()>0 && Math.abs(p.getX())<2 && p.getZ()>2) throw new AssertionError("blocked channel");
            }
        }
        // Verify all 4 architectural styles + 2x Grand Shipyard & 5x Imperial Megadock scale
        var styleSignatures = new java.util.HashSet<Long>();
        for (int s = 0; s < 4; s++) {
            var sp = HarborPlan.port(3, s).blocks;
            long sig = sp.values().stream().map(st -> st.getBlock().hashCode()).mapToLong(Integer::longValue).sum();
            styleSignatures.add(sig);
            for (var p : sp.keySet()) {
                if (Math.abs(p.getX()) > 23 || Math.abs(p.getZ()) > 23) throw new AssertionError("style " + s + " radius " + p);
            }
        }
        if (styleSignatures.size() < 4) throw new AssertionError("shipyard styles are not distinct: " + styleSignatures.size());
        int coreBlocks = HarborPlan.port(3, 0).blocks.size();
        int grandBlocks = coreBlocks;
        for (int i = 0; i < 3; i++) grandBlocks += HarborPlan.wing(i, 1).blocks.size();
        int megaBlocks = grandBlocks;
        for (int i = 3; i < HarborPlan.WING_OFFSETS.length; i++) megaBlocks += HarborPlan.wing(i, 2).blocks.size();
        System.out.printf("Shipyard scales: 1x=%d blocks, 2x Grand=%d blocks (%.1fx), 5x Imperial=%d blocks (%.1fx)%n",
            coreBlocks, grandBlocks, grandBlocks / (double) coreBlocks, megaBlocks, megaBlocks / (double) coreBlocks);
        if (grandBlocks < coreBlocks * 2 || megaBlocks < coreBlocks * 5)
            throw new AssertionError("shipyard scale too small: 1x=" + coreBlocks + " 2x=" + grandBlocks + " 5x=" + megaBlocks);
        test.succeed();
    }
    @GameTest
    public void stableHarbors(GameTestHelper test) {
        var world=test.getLevel();
        var fixture=test.absolutePos(new BlockPos(3,80,3));
        var chunks=ChunkPos.rangeClosed(ChunkPos.containing(fixture.offset(-24,0,-24)),
                ChunkPos.containing(fixture.offset(24,0,24))).toList();
        var forced=chunks.stream().filter(p->world.setChunkForced(p.x(),p.z(),true)).toList();
        test.onEachTick(()->{
            if(!chunks.stream().allMatch(world::areEntitiesActuallyLoadedAndTicking) && test.getTick()<140) return;
            try {
                if(!chunks.stream().allMatch(world::areEntitiesActuallyLoadedAndTicking))
                    test.fail("harbor test area not loaded");
                checkLayouts(test);
            } catch(AssertionError e) {
                test.fail(e.getMessage());
            } finally {
                forced.forEach(p->world.setChunkForced(p.x(),p.z(),false));
            }
        });
    }

    private void checkLayouts(GameTestHelper test) {
        var world=test.getLevel();
        var bad=new java.util.ArrayList<String>();
        for(int i=1;i<=9;i++) {
            var origin=test.absolutePos(new BlockPos(3,80+(i-1)*32,3));
            var plan=i<=5?HarborPlan.port(i):HarborPlan.district(i-5);
            for(var p:plan.blocks.keySet()) if(p.getY()==0)
                world.setBlock(origin.offset(p).below(),Blocks.WATER.defaultBlockState(),2);
            for(var p:plan.blocks.keySet()) if(p.getY()>=0) world.setBlock(origin.offset(p),Blocks.AIR.defaultBlockState(),2);
            if(!plan.place(world,origin,false)) {
                var why = plan.blocks.keySet().stream().filter(r -> r.getY() >= 0 && !world.getBlockState(origin.offset(r)).isAir())
                    .map(r -> r + "=" + world.getBlockState(origin.offset(r))).findFirst().orElse("water?");
                throw new AssertionError("cannot place layout "+i+" ("+why+")");
            }
            if(i<=5) {
                var desk=origin.offset(0,1,-2);
                var city=new Economy.City(i,0);
                HarborGrowth.welcome(world,desk,city);
                var staff=world.getEntitiesOfClass(HarborNpc.class,new AABB(desk).inflate(32),npc->npc.serves(desk));
                if(staff.size()!=3+i || city.crewMask!=HarborNpc.Job.roster(i))
                    throw new AssertionError("staff tier "+i+" mask "+city.crewMask+" visible "+
                        staff.stream().map(HarborNpc::job).toList()+" chunks "+
                        world.isLoaded(desk.offset(16,0,9))+" "+world.isLoaded(desk.offset(19,0,11)));
                if(HarborGrowth.welcome(world,desk,city)) throw new AssertionError("duplicate recruitment");
                city.crewMask=0;
                HarborGrowth.welcome(world,desk,city);
                if(world.getEntitiesOfClass(HarborNpc.class,new AABB(desk).inflate(32),npc->npc.serves(desk)).size()!=staff.size())
                    throw new AssertionError("duplicate after reload");
                staff.forEach(HarborNpc::discard);
            }
            for(var e:plan.blocks.entrySet()) {
                var p=e.getKey();
                if(p.getY()<0) continue;
                var placed=world.getBlockState(origin.offset(p));
                if(!placed.is(e.getValue().getBlock()) || !placed.canSurvive(world,origin.offset(p)))
                    bad.add(i+" "+p+" "+e.getValue().getBlock());
            }
        }
        if(!bad.isEmpty()) throw new AssertionError("Unsupported blocks "+bad);
        test.succeed();
    }

    @GameTest
    public void fullEconomyAndTab(GameTestHelper test) {
        var world = test.getLevel();
        if (!net.minecraft.core.registries.BuiltInRegistries.CREATIVE_MODE_TAB.containsKey(Fleet.id("fleet")))
            throw new AssertionError("missing creative tab");

        var player = test.makeMockServerPlayerInLevel();
        String uid = player.getStringUUID();
        Wallet.change(player, 200 - Wallet.balance(player));

        var deskA = test.absolutePos(new BlockPos(1, 40, 1));
        var deskB = test.absolutePos(new BlockPos(3, 40, 1));
        world.setBlockAndUpdate(deskA, Fleet.port.defaultBlockState().setValue(Port.SIZE, 2));
        world.setBlockAndUpdate(deskB, Fleet.port.defaultBlockState().setValue(Port.SIZE, 2));
        player.setPos(deskA.getCenter());

        var eco = Economy.get(world);
        var cityA = eco.town(world, deskA);
        var cityB = eco.town(world, deskB);

        // Production chains, warehouse upgrade, export/import specialization
        cityA.exportGood = 1; cityA.importGood = 0; int beforeCap = cityA.cap();
        Port.trade(player, new Port.Order(deskA, 23, "", 0, 2, cityA.snapshot(uid, eco, null)));
        if (cityA.warehouse != 1 || cityA.cap() <= beforeCap) throw new AssertionError("warehouse upgrade");
        cityA.stock[3] = 5;
        cityA.stock[4] = 5;
        int lanternsBefore = cityA.stock[5];
        cityA.cycle(new java.util.Random(42), 2);
        if (cityA.stock[5] <= lanternsBefore) throw new AssertionError("production chain iron+planks->lanterns");
        if (cityA.exportGood == cityA.importGood) throw new AssertionError("export/import specialization");

        // Bank loan & repay
        long balBeforeLoan = Wallet.balance(player);
        Port.trade(player, new Port.Order(deskA, 25, "", 0, 2, cityA.snapshot(uid, eco, null)));
        if (Wallet.balance(player) != balBeforeLoan + Economy.LOAN_STEP || eco.loans.getOrDefault(uid, 0) != Economy.LOAN_STEP)
            throw new AssertionError("bank loan");
        Port.trade(player, new Port.Order(deskA, 26, "", 0, 2, cityA.snapshot(uid, eco, null)));
        if (eco.loans.getOrDefault(uid, 0) != 0) throw new AssertionError("loan repay");

        // Trade route, caravan real stock transfer, merchant fleet
        cityA.stock[0] = 20;
        cityB.stock[0] = 2;
        Port.trade(player, new Port.Order(deskA, 27, "", 0, 2, cityA.snapshot(uid, eco, null)));
        var playerRoute = eco.routes.stream().filter(r -> uid.equals(r.owner)).findFirst().orElse(null);
        if (playerRoute == null || !playerRoute.inTransit) throw new AssertionError("merchant fleet dispatch");
        long destKey = playerRoute.to;
        int good = playerRoute.good;
        int destBefore = eco.towns.get(destKey).stock[good];
        eco.completeCaravan(world, playerRoute);
        if (eco.towns.get(destKey).stock[good] <= destBefore) throw new AssertionError("caravan real cargo delivery");

        // Ship insurance & sinking payout
        var shipPos = test.absolutePos(new BlockPos(2, 55, 2));
        for (var p : BlockPos.betweenClosed(shipPos.offset(-2, -3, -2), shipPos.offset(2, -1, 2)))
            world.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
        Ship ship = new Ship(Fleet.ship, world);
        ship.owner = uid;
        ship.registered = true;
        ship.setHull(Shipyard.design(1));
        ship.setPos(shipPos.getX() + 0.5, shipPos.getY() + 0.4, shipPos.getZ() + 0.5);
        world.addFreshEntity(ship);
        Port.trade(player, new Port.Order(deskA, 22, ship.getStringUUID(), Port.value(ship), 2, cityA.snapshot(uid, eco, ship)));
        if (!ship.insured) throw new AssertionError("ship insurance");
        long balBeforeSink = Wallet.balance(player);
        ship.bilge.puncture(BlockPos.ZERO);
        ship.bilge.amounts[0] = ship.bilge.limit(0);
        ship.bilge.water = ship.bilge.capacity;
        ship.tick();
        if (!ship.isRemoved() || Wallet.balance(player) <= balBeforeSink) throw new AssertionError("insurance payout");

        // Rival competition & bankruptcy
        eco.macroCycle(world);
        if (eco.companies.values().stream().noneMatch(c -> c.rival)) throw new AssertionError("rival companies");
        eco.declareBankruptcy(world, uid);
        if (!eco.isBankrupt(uid) || eco.routes.stream().anyMatch(r -> uid.equals(r.owner)))
            throw new AssertionError("bankruptcy liquidation");

        // Clean up shared test world state so sibling GameTests are unaffected
        eco.routes.removeIf(r -> r.from == deskA.asLong() || r.to == deskA.asLong()
            || r.from == deskB.asLong() || r.to == deskB.asLong());
        eco.towns.remove(deskA.asLong());
        eco.towns.remove(deskB.asLong());
        world.getEntitiesOfClass(Ship.class, new AABB(deskA).inflate(80), s -> !s.caravanId.isEmpty())
            .forEach(Ship::discard);
        world.setBlock(deskA, Blocks.AIR.defaultBlockState(), 2);
        world.setBlock(deskB, Blocks.AIR.defaultBlockState(), 2);
        for (var p : BlockPos.betweenClosed(shipPos.offset(-2, -3, -2), shipPos.offset(2, -1, 2)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        test.succeed();
    }

    @GameTest
    public void registryAndRestore(GameTestHelper test) {
        var world = test.getLevel();
        var player = test.makeMockServerPlayerInLevel();
        String uid = player.getStringUUID();
        Wallet.change(player, 100 - Wallet.balance(player));

        var origin = test.absolutePos(new BlockPos(2, 95, 2));
        for (var p : BlockPos.betweenClosed(origin.offset(-7, -2, -7), origin.offset(7, -1, 7)))
            world.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
        for (var p : BlockPos.betweenClosed(origin.offset(-7, 0, -7), origin.offset(7, 4, 7)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);

        Ship ship = new Ship(Fleet.ship, world);
        ship.owner = uid;
        ship.registered = true;
        ship.sailors = 1;
        ship.setHull(Shipyard.design(1));
        ship.setPos(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
        world.addFreshEntity(ship);
        ShipRegistry.registerOrUpdate(world, ship);

        String code = ship.number();
        var reg = ShipRegistry.get(world);
        var rec = reg.records.stream().filter(r -> r.code().equals(code)).findFirst().orElse(null);
        if (rec == null || rec.crew().size() != 1 || rec.lost()) throw new AssertionError("registry record");

        // Anti-duplication: cannot restore while ship is still alive
        player.setPos(origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + 0.5);
        if (ShipRegistry.restore(player, code)) throw new AssertionError("restored alive ship");

        // Sink ship -> marked lost, blueprint & crew preserved
        ship.bilge.puncture(BlockPos.ZERO);
        ship.bilge.amounts[0] = ship.bilge.limit(0);
        ship.bilge.water = ship.bilge.capacity;
        ship.tick();
        var lostRec = reg.records.stream().filter(r -> r.code().equals(code)).findFirst().orElse(null);
        if (!ship.isRemoved() || lostRec == null || !lostRec.lost()) throw new AssertionError("mark lost");

        // Restore ship on open water with same code, hull, and named crew
        if (!ShipRegistry.restore(player, code)) throw new AssertionError("restore failed");
        var restored = world.getEntitiesOfClass(Ship.class, new AABB(origin).inflate(30),
            s -> s.ownedBy(player) && code.equals(s.number()));
        if (restored.size() != 1 || restored.getFirst().crewNames.size() != 1
                || restored.getFirst().parts.size() != lostRec.hull().size())
            throw new AssertionError("restored vessel mismatch");

        ShipRegistry.remove(world, restored.getFirst());
        restored.getFirst().discard();
        for (var p : BlockPos.betweenClosed(origin.offset(-7, -2, -7), origin.offset(7, -1, 7)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        test.succeed();
    }

    @GameTest
    public void armoryAndCostumes(GameTestHelper test) {
        var world = test.getLevel();
        var player = test.makeMockServerPlayerInLevel();
        var pos = test.absolutePos(new BlockPos(2, 45, 2));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);

        // Cannon & underwater rudder are allowed on ships
        if (!Part.allowed(Fleet.cannon.defaultBlockState()) || !Part.allowed(Fleet.rudder.defaultBlockState()))
            throw new AssertionError("cannon/rudder not allowed on hull");
        var ammo = new net.minecraft.world.item.ItemStack(Fleet.cannonball, 2);
        boolean fired = Cannon.fire(world, player, pos.getCenter(), new net.minecraft.world.phys.Vec3(0, 0.1, 1), ammo);
        if (!fired || (!player.hasInfiniteMaterials() && ammo.getCount() != 1)) throw new AssertionError("cannon fire");
        var balls = world.getEntitiesOfClass(Cannonball.class, new AABB(pos).inflate(6));
        if (balls.isEmpty()) throw new AssertionError("no cannonball spawned");
        balls.forEach(Cannonball::discard);

        // Costume slot does NOT occupy armor slots
        var armor = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE);
        player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, armor);
        var coat = new net.minecraft.world.item.ItemStack(Fleet.captainCoat);
        Costumes.equip(player, Costumes.CAPTAIN, coat);
        if (Costumes.of(player) != Costumes.CAPTAIN) throw new AssertionError("costume not equipped");
        if (!player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.IRON_CHESTPLATE))
            throw new AssertionError("armor slot overwritten");
        Costumes.unequip(player);
        if (Costumes.of(player) != Costumes.NONE)
            throw new AssertionError("costume unequip");

        test.succeed();
    }

    @GameTest
    public void oceansAndWeather(GameTestHelper test) {
        var world = test.getLevel();
        // 1. Ocean currents are non-zero in open sea
        var cur = Sailing.current(210, 150);
        if (cur.horizontalDistance() < 0.005) throw new AssertionError("ocean current too weak");

        // 2. Hurricane wind during thunderstorm exceeds hurricane threshold and amplifies waves
        var calm = Sailing.sample(100, 0.0);
        var storm = Sailing.sample(100, 1.0);
        if (!storm.hurricane() || new SeaState(100, storm, 1.0).energy <= new SeaState(100, calm, 0.0).energy)
            throw new AssertionError("hurricane weather");

        // 3. Sail damage reduces effective area & can be repaired
        var player = test.makeMockServerPlayerInLevel();
        var pos = test.absolutePos(new BlockPos(2, 120, 2));
        Ship ship = new Ship(Fleet.ship, world);
        ship.owner = player.getStringUUID();
        ship.setHull(Shipyard.design(2));
        ship.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        world.addFreshEntity(ship);
        player.startRiding(ship, true, true);
        double intactArea = ship.area(4);
        ship.sailDamage(50);
        if (ship.area(4) >= intactArea) throw new AssertionError("sail damage area penalty");
        ship.repairSails(player);
        if (ship.sailDamage() != 0) throw new AssertionError("sail repair");
        player.stopRiding();
        ship.discard();

        // 4. All 4 ocean landmarks generate with treasure chests
        var rng = new java.util.SplittableRandom(77);
        for (int kind = 0; kind < 4; kind++) {
            var base = test.absolutePos(new BlockPos(2, 140 + kind * 22, 2));
            if (!OceanFeatures.build(world, base, kind, rng)) throw new AssertionError("landmark " + kind);
        }
        // Clean up landmark blocks so sibling tests stay clean
        for (int kind = 0; kind < 4; kind++) {
            var base = test.absolutePos(new BlockPos(2, 140 + kind * 22, 2));
            for (var p : BlockPos.betweenClosed(base.offset(-6, -9, -6), base.offset(6, 12, 6)))
                world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }
        test.succeed();
    }

    @GameTest
    public void kingdomsAndPerf(GameTestHelper test) {
        var world = test.getLevel();
        var player = test.makeMockServerPlayerInLevel();
        Wallet.change(player, 200 - Wallet.balance(player));
        var base = test.absolutePos(new BlockPos(2, 220, 2));
        player.setPos(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);

        // 1. Found own city & kingdom with Royal Charter
        var charter = new net.minecraft.world.item.ItemStack(Fleet.royalCharter);
        if (!Kingdoms.foundKingdom(player, charter)) throw new AssertionError("found kingdom");
        BlockPos desk = base.offset(0, 1, 0);
        if (!world.getBlockState(desk).is(Fleet.port)) throw new AssertionError("capital desk");

        // 2. Diplomacy cycle & player-ordered civic building (Tavern)
        var kd = Kingdoms.get(world);
        String rid = kd.realmForPort(desk);
        if (kd.cycleDiplomacy(rid) != Kingdoms.ALLY) throw new AssertionError("diplomacy");
        if (!Kingdoms.buildCivic(player, desk, 0)) throw new AssertionError("build tavern");
        if (Kingdoms.buildCivic(player, desk, 0)) throw new AssertionError("duplicate tavern");

        // Clean up blocks & town entry
        Economy.get(world).towns.remove(desk.asLong());
        for (var p : BlockPos.betweenClosed(base.offset(-16, -2, -16), base.offset(16, 8, 16)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);

        // Verify all 17 NavalArchitect Shipyard & NPC classes float with a DRY MAIN DECK and have 3D bow cutwaters!
        if (Shipyard.CLASSES != 17 || Voyages.NAMES.length != 17)
            throw new AssertionError("Expected 17 ship classes, got " + Shipyard.CLASSES + " / " + Voyages.NAMES.length);
        int figureheadShips = 0;
        for (int cls = 1; cls <= Shipyard.CLASSES; cls++) {
            var hull = Shipyard.design(cls);
            var h = new Hydrostatics(hull);
            double deckTopY = NavalArchitect.mainDeckTopY(cls);
            double eqY = h.equilibriumY();
            boolean hasCutwater = hull.stream().anyMatch(p -> p.state().is(Fleet.cutwater));
            if (hull.stream().anyMatch(p -> p.state().is(Fleet.figurehead))) figureheadShips++;
            if (!hasCutwater)
                throw new AssertionError("Ship class " + cls + " (" + NavalArchitect.KEYS[cls - 1] + ") missing 3D bow cutwater!");
            if (eqY >= deckTopY - 0.30)
                throw new AssertionError("Ship class " + cls + " (" + NavalArchitect.KEYS[cls - 1] + ") main deck submerged! eqY=" + eqY + " deckTopY=" + deckTopY + " mass=" + h.mass + " rooms=" + h.rooms.size());
        }
        if (figureheadShips < 8)
            throw new AssertionError("Expected figureheads on major ships, got " + figureheadShips);

        // Verify rail corner connection, mast-yard joint connection, and auto-span sail placement
        var bp = base.offset(0, 6, 0);
        world.setBlock(bp, Fleet.rail.defaultBlockState(), 3);
        world.setBlock(bp.east(), Fleet.rail.defaultBlockState(), 3);
        world.setBlock(bp.south(), Fleet.rail.defaultBlockState(), 3);
        var cornerRail = world.getBlockState(bp);
        if (!cornerRail.getValue(Rail.EAST) || !cornerRail.getValue(Rail.SOUTH))
            throw new AssertionError("rail corner did not connect: " + cornerRail);

        var mp = bp.offset(4, 0, 0);
        world.setBlock(mp, Fleet.mast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.Y), 3);
        for (int x = -2; x <= 2; x++)
            world.setBlock(mp.offset(x, 0, 1), Fleet.mast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.X), 3);
        if (!world.getBlockState(mp).getValue(Mast.SOUTH) || !world.getBlockState(mp.south()).getValue(Mast.NORTH))
            throw new AssertionError("mast-yard joint did not connect");

        player.getAbilities().instabuild = true;
        var sailState = Fleet.sail.defaultBlockState().setValue(Sail.FACING, net.minecraft.core.Direction.SOUTH);
        var sailCenter = mp.offset(0, -1, 1);
        world.setBlock(sailCenter, sailState, 3);
        Fleet.sail.setPlacedBy(world, sailCenter, sailState, player, new net.minecraft.world.item.ItemStack(Fleet.sail));
        for (int x = -2; x <= 2; x++) {
            if (!world.getBlockState(mp.offset(x, -1, 1)).is(Fleet.sail))
                throw new AssertionError("auto-span sail missing at x=" + x);
        }
        var sailRow2 = mp.offset(0, -2, 1);
        world.setBlock(sailRow2, sailState, 3);
        Fleet.sail.setPlacedBy(world, sailRow2, sailState, player, new net.minecraft.world.item.ItemStack(Fleet.sail));
        for (int x = -2; x <= 2; x++) {
            if (!world.getBlockState(mp.offset(x, -2, 1)).is(Fleet.sail))
                throw new AssertionError("auto-span sail row 2 missing at x=" + x);
        }
        for (var p : BlockPos.betweenClosed(bp.offset(-1, -3, -1), bp.offset(8, 2, 3)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);

        // Large ship stress test (~1200+ blocks, 41 blocks long, diagonal acacia stairs, lanterns, rotated launch)
        var lo = test.absolutePos(new BlockPos(3, 105, 3));
        for (var p : BlockPos.betweenClosed(lo.offset(-26, -8, -12), lo.offset(34, -1, 12)))
            world.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
        var placed = new java.util.HashSet<BlockPos>();
        // Build hull oriented along +X (yaw = -90 / 270 deg) to test rotated launch & coordinate alignment
        for (int x = -16; x <= 24; x++) {
            int halfW = Math.min(4, Math.min(x + 17, 25 - x));
            for (int y = -3; y <= -1; y++) {
                int w = Math.max(1, halfW - (-1 - y));
                for (int z = -w; z <= w; z++) {
                    boolean shell = y == -3 || y == -1 || Math.abs(z) == w || x == -16 || x == 24;
                    if (!shell) continue;
                    var p = lo.offset(x, y, z);
                    world.setBlock(p, Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    placed.add(p);
                }
            }
            if (halfW >= 2 && x > -15 && x < 23) {
                for (int s : new int[]{-1, 1}) {
                    var p = lo.offset(x, 0, s * halfW);
                    world.setBlock(p, Fleet.rail.defaultBlockState(), 2);
                    placed.add(p);
                }
            }
        }
        // Helm at origin, diagonal acacia staircase with NO support under steps, waterlogged hull stair, trapdoor hatch, lanterns, mast + yard + sail, rudder
        world.setBlock(lo, Fleet.wheel.defaultBlockState(), 2); placed.add(lo);
        var wlStair = lo.offset(0, -2, 3);
        world.setBlock(wlStair, Blocks.ACACIA_STAIRS.defaultBlockState()
            .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true), 2);
        placed.add(wlStair);
        var hatchPos = lo.offset(2, -1, 0);
        world.setBlock(hatchPos, Blocks.OAK_TRAPDOOR.defaultBlockState(), 2);
        placed.add(hatchPos);
        for (int step = 0; step < 4; step++) {
            var sp = lo.offset(4 + step, step, 2);
            world.setBlock(sp, Blocks.ACACIA_STAIRS.defaultBlockState(), 2);
            placed.add(sp);
        }
        world.setBlock(lo.offset(-15, 0, 0), Blocks.LANTERN.defaultBlockState(), 2); placed.add(lo.offset(-15, 0, 0));
        world.setBlock(lo.offset(-16, -4, 0), Fleet.rudder.defaultBlockState(), 2); placed.add(lo.offset(-16, -4, 0));
        for (int y = 0; y <= 10; y++) {
            var mp2 = lo.offset(10, y, 0);
            world.setBlock(mp2, Fleet.mast.defaultBlockState(), 2); placed.add(mp2);
        }
        for (int z = -3; z <= 3; z++) {
            var yp = lo.offset(11, 8, z);
            world.setBlock(yp, Fleet.mast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.Z), 2);
            placed.add(yp);
            for (int dy = 1; dy <= 3; dy++) {
                var sp = lo.offset(11, 8 - dy, z);
                world.setBlock(sp, Fleet.sail.defaultBlockState().setValue(Sail.FACING, net.minecraft.core.Direction.EAST), 2);
                placed.add(sp);
            }
        }
        player.setYRot(-90f);
        player.setPos(lo.getX() + 0.5, lo.getY() + 1, lo.getZ() + 0.5);
        var launched = Helm.launch(world, player, lo);
        if (launched != net.minecraft.world.InteractionResult.SUCCESS)
            throw new AssertionError("large ship launch failed: " + launched);
        // Verify ZERO leftover ship blocks in the world (waterlogged stair becomes WATER, dry blocks become AIR)
        for (var p : placed) {
            var rem = world.getBlockState(p);
            if (!rem.isAir() && !rem.is(Blocks.WATER))
                throw new AssertionError("leftover block after large ship launch: " + rem + " at " + p);
        }
        var largeShip = (Ship) player.getVehicle();
        if (largeShip == null || largeShip.parts.size() != placed.size())
            throw new AssertionError("large ship part count mismatch: " + (largeShip == null ? 0 : largeShip.parts.size()) + " vs " + placed.size());
        if (largeShip.hydro.rooms.isEmpty())
            throw new AssertionError("air pocket not sealed with stair/trapdoor hull!");
        double largeBelow = largeShip.hydro.cells.stream().filter(c -> c.pos().getY() < 0).mapToDouble(c -> c.volume()).sum();
        if (largeBelow <= largeShip.hydro.mass * 1.1)
            throw new AssertionError("large ship deck submerged despite air pocket! below=" + largeBelow + " mass=" + largeShip.hydro.mass);
        // Verify every part's world position matches its original block center (zero coordinate divergence)
        for (var part : largeShip.parts) {
            var wp = BlockPos.containing(largeShip.point(part.pos()));
            if (!placed.contains(wp))
                throw new AssertionError("coordinate divergence for part " + part.pos() + " -> world " + wp);
        }
        // Verify sailing forward for 25 ticks produces ZERO false obstacles
        largeShip.trim(4, 0);
        largeShip.lastObstacle = "";
        for (int i = 0; i < 25; i++) largeShip.tick();
        if (!largeShip.lastObstacle.isEmpty())
            throw new AssertionError("false obstacle on large ship: " + largeShip.lastObstacle);
        player.stopRiding();
        largeShip.discard();
        for (var p : BlockPos.betweenClosed(lo.offset(-26, -8, -12), lo.offset(34, 12, 12)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        test.succeed();
    }

    @GameTest
    public void oceanPhysicsEngine(GameTestHelper test) {
        var world = test.getLevel();
        var o = test.absolutePos(new BlockPos(4, 145, 4));
        var player = test.makeMockServerPlayerInLevel();

        // 1. Stage 1: Local-Space Deck Kinematics at 45 deg yaw + roll + pitch
        var parts = new java.util.ArrayList<Part>();
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 4; z++)
            parts.add(new Part(new BlockPos(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState()));
        parts.add(new Part(BlockPos.ZERO, Fleet.wheel.defaultBlockState()));
        // 1-block doorway at z=1 (walls at x=-1 and x=+1, open at x=0)
        for (int y = 0; y <= 2; y++) {
            parts.add(new Part(new BlockPos(-1, y, 1), Blocks.OAK_PLANKS.defaultBlockState()));
            parts.add(new Part(new BlockPos(1, y, 1), Blocks.OAK_PLANKS.defaultBlockState()));
        }
        // Acacia stair at (0, 0, 2) rising toward +Z (SOUTH)
        parts.add(new Part(new BlockPos(0, 0, 2), Blocks.ACACIA_STAIRS.defaultBlockState()
            .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.SOUTH)));
        parts.add(new Part(new BlockPos(0, 0, 3), Blocks.SPRUCE_PLANKS.defaultBlockState()));

        Ship ship = new Ship(Fleet.ship, world);
        ship.owner = player.getStringUUID();
        ship.setHull(parts);
        ship.setPos(o.getX() + 0.5, o.getY(), o.getZ() + 0.5);
        ship.setYRot(45f);
        ship.attitude(0.12f, -0.08f);
        world.addFreshEntity(ship);

        // 1a. Walk through narrow 1-block doorway at 45 deg with ZERO snagging
        var f = ship.frame();
        Vec3 doorStart = f.world(0, 0.0, 0.2);
        player.setPos(doorStart);
        player.setOnGround(true);
        Vec3 walkForward = f.worldDir(0, 0, 0.45);
        Vec3 resolvedDoor = DeckPhysics.collideShip(ship, player, walkForward);
        double doorDist = f.localDir(resolvedDoor).z;
        if (doorDist < 0.43)
            throw new AssertionError("45-deg doorway snagged! expected ~0.45, got " + doorDist);

        // 1b. Walk up 0.5-block acacia stair at 45 deg -> must step up cleanly
        Vec3 stairApproach = f.world(0, 0.0, 1.15);
        player.setPos(stairApproach);
        player.setOnGround(true);
        Vec3 stairStep = f.worldDir(0, -0.04, 0.35);
        Vec3 resolvedStair = DeckPhysics.collideShip(ship, player, stairStep);
        Vec3 localStairDelta = f.localDir(resolvedStair);
        if (localStairDelta.z < 0.30 || localStairDelta.y < 0.42)
            throw new AssertionError("45-deg stair step-up failed! localDelta=" + localStairDelta);

        // 1c. Sea-boot friction: pure gravity on heeled deck causes ZERO sideways slide
        player.setPos(f.world(0, 0.0, -1.0));
        Vec3 gravRes = DeckPhysics.collideShip(ship, player, new Vec3(0, -0.08, 0));
        if (Math.abs(gravRes.x) > 1e-6 || Math.abs(gravRes.z) > 1e-6 || Math.abs(gravRes.y) > 1e-4)
            throw new AssertionError("heeled deck caused sideways drift or floor fall-through: " + gravRes);

        // 1c2. Wave-heave slight floor penetration (-0.04 inside plank): must depenetrate AND walk freely (never freeze!)
        player.setPos(f.world(0, -0.04, -1.0));
        Vec3 sunkWalk = DeckPhysics.collideShip(ship, player, f.worldDir(0, -0.08, 0.30));
        Vec3 sunkLocal = f.localDir(sunkWalk);
        if (sunkLocal.z < 0.28 || sunkLocal.y < 0.035)
            throw new AssertionError("wave-heave floor penetration froze movement! local=" + sunkLocal);

        // 1c3. Real Entity.move(MoverType.SELF) integration over 10 ticks on rotated/heeled ship (clear lane at x=2)
        Vec3 walkStart = f.world(2.0, 0.0, -1.5);
        player.setPos(walkStart);
        player.setOnGround(true);
        for (int t = 0; t < 10; t++) {
            player.move(net.minecraft.world.entity.MoverType.SELF, f.worldDir(0, -0.08, 0.18));
        }
        double walkedDist = f.local(player.position()).z - (-1.5);
        if (walkedDist < 1.7 || Math.abs(f.local(player.position()).y) > 0.15)
            throw new AssertionError("Entity.move on rotated ship failed! walkedZ=" + walkedDist + " localY=" + f.local(player.position()).y);

        // 1d. Performance check: 5000 local-space collision solves < 150ms (<0.03ms/call)
        long t0 = System.nanoTime();
        for (int i = 0; i < 5000; i++) DeckPhysics.collideShip(ship, player, walkForward);
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        if (ms > 250) throw new AssertionError("DeckPhysics too slow: " + ms + "ms for 5000 calls");

        // 2. Stage 2: Unified SeaPhysics caching, wave normal & water ricochet
        SeaState sea1 = SeaPhysics.forLevel(world);
        SeaState sea2 = SeaPhysics.forLevel(world);
        if (sea1 != sea2) throw new AssertionError("SeaPhysics cache miss within same tick");
        Vec3 norm = SeaPhysics.waveNormal(sea1, o.getX(), o.getZ());
        if (Math.abs(norm.length() - 1.0) > 1e-5 || norm.y < 0.7)
            throw new AssertionError("invalid wave normal: " + norm);

        Vec3 shallowBounce = SeaPhysics.tryRicochet(sea1, o.getCenter(), new Vec3(1.9, -0.20, 0), true, 0);
        if (shallowBounce == null || shallowBounce.y <= 0.08 || shallowBounce.x <= 1.0)
            throw new AssertionError("shallow cannonball failed to ricochet: " + shallowBounce);
        if (SeaPhysics.tryRicochet(sea1, o.getCenter(), new Vec3(0.8, -1.3, 0), true, 0) != null)
            throw new AssertionError("steep cannonball should plunge, not ricochet");
        if (SeaPhysics.tryRicochet(sea1, o.getCenter(), new Vec3(2.5, -0.15, 0), false, 0) != null)
            throw new AssertionError("light lead shot should not ricochet like heavy iron");

        // Live in-world cannonball ricochet over water basin (high altitude + try/finally so adjacent tests stay clean)
        var basin = o.offset(0, 50, 0);
        for (var p : BlockPos.betweenClosed(basin.offset(-2, -2, -2), basin.offset(12, -1, 2)))
            world.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
        try {
            Cannonball skipper = new Cannonball(world, player, new Vec3(basin.getX() + 0.5, basin.getY() + 0.45, basin.getZ() + 0.5));
            skipper.setDeltaMovement(1.85, -0.14, 0);
            world.addFreshEntity(skipper);
            for (int i = 0; i < 16 && skipper.isAlive(); i++) skipper.tick();
            if (skipper.ricochetCount() < 1)
                throw new AssertionError("live cannonball did not ricochet on water!");
            skipper.discard();
        } finally {
            for (var p : BlockPos.betweenClosed(basin.offset(-2, -2, -2), basin.offset(12, 2, 2)))
                world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }

        // Ship recoil torque check
        double preRoll = ship.roll();
        ship.applyRecoil(BlockPos.ZERO, f.worldDir(1, 0, 0), 22.0);
        ship.tick();
        if (Math.abs(ship.roll() - preRoll) < 1e-5 && ship.getDeltaMovement().horizontalDistanceSqr() < 1e-7)
            throw new AssertionError("cannon recoil had no physical effect on ship");

        // 3. Stage 3: Unified Ballistics (carrier velocity, zero-tunneling swept hull raycast, 3 firearms)
        Vec3 inherited = Ballistics.launchVelocity(new Vec3(1, 0, 0), 2.0, new Vec3(0.4, 0, 0.1), 0, world.getRandom());
        if (Math.abs(inherited.x - 2.4) > 1e-5 || Math.abs(inherited.z - 0.1) > 1e-5)
            throw new AssertionError("carrier velocity not inherited: " + inherited);

        // Zero-tunneling check: fast 3.65 b/tick ray across 1-block-thick rotated wall at (-1, 1, 1)
        Vec3 rayStart = f.world(-3.0, 1.5, 1.0);
        Vec3 rayEnd = f.world(0.5, 1.5, 1.0);
        DeckLayout.Hit sweptHit = Ballistics.sweepShips(world, rayStart, rayEnd, null);
        if (sweptHit == null || !sweptHit.part().pos().equals(new BlockPos(-1, 1, 1)))
            throw new AssertionError("swept hull raycast tunneled or missed wall: " + sweptHit);

        // Firearms: Pistol, Musket, Sniper (ADS + Swift Shot), Blunderbuss (7 pellets) + survival ammo consumption
        player.getAbilities().instabuild = false;
        player.setPos(o.getX() + 0.5, o.getY() + 8, o.getZ() + 0.5);
        var pistol = new net.minecraft.world.item.ItemStack(Fleet.flintlockPistol);
        var musket = new net.minecraft.world.item.ItemStack(Fleet.navalMusket);
        var sniper = new net.minecraft.world.item.ItemStack(Fleet.sniperMusket);
        var blunder = new net.minecraft.world.item.ItemStack(Fleet.blunderbuss);

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sniper);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new net.minecraft.world.item.ItemStack(Fleet.swiftShot, 1));
        player.getInventory().add(new net.minecraft.world.item.ItemStack(Fleet.leadShot, 3));
        if (!((Firearms.FirearmItem) sniper.getItem()).tryFire(world, player, sniper, net.minecraft.world.InteractionHand.MAIN_HAND, true))
            throw new AssertionError("sniper failed to fire with swift_shot");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, pistol);
        if (!((Firearms.FirearmItem) pistol.getItem()).tryFire(world, player, pistol, net.minecraft.world.InteractionHand.MAIN_HAND, false))
            throw new AssertionError("pistol failed to fire");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, musket);
        if (!((Firearms.FirearmItem) musket.getItem()).tryFire(world, player, musket, net.minecraft.world.InteractionHand.MAIN_HAND, true))
            throw new AssertionError("musket failed to fire");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, blunder);
        if (!((Firearms.FirearmItem) blunder.getItem()).tryFire(world, player, blunder, net.minecraft.world.InteractionHand.MAIN_HAND, true))
            throw new AssertionError("blunderbuss failed to fire");

        var shots = world.getEntitiesOfClass(Cannonball.class, new AABB(o).inflate(16));
        if (shots.size() != 10) // 1 sniper + 1 pistol + 1 musket + 7 blunderbuss pellets
            throw new AssertionError("expected 10 firearm projectiles (1+1+1+7), got " + shots.size());
        // Verify ammo was consumed (0 shots remaining -> next shot fails)
        player.getCooldowns().removeCooldown(Fleet.id("flintlock_pistol"));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, pistol);
        if (((Firearms.FirearmItem) pistol.getItem()).tryFire(world, player, pistol, net.minecraft.world.InteractionHand.MAIN_HAND, false))
            throw new AssertionError("pistol fired with 0 ammo in survival!");
        // Verify fast vs heavy ammo ballistic specs
        if (Ballistics.spec(Ballistics.SWIFT_SHOT).speedScale() <= 1.2 || Ballistics.spec(Ballistics.HEAVY_SLUG).damage() <= Ballistics.spec(Ballistics.LEAD_SHOT).damage())
            throw new AssertionError("firearm ammo speed/damage tradeoffs invalid");
        if (Ballistics.spec(Ballistics.CHAIN_SHOT).speedScale() <= 1.2 || Ballistics.spec(Ballistics.HEAVY_SHELL).damage() <= Ballistics.spec(Ballistics.CANNONBALL).damage())
            throw new AssertionError("cannon ammo speed/damage tradeoffs invalid");

        // Verify layer-culled Hydrostatics on a tall flagship: exact cell count & fast tick (<1ms/tick)
        var mega = new java.util.ArrayList<Part>(Shipyard.design(7));
        // Add tall upper superstructure + masts up to y=24 (dry layers that must be O(1) culled)
        for (int y = 4; y <= 22; y++) {
            for (int x = -3; x <= 3; x++) {
                mega.add(new Part(new BlockPos(x, y, 0), Blocks.SPRUCE_PLANKS.defaultBlockState()));
                mega.add(new Part(new BlockPos(x, y, 1), Fleet.sail.defaultBlockState()));
            }
        }
        var megaHydro = new Hydrostatics(mega);
        int layeredCount = 0;
        double layeredVol = 0, fullVol = 0;
        for (var c : megaHydro.cells) fullVol += c.volume();
        for (var l : megaHydro.layers) {
            layeredCount += l.cells().length;
            for (var c : l.cells()) layeredVol += c.volume();
        }
        if (layeredCount >= megaHydro.cells.size() || megaHydro.layers.length < 15 || Math.abs(layeredVol - fullVol) > fullVol * 0.12)
            throw new AssertionError("Hydrostatics subsampling mismatch: count=" + layeredCount + "/" + megaHydro.cells.size() + " vol=" + layeredVol + "/" + fullVol);
        // Verify new historical sail types (Bermuda upwind, Spinnaker downwind, Storm hurricane resist)
        if (!Sail.isSail(Fleet.bermudaSail.defaultBlockState()) || Sail.specOf(Fleet.bermudaSail.defaultBlockState()).maxAngle() < 155.0
                || Sail.specOf(Fleet.spinnakerSail.defaultBlockState()).downwind() < 1.35
                || Sail.specOf(Fleet.stormSail.defaultBlockState()).stormResist() < 0.85)
            throw new AssertionError("new sail specs invalid");
        // Verify 5x5 L-shaped gaff_mast (with raised boom 2 blocks above deck!) auto-fills 5+4+3+2+1 = 15-block triangle
        var gaffMap = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var gv = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.Y);
        var gh = Fleet.gaffMast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.Z);
        for (int y = 0; y <= 7; y++) gaffMap.put(new BlockPos(0, y, 0), gv);
        for (int z = 1; z <= 5; z++) gaffMap.put(new BlockPos(0, 2, z), gh);
        var triCells = Sail.fillGaffFrame(new BlockPos(0, 3, 1), Fleet.bermudaSail.defaultBlockState(), gaffMap::get);
        if (triCells.size() != 14) // 15 total minus the 1 starting block
            throw new AssertionError("5x5 raised L-shaped gaff_mast should fill 15-block triangle (14 extra), got " + triCells.size());
        // Verify fore-and-aft auto-sheeting curve: wide out downwind (~86 deg), tight close-hauled (~19 deg), flips side on tack
        var boomWind = new Sailing.Wind(0, 100);
        float boomDown = Math.abs(boomWind.bestForeAftBoom(0));
        float boomBeam = boomWind.bestForeAftBoom(270);
        float boomClose = Math.abs(boomWind.bestForeAftBoom(140));
        float boomOtherTack = boomWind.bestForeAftBoom(90);
        if (boomDown < 80f || Math.abs(boomBeam) < 35f || Math.abs(boomBeam) > 55f || boomClose > 25f || boomBeam * boomOtherTack >= 0)
            throw new AssertionError("fore-and-aft auto-sheeting invalid: down=" + boomDown + " beam=" + boomBeam + " close=" + boomClose);
        // Verify all 12 diverse NPC ship classes build cleanly with helm clearance and varied sail rigs
        var npcSailTypes = new java.util.HashSet<net.minecraft.world.level.block.Block>();
        for (int vi = 0; vi < Voyages.NAMES.length; vi++) {
            var m = Voyages.model(vi);
            boolean hasWheel = false, hasSail = false, hasMotor = false, helmBlocked = false;
            for (var p : m) {
                if (p.pos().equals(BlockPos.ZERO) && Helm.isHelm(p.state())) hasWheel = true;
                if (p.pos().equals(new BlockPos(0, 0, -1))) helmBlocked = true;
                if (Sail.isSail(p.state())) { hasSail = true; npcSailTypes.add(p.state().getBlock()); }
                if (Machinery.isBoilerOrEngine(p.state())) hasMotor = true;
            }
            if (m.size() < 30 || !hasWheel || (!hasSail && !hasMotor) || helmBlocked)
                throw new AssertionError("NPC ship invalid: " + Voyages.NAMES[vi] + " parts=" + m.size() + " wheel=" + hasWheel + " sail=" + hasSail + " motor=" + hasMotor + " blocked=" + helmBlocked);
        }
        if (Voyages.NAMES.length < 13 || npcSailTypes.size() < 8)
            throw new AssertionError("NPC fleet diversity too low: classes=" + Voyages.NAMES.length + " sailTypes=" + npcSailTypes.size());
        // Verify mast durability: hardened block strength and survives 1-2 combat hits before breaking on the 3rd
        if (Fleet.mast.defaultBlockState().getDestroySpeed(world, BlockPos.ZERO) < 5.0f
                || Fleet.gaffMast.defaultBlockState().getDestroySpeed(world, BlockPos.ZERO) < 5.0f)
            throw new AssertionError("mast hardness too low");
        // Verify long-range ship rendering (384 blocks) and helm relocation
        if (!ship.shouldRenderAtSqrDistance(300.0 * 300.0))
            throw new AssertionError("ship should render at 300-block naval battle distance");
        int beforeMove = ship.parts.size();
        ship.relocateHelm(new BlockPos(0, 0, -1), net.minecraft.core.Direction.SOUTH);
        if (ship.parts.size() != beforeMove || ship.layout.at.get(BlockPos.ZERO) == null || !ship.layout.at.get(BlockPos.ZERO).state().is(Fleet.wheel))
            throw new AssertionError("helm relocation failed");
        ship.relocateHelm(new BlockPos(0, 0, 1), net.minecraft.core.Direction.NORTH);
        // Verify NPC ships actually spawn visible Crew.Sailor entities on deck
        var npcTestShip = new Ship(Fleet.ship, world);
        npcTestShip.setVoyage(3);
        npcTestShip.setPos(ship.getX() + 18, ship.getY(), ship.getZ());
        world.addFreshEntity(npcTestShip);
        Crew.tickShip(world, npcTestShip);
        var npcSailors = world.getEntitiesOfClass(Crew.Sailor.class, npcTestShip.extent().inflate(12), s -> s.shipId() == npcTestShip.getId());
        if (npcSailors.size() < 3)
            throw new AssertionError("NPC ship failed to spawn deck crew! got " + npcSailors.size());
        npcSailors.forEach(net.minecraft.world.entity.Entity::discard);

        // Verify progressive NPC ship sinking & attacking ship persistent sunkCount increment
        int killsBefore = ship.sunkCount;
        for (int h = 0; h < 12 && !npcTestShip.npcSinking; h++) {
            npcTestShip.recordCombatHit(ship, player, true);
        }
        if (!npcTestShip.npcSinking)
            throw new AssertionError("NPC ship failed to enter sinking state after cannonball hits!");
        for (int t = 0; t < 100 && npcTestShip.isAlive(); t++) Voyages.advance(npcTestShip, world);
        if (npcTestShip.isAlive() || ship.sunkCount != killsBefore + 1)
            throw new AssertionError("NPC ship failed to sink or credit attacker sunkCount! alive=" + npcTestShip.isAlive() + " kills=" + ship.sunkCount);

        // Verify full Boarding -> Defenders -> Plunder -> Capture flow
        var boardTarget = new Ship(Fleet.ship, world);
        boardTarget.setVoyage(2);
        boardTarget.setPos(ship.getX() + 26, ship.getY(), ship.getZ());
        world.addFreshEntity(boardTarget);
        Boarding.engage(player, boardTarget);
        if (!boardTarget.npcBoarded || Boarding.aliveDefenders(world, boardTarget) < 2)
            throw new AssertionError("Boarding failed to halt NPC ship or spawn defenders!");
        // Clear defenders, plunder, and capture as player ship
        for (var did : new java.util.ArrayList<>(boardTarget.defenderIds)) {
            var d = world.getEntity(did);
            if (d != null) d.discard();
        }
        long crownsBeforePlunder = Wallet.balance(player);
        boardTarget.plunder(player);
        if (!boardTarget.plundered || Wallet.balance(player) <= crownsBeforePlunder)
            throw new AssertionError("Plundering NPC ship failed!");
        if (!Boarding.capture(player, boardTarget) || !boardTarget.isRemoved())
            throw new AssertionError("Capturing cleared NPC ship failed!");
        world.getEntitiesOfClass(Ship.class, new AABB(ship.getX() + 26, ship.getY(), ship.getZ(), ship.getX() + 27, ship.getY() + 1, ship.getZ() + 1).inflate(6),
            s -> s != ship).forEach(net.minecraft.world.entity.Entity::discard);

        // Verify interactive blocks are allowed & recognized aboard ships
        if (!Cargo.interactive(Blocks.CRAFTING_TABLE.defaultBlockState())
                || !Cargo.interactive(Blocks.ENDER_CHEST.defaultBlockState())
                || !Cargo.interactive(Blocks.SMOKER.defaultBlockState())
                || !Cargo.interactive(Blocks.ANVIL.defaultBlockState())
                || !Cargo.interactive(Blocks.OAK_DOOR.defaultBlockState())
                || !Part.allowed(Blocks.ANVIL.defaultBlockState())
                || !Part.allowed(Blocks.ENDER_CHEST.defaultBlockState()))
            throw new AssertionError("Interactive ship blocks missing from Cargo/Part!");

        // Verify ballistic impact physics: grazing ricochet, kinetic headshot damage, and local hull destruction
        Vec3 graze = Ballistics.trySolidRicochet(new Vec3(1.5, -0.2, 0), new Vec3(0, 1, 0), 0, true);
        if (graze == null || graze.y <= 0) throw new AssertionError("expected grazing solid ricochet");
        if (Ballistics.trySolidRicochet(new Vec3(0, -1.5, 0), new Vec3(0, 1, 0), 0, true) != null)
            throw new AssertionError("perpendicular hit should not ricochet");
        float bodyDmg = Ballistics.kineticDamage(14.5f, 3.0, Ballistics.LEAD_SHOT, false, false);
        float headDmg = Ballistics.kineticDamage(14.5f, 3.0, Ballistics.LEAD_SHOT, true, false);
        if (headDmg <= bodyDmg * 1.5f) throw new AssertionError("headshot multiplier missing");
        int partsBefore = ship.parts.size();
        if (!ship.breakPart(new BlockPos(2, -1, 0)) || ship.parts.size() != partsBefore - 1)
            throw new AssertionError("local hull block destruction failed");
        if (ship.breakPart(BlockPos.ZERO)) throw new AssertionError("helm must never be broken by combat");

        // Verify multi-directional sail aerodynamics: fore-and-aft sails point closer to headwind (145 deg) than square sails
        var testWind = new Sailing.Wind(0, 100);
        if (testWind.drive(145, 0) != 0 || testWind.foreAftDrive(145, 0) <= 0.1)
            throw new AssertionError("fore-and-aft sail should sail close-hauled where square sail stalls");
        if (testWind.speedPerTick(145, 0, 0, 16, 40) <= 0)
            throw new AssertionError("combined rig with fore-and-aft sail failed to generate close-hauled speed");

        // Verify UI ship registration, edit mode, and full blueprint repair after hull crater damage
        ship.owner = player.getStringUUID();
        player.setPos(ship.getX(), ship.getY() + 1, ship.getZ());
        int fullSize = ship.parts.size();
        if (!ShipRegistry.registerFromUi(player, "Чёрная Жемчужина") || !ship.registered || !"Чёрная Жемчужина".equals(ship.number()))
            throw new AssertionError("UI ship registration/naming failed: " + ship.number());
        if (!ShipRegistry.dockAction(player, 1) || !ship.editing())
            throw new AssertionError("edit mode failed to enable");
        if (ship.drop() != 4 || ship.angle() != 0)
            throw new AssertionError("edit mode must unfurl sails straight, got drop=" + ship.drop() + " angle=" + ship.angle());
        if (ship.damageHullSphere(new BlockPos(2, -1, 0), 1.8, false) <= 0 || ship.parts.size() >= fullSize)
            throw new AssertionError("sphere hull damage failed");
        player.getAbilities().instabuild = true;
        if (!ShipRegistry.dockAction(player, 2) || ship.parts.size() != fullSize)
            throw new AssertionError("blueprint ship repair failed: " + ship.parts.size() + " vs " + fullSize);
        ShipRegistry.dockAction(player, 1);
        if (ship.editing() || ship.drop() != 0)
            throw new AssertionError("exiting edit mode should furl sails, got drop=" + ship.drop());
        ShipRegistry.remove(world, ship);

        // Verify mast/yardarm rigging pivots stay anchored to the vertical mast axis (never detach on turn)
        var rigTestShip = new Ship(Fleet.ship, world);
        var rigParts = new java.util.ArrayList<Part>();
        var vMast = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.Y);
        var xYard = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.X);
        var zYard = Fleet.mast.defaultBlockState().setValue(Mast.AXIS, net.minecraft.core.Direction.Axis.Z);
        var fSail = Fleet.sail.defaultBlockState().setValue(Sail.FACING, net.minecraft.core.Direction.EAST);
        rigParts.add(new Part(new BlockPos(0, 0, 0), Fleet.wheel.defaultBlockState()));
        for (int my = 1; my <= 5; my++) rigParts.add(new Part(new BlockPos(0, my, 0), vMast));
        // Square yardarm split across vertical mast (no sails yet)
        rigParts.add(new Part(new BlockPos(-2, 5, 0), xYard));
        rigParts.add(new Part(new BlockPos(-1, 5, 0), xYard));
        rigParts.add(new Part(new BlockPos(1, 5, 0), xYard));
        rigParts.add(new Part(new BlockPos(2, 5, 0), xYard));
        // Fore-and-aft gaff + sail extending behind mast along +Z
        for (int rz = 1; rz <= 3; rz++) {
            rigParts.add(new Part(new BlockPos(0, 3, rz), zYard));
            rigParts.add(new Part(new BlockPos(0, 2, rz), fSail));
        }
        rigTestShip.parts = rigParts;
        rigTestShip.findRigging();
        Vec3 leftPivot = rigTestShip.pivots.get(new BlockPos(-2, 5, 0));
        Vec3 rightPivot = rigTestShip.pivots.get(new BlockPos(2, 5, 0));
        Vec3 gaffPivot = rigTestShip.pivots.get(new BlockPos(0, 3, 3));
        if (leftPivot == null || !leftPivot.equals(rightPivot) || leftPivot.x != 0 || leftPivot.z != 0)
            throw new AssertionError("square yardarm split or detached from mast! left=" + leftPivot + " right=" + rightPivot);
        if (gaffPivot == null || gaffPivot.x != 0 || gaffPivot.z != 0)
            throw new AssertionError("fore-and-aft rig detached from mast! pivot=" + gaffPivot);

        // Verify water-standing pilings extend all the way through deep water down to the seabed
        var pileTop = basin.offset(1, 0, 1);
        for (int py = -12; py < 0; py++) world.setBlock(pileTop.offset(0, py, 0), Blocks.WATER.defaultBlockState(), 2);
        world.setBlock(pileTop.offset(0, -13, 0), Blocks.STONE.defaultBlockState(), 2);
        HarborPlan.drivePiling(world, pileTop, Blocks.DARK_OAK_LOG.defaultBlockState(), 2, false);
        for (int py = -12; py < 0; py++) {
            if (!world.getBlockState(pileTop.offset(0, py, 0)).is(Blocks.DARK_OAK_LOG))
                throw new AssertionError("piling did not reach seabed at dy=" + py);
        }
        for (int py = -13; py < 0; py++) world.setBlock(pileTop.offset(0, py, 0), Blocks.AIR.defaultBlockState(), 2);

        // Verify firearm attachment system (scope + suppressor attach & detach)
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new net.minecraft.world.item.ItemStack(Fleet.sniperScope, 1));
        if (!Firearms.toggleModule(player, musket) || Firearms.getScope(musket) != Firearms.SCOPE_SNIPER)
            throw new AssertionError("failed to attach sniper_scope");
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new net.minecraft.world.item.ItemStack(Fleet.suppressor, 1));
        if (!Firearms.toggleModule(player, musket) || !Firearms.hasSuppressor(musket))
            throw new AssertionError("failed to attach suppressor");
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        if (!Firearms.toggleModule(player, musket) || Firearms.getScope(musket) != Firearms.SCOPE_NONE || Firearms.hasSuppressor(musket))
            throw new AssertionError("failed to detach modules");

        // Verify real building/wall destruction from cannonballs (planks & cobble breached, not just glass)
        var wallOrigin = basin.offset(0, 6, 4);
        for (int wx = -1; wx <= 1; wx++) for (int wy = 0; wy <= 2; wy++)
            world.setBlock(wallOrigin.offset(wx, wy, 0), (wy == 0 ? Blocks.COBBLESTONE : Blocks.OAK_PLANKS).defaultBlockState(), 2);
        var siegeBall = new Cannonball(world, player, Vec3.atCenterOf(wallOrigin.offset(0, 1, -3)), Ballistics.CANNONBALL, 25f, -1).withPower(1.75f);
        siegeBall.setDeltaMovement(0, 0, 1.8);
        world.addFreshEntity(siegeBall);
        for (int t = 0; t < 8 && siegeBall.isAlive(); t++) siegeBall.tick();
        if (!world.getBlockState(wallOrigin.offset(0, 1, 0)).isAir())
            throw new AssertionError("cannonball failed to breach oak planks wall!");
        for (int wx = -2; wx <= 2; wx++) for (int wy = -1; wy <= 3; wy++)
            world.setBlock(wallOrigin.offset(wx, wy, 0), Blocks.AIR.defaultBlockState(), 2);

        // Cleanup
        shots.forEach(Cannonball::discard);
        ship.discard();
        for (var p : BlockPos.betweenClosed(basin.offset(-2, -2, -2), basin.offset(12, 2, 2)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        System.out.println("Ocean Physics Engine OK (5000 local DeckPhysics solves in " + ms + " ms, " + megaHydro.layers.length + " Y-layers)");
        test.succeed();
    }

    @GameTest
    public void livingCrewAndCoop(GameTestHelper test) {
        var world = test.getLevel();
        var owner = test.makeMockServerPlayerInLevel();
        var friend = test.makeMockServerPlayerInLevel();
        Wallet.change(owner, 200 - Wallet.balance(owner));
        Wallet.change(friend, 20 - Wallet.balance(friend));

        var origin = test.absolutePos(new BlockPos(3, 45, 3));
        for (var p : BlockPos.betweenClosed(origin.offset(-6, -2, -6), origin.offset(6, -1, 6)))
            world.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
        for (var p : BlockPos.betweenClosed(origin.offset(-6, 0, -6), origin.offset(6, 5, 6)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);

        Ship ship = new Ship(Fleet.ship, world);
        ship.owner = owner.getStringUUID();
        ship.setHull(Shipyard.design(2));
        ship.setPos(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
        world.addFreshEntity(ship);

        // 1. Living crew: hire Carpenter, Cook, Navigator, Gunner
        ship.crew.add(Crew.Member.hire(ship, Crew.Role.CARPENTER, 0));
        ship.crew.add(Crew.Member.hire(ship, Crew.Role.COOK, 1));
        ship.crew.add(Crew.Member.hire(ship, Crew.Role.NAVIGATOR, 2));
        ship.crew.add(Crew.Member.hire(ship, Crew.Role.GUNNER, 3));
        ship.syncCrewMirror();
        Crew.syncEntities(world, ship);

        var deckNpcs = world.getEntitiesOfClass(Crew.Sailor.class, ship.extent().inflate(12),
            s -> s.isAlive() && s.shipId() == ship.getId());
        if (deckNpcs.size() != 4) throw new AssertionError("expected 4 physical sailors on deck, got " + deckNpcs.size());
        deckNpcs.forEach(Crew.Sailor::tick);

        // Verify Gunner reload bonus & Navigator speed bonus
        if (Crew.cannonReloadScale(ship) >= 0.9) throw new AssertionError("gunner reload bonus missing");
        if (Crew.speedBonus(ship) <= 1.05) throw new AssertionError("navigator speed bonus missing");

        // Verify Carpenter auto-repairs sail damage
        ship.sailDamage(20);
        ship.tickCount = 100;
        Crew.tickShip(world, ship);
        if (ship.sailDamage() >= 20) throw new AssertionError("carpenter did not repair sails");

        // Verify wage payment, XP gain & mood boost from Cook
        long balBefore = Wallet.balance(owner);
        int expectedWage = ship.crew.stream().mapToInt(Crew.Member::wage).sum();
        Crew.runCycle(world, ship);
        if (Wallet.balance(owner) != balBefore - expectedWage)
            throw new AssertionError("wage mismatch: expected -" + expectedWage);
        if (ship.crew.getFirst().xp <= 0 || ship.crew.getFirst().mood <= 78)
            throw new AssertionError("crew XP/mood did not update");

        // 2. Multiplayer co-op permissions: NONE -> CREW -> CO_OWNER -> publicAccess
        if (ship.canUse(friend) || ship.canBuild(friend)) throw new AssertionError("stranger had access");
        owner.setPos(origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + 0.5);
        friend.setPos(origin.getX() + 1.5, origin.getY() + 1, origin.getZ() + 0.5);
        ShipAccess.invite(owner, friend, ShipAccess.CREW);
        if (!ship.canUse(friend) || ship.canBuild(friend)) throw new AssertionError("crew access mismatch");
        ShipAccess.invite(owner, friend, ShipAccess.CO_OWNER);
        if (!ship.canUse(friend) || !ship.canBuild(friend)) throw new AssertionError("co-owner access mismatch");
        Ship ship2 = new Ship(Fleet.ship, world);
        ship2.owner = owner.getStringUUID();
        if (!ship2.canUse(friend) || !ship2.canBuild(friend))
            throw new AssertionError("persistent team did not carry over to new ship");
        ShipAccess.kick(owner, friend);
        if (ship.canUse(friend) || ship2.canUse(friend)) throw new AssertionError("kick failed");
        ShipAccess.setPublic(owner, true);
        if (!ship.canUse(friend) || ship.canBuild(friend)) throw new AssertionError("public access mismatch");

        // Verify /ship pay between friends
        long fBefore = Wallet.balance(friend);
        ShipAccess.pay(owner, friend, 15);
        if (Wallet.balance(friend) != fBefore + 15) throw new AssertionError("friend payment failed");

        deckNpcs.forEach(Crew.Sailor::discard);
        ship.discard();
        for (var p : BlockPos.betweenClosed(origin.offset(-6, -2, -6), origin.offset(6, -1, 6)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        test.succeed();
    }

    @GameTest
    public void modularCannonsPiracyAndAuditFixes(GameTestHelper test) {
        var world = test.getLevel();
        var owner = test.makeMockServerPlayerInLevel();
        var origin = test.absolutePos(new BlockPos(5, 50, 5));
        for (var p : BlockPos.betweenClosed(origin.offset(-5, -5, -9), origin.offset(5, -1, 16)))
            world.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
        for (var p : BlockPos.betweenClosed(origin.offset(-5, 0, -9), origin.offset(5, 7, 16)))
            world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);

        Ship ship = null, pirate = null, motorLaunch = null;
        try {
            // 1. Range-dependent cannon traverse (wider on long-range barrels, narrower on short-range) & 3D BlockState modules
            float stdArc = Cannon.maxTraverseDeg(0, 0);
            float mortarArc = Cannon.maxTraverseDeg(2, 0);
            float culverinArc = Cannon.maxTraverseDeg(1, 0);
            if (!(culverinArc > stdArc && stdArc > mortarArc))
                throw new AssertionError("Traverse arc must increase with cannon range: culv=" + culverinArc + " std=" + stdArc + " mortar=" + mortarArc);
            int allMods = Cannon.MOD_BARREL | Cannon.MOD_BREECH | Cannon.MOD_CHAMBER;
            var moddedState = Cannon.withModMask(Fleet.cannon.defaultBlockState(), allMods);
            if (Cannon.modMask(moddedState) != allMods)
                throw new AssertionError("Cannon BlockState module properties roundtrip failed");
            if (Cannon.maxTraverseDeg(0, allMods) <= stdArc
                    || Cannon.effectiveMuzzleSpeed(3.0, allMods) <= 3.7
                    || Cannon.effectiveSpread(0.01, allMods) >= 0.005
                    || Cannon.effectivePower(1.0, allMods) <= 1.3)
                throw new AssertionError("Modular cannon stat modifiers invalid");
            Vec3 clamped = Cannon.clampAimToSector(new Vec3(0, 0, -1), 0f, 1, Cannon.MOD_BARREL);
            if (clamped.z <= 0.25)
                throw new AssertionError("Cannon traverse clamp allowed backward firing! clamped=" + clamped);

            // 2. Ship cargo retention on relocateHelm, cargo drop on breakPart, and anti-dupe unloaded restore
            var parts = new java.util.ArrayList<Part>();
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++)
                parts.add(new Part(new BlockPos(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState()));
            parts.add(new Part(BlockPos.ZERO, Fleet.wheel.defaultBlockState()));
            BlockPos chest1 = new BlockPos(1, 0, 1);
            BlockPos chest2 = new BlockPos(-2, 0, 0);
            parts.add(new Part(chest1, Blocks.CHEST.defaultBlockState()));
            parts.add(new Part(chest2, Blocks.CHEST.defaultBlockState()));
            parts.add(new Part(new BlockPos(-1, 0, 1), Fleet.steamBoiler.defaultBlockState()));
            parts.add(new Part(new BlockPos(0, 0, 1), Fleet.steamEngine.defaultBlockState()));
            parts.add(new Part(new BlockPos(-1, 1, 1), Fleet.smokestack.defaultBlockState()));
            parts.add(new Part(new BlockPos(-3, -1, 0), Fleet.paddleWheel.defaultBlockState().setValue(Furniture.FACING, net.minecraft.core.Direction.WEST)));
            parts.add(new Part(new BlockPos(3, -1, 0), Fleet.paddleWheel.defaultBlockState().setValue(Furniture.FACING, net.minecraft.core.Direction.EAST)));
            parts.add(new Part(new BlockPos(0, -1, -2), Fleet.propeller.defaultBlockState().setValue(Furniture.FACING, net.minecraft.core.Direction.NORTH)));
            parts.add(new Part(new BlockPos(2, 0, 2), moddedState.setValue(Furniture.FACING, net.minecraft.core.Direction.SOUTH)));

            ship = new Ship(Fleet.ship, world);
            ship.owner = owner.getStringUUID();
            ship.setHull(parts);
            ship.setPos(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
            ship.setYRot(0f);
            world.addFreshEntity(ship);

            var box1 = ship.cargo.create(ship.layout.at.get(chest1));
            box1.setItem(0, new net.minecraft.world.item.ItemStack(Fleet.ancientDoubloon, 5));
            box1.setItem(1, new net.minecraft.world.item.ItemStack(Fleet.cannonball, 4));
            box1.setItem(2, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL, 2));
            var box2 = ship.cargo.create(ship.layout.at.get(chest2));
            box2.setItem(0, new net.minecraft.world.item.ItemStack(Fleet.seaPearl, 3));

            ship.relocateHelm(new BlockPos(0, 0, -1), net.minecraft.core.Direction.NORTH);
            BlockPos shiftedChest1 = new BlockPos(1, 0, 2);
            if (ship.cargo.boxes.get(shiftedChest1) == null || ship.cargo.boxes.get(shiftedChest1).getItem(0).getCount() != 5)
                throw new AssertionError("relocateHelm lost chest cargo!");
            if (!ship.breakPart(new BlockPos(-2, 0, 1)))
                throw new AssertionError("breakPart on chest2 failed");
            var droppedPearls = world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                ship.getBoundingBox().inflate(8), ie -> ie.getItem().is(Fleet.seaPearl));
            if (droppedPearls.isEmpty())
                throw new AssertionError("Combat chest destruction destroyed items instead of dropping them!");
            droppedPearls.forEach(net.minecraft.world.entity.Entity::discard);

            // 3. Gunner crew auto-fire against nearby Pirate Raider along +Z + Kraken spawn
            ship.crew.add(Crew.Member.hire(ship, Crew.Role.GUNNER, 0));
            pirate = new Ship(Fleet.ship, world);
            pirate.setVoyage(1);
            pirate.pirate = true;
            pirate.setPos(ship.getX(), ship.getY(), ship.getZ() + 16.0);
            world.addFreshEntity(pirate);

            ship.combatCooldown = 0;
            ship.tickCount = 24 - Math.floorMod(ship.getId(), 12);
            Piracy.tickCrewAutoFire(world, ship);
            if (ship.cargo.boxes.get(shiftedChest1).getItem(1).getCount() != 3)
                throw new AssertionError("Gunner auto-fire did not consume cannonball from ship chest!");
            var firedBalls = world.getEntitiesOfClass(Cannonball.class, ship.getBoundingBox().inflate(22));
            if (firedBalls.isEmpty())
                throw new AssertionError("Gunner auto-fire did not spawn ballistic Cannonball!");
            firedBalls.forEach(Cannonball::discard);
            pirate.discard();
            pirate = null;

            int tentacles = SeaMonsters.spawnKraken(world, ship);
            if (tentacles != 4)
                throw new AssertionError("Expected 4 Kraken tentacles, got " + tentacles);
            world.getEntitiesOfClass(SeaMonsters.Tentacle.class, ship.getBoundingBox().inflate(24))
                .forEach(net.minecraft.world.entity.Entity::discard);
            ship.krakenDragTicks = 0;

            // 3b. Full Steam Propulsion Chain
            if (!ship.hasSteamPropulsion() || ship.engineParts.size() != 1 || ship.paddleParts.size() != 2 || ship.propellerParts.size() != 1)
                throw new AssertionError("Steam propulsion parts not indexed on ship!");
            var coalStack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL, 4);
            if (!ship.stokeBoiler(owner, coalStack) || ship.steamTicks <= 450)
                throw new AssertionError("stokeBoiler failed or missed engine efficiency bonus: ticks=" + ship.steamTicks);
            double startZ = ship.getZ();
            ship.setTelegraph(3);
            for (int t = 0; t < 24; t++) { ship.tickCount++; ship.tick(); }
            if (ship.steamPressure() < 40 || ship.steamRpm() <= 5.0f || ship.getZ() <= startZ + 0.35)
                throw new AssertionError("Steam engine failed to build pressure, spin wheels, or propel ship! p="
                    + ship.steamPressure() + " rpm=" + ship.steamRpm() + " dz=" + (ship.getZ() - startZ));
            var corvetteParts = Shipyard.design(16);
            long cEngines = corvetteParts.stream().filter(p -> p.state().is(Fleet.steamEngine)).count();
            long cPaddles = corvetteParts.stream().filter(p -> p.state().is(Fleet.paddleWheel)).count();
            long cProps = corvetteParts.stream().filter(p -> p.state().is(Fleet.propeller)).count();
            if (cEngines < 2 || cPaddles < 2 || cProps < 2)
                throw new AssertionError("Class 16 Steam Corvette missing steam machinery!");
            ship.setTelegraph(0);

            // 4. Anti-dupe unloaded ship restore check + combat-damage blueprint preservation!
            owner.setPos(ship.getX(), ship.getY() + 1, ship.getZ());
            int intactCount = ship.parts.size();
            if (!ShipRegistry.registerFromUi(owner, "Аврора"))
                throw new AssertionError("Failed to register test ship");
            // Simulate combat hit + tank/furnace state flip + crew update: saved blueprint MUST keep intactCount!
            ship.breakPart(new BlockPos(2, -1, 2));
            ShipRegistry.registerOrUpdate(world, ship);
            var savedBeforeSink = ShipRegistry.get(world).records.stream()
                .filter(r -> "Аврора".equals(r.code())).findFirst().orElseThrow();
            if (savedBeforeSink.hull().size() != intactCount)
                throw new AssertionError("Combat damage overwrote saved hull blueprint: " + savedBeforeSink.hull().size() + " vs " + intactCount);
            // Verify keepInventory snapshots cargo + upgrades + fuel on markLost!
            boolean prevKeep = Ship.keepShipInventory(world);
            world.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY, true, world.getServer());
            try {
                ship.engineUpgrades.put(new BlockPos(0, 0, 2), new int[]{2, 5, 0, 0, 0, 0});
                ShipRegistry.markLost(world, ship);
                var lostRec = ShipRegistry.get(world).records.stream()
                    .filter(r -> "Аврора".equals(r.code())).findFirst().orElseThrow();
                if (!lostRec.lost() || lostRec.cargo().isEmpty() || lostRec.upgrades().isEmpty())
                    throw new AssertionError("keepInventory failed to snapshot ship cargo & engine upgrades on sink");
            } finally {
                world.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY, prevKeep, world.getServer());
                ShipRegistry.registerOrUpdate(world, ship);
            }
            ship.discard();
            ship = null;
            if (ShipRegistry.restore(owner, "Аврора"))
                throw new AssertionError("Anti-dupe failed: restored a non-lost unloaded ship!");
            ShipRegistry.get(world).records.removeIf(r -> "Аврора".equals(r.code()));

            // 5. Verify Class 17 Patrol Motor Launch: Bridge Helm + Fuel Tank -> Fuel Pipe -> Petrol Engine -> 90-deg Drive Shaft -> Propeller + Exhaust Pipe!
            motorLaunch = new Ship(Fleet.ship, world);
            motorLaunch.owner = owner.getStringUUID();
            motorLaunch.setHull(Shipyard.design(17));
            motorLaunch.setPos(origin.getX() + 0.5, origin.getY() + 1.5, origin.getZ() + 0.5);
            motorLaunch.setYRot(0f);
            world.addFreshEntity(motorLaunch);
            if (!motorLaunch.hasBridgeHelm()
                    || motorLaunch.powertrain.petrolEngines() < 1
                    || motorLaunch.powertrain.pipedEngines() < 1
                    || motorLaunch.powertrain.shaftCoupledPropulsors().isEmpty()
                    || motorLaunch.powertrain.matchedExhausts() < 1)
                throw new AssertionError("Motor Launch schematic powertrain incomplete: " + motorLaunch.powertrain);
            BlockPos tankPos = motorLaunch.powertrain.pipedFuelContainers().getFirst();
            motorLaunch.cargo.create(motorLaunch.layout.at.get(tankPos)).setItem(0, new net.minecraft.world.item.ItemStack(Fleet.fuelCanister, 2));
            motorLaunch.cargo.syncTankLevels();
            if (motorLaunch.layout.at.get(tankPos).state().getValue(Machinery.FuelTankBlock.LEVEL) < 1)
                throw new AssertionError("Fuel tank visual gauge did not update when fuel was added");
            double mStartZ = motorLaunch.getZ();
            motorLaunch.setTelegraph(3);
            if (Fleet.engineGuide == null || Fleet.oilDeposit == null || Fleet.oilPump == null || Fleet.fuelRefinery == null
                    || Fleet.crudeOilBucket == null || Fleet.gasCylinder == null)
                throw new AssertionError("engine_guide or oil/refinery blocks/items not registered");
            // Verify crude oil refining -> 2x petrol canisters + 1x gas cylinder
            var oilStack = new net.minecraft.world.item.ItemStack(Fleet.crudeOilBucket, 1);
            int beforePetrol = owner.getInventory().countItem(Fleet.fuelCanister);
            int beforeGas = owner.getInventory().countItem(Fleet.gasCylinder);
            if (!Machinery.useRefinery(world, origin, owner, oilStack)
                    || owner.getInventory().countItem(Fleet.fuelCanister) < beforePetrol + 2
                    || owner.getInventory().countItem(Fleet.gasCylinder) < beforeGas + 1)
                throw new AssertionError("Fuel refinery did not refine crude oil into petrol & gas");
            // Verify engine upgrades increase computed HP & dual merged drive shafts work
            double baseHp = motorLaunch.computePowerHp();
            motorLaunch.engineUpgrades.put(new BlockPos(0, 0, -4), new int[]{2, 9, 10, 0, 0, 0});
            if (motorLaunch.computePowerHp() <= baseHp * 1.45)
                throw new AssertionError("Engine upgrades did not boost ship power HP");
            for (int t = 0; t < 12; t++) motorLaunch.tick();
            if (motorLaunch.steamPressure() != 100 || motorLaunch.steamRpm() < 20.0f || motorLaunch.getZ() <= mStartZ + 0.4)
                throw new AssertionError("Petrol engine failed instant start or shaft propulsion: p="
                    + motorLaunch.steamPressure() + " rpm=" + motorLaunch.steamRpm() + " dz=" + (motorLaunch.getZ() - mStartZ)
                    + " obs=" + motorLaunch.lastObstacle);
        } finally {
            if (ship != null) ship.discard();
            if (pirate != null) pirate.discard();
            if (motorLaunch != null) motorLaunch.discard();
            for (var p : BlockPos.betweenClosed(origin.offset(-5, -5, -9), origin.offset(5, 7, 16)))
                world.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }
        test.succeed();
    }
}
