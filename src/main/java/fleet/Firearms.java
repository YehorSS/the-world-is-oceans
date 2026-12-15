package fleet;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Handheld naval firearms powered by the unified Ballistics + SeaPhysics engine with ADS & multi-ammo support. */
public final class Firearms {
    /** Client -> Server: LMB trigger pull while holding a firearm (with current ADS aiming flag). */
    public record Shoot(boolean aiming) implements CustomPacketPayload {
        static final Type<Shoot> TYPE = new Type<>(Fleet.id("firearm_shoot"));
        static final StreamCodec<RegistryFriendlyByteBuf, Shoot> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, Shoot::aiming, Shoot::new);
        @Override public Type<Shoot> type() { return TYPE; }
    }

    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(Shoot.TYPE, Shoot.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Shoot.TYPE, (req, ctx) -> {
            ServerPlayer player = ctx.player();
            if (player.isSpectator()) return;
            ItemStack stack = player.getMainHandItem();
            if (stack.getItem() instanceof FirearmItem gun) {
                gun.tryFire(player.level(), player, stack, InteractionHand.MAIN_HAND, req.aiming());
            }
        });
    }

    private static int selectAmmo(ServerPlayer player, int defaultKind) {
        // Offhand takes priority so players can easily choose Swift vs Heavy vs Standard ammo
        ItemStack off = player.getOffhandItem();
        if (off.is(Fleet.swiftShot)) {
            if (!player.hasInfiniteMaterials()) off.shrink(1);
            return Ballistics.SWIFT_SHOT;
        }
        if (off.is(Fleet.heavySlug)) {
            if (!player.hasInfiniteMaterials()) off.shrink(1);
            return Ballistics.HEAVY_SLUG;
        }
        if (off.is(Fleet.leadShot)) {
            if (!player.hasInfiniteMaterials()) off.shrink(1);
            return defaultKind;
        }
        if (player.hasInfiniteMaterials()) return defaultKind;
        // Otherwise search inventory in slot order (hotbar first)
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(Fleet.swiftShot)) { s.shrink(1); return Ballistics.SWIFT_SHOT; }
            if (s.is(Fleet.heavySlug)) { s.shrink(1); return Ballistics.HEAVY_SLUG; }
            if (s.is(Fleet.leadShot))  { s.shrink(1); return defaultKind; }
        }
        return -1;
    }

    public static final class FirearmItem extends Item {
        final int projectileKind;
        final int pellets;
        final double muzzleSpeed;
        final double spread;
        final float damage;
        final int cooldownTicks;
        final double recoilPush;
        final float soundPitch;
        public final float adsFovScale;
        final double adsSpreadScale;
        public final float adsX, adsY, adsZ;
        public final boolean scoped;

        FirearmItem(Properties props, int projectileKind, int pellets, double muzzleSpeed,
                    double spread, float damage, int cooldownTicks, double recoilPush, float soundPitch,
                    float adsFovScale, double adsSpreadScale, float adsX, float adsY, float adsZ, boolean scoped) {
            super(props);
            this.projectileKind = projectileKind;
            this.pellets = pellets;
            this.muzzleSpeed = muzzleSpeed;
            this.spread = spread;
            this.damage = damage;
            this.cooldownTicks = cooldownTicks;
            this.recoilPush = recoilPush;
            this.soundPitch = soundPitch;
            this.adsFovScale = adsFovScale;
            this.adsSpreadScale = adsSpreadScale;
            this.adsX = adsX;
            this.adsY = adsY;
            this.adsZ = adsZ;
            this.scoped = scoped;
        }

        /** Right-click is reserved for smooth ADS aiming on the client; LMB fires via Shoot packet. */
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            return InteractionResult.PASS;
        }

        boolean tryFire(ServerLevel srv, ServerPlayer player, ItemStack stack, InteractionHand hand, boolean aiming) {
            if (player.getCooldowns().isOnCooldown(stack)) return false;
            int chosenKind = selectAmmo(player, projectileKind);
            if (chosenKind < 0) {
                Helm.fail(player, "needLeadShot");
                return false;
            }
            // For blunderbuss (pellets > 1), swift/heavy still scale speed & damage while keeping pellet spread
            int spawnKind = pellets > 1 ? Ballistics.GRAPESHOT : chosenKind;
            Ballistics.Spec ammoSpec = Ballistics.spec(chosenKind);
            double speedMult = ammoSpec.speedScale();
            float dmgMult = chosenKind == Ballistics.SWIFT_SHOT ? 0.72f
                          : chosenKind == Ballistics.HEAVY_SLUG ? 1.45f : 1.0f;

            Vec3 aim = player.getLookAngle().normalize();
            Vec3 muzzle = player.getEyePosition().add(aim.scale(0.85));
            Vec3 carrierVel = Ballistics.carrierVelocity(player);
            Ship aboard = player.getVehicle() instanceof Ship s ? s : Course.aboard(player);
            int ignoreShip = aboard != null ? aboard.getId() : -1;
            double effSpread = aiming ? spread * adsSpreadScale : spread;

            for (int i = 0; i < pellets; i++) {
                Cannonball shot = new Cannonball(srv, player, muzzle, spawnKind, damage * dmgMult, ignoreShip);
                shot.setDeltaMovement(Ballistics.launchVelocity(
                    aim, muzzleSpeed * speedMult, carrierVel, effSpread, srv.getRandom()));
                srv.addFreshEntity(shot);
            }
            // Muzzle flash, black-powder smoke, sound, and shooter recoil
            srv.sendParticles(ParticleTypes.FLAME, muzzle.x, muzzle.y, muzzle.z, pellets > 1 ? 7 : 3, 0.08, 0.08, 0.08, 0.04);
            srv.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, muzzle.x, muzzle.y, muzzle.z, pellets > 1 ? 8 : 4, 0.14, 0.14, 0.14, 0.03);
            srv.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.PLAYERS, pellets > 1 ? 1.15f : 0.85f, soundPitch + srv.getRandom().nextFloat() * 0.12f);

            if (recoilPush > 0 && !player.isPassenger()) {
                Vec3 kick = aim.scale(-recoilPush * (aiming ? 0.65 : 1.0));
                player.push(kick.x, Math.max(0.02, kick.y * 0.4), kick.z);
            }
            player.getCooldowns().addCooldown(stack, cooldownTicks);
            if (!player.hasInfiniteMaterials()) {
                EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
                stack.hurtAndBreak(1, player, slot);
            }
            return true;
        }
    }
}
