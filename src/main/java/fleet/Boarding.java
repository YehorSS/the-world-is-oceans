package fleet;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;

/**
 * Full Naval Boarding, Grappling, Deck Combat, Plundering & Ship Capture System:
 *  1. Grapple / Board: Right-clicking any block on a nearby NPC vessel throws grappling hooks,
 *     halts the NPC vessel's sails, and spawns armed naval defenders on its deck.
 *  2. Deck Combat: Clear the armed defenders (Captain & Sailors armed with cutlasses/rapiers).
 *  3. Plunder: Once defenders are cleared, RMB any chest/barrel or the helm to loot crowns,
 *     maritime treasure (doubloons, pearls, amber), gold, and cannonballs.
 *  4. Capture: Shift+RMB the NPC ship's helm once defenders are cleared to seize the vessel
 *     as your own sailable (and sellable!) player ship!
 */
final class Boarding {
    static final String DEFENDER_TAG_PREFIX = "fleet_defender:";

    static int aliveDefenders(ServerLevel world, Ship ship) {
        String tag = DEFENDER_TAG_PREFIX + ship.getStringUUID();
        for (var v : world.getEntitiesOfClass(Vindicator.class, ship.extent().inflate(6),
                e -> e.isAlive() && e.entityTags().contains(tag))) {
            ship.defenderIds.add(v.getUUID());
        }
        if (ship.defenderIds.isEmpty()) return 0;
        int alive = 0;
        var it = ship.defenderIds.iterator();
        while (it.hasNext()) {
            Entity e = world.getEntity(it.next());
            if (e != null && e.isAlive()) alive++;
            else it.remove();
        }
        return alive;
    }

