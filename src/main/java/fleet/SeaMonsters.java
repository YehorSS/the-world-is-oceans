package fleet;

import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

/**
 * Deep-Ocean Kraken Sea Boss:
 * Encircles ships in deep storm waters (or via /ship kraken) with giant writhing Tentacles,
 * displays a live Boss Bar, drags ship speed until shot with cannons/muskets or hacked off with cutlasses,
 * and drops rich Abyssal treasure!
 */
final class SeaMonsters {
    private static final class Encounter {
        final UUID shipId;
        final ServerBossEvent bar;
        final List<UUID> tentacles = new ArrayList<>();
        float maxTotalHp;

        Encounter(UUID shipId) {
            this.shipId = shipId;
            this.bar = new ServerBossEvent(UUID.randomUUID(), Component.translatable("fleet.krakenBossTitle"),
                BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_6);
        }
    }

    private static final Map<UUID, Encounter> ACTIVE = new HashMap<>();

    static void setup() {
        ServerTickEvents.END_LEVEL_TICK.register(world -> {
            if (world.dimension() != Level.OVERWORLD) return;
            if (!ACTIVE.isEmpty() && world.getGameTime() % 10 == 0) tickEncounters(world);
            if (world.getGameTime() % 1200 == 0 && !world.players().isEmpty()) tryNaturalSpawn(world);
        });
    }

    private static void tryNaturalSpawn(ServerLevel world) {
        if (world.getDifficulty() == Difficulty.PEACEFUL) return;
        if (world.getRandom().nextInt(world.isThundering() ? 4 : 14) != 0) return;
        var eco = Economy.get(world);
        for (ServerPlayer p : world.players()) {
            if (p.isSpectator() || p.isCreative()) continue;
            Ship ship = p.getVehicle() instanceof Ship v ? v : Course.aboard(p);
            if (ship == null || ship.voyage >= 0 || ship.parts.size() < 60 || ACTIVE.containsKey(ship.getUUID())) continue;
            if (!world.getBiome(ship.blockPosition()).is(BiomeTags.IS_OCEAN)) continue;
            boolean nearPort = eco.towns.keySet().stream()
                .anyMatch(k -> BlockPos.of(k).closerToCenterThan(ship.position(), 150));
            if (!nearPort) {
                spawnKraken(world, ship);
                break;
            }
        }
    }

    static int spawnKraken(ServerLevel world, Ship targetShip) {
        if (world.getDifficulty() == Difficulty.PEACEFUL) return 0;
        if (targetShip == null || !targetShip.isAlive() || ACTIVE.containsKey(targetShip.getUUID())) return 0;
        Encounter enc = new Encounter(targetShip.getUUID());
        int count = 4;
        double r = Math.max(4.5, targetShip.layout.beam + 2.2);
        for (int i = 0; i < count; i++) {
            double ang = (Math.PI * 2.0 * i) / count + 0.4;
            Vec3 pos = targetShip.position().add(Math.cos(ang) * r, -0.4, Math.sin(ang) * r);
            Tentacle t = new Tentacle(Fleet.krakenTentacle, world);
            t.targetShipId = targetShip.getUUID();
            t.orbitAngle = (float) ang;
            t.orbitRadius = (float) r;
            t.snapTo(pos.x, world.getSeaLevel() - 0.3, pos.z, (float) Math.toDegrees(ang), 0f);
            if (world.addFreshEntity(t)) {
                enc.tentacles.add(t.getUUID());
                enc.maxTotalHp += t.getMaxHealth();
            }
        }
        if (enc.tentacles.isEmpty()) return 0;
        ACTIVE.put(targetShip.getUUID(), enc);
        world.playSound(null, targetShip.getX(), targetShip.getY() + 1, targetShip.getZ(),
            SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.HOSTILE, 1.5f, 0.65f);
        world.sendParticles(ParticleTypes.SQUID_INK, targetShip.getX(), world.getSeaLevel() + 0.8, targetShip.getZ(),
            45, r, 0.8, r, 0.08);
        for (ServerPlayer p : world.players()) {
            if (p.distanceToSqr(targetShip) <= 96 * 96) {
                enc.bar.addPlayer(p);
                p.sendSystemMessage(Component.translatable("fleet.krakenAlert"));
            }
        }
        return enc.tentacles.size();
    }

