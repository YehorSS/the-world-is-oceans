package fleet;

import java.util.ArrayList;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;

/** Handheld Grappling Hook (ship-to-ship boarding & deck reel-in) and Foldable Landing Dinghy! */
final class NavalTools {
    private NavalTools() {}

    static final class GrapplingHookItem extends Item {
        GrapplingHookItem(Properties props) {
            super(props.stacksTo(1).durability(180));
        }

        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;

            ServerLevel srv = sp.level();
            Vec3 eye = sp.getEyePosition();
            Vec3 end = eye.add(sp.getLookAngle().scale(26.0));
            var ray = new AABB(eye, end).inflate(0.5);
            Ship myShip = sp.getVehicle() instanceof Ship v ? v : Course.aboard(sp);

            DeckLayout.Hit best = null;
            for (Ship s : srv.getEntitiesOfClass(Ship.class, ray.inflate(HullData.SEARCH), e -> e.isAlive() && e.extent().intersects(ray))) {
                var picked = s.layout.ray(s, eye, end);
                if (picked != null && (best == null || picked.distance() < best.distance())) best = picked;
            }
            if (best == null) {
                Helm.fail(sp, "grappleMiss");
                return InteractionResult.FAIL;
            }

            Ship targetShip = best.ship();
            Vec3 hitWorld = targetShip.frame().world(best.local().getLocation().subtract(0.5, 0, 0.5));
            // Visual rope trail & grappling iron sound
            for (int i = 1; i <= 12; i++) {
                Vec3 pt = eye.lerp(hitWorld, i / 12.0);
                srv.sendParticles(ParticleTypes.CRIT, pt.x, pt.y, pt.z, 2, 0.04, 0.04, 0.04, 0.01);
            }
            srv.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 1.1f, 0.8f);
            srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.9f);

            if (targetShip.voyage >= 0) {
                Boarding.engage(sp, targetShip);
            }
            // If standing on our own ship and hooking a neighboring ship (without sneaking), pull hulls together!
            if (myShip != null && myShip != targetShip && !sp.isShiftKeyDown()) {
                Vec3 pull = targetShip.position().subtract(myShip.position());
                double horiz = Math.hypot(pull.x, pull.z);
                if (horiz > 3.0) {
                    Vec3 step = new Vec3(pull.x / horiz * 0.22, 0, pull.z / horiz * 0.22);
                    myShip.setDeltaMovement(myShip.getDeltaMovement().add(step));
                    if (targetShip.voyage >= 0) targetShip.setDeltaMovement(Vec3.ZERO);
                }
            } else {
                // Reel the player onto the hooked deck spot!
                sp.stopRiding();
                Vec3 land = hitWorld.add(0, 1.05, 0);
                sp.teleportTo(srv, land.x, land.y, land.z, java.util.Set.of(), sp.getYRot(), sp.getXRot(), false);
                sp.setDeltaMovement(Vec3.ZERO);
                sp.resetFallDistance();
            }

            sp.getCooldowns().addCooldown(stack, 28);
            if (!sp.hasInfiniteMaterials()) {
                stack.hurtAndBreak(1, sp, hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
            }
            return InteractionResult.SUCCESS;
        }
    }

    static final class DinghyItem extends Item {
        DinghyItem(Properties props) {
            super(props.stacksTo(1));
        }

        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            var hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
            if (hit.getType() != HitResult.Type.BLOCK) return InteractionResult.PASS;
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;

            ServerLevel srv = sp.level();
            BlockPos waterPos = hit.getBlockPos();
            if (!srv.getBlockState(waterPos).is(Blocks.WATER) || !srv.getBlockState(waterPos.above()).isAir()) {
                Helm.fail(sp, "restoreWater");
                return InteractionResult.FAIL;
            }

            // Build a nimble 2-seat oar dinghy (no mast obstruction, twin oarlocks, open co-op access; Shift+RMB folds back!)
            var parts = new ArrayList<Part>();
            for (int z = -2; z <= 2; z++) {
                int hw = Math.abs(z) == 2 ? 0 : 1;
                for (int x = -hw; x <= hw; x++) {
                    parts.add(new Part(new BlockPos(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState()));
                }
            }
            parts.add(new Part(new BlockPos(0, -1, 3), Fleet.cutwater.defaultBlockState().setValue(Furniture.FACING, Direction.SOUTH)));
            parts.add(new Part(BlockPos.ZERO, Fleet.wheel.defaultBlockState().setValue(Furniture.FACING, Direction.NORTH)));
            parts.add(new Part(new BlockPos(-1, 0, 0), Fleet.oarlock.defaultBlockState().setValue(Furniture.FACING, Direction.WEST)));
            parts.add(new Part(new BlockPos(1, 0, 0), Fleet.oarlock.defaultBlockState().setValue(Furniture.FACING, Direction.EAST)));
            parts.add(new Part(new BlockPos(0, 0, 2), Blocks.LANTERN.defaultBlockState()));

            Ship boat = new Ship(Fleet.ship, srv);
            boat.owner = sp.getStringUUID();
            boat.dinghy = true;
            boat.publicAccess = true; // Co-op friend can immediately steer or ride too!
            boat.setYRot(sp.getYRot());
            boat.setHull(parts, false);
            boat.setPos(waterPos.getX() + 0.5, waterPos.getY() + 1.25, waterPos.getZ() + 0.5);
            if (!srv.addFreshEntity(boat)) return InteractionResult.FAIL;

            if (!sp.hasInfiniteMaterials()) stack.shrink(1);
            srv.playSound(null, boat.getX(), boat.getY(), boat.getZ(), SoundEvents.BOAT_PADDLE_WATER, SoundSource.PLAYERS, 1.0f, 1.0f);
            sp.sendSystemMessage(Component.translatable("fleet.dinghyDeployed"));
            return InteractionResult.SUCCESS;
        }
    }
}
