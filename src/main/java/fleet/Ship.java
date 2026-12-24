package fleet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.world.entity.player.Input;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;

public final class Ship extends Entity {
    private static final EntityDataAccessor<String> DATA =
        SynchedEntityData.defineId(Ship.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<CompoundTag> HULL=SynchedEntityData.defineId(Ship.class,HullData.SERIALIZER);
    private static final EntityDataAccessor<CompoundTag> WATER=SynchedEntityData.defineId(Ship.class,HullData.SERIALIZER);
    private static final EntityDataAccessor<CompoundTag> LINES=SynchedEntityData.defineId(Ship.class,HullData.SERIALIZER);
    private static final EntityDataAccessor<CompoundTag> SLEEPERS=SynchedEntityData.defineId(Ship.class,HullData.SERIALIZER);
    final Cargo cargo=new Cargo(this);
    final Mooring mooring=new Mooring(this);
    final Berths berths=new Berths(this);
    final Set<BlockPos> gaps=new LinkedHashSet<>();
    DeckLayout layout=new DeckLayout(List.of());
    private float prevRoll,prevPitch,lastRenderRoll,lastRenderPitch;
    private double rollRate,pitchRate;
    private SeaState sea;
    float renderRoll(float delta) { return lastRenderRoll+delta*(prevRoll-lastRenderRoll); }
    float renderPitch(float delta) { return lastRenderPitch+delta*(prevPitch-lastRenderPitch); }
    void attitude(float roll,float pitch) {
        entityData.set(ROLL,roll);
        entityData.set(PITCH,pitch);
    }
    HullFrame frame() { return new HullFrame(position(),getYRot(),roll(),pitch()); }
    HullFrame prevFrame() { return new HullFrame(new Vec3(xo,yo,zo),yRotO,lastRenderRoll,lastRenderPitch); }
    static java.util.function.Predicate<Player> clientGunnerCheck = p -> false;
    double weather() { return level().getRainLevel(1)*.3+level().getThunderLevel(1)*.7; }
    private final Map<Entity,Integer> footing=new WeakHashMap<>();
    boolean aboveDeck(Entity who) {
        var last=footing.get(who);
        if(last==null || tickCount-last>14 || who instanceof Player p && p.getAbilities().flying) return false;
        var b=who.getBoundingBox();
        var below=new AABB(b.minX,b.minY-1.7,b.minZ,b.maxX,b.minY+.02,b.maxZ);
        return !Double.isNaN(layout.query(below,position(),getYRot(),roll(),pitch(),null,Double.NaN));
    }
    private CompoundTag lastWater=new CompoundTag();
    List<Part> parts = List.of();
    private static final EntityDataAccessor<Integer> DROP=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ANGLE=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    final Map<BlockPos,Vec3> pivots=new HashMap<>();
    float visualAngle, prevVisualAngle, visualBoom, prevVisualBoom, visualDrop=.08f, prevVisualDrop=.08f, visualRudder, prevVisualRudder, visualBillow, prevVisualBillow;
    float wheelPhase, prevWheelPhase;
    float renderWheelPhase(float delta) { return prevWheelPhase + delta * (wheelPhase - prevWheelPhase); }
    boolean hasWinch(){ return parts.stream().anyMatch(p->p.state().is(Fleet.winch)); }
    int drop(){ return entityData.get(DROP); }
    int angle(){ return entityData.get(ANGLE); }
    void trim(int drop,int angle){
        entityData.set(DROP,Math.clamp(drop,0,4));
        entityData.set(ANGLE,Math.clamp(angle,-75,75));
    }
    private static final EntityDataAccessor<Integer> WIND=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> MASS=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> EXPOSED=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> SAIL_DAMAGE=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    Sailing.Wind wind() { return Sailing.Wind.unpack(entityData.get(WIND)); }
    double mass() { return entityData.get(MASS); }
    int sailDamage() { return entityData.get(SAIL_DAMAGE); }
    void sailDamage(int pct) { entityData.set(SAIL_DAMAGE, Math.clamp(pct, 0, 100)); }
    double area(int quarters) { return entityData.get(EXPOSED)*quarters/4d*(1.0 - sailDamage()*0.007); }
    boolean hasSails() { return hydro!=null && hydro.canvas>0; }
    Machinery.Powertrain powertrain = Machinery.Powertrain.EMPTY;
    final Map<BlockPos, int[]> engineUpgrades = new HashMap<>();

    /** Total effective mechanical power (in HP) including all 8 engine types, merged drive shafts, exhausts, and upgrades. */
    double computePowerHp() {
        var pt = powertrain;
        if (!pt.hasAnyPower()) return 0.0;
        var upg = Machinery.summarizeUpgrades(engineUpgrades);
        double exhaustBonus = 1.0 + Math.min(0.36, pt.matchedExhausts() * 0.12);
        double boilerCap = Math.min(8.0, pt.boilers() * exhaustBonus);
        double steamEnginesPower = pt.steamEngines() * 1.25 + pt.steamTurbines() * 2.30;
        double steamMech = steamEnginesPower <= 0
            ? boilerCap * 0.55
            : boilerCap * 0.45 + Math.min(boilerCap * 1.4, steamEnginesPower) * 0.92;
        double icMech = (pt.gasEngines() * 1.35 + pt.petrolEngines() * 1.65 + pt.dieselEngines() * 2.10
            + pt.v8Engines() * 2.45 + pt.electricMotors() * 1.80 + pt.radialEngines() * 2.85) * exhaustBonus;
        double mergedBonus = 1.0 + Math.min(0.75, pt.mergedShaftEngines() * 0.15);
        double shaftBonus = !pt.shaftCoupledPropulsors().isEmpty() ? (1.28 * mergedBonus) : 1.0;
        return (steamMech + icMech) * shaftBonus * upg.powerMult() * 100.0;
    }
    boolean hasBridgeHelm() {
        Part h = layout.at.get(BlockPos.ZERO);
        return h != null && Fleet.bridgeHelm != null && h.state().is(Fleet.bridgeHelm);
    }
    boolean hasSteamPropulsion() { return powertrain.hasAnyPower() || !boilerParts.isEmpty() || !engineParts.isEmpty(); }
    boolean canTrim(Player p) {
        return (level().isClientSide() || canUse(p)) && (hasSails() || hasSteamPropulsion() || hasBridgeHelm()) && !p.isSleeping() && !p.isSpectator() &&
            (getFirstPassenger()==p || (hasWinch() || hasSteamPropulsion() || hasBridgeHelm()) && Course.aboard(p)==this);
    }
    void stop() {
        trim(0,angle());
        if (telegraph() != 0) entityData.set(STEAM_TELEGRAPH, 0);
        if (Math.abs(steamRpm()) > 0.01f) entityData.set(STEAM_RPM, 0f);
        course(-1);
        turnRate=0;
    }

    void findRigging() {
        pivots.clear();
        Set<BlockPos> remaining = new HashSet<>();
        Set<BlockPos> verticalMasts = new HashSet<>();
        Map<BlockPos, Part> byPos = new HashMap<>(parts.size() * 2);
        for (Part p : parts) {
            byPos.put(p.pos(), p);
            if (Sail.isSail(p.state())) {
                remaining.add(p.pos());
            } else if (Mast.isMast(p.state())) {
                if (p.state().getValue(Mast.AXIS) == net.minecraft.core.Direction.Axis.Y) verticalMasts.add(p.pos());
                else remaining.add(p.pos());
            }
        }
        var horizontals = new net.minecraft.core.Direction[]{
            net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH,
            net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST
        };
        for (Part p : parts) {
            if (!remaining.remove(p.pos())) continue;
            List<BlockPos> group = new ArrayList<>();
            group.add(p.pos());
            for (int i = 0; i < group.size(); i++) {
                BlockPos cur = group.get(i);
                for (var dir : net.minecraft.core.Direction.values()) {
                    var next = cur.relative(dir);
                    if (remaining.remove(next)) group.add(next);
                }
                // Bridge left/right (or fore/aft) halves of a yardarm across the vertical mast pole
                Part curPart = byPos.get(cur);
                if (curPart != null && Mast.isMast(curPart.state())) {
                    var axis = curPart.state().getValue(Mast.AXIS);
                    for (var dir : horizontals) {
                        if (dir.getAxis() != axis) continue;
                        BlockPos mastPos = cur.relative(dir);
                        if (verticalMasts.contains(mastPos)) {
                            BlockPos across = mastPos.relative(dir);
                            if (remaining.remove(across)) group.add(across);
                        }
                    }
                }
            }
            // Anchor pivot XZ to the vertical mast column that supports this rig (never detach on rotation)
            Map<Long, Integer> mastHits = new HashMap<>();
            for (BlockPos pos : group) {
                for (var dir : horizontals) {
                    BlockPos n = pos.relative(dir);
                    if (verticalMasts.contains(n)) {
                        long col = (((long) n.getX()) << 32) | (n.getZ() & 0xFFFFFFFFL);
                        mastHits.merge(col, 1, Integer::sum);
                    }
                }
                BlockPos below = pos.below();
                if (verticalMasts.contains(below)) {
                    long col = (((long) below.getX()) << 32) | (below.getZ() & 0xFFFFFFFFL);
                    mastHits.merge(col, 2, Integer::sum);
                }
            }
            double x, z;
            if (!mastHits.isEmpty()) {
                long bestCol = mastHits.entrySet().stream()
                    .max(Map.Entry.comparingByValue()).get().getKey();
                x = (int) (bestCol >> 32);
                z = (int) bestCol;
            } else {
                x = group.stream().mapToInt(BlockPos::getX).average().orElse(0);
                z = group.stream().mapToInt(BlockPos::getZ).average().orElse(0);
            }
            double y = group.stream().mapToInt(BlockPos::getY).max().orElse(0);
            boolean topIsSail = false;
            for (BlockPos pos : group) {
                Part gp = byPos.get(pos);
                if (pos.getY() == (int) y && gp != null && Sail.isSail(gp.state())) { topIsSail = true; break; }
            }
            Vec3 pivot = new Vec3(x, topIsSail ? y + 1 : y, z);
            for (var pos : group) pivots.put(pos, pivot);
        }
    }
    private static final EntityDataAccessor<Float> ROLL = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PITCH = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> HELM_ANGLE = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> EDITING = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> STEAM_TELEGRAPH = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STEAM_PRESSURE = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> STEAM_RPM = SynchedEntityData.defineId(Ship.class, EntityDataSerializers.FLOAT);
    int telegraph() { return entityData.get(STEAM_TELEGRAPH); }
    int steamPressure() { return entityData.get(STEAM_PRESSURE); }
    float steamRpm() { return entityData.get(STEAM_RPM); }
    void setTelegraph(int order) {
        int clamped = Math.clamp(order, -1, 4);
        entityData.set(STEAM_TELEGRAPH, clamped);
        if (clamped != 0 && !holding()) course(bearing());
        else if (clamped == 0 && !hasSails()) course(-1);
    }
    record Carry(Entity entity, int entityTick, double dx, double dy, double dz, float dYaw) {}
    static final List<Carry> clientCarries = new ArrayList<>();
    private final InterpolationHandler interpolation = new InterpolationHandler(this, 3);
    Hydrostatics hydro;
    float roll() { return entityData.get(ROLL); }
    float pitch() { return entityData.get(PITCH); }
    float helmAngle() { return entityData.get(HELM_ANGLE); }
    boolean editing() { return entityData.get(EDITING); }
    void editing(boolean on) {
        entityData.set(EDITING, on);
        if (on) {
            course(-1);
            trim(4, 0); // Unfurl sails straight in edit mode so sail blocks are easy to build/remove
            attitude(0f, 0f);
            rollRate = pitchRate = turnRate = 0;
            setDeltaMovement(Vec3.ZERO);
        } else {
            stop();
        }
    }
    Vec3 point(BlockPos p) { return frame().point(p); }
    public AABB extent() { return layout.bounds(position()); }
    void linesChanged() { entityData.set(LINES,mooring.snapshot()); }
    void sleepersChanged() { entityData.set(SLEEPERS,berths.snapshot()); }
    private double turnRate;
    private static final EntityDataAccessor<Integer> COURSE=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    int bearing() { return Math.floorMod(Math.round(getYRot())+180,360); }
    boolean holding() { return entityData.get(COURSE)>=0; }
    int target() { return holding()?entityData.get(COURSE):bearing(); }
    void course(int bearing) { entityData.set(COURSE,bearing<0?-1:Math.floorMod(bearing,360)); }
    net.minecraft.network.chat.Component courseLabel() {
        return net.minecraft.network.chat.Component.translatable("fleet.courseLabel",bearing(),target(),drop()*25);
    }
    private static final EntityDataAccessor<Integer> FLOOD=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> POWER=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<BlockPos>> HOLE=SynchedEntityData.defineId(Ship.class,EntityDataSerializers.OPTIONAL_BLOCK_POS);
    Bilge bilge;
    int flood(){ return entityData.get(FLOOD); }
    int power(){ return entityData.get(POWER); }
    Optional<BlockPos> hole(){ return entityData.get(HOLE); }
    private void updateBilge() {
        entityData.set(FLOOD,(int)Math.ceil(bilge.water/bilge.capacity*100));
        entityData.set(POWER,bilge.pump?(bilge.charge+19)/20:-1);
        entityData.set(HOLE,Optional.ofNullable(bilge.breach));
        if(tickCount%4==0 || bilge.holes.size()!=lastWater.getIntArray("holes").map(a->a.length).orElse(-1) || bilge.water==0 && !bilge.wet.isEmpty()) syncWater();
    }
    void syncWater() {
        var tag=bilge.snapshot();
        if(!tag.equals(lastWater)) { lastWater=tag; entityData.set(WATER,tag); }
    }
    String owner = "";
    boolean registered;
    String registryCode = "";
    boolean insured;
    int insuredValue;
    boolean pumpActive;
    private final Set<BlockPos> drainedWater = new HashSet<>();
    private List<BlockPos> holdInterior = List.of();
    private final Set<BlockPos> placedLights = new HashSet<>();
    List<Part> lightParts = List.of();
    private List<Part> rudderParts = List.of();
    private List<Part> pumpParts = List.of();
    List<Part> oarParts = List.of();
    List<Part> boilerParts = List.of();
    List<Part> engineParts = List.of();
    List<Part> paddleParts = List.of();
    List<Part> propellerParts = List.of();
    List<Part> smokestackParts = List.of();
    List<Part> cannonParts = List.of();
    private Vec3 lastLightOrigin = Vec3.ZERO;
    private Vec3 lastPumpOrigin = Vec3.ZERO;
    int sailors;
    final List<String> crewNames = new ArrayList<>();
    final List<Crew.Member> crew = new ArrayList<>();
    final Map<String, Integer> members = new HashMap<>();
    boolean publicAccess;
    boolean autoFire = true;
    boolean dinghy;
    int steamTicks;
    int krakenDragTicks;
    int voyage=-1, stuck;
    int sunkCount;
    boolean combatDamaged;
    int npcInitialParts, npcHits;
    boolean npcSinking, plundered, npcBoarded, defendersSpawned, pirate, hostileToPlayers;
    int combatCooldown;
    final Set<UUID> defenderIds = new HashSet<>();
    double npcSinkDepth;
    UUID lastAttackerShip, lastAttackerPlayer;
    String caravanId = "";
    BlockPos caravanDest;
    double voyageHeave;
    boolean turning;

    void setVoyage(int kind) { entityData.set(DATA,"npc:"+kind); }

    boolean ownedBy(Player player) { return owner.equals(player.getStringUUID()); }
    int accessOf(Player player) {
        if (ownedBy(player)) return ShipAccess.OWNER;
        int lvl = members.getOrDefault(player.getStringUUID(), ShipAccess.NONE);
        if (lvl < ShipAccess.CO_OWNER && !owner.isEmpty() && level() instanceof ServerLevel srv) {
            lvl = Math.max(lvl, ShipAccess.teamLevel(srv, owner, player.getStringUUID()));
        }
        if (lvl > ShipAccess.NONE) return lvl;
        return publicAccess ? ShipAccess.CREW : ShipAccess.NONE;
    }
    boolean canUse(Player player) { return accessOf(player) >= ShipAccess.CREW; }
    boolean canBuild(Player player) { return accessOf(player) >= ShipAccess.CO_OWNER; }

    void syncCrewMirror() {
        sailors = crew.size();
        crewNames.clear();
        for (var m : crew) crewNames.add(m.summaryLine());
    }

    void ensureCrewFromLegacy() {
        if (!crew.isEmpty()) { syncCrewMirror(); return; }
        int target = Math.max(sailors, crewNames.size());
        for (int i = 0; i < Math.min(target, Crew.MAX_CREW); i++) {
            String label = i < crewNames.size() ? crewNames.get(i) : "";
            crew.add(label.isEmpty() ? Crew.Member.hire(this, Crew.Role.SAILOR, i) : Crew.Member.fromLegacy(this, label, i));
        }
        syncCrewMirror();
    }
    String number() { return registryCode.isEmpty() ? getStringUUID().substring(0,8).toUpperCase(Locale.ROOT) : registryCode; }

    private static final Map<Level, Set<Ship>> ACTIVE = Collections.synchronizedMap(new WeakHashMap<>());
    static void track(Ship ship) {
        if (ship.level() != null) ACTIVE.computeIfAbsent(ship.level(), l -> Collections.newSetFromMap(new WeakHashMap<>())).add(ship);
    }
    public static int activeCount(Level level) {
        var set = ACTIVE.get(level);
        if (set == null) return 0;
        int n = 0;
        synchronized (set) { for (var s : set) if (s.isAlive() && !s.parts.isEmpty()) n++; }
        return n;
    }
    public static List<Ship> intersecting(Level level, AABB area) {
        var set = ACTIVE.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<Ship> out = null;
        synchronized (set) {
            for (var s : set) {
                if (!s.isAlive() || s.parts.isEmpty()) continue;
                if (s.extent().intersects(area)) {
                    if (out == null) out = new ArrayList<>(2);
                    out.add(s);
                }
            }
        }
        return out == null ? List.of() : out;
    }

    Ship(EntityType<? extends Ship> type, Level level) { super(type, level); track(this); }

    @Override public InterpolationHandler getInterpolation() { return interpolation; }
    @Override public boolean isPickable() { return true; }
    @Override public boolean hurtServer(ServerLevel level, DamageSource source, float damage) { return false; }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA, "");
        builder.define(COURSE,-1);
        builder.define(WIND,Sailing.sample(0,0).packed());
        builder.define(MASS,0f);
        builder.define(EXPOSED,0f);
        builder.define(SAIL_DAMAGE,0);
        builder.define(HULL,new CompoundTag());
        builder.define(WATER,new CompoundTag());
        builder.define(LINES,new CompoundTag());
        builder.define(SLEEPERS,new CompoundTag());
        builder.define(FLOOD,0);
        builder.define(POWER,-1);
        builder.define(HOLE,Optional.empty());
        builder.define(DROP,0);
        builder.define(ANGLE,0);
        builder.define(ROLL, 0f);
        builder.define(PITCH, 0f);
        builder.define(HELM_ANGLE, 0f);
        builder.define(EDITING, false);
        builder.define(STEAM_TELEGRAPH, 0);
        builder.define(STEAM_PRESSURE, 0);
        builder.define(STEAM_RPM, 0f);
    }

    void setHull(List<Part> hull) {
        setHull(hull, true);
    }

    void setHull(List<Part> hull, boolean updateBlueprint) {
        entityData.set(HULL,HullData.encode(hull,gaps));
        if (updateBlueprint && registered && level() instanceof ServerLevel srv) ShipRegistry.registerOrUpdate(srv, this);
    }
    void changeState(BlockPos p,BlockState state) {
        var updated=new ArrayList<>(parts);
        int index=updated.indexOf(layout.at.get(p));
        if(index<0) return;
        updated.set(index,new Part(p,state));
        // State flips (tank gauge, furnace lit, door open) must never overwrite a saved undamaged blueprint.
        setHull(updated, false);
    }

    /** Record combat hit from an attacking ship/player and trigger progressive sinking on heavily hit NPC ships. */
    void recordCombatHit(Ship attackerShip, ServerPlayer shooter, boolean hullBreach) {
        if (attackerShip != null && attackerShip != this) lastAttackerShip = attackerShip.getUUID();
        if (shooter != null) lastAttackerPlayer = shooter.getUUID();
        if (voyage >= 0 && hullBreach && !npcSinking) {
            if (npcInitialParts <= 0) npcInitialParts = Math.max(parts.size(), 1);
            npcHits++;
            int threshold = Math.clamp(npcInitialParts / 55, 4, 14);
            if (npcHits >= threshold || parts.size() <= npcInitialParts * 0.85) {
                npcSinking = true;
                if (level() instanceof ServerLevel srv) {
                    srv.playSound(null, getX(), getY() + 1.5, getZ(),
                        net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(),
                        net.minecraft.sounds.SoundSource.BLOCKS, 1.8f, 0.75f);
                    if (shooter != null) {
                        shooter.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.npcSinking",
                            getDisplayName().getString()));
                    }
                }
            }
        }
    }

    /** Credit the attacking ship's persistent sunk counter and award maritime prize bounty when this vessel goes down. */
    void creditKill(ServerLevel srv) {
        Ship killer = null;
        if (lastAttackerShip != null && srv.getEntity(lastAttackerShip) instanceof Ship s && s.isAlive()) {
            killer = s;
            killer.sunkCount++;
            if (killer.registered) ShipRegistry.registerOrUpdate(srv, killer);
        }
        int bounty = voyage >= 0 ? Math.max(10, Shipyard.price(voyage + 1) / 4) : 0;
        ServerPlayer shooter = lastAttackerPlayer != null
            ? srv.getServer().getPlayerList().getPlayer(lastAttackerPlayer) : null;
        if (shooter != null) {
            if (bounty > 0) Wallet.change(shooter, bounty);
            if (pirate) Piracy.onPirateDefeated(srv, shooter);
            int kills = killer != null ? killer.sunkCount : 1;
            String shipTitle = hasCustomName() ? getCustomName().getString() : number();
            shooter.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                bounty > 0 ? "fleet.shipSunkCreditBounty" : "fleet.shipSunkCredit",
                shipTitle, kills, bounty));
            ShipRegistry.sync(shooter);
        }
        // Drop floating salvage treasure if an NPC ship sank without being plundered first
        if (voyage >= 0 && !plundered) {
            plundered = true;
            var rnd = srv.getRandom();
            int tier = Math.clamp((voyage + 1) / 4, 0, 3);
            var loot = new net.minecraft.world.item.ItemStack[]{
                new net.minecraft.world.item.ItemStack(Fleet.ancientDoubloon, 1 + tier),
                new net.minecraft.world.item.ItemStack(Fleet.seaPearl, 1 + rnd.nextInt(1 + tier)),
                new net.minecraft.world.item.ItemStack(Fleet.cannonball, 3 + rnd.nextInt(5))
            };
            for (var stack : loot) {
                var drop = new net.minecraft.world.entity.item.ItemEntity(srv,
                    getX() + (rnd.nextDouble() - 0.5) * 3.0,
                    srv.getSeaLevel() + 1.2,
                    getZ() + (rnd.nextDouble() - 0.5) * 3.0, stack);
                drop.setDeltaMovement((rnd.nextDouble() - 0.5) * 0.15, 0.25, (rnd.nextDouble() - 0.5) * 0.15);
                srv.addFreshEntity(drop);
            }
        }
    }

    /** Board & plunder an NPC ship's cargo hold / strongbox (crowns + maritime treasure + supplies). */
    void plunder(ServerPlayer player) {
        if (voyage < 0) return;
        if (plundered) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.alreadyPlundered"));
            return;
        }
        plundered = true;
        var srv = player.level();
        var rnd = srv.getRandom();
        int cls = Math.clamp(voyage + 1, 1, Shipyard.CLASSES);
        int crowns = Math.max(15, Shipyard.price(cls) / 3 + rnd.nextInt(12));
        Wallet.change(player, crowns);

        // Give maritime plunder loot directly to the boarding pirate
        int tier = Math.clamp(cls / 4, 0, 3);
        var rewards = List.of(
            new net.minecraft.world.item.ItemStack(Fleet.ancientDoubloon, 1 + tier + rnd.nextInt(2)),
            new net.minecraft.world.item.ItemStack(Fleet.seaPearl, 1 + rnd.nextInt(2 + tier)),
            new net.minecraft.world.item.ItemStack(Fleet.seaAmber, 1 + rnd.nextInt(1 + tier)),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_INGOT, 2 + tier * 2 + rnd.nextInt(4)),
            new net.minecraft.world.item.ItemStack(Fleet.cannonball, 4 + rnd.nextInt(6))
        );
        for (var stack : rewards) player.getInventory().placeItemBackInInventory(stack);

        srv.playSound(null, player.getX(), player.getY(), player.getZ(),
            net.minecraft.sounds.SoundEvents.CHEST_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, 1.1f, 0.9f);
        srv.playSound(null, player.getX(), player.getY(), player.getZ(),
            net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.25f);
        srv.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
            player.getX(), player.getY() + 1.0, player.getZ(), 18, 0.8, 0.6, 0.8, 0.1);
        String name = hasCustomName() ? getCustomName().getString() : number();
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.plunderedShip", name, crowns));
        ShipRegistry.sync(player);
    }

    /** Relocate the helm to a new deck position without moving the physical hull in world space. */
    void relocateHelm(BlockPos newHelm, Direction facing) {
        Part cur = layout.at.get(BlockPos.ZERO);
        Block helmBlock = cur != null && Helm.isHelm(cur.state()) ? cur.state().getBlock() : Fleet.wheel;
        relocateHelm(newHelm, facing, helmBlock);
    }

    void relocateHelm(BlockPos newHelm, Direction facing, Block helmBlock) {
        if (newHelm.equals(BlockPos.ZERO) || mooring.active() || !berths.empty() || cargo.busy()) return;
        Vec3 shiftWorld = frame().worldDir(newHelm.getX(), newHelm.getY(), newHelm.getZ());
        var moved = new ArrayList<Part>(parts.size());
        for (Part part : parts) {
            if (part.pos().equals(BlockPos.ZERO) && Helm.isHelm(part.state())) continue;
            BlockPos np = part.pos().subtract(newHelm);
            if (!HullData.fits(np)) return;
            moved.add(new Part(np, part.state()));
        }
        Block hb = helmBlock instanceof Helm ? helmBlock : Fleet.wheel;
        moved.add(new Part(BlockPos.ZERO, hb.defaultBlockState().setValue(Furniture.FACING, facing)));
        Mast.connectParts(moved);
        if (!gaps.isEmpty()) {
            var shiftedGaps = new LinkedHashSet<BlockPos>(gaps.size());
            for (var g : gaps) shiftedGaps.add(g.subtract(newHelm));
            gaps.clear();
            gaps.addAll(shiftedGaps);
        }
        Set<BlockPos> shiftedHoles = new HashSet<>();
        if (bilge != null && !bilge.holes.isEmpty()) {
            for (var h : bilge.holes) shiftedHoles.add(h.subtract(newHelm));
        }
        cargo.shiftAll(newHelm);
        setPos(getX() + shiftWorld.x, getY() + shiftWorld.y, getZ() + shiftWorld.z);
        setHull(moved);
        if (bilge != null && !shiftedHoles.isEmpty()) {
            shiftedHoles.forEach(bilge::puncture);
            updateBilgeAfterHit();
        }
    }

    private final Map<BlockPos, Integer> mastHits = new HashMap<>();

    static boolean keepShipInventory(ServerLevel srv) {
        return Boolean.TRUE.equals(srv.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY));
    }

    CompoundTag snapshotUpgradesTag() {
        var upgTag = new CompoundTag();
        engineUpgrades.forEach((pos, arr) -> upgTag.putIntArray(pos.getX() + "," + pos.getY() + "," + pos.getZ(), arr));
        return upgTag;
    }

    void restoreUpgradesTag(CompoundTag tag) {
        engineUpgrades.clear();
        if (tag == null || tag.isEmpty()) return;
        for (String key : tag.keySet()) {
            String[] sp = key.split(",");
            if (sp.length == 3) {
                tag.getIntArray(key).ifPresent(arr -> {
                    if (arr.length == Machinery.UPGRADE_SLOTS) {
                        engineUpgrades.put(new BlockPos(Integer.parseInt(sp[0]), Integer.parseInt(sp[1]), Integer.parseInt(sp[2])), arr.clone());
                    }
                });
            }
        }
    }

    /** Locally destroy a single block on the ship (combat impact). Preserves saved blueprint for repair. */
    boolean breakPart(BlockPos p) {
        if (parts.size() <= 4) return false;
        Part target = layout.at.get(p);
        if (target == null || Helm.isHelm(target.state())) return false;
        if (Mast.isMast(target.state()) && mastHits.merge(p, 1, Integer::sum) < 3) return false;
        mastHits.remove(p);
        var updated = new ArrayList<>(parts);
        if (!updated.remove(target)) return false;
        if (level() instanceof ServerLevel srv && (owner.isEmpty() || !keepShipInventory(srv))) cargo.dropAt(srv, p);
        combatDamaged = true;
        setHull(updated, false);
        return true;
    }

    /** Breach a spherical crater of blocks on the ship in a single fast hull update (preserves blueprint). */
    int damageHullSphere(BlockPos center, double radius, boolean sailsOnly) {
        if (parts.size() <= 4) return 0;
        double r2 = radius * radius;
        var updated = new ArrayList<Part>(parts.size());
        int broken = 0;
        int minLeft = 4;
        ServerLevel srvDrop = level() instanceof ServerLevel s ? s : null;
        for (Part part : parts) {
            BlockPos p = part.pos();
            boolean protect = Helm.isHelm(part.state()) || Cannon.isCannon(part.state())
                || (sailsOnly && !Sail.isSail(part.state()));
            if (!protect && p.distSqr(center) <= r2 && (parts.size() - broken) > minLeft) {
                if (Mast.isMast(part.state()) && mastHits.merge(p, 1, Integer::sum) < 3) {
                    updated.add(part);
                } else {
                    mastHits.remove(p);
                    if (srvDrop != null && (owner.isEmpty() || !keepShipInventory(srvDrop))) cargo.dropAt(srvDrop, p);
                    broken++;
                }
            } else {
                updated.add(part);
            }
        }
        if (broken > 0) {
            combatDamaged = true;
            setHull(updated, false);
            // Sink heavily crippled NPC ships when reduced below 18 blocks
            if (voyage >= 0 && updated.size() < 18 && level() instanceof ServerLevel srv) {
                srv.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER,
                    getX(), getY() + 1.5, getZ(), 2, 1.5, 1.0, 1.5, 0.0);
                discard();
            }
        }
        return broken;
    }
    @Override public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 384.0 * 384.0;
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if(DATA.equals(key) && entityData.get(DATA).startsWith("npc:")) {
            voyage=Integer.parseInt(entityData.get(DATA).substring(4));
            parts=Voyages.model(voyage);
            if (npcInitialParts <= 0) npcInitialParts = parts.size();
            layout=new DeckLayout(parts);
            computeLightParts();
            if(level().isClientSide()) findRigging();
            else {
                entityData.set(MASS,(float)parts.stream().mapToDouble(Part::mass).sum());
                entityData.set(EXPOSED,(float)parts.stream().filter(p->Sail.isSail(p.state())).count());
                trim(4,0);
            }
        } else if(HULL.equals(key)) {
            var data=entityData.get(HULL);
            parts=HullData.decode(data);
            gaps.clear();
            for(int i:data.getIntArray("gaps").orElse(new int[0])) gaps.add(HullData.unpack(i));
            layout=new DeckLayout(parts);
            hydro=new Hydrostatics(parts,gaps);
            Bilge previous=bilge;
            bilge=new Bilge(parts,hydro);
            ShipFluid.watch(this);
            computeLightParts();
            if(level().isClientSide()) {
                findRigging();
                bilge.sync(entityData.get(WATER));
            } else {
                if(!hasSails()) trim(0,0);
                entityData.set(MASS,(float)hydro.mass);
                entityData.set(EXPOSED,(float)hydro.canvas);
                computeHoldInterior();
                bilge.transfer(previous,Set.of());
                updateBilge();
                syncWater();
            }
            bilge.surface(roll(),pitch());
        } else if(WATER.equals(key) && level().isClientSide() && bilge!=null) {
            bilge.sync(entityData.get(WATER));
            bilge.surface(roll(),pitch());
        } else if(LINES.equals(key) && level().isClientSide()) mooring.read(entityData.get(LINES));
        else if(SLEEPERS.equals(key) && level().isClientSide()) berths.read(entityData.get(SLEEPERS));
    }

    @Override protected void addAdditionalSaveData(ValueOutput out) {
        if(voyage>=0) {
            out.putInt("Voyage",voyage);
            if(!caravanId.isEmpty()) out.putString("CaravanId",caravanId);
            if(caravanDest!=null) out.putLong("CaravanDest",caravanDest.asLong());
            out.putBoolean("Plundered", plundered);
            out.putBoolean("Boarded", npcBoarded);
            out.putBoolean("DefendersSpawned", defendersSpawned);
            out.putBoolean("Pirate", pirate);
            out.putBoolean("Hostile", hostileToPlayers);
            out.putInt("NpcHits", npcHits);
            out.putBoolean("NpcSinking", npcSinking);
            return;
        }
        if (bilge!=null) bilge.save(out);
        cargo.save(out);
        out.store("Gaps",BlockPos.CODEC.listOf(),List.copyOf(gaps));
        out.store("DrainedWater",BlockPos.CODEC.listOf(),List.copyOf(drainedWater));
        out.store("PlacedLights",BlockPos.CODEC.listOf(),List.copyOf(placedLights));
        out.store("Lines",CompoundTag.CODEC,mooring.snapshot());
        out.putFloat("Roll",roll()); out.putFloat("Pitch",pitch());
        out.putDouble("RollRate",rollRate); out.putDouble("PitchRate",pitchRate);
        out.putInt("Drop",drop());
        out.putInt("Angle",angle());
        out.putInt("SailDamage",sailDamage());
        out.putInt("SunkCount",sunkCount);
        out.putInt("Sailors",sailors);
        out.store("CrewNames",com.mojang.serialization.Codec.STRING.listOf(),List.copyOf(crewNames));
        out.store("Crew",Crew.Member.CODEC.listOf(),List.copyOf(crew));
        out.store("Members",com.mojang.serialization.Codec.unboundedMap(
            com.mojang.serialization.Codec.STRING, com.mojang.serialization.Codec.INT), Map.copyOf(members));
        out.putBoolean("PublicAccess", publicAccess);
        out.putBoolean("AutoFire", autoFire);
        out.putBoolean("Dinghy", dinghy);
        out.putBoolean("Plundered", plundered);
        out.putInt("SteamTicks", steamTicks);
        out.putInt("SteamTelegraph", telegraph());
        out.putInt("SteamPressure", steamPressure());
        out.putInt("Course",target());
        out.putBoolean("HoldCourse",holding());
        out.putString("Owner", owner);
        out.putBoolean("Registered", registered);
        out.putString("RegistryCode", registryCode);
        out.putBoolean("Insured", insured);
        out.putInt("InsuredValue", insuredValue);
        out.putBoolean("PumpActive", pumpActive);
        out.putBoolean("CombatDamaged", combatDamaged);
        var upgTag = new CompoundTag();
        engineUpgrades.forEach((pos, arr) -> upgTag.putIntArray(pos.getX() + "," + pos.getY() + "," + pos.getZ(), arr));
        out.store("EngineUpgrades", CompoundTag.CODEC, upgTag);
        out.store("Hull", Part.CODEC.listOf(), parts);
    }

    @Override protected void readAdditionalSaveData(ValueInput in) {
        int kind=in.getIntOr("Voyage",-1);
        if(kind>=0 && kind<Voyages.NAMES.length) {
            setVoyage(kind);
            caravanId=in.getStringOr("CaravanId","");
            in.getLong("CaravanDest").ifPresent(d->caravanDest=BlockPos.of(d));
            plundered = in.getBooleanOr("Plundered", false);
            npcBoarded = in.getBooleanOr("Boarded", false);
            defendersSpawned = in.getBooleanOr("DefendersSpawned", false);
            pirate = in.getBooleanOr("Pirate", false);
            hostileToPlayers = in.getBooleanOr("Hostile", false);
            npcHits = in.getIntOr("NpcHits", 0);
            npcSinking = in.getBooleanOr("NpcSinking", false);
            return;
        }
        // In 1.2 a stopped ship could still display fully open sails. Do not send it away on upgrade.
        attitude(Math.clamp(in.getFloatOr("Roll",0),-.18f,.18f),Math.clamp(in.getFloatOr("Pitch",0),-.18f,.18f));
        rollRate=in.getDoubleOr("RollRate",0); pitchRate=in.getDoubleOr("PitchRate",0);
        int legacy=in.getIntOr("Thrust",0);
        int drop=in.getIntOr("Drop",4);
        if(in.read("HoldCourse",com.mojang.serialization.Codec.BOOL).isEmpty()) drop=Math.round(drop*Math.clamp(legacy,0,100)/100f);
        trim(drop,in.getIntOr("Angle",0));
        sailDamage(in.getIntOr("SailDamage",0));
        sunkCount=in.getIntOr("SunkCount",0);
        sailors=in.getIntOr("Sailors",0);
        crewNames.clear();
        in.read("CrewNames",com.mojang.serialization.Codec.STRING.listOf()).ifPresent(crewNames::addAll);
        crew.clear();
        in.read("Crew",Crew.Member.CODEC.listOf()).ifPresent(crew::addAll);
        if (crew.isEmpty() && (sailors > 0 || !crewNames.isEmpty())) ensureCrewFromLegacy();
        else if (!crew.isEmpty()) syncCrewMirror();
        members.clear();
        in.read("Members",com.mojang.serialization.Codec.unboundedMap(
            com.mojang.serialization.Codec.STRING, com.mojang.serialization.Codec.INT)).ifPresent(members::putAll);
        publicAccess = in.getBooleanOr("PublicAccess", false);
        autoFire = in.getBooleanOr("AutoFire", true);
        dinghy = in.getBooleanOr("Dinghy", false);
        plundered = in.getBooleanOr("Plundered", false);
        steamTicks = in.getIntOr("SteamTicks", 0);
        course(in.getBooleanOr("HoldCourse",legacy>0)?in.getIntOr("Course",bearing()):-1);
        owner = in.getStringOr("Owner", "");
        registered = in.getBooleanOr("Registered", false);
        registryCode = in.getStringOr("RegistryCode", "");
        insured = in.getBooleanOr("Insured", false);
        insuredValue = in.getIntOr("InsuredValue", 0);
        pumpActive = in.getBooleanOr("PumpActive", false);
        combatDamaged = in.getBooleanOr("CombatDamaged", false);
        steamTicks = in.getIntOr("SteamTicks", 0);
        entityData.set(STEAM_TELEGRAPH, Math.clamp(in.getIntOr("SteamTelegraph", 0), -1, 4));
        entityData.set(STEAM_PRESSURE, Math.clamp(in.getIntOr("SteamPressure", 0), 0, 100));
        in.read("Gaps",BlockPos.CODEC.listOf()).ifPresent(gaps::addAll);
        in.read("DrainedWater",BlockPos.CODEC.listOf()).ifPresent(drainedWater::addAll);
        in.read("PlacedLights",BlockPos.CODEC.listOf()).ifPresent(placedLights::addAll);
        engineUpgrades.clear();
        in.read("EngineUpgrades", CompoundTag.CODEC).ifPresent(tag -> {
            for (String key : tag.keySet()) {
                String[] sp = key.split(",");
                if (sp.length == 3) {
                    tag.getIntArray(key).ifPresent(arr -> {
                        if (arr.length == Machinery.UPGRADE_SLOTS) {
                            engineUpgrades.put(new BlockPos(Integer.parseInt(sp[0]), Integer.parseInt(sp[1]), Integer.parseInt(sp[2])), arr.clone());
                        }
                    });
                }
            }
        });
        in.read("Hull", Part.CODEC.listOf()).ifPresent(this::setHull);
        if (bilge!=null) { bilge.load(in); updateBilge(); syncWater(); }
        cargo.load(in);
        in.read("Lines",CompoundTag.CODEC).ifPresent(mooring::read);
        linesChanged();
    }

    @Override protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dims, float scale) {
        boolean blocked = layout.at.containsKey(new BlockPos(0, 0, -1));
        Vec3 behind = blocked ? frame().world(0, 0.45, -0.35) : frame().world(0, 0.35, -0.78);
        return behind.subtract(position());
    }

    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        for(int distance:new int[]{2,1}) for(var side:new Direction[]{Direction.NORTH,Direction.WEST,Direction.EAST,Direction.SOUTH}) {
            var p=BlockPos.ZERO.relative(side,distance);
            if(layout.at.containsKey(p) || layout.at.containsKey(p.above())) continue;
            var at=point(p);
            var box=passenger.getBoundingBox().move(at.subtract(passenger.position()));
            double y=layout.query(box.inflate(0,.17,0),position(),getYRot(),roll(),pitch(),null,at.y);
            if(!Double.isNaN(y) && level().noCollision(passenger,box.move(0,y-at.y+.001,0)))
                return new Vec3(at.x,y,at.z);
        }
        return position().add(0,1,0);
    }

    double height(BlockPos p) {
        return p.getY()*Math.sqrt(1-roll()*roll()-pitch()*pitch())+p.getX()*roll()+p.getZ()*pitch();
    }

    private AABB box(Part part,HullFrame frame) {
        var p=part.pos();
        var state=part.state();
        var shape=state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,BlockPos.ZERO);
        var bounds=shape.isEmpty()?new AABB(BlockPos.ZERO):shape.bounds();
        var m=bounds.getCenter();
        var center=frame.world(p.getX()+m.x-.5,p.getY()+m.y,p.getZ()+m.z-.5);
        double x=bounds.getXsize(),y=bounds.getYsize(),z=bounds.getZsize();
        return AABB.ofSize(center,frame.spanX(x,y,z),frame.spanY(x,y,z),frame.spanZ(x,y,z));
    }

    public void addDeckShapes(AABB area,List<VoxelShape> output) {
        layout.query(area,position(),getYRot(),roll(),pitch(),output,Double.NaN);
    }

    private double depthAt(BlockPos p) {
        return sea.depth(level(),point(p),true);
    }

    private boolean clear(Vec3 origin, float yaw) { return clear(origin,yaw,Vec3.ZERO); }

    private List<Ship> traffic=List.of();
    private boolean openWaterTick;
    String lastObstacle="";
    private int obstacleNoticeTick = -100;
    private boolean occupied(AABB area) {
        for(var other:traffic) if(!Double.isNaN(other.layout.query(area,other.position(),other.getYRot(),
                other.roll(),other.pitch(),null,Double.NaN))) return true;
        return false;
    }

    private String describeCollision(AABB area, Part part) {
        if (!level().getWorldBorder().isWithinBounds(area)) return "world_border";
        if (occupied(area)) return "ship";
        var min = BlockPos.containing(area.minX, area.minY, area.minZ);
        var max = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        for (var p : BlockPos.betweenClosed(min, max)) {
            var bs = level().getBlockState(p);
            if (!bs.getCollisionShape(level(), p).isEmpty()) {
                return bs.getBlock().getName().getString() + " @ " + p.getX() + "," + p.getY() + "," + p.getZ();
            }
        }
        return "block @ " + min.getX() + "," + min.getY() + "," + min.getZ();
    }

    private boolean clear(Vec3 origin, float yaw, Vec3 impact) {
        if (openWaterTick && origin.distanceToSqr(position()) <= 4.0) return true;
        var frame=new HullFrame(origin,yaw,roll(),pitch());
        if (traffic.isEmpty()) {
            AABB whole = layout.bounds(origin);
            if (level().getWorldBorder().isWithinBounds(whole)
                    && !level().getBlockCollisions(this, whole).iterator().hasNext()) {
                return true;
            }
        }
        for(var section:layout.sections) {
            if(section.parts.size()>2) {
                var region=section.bounds(frame);
                if(level().getWorldBorder().isWithinBounds(region) && !occupied(region)
                        && !level().getBlockCollisions(this,region).iterator().hasNext()) continue;
            }
            for (Part part : section.parts) {
                if (part.state().getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty())
                    continue;
                AABB area = box(part,frame).deflate(0.025);
                if (!level().getWorldBorder().isWithinBounds(area) || occupied(area) ||
                    level().getBlockCollisions(this, area).iterator().hasNext()) {
                    lastObstacle = describeCollision(area, part);
                    // Only cannonball hits cause hull leaks/sinking (dock bumps & collisions never flood)
                    return false;
                }
            }
        }
        return true;
    }

    private void simulate(Input input) {
        simulate(input,SeaPhysics.forLevel(level()));
    }

    /** Apply physical broadside recoil torque and slight counter-push when a deck cannon fires. */
    void applyRecoil(BlockPos cannonPos, Vec3 fireDir, double impulse) {
        if (hydro == null || hydro.mass <= 0) return;
        Vec3 localDir = frame().localDir(fireDir);
        double scale = impulse / Math.max(18.0, hydro.mass);
        rollRate = Math.clamp(rollRate - localDir.x * scale * 0.35, -0.025, 0.025);
        pitchRate = Math.clamp(pitchRate - localDir.z * scale * 0.25, -0.025, 0.025);
        Vec3 push = new Vec3(-fireDir.x, 0, -fireDir.z).scale(scale * 0.14);
        setDeltaMovement(getDeltaMovement().add(push));
    }
    void simulate(Input input,SeaState waves) {
        sea=waves;
        if (editing()) {
            // Ship edit mode: keep hull perfectly level, stationary, and sails unfurled straight for easy building/repair
            if (drop() != 4 || angle() != 0) trim(4, 0);
            attitude(0f, 0f);
            rollRate = pitchRate = turnRate = 0;
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        double lift=0,roll=0,pitch=0,exposed=0;
        mooring.tick((ServerLevel)level());
        cargo.tick((ServerLevel)level());
        var area=extent().inflate(2);
        if(!level().hasChunksAt((int)Math.floor(area.minX),(int)Math.floor(area.minZ),
                (int)Math.floor(area.maxX),(int)Math.floor(area.maxZ))) {
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        traffic=level().getEntitiesOfClass(Ship.class,area.inflate(HullData.SEARCH),
                ship->ship!=this && ship.isAlive() && ship.extent().intersects(area));
        AABB sweepBox = area.inflate(1.5);
        openWaterTick = traffic.isEmpty()
            && level().getWorldBorder().isWithinBounds(sweepBox)
            && !level().getBlockCollisions(this, sweepBox).iterator().hasNext();
        var body=frame();
        double flowX=0,flowZ=0;
        double seaRef=SeaPhysics.surfaceAt(level(),sea,getX(),getY(),getZ());
        double maxWaterY=Double.isNaN(seaRef)?Double.POSITIVE_INFINITY:seaRef+sea.energy*2.5+1.6;
        double oy=position().y, ayx=Math.abs(body.yx), ayz=Math.abs(body.yz);
        roll-=hydro.momentX;
        pitch-=hydro.momentZ;
        for(var layer:hydro.layers) {
            double layerMinY=oy+layer.y()*body.yy-ayx*layer.maxAbsX()-ayz*layer.maxAbsZ();
            if(layerMinY>maxWaterY) {
                exposed+=layer.sailCount();
                continue;
            }
            for(var cell:layer.cells()) {
                Vec3 at=body.point(cell.pos());
                double depth=sea.depth(level(),at,false);
                if(depth>0) {
                    var p=BlockPos.containing(at);
                    var fluid=level().getFluidState(p);
                    if(!fluid.isSource() && fluid.is(FluidTags.WATER)) {
                        var current=fluid.getFlow(level(),p);
                        double contact=Math.min(1,depth)*cell.volume();
                        flowX+=current.x*contact; flowZ+=current.z*contact;
                    }
                    double up=cell.volume()*Math.min(1,depth);
                    lift+=up;
                    roll+=up*cell.pos().getX();
                    pitch+=up*cell.pos().getZ();
                }
                if(cell.sail()) exposed+=1-Math.clamp(depth,0,1);
            }
        }

        // Cannonball-only flooding & sinking: water enters ONLY through cannonball-punched holes (dock bumps never leak)
        if (!bilge.holes.isEmpty()) {
            bilge.tick(p -> Math.max(0.35, sea.depth(level(), body.point(p), false)), roll(), pitch());
        }
        roll-=cargo.momentX+bilge.momentX;
        pitch-=cargo.momentZ+bilge.momentZ;
        updateBilge();
        if (bilge.breach != null && bilge.water >= bilge.capacity * 0.99) {
            ServerLevel srv = (ServerLevel) level();
            srv.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                getX(), getY() + 1.0, getZ(), 60, 2.5, 1.2, 2.5, 0.2);
            srv.playSound(null, getX(), getY(), getZ(), net.minecraft.sounds.SoundEvents.GENERIC_SPLASH,
                net.minecraft.sounds.SoundSource.BLOCKS, 1.6f, 0.7f);
            boolean keepInv = !owner.isEmpty() && keepShipInventory(srv);
            if (keepInv && !registered) {
                registered = true;
                ShipRegistry.registerOrUpdate(srv, this);
            }
            if (!owner.isEmpty() && (insured || registered)) {
                if (registered) ShipRegistry.markLost(srv, this);
                if (insured) {
                    int payout = Math.max(1, insuredValue * 80 / 100);
                    insured = false;
                    insuredValue = 0;
                    Wallet.credit(srv, owner, payout);
                    try {
                        var cap = srv.getServer().getPlayerList().getPlayer(UUID.fromString(owner));
                        if (cap != null) cap.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.insuredPayout", number(), payout));
                    } catch (IllegalArgumentException ignored) {}
                } else {
                    try {
                        var cap = srv.getServer().getPlayerList().getPlayer(UUID.fromString(owner));
                        if (cap != null) cap.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.shipLost", number()));
                    } catch (IllegalArgumentException ignored) {}
                }
            }
            if (!keepInv) cargo.dropAll(srv);
            creditKill(srv);
            discard();
            return;
        }
        double mass = hydro.mass+bilge.water+cargo.mass;
        entityData.set(MASS,(float)mass);
        entityData.set(EXPOSED,(float)exposed);
        double inertia = hydro.inertia+cargo.inertia;
        // Integrate torques about the loaded centre of mass, independent of where the helm was placed.
        double cx=(hydro.momentX+cargo.momentX+bilge.momentX)/mass;
        double cz=(hydro.momentZ+cargo.momentZ+bilge.momentZ)/mass;
        double rollI=Math.max(mass,hydro.rollInertia+cargo.inertia+bilge.water-mass*cx*cx);
        double pitchI=Math.max(mass,hydro.pitchInertia+cargo.inertia+bilge.water-mass*cz*cz);
        roll-=(lift-mass)*cx;
        pitch-=(lift-mass)*cz;
        double sideWind=Math.sin(Math.toRadians(wind().relative(bearing())));
        double pressure=sideWind*wind().drive(bearing(),angle())*wind().speed()*area(drop());
        roll+=pressure*.045-turnRate*getDeltaMovement().horizontalDistance()*mass*.14;
        double rateLimit=Math.min(.016,.09/layout.radius);
        rollRate=Math.clamp(rollRate*.81+.032*roll/rollI-.007*roll(),-rateLimit,rateLimit);
        pitchRate=Math.clamp(pitchRate*.81+.032*pitch/pitchI-.007*pitch(),-rateLimit,rateLimit);
        float oldRoll=roll(),oldPitch=pitch();
        attitude((float)Math.clamp(oldRoll+rollRate,-.18,.18),(float)Math.clamp(oldPitch+pitchRate,-.18,.18));
        if(!clear(position(),getYRot())) {
            attitude(oldRoll,oldPitch);
            rollRate=pitchRate=0;
        }

        boolean tied=mooring.active();
        boolean piloted = !tied && !input.jump() && getFirstPassenger() instanceof ServerPlayer;
        int rudder = tied?0:(input.right()?1:0) - (input.left()?1:0);
        if(input.jump() || tied) stop();
        else if(hasSails()) {
            if(input.backward()) trim(0,angle());
            else if(input.forward() && !input.sprint()) trim(4,angle());
        }
        boolean oarTurn = piloted && (drop() == 0 || input.sprint());
        double wet = Math.min(1, lift/mass*2);
        int submergedRudders = 0;
        for (Part part : rudderParts) {
            if (sea.depth(level(), body.point(part.pos()), false) > 0.1) submergedRudders++;
        }
        double effectiveMass = mass + bilge.water * 1.5;
        double hSpeed = getDeltaMovement().horizontalDistance();
        // Rudder bite scales with water flow past the hull, while oars allow turning in place near docks.
        double flowAuthority = 0.24 + 0.76 * Math.min(1.0, hSpeed / 0.22);
        if (oarTurn && rudder != 0) flowAuthority = Math.max(flowAuthority, 0.65);
        if (!paddleParts.isEmpty() && steamPressure() >= 15 && (telegraph() != 0 || piloted))
            flowAuthority = Math.max(flowAuthority, 0.82);
        double rudderPower = (submergedRudders > 0 ? (1.0 + Math.min(1.5, submergedRudders * 0.45)) : 0.72)
            * Crew.rudderBonus(this) * (hasBridgeHelm() ? 1.18 : 1.0);
        double heavyFactor = 1.0 + Math.sqrt(inertia / 95.0) + Math.pow(effectiveMass / 90.0, 1.15);
        double acceleration = wet * flowAuthority * rudderPower * 0.92 / heavyFactor;
        double turnCarry = Math.clamp(0.80 + Math.min(0.16, effectiveMass / 260.0), 0.80, 0.96);
        double releaseDrag = Math.clamp(0.72 + Math.min(0.23, effectiveMass / 280.0), 0.72, 0.95);
        if(rudder!=0) turnRate = turnCarry * turnRate + rudder * acceleration;
        else if(holding()) {
            double error=net.minecraft.util.Mth.wrapDegrees(target()-180-getYRot());
            double desired=Math.clamp(error*.21,-5*acceleration,5*acceleration);
            turnRate+=Math.clamp(desired-turnRate,-acceleration,acceleration);
            if(Math.abs(error)<.04) turnRate=error;
        } else turnRate *= releaseDrag;
        float targetHelm = rudder != 0 ? (float) rudder : (float) Math.clamp(turnRate * 0.8, -1.0, 1.0);
        float nextHelm = helmAngle() + (targetHelm - helmAngle()) * 0.24f;
        if (Math.abs(nextHelm) < 0.005f && targetHelm == 0f) nextHelm = 0f;
        if (Math.abs(nextHelm - helmAngle()) > 0.015f || (nextHelm == 0f && helmAngle() != 0f))
            entityData.set(HELM_ANGLE, nextHelm);
        float yaw = getYRot() + (float)turnRate;
        if (Math.abs(turnRate) > .0001 && mooring.permits(position(), yaw)) {
            if (clear(position(), yaw) || (oarTurn && rudder != 0)) setYRot(yaw);
            else if (clear(position().add(0, 0.25, 0), yaw)) {
                setPos(position().add(0, 0.06, 0));
                setYRot(yaw);
            } else turnRate = 0;
        } else turnRate = 0;
        if(rudder!=0 && holding()) course(bearing());
        double totalSailArea = area(drop());
        double sqPow = hydro != null && hydro.canvas > 0 ? totalSailArea * (hydro.squarePower / hydro.canvas) : totalSailArea;
        double faPow = hydro != null && hydro.canvas > 0 ? totalSailArea * (hydro.foreAftPower / hydro.canvas) : 0.0;
        double maxUp = hydro != null ? hydro.maxUpwindAngle : 135.0;
        double speed = wind().speedPerTick(getYRot() + 180d, angle(), sqPow, faPow, maxUp, mass) * Crew.speedBonus(this);
        // Rowing / oar maneuvering: works for oar boats AND for sailing ships when sails are furled (drop==0),
        // when holding Ctrl+W, or when stalled in a headwind so ships can always back out & turn in tight spaces.
        // Oarlock blocks boost rowing speed proportionally to oars + crew!
        double oarBoost = 1.0 + Math.min(1.25, oarParts.size() * 0.22 + Math.min(4, sailors) * 0.08);
        boolean rowing = false;
        if (piloted) {
            if (!hasSails()) {
                speed = ((input.forward() ? 1 : 0) - (input.backward() ? .65 : 0)) * (.24 * oarBoost) / (1 + mass / 26);
                rowing = input.forward() || input.backward() || rudder != 0;
            } else if (drop() == 0 && input.backward()) {
                speed = (-0.15 * oarBoost) / (1 + mass / 55);
                rowing = true;
            } else if ((drop() == 0 && input.forward() && input.sprint()) || (input.forward() && speed < 0.02)) {
                speed = (0.16 * oarBoost) / (1 + mass / 55);
                rowing = true;
            } else if (drop() == 0 && rudder != 0) {
                rowing = true;
            }
        }
        // Modular Multi-Engine Powertrain: Fuel Tank / Coal Bunker -> Fuel Pipe -> Steam / Gas / Petrol Engine -> Drive Shaft -> Propeller / Paddlewheel + Exhaust!
        boolean screwDriven = false;
        if (hasSteamPropulsion() && !tied) {
            int tg = telegraph();
            double throttle = 0.0;
            if (piloted && input.backward() && !input.forward()) throttle = -0.85;
            else if (piloted && input.forward() && tg <= 0) throttle = 1.0;
            else throttle = switch (tg) {
                case -1 -> -0.75;
                case 1 -> 0.35;
                case 2 -> 0.68;
                case 3 -> 1.00;
                case 4 -> 1.25;
                default -> 0.0;
            };

            var pt = powertrain;
            var upg = Machinery.summarizeUpgrades(engineUpgrades);
            boolean hasInstant = pt.hasInstantStart();
            boolean hasGas = pt.gasEngines() > 0 || pt.dieselEngines() > 0;
            boolean hasBoiler = pt.boilers() > 0;
            double pipeBonus = pt.pipedEngines() > 0 ? 1.20 : 1.0;
            double baseEcon = pt.electricMotors() > 0 ? 1.75 : (pt.dieselEngines() > 0 ? 1.55 : (pt.gasEngines() > 0 ? 1.45 : (pt.steamEngines() > 0 || pt.steamTurbines() > 0 ? 1.30 : 1.0)));
            double engineEconomy = baseEcon * pipeBonus * upg.economyMult();
            int curPressure = steamPressure();

            if (pt.hasAnyPower() && Math.abs(throttle) > 0.01) {
                if (steamTicks <= 0 && level() instanceof ServerLevel srv) {
                    var burned = cargo.consumePrioritized(pt.pipedFuelContainers(), st -> steamFuelTicks(st) > 0);
                    if (!burned.isEmpty()) {
                        if (burned.is(net.minecraft.world.item.Items.LAVA_BUCKET) || (Fleet.crudeOilBucket != null && burned.is(Fleet.crudeOilBucket))) {
                            for (var box : cargo.boxes.values()) {
                                boolean placed = false;
                                for (int si = 0; si < box.getContainerSize(); si++) {
                                    if (box.getItem(si).isEmpty()) {
                                        box.setItem(si, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUCKET));
                                        placed = true; break;
                                    }
                                }
                                if (placed) break;
                            }
                        }
                        steamTicks += (int) Math.round(steamFuelTicks(burned) * engineEconomy);
                    } else if (getFirstPassenger() instanceof ServerPlayer pilot) {
                        if (pilot.hasInfiniteMaterials()) steamTicks += 600;
                        else if (Fleet.gasCylinder != null && Port.pay(pilot, Fleet.gasCylinder, 1))
                            steamTicks += (int) Math.round(2600 * engineEconomy);
                        else if (Fleet.fuelCanister != null && Port.pay(pilot, Fleet.fuelCanister, 1))
                            steamTicks += (int) Math.round(2200 * engineEconomy);
                        else if (Port.pay(pilot, net.minecraft.world.item.Items.COAL, 1) || Port.pay(pilot, net.minecraft.world.item.Items.CHARCOAL, 1))
                            steamTicks += (int) Math.round(450 * engineEconomy);
                    }
                }
                if (steamTicks > 0) {
                    steamTicks = Math.max(0, steamTicks - (tg == 4 ? 2 : 1));
                    if (hasInstant) {
                        if (curPressure < 100) { curPressure = 100; entityData.set(STEAM_PRESSURE, 100); }
                    } else if (tickCount % 2 == 0 && curPressure < 100) {
                        int gain = hasGas ? (9 + (pt.gasEngines() + pt.dieselEngines()) * 4)
                            : (1 + Math.min(3, pt.boilers()) + (pt.matchedExhausts() > 0 ? 1 : 0));
                        curPressure = Math.min(100, curPressure + gain);
                        entityData.set(STEAM_PRESSURE, curPressure);
                    }
                } else {
                    int loss = hasInstant ? 10 : (hasGas ? 5 : 2);
                    if (tickCount % 4 == 0 && curPressure > 0) {
                        curPressure = Math.max(0, curPressure - loss);
                        entityData.set(STEAM_PRESSURE, curPressure);
                    }
                    if (curPressure == 0 && tickCount % 80 == 0 && getFirstPassenger() instanceof ServerPlayer pilot) {
                        pilot.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.steamNoFuel"));
                    }
                }
            } else if (curPressure > 0 && tickCount % 12 == 0) {
                int floor = (hasBoiler && steamTicks > 0) ? 25 : 0;
                if (curPressure > floor) {
                    curPressure = Math.max(floor, curPressure - (hasInstant ? 8 : 1));
                    entityData.set(STEAM_PRESSURE, curPressure);
                }
            }

            if (curPressure > 0 && Math.abs(throttle) > 0.01) {
                double pFactor = curPressure / 100.0;
                double exhaustBonus = 1.0 + Math.min(0.36, pt.matchedExhausts() * 0.12);
                double boilerCap = Math.min(8.0, pt.boilers() * exhaustBonus);
                double steamEngPow = pt.steamEngines() * 1.25 + pt.steamTurbines() * 2.30;
                double steamMech = steamEngPow <= 0
                    ? boilerCap * 0.55
                    : boilerCap * 0.45 + Math.min(boilerCap * 1.4, steamEngPow) * 0.92;
                double icMech = (pt.gasEngines() * 1.35 + pt.petrolEngines() * 1.65 + pt.dieselEngines() * 2.10
                    + pt.v8Engines() * 2.45 + pt.electricMotors() * 1.80 + pt.radialEngines() * 2.85) * exhaustBonus;
                double mechPower = Math.min(40.0, (steamMech + icMech) * upg.powerMult());

                int wetPaddles = 0, coupledPaddles = 0;
                for (Part pw : paddleParts) {
                    if (sea.depth(level(), body.point(pw.pos()), false) > -0.45) {
                        wetPaddles++;
                        if (pt.shaftCoupledPropulsors().contains(pw.pos())) coupledPaddles++;
                    }
                }
                int wetScrews = 0, coupledScrews = 0;
                double screwBonusSum = 0.0;
                for (Part pr : propellerParts) {
                    if (sea.depth(level(), body.point(pr.pos()), false) > -0.15) {
                        wetScrews++;
                        screwBonusSum += Machinery.propellerThrustBonus(pr.state());
                        if (pt.shaftCoupledPropulsors().contains(pr.pos())) coupledScrews++;
                    }
                }
                screwDriven = wetScrews > 0;
                double mergedBonus = 1.0 + Math.min(0.75, pt.mergedShaftEngines() * 0.15);
                double shaftBonus = (coupledPaddles + coupledScrews) > 0 ? (1.28 * mergedBonus) : 1.0;
                double propMult = (1.0
                    + Math.min(0.85, wetPaddles * 0.32)
                    + Math.min(1.45, screwBonusSum)) * shaftBonus;
                if (paddleParts.isEmpty() && propellerParts.isEmpty()) propMult = 0.72;

                double baseSteamSpeed = (0.20 + 0.085 * mechPower) * propMult / (1.0 + mass / 220.0);
                double revScale = wetPaddles > 0 ? 0.85 : 0.65;
                double steamDrive = baseSteamSpeed * pFactor * (throttle < 0 ? throttle * revScale : throttle);
                speed = throttle < 0 ? steamDrive : Math.max(speed, speed * 0.35 + steamDrive);

                float baseRpm = pt.v8Engines() > 0 ? 40.0f : (pt.petrolEngines() > 0 || pt.electricMotors() > 0 ? 32.0f : (pt.dieselEngines() > 0 || pt.radialEngines() > 0 ? 28.0f : 24.0f));
                float maxRpm = (float) (baseRpm * upg.rpmMult());
                float targetRpm = (float) (maxRpm * pFactor * throttle);
                if (Math.abs(targetRpm - steamRpm()) > 0.35f) entityData.set(STEAM_RPM, targetRpm);

                if (tickCount % 7 == 0 && level() instanceof ServerLevel srv) {
                    boolean electricOnly = pt.electricMotors() > 0 && !pt.hasIcEngines() && pt.boilers() == 0;
                    if (electricOnly) {
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.BEACON_AMBIENT,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.22f, 1.45f + 0.35f * (float) pFactor);
                    } else if (pt.v8Engines() > 0 || pt.radialEngines() > 0) {
                        float pSnd = (pt.v8Engines() > 0 ? 1.25f : 0.68f) + 0.30f * (float) pFactor;
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.MINECART_RIDING,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.42f, pSnd);
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.PISTON_EXTEND,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.32f, pSnd * 0.85f);
                    } else if (pt.dieselEngines() > 0) {
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.PISTON_CONTRACT,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.45f, 0.52f + 0.18f * (float) pFactor);
                    } else {
                        float pitchSnd = (hasInstant ? 1.15f : hasGas ? 0.90f : 0.56f) + 0.25f * (float) pFactor + (tickCount % 14 == 0 ? 0.08f : 0f);
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.PISTON_EXTEND,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.38f, pitchSnd);
                    }
                    if ((upg.hasTurbo() || pt.steamTurbines() > 0) && tickCount % 14 == 0) {
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.BREEZE_IDLE_AIR,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.26f, 1.55f + 0.35f * (float) pFactor);
                    }
                    if (hasBoiler && tickCount % 21 == 0) {
                        srv.playSound(null, getX(), getY() + 1, getZ(), net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.18f, 1.25f);
                    }
                    // Large heavy smoke from steam smokestacks
                    for (BlockPos tip : pt.steamExhaustTips()) {
                        Vec3 sp = body.point(tip);
                        srv.sendParticles(net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            sp.x, sp.y + 1.35, sp.z, tg == 4 ? 4 : 2, 0.14, 0.22, 0.14, 0.035);
                    }
                    // Slim fast exhaust puffs from gas / petrol / diesel / V8 exhaust_pipe stacks!
                    for (BlockPos tip : pt.icExhaustTips()) {
                        Vec3 sp = body.point(tip);
                        srv.sendParticles(hasGas ? net.minecraft.core.particles.ParticleTypes.CLOUD : net.minecraft.core.particles.ParticleTypes.SMOKE,
                            sp.x, sp.y + 1.15, sp.z, tg == 4 ? 5 : 3, 0.06, 0.14, 0.06, 0.045);
                    }
                    for (Part pw : paddleParts) {
                        Vec3 wp = body.point(pw.pos());
                        if (sea.depth(level(), wp, false) > -0.45) {
                            srv.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                                wp.x, wp.y + 0.15, wp.z, 6, 0.28, 0.18, 0.28, 0.06);
                        }
                    }
                }
            } else if (Math.abs(steamRpm()) > 0.05f) {
                entityData.set(STEAM_RPM, 0f);
            }
        } else if (Math.abs(steamRpm()) > 0.05f) {
            entityData.set(STEAM_RPM, 0f);
        }
        if (krakenDragTicks > 0) {
            krakenDragTicks--;
            speed *= 0.28;
        }
        if (rowing && wet > 0.15 && tickCount % 14 == 0 && level() instanceof ServerLevel srv) {
            srv.playSound(null, getX(), getY(), getZ(), net.minecraft.sounds.SoundEvents.BOAT_PADDLE_WATER,
                net.minecraft.sounds.SoundSource.NEUTRAL, 0.7f, 0.9f + srv.getRandom().nextFloat() * 0.2f);
            for (int side : new int[]{-1, 1}) {
                var oar = body.world(side * (layout.beam + 0.7), 0, 0);
                srv.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                    oar.x, getY() + 0.2, oar.z, 5, 0.2, 0.08, 0.2, 0.04);
            }
        }
        double response=Sailing.response(mass,(int)Math.round(Crew.sailCrewPower(this)));
        Vec3 v = getDeltaMovement();
        double vy=Math.clamp(v.y*.82+.046*(lift/mass-1),-.35,.20);
        double yawRadians=Math.toRadians(getYRot());
        double sx=Math.sin(yawRadians),czYaw=Math.cos(yawRadians);
        var oceanCurrent=wet>.2 && level().getBiome(blockPosition()).is(net.minecraft.tags.BiomeTags.IS_OCEAN)
            ? Sailing.current(getX(),getZ()) : Vec3.ZERO;
        double currentX=.085*flowX/Math.max(1,lift)+oceanCurrent.x,currentZ=.085*flowZ/Math.max(1,lift)+oceanCurrent.z;
        if(hasSails() && drop()>=3 && wind().hurricane() && tickCount%20==0 && sailDamage()<100) {
            double resist = hydro != null ? hydro.stormResist : 0.0;
            int wear = (int) Math.round((drop()==4?3:1) * Math.max(0.08, 1.0 - resist));
            if (wear > 0) {
                sailDamage(sailDamage()+wear);
                if(tickCount%60==0 && getFirstPassenger() instanceof ServerPlayer cap)
                    cap.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.sailTorn",sailDamage()));
            }
        }
        double vx=v.x-currentX,vz=v.z-currentZ;
        double along=-sx*vx+czYaw*vz;
        double across=czYaw*vx+sx*vz;
        double effectiveWet = (rowing || steamPressure() > 10) ? Math.max(wet, 0.45) : wet;
        double waveRes = screwDriven ? Math.max(0.86, sea.resistance(position(), yawRadians)) : sea.resistance(position(), yawRadians);
        double drive = effectiveWet * speed * waveRes;
        along+=(drive-along)*response;
        across*=1-Math.min(.45,response*3.5)*wet;
        Vec3 horizontal=new Vec3(currentX-sx*along+czYaw*across,0,currentZ+czYaw*along+sx*across);
        if(horizontal.horizontalDistanceSqr()<1e-10) horizontal=Vec3.ZERO;
        // Safety bound (~136 kn) prevents chunk/collision tunneling without capping high-power vessels at 31 kn.
        if(horizontal.horizontalDistance()>3.5) horizontal=horizontal.normalize().scale(3.5);
        horizontal=mooring.restrain(horizontal);
        if(horizontal.horizontalDistanceSqr()>1e-10 && !clear(position().add(horizontal),getYRot(),horizontal)) {
            if (rowing) {
                // Oars can always push off docks, shoals, and tight obstacles at slow speed so the ship never gets trapped
                horizontal = horizontal.scale(0.65);
                lastObstacle = "";
            } else if (clear(position().add(horizontal.scale(0.55)).add(0, 0.30, 0), getYRot())) {
                horizontal = horizontal.scale(0.45);
                vy = Math.max(vy, 0.06);
                lastObstacle = "";
            } else if (Math.abs(horizontal.x) > 1e-4 && clear(position().add(horizontal.x * 0.7, 0, 0), getYRot())) {
                horizontal = new Vec3(horizontal.x * 0.7, 0, 0);
            } else if (Math.abs(horizontal.z) > 1e-4 && clear(position().add(0, 0, horizontal.z * 0.7), getYRot())) {
                horizontal = new Vec3(0, 0, horizontal.z * 0.7);
            } else {
                horizontal=Vec3.ZERO;
                if(holding() || drop()>0) {
                    stop();
                    if (tickCount - obstacleNoticeTick >= 60) {
                        obstacleNoticeTick = tickCount;
                        var msg = net.minecraft.network.chat.Component.translatable("fleet.obstacle")
                            .append(lastObstacle.isEmpty() ? "" : " (" + lastObstacle + ")");
                        for(var nearby:level().players()) if(canUse(nearby))
                            nearby.sendSystemMessage(msg);
                    }
                }
            }
        }
        if (Math.abs(vy)>1e-7 && !clear(position().add(horizontal).add(0, vy, 0), getYRot())) vy = 0;
        setDeltaMovement(horizontal.add(0,vy,0));
        setPos(position().add(getDeltaMovement()));
        if(tickCount%3==0 && horizontal.horizontalDistance()>.105 && lift>0) spray();
        traffic=List.of();
    }

    private void spray() {
        var frame=frame();
        for(int side:new int[]{-1,1}) {
            var at=frame.world(side*(layout.beam+.45),layout.bottom,layout.bow-1);
            var surface=BlockPos.containing(at);
            if(!level().getFluidState(surface).is(FluidTags.WATER)) surface=surface.below();
            if(!level().getFluidState(surface).is(FluidTags.WATER)) continue;
            while(surface.getY()<at.y+12 && level().getFluidState(surface.above()).is(FluidTags.WATER))
                surface=surface.above();
            if(!level().getBlockState(surface.above()).isAir()) continue;
            double y=sea.surface(level(),surface,at.x,at.z);
            ((ServerLevel)level()).sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                at.x,y+.12,at.z,2+(int)(getDeltaMovement().horizontalDistance()*8),.18,.08,.23,.05);
        }
    }

    @Override public void tick() {
        long t0 = PerfDebug.start();
        track(this);
        super.tick();
        if (parts.isEmpty()) { PerfDebug.shipTick(t0); return; }
        Vec3 previous = position();
        float yaw = getYRot();
        Map<Entity,Double> standing=new HashMap<>();
        float lastRoll=level().isClientSide()?prevRoll:roll();
        float lastPitch=level().isClientSide()?prevPitch:pitch();
        var before=new HullFrame(previous,yaw,lastRoll,lastPitch);
        boolean skipDeckScan = voyage >= 0 && !npcBoarded
            && level().getNearestPlayer(getX(), getY(), getZ(), layout.radius + 10.0, false) == null;
        if (!skipDeckScan) {
            boolean clientSide = level().isClientSide();
            // Server is authoritative for all mobs, items, and other players; client only predicts the local player's deck carry.
            for(Entity e:level().getEntities(this,extent().inflate(1),e-> clientSide
                    ? (e instanceof Player pl && pl.isLocalPlayer())
                    : ((e instanceof LivingEntity && !(e instanceof Crew.Sailor)) || e instanceof net.minecraft.world.entity.item.ItemEntity))) {
                if(e.isPassenger() || e.isSpectator() || e instanceof Player p && p.getAbilities().flying ||
                    e instanceof LivingEntity living && living.isSleeping()) {
                    footing.remove(e); continue;
                }
                var lp=before.local(e.position());
                double lf=DeckPhysics.localFloorY(layout,lp.x,lp.y,lp.z,e.getBbWidth()*0.5);
                boolean airbornePlayer=e instanceof Player && !e.onGround() && !Double.isNaN(lf) && lp.y>lf+0.12;
                if(!Double.isNaN(lf) && !airbornePlayer && e.getDeltaMovement().y<=.16) {
                    standing.put(e,lf);
                    footing.put(e,tickCount);
                } else if(aboveDeck(e)) standing.put(e,Double.NaN);
                else footing.remove(e);
            }
        }
        if (level().isClientSide()) {
            prevVisualAngle = visualAngle;
            prevVisualBoom = visualBoom;
            prevVisualDrop = visualDrop;
            prevVisualRudder = visualRudder;
            prevVisualBillow = visualBillow;
            prevWheelPhase = wheelPhase;
            float clientRpm = (voyage >= 0 && hasSteamPropulsion() && !npcBoarded && !npcSinking) ? 18.0f : steamRpm();
            wheelPhase += clientRpm;
            visualAngle+=(angle()-visualAngle)*0.2f;
            float targetBoom = editing() || drop() == 0
                ? 0f
                : Math.clamp(wind().bestForeAftBoom(bearing()) + angle() * 0.35f, -88f, 88f);
            visualBoom += (targetBoom - visualBoom) * 0.16f;
            visualDrop+=(Math.max(0.08f,drop()/4f)-visualDrop)*0.2f;
            interpolation.interpolate();
            float helmVal = helmAngle();
            float targetRudder = Math.abs(helmVal) > 0.01f
                ? helmVal * 34f
                : net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(getYRot() - yaw) * 14f, -34f, 34f);
            visualRudder += (targetRudder - visualRudder) * 0.24f;
            float drive = drop() > 0 ? (float) Math.clamp(wind().drive(bearing(), angle()) * wind().speed() / 10.0, 0.0, 1.0) : 0f;
            float wavePulse = 0.08f * (float) Math.sin((tickCount + getId()) * 0.14);
            float targetBillow = !editing() && drop() > 0 ? (0.18f + 0.82f * drive + wavePulse) * (drop() / 4f) : 0f;
            visualBillow += (targetBillow - visualBillow) * 0.14f;
        }
        else {
            if(tickCount<=1 || tickCount%5==0) {
                entityData.set(WIND,Sailing.sample(level().getGameTime(),weather()).packed());
            }
            if(voyage>=0) {
                Voyages.advance(this,(ServerLevel)level());
                Piracy.tickNpcCombat((ServerLevel) level(), this);
                Crew.tickShip((ServerLevel) level(), this);
            }
            else {
                simulate(getFirstPassenger() instanceof ServerPlayer pilot ? pilot.getLastClientInput() : Input.EMPTY);
                Crew.tickShip((ServerLevel) level(), this);
                Piracy.tickCrewAutoFire((ServerLevel) level(), this);
                Berths.trackShip(this);
                tickPump((ServerLevel) level());
                if (tickCount % 2 == 0) tickLights((ServerLevel) level());
            }
        }
        if (getFirstPassenger() instanceof ServerPlayer pilot && tickCount % 8 == 0) {
            int bearing = Math.floorMod(Math.round(getYRot())+180, 360);
            double knots = getDeltaMovement().horizontalDistance()*Sailing.KNOTS;
            int heel = (int)Math.round(Math.toDegrees(Math.atan(entityData.get(ROLL))));
            var panel=net.minecraft.network.chat.Component.translatable("fleet.instruments",
                bearing, String.format(Locale.ROOT, "%.1f", knots), heel);
            if(hasSails()) {
                var wind=wind();
                panel.append(net.minecraft.network.chat.Component.translatable("fleet.windPanel",wind.to(),
                    String.format(Locale.ROOT,"%.1f",wind.speed()),drop()*25));
                if(drop()>0 && wind.headwind(bearing(), hydro != null ? hydro.maxUpwindAngle : 135.0)) panel.append(net.minecraft.network.chat.Component
                    .translatable("fleet.tackNow").withColor(0xFFBA60));
                if(wind.hurricane()) panel.append(net.minecraft.network.chat.Component
                    .translatable("fleet.hurricaneAlert").withColor(0xFF6B53));
                if(drop()==0) panel.append(net.minecraft.network.chat.Component
                    .translatable("fleet.oarsHud").withColor(0xA6E3E9));
                if(sailDamage()>0) panel.append(net.minecraft.network.chat.Component
                    .translatable("fleet.sailWearHud",sailDamage()).withColor(0xFFE082));
            }
            if (hasSteamPropulsion()) {
                panel.append(net.minecraft.network.chat.Component.translatable("fleet.steamHud",
                    steamPressure(), net.minecraft.network.chat.Component.translatable("fleet.telegraph." + telegraph()))
                    .withColor(steamPressure() >= 50 ? 0xFFA5F2B2 : 0xFFFFCC80));
            }
            if (sunkCount > 0) panel.append(net.minecraft.network.chat.Component
                .literal("  ☠ " + sunkCount).withColor(0xFFFFB74D));
            pilot.sendOverlayMessage(panel);
        }
        var now=frame();
        float dYaw=getYRot()-yaw;
        for(var e:standing.keySet()) {
            if (e instanceof ServerPlayer sp && Cannon.isGunner(sp)) continue;
            if (level().isClientSide() && e instanceof Player pl && clientGunnerCheck.test(pl)) continue;
            var local=before.local(e.position());
            double lf=standing.get(e);
            // A jump inherits the moving frame without cancelling vanilla vertical motion.
            if(Double.isNaN(lf)) {
                var dest=now.world(local);
                var target=e.getBoundingBox().move(dest.subtract(e.position()));
                if(!level().getBlockCollisions(e,target.deflate(.001)).iterator().hasNext()) {
                    double dx=dest.x-e.getX(), dy=dest.y-e.getY(), dz=dest.z-e.getZ();
                    e.setPos(dest);
                    if(Math.abs(dYaw)>0.0001f) e.setYRot(e.getYRot()+dYaw);
                    if(level().isClientSide()) clientCarries.add(new Carry(e,e.tickCount,dx,dy,dz,dYaw));
                }
                continue;
            }
            double nextLf=DeckPhysics.localFloorY(layout,local.x,lf,local.z,e.getBbWidth()*0.5);
            if(Double.isNaN(nextLf)) continue;
            var dest=now.world(local.x,nextLf,local.z);
            var moved=e.getBoundingBox().move(dest.subtract(e.position()));
            if(!level().getBlockCollisions(e,moved.deflate(.001)).iterator().hasNext()) {
                double dx=dest.x-e.getX(), dy=dest.y-e.getY(), dz=dest.z-e.getZ();
                e.setPos(dest.x,dest.y,dest.z);
                if(Math.abs(dYaw)>0.0001f) e.setYRot(e.getYRot()+dYaw);
                if(level().isClientSide()) clientCarries.add(new Carry(e,e.tickCount,dx,dy,dz,dYaw));
                var vel=e.getDeltaMovement();
                if(e instanceof Player && level().isClientSide()) {
                    // Keep normal standing gravity (-0.0784) so Entity.move preserves onGround=true while walking
                    if(vel.y<-0.15) e.setDeltaMovement(vel.x,-0.08,vel.z);
                } else if(vel.y<0) e.setDeltaMovement(vel.x,0,vel.z);
                e.resetFallDistance();
                e.setOnGround(true);
            }
        }
        lastRenderRoll=prevRoll; lastRenderPitch=prevPitch;
        prevRoll=roll(); prevPitch=pitch();
        if(level().isClientSide() && bilge!=null) bilge.surface(roll(),pitch());
        if(level().isClientSide()) berths.clientTick();
        else berths.tick();
        PerfDebug.shipTick(t0);
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand, Vec3 hit) {
        if (!level().isClientSide() && !canUse(player)) return Helm.fail(player, "owner");
        if (player.isShiftKeyDown()) {
            if (dinghy && level() instanceof ServerLevel srv) {
                if (isVehicle() || !berths.empty() || cargo.busy()) return Helm.fail(player, "busy");
                cargo.dropAll(srv);
                if (!player.hasInfiniteMaterials()) {
                    player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(Fleet.shipDinghy));
                }
                discard();
                return InteractionResult.SUCCESS;
            }
            return level() instanceof ServerLevel server ? dock(server, player) : InteractionResult.SUCCESS;
        }
        if (isVehicle()) return InteractionResult.PASS;
        if (!level().isClientSide()) player.startRiding(this);
        return InteractionResult.SUCCESS;
    }

    InteractionResult dock(ServerLevel level, Player player) {
        if (!canBuild(player)) return Helm.fail(player, "owner");
        if(mooring.active()) return Helm.fail(player,"tied");
        if(cargo.busy() || !berths.empty()) return Helm.fail(player,"busy");
        if (isRemoved() || isVehicle())
            return Helm.fail(player, "cargo");
        BlockPos base = blockPosition();
        int keel = parts.stream().mapToInt(p -> p.pos().getY()).min().orElse(0);
        while (level.getFluidState(base.offset(0,keel,0)).is(FluidTags.WATER)) base = base.above();
        if (!level.getBlockState(base.above()).isAir() || !level.getBlockState(base.above(2)).isAir())
            return Helm.fail(player, "space");
        int turns = Math.round(getYRot()/90f);
        var blocks = parts.stream().map(p -> p.rotate(turns)).toList();
        for (Part part : blocks) {
            BlockPos p = base.offset(part.pos());
            if (!Helm.editable(level, player, p) || !level.getBlockState(p).canBeReplaced()
                || !level.getEntities(this, new AABB(p).deflate(0.01),
                    e -> e instanceof LivingEntity && e != player && !(e instanceof Crew.Sailor)).isEmpty())
                return Helm.fail(player, "space");
        }
        int flags=Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        var placed=new ArrayList<BlockPos>();
        for(var part:blocks) {
            var pos=base.offset(part.pos());
            if(!level.setBlock(pos,part.state(),flags)) break;
            placed.add(pos);
        }
        if(placed.size()!=blocks.size() || !cargo.restore(level,base,turns)) {
            for(var p:placed) level.setBlock(p,Blocks.AIR.defaultBlockState(),flags);
            return Helm.fail(player,"space");
        }
        for (Part part : blocks) level.updateNeighborsAt(base.offset(part.pos()), part.state().getBlock());
        if (registered) ShipRegistry.remove(level, this);
        player.teleportTo(base.getX()+0.5, base.getY()+1, base.getZ()+0.5);
        discard();
        return InteractionResult.SUCCESS;
    }

    void repairSails(ServerPlayer player) {
        if(!canTrim(player) || sailDamage()<=0) return;
        var inv=player.getInventory();
        boolean paid=player.hasInfiniteMaterials() || Port.pay(player,net.minecraft.world.item.Items.STRING,2);
        if(!paid) {
            for(int i=0;i<inv.getContainerSize();i++) {
                if(inv.getItem(i).is(ItemTags.WOOL)) {
                    inv.removeItem(i,1);
                    inv.setChanged();
                    paid=true;
                    break;
                }
            }
        }
        if(!paid) { Helm.fail(player,"needCloth"); return; }
        sailDamage(0);
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.sailRepaired"));
    }

    void service(ServerPlayer player,int action) {
        if(bilge==null || bilge.cooldown>0 || !canUse(player) || Course.aboard(player)!=this) return;
        int room=action/10-1;
        action%=10;
        if(room>=bilge.tanks.size()) return;
        var inv=player.getInventory();
        if(action==1 && bilge.breach!=null) {
            var hole=bilge.holes.stream().filter(p->room<0 || bilge.tank(p)==room).findFirst().orElse(null);
            if(hole==null) return;
            if(gaps.contains(hole) && (parts.size()>=HullData.LIMIT || !DeckActions.clear(this,hole))) { Helm.fail(player,"space");return; }
            int slot=0;
            while(slot<inv.getContainerSize() && !inv.getItem(slot).is(ItemTags.PLANKS)) slot++;
            if(slot==inv.getContainerSize()) { Helm.fail(player,"needwood"); return; }
            var plank=inv.removeItem(slot,1);
            inv.setChanged();
            bilge.repair(hole);
            if(gaps.remove(hole)) {
                var next=new ArrayList<>(parts);
                next.add(new Part(hole,Block.byItem(plank.getItem()).defaultBlockState()));
                setHull(next);
            }
        } else if(action==2 && bilge.water>0) {
            if(inv.countItem(net.minecraft.world.item.Items.BUCKET)==0) { Helm.fail(player,"needbucket"); return; }
            bilge.bail(room,1);
        } else if(action==3 && bilge.pump && bilge.charge<=600) {
            if(!Port.pay(player,net.minecraft.world.item.Items.REDSTONE,1)) { Helm.fail(player,"needpower"); return; }
            bilge.charge+=600;
        } else return;
        bilge.cooldown=10;
        bilge.surface(roll(),pitch());
        syncWater();
        updateBilge();
    }

    /** Compute all empty interior hold cells (even under open deck hatches) enclosed by hull walls & keel. */
    void computeHoldInterior() {
        var found = new LinkedHashSet<BlockPos>();
        if (hydro != null) found.addAll(hydro.roomAt.keySet());
        if (parts.isEmpty()) { holdInterior = List.of(); return; }
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        Map<Long, int[]> rowX = new HashMap<>(); // (y, z) -> [minX, maxX]
        Map<Long, int[]> colZ = new HashMap<>(); // (y, x) -> [minZ, maxZ]
        Map<Long, Integer> floorY = new HashMap<>(); // (x, z) -> minY of hull
        for (Part p : parts) {
            if (Sail.isSail(p.state()) || Mast.isMast(p.state()) || p.state().is(Fleet.spire) || p.state().is(Fleet.shroud)) continue;
            int x = p.pos().getX(), y = p.pos().getY(), z = p.pos().getZ();
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            long rk = (((long) y) << 32) | (z & 0xFFFFFFFFL);
            rowX.compute(rk, (k, v) -> v == null ? new int[]{x, x} : new int[]{Math.min(v[0], x), Math.max(v[1], x)});
            long ck = (((long) y) << 32) | (x & 0xFFFFFFFFL);
            colZ.compute(ck, (k, v) -> v == null ? new int[]{z, z} : new int[]{Math.min(v[0], z), Math.max(v[1], z)});
            long fk = (((long) x) << 32) | (z & 0xFFFFFFFFL);
            floorY.merge(fk, y, Math::min);
        }
        int capY = Math.min(maxY, minY + 8);
        for (int y = minY + 1; y <= capY; y++) {
            for (var entry : rowX.entrySet()) {
                if ((int) (entry.getKey() >> 32) != y) continue;
                int z = (int) (long) entry.getKey();
                int[] rx = entry.getValue();
                for (int x = rx[0] + 1; x < rx[1]; x++) {
                    long ck = (((long) y) << 32) | (x & 0xFFFFFFFFL);
                    int[] cz = colZ.get(ck);
                    if (cz == null || z <= cz[0] || z >= cz[1]) continue;
                    Integer fy = floorY.get((((long) x) << 32) | (z & 0xFFFFFFFFL));
                    if (fy == null || fy >= y) continue;
                    var pos = new BlockPos(x, y, z);
                    if (!layout.at.containsKey(pos)) found.add(pos);
                }
            }
        }
        holdInterior = found.size() > 400 ? List.copyOf(new ArrayList<>(found).subList(0, 400)) : List.copyOf(found);
    }

    void updateBilgeAfterHit() {
        if (bilge == null) return;
        updateBilge();
        syncWater();
    }

    void setPumpActive(boolean on) {
        this.pumpActive = on;
        if (level() instanceof ServerLevel srv) {
            if (on) tickPump(srv);
            else restoreDrainedWater(srv);
        }
    }

    private void tickPump(ServerLevel srv) {
        boolean intactHold = (bilge == null || (bilge.water == 0 && bilge.holes.isEmpty())) && !holdInterior.isEmpty();
        boolean pumping = pumpActive && !pumpParts.isEmpty();
        if (!pumping && !intactHold) {
            if (!drainedWater.isEmpty()) restoreDrainedWater(srv);
            return;
        }
        // Avoid rapid water-chunk rebuilds during fast travel (prevents shader/Iris screen flicker)
        // unless a player is actually below the waterline inside the hull or pumping.
        double speedSq = getDeltaMovement().horizontalDistanceSqr();
        int seaY = srv.getSeaLevel();
        if (speedSq > 0.045 && !pumping) {
            boolean playerInHold = false;
            for (var pl : srv.players()) {
                if (pl.getY() < seaY + 0.2 && pl.distanceToSqr(this) < (layout.bow + 6) * (layout.bow + 6)) {
                    playerInHold = true;
                    break;
                }
            }
            if (!playerInHold) {
                if (!drainedWater.isEmpty()) restoreDrainedWater(srv);
                return;
            }
        }
        // Throttle world-water hold draining (even lighter during active turns to avoid chunk-mesh rebuild spikes)
        int pumpPeriod = Math.abs(turnRate) > 0.35 ? 16 : 6;
        if (tickCount % pumpPeriod != 0 && (Math.abs(turnRate) > 0.35 || position().distanceToSqr(lastPumpOrigin) < 1.44)) return;
        lastPumpOrigin = position();
        if (pumping && bilge != null && (bilge.water > 0 || !bilge.holes.isEmpty())) {
            Arrays.fill(bilge.amounts, 0);
            bilge.water = 0;
            bilge.holes.clear();
            bilge.breach = null;
            syncWater();
        }
        var nowInside = new HashSet<BlockPos>(holdInterior.size() * 2 + 16);
        var frame = frame();
        for (BlockPos cell : holdInterior) {
            Vec3 w = frame.point(cell);
            int wx = (int) Math.floor(w.x), wy = (int) Math.floor(w.y), wz = (int) Math.floor(w.z);
            if (wy < seaY) {
                nowInside.add(new BlockPos(wx, wy, wz));
                // Cover slight sub-block vertical offset from draft/waves
                if (wy + 1 < seaY) nowInside.add(new BlockPos(wx, wy + 1, wz));
            }
        }
        // Clear ocean water strictly inside the moving hold without neighbor flow cascades (flag 2)
        for (BlockPos wp : nowInside) {
            if (srv.isLoaded(wp) && srv.getBlockState(wp).is(Blocks.WATER)) {
                srv.setBlock(wp, Blocks.AIR.defaultBlockState(), 2);
                drainedWater.add(wp);
            }
        }
        // Restore ocean water cleanly behind the ship as it moves forward
        var it = drainedWater.iterator();
        while (it.hasNext()) {
            BlockPos old = it.next();
            if (!nowInside.contains(old)) {
                if (srv.isLoaded(old) && srv.getBlockState(old).isAir() && old.getY() < seaY) {
                    srv.setBlock(old, Blocks.WATER.defaultBlockState(), 2);
                }
                it.remove();
            }
        }
        // Visual feedback on deck so player sees the pump is actively running
        if (pumping && tickCount % 12 == 0) {
            for (Part p : pumpParts) {
                Vec3 pp = frame.point(p.pos());
                srv.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                    pp.x, pp.y + 0.9, pp.z, 4, 0.2, 0.25, 0.2, 0.06);
            }
        }
    }

    private void restoreDrainedWater(ServerLevel srv) {
        if (drainedWater.isEmpty()) return;
        int seaY = srv.getSeaLevel();
        for (BlockPos old : drainedWater) {
            if (srv.isLoaded(old) && srv.getBlockState(old).isAir() && old.getY() < seaY) {
                srv.setBlock(old, Blocks.WATER.defaultBlockState(), 2);
            }
        }
        drainedWater.clear();
    }

    private void computeLightParts() {
        var foundLights = new ArrayList<Part>();
        var foundRudders = new ArrayList<Part>();
        var foundPumps = new ArrayList<Part>();
        var foundOars = new ArrayList<Part>();
        var foundBoilers = new ArrayList<Part>();
        var foundEngines = new ArrayList<Part>();
        var foundPaddles = new ArrayList<Part>();
        var foundProps = new ArrayList<Part>();
        var foundStacks = new ArrayList<Part>();
        var foundCannons = new ArrayList<Part>();
        for (Part p : parts) {
            var st = p.state();
            if (st.getLightEmission() > 0) foundLights.add(p);
            if (st.is(Fleet.rudder)) foundRudders.add(p);
            if (st.is(Fleet.pump)) foundPumps.add(p);
            if (Fleet.oarlock != null && st.is(Fleet.oarlock)) foundOars.add(p);
            if (Fleet.steamBoiler != null && st.is(Fleet.steamBoiler)) foundBoilers.add(p);
            if (Machinery.isEngine(st)) foundEngines.add(p);
            if (Fleet.paddleWheel != null && st.is(Fleet.paddleWheel)) foundPaddles.add(p);
            if (Machinery.isScrewPropeller(st)) foundProps.add(p);
            if ((Fleet.smokestack != null && st.is(Fleet.smokestack)) || (Fleet.exhaustPipe != null && st.is(Fleet.exhaustPipe))) foundStacks.add(p);
            if (Cannon.isCannon(st)) foundCannons.add(p);
        }
        lightParts = foundLights.isEmpty() ? List.of() : List.copyOf(foundLights);
        rudderParts = foundRudders.isEmpty() ? List.of() : List.copyOf(foundRudders);
        pumpParts = foundPumps.isEmpty() ? List.of() : List.copyOf(foundPumps);
        oarParts = foundOars.isEmpty() ? List.of() : List.copyOf(foundOars);
        boilerParts = foundBoilers.isEmpty() ? List.of() : List.copyOf(foundBoilers);
        engineParts = foundEngines.isEmpty() ? List.of() : List.copyOf(foundEngines);
        paddleParts = foundPaddles.isEmpty() ? List.of() : List.copyOf(foundPaddles);
        propellerParts = foundProps.isEmpty() ? List.of() : List.copyOf(foundProps);
        smokestackParts = foundStacks.isEmpty() ? List.of() : List.copyOf(foundStacks);
        cannonParts = foundCannons.isEmpty() ? List.of() : List.copyOf(foundCannons);
        powertrain = Machinery.analyze(parts, layout.at);
        lastLightOrigin = Vec3.ZERO; // force light refresh after hull edit
    }

    static int steamFuelTicks(net.minecraft.world.item.ItemStack st) {
        if (st.isEmpty()) return 0;
        if (Fleet.gasCylinder != null && st.is(Fleet.gasCylinder)) return 2600;
        if (Fleet.fuelCanister != null && st.is(Fleet.fuelCanister)) return 2200;
        if (Fleet.crudeOilBucket != null && st.is(Fleet.crudeOilBucket)) return 1400;
        if (st.is(net.minecraft.world.item.Items.LAVA_BUCKET)) return 12000;
        if (st.is(net.minecraft.world.item.Items.COAL_BLOCK)) return 3600;
        if (st.is(net.minecraft.world.item.Items.BLAZE_ROD)) return 1200;
        if (st.is(net.minecraft.world.item.Items.BLAZE_POWDER)) return 700;
        if (st.is(net.minecraft.world.item.Items.DRIED_KELP_BLOCK)) return 1000;
        if (st.is(net.minecraft.world.item.Items.COAL) || st.is(net.minecraft.world.item.Items.CHARCOAL)) return 450;
        return 0;
    }

    boolean stokeBoiler(ServerPlayer player, net.minecraft.world.item.ItemStack hand) {
        if (!canUse(player) || !powertrain.hasAnyPower()) return false;
        int add = steamFuelTicks(hand);
        if (add <= 0) return false;
        boolean bucket = hand.is(net.minecraft.world.item.Items.LAVA_BUCKET) || (Fleet.crudeOilBucket != null && hand.is(Fleet.crudeOilBucket));
        if (!player.hasInfiniteMaterials()) {
            hand.shrink(1);
            if (bucket) player.getInventory().placeItemBackInInventory(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUCKET));
        }
        double eff = (powertrain.gasEngines() > 0 ? 1.45 : (powertrain.steamEngines() > 0 ? 1.30 : 1.0))
            * (powertrain.pipedEngines() > 0 ? 1.20 : 1.0);
        int cap = 36000 + (powertrain.fuelTanks() + powertrain.coalBunkers()) * 12000;
        steamTicks = Math.min(cap, steamTicks + (int) Math.round(add * eff));
        int boost = powertrain.hasInstantStart() ? 100 : Math.min(100, Math.max(25, steamPressure() + 25));
        entityData.set(STEAM_PRESSURE, boost);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            net.minecraft.sounds.SoundEvents.FIRECHARGE_USE, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.05f);
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.boilerStoked",
            steamTicks / 20, steamPressure()));
        return true;
    }

    void cycleTelegraph(ServerPlayer player, boolean reverseToggle) {
        if (!canUse(player)) { Helm.fail(player, "owner"); return; }
        if (!powertrain.hasAnyPower()) { Helm.fail(player, "needBoiler"); return; }
        int cur = telegraph();
        int next = reverseToggle ? (cur == -1 ? 0 : -1) : (cur >= 4 ? 0 : Math.max(0, cur) + 1);
        setTelegraph(next);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value(), net.minecraft.sounds.SoundSource.BLOCKS, 0.9f, 1.2f + next * 0.1f);
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("fleet.telegraphSet",
            net.minecraft.network.chat.Component.translatable("fleet.telegraph." + next),
            steamPressure(), steamTicks / 20));
    }

    static void cleanAllServerShips(net.minecraft.server.MinecraftServer server) {
        for (ServerLevel lvl : server.getAllLevels()) {
            var set = ACTIVE.get(lvl);
            if (set == null) continue;
            synchronized (set) {
                for (Ship s : set) {
                    s.restoreDrainedWater(lvl);
                    s.clearLights(lvl);
                }
            }
        }
    }

    /** Emit real dynamic world light (minecraft:light) for lanterns, torches, glowstone, etc. placed on the ship. */
    private void tickLights(ServerLevel srv) {
        if (lightParts.isEmpty()) {
            if (!placedLights.isEmpty()) clearLights(srv);
            return;
        }
        // Pause world minecraft:light block churn during fast travel so Iris/Sodium/shaders don't flicker
        // from 20Hz chunk lightmap & shadowmap rebuilds; ship deck lights still render fullbright on the hull mesh.
        if (getDeltaMovement().horizontalDistanceSqr() > 0.045) {
            if (!placedLights.isEmpty()) clearLights(srv);
            return;
        }
        // Only update chunk light blocks when ship moved >= 1.0 block (max once every 8 ticks)
        if (!placedLights.isEmpty() && (tickCount % 8 != 0 || position().distanceToSqr(lastLightOrigin) < 1.0)) return;
        lastLightOrigin = position();
        var target = new HashMap<BlockPos, Integer>(16);
        var frame = frame();
        for (Part p : lightParts) {
            int lv = Math.clamp(p.state().getLightEmission(), 1, 15);
            Vec3 w = frame.point(p.pos());
            BlockPos wp = BlockPos.containing(w);
            if (!srv.isLoaded(wp)) continue;
            BlockState cur = srv.getBlockState(wp);
            if (!cur.isAir() && !cur.is(Blocks.WATER) && !cur.is(Blocks.LIGHT)) {
                wp = wp.above();
            }
            target.merge(wp, lv, Math::max);
        }
        for (var entry : target.entrySet()) {
            BlockPos wp = entry.getKey();
            int lv = entry.getValue();
            if (!srv.isLoaded(wp)) continue;
            BlockState cur = srv.getBlockState(wp);
            if (cur.isAir() || cur.is(Blocks.WATER) || cur.is(Blocks.LIGHT)) {
                boolean wet = cur.is(Blocks.WATER) || (cur.is(Blocks.LIGHT) && cur.getValue(LightBlock.WATERLOGGED));
                BlockState next = Blocks.LIGHT.defaultBlockState()
                    .setValue(LightBlock.LEVEL, lv)
                    .setValue(LightBlock.WATERLOGGED, wet);
                if (!cur.equals(next)) srv.setBlock(wp, next, 2);
                placedLights.add(wp);
            }
        }
        var it = placedLights.iterator();
        while (it.hasNext()) {
            BlockPos old = it.next();
            if (!target.containsKey(old)) {
                if (srv.isLoaded(old)) {
                    BlockState cur = srv.getBlockState(old);
                    if (cur.is(Blocks.LIGHT)) {
                        boolean wet = cur.getValue(LightBlock.WATERLOGGED);
                        srv.setBlock(old, (wet ? Blocks.WATER : Blocks.AIR).defaultBlockState(), 2);
                    }
                }
                it.remove();
            }
        }
    }

    private void clearLights(ServerLevel srv) {
        if (placedLights.isEmpty()) return;
        for (BlockPos old : placedLights) {
            if (srv.isLoaded(old)) {
                BlockState cur = srv.getBlockState(old);
                if (cur.is(Blocks.LIGHT)) {
                    boolean wet = cur.getValue(LightBlock.WATERLOGGED);
                    srv.setBlock(old, (wet ? Blocks.WATER : Blocks.AIR).defaultBlockState(), 2);
                }
            }
        }
        placedLights.clear();
    }

    @Override public void onRemoval(RemovalReason reason) {
        if (level() instanceof ServerLevel srv) {
            restoreDrainedWater(srv);
            clearLights(srv);
        }
        super.onRemoval(reason);
    }
}