    /** Throw grappling hooks onto an NPC ship, halt it, and rally its armed deck defenders. */
    static void engage(ServerPlayer player, Ship npcShip) {
        if (npcShip.voyage < 0 || npcShip.npcSinking) return;
        ServerLevel srv = player.level();
        boolean firstEngage = !npcShip.npcBoarded;
        npcShip.npcBoarded = true;
        npcShip.trim(0, 0);
        npcShip.setDeltaMovement(Vec3.ZERO);
        if (firstEngage) {
            Piracy.onAttackNpcShip(player, npcShip);
            srv.playSound(null, npcShip.getX(), npcShip.getY() + 1.5, npcShip.getZ(),
                SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 1.2f, 0.85f);
            srv.playSound(null, npcShip.getX(), npcShip.getY() + 1.5, npcShip.getZ(),
                SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.8f, 1.35f);
            srv.sendParticles(ParticleTypes.CRIT, npcShip.getX(), npcShip.getY() + 1.5, npcShip.getZ(),
                22, 2.0, 1.0, 2.0, 0.12);
        }

        if (!npcShip.defendersSpawned && aliveDefenders(srv, npcShip) == 0) {
            npcShip.defendersSpawned = true;
            int cls = Math.clamp(npcShip.voyage + 1, 1, Shipyard.CLASSES);
            int count = cls <= 4 ? 2 : (cls <= 10 ? 3 : 4);
            String tag = DEFENDER_TAG_PREFIX + npcShip.getStringUUID();
            if (srv.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
            for (int i = 0; i < count; i++) {
                Vindicator guard = EntityType.VINDICATOR.create(srv, EntitySpawnReason.EVENT);
                if (guard == null) continue;
                guard.addTag(tag);
                int lz = (i == 0) ? -1 : (2 + i * 2);
                int lx = (i % 2 == 0) ? 0 : (i == 1 ? -1 : 1);
                Vec3 spot = npcShip.point(new BlockPos(lx, 0, Math.min(lz, Math.max(1, (int) (npcShip.layout.radius / 2)))));
                guard.setPos(spot.x, spot.y + 0.5, spot.z);
                npcShip.defenderIds.add(guard.getUUID());
                guard.setPersistenceRequired();
                boolean captain = (i == 0);
                guard.setCustomName(Component.translatable(captain ? "fleet.defenderCaptain" : "fleet.defenderSailor"));
                guard.setCustomNameVisible(true);
                guard.setItemInHand(InteractionHand.MAIN_HAND,
                    new ItemStack(captain ? Fleet.rapier : Fleet.cutlass));
                guard.setItemSlot(EquipmentSlot.CHEST,
                    new ItemStack(captain ? Items.IRON_CHESTPLATE : Items.LEATHER_CHESTPLATE));
                guard.setDropChance(EquipmentSlot.MAINHAND, 0.25f);
                guard.setDropChance(EquipmentSlot.CHEST, 0.1f);
                guard.setTarget(player);
                srv.addFreshEntity(guard);
            }
            player.sendSystemMessage(Component.translatable("fleet.boardingEngaged",
                npcShip.getDisplayName().getString(), count));
        }
    }

    /** Handle player interaction on a boarded NPC ship: grapple -> clear defenders -> plunder OR capture! */
    static void interactNpcShip(ServerPlayer player, Ship npcShip, Part part) {
        if (npcShip.npcSinking) return;
        ServerLevel srv = player.level();
        if (!npcShip.npcBoarded || !npcShip.defendersSpawned) {
            engage(player, npcShip);
            return;
        }
        int left = aliveDefenders(srv, npcShip);
        if (left > 0) {
            player.sendSystemMessage(Component.translatable("fleet.defendersRemaining", left));
            return;
        }
        var state = part.state();
        if (Helm.isHelm(state) && player.isShiftKeyDown()) {
            capture(player, npcShip);
        } else if (Helm.isHelm(state) || Cargo.holds(state)) {
            npcShip.plunder(player);
        } else {
            player.sendSystemMessage(Component.translatable("fleet.boardingClearedHint"));
        }
    }

    /** Seize a cleared NPC ship as the player's own sailable & sellable vessel! */
    static boolean capture(ServerPlayer player, Ship npcShip) {
        if (npcShip.voyage < 0 || npcShip.npcSinking) return false;
        ServerLevel srv = player.level();
        if (aliveDefenders(srv, npcShip) > 0) {
            player.sendSystemMessage(Component.translatable("fleet.defendersRemaining", aliveDefenders(srv, npcShip)));
            return false;
        }
        String oldName = npcShip.hasCustomName() ? npcShip.getCustomName().getString() : npcShip.number();
        List<Part> hull = new ArrayList<>(npcShip.parts);
        Vec3 pos = npcShip.position();
        float yaw = npcShip.getYRot();

        // Spawn a genuine player-owned Ship entity with the exact captured hull!
        Ship prize = new Ship(Fleet.ship, srv);
        prize.owner = player.getStringUUID();
        prize.registered = false; // Player can register it OR sail it to a shipyard & sell it immediately!
        prize.plundered = npcShip.plundered; // Stripped prize ships appraise at 55% scrap value instead of full 100% double-dip
        prize.setPos(pos.x, pos.y, pos.z);
        prize.setYRot(yaw);
        prize.setHull(hull);
        if (!srv.addFreshEntity(prize)) return false;

        if (!npcShip.caravanId.isEmpty() && !npcShip.caravanId.startsWith("trader:")) {
            Economy.get(srv).routes.stream().filter(r -> npcShip.caravanId.equals(r.id)).findFirst().ifPresent(r -> {
                r.inTransit = false;
                r.shipUuid = "";
            });
        }
        npcShip.discard();
        srv.playSound(null, pos.x, pos.y + 1.5, pos.z, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0f, 1.0f);
        srv.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, pos.x, pos.y + 2.0, pos.z, 30, 2.0, 1.2, 2.0, 0.15);
        player.sendSystemMessage(Component.translatable("fleet.shipCaptured", oldName, Port.value(prize)));
        return true;
    }
}
