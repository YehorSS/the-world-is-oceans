package fleet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Living ship crew: roles, duties, wages, XP, mood, physical deck NPCs and management networking. */
final class Crew {
    static final int MAX_CREW = 6;
    static final int BONUS_COST = 5;

    private static final String[] NAMES = {
        "Томас", "Мира", "Генрих", "Клара", "Оливер", "Агнесса",
        "Виктор", "София", "Бернард", "Елена", "Иван", "Марта", "Лукас", "Грета"
    };

    enum Duty {
        HELM("helm"),
        SAILS("sails"),
        REPAIR("repair"),
        GALLEY("galley"),
        GUNNERY("gunnery"),
        REST("rest");

        final String id;
        static final Duty[] ALL = values();
        Duty(String id) { this.id = id; }
        String key() { return "fleet.duty." + id; }
        static Duty byId(String id) {
            for (var d : ALL) if (d.id.equals(id)) return d;
            return SAILS;
        }
        static Duty byOrdinal(int i) { return ALL[Math.clamp(i, 0, ALL.length - 1)]; }
    }

    enum Role {
        SAILOR("sailor", 10, 1, 3, Duty.SAILS),
        CARPENTER("carpenter", 15, 2, 0, Duty.REPAIR),
        COOK("cook", 12, 1, 1, Duty.GALLEY),
        NAVIGATOR("navigator", 18, 2, 5, Duty.HELM),
        GUNNER("gunner", 16, 2, 4, Duty.GUNNERY),
        CAPTAIN("captain", 25, 3, 6, Duty.HELM);

        final String id;
        final int hireCost, baseWage, lookJob;
        final Duty primaryDuty;
        static final Role[] ALL = values();
        Role(String id, int hireCost, int baseWage, int lookJob, Duty primaryDuty) {
            this.id = id;
            this.hireCost = hireCost;
            this.baseWage = baseWage;
            this.lookJob = lookJob;
            this.primaryDuty = primaryDuty;
        }
        String key() { return "fleet.role." + id; }
        static Role byId(String id) {
            for (var r : ALL) if (r.id.equals(id)) return r;
            return SAILOR;
        }
        static Role byOrdinal(int i) { return ALL[Math.clamp(i, 0, ALL.length - 1)]; }
    }

