package fleet;

import com.google.gson.Gson;
import com.mojang.serialization.Codec;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.saveddata.*;

final class Kingdoms extends SavedData {
    static final int PEACE = 0, ALLY = 1, WAR = 2;
    static final int BUILDING_COST = 30;
    static final String[] NATION_KEYS = {
        "fleet.nation.north", "fleet.nation.azure", "fleet.nation.sun", "fleet.nation.free"
    };
    static final String[] BUILDING_KEYS = {
        "tavern", "inn", "bank", "warehouse_bldg", "manor", "temple"
    };

    private static final Gson JSON = new Gson();
    private static final Codec<State> STATE_CODEC = Codec.STRING.xmap(s -> JSON.fromJson(s, State.class), JSON::toJson);

    static class Realm {
        String id, name, founder;
        int culture;
        long capital;
        int radius = 140;
        int builtMask;
        Realm() {}
        Realm(String id, String name, String founder, int culture, long capital) {
            this.id = id;
            this.name = name;
            this.founder = founder;
            this.culture = culture;
            this.capital = capital;
        }
    }

    static class State {
        Map<String, Realm> realms = new HashMap<>();
        Map<String, Integer> diplomacy = new HashMap<>();
        Map<Long, String> portRealm = new HashMap<>();
    }

    static final SavedDataType<Kingdoms> TYPE = new SavedDataType<>(Fleet.id("kingdoms"), Kingdoms::new,
        STATE_CODEC.xmap(Kingdoms::new, k -> k.state), null);

    final State state;
    private static final Map<UUID, String> lastBorder = new WeakHashMap<>();

    Kingdoms() { this.state = new State(); }
    Kingdoms(State loaded) { this.state = loaded == null ? new State() : loaded; }

    static Kingdoms get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static int cultureAt(BlockPos pos) {
        int rx = Math.floorDiv(pos.getX(), 512);
        int rz = Math.floorDiv(pos.getZ(), 512);
        return Math.floorMod(rx * 31 + rz * 17, 4);
    }

    String realmForPort(BlockPos desk) {
        return state.portRealm.computeIfAbsent(desk.asLong(), k -> {
            int c = cultureAt(desk);
            String id = "nation_" + c;
            state.realms.computeIfAbsent(id, r -> new Realm(id, NATION_KEYS[c], "", c, desk.asLong()));
            setDirty();
            return id;
        });
    }

