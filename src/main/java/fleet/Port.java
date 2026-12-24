package fleet;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.*;

final class Port extends Block {
    static final IntegerProperty SIZE = IntegerProperty.create("size",1,5);
    Port(Properties settings) {
        super(settings);
        registerDefaultState(defaultBlockState().setValue(SIZE,1));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(SIZE);
    }

    record Order(BlockPos desk, int action, String ship, int quote, int tier, String market) implements CustomPacketPayload {
        static final Type<Order> TYPE = new Type<>(Fleet.id("order"));
        static final StreamCodec<RegistryFriendlyByteBuf, Order> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,Order::desk, ByteBufCodecs.VAR_INT,Order::action,
            ByteBufCodecs.stringUtf8(40), Order::ship, ByteBufCodecs.VAR_INT,Order::quote,
            ByteBufCodecs.VAR_INT,Order::tier,ByteBufCodecs.stringUtf8(512),Order::market,Order::new);
        @Override public Type<Order> type() { return TYPE; }
    }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(Order.TYPE, Order.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Order.TYPE, Order.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Order.TYPE, (order, ctx) -> {
            var player = ctx.player();
            if (!player.isSpectator() && (order.desk.closerToCenterThan(player.position(),6)
                    || HarborNpc.nearby(player,order.desk)) && player.level().isLoaded(order.desk)
                    && player.level().getBlockState(order.desk).is(Fleet.port))
                trade(player,order);
        });
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) open(serverPlayer,pos);
        return InteractionResult.SUCCESS;
    }

    private static Ship nearest(ServerPlayer player, BlockPos desk) {
        return player.level().getEntitiesOfClass(Ship.class, new AABB(desk).inflate(64),
            s -> !s.isRemoved() && s.voyage < 0 && s.ownedBy(player) && s.position().closerThan(desk.getCenter(), 64))
            .stream().min(Comparator.comparingDouble(s -> s.position().distanceToSqr(desk.getCenter()))).orElse(null);
    }

    static int value(Ship ship) {
        double score = 0;
        for (Part p : ship.parts) {
            var st = p.state();
            if (Cannon.isCannon(st)) score += st.is(Fleet.heavyMortar) ? 9.0 : st.is(Fleet.longCannon) ? 7.5 : 5.5;
            else if (st.is(Fleet.figurehead)) score += 6.0;
            else if (st.is(Fleet.cutwater) || st.is(Fleet.gallery)) score += 1.6;
            else if (st.is(Fleet.pump) || st.is(Fleet.winch) || st.is(Fleet.anchor) || (Fleet.bridgeHelm != null && st.is(Fleet.bridgeHelm))) score += 3.4;
            else if (Machinery.isBoilerOrEngine(st)) score += 6.5;
            else if (Machinery.isPropulsor(st)) score += 4.0;
            else if (Machinery.isFuelTankOrBunker(st)) score += 3.0;
            else if (Machinery.isConduit(st) || (Fleet.exhaustPipe != null && st.is(Fleet.exhaustPipe))
                    || (Fleet.smokestack != null && st.is(Fleet.smokestack)) || (Fleet.oarlock != null && st.is(Fleet.oarlock))) score += 1.2;
            else if (Sail.isSail(st)) score += 1.0;
            else if (Mast.isMast(st)) score += 0.75;
            else if (st.is(Blocks.IRON_BLOCK)) score += 1.5;
            else score += 0.22;
        }
        if (ship.plundered) score *= 0.55; // Already stripped of cargo/fittings during boarding
        return Math.max(4, (int) Math.round(score));
    }

    static void open(ServerPlayer player, BlockPos pos) {
        open(player,pos,0);
    }

    static void open(ServerPlayer player, BlockPos pos,int speaker) {
        if (Kingdoms.hasBuilding(player.level(), pos, 1)) { // Inn heals & feeds tired sailors visiting port!
            if (player.getFoodData().needsFood()) player.getFoodData().eat(4, 0.5f);
            if (player.getHealth() < player.getMaxHealth()) player.heal(4.0f);
        }
        Ship s = nearest(player,pos);
        int tier = Math.min(3,player.level().getBlockState(pos).getValue(SIZE));
        var eco = Economy.get(player.level());
        eco.ensureRivals();
        // Positive quote = registered ship appraisal; negative quote = unregistered player-built ship appraisal (both directly sellable!)
        int quote = s == null ? 0 : (s.registered ? value(s) : -value(s));
        ServerPlayNetworking.send(player,new Order(pos,speaker,s==null ? "" : s.getStringUUID(),
            quote,tier,
            eco.town(player.level(),pos).snapshot(player.getStringUUID(), eco, s)));
    }

    static boolean pay(ServerPlayer player, Item item, int count) {
        var inv = player.getInventory();
        if (inv.countItem(item)<count) return false;
        int left = count;
        for (int i=0;i<inv.getContainerSize() && left>0;i++)
            if (inv.getItem(i).is(item)) left -= inv.removeItem(i,left).getCount();
        inv.setChanged();
        return true;
    }

    static void trade(ServerPlayer player, Order order) {
        BlockPos pos = order.desk;
        int tier = Math.min(3,player.level().getBlockState(pos).getValue(SIZE));
        int action = order.action;
        if(action>=30 && action<50) { Exchange.get(player.level()).handle(player,order); return; }
        var economy=Economy.get(player.level());
        economy.ensureRivals();
        var city=economy.town(player.level(),pos);
        String id=player.getStringUUID();
        int rel = Kingdoms.playerRelation(player.level(), player, pos);
        int stars = Piracy.wantedStars(player);
        boolean corsairHaven = Piracy.isCorsairPort(player.level(), pos, id);
        if (action != 94 && action != 60 && !corsairHaven) {
            if (rel == Kingdoms.WAR) { Helm.fail(player, "atWarPort"); return; }
            if (stars >= 2) { Helm.fail(player, "wantedEmbargo"); return; }
        }
        double allyDiscount = rel == Kingdoms.ALLY ? 0.85 : 1.0;
        Ship near=nearest(player,pos);
        if (!city.snapshot(id,economy,near).equals(order.market) && !city.snapshot(id).equals(order.market)) {
            Helm.fail(player,"changed"); return;
        }
        if (action==1 || action==2) {
            Ship ship = nearest(player,pos);
            if (ship==null || !ship.getStringUUID().equals(order.ship) || ship.isVehicle()) {
                Helm.fail(player,"changed"); return;
            }
            if (action==1 && !ship.registered) {
                if (!Wallet.change(player,-2)) { Helm.fail(player,"payment"); return; }
                ship.registered = true;
                ShipRegistry.registerOrUpdate(player.level(), ship);
                player.sendSystemMessage(Component.translatable("fleet.registered",ship.number()));
            } else if (action==2 && Math.abs(order.quote)==value(ship)) {
                // Allow selling ANY player-built or purchased ship (whether registered or unregistered!)
                if(ship.cargo.busy() || ship.cargo.loaded() || !ship.berths.empty() || ship.mooring.active()) {
                    Helm.fail(player,"busy"); return;
                }
                if (!player.level().getEntitiesOfClass(Player.class,
                        ship.extent().inflate(.25, 1.5, .25), e -> !e.isSpectator() && Course.aboard(e) == ship).isEmpty()) {
                    Helm.fail(player,"clear"); return;
                }
                int payout = value(ship);
                if (ship.registered) ShipRegistry.remove(player.level(), ship);
                ship.discard();
                Wallet.change(player, payout);
                player.sendSystemMessage(Component.translatable("fleet.shipSoldOk", payout));
            }
        } else if ((action>=3 && action<=5) || (action>=70 && action<=73) || (action>=101 && action<=100+Shipyard.CLASSES)) {
            int size = action>=101 ? (action-100) : (action<=5 ? (action-2) : (action-66));
            if (size > Shipyard.maxClassForTier(tier)) { Helm.fail(player,"changed"); return; }
            Ship ship = Shipyard.prepare(player,pos,size);
            if (ship==null) { Helm.fail(player,"berth"); return; }
            int cost = Math.max(4, (int) Math.round(price(size) * allyDiscount));
            if (!Wallet.change(player,-cost)) { Helm.fail(player,"payment"); return; }
            if (!player.level().addFreshEntity(ship)) {
                Wallet.change(player,cost);
                Helm.fail(player,"berth"); return;
            }
            if (ship.powertrain.hasAnyPower()) {
                ship.steamTicks = 4400;
                ItemStack starterFuel = ship.powertrain.petrolEngines() > 0 || ship.powertrain.gasEngines() > 0
                    ? new ItemStack(Fleet.fuelCanister, 8)
                    : new ItemStack(Items.COAL, 24);
                for (var p : ship.parts) {
                    if (Machinery.isFuelTankOrBunker(p.state()) || Cargo.holds(p.state())) {
                        ship.cargo.create(p).setItem(0, starterFuel);
                        ship.cargo.weigh();
                        break;
                    }
                }
            }
            city.trade++;
            city.collectTax(cost);
            ShipRegistry.registerOrUpdate(player.level(), ship);
            ShipRegistry.guide(player, ship);
            player.sendSystemMessage(Component.translatable("fleet.delivery",ship.number(),
                ship.blockPosition().getX(),ship.blockPosition().getZ()));
        } else if ((action>=6 && action<=11) || (action>=50 && action<=55)) {
            boolean sell = action<9 || (action>=50 && action<=52);
            int good = action<=11 ? (action-6)%3 : 3 + (action-50)%3;
            var item = Economy.goodItem(good);
            int count = Economy.BATCH_COUNT[good];
            if (sell) {
                if (city.stock[good]>=city.cap() || !pay(player,item,count)) { Helm.fail(player,"payment"); return; }
                Wallet.change(player,city.price(good));
                city.stock[good]++;
            } else {
                int buyPrice = Math.max(1, (int) Math.round(city.buy(good) * allyDiscount));
                if (city.stock[good]<=0 || !Wallet.change(player,-buyPrice)) { Helm.fail(player,"payment"); return; }
                player.getInventory().placeItemBackInInventory(new ItemStack(item,count));
                city.stock[good]--;
                city.collectTax(buyPrice);
            }
        } else if (action==12) {
            if (city.stock[2]<=0 || city.stock[1]>=city.cap() || !pay(player,Items.OAK_LOG,16)) { Helm.fail(player,"payment"); return; }
            city.stock[1]+=2;
            city.stock[2]--;
            player.getInventory().placeItemBackInInventory(new ItemStack(Fleet.sail,4));
        } else if (action==13 || action==14) {
            if (economy.isBankrupt(id) || city.offices.containsKey(id) || !Wallet.change(player,-20)) { Helm.fail(player,"payment"); return; }
            city.offices.put(id,new Economy.Office(action-12));
        } else if (action==15) {
            var office=city.offices.get(id);
            if (office==null || office.income==0) return;
            Wallet.change(player,office.income);
            office.income=0;
        } else if (action==16) {
            if (pay(player,Fleet.ancientDoubloon,1)) { Wallet.change(player,25); player.sendSystemMessage(Component.translatable("fleet.soldTreasure",25)); }
            else if (pay(player,Fleet.seaPearl,1)) { Wallet.change(player,15); player.sendSystemMessage(Component.translatable("fleet.soldTreasure",15)); }
            else if (pay(player,Fleet.seaAmber,1)) { Wallet.change(player,12); player.sendSystemMessage(Component.translatable("fleet.soldTreasure",12)); }
            else if (pay(player,Items.EMERALD,1)) { Wallet.change(player,5); }
            else { Helm.fail(player,"payment"); return; }
        } else if (action==17) {
            if (!city.governor.isEmpty() || !Wallet.change(player,-50)) { Helm.fail(player,"payment"); return; }
            city.governor=id;
        } else if (action==18) {
            var office=city.offices.get(id);
            if(office==null || office.staff>=3 || !Wallet.change(player,-10)) { Helm.fail(player,"payment"); return; }
            office.staff++;
            HarborGrowth.spawnOfficeStaff(player.level(), pos, city);
        } else if(action==19 || (action>=80 && action<=85)) {
            var ship=nearest(player,pos);
            var role = action == 19 ? Crew.Role.SAILOR : Crew.Role.byOrdinal(action - 80);
            if (ship != null && ship.crew.isEmpty() && ship.sailors > 0) ship.ensureCrewFromLegacy();
            if(ship==null || !ship.getStringUUID().equals(order.ship) || ship.crew.size()>=Crew.MAX_CREW ||
                !Wallet.change(player,-role.hireCost)) { Helm.fail(player,"payment"); return; }
            var member = Crew.Member.hire(ship, role, ship.crew.size());
            if (Kingdoms.hasBuilding(player.level(), pos, 0)) { // Tavern bonus: veteran recruits with high morale!
                member.gainXp(105);
                member.mood = 95;
            }
            ship.crew.add(member);
            ship.syncCrewMirror();
            Crew.syncEntities(player.level(), ship);
            if(ship.registered) ShipRegistry.registerOrUpdate(player.level(), ship);
            player.sendSystemMessage(Component.translatable("fleet.hiredMember",
                member.summaryLine(), ship.number()));
        } else if(action==20 && city.governor.equals(id)) {
            Wallet.change(player,city.treasury);
            city.treasury=0;
        } else if(action==21 && city.governor.equals(id)) {
            city.governor="";
        } else if(action==22) {
            var ship=nearest(player,pos);
            if(ship==null || !ship.getStringUUID().equals(order.ship) || !ship.registered || ship.insured) {
                Helm.fail(player,"changed"); return;
            }
            int baseInsure = Math.max(3, value(ship)*15/100);
            int cost = Kingdoms.hasBuilding(player.level(), pos, 5) ? Math.max(2, baseInsure * 70 / 100) : baseInsure; // Temple -30% insurance!
            if(!Wallet.change(player,-cost)) { Helm.fail(player,"payment"); return; }
            ship.insured=true;
            ship.insuredValue=value(ship);
            ShipRegistry.registerOrUpdate(player.level(), ship);
            player.sendSystemMessage(Component.translatable("fleet.insuredOk", ship.number(), ship.insuredValue*80/100));
        } else if(action==23) {
            if(city.warehouse>=3 || !Wallet.change(player,-Economy.WAREHOUSE_COST)) { Helm.fail(player,"payment"); return; }
            city.warehouse++;
            player.sendSystemMessage(Component.translatable("fleet.warehouseUp", city.warehouse, city.cap()));
        } else if(action==24 && city.governor.equals(id)) {
            city.taxRate = city.taxRate==5 ? 10 : city.taxRate==10 ? 15 : 5;
        } else if(action==25) {
            int debt = economy.loans.getOrDefault(id, 0);
            int maxLoan = Kingdoms.hasBuilding(player.level(), pos, 2) ? Economy.LOAN_MAX * 3 / 2 : Economy.LOAN_MAX; // Bank +50% credit limit!
            if(economy.isBankrupt(id) || debt + Economy.LOAN_STEP > maxLoan) { Helm.fail(player,"loanLimit"); return; }
            economy.loans.put(id, debt + Economy.LOAN_STEP);
            Wallet.change(player, Economy.LOAN_STEP);
            player.sendSystemMessage(Component.translatable("fleet.loanTaken", Economy.LOAN_STEP, debt + Economy.LOAN_STEP));
        } else if(action==26) {
            int debt = economy.loans.getOrDefault(id, 0);
            if(debt<=0) return;
            int pay = Math.min(debt, Economy.LOAN_STEP);
            if(!Wallet.change(player, -pay)) { Helm.fail(player,"payment"); return; }
            int left = debt - pay;
            if(left<=0) {
                economy.loans.remove(id);
                var comp = economy.companies.get(id);
                if(comp!=null && comp.bankrupt) comp.bankrupt=false;
            } else economy.loans.put(id, left);
            player.sendSystemMessage(Component.translatable("fleet.loanPaid", pay, left));
        } else if(action==27) {
            long fleetCount = economy.routes.stream().filter(r -> id.equals(r.owner)).count();
            if(economy.isBankrupt(id) || fleetCount>=3) { Helm.fail(player,"fleetLimit"); return; }
            var route = economy.planRoute(id, pos.asLong());
            if(route==null) { Helm.fail(player,"needPort"); return; }
            if(!Wallet.change(player, -Economy.FLEET_CHARTER_COST)) { Helm.fail(player,"payment"); return; }
            economy.routes.add(route);
            economy.dispatchCaravan(player.level(), route);
            player.sendSystemMessage(Component.translatable("fleet.fleetSent",
                Component.translatable("fleet.good"+route.good)));
        } else if(action==28) {
            var it = economy.routes.iterator();
            boolean removed = false;
            while(it.hasNext()) {
                var r = it.next();
                if(id.equals(r.owner)) {
                    if(!r.shipUuid.isEmpty()) {
                        var e = player.level().getEntity(UUID.fromString(r.shipUuid));
                        if(e instanceof Ship s) s.discard();
                    }
                    it.remove();
                    removed = true;
                    break;
                }
            }
            if(!removed) return;
            player.sendSystemMessage(Component.translatable("fleet.fleetRecalled"));
        } else if(action==60 && city.governor.equals(id)) {
            var kd = Kingdoms.get(player.level());
            int nextRel = kd.cycleDiplomacy(kd.realmForPort(pos));
            player.sendSystemMessage(Component.translatable("fleet.diplomacyChanged",
                Component.translatable("fleet.rel" + nextRel)));
        } else if(action>=61 && action<=66) {
            Kingdoms.buildCivic(player, pos, action - 61);
        } else if (action == 90) { // Charter 4 physical heavy cargo crates
            var piracy = Piracy.get(player.level());
            if (piracy.freights.containsKey(id)) { Helm.fail(player, "freightActive"); return; }
            if (!Wallet.change(player, -Piracy.FREIGHT_DEPOSIT)) { Helm.fail(player, "payment"); return; }
            piracy.freights.put(id, new Piracy.Freight(pos.asLong(), 4));
            piracy.setDirty();
            player.getInventory().placeItemBackInInventory(new ItemStack(Fleet.cargoCrate, 4));
            player.sendSystemMessage(Component.translatable("fleet.freightTaken", 4));
        } else if (action == 91) { // Deliver heavy cargo crates from ship hold or inventory to another port
            var piracy = Piracy.get(player.level());
            var fr = piracy.freights.get(id);
            if (fr == null) { Helm.fail(player, "noFreight"); return; }
            BlockPos orig = BlockPos.of(fr.originPort());
            double dist = Math.sqrt(orig.distSqr(pos));
            if (dist < 100.0) { Helm.fail(player, "freightTooClose"); return; }
            int delivered = 0;
            if (near != null) {
                delivered += near.cargo.removeMatching(st -> st.is(Fleet.cargoCrate.asItem()), 16);
            }
            while (delivered < 16 && pay(player, Fleet.cargoCrate.asItem(), 1)) delivered++;
            if (delivered <= 0) { Helm.fail(player, "noFreight"); return; }
            int perCrate = Math.clamp(18 + (int) (dist / 22.0), 22, 60);
            int payout = delivered * perCrate;
            Wallet.change(player, payout);
            city.trade += 2;
            city.collectTax(payout);
            if (delivered >= fr.crates()) piracy.freights.remove(id);
            else piracy.freights.put(id, new Piracy.Freight(fr.originPort(), fr.crates() - delivered));
            piracy.setDirty();
            player.sendSystemMessage(Component.translatable("fleet.freightDelivered", delivered, payout));
        } else if (action == 92) { // Buy contraband chest (requires Corsair cove or Pirate office)
            if (!corsairHaven) { Helm.fail(player, "needPiratePort"); return; }
            if (!Wallet.change(player, -Piracy.CONTRABAND_BUY)) { Helm.fail(player, "payment"); return; }
            player.getInventory().placeItemBackInInventory(new ItemStack(Fleet.contrabandChest, 1));
            player.sendSystemMessage(Component.translatable("fleet.contrabandBought"));
        } else if (action == 93) { // Smuggle & sell contraband chest
            if (corsairHaven) { Helm.fail(player, "smuggleOtherPort"); return; }
            boolean took = near != null && near.cargo.removeMatching(st -> st.is(Fleet.contrabandChest), 1) > 0;
            if (!took && !pay(player, Fleet.contrabandChest, 1)) { Helm.fail(player, "payment"); return; }
            if (player.level().getRandom().nextInt(5) == 0) { // 20% customs patrol bust!
                var piracy = Piracy.get(player.level());
                int nextStars = Math.min(5, piracy.wanted.getOrDefault(id, 0) + 1);
                piracy.wanted.put(id, nextStars);
                piracy.setDirty();
                player.sendSystemMessage(Component.translatable("fleet.contrabandCaught", "★".repeat(nextStars)));
            } else {
                Wallet.change(player, Piracy.CONTRABAND_SELL);
                player.sendSystemMessage(Component.translatable("fleet.contrabandSold", Piracy.CONTRABAND_SELL));
            }
        } else if (action == 94) { // Pay amnesty fine / bribe to clear Wanted level
            var piracy = Piracy.get(player.level());
            int cur = piracy.wanted.getOrDefault(id, 0);
            if (cur <= 0) { player.sendSystemMessage(Component.translatable("fleet.wantedClean")); return; }
            int fine = cur * (corsairHaven ? 12 : 20);
            if (!Wallet.change(player, -fine)) { Helm.fail(player, "payment"); return; }
            piracy.wanted.remove(id);
            piracy.setDirty();
            player.sendSystemMessage(Component.translatable("fleet.wantedCleared", fine));
        } else if (action == 95) { // Buy Royal Letter of Marque (legal privateering against WAR kingdoms)
            if (!Wallet.change(player, -Piracy.MARQUE_COST)) { Helm.fail(player, "payment"); return; }
            player.getInventory().placeItemBackInInventory(new ItemStack(Fleet.letterOfMarque, 1));
            player.sendSystemMessage(Component.translatable("fleet.marqueBought"));
        } else return;
        if (action == 1 || action == 2 || (action >= 6 && action <= 12) || (action >= 50 && action <= 55)) {
            city.trade++;
        }
        economy.setDirty();
        ShipRegistry.sync(player);
    }

    static int price(int size) { return Shipyard.price(size); }
}