    static final class Member {
        static final Codec<Member> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(m -> m.name),
            Codec.STRING.optionalFieldOf("role", "sailor").forGetter(m -> m.role.id),
            Codec.STRING.optionalFieldOf("duty", "sails").forGetter(m -> m.duty.id),
            Codec.INT.optionalFieldOf("xp", 0).forGetter(m -> m.xp),
            Codec.INT.optionalFieldOf("skill", 1).forGetter(m -> m.skill),
            Codec.INT.optionalFieldOf("mood", 75).forGetter(m -> m.mood),
            Codec.INT.optionalFieldOf("look", 6).forGetter(m -> m.look)
        ).apply(i, (name, role, duty, xp, skill, mood, look) ->
            new Member(name, Role.byId(role), Duty.byId(duty), xp, skill, mood, look)));

        final String name;
        final Role role;
        Duty duty;
        int xp;
        int skill;
        int mood;
        final int look;

        Member(String name, Role role, Duty duty, int xp, int skill, int mood, int look) {
            this.name = name;
            this.role = role;
            this.duty = duty;
            this.xp = Math.clamp(xp, 0, 1000);
            this.skill = Math.clamp(skill, 1, 10);
            this.mood = Math.clamp(mood, 0, 100);
            this.look = Math.clamp(look, 0, HarborNpc.Job.ALL.length * 2 - 1);
        }

        int level() { return 1 + xp / 100; }
        int wage() { return role.baseWage + (level() - 1) / 3; }

        double efficiency() {
            if (duty == Duty.REST) return 0.0;
            double match = duty == role.primaryDuty ? 1.25 : 0.85;
            double skillMult = 1.0 + 0.08 * (skill - 1);
            double moodMult = 0.5 + 0.7 * (mood / 100.0);
            return match * skillMult * moodMult;
        }

        boolean gainXp(int delta) {
            int before = level();
            xp = Math.clamp(xp + delta, 0, 1000);
            if (level() > before) {
                skill = Math.min(10, skill + 1);
                return true;
            }
            return false;
        }

        String summaryLine() {
            String roleRu = switch (role) {
                case SAILOR -> "Матрос";
                case CARPENTER -> "Плотник";
                case COOK -> "Кок";
                case NAVIGATOR -> "Штурман";
                case GUNNER -> "Канонир";
                case CAPTAIN -> "Капитан";
            };
            return name + " · " + roleRu + " ур." + level() + " (" + mood + "%)";
        }

        static Member hire(Ship ship, Role role, int slot) {
            int seed = Math.abs(ship.getStringUUID().hashCode() ^ (slot * 73 + role.ordinal() * 19));
            String name = NAMES[seed % NAMES.length];
            int look = role.lookJob * 2 + (seed & 1);
            int baseSkill = role == Role.CAPTAIN ? 3 : (role == Role.SAILOR ? 1 : 2);
            return new Member(name, role, role.primaryDuty, 0, baseSkill, 78, look);
        }

        static Member fromLegacy(Ship ship, String label, int slot) {
            Role role = Role.SAILOR;
            if (label.contains("Плотник")) role = Role.CARPENTER;
            else if (label.contains("Кок")) role = Role.COOK;
            else if (label.contains("Штурман")) role = Role.NAVIGATOR;
            else if (label.contains("Канонир")) role = Role.GUNNER;
            else if (label.contains("Капитан")) role = Role.CAPTAIN;
            String name = label.contains("·") ? label.substring(0, label.indexOf('·')).trim() : label.trim();
            if (name.isEmpty()) return hire(ship, role, slot);
            int seed = Math.abs(name.hashCode() + slot * 31);
            int look = role.lookJob * 2 + (seed & 1);
            return new Member(name, role, role.primaryDuty, 0, role == Role.SAILOR ? 1 : 2, 75, look);
        }
    }

    /** Server -> Client: open crew member sheet. */
    record View(int shipId, int slot, String name, int roleOrd, int dutyOrd, int xp, int skill,
                int mood, int wage, boolean canManage, String dialogueKey) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(Fleet.id("crew_view"));
        static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of(
            (buf, v) -> {
                ByteBufCodecs.VAR_INT.encode(buf, v.shipId);
                ByteBufCodecs.VAR_INT.encode(buf, v.slot);
                ByteBufCodecs.stringUtf8(48).encode(buf, v.name);
                ByteBufCodecs.VAR_INT.encode(buf, v.roleOrd);
                ByteBufCodecs.VAR_INT.encode(buf, v.dutyOrd);
                ByteBufCodecs.VAR_INT.encode(buf, v.xp);
                ByteBufCodecs.VAR_INT.encode(buf, v.skill);
                ByteBufCodecs.VAR_INT.encode(buf, v.mood);
                ByteBufCodecs.VAR_INT.encode(buf, v.wage);
                ByteBufCodecs.BOOL.encode(buf, v.canManage);
                ByteBufCodecs.stringUtf8(96).encode(buf, v.dialogueKey);
            },
            buf -> new View(
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.stringUtf8(48).decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.BOOL.decode(buf),
                ByteBufCodecs.stringUtf8(96).decode(buf)
            ));
        @Override public Type<View> type() { return TYPE; }
    }

    /** Client -> Server: 0..5 = set duty, 10 = pay bonus (+20 mood), 11 = dismiss. */
    record Command(int shipId, int slot, int action) implements CustomPacketPayload {
        static final Type<Command> TYPE = new Type<>(Fleet.id("crew_cmd"));
        static final StreamCodec<RegistryFriendlyByteBuf, Command> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Command::shipId,
            ByteBufCodecs.VAR_INT, Command::slot,
            ByteBufCodecs.VAR_INT, Command::action,
            Command::new);
        @Override public Type<Command> type() { return TYPE; }
    }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(View.TYPE, View.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Command.TYPE, Command.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Command.TYPE, (cmd, ctx) -> handleCommand(ctx.player(), cmd));
    }

    private static void handleCommand(ServerPlayer player, Command cmd) {
        if (player.isSpectator()) return;
        if (!(player.level().getEntity(cmd.shipId) instanceof Ship ship) || !ship.isAlive()) return;
        if (!ship.canBuild(player)) { Helm.fail(player, "owner"); return; }
        if (cmd.slot < 0 || cmd.slot >= ship.crew.size()) return;
        Member m = ship.crew.get(cmd.slot);
        if (cmd.action >= 0 && cmd.action < Duty.ALL.length) {
            m.duty = Duty.byOrdinal(cmd.action);
            player.sendSystemMessage(Component.translatable("fleet.crewDutySet",
                m.name, Component.translatable(m.duty.key())));
        } else if (cmd.action == 10) {
            if (!Wallet.change(player, -BONUS_COST)) { Helm.fail(player, "payment"); return; }
            m.mood = Math.min(100, m.mood + 20);
            player.sendSystemMessage(Component.translatable("fleet.crewBonusOk", m.name, m.mood));
        } else if (cmd.action == 11) {
            ship.crew.remove(cmd.slot);
            ship.syncCrewMirror();
            if (ship.registered) ShipRegistry.registerOrUpdate(player.level(), ship);
            syncEntities(player.level(), ship);
            player.sendSystemMessage(Component.translatable("fleet.crewDismissed", m.name));
            return;
        }
        ship.syncCrewMirror();
        if (ship.registered) ShipRegistry.registerOrUpdate(player.level(), ship);
    }

    /** Schedule phase of Minecraft day: 0=morning, 1=day/work, 2=evening, 3=night. */
    static int dayPhase(Level level) {
        long t = Math.floorMod(level.getDefaultClockTime(), 24000L);
        if (t < 2000L) return 0;
        if (t < 11500L) return 1;
        if (t < 13500L) return 2;
        return 3;
    }

    static String dialogueKey(Member m, Ship ship, Level level) {
        if (m.mood < 25) return "fleet.crew.talk.angry";
        if (ship.wind().hurricane()) return "fleet.crew.talk.storm";
        int phase = dayPhase(level);
        if (m.duty == Duty.REST || (phase == 3 && ship.getDeltaMovement().horizontalDistance() < 0.03))
            return "fleet.crew.talk.night";
        if (m.mood >= 85) return "fleet.crew.talk.happy." + m.role.id;
        return "fleet.crew.talk." + m.role.id + "." + (phase % 2);
    }

    // --- Ship gameplay bonuses from living crew ---

    static double sailCrewPower(Ship ship) {
        if (ship.crew.isEmpty()) return ship.sailors;
        double power = 0;
        for (var m : ship.crew) {
            if (m.duty == Duty.SAILS) power += m.efficiency();
            else if (m.duty == Duty.HELM) power += m.efficiency() * 0.35;
        }
        return Math.min(5.0, power);
    }

    static double speedBonus(Ship ship) {
        double bonus = 1.0;
        for (var m : ship.crew) {
            if (m.role == Role.NAVIGATOR && m.duty == Duty.HELM) bonus += 0.08 * m.efficiency();
            else if (m.duty == Duty.SAILS) bonus += 0.025 * m.efficiency();
        }
        return Math.min(1.22, bonus);
    }

    static double rudderBonus(Ship ship) {
        double bonus = 1.0;
        for (var m : ship.crew) {
            if ((m.role == Role.CAPTAIN || m.role == Role.NAVIGATOR) && m.duty == Duty.HELM)
                bonus += 0.10 * m.efficiency();
        }
        return Math.min(1.28, bonus);
    }

    static double cannonReloadScale(Ship ship) {
        if (ship == null) return 1.0;
        double reduction = 0;
        for (var m : ship.crew) {
            if (m.duty == Duty.GUNNERY) reduction += (m.role == Role.GUNNER ? 0.22 : 0.10) * m.efficiency();
        }
        return Math.clamp(1.0 - reduction, 0.62, 1.0);
    }

    // --- Server tick: spawn physical sailors, active duties, wages, XP, mood ---

    static void tickShip(ServerLevel world, Ship ship) {
        if (ship.parts.isEmpty()) return;
        if (ship.voyage >= 0) {
            if (ship.crew.isEmpty()) {
                ship.crew.add(Member.hire(ship, Role.CAPTAIN, 0));
                ship.crew.add(Member.hire(ship, Role.SAILOR, 1));
                ship.crew.add(Member.hire(ship, Role.GUNNER, 2));
            }
            if (ship.tickCount <= 2 || ship.tickCount % 20 == 0) syncEntities(world, ship);
            return;
        }
        if (ship.crew.isEmpty() && ship.sailors > 0) ship.ensureCrewFromLegacy();
        if (ship.crew.isEmpty()) return;

        if (ship.tickCount <= 2 || ship.tickCount % 20 == 0) syncEntities(world, ship);

        // Carpenter auto-repairs sail wear
        if (ship.tickCount % 100 == 0 && ship.sailDamage() > 0) {
            double repairPower = 0;
            for (var m : ship.crew) if (m.duty == Duty.REPAIR) repairPower += m.efficiency();
            if (repairPower > 0.1) {
                int fix = Math.max(1, (int) Math.round(repairPower * 2.5));
                ship.sailDamage(ship.sailDamage() - fix);
            }
        }

        // Cook feeds/heals authorized players aboard
        if (ship.tickCount % 160 == 0) {
            double cookPower = 0;
            for (var m : ship.crew) if (m.duty == Duty.GALLEY) cookPower += m.efficiency();
            if (cookPower > 0.2) {
                for (var p : world.players()) {
                    if (!p.isSpectator() && ship.canUse(p) && p.distanceToSqr(ship) < (ship.layout.radius + 4) * (ship.layout.radius + 4)) {
                        if (p.getFoodData().needsFood()) p.getFoodData().eat(2, 0.4f);
                        if (p.getHealth() < p.getMaxHealth()) p.heal((float) Math.min(2.0, cookPower));
                    }
                }
            }
        }

        // Wage, XP & mood cycle every 1200 ticks (1 minute)
        if (ship.tickCount > 0 && ship.tickCount % 1200 == 0) {
            runCycle(world, ship);
        }
    }

    static void runCycle(ServerLevel world, Ship ship) {
        if (ship.crew.isEmpty()) return;
        int totalWage = 0;
        boolean hasCook = false, hasCaptain = false;
        for (var m : ship.crew) {
            totalWage += m.wage();
            if (m.duty == Duty.GALLEY && m.efficiency() > 0.2) hasCook = true;
            if (m.role == Role.CAPTAIN && m.duty != Duty.REST) hasCaptain = true;
        }
        boolean paid = chargeOwner(world, ship.owner, totalWage);
        boolean sailing = ship.getDeltaMovement().horizontalDistance() > 0.025;
        boolean storm = ship.wind().hurricane();
        boolean night = dayPhase(world) == 3;
        ServerPlayer onlineOwner = findPlayer(world, ship.owner);

        if (!paid && onlineOwner != null) {
            onlineOwner.sendSystemMessage(Component.translatable("fleet.crewUnpaid", ship.number(), totalWage));
        }

        for (var m : ship.crew) {
            int moodDelta = paid ? 5 : -18;
            if (hasCook) moodDelta += 6;
            if (hasCaptain) moodDelta += 3;
            if (m.duty == Duty.REST) moodDelta += 10;
            else if (night && !sailing) moodDelta += 4;
            if (storm && m.duty != Duty.REST) moodDelta -= 5;
            m.mood = Math.clamp(m.mood + moodDelta, 0, 100);

            if (m.duty != Duty.REST) {
                int xpGain = sailing ? 16 : 6;
                if (storm) xpGain += 6;
                if (m.gainXp(xpGain) && onlineOwner != null) {
                    onlineOwner.sendSystemMessage(Component.translatable("fleet.crewLevelUp",
                        m.name, m.level(), m.skill));
                }
            }
        }
        ship.syncCrewMirror();
        if (ship.registered) ShipRegistry.registerOrUpdate(world, ship);
    }

    private static boolean chargeOwner(ServerLevel world, String ownerId, int amount) {
        if (amount <= 0 || ownerId == null || ownerId.isEmpty()) return true;
        ServerPlayer online = findPlayer(world, ownerId);
        if (online != null) return Wallet.change(online, -amount);
        var eco = Economy.get(world);
        long bal = eco.accounts.getOrDefault(ownerId, 0L);
        if (bal < amount) return false;
        eco.accounts.put(ownerId, bal - amount);
        eco.setDirty();
        return true;
    }

    private static ServerPlayer findPlayer(ServerLevel world, String uuid) {
        if (uuid == null || uuid.isEmpty()) return null;
        try { return world.getServer().getPlayerList().getPlayer(UUID.fromString(uuid)); }
        catch (IllegalArgumentException e) { return null; }
    }

    static void syncEntities(ServerLevel world, Ship ship) {
        if (!ship.isAlive() || ship.parts.isEmpty()) return;
        var existing = world.getEntitiesOfClass(Sailor.class, ship.extent().inflate(12),
            s -> s.isAlive() && s.shipId() == ship.getId());
        Map<Integer, Sailor> bySlot = new HashMap<>();
        for (var s : existing) {
            int slot = s.slot();
            if (slot < 0 || slot >= ship.crew.size() || bySlot.containsKey(slot)) {
                s.discard();
            } else {
                bySlot.put(slot, s);
                s.syncFromMember(ship, ship.crew.get(slot));
            }
        }
        for (int i = 0; i < ship.crew.size(); i++) {
            if (bySlot.containsKey(i)) continue;
            var m = ship.crew.get(i);
            var npc = new Sailor(Fleet.crewNpc, world);
            Vec3 local = pickStation(ship, m.duty, i, world);
            npc.bind(ship, i, m, local);
            Vec3 wpos = ship.frame().world(local);
            npc.snapTo(wpos.x, wpos.y, wpos.z, ship.getYRot(), 0);
            world.addFreshEntity(npc);
        }
    }

    /** Pick a valid walkable local deck point near the block type associated with a duty. */
    static Vec3 pickStation(Ship ship, Duty duty, int slot, Level level) {
        BlockPos anchor = BlockPos.ZERO;
        if (duty == Duty.REST || (dayPhase(level) == 3 && ship.getDeltaMovement().horizontalDistance() < 0.03)) {
            anchor = findBlock(ship, p -> p.state().is(net.minecraft.tags.BlockTags.BEDS), BlockPos.ZERO);
        } else if (duty == Duty.SAILS) {
            anchor = findBlock(ship, p -> p.state().is(Fleet.winch) || Mast.isMast(p.state()), new BlockPos(0, 0, 2));
        } else if (duty == Duty.GUNNERY) {
            anchor = findBlock(ship, p -> Cannon.isCannon(p.state()), new BlockPos(slot % 2 == 0 ? 2 : -2, 0, 0));
        } else if (duty == Duty.GALLEY) {
            anchor = findBlock(ship, p -> p.state().is(Blocks.FURNACE) || p.state().is(Blocks.BARREL), new BlockPos(0, 0, -2));
        } else if (duty == Duty.HELM) {
            anchor = new BlockPos(slot % 2 == 0 ? 1 : -1, 0, -1);
        } else if (duty == Duty.REPAIR) {
            int[] offsets = {-2, 2, 0, -1, 1, 3};
            anchor = new BlockPos(offsets[slot % offsets.length], 0, offsets[(slot + 2) % offsets.length]);
        }

        // Spiral around anchor to find a walkable deck spot with 2 blocks of headroom
        for (int r = 0; r <= 6; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    double lx = anchor.getX() + dx + ((slot % 3) - 1) * 0.18;
                    double lz = anchor.getZ() + dz + ((slot / 3) - 0.5) * 0.18;
                    double ly = DeckPhysics.localFloorY(ship.layout, lx, anchor.getY() + 0.5, lz, 0.28);
                    if (Double.isNaN(ly)) ly = DeckPhysics.localFloorY(ship.layout, lx, ship.layout.top - 1, lz, 0.28);
                    if (!Double.isNaN(ly)) {
                        BlockPos head = BlockPos.containing(lx + 0.5, ly + 1.2, lz + 0.5);
                        var headPart = ship.layout.at.get(head);
                        if (headPart == null || ship.layout.shapes.get(headPart.state()).isEmpty()) {
                            return new Vec3(lx, ly, lz);
                        }
                    }
                }
            }
        }
        // Fallback: right behind helm
        double y = DeckPhysics.localFloorY(ship.layout, 0, 0.5, -1, 0.28);
        return new Vec3((slot - 2.5) * 0.4, Double.isNaN(y) ? 0.5 : y, -1.2);
    }

    private static BlockPos findBlock(Ship ship, java.util.function.Predicate<Part> pred, BlockPos fallback) {
        for (var p : ship.parts) if (pred.test(p)) return p.pos();
        return fallback;
    }

    // --- Physical Sailor Entity locked smoothly to ship local coordinates ---

    static final class Sailor extends PathfinderMob implements Npc {
        private static final EntityDataAccessor<Integer> SHIP_ID = SynchedEntityData.defineId(Sailor.class, EntityDataSerializers.INT);
        private static final EntityDataAccessor<Integer> LOOK = SynchedEntityData.defineId(Sailor.class, EntityDataSerializers.INT);
        private static final EntityDataAccessor<Integer> SLOT = SynchedEntityData.defineId(Sailor.class, EntityDataSerializers.INT);
        private static final EntityDataAccessor<Vector3fc> LOCAL_POS = SynchedEntityData.defineId(Sailor.class, EntityDataSerializers.VECTOR3);
        private static final EntityDataAccessor<Float> LOCAL_YAW = SynchedEntityData.defineId(Sailor.class, EntityDataSerializers.FLOAT);
        private static final EntityDataAccessor<Boolean> MOVING = SynchedEntityData.defineId(Sailor.class, EntityDataSerializers.BOOLEAN);

        private Vec3 localPos = Vec3.ZERO;
        private Vec3 localTarget = Vec3.ZERO;
        private float localYaw = 0f;
        private int retargetTicks = 40;

        Sailor(EntityType<? extends Sailor> type, Level level) {
            super(type, level);
            setNoGravity(true);
            noPhysics = true;
            setInvulnerable(true);
        }

        int shipId() { return entityData.get(SHIP_ID); }
        int look() { return entityData.get(LOOK); }
        int slot() { return entityData.get(SLOT); }

        void bind(Ship ship, int slot, Member m, Vec3 startLocal) {
            entityData.set(SHIP_ID, ship.getId());
            entityData.set(SLOT, slot);
            localPos = startLocal;
            localTarget = startLocal;
            entityData.set(LOCAL_POS, new Vector3f((float) startLocal.x, (float) startLocal.y, (float) startLocal.z));
            syncFromMember(ship, m);
        }

        void syncFromMember(Ship ship, Member m) {
            entityData.set(LOOK, m.look);
            Component title = Component.literal(m.name + " · ")
                .append(Component.translatable(m.role.key()));
            if (!title.equals(getCustomName())) setCustomName(title);
            setCustomNameVisible(false);
        }

        @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
            super.defineSynchedData(data);
            data.define(SHIP_ID, -1);
            data.define(LOOK, 6);
            data.define(SLOT, 0);
            data.define(LOCAL_POS, new Vector3f(0f, 0f, 0f));
            data.define(LOCAL_YAW, 0f);
            data.define(MOVING, false);
        }

        @Override public boolean isPushable() { return false; }
        @Override protected void doPush(Entity other) {}
        @Override protected void pushEntities() {}
        @Override public boolean canBeHitByProjectile() { return false; }
        @Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }
        @Override public boolean removeWhenFarAway(double dist) { return false; }
        @Override public boolean isAffectedByFluids() { return false; }

        @Override public void tick() {
            Entity parent = level().getEntity(shipId());
            if (!(parent instanceof Ship ship) || !ship.isAlive() || ship.parts.isEmpty()) {
                if (!level().isClientSide()) discard();
                return;
            }
            if (level().isClientSide()) {
                Vector3fc lp = entityData.get(LOCAL_POS);
                Vec3 worldPos = ship.frame().world(lp.x(), lp.y(), lp.z());
                xo = getX(); yo = getY(); zo = getZ();
                setPos(worldPos.x, worldPos.y, worldPos.z);
                float yaw = ship.getYRot() + entityData.get(LOCAL_YAW);
                yRotO = getYRot();
                setYRot(yaw);
                yBodyRotO = yBodyRot;
                yBodyRot = yaw;
                yHeadRotO = yHeadRot;
                yHeadRot = yaw;
                walkAnimation.update(entityData.get(MOVING) ? 0.55f : 0.0f, 0.4f, 1.0f);
                return;
            }

            // Server-side local deck patrolling
            int s = slot();
            if (s < 0 || s >= ship.crew.size()) { discard(); return; }
            Member m = ship.crew.get(s);

            if (--retargetTicks <= 0) {
                retargetTicks = 80 + random.nextInt(100);
                Vec3 station = pickStation(ship, m.duty, s, level());
                // Small patrol offset around station when not resting
                if (m.duty != Duty.REST && random.nextFloat() < 0.65f) {
                    double ox = (random.nextDouble() - 0.5) * 2.2;
                    double oz = (random.nextDouble() - 0.5) * 2.2;
                    double fy = DeckPhysics.localFloorY(ship.layout, station.x + ox, station.y + 0.3, station.z + oz, 0.28);
                    if (!Double.isNaN(fy)) station = new Vec3(station.x + ox, fy, station.z + oz);
                }
                localTarget = station;
            }

            Vec3 diff = localTarget.subtract(localPos);
            double dist = Math.hypot(diff.x, diff.z);
            boolean moving = false;
            if (dist > 0.14) {
                double step = Math.min(0.085, dist);
                double nx = localPos.x + diff.x / dist * step;
                double nz = localPos.z + diff.z / dist * step;
                double fy = DeckPhysics.localFloorY(ship.layout, nx, localPos.y + 0.35, nz, 0.28);
                if (!Double.isNaN(fy)) {
                    localPos = new Vec3(nx, fy, nz);
                    localYaw = (float) Math.toDegrees(Math.atan2(-diff.x, diff.z));
                    moving = true;
                } else {
                    localTarget = localPos;
                }
            } else {
                // Keep feet snapped to deck if hull was edited
                double fy = DeckPhysics.localFloorY(ship.layout, localPos.x, localPos.y + 0.35, localPos.z, 0.28);
                if (!Double.isNaN(fy)) localPos = new Vec3(localPos.x, fy, localPos.z);
                else localPos = pickStation(ship, m.duty, s, level());
            }

            Vec3 worldPos = ship.frame().world(localPos);
            setPos(worldPos.x, worldPos.y, worldPos.z);
            float yaw = ship.getYRot() + localYaw;
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);
            entityData.set(LOCAL_POS, new Vector3f((float) localPos.x, (float) localPos.y, (float) localPos.z));
            entityData.set(LOCAL_YAW, localYaw);
            entityData.set(MOVING, moving);
        }

        @Override protected InteractionResult mobInteract(Player player, InteractionHand hand) {
            if (player.isSpectator() || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (player instanceof ServerPlayer sp && level().getEntity(shipId()) instanceof Ship ship && ship.isAlive()) {
                int s = slot();
                if (s < 0 || s >= ship.crew.size()) return InteractionResult.PASS;
                Member m = ship.crew.get(s);
                if (!ship.canUse(sp)) {
                    sp.sendSystemMessage(Component.literal(m.name + ": ")
                        .append(Component.translatable("fleet.crew.talk.stranger")));
                    return InteractionResult.SUCCESS;
                }
                String key = dialogueKey(m, ship, level());
                sp.sendSystemMessage(Component.literal(m.name + ": ").append(Component.translatable(key)));
                if (ServerPlayNetworking.canSend(sp, View.TYPE)) {
                    ServerPlayNetworking.send(sp, new View(
                        ship.getId(), s, m.name, m.role.ordinal(), m.duty.ordinal(),
                        m.xp, m.skill, m.mood, m.wage(), ship.canBuild(sp), key));
                }
            }
            return InteractionResult.SUCCESS;
        }
    }
}