    String pairKey(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    int relation(String a, String b) {
        if (a == null || b == null || a.equals(b)) return ALLY;
        return state.diplomacy.getOrDefault(pairKey(a, b), PEACE);
    }

    static boolean hasBuilding(ServerLevel world, BlockPos desk, int kind) {
        var kd = get(world);
        var realm = kd.state.realms.get(kd.realmForPort(desk));
        return realm != null && (realm.builtMask & (1 << kind)) != 0;
    }

    static int playerRelation(ServerLevel world, ServerPlayer player, BlockPos desk) {
        var kd = get(world);
        String portRealm = kd.realmForPort(desk);
        var r = kd.state.realms.get(portRealm);
        if (r != null && player.getStringUUID().equals(r.founder)) return ALLY;
        String playerRealm = "player_" + player.getStringUUID();
        if (kd.state.realms.containsKey(playerRealm)) return kd.relation(playerRealm, portRealm);
        return PEACE;
    }

    private static boolean siteReplaceable(ServerLevel world, ServerPlayer player, BlockPos min, BlockPos max, boolean allowGroundLayer) {
        for (var p : BlockPos.betweenClosed(min, max)) {
            if (!Helm.editable(world, player, p)) return false;
            var st = world.getBlockState(p);
            if (st.is(Fleet.port) || st.is(Blocks.BEDROCK) || world.getBlockEntity(p) != null) return false;
            if (!allowGroundLayer || p.getY() > min.getY()) {
                if (!st.isAir() && !st.is(Blocks.WATER) && !st.canBeReplaced()) return false;
            }
        }
        return true;
    }

    int cycleDiplomacy(String realmA) {
        String other = null;
        for (String id : state.realms.keySet()) {
            if (!id.equals(realmA)) { other = id; break; }
        }
        if (other == null) {
            int nextC = (realmA.hashCode() & 3) == 0 ? 1 : 0;
            other = "nation_" + nextC;
            state.realms.computeIfAbsent(other, r -> new Realm(r, NATION_KEYS[nextC], "", nextC, 0L));
        }
        String key = pairKey(realmA, other);
        int next = (state.diplomacy.getOrDefault(key, PEACE) + 1) % 3;
        state.diplomacy.put(key, next);
        setDirty();
        return next;
    }

    static void setup() {
        ServerTickEvents.END_LEVEL_TICK.register(world -> {
            if (world.dimension() != Level.OVERWORLD || world.getGameTime() % 40 != 0) return;
            var eco = Economy.get(world);
            var kd = get(world);
            for (var player : world.players()) {
                String current = "";
                String labelKey = "";
                int rel = PEACE;
                for (var entry : eco.towns.entrySet()) {
                    BlockPos desk = BlockPos.of(entry.getKey());
                    int r = 96 + entry.getValue().stage * 24;
                    if (desk.closerToCenterThan(player.position(), r)) {
                        String rid = kd.realmForPort(desk);
                        var realm = kd.state.realms.get(rid);
                        current = rid;
                        labelKey = realm != null ? realm.name : NATION_KEYS[0];
                        String playerRealm = "player_" + player.getStringUUID();
                        rel = kd.state.realms.containsKey(playerRealm) ? kd.relation(playerRealm, rid) : PEACE;
                        break;
                    }
                }
                String prev = lastBorder.getOrDefault(player.getUUID(), "");
                if (!current.equals(prev)) {
                    lastBorder.put(player.getUUID(), current);
                    if (current.isEmpty()) {
                        player.sendOverlayMessage(Component.translatable("fleet.borderNeutral"));
                    } else {
                        Component name = labelKey.startsWith("fleet.") ? Component.translatable(labelKey) : Component.literal(labelKey);
                        player.sendOverlayMessage(Component.translatable("fleet.borderEnter",
                            name, Component.translatable("fleet.rel" + rel)));
                    }
                }
            }
        });
    }

    /** Extend a cobblestone road with lanterns and a small coastal cottage inland if land is nearby. */
    static void buildCoastalRoad(LevelAccessor level, BlockPos center, int culture) {
        Block road = switch (culture) {
            case 1 -> Blocks.SMOOTH_SANDSTONE;
            case 2 -> Blocks.RED_SANDSTONE;
            case 3 -> Blocks.COBBLED_DEEPSLATE;
            default -> Blocks.COBBLESTONE;
        };
        Block wall = switch (culture) {
            case 1 -> Blocks.WHITE_TERRACOTTA;
            case 2 -> Blocks.YELLOW_TERRACOTTA;
            case 3 -> Blocks.DARK_OAK_PLANKS;
            default -> Blocks.SPRUCE_PLANKS;
        };
        Block roof = switch (culture) {
            case 1 -> Blocks.WAXED_OXIDIZED_CUT_COPPER;
            case 2 -> Blocks.MUD_BRICKS;
            case 3 -> Blocks.DEEPSLATE_TILES;
            default -> Blocks.BRICKS;
        };
        // Run a short coastal road north (-Z) from the harbor back
        for (int z = -10; z >= -26; z--) {
            int y = 0;
            for (int x = -1; x <= 1; x++) {
                var p = center.offset(x, y, z);
                if (!level.getBlockState(p.below()).isSolidRender())
                    level.setBlock(p.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
                if (z % 4 == 0 && Math.abs(x) == 1)
                    HarborPlan.drivePiling(level, p.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2, true);
                level.setBlock(p, road.defaultBlockState(), 2);
                level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 2);
                level.setBlock(p.above(2), Blocks.AIR.defaultBlockState(), 2);
            }
            if (z % 6 == 0) {
                level.setBlock(center.offset(2, 1, z), Blocks.OAK_FENCE.defaultBlockState(), 2);
                level.setBlock(center.offset(2, 2, z), Blocks.LANTERN.defaultBlockState(), 2);
            }
        }
        // Small inland outpost cottage at end of road
        BlockPos hut = center.offset(3, 1, -24);
        for (int dx = 0; dx < 5; dx++) for (int dz = 0; dz < 5; dz++) {
            level.setBlock(hut.offset(dx, -1, dz), road.defaultBlockState(), 2);
            if ((dx == 0 || dx == 4) && (dz == 0 || dz == 4))
                HarborPlan.drivePiling(level, hut.offset(dx, -1, dz), Blocks.STONE_BRICKS.defaultBlockState(), 2, true);
            for (int dy = 0; dy < 3; dy++) {
                boolean edge = dx == 0 || dx == 4 || dz == 0 || dz == 4;
                boolean door = dx == 0 && dz == 2 && dy < 2;
                level.setBlock(hut.offset(dx, dy, dz),
                    (edge && !door ? wall : Blocks.AIR).defaultBlockState(), 2);
            }
            level.setBlock(hut.offset(dx, 3, dz), roof.defaultBlockState(), 2);
        }
        level.setBlock(hut.offset(2, 2, 2), Blocks.LANTERN.defaultBlockState(), 2);
    }

    /** Found a brand-new player city & kingdom at the player's location. */
    static boolean foundKingdom(ServerPlayer player, ItemStack charter) {
        ServerLevel world = player.level();
        BlockPos base = player.blockPosition();
        BlockPos desk = base.offset(0, 1, 0);
        if (!siteReplaceable(world, player, base.offset(-4, 0, -4), base.offset(4, 4, 4), true)) {
            Helm.fail(player, "space");
            return false;
        }

        // Build a neat stone quay & town hall desk, grounded with seabed pilings
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            var qPos = base.offset(dx, 0, dz);
            world.setBlock(qPos, Blocks.STONE_BRICKS.defaultBlockState(), 2);
            if ((dx == -4 || dx == 0 || dx == 4) && (dz == -4 || dz == 0 || dz == 4))
                HarborPlan.drivePiling(world, qPos, Blocks.STONE_BRICKS.defaultBlockState(), 2, true);
            for (int dy = 1; dy <= 4; dy++)
                world.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
        }
        for (int sx : new int[]{-3, 3}) for (int sz : new int[]{-3, 3}) {
            for (int y = 1; y <= 3; y++)
                world.setBlock(base.offset(sx, y, sz), Blocks.OAK_FENCE.defaultBlockState(), 2);
            world.setBlock(base.offset(sx, 4, sz), Blocks.LANTERN.defaultBlockState(), 2);
        }
        world.setBlockAndUpdate(desk, Fleet.port.defaultBlockState().setValue(Port.SIZE, 2));
        world.setBlock(base.offset(3, 1, 3), Fleet.bollard.defaultBlockState(), 2);
        world.setBlock(base.offset(-3, 1, 3), Fleet.harborSign.defaultBlockState(), 2);

        var eco = Economy.get(world);
        var city = eco.town(world, desk);
        city.governor = player.getStringUUID();
        city.stage = 1;
        eco.setDirty();

        var kd = get(world);
        String rid = "player_" + player.getStringUUID();
        String name = player.getName().getString();
        var realm = new Realm(rid, name, player.getStringUUID(), cultureAt(desk), desk.asLong());
        realm.radius = 160;
        kd.state.realms.put(rid, realm);
        kd.state.portRealm.put(desk.asLong(), rid);
        kd.setDirty();

        if (!player.hasInfiniteMaterials()) charter.consume(1, player);
        player.sendSystemMessage(Component.translatable("fleet.kingdomFounded", name, desk.getX(), desk.getZ()));
        return true;
    }

