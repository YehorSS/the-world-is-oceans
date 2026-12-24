package fleet;

import com.google.gson.Gson;
import com.mojang.serialization.Codec;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.*;

final class Economy extends SavedData {
    static final int GOODS = 6;
    static final int LOAN_STEP = 50, LOAN_MAX = 200, LOAN_RATE = 5;
    static final int FLEET_CHARTER_COST = 40, WAREHOUSE_COST = 25;
    static final int[] BATCH_COUNT = {6, 8, 4, 4, 16, 4};
    static final int[] BASE_PRICE = {3, 3, 4, 5, 3, 6};

    static Item goodItem(int i) {
        return switch (Math.floorMod(i, GOODS)) {
            case 0 -> Items.COD;
            case 1 -> Items.OAK_LOG;
            case 2 -> Fleet.sail.asItem();
            case 3 -> Items.IRON_INGOT;
            case 4 -> Items.OAK_PLANKS;
            default -> Items.LANTERN;
        };
    }

    static final Gson JSON = new Gson();
    private static final Codec<City> CITY = Codec.STRING.xmap(s -> JSON.fromJson(s, City.class), JSON::toJson);
    private static final Codec<Route> ROUTE = Codec.STRING.xmap(s -> JSON.fromJson(s, Route.class), JSON::toJson);
    private static final Codec<Company> COMPANY = Codec.STRING.xmap(s -> JSON.fromJson(s, Company.class), JSON::toJson);
    private static final Codec<Economy> CURRENT = com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
        Codec.unboundedMap(Codec.STRING, Codec.LONG).fieldOf("accounts").forGetter(e -> e.accounts),
        Codec.unboundedMap(Codec.STRING.xmap(Long::valueOf, String::valueOf), CITY)
            .fieldOf("towns").forGetter(e -> e.towns),
        Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("loans", Map.of()).forGetter(e -> e.loans),
        ROUTE.listOf().optionalFieldOf("routes", List.of()).forGetter(e -> e.routes),
        Codec.unboundedMap(Codec.STRING, COMPANY).optionalFieldOf("companies", Map.of()).forGetter(e -> e.companies)
    ).apply(i, Economy::new));

    private record OldMarkets(Map<String, Long> accounts, Map<Long, City> towns) {
        static Economy read(String s) {
            var old = JSON.fromJson(s, OldMarkets.class);
            return new Economy(old.accounts == null ? Map.of() : old.accounts,
                old.towns == null ? Map.of() : old.towns, Map.of(), List.of(), Map.of());
        }
    }

    static final Codec<Economy> CODEC = Codec.withAlternative(CURRENT,
        Codec.STRING.xmap(OldMarkets::read, JSON::toJson));
    private static final SavedDataType<Economy> TYPE = new SavedDataType<>(Fleet.id("markets"), Economy::new, CODEC, null);

    final Map<String, Long> accounts = new HashMap<>();
    final Map<Long, City> towns = new HashMap<>();
    final Map<String, Integer> loans = new HashMap<>();
    final List<Route> routes = new ArrayList<>();
    final Map<String, Company> companies = new HashMap<>();
    private long nextMacro;

    Economy() {}
    Economy(Map<String, Long> accounts, Map<Long, City> towns, Map<String, Integer> loans,
            List<Route> routes, Map<String, Company> companies) {
        this.accounts.putAll(accounts);
        this.towns.putAll(towns);
        this.loans.putAll(loans);
        this.routes.addAll(routes);
        this.companies.putAll(companies);
        for (var e : this.towns.entrySet()) e.getValue().ensure(e.getKey());
    }

    static Economy get(ServerLevel level) {
        var eco = level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
        eco.ensureRivals();
        return eco;
    }

    static class Office {
        int kind, income, staff;
        Office(int kind) { this.kind = kind; }
    }

    static class Route {
        String id, owner;
        long from, to;
        int good, amount, progress, duration;
        boolean inTransit;
        String shipUuid = "";
        Route() {}
        Route(String id, String owner, long from, long to, int good, int amount, int duration) {
            this.id = id;
            this.owner = owner;
            this.from = from;
            this.to = to;
            this.good = good;
            this.amount = amount;
            this.duration = Math.max(2, duration);
        }
    }

    static class Company {
        String id, name;
        int capital, profit;
        boolean rival, bankrupt;
        int reviveIn;
        Company() {}
        Company(String id, String name, int capital, boolean rival) {
            this.id = id;
            this.name = name;
            this.capital = capital;
            this.rival = rival;
        }
    }

    static class City {
        String governor = "";
        int stage, trade, expansion, cycles, treasury, north;
        int crewMask;
        int wingMask;
        int warehouse;
        int taxRate = 5;
        int exportGood = -1, importGood = -1;
        long next;
        int[] stock = {12, 12, 12, 10, 14, 8};
        Map<String, Office> offices = new HashMap<>();

        City(int tier, long now) {
            stage = tier - 1;
            north = HarborPlan.back(tier);
            next = now + 1200;
        }

        void ensure(long key) {
            if (stock == null || stock.length < GOODS) {
                int[] nextStock = {12, 12, 12, 10, 14, 8};
                if (stock != null) System.arraycopy(stock, 0, nextStock, 0, Math.min(stock.length, GOODS));
                stock = nextStock;
            }
            if (taxRate <= 0 || taxRate > 20) taxRate = 5;
            if (exportGood < 0 || exportGood >= GOODS || importGood < 0 || importGood >= GOODS || exportGood == importGood) {
                int h = Long.hashCode(key * 31L + 17L);
                exportGood = Math.floorMod(h, GOODS);
                importGood = Math.floorMod(exportGood + 1 + Math.floorMod(h >>> 4, GOODS - 1), GOODS);
            }
            if (offices == null) offices = new HashMap<>();
        }

        int tier() { return Math.min(3, stage + 1); }
        int target() { return 12 + stage * 3 + warehouse * 4; }
        int cap() { return 48 + stage * 16 + warehouse * 32; }

        int price(int i) {
            int idx = Math.floorMod(i, GOODS);
            int base = BASE_PRICE[idx] + (target() - stock[idx]) / 3;
            if (idx == exportGood) base -= 1;
            if (idx == importGood) base += 2;
            return Math.clamp(base, 1, 14);
        }

        int buy(int i) { return price(i) + 1; }
        int goal() { return 16 * (stage + 1); }

        int collectTax(int gross) {
            if (gross <= 0) return 0;
            int tax = Math.max(1, gross * taxRate / 100);
            treasury += tax;
            return tax;
        }

        String snapshot(String owner, Economy eco, Ship ship) {
            ensure(0);
            var office = offices.get(owner);
            int loan = eco == null ? 0 : eco.loans.getOrDefault(owner, 0);
            int fleetCount = eco == null ? 0 : (int) eco.routes.stream().filter(r -> owner.equals(r.owner)).count();
            int totalRoutes = eco == null ? 0 : eco.routes.size();
            int insured = ship != null && ship.insured ? 1 : 0;
            int insureCost = ship == null ? 0 : Math.max(3, Port.value(ship) * 15 / 100);
            int rivalsActive = eco == null ? 0 : (int) eco.companies.values().stream().filter(c -> c.rival && !c.bankrupt).count();
            int bankrupt = eco != null && eco.isBankrupt(owner) ? 1 : 0;
            int otherPorts = eco == null ? 0 : Math.max(0, eco.towns.size() - 1);
            // Keep indices 0..9 identical to 1.3.0, append 1.4.0 economy fields after index 9.
            return stage + "," + trade + "," + stock[0] + "," + stock[1] + "," + stock[2] + "," +
                (office == null ? "0,0,0" : office.kind + "," + office.income + "," + office.staff) + "," +
                (governor.isEmpty() ? 0 : governor.equals(owner) ? 1 : 2) + "," + treasury + "," +
                stock[3] + "," + stock[4] + "," + stock[5] + "," +
                exportGood + "," + importGood + "," + warehouse + "," + taxRate + "," +
                loan + "," + fleetCount + "," + totalRoutes + "," + insured + "," + insureCost + "," +
                rivalsActive + "," + bankrupt + "," + otherPorts;
        }

        String snapshot(String owner) { return snapshot(owner, null, null); }

        void cycle(Random random, int rivalCount) {
            ensure(0);
            cycles++;
            int limit = cap();
            // Raw extraction & export specialization
            stock[exportGood] = Math.min(limit, stock[exportGood] + 2 + (warehouse > 0 ? 1 : 0));
            if (stock[0] < target()) stock[0] = Math.min(limit, stock[0] + 1);
            if (stock[1] < target()) stock[1] = Math.min(limit, stock[1] + 1);
            if (stock[3] < target() && random.nextBoolean()) stock[3] = Math.min(limit, stock[3] + 1);

            // Production chains: logs -> planks, logs -> sails, iron + planks -> lanterns
            int throughput = 1 + (warehouse >= 2 ? 1 : 0);
            for (int t = 0; t < throughput; t++) {
                if (stock[1] > 1 && stock[4] + 2 <= limit) { stock[1]--; stock[4] += 2; }
                if (stock[1] > 0 && stock[2] < limit) { stock[1]--; stock[2]++; }
                if (stock[3] > 0 && stock[4] > 0 && stock[5] < limit) { stock[3]--; stock[4]--; stock[5]++; }
            }

            // Local consumption & import demand
            if (stock[0] > 0) stock[0]--;
            if (stock[importGood] > 0) stock[importGood] = Math.max(0, stock[importGood] - 2);
            if (stock[0] > 0 && stock[1] > 0) trade++;

            // Offices with competition pressure
            int competitors = Math.max(1, offices.size() + rivalCount);
            int cargo = random.nextInt(GOODS);
            for (var office : offices.values()) {
                if (office.kind == 1 && stock[cargo] < target()) {
                    stock[cargo] = Math.min(limit, stock[cargo] + 1);
                    int gain = Math.max(1, (2 + office.staff) * 2 / (competitors + 1));
                    int tax = collectTax(gain);
                    office.income = Math.min(128, office.income + Math.max(1, gain - tax));
                    trade++;
                } else if (office.kind == 2 && stock[cargo] >= 3 && random.nextInt(3) == 0) {
                    stock[cargo] -= 2;
                    int gain = Math.max(1, (3 + office.staff) * 2 / (competitors + 1));
                    office.income = Math.min(128, office.income + gain);
                    trade = Math.max(0, trade - 1);
                }
            }
        }
    }

    void ensureRivals() {
        companies.computeIfAbsent("rival_east", k -> new Company(k, "fleet.rival.east", 120, true));
        companies.computeIfAbsent("rival_north", k -> new Company(k, "fleet.rival.north", 110, true));
    }

    boolean isBankrupt(String owner) {
        var c = companies.get(owner);
        return c != null && c.bankrupt;
    }

    City town(ServerLevel level, BlockPos pos) {
        var city = towns.computeIfAbsent(pos.asLong(), ignored -> {
            setDirty();
            var c = new City(level.getBlockState(pos).getValue(Port.SIZE), level.getGameTime());
            c.ensure(pos.asLong());
            return c;
        });
        city.ensure(pos.asLong());
        return city;
    }

    /** Pick the most profitable destination port and good from origin. */
    Route planRoute(String owner, long fromKey) {
        City origin = towns.get(fromKey);
        if (origin == null || towns.size() < 2) return null;
        origin.ensure(fromKey);
        long bestTo = 0;
        int bestGood = origin.exportGood;
        int bestSpread = Integer.MIN_VALUE;
        for (var e : towns.entrySet()) {
            if (e.getKey() == fromKey) continue;
            City dest = e.getValue();
            dest.ensure(e.getKey());
            for (int g = 0; g < GOODS; g++) {
                if (origin.stock[g] < 2) continue;
                int spread = dest.price(g) - origin.price(g);
                if (spread > bestSpread) {
                    bestSpread = spread;
                    bestTo = e.getKey();
                    bestGood = g;
                }
            }
        }
        if (bestTo == 0) {
            for (long k : towns.keySet()) if (k != fromKey) { bestTo = k; break; }
        }
        if (bestTo == 0) return null;
        int dist = (int) Math.sqrt(BlockPos.of(fromKey).distSqr(BlockPos.of(bestTo)));
        int duration = Math.clamp(dist / 60 + 2, 2, 8);
        return new Route(UUID.randomUUID().toString(), owner, fromKey, bestTo, bestGood, 2, duration);
    }

    void dispatchCaravan(ServerLevel world, Route route) {
        City from = towns.get(route.from);
        City to = towns.get(route.to);
        if (from == null || to == null) return;
        from.ensure(route.from);
        to.ensure(route.to);
        int take = Math.min(route.amount, from.stock[route.good]);
        if (take <= 0) {
            // Try another available good from origin
            for (int g = 0; g < GOODS; g++) {
                if (from.stock[g] >= 2) { route.good = g; take = Math.min(route.amount, from.stock[g]); break; }
            }
        }
        if (take <= 0) return;
        from.stock[route.good] -= take;
        route.amount = take;
        route.inTransit = true;
        route.progress = 0;
        route.shipUuid = "";
        BlockPos fromPos = BlockPos.of(route.from);
        BlockPos toPos = BlockPos.of(route.to);
        if (world.isLoaded(fromPos) && world.getNearestPlayer(fromPos.getX(), fromPos.getY(), fromPos.getZ(), 160, false) != null) {
            Ship caravan = Voyages.spawnCaravan(world, fromPos, toPos, route);
            if (caravan != null) route.shipUuid = caravan.getStringUUID();
        }
        setDirty();
    }

    void completeCaravan(ServerLevel world, Route route) {
        if (!route.inTransit) return;
        route.inTransit = false;
        route.progress = 0;
        route.shipUuid = "";
        City from = towns.get(route.from);
        City to = towns.get(route.to);
        if (from != null && to != null) {
            from.ensure(route.from);
            to.ensure(route.to);
            int spread = Math.max(1, to.price(route.good) - from.price(route.good) + 2);
            int gross = spread * route.amount;
            int tax = to.collectTax(gross);
            int net = Math.max(1, gross - tax);
            to.stock[route.good] = Math.min(to.cap(), to.stock[route.good] + route.amount);
            from.trade++;
            to.trade++;
            var comp = companies.get(route.owner);
            if (comp != null && comp.rival) {
                comp.capital += net;
                comp.profit += net;
            } else if (!route.owner.isEmpty()) {
                Wallet.credit(world, route.owner, net);
                var playerComp = companies.computeIfAbsent(route.owner,
                    k -> new Company(k, "fleet.company.player", 0, false));
                playerComp.profit += net;
            }
            // Reverse route for return leg with destination's export good
            long prevFrom = route.from;
            route.from = route.to;
            route.to = prevFrom;
            route.good = to.exportGood;
            route.amount = 2;
        }
        setDirty();
    }

    void macroCycle(ServerLevel world) {
        ensureRivals();
        // 1. Rival companies establish routes if they have none and are solvent
        if (towns.size() >= 2) {
            List<Long> keys = new ArrayList<>(towns.keySet());
            for (var comp : companies.values()) {
                if (!comp.rival) continue;
                if (comp.bankrupt) {
                    if (++comp.reviveIn >= 4) {
                        comp.bankrupt = false;
                        comp.capital = 100;
                        comp.profit = 0;
                        comp.reviveIn = 0;
                    }
                    continue;
                }
                long ownedRoutes = routes.stream().filter(r -> comp.id.equals(r.owner)).count();
                if (ownedRoutes == 0) {
                    long start = keys.get(Math.floorMod(comp.id.hashCode(), keys.size()));
                    var planned = planRoute(comp.id, start);
                    if (planned != null) routes.add(planned);
                }
            }
        }

        // 2. Advance active routes and dispatch idle ones
        var routeIt = routes.iterator();
        while (routeIt.hasNext()) {
            var r = routeIt.next();
            if (!towns.containsKey(r.from) || !towns.containsKey(r.to)) { routeIt.remove(); continue; }
            if (r.inTransit) {
                r.progress++;
                if (r.progress >= r.duration) {
                    // Remove lingering physical caravan if loaded
                    if (!r.shipUuid.isEmpty()) {
                        var entity = world.getEntity(UUID.fromString(r.shipUuid));
                        if (entity instanceof Ship s) s.discard();
                    }
                    completeCaravan(world, r);
                }
            } else {
                dispatchCaravan(world, r);
            }
        }

        // 3. Loan interest & company upkeep / bankruptcy
        for (var entry : new ArrayList<>(loans.entrySet())) {
            int debt = entry.getValue();
            if (debt <= 0) { loans.remove(entry.getKey()); continue; }
            int interest = Math.max(1, debt * LOAN_RATE / 100);
            int nextDebt = debt + interest;
            loans.put(entry.getKey(), nextDebt);
            if (nextDebt > LOAN_MAX + 50) declareBankruptcy(world, entry.getKey());
        }

        for (var comp : companies.values()) {
            if (comp.bankrupt) continue;
            int activeRoutes = (int) routes.stream().filter(r -> comp.id.equals(r.owner)).count();
            int upkeep = comp.rival ? (4 + activeRoutes * 3) : (activeRoutes * 2);
            if (comp.rival) {
                comp.capital -= upkeep;
                if (comp.capital < 0) declareBankruptcy(world, comp.id);
            } else if (upkeep > 0) {
                long bal = accounts.getOrDefault(comp.id, 0L);
                if (bal >= upkeep) Wallet.credit(world, comp.id, -upkeep);
                else if (loans.getOrDefault(comp.id, 0) >= LOAN_MAX) declareBankruptcy(world, comp.id);
                else loans.merge(comp.id, upkeep, Integer::sum);
            }
        }
        setDirty();
    }

    void declareBankruptcy(ServerLevel world, String ownerId) {
        var comp = companies.computeIfAbsent(ownerId, k -> new Company(k, "fleet.company.player", 0, false));
        if (comp.bankrupt) return;
        comp.bankrupt = true;
        comp.capital = 0;
        routes.removeIf(r -> ownerId.equals(r.owner));
        for (var city : towns.values()) city.offices.remove(ownerId);
        if (!comp.rival) {
            try {
                var player = world.getServer().getPlayerList().getPlayer(UUID.fromString(ownerId));
                if (player != null) player.sendSystemMessage(Component.translatable("fleet.bankruptNotice"));
            } catch (IllegalArgumentException ignored) {}
        }
        setDirty();
    }

    static void setup() {
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk, generated) -> {
            if (world.dimension() != Level.OVERWORLD) return;
            var sections = chunk.getSections();
            for (int n = 0; n < sections.length; n++) {
                var section = sections[n];
                if (!section.maybeHas(s -> s.is(Fleet.port))) continue;
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 16; y++)
                    if (section.getBlockState(x, y, z).is(Fleet.port)) {
                        var pos = new BlockPos(chunk.getPos().getMinBlockX() + x, chunk.getMinY() + n * 16 + y, chunk.getPos().getMinBlockZ() + z);
                        var economy = get(world);
                        int size = section.getBlockState(x, y, z).getValue(Port.SIZE);
                        if (economy.towns.putIfAbsent(pos.asLong(), new City(size, world.getGameTime())) == null) {
                            economy.towns.get(pos.asLong()).ensure(pos.asLong());
                            economy.setDirty();
                        }
                    }
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(world -> {
            if (world.dimension() != Level.OVERWORLD || world.players().isEmpty()) return;
            if (world.getGameTime() % 20 == 0) {
                var eco = get(world);
                boolean expanded = false;
                for (var entry : new ArrayList<>(eco.towns.entrySet())) {
                    BlockPos pos = BlockPos.of(entry.getKey());
                    City city = entry.getValue();
                    if (!world.isLoaded(pos) || !world.getBlockState(pos).is(Fleet.port)) continue;
                    if (HarborGrowth.expandScale(world, pos, city)) {
                        expanded = true;
                        break; // Place at most 1 megadock wing per second to keep ticks smooth
                    }
                }
                if (expanded) eco.setDirty();
            }
            if (world.getGameTime() % 200 != 0) return;
            var economy = get(world);
            economy.ensureRivals();
            int rivals = (int) economy.companies.values().stream().filter(c -> c.rival && !c.bankrupt).count();
            for (var entry : new ArrayList<>(economy.towns.entrySet())) {
                BlockPos pos = BlockPos.of(entry.getKey());
                City city = entry.getValue();
                city.ensure(entry.getKey());
                if (!world.isLoaded(pos) || !world.getBlockState(pos).is(Fleet.port)) continue;
                if (city.north == 0) city.north = 4 + city.expansion * 9;
                if (HarborGrowth.welcome(world, pos, city)) economy.setDirty();
                HarborGrowth.spawnOfficeStaff(world, pos, city);
                if (world.getGameTime() < city.next) continue;
                city.next = world.getGameTime() + 1200;
                city.cycle(new Random(world.getSeed() ^ pos.asLong() ^ world.getGameTime()), rivals);
                if (Kingdoms.hasBuilding(world, pos, 2)) city.treasury += 5; // Bank dividend
                if (Kingdoms.hasBuilding(world, pos, 4)) { // Manor boosts all offices in city by +50%
                    for (var off : city.offices.values()) off.income = Math.min(192, off.income + 2 + off.staff);
                }
                if (city.trade >= city.goal() && city.stage < 4 && city.cycles >= 4
                        && HarborGrowth.extend(world, pos, city)) {
                    city.stage++;
                    city.trade = 0;
                    city.cycles = 0;
                    world.setBlockAndUpdate(pos, Fleet.port.defaultBlockState().setValue(Port.SIZE, city.stage + 1));
                }
                economy.setDirty();
            }
            if (world.getGameTime() >= economy.nextMacro) {
                economy.nextMacro = world.getGameTime() + 1200;
                economy.macroCycle(world);
            }
            for (var player : world.players()) Voyages.trySpawn(world, player.blockPosition());
        });
    }
}
