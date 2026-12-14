package fleet;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Handheld naval firearms powered by the unified Ballistics + SeaPhysics engine. */
final class Firearms {
    static final class FirearmItem extends Item {
        final int projectileKind;
        final int pellets;
        final double muzzleSpeed;
        final double spread;
        final float damage;
        final int cooldownTicks;
        final double recoilPush;
        final float soundPitch;

        FirearmItem(Properties props, int projectileKind, int pellets, double muzzleSpeed,
                    double spread, float damage, int cooldownTicks, double recoilPush, float soundPitch) {
            super(props);
            this.projectileKind = projectileKind;
            this.pellets = pellets;
            this.muzzleSpeed = muzzleSpeed;
            this.spread = spread;
            this.damage = damage;
            this.cooldownTicks = cooldownTicks;
            this.recoilPush = recoilPush;
            this.soundPitch = soundPitch;
        }

        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
            if (!level.isClientSide() && level instanceof ServerLevel srv && player instanceof ServerPlayer sp) {
                if (!player.hasInfiniteMaterials() && !Port.pay(sp, Fleet.leadShot, 1)) {
                    Helm.fail(sp, "needLeadShot");
                    return InteractionResult.FAIL;
                }
                fire(srv, sp, stack, hand);
            }
            return InteractionResult.SUCCESS;
        }

        void fire(ServerLevel srv, ServerPlayer player, ItemStack stack, InteractionHand hand) {
            Vec3 aim = player.getLookAngle().normalize();
            Vec3 muzzle = player.getEyePosition().add(aim.scale(0.85));
            Vec3 carrierVel = Ballistics.carrierVelocity(player);
            Ship aboard = player.getVehicle() instanceof Ship s ? s : Course.aboard(player);
            int ignoreShip = aboard != null ? aboard.getId() : -1;

            for (int i = 0; i < pellets; i++) {
                Cannonball shot = new Cannonball(srv, player, muzzle, projectileKind, damage, ignoreShip);
                shot.setDeltaMovement(Ballistics.launchVelocity(aim, muzzleSpeed, carrierVel, spread, srv.getRandom()));
                srv.addFreshEntity(shot);
            }
            // Muzzle flash, black-powder smoke, sound, and shooter recoil
            srv.sendParticles(ParticleTypes.FLAME, muzzle.x, muzzle.y, muzzle.z, pellets > 1 ? 7 : 3, 0.08, 0.08, 0.08, 0.04);
            srv.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, muzzle.x, muzzle.y, muzzle.z, pellets > 1 ? 8 : 4, 0.14, 0.14, 0.14, 0.03);
            srv.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.PLAYERS, pellets > 1 ? 1.15f : 0.85f, soundPitch + srv.getRandom().nextFloat() * 0.12f);

            if (recoilPush > 0 && !player.isPassenger()) {
                Vec3 kick = aim.scale(-recoilPush);
                player.push(kick.x, Math.max(0.02, kick.y * 0.4), kick.z);
            }
            player.getCooldowns().addCooldown(stack, cooldownTicks);
            if (!player.hasInfiniteMaterials()) {
                EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
                stack.hurtAndBreak(1, player, slot);
            }
        }
    }
}
