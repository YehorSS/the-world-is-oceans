package fleet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.*;

/**
 * Naval Combat AI, Pirate Factions, Crew Gunner Auto-Fire, Wanted/Bounty System,
 * Privateer Letters of Marque, Smuggling, and Physical Ship Hold Freight Contracts!
 */
final class Piracy extends SavedData {
    static final int FREIGHT_DEPOSIT = 15;
    static final int CONTRABAND_BUY = 20;
    static final int CONTRABAND_SELL = 60;
    static final int MARQUE_COST = 35;

    record Freight(long originPort, int crates) {
        static final Codec<Freight> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("origin").forGetter(Freight::originPort),
            Codec.INT.fieldOf("crates").forGetter(Freight::crates)
        ).apply(i, Freight::new));
    }

    static final Codec<Piracy> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("wanted", Map.of()).forGetter(p -> p.wanted),
        Codec.unboundedMap(Codec.STRING, Freight.CODEC).optionalFieldOf("freights", Map.of()).forGetter(p -> p.freights)
    ).apply(i, Piracy::new));

    static final SavedDataType<Piracy> TYPE = new SavedDataType<>(Fleet.id("piracy"), Piracy::new, CODEC, null);

    final Map<String, Integer> wanted = new HashMap<>();
    final Map<String, Freight> freights = new HashMap<>();

    Piracy() {}
    Piracy(Map<String, Integer> w, Map<String, Freight> f) {
        wanted.putAll(w);
        freights.putAll(f);
    }

    static Piracy get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static void setup() {
        ServerTickEvents.END_LEVEL_TICK.register(world -> {
            if (world.dimension() != Level.OVERWORLD || world.players().isEmpty()) return;
            if (world.getGameTime() % 45 == 0) tickCoastalDefenses(world);
        });
    }

    static int wantedStars(ServerPlayer player) {
        return get(player.level()).wanted.getOrDefault(player.getStringUUID(), 0);
    }

    static boolean isCorsairPort(ServerLevel world, BlockPos desk, String playerId) {
        if (HarborFeature.styleFor(desk.offset(0, -1, 2)) == 3) return true; // Style 3 = Free Corsair Fortified Cove
        var city = Economy.get(world).towns.get(desk.asLong());
        if (city == null) return false;
        var off = city.offices.get(playerId);
        return off != null && off.kind == 2; // Player owns a Pirate Office here
    }

    static boolean hasValidLetterOfMarque(ServerPlayer player, Ship npcTarget) {
        if (Fleet.letterOfMarque == null || player.getInventory().countItem(Fleet.letterOfMarque) <= 0) return false;
        if (npcTarget.caravanDest == null) return false;
        return Kingdoms.playerRelation(player.level(), player, npcTarget.caravanDest) == Kingdoms.WAR;
    }

    static void onAttackNpcShip(ServerPlayer attacker, Ship npcShip) {
        if (npcShip.voyage < 0) return;
        npcShip.hostileToPlayers = true;
        if (attacker == null || npcShip.pirate) return;
        if (hasValidLetterOfMarque(attacker, npcShip)) return; // Legal privateering against enemy nation!
        var p = get(attacker.level());
        String uid = attacker.getStringUUID();
        int prev = p.wanted.getOrDefault(uid, 0);
        int next = Math.min(5, prev + 1);
        if (next > prev) {
            p.wanted.put(uid, next);
            p.setDirty();
            attacker.sendSystemMessage(Component.translatable("fleet.wantedUp", "★".repeat(next)));
        }
    }

    static void onPirateDefeated(ServerLevel world, ServerPlayer hero) {
        if (hero == null) return;
        Wallet.change(hero, 25);
        var p = get(world);
        String uid = hero.getStringUUID();
        int cur = p.wanted.getOrDefault(uid, 0);
        if (cur > 0) {
            if (cur == 1) p.wanted.remove(uid);
            else p.wanted.put(uid, cur - 1);
            p.setDirty();
        }
        hero.sendSystemMessage(Component.translatable("fleet.pirateBountyPaid", 25));
    }

    // --- 1. NPC Ship Broadside Naval Combat AI ---

    static void tickNpcCombat(ServerLevel world, Ship npc) {
        if (world.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
        if (npc.npcSinking || npc.npcBoarded || npc.cannonParts.isEmpty()) return;
        if (npc.combatCooldown > 0) npc.combatCooldown--;
        if ((npc.tickCount + npc.getId()) % 10 != 0) return;

        Entity target = findNpcTarget(world, npc);
        if (target == null) return;

        Vec3 delta = target.position().subtract(npc.position());
        double dist = Math.hypot(delta.x, delta.z);
        if (dist < 4.0 || dist > 96.0) return;

        // Broadside tactical steering: close in at 45 deg when far, swing broadside (~84 deg) within gun range!
        float bearingToTarget = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float rel = Mth.wrapDegrees(bearingToTarget - npc.getYRot());
        float sideSign = rel >= 0 ? 1f : -1f;
        float desiredAngle = dist > 56.0 ? 42f : 84f;
        float desiredYaw = bearingToTarget - sideSign * desiredAngle;
        float turnStep = Mth.clamp(Mth.wrapDegrees(desiredYaw - npc.getYRot()), -3.2f, 3.2f);
        npc.setYRot(npc.getYRot() + turnStep);

        if (npc.combatCooldown > 0) return;
        if (fireBroadsideAt(world, npc, null, target, Ballistics.CANNONBALL)) {
            npc.combatCooldown = npc.pirate ? 38 : 48;
        }
    }

    private static Entity findNpcTarget(ServerLevel world, Ship npc) {
        double range = 92.0;
        AABB search = npc.getBoundingBox().inflate(range, 28.0, range);
        Entity best = null;
        double bestDistSq = range * range;

        for (ServerPlayer p : world.players()) {
            if (p.isSpectator() || !p.isAlive() || p.isCreative()) continue;
            double d2 = p.distanceToSqr(npc);
            if (d2 >= bestDistSq) continue;
            boolean enemy = npc.pirate || npc.hostileToPlayers
                || (npc.lastAttackerPlayer != null && npc.lastAttackerPlayer.equals(p.getUUID()))
                || wantedStars(p) >= 2
                || (npc.caravanDest != null && Kingdoms.playerRelation(world, p, npc.caravanDest) == Kingdoms.WAR);
            if (enemy) {
                Ship pShip = p.getVehicle() instanceof Ship v ? v : Course.aboard(p);
                best = pShip != null ? pShip : p;
                bestDistSq = d2;
            }
        }
        // Pirates also raid peaceful merchant ships if no player target is closer!
        if (npc.pirate && best == null) {
            for (Ship other : world.getEntitiesOfClass(Ship.class, search,
                    s -> s != npc && s.isAlive() && !s.npcSinking && !s.pirate)) {
                double d2 = other.distanceToSqr(npc);
                if (d2 < bestDistSq) {
                    best = other;
                    bestDistSq = d2;
                }
            }
        }
        return best;
    }

    // --- 2. Player Ship Hired Gunner Auto-Fire ---

    static void tickCrewAutoFire(ServerLevel world, Ship ship) {
        if (!ship.autoFire || ship.editing() || ship.cannonParts.isEmpty() || ship.crew.isEmpty()) return;
        if (ship.combatCooldown > 0) { ship.combatCooldown--; return; }
        if ((ship.tickCount + ship.getId()) % 12 != 0) return;

        double gunnerSkill = 0;
        for (var m : ship.crew) {
            if (m.duty == Crew.Duty.GUNNERY) gunnerSkill += m.efficiency();
        }
        if (gunnerSkill < 0.2) return;

        Entity target = findCrewTarget(world, ship);
        if (target == null) return;

        // Draw ammunition from any chest/barrel/hopper in the ship's Cargo hold!
        ItemStack shell = ship.cargo.consumeMatching(Cannon::isShell);
        if (shell.isEmpty()) return;
        int ammoKind = Cannon.shellKind(shell);

        ServerPlayer ownerOnline = null;
        if (!ship.owner.isEmpty()) {
            try { ownerOnline = world.getServer().getPlayerList().getPlayer(UUID.fromString(ship.owner)); }
            catch (IllegalArgumentException ignored) {}
        }
        if (fireBroadsideAt(world, ship, ownerOnline, target, ammoKind)) {
            ship.combatCooldown = Math.max(18, (int) Math.round(44.0 / (1.0 + 0.35 * gunnerSkill)));
        } else {
            // Target wasn't inside any unmanned cannon's traverse cone — put the shell back into cargo!
            for (var box : ship.cargo.boxes.values()) {
                for (int i = 0; i < box.getContainerSize(); i++) {
                    var st = box.getItem(i);
                    if (st.isEmpty()) { box.setItem(i, shell); shell = ItemStack.EMPTY; break; }
                    if (ItemStack.isSameItemSameComponents(st, shell) && st.getCount() < st.getMaxStackSize()) {
                        st.grow(1); shell = ItemStack.EMPTY; break;
                    }
                }
                if (shell.isEmpty()) break;
            }
        }
    }

    private static Entity findCrewTarget(ServerLevel world, Ship ship) {
        double range = 94.0;
        AABB area = ship.getBoundingBox().inflate(range, 28.0, range);
        Entity best = null;
        double bestD2 = range * range;

        // Priority 1: Kraken tentacles attacking the ship
        for (var tentacle : world.getEntitiesOfClass(SeaMonsters.Tentacle.class, area, Entity::isAlive)) {
            double d2 = tentacle.distanceToSqr(ship);
            if (d2 < bestD2) { best = tentacle; bestD2 = d2; }
        }
        if (best != null) return best;

        // Priority 2: Pirates, hostile NPC warships, or the last vessel that hit us
        for (Ship other : world.getEntitiesOfClass(Ship.class, area, s -> s != ship && s.isAlive() && !s.npcSinking)) {
            boolean hostile = (other.voyage >= 0 && (other.pirate || other.hostileToPlayers))
                || (ship.lastAttackerShip != null && ship.lastAttackerShip.equals(other.getUUID()));
            if (!hostile) continue;
            double d2 = other.distanceToSqr(ship);
            if (d2 < bestD2) { best = other; bestD2 = d2; }
        }
        return best;
    }

    /** Pick an available deck cannon whose range-dependent traverse sector covers the target and fire a ballistically-led shot! */
    static boolean fireBroadsideAt(ServerLevel world, Ship shooterShip, ServerPlayer ownerCredit, Entity target, int ammoKind) {
        Vec3 targetCenter = target.position().add(0, target instanceof Ship ? 1.2 : target.getBbHeight() * 0.55, 0);
        for (Part part : shooterShip.cannonParts) {
            if (Cannon.isMannedByPlayer(shooterShip.getId(), part.pos())) continue;
            var st = part.state();
            if (!(st.getBlock() instanceof Cannon cannonBlock)) continue;
            Direction facing = st.getValue(Furniture.FACING);
            int kind = Cannon.kindOf(st);
            int mods = Cannon.modMask(st);
            float worldYaw = shooterShip.getYRot() + facing.toYRot();
            float maxArc = Cannon.maxTraverseDeg(kind, mods);

            Vec3 gunWorld = shooterShip.frame().point(part.pos()).add(0, 0.68, 0);
            double spd = Cannon.effectiveMuzzleSpeed(cannonBlock.muzzleSpeed, mods) * Ballistics.spec(ammoKind).speedScale();
            double dist = gunWorld.distanceTo(targetCenter);
            double flightTicks = dist / Math.max(0.8, spd * 0.88);
            Vec3 predicted = targetCenter.add(target.getDeltaMovement().scale(Math.min(45.0, flightTicks)));
            // Compensate gravity drop (0.028 blocks/tick^2)
            double dropComp = 0.5 * 0.028 * flightTicks * flightTicks * 0.72;
            Vec3 rawAim = predicted.add(0, dropComp, 0).subtract(gunWorld);
            float aimYaw = (float) Math.toDegrees(Math.atan2(-rawAim.x, rawAim.z));
            if (Math.abs(Mth.wrapDegrees(aimYaw - worldYaw)) > maxArc) continue;

            Vec3 clampedDir = Cannon.clampAimToSector(rawAim.normalize(), worldYaw, kind, mods);
            Vec3 muzzle = gunWorld.add(clampedDir.scale((mods & Cannon.MOD_BARREL) != 0 ? 1.45 : 1.05));
            return Cannon.spawnShot(world, ownerCredit, muzzle, clampedDir, shooterShip, part.pos(), ammoKind, cannonBlock, mods);
        }
        return false;
    }

    // --- 3. Coastal Fort / Harbor Artillery Defense ---

    private static void tickCoastalDefenses(ServerLevel world) {
        if (world.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
        var eco = Economy.get(world);
        if (eco.towns.isEmpty()) return;
        for (ServerPlayer player : world.players()) {
            if (player.isSpectator() || player.isCreative() || !player.isAlive()) continue;
            int stars = wantedStars(player);
            for (long key : eco.towns.keySet()) {
                BlockPos desk = BlockPos.of(key);
                if (!desk.closerToCenterThan(player.position(), 80) || !world.isLoaded(desk)) continue;
                boolean corsair = HarborFeature.styleFor(desk.offset(0, -1, 2)) == 3;
                boolean shoot = (!corsair && stars >= 3) || Kingdoms.playerRelation(world, player, desk) == Kingdoms.WAR;
                if (!shoot) continue;
                // Search nearby fort/harbor cannons within 28 blocks of desk
                Entity target = player.getVehicle() instanceof Ship v ? v : player;
                for (BlockPos cp : BlockPos.betweenClosed(desk.offset(-26, -2, -16), desk.offset(26, 12, 26))) {
                    if (!world.isLoaded(cp)) continue;
                    var st = world.getBlockState(cp);
                    if (!(st.getBlock() instanceof Cannon cannonBlock)) continue;
                    float facingYaw = st.getValue(Furniture.FACING).toYRot();
                    int kind = Cannon.kindOf(st);
                    int mods = Cannon.modMask(st);
                    Vec3 gunPos = Vec3.atCenterOf(cp).add(0, 0.25, 0);
                    Vec3 rawAim = target.position().add(0, 1.1, 0).subtract(gunPos);
                    float aimYaw = (float) Math.toDegrees(Math.atan2(-rawAim.x, rawAim.z));
                    if (Math.abs(Mth.wrapDegrees(aimYaw - facingYaw)) <= Cannon.maxTraverseDeg(kind, mods)) {
                        Vec3 dir = Cannon.clampAimToSector(rawAim.normalize(), facingYaw, kind, mods);
                        Cannon.spawnShot(world, null, gunPos.add(dir.scale(1.1)), dir, null, cp, Ballistics.CANNONBALL, cannonBlock, mods);
                        break;
                    }
                }
            }
        }
    }
}