    /** Build a civic structure (0=Tavern, 1=Inn, 2=Bank, 3=Warehouse, 4=Manor, 5=Temple) ordered by the governor. */
    static boolean buildCivic(ServerPlayer player, BlockPos desk, int kind) {
        if (kind < 0 || kind >= BUILDING_KEYS.length) return false;
        ServerLevel world = player.level();
        var eco = Economy.get(world);
        var city = eco.town(world, desk);
        if (!city.governor.equals(player.getStringUUID())) { Helm.fail(player, "owner"); return false; }
        var kd = get(world);
        String rid = kd.realmForPort(desk);
        var realm = kd.state.realms.computeIfAbsent(rid, r -> new Realm(rid, NATION_KEYS[cultureAt(desk)], "", cultureAt(desk), desk.asLong()));
        int bit = 1 << kind;
        if ((realm.builtMask & bit) != 0) { Helm.fail(player, "alreadyBuilt"); return false; }
        int height = kind == 1 || kind == 4 || kind == 5 ? 5 : 4;
        BlockPos origin = null;
        for (int radius : new int[]{12, 16, 20}) {
            for (int step = 0; step < 12 && origin == null; step++) {
                int angle = (kind * 60 + step * 30) % 360;
                int ox = (int) Math.round(Math.cos(Math.toRadians(angle)) * radius);
                int oz = (int) Math.round(Math.sin(Math.toRadians(angle)) * radius);
                BlockPos cand = desk.offset(ox, -1, oz);
                if (siteReplaceable(world, player, cand.offset(-2, 0, -2), cand.offset(2, height + 1, 2), true)) {
                    origin = cand;
                }
            }
            if (origin != null) break;
        }
        if (origin == null) { Helm.fail(player, "space"); return false; }
        if (!Wallet.change(player, -BUILDING_COST)) { Helm.fail(player, "payment"); return false; }

        Block wall = switch (kind) {
            case 0 -> Blocks.SPRUCE_PLANKS;       // Tavern
            case 1 -> Blocks.OAK_PLANKS;          // Inn
            case 2 -> Blocks.POLISHED_ANDESITE;   // Bank
            case 3 -> Blocks.DARK_OAK_PLANKS;     // Warehouse
            case 4 -> Blocks.WHITE_TERRACOTTA;    // Manor
            default -> Blocks.PRISMARINE_BRICKS;  // Temple
        };
        Block roof = switch (kind) {
            case 0 -> Blocks.DARK_OAK_PLANKS;
            case 1 -> Blocks.BRICKS;
            case 2 -> Blocks.DEEPSLATE_TILES;
            case 3 -> Blocks.SPRUCE_PLANKS;
            case 4 -> Blocks.WAXED_OXIDIZED_CUT_COPPER;
            default -> Blocks.DARK_PRISMARINE;
        };
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            var floorPos = origin.offset(dx, 0, dz);
            world.setBlock(floorPos, Blocks.STONE_BRICKS.defaultBlockState(), 2);
            if (Math.abs(dx) == 2 && Math.abs(dz) == 2)
                HarborPlan.drivePiling(world, floorPos, Blocks.STONE_BRICKS.defaultBlockState(), 2, true);
            for (int dy = 1; dy <= height; dy++) {
                boolean edge = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                boolean door = dx == 0 && dz == 2 && dy <= 2;
                boolean window = edge && !door && dy == 2 && (dx == 0 || dz == 0);
                Block b = !edge ? Blocks.AIR : door ? Blocks.AIR : window ? Blocks.GLASS : wall;
                world.setBlock(origin.offset(dx, dy, dz), b.defaultBlockState(), 2);
            }
            world.setBlock(origin.offset(dx, height + 1, dz), roof.defaultBlockState(), 2);
        }
        // Signature interior furniture
        world.setBlock(origin.offset(0, height, 0), Blocks.LANTERN.defaultBlockState(), 2);
        if (kind == 0) world.setBlock(origin.offset(0, 1, -1), Blocks.BARREL.defaultBlockState(), 2);
        else if (kind == 1) world.setBlock(origin.offset(-1, 1, -1), Blocks.RED_BED.defaultBlockState(), 2);
        else if (kind == 2) world.setBlock(origin.offset(0, 1, -1), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
        else if (kind == 3) {
            world.setBlock(origin.offset(-1, 1, -1), Blocks.BARREL.defaultBlockState(), 2);
            world.setBlock(origin.offset(1, 1, -1), Blocks.CHEST.defaultBlockState(), 2);
            if (city.warehouse < 3) city.warehouse++;
        } else if (kind == 4) world.setBlock(origin.offset(0, 1, -1), Blocks.BOOKSHELF.defaultBlockState(), 2);
        else world.setBlock(origin.offset(0, 1, 0), Blocks.BELL.defaultBlockState(), 2);

        realm.builtMask |= bit;
        city.trade += 6;
        city.treasury += kind == 2 || kind == 5 ? 10 : 4;
        eco.setDirty();
        kd.setDirty();
        player.sendSystemMessage(Component.translatable("fleet.buildingDone",
            Component.translatable("fleet.bldg." + BUILDING_KEYS[kind])));
        return true;
    }

    static final class RoyalCharterItem extends Item {
        RoyalCharterItem(Properties props) { super(props.stacksTo(1)); }
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (player instanceof ServerPlayer sp) foundKingdom(sp, player.getItemInHand(hand));
            return InteractionResult.SUCCESS;
        }
    }
}