    private static void tickEncounters(ServerLevel world) {
        var it = ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            Encounter enc = it.next().getValue();
            Entity se = world.getEntity(enc.shipId);
            if (world.getDifficulty() == Difficulty.PEACEFUL || !(se instanceof Ship ship) || !ship.isAlive()) {
                enc.bar.removeAllPlayers();
                for (UUID tid : enc.tentacles) {
                    Entity te = world.getEntity(tid);
                    if (te != null) te.discard();
                }
                it.remove();
                continue;
            }

            float hpSum = 0f;
            int alive = 0;
            for (UUID tid : enc.tentacles) {
                Entity te = world.getEntity(tid);
                if (te instanceof Tentacle t && t.isAlive()) {
                    hpSum += t.getHealth();
                    alive++;
                }
            }

            for (ServerPlayer p : world.players()) {
                if (p.distanceToSqr(ship) <= 96 * 96) enc.bar.addPlayer(p);
                else enc.bar.removePlayer(p);
            }

            if (alive == 0) {
                enc.bar.removeAllPlayers();
                ship.sunkCount += 2;
                if (ship.registered) ShipRegistry.registerOrUpdate(world, ship);
                world.playSound(null, ship.getX(), ship.getY() + 1.5, ship.getZ(),
                    SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.2f, 0.95f);
                var loot = List.of(
                    new ItemStack(Fleet.ancientDoubloon, 4),
                    new ItemStack(Fleet.seaPearl, 4),
                    new ItemStack(Fleet.seaAmber, 3),
                    new ItemStack(Items.PRISMARINE_CRYSTALS, 8));
                for (ItemStack st : loot) {
                    world.addFreshEntity(new ItemEntity(world, ship.getX(), world.getSeaLevel() + 1.5, ship.getZ(), st));
                }
                for (ServerPlayer p : world.players()) {
                    if (p.distanceToSqr(ship) <= 72 * 72) {
                        Wallet.change(p, 40);
                        p.sendSystemMessage(Component.translatable("fleet.krakenDefeated", 40));
                    }
                }
                it.remove();
            } else {
                ship.krakenDragTicks = 25;
                enc.bar.setProgress(Math.clamp(hpSum / Math.max(1f, enc.maxTotalHp), 0f, 1f));
            }
        }
    }

    static final class Tentacle extends PathfinderMob {
        UUID targetShipId;
        float orbitAngle;
        float orbitRadius = 5.5f;

        Tentacle(EntityType<? extends Tentacle> type, Level level) {
            super(type, level);
            setNoGravity(true);
            setPersistenceRequired();
            setCustomName(Component.translatable("fleet.krakenTentacleName"));
        }

        @Override public boolean isPushable() { return false; }
        @Override public boolean canBreatheUnderwater() { return true; }
        @Override public boolean isAffectedByFluids() { return false; }
        @Override public boolean removeWhenFarAway(double dist) { return false; }

        @Override public void tick() {
            super.tick();
            if (!(level() instanceof ServerLevel srv)) return;
            if (targetShipId == null || !(srv.getEntity(targetShipId) instanceof Ship ship) || !ship.isAlive()) {
                if (tickCount > 60) discard();
                return;
            }
            orbitAngle += 0.012f;
            double bob = Math.sin((tickCount + getId() * 7) * 0.14) * 0.35;
            double tx = ship.getX() + Math.cos(orbitAngle) * orbitRadius;
            double tz = ship.getZ() + Math.sin(orbitAngle) * orbitRadius;
            double ty = srv.getSeaLevel() - 0.35 + bob;
            setPos(tx, ty, tz);
            float yaw = (float) Math.toDegrees(Math.atan2(ship.getX() - tx, tz - ship.getZ()));
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);

            if (tickCount % 18 == 0) {
                srv.sendParticles(ParticleTypes.SPLASH, tx, srv.getSeaLevel() + 0.4, tz, 10, 0.5, 0.3, 0.5, 0.08);
            }
            // Lash nearby players on deck every 65 ticks
            if (tickCount % 65 == 0) {
                var nearest = srv.getNearestPlayer(tx, ty + 2.0, tz, 6.5, true);
                if (nearest != null) {
                    nearest.hurtServer(srv, damageSources().mobAttack(this), 4.5f);
                    srv.playSound(null, tx, ty + 1.5, tz, SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.HOSTILE, 1.0f, 0.75f);
                }
            }
        }

        @Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
            boolean hit = super.hurtServer(level, source, amount);
            if (hit) {
                level.sendParticles(ParticleTypes.SQUID_INK, getX(), getY() + 1.8, getZ(), 10, 0.35, 0.7, 0.35, 0.05);
            }
            return hit;
        }
    }
}
