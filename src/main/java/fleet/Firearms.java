package fleet;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Handheld naval firearms powered by the unified Ballistics + SeaPhysics engine with ADS, multi-ammo, and attachments. */
public final class Firearms {
    public static final int SCOPE_NONE     = 0;
    public static final int SCOPE_REFLEX   = 1; // 1.35x quick reflex dot
    public static final int SCOPE_TACTICAL = 2; // 2.0x clean round optic
    public static final int SCOPE_SNIPER   = 3; // 4.0x long-range mil-dot optic

    /** Client -> Server: LMB trigger pull while holding a firearm (with current ADS aiming flag). */
    public record Shoot(boolean aiming) implements CustomPacketPayload {
        static final Type<Shoot> TYPE = new Type<>(Fleet.id("firearm_shoot"));
        static final StreamCodec<RegistryFriendlyByteBuf, Shoot> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, Shoot::aiming, Shoot::new);
        @Override public Type<Shoot> type() { return TYPE; }
    }

    /** Client -> Server: set a specific attachment slot from the M-key customization screen.
     *  slot=0: scope (0..3), slot=1: suppressor (0/1). */
    public record SetMod(int slot, int value) implements CustomPacketPayload {
        static final Type<SetMod> TYPE = new Type<>(Fleet.id("firearm_set_mod"));
        static final StreamCodec<RegistryFriendlyByteBuf, SetMod> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetMod::slot, ByteBufCodecs.VAR_INT, SetMod::value, SetMod::new);
        @Override public Type<SetMod> type() { return TYPE; }
    }

    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(Shoot.TYPE, Shoot.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SetMod.TYPE, SetMod.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Shoot.TYPE, (req, ctx) -> {
            ServerPlayer player = ctx.player();
            if (player.isSpectator()) return;
            ItemStack stack = player.getMainHandItem();
            if (stack.getItem() instanceof FirearmItem gun) {
                gun.tryFire(player.level(), player, stack, InteractionHand.MAIN_HAND, req.aiming());
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(SetMod.TYPE, (req, ctx) -> {
            ServerPlayer player = ctx.player();
            if (player.isSpectator()) return;
            ItemStack stack = player.getMainHandItem();
            if (stack.getItem() instanceof FirearmItem) {
                applyModFromMenu(player, stack, req.slot(), req.value());
            }
        });
    }

    static boolean applyModFromMenu(ServerPlayer player, ItemStack gunStack, int slot, int value) {
        int curScope = getScope(gunStack);
        boolean curSup = hasSuppressor(gunStack);
        if (slot == 0) {
            int next = Math.clamp(value, SCOPE_NONE, SCOPE_SNIPER);
            if (next == curScope) return true;
            if (next > SCOPE_NONE && !player.hasInfiniteMaterials()) {
                Item needed = scopeItem(next);
                if (needed == null || !Port.pay(player, needed, 1)) {
                    Helm.fail(player, "needModule");
                    return false;
                }
            }
            if (curScope > SCOPE_NONE && !player.hasInfiniteMaterials()) {
                Item prev = scopeItem(curScope);
                if (prev != null) player.getInventory().placeItemBackInInventory(new ItemStack(prev));
            }
            setMods(gunStack, next, curSup);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                next > SCOPE_NONE ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.IRON_TRAPDOOR_OPEN,
                SoundSource.PLAYERS, 0.8f, 1.35f);
            return true;
        }
        if (slot == 1) {
            boolean nextSup = value != 0;
            if (nextSup == curSup) return true;
            if (nextSup && !player.hasInfiniteMaterials() && !Port.pay(player, Fleet.suppressor, 1)) {
                Helm.fail(player, "needModule");
                return false;
            }
            if (!nextSup && curSup && !player.hasInfiniteMaterials()) {
                player.getInventory().placeItemBackInInventory(new ItemStack(Fleet.suppressor));
            }
            setMods(gunStack, curScope, nextSup);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                nextSup ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.IRON_TRAPDOOR_OPEN,
                SoundSource.PLAYERS, 0.8f, 1.2f);
            return true;
        }
        return false;
    }

    public static int getScope(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return SCOPE_NONE;
        return cd.copyTag().getIntOr("FleetScope", SCOPE_NONE);
    }

    public static boolean hasSuppressor(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return false;
        return cd.copyTag().getBooleanOr("FleetSuppressor", false);
    }

    static void setMods(ItemStack stack, int scope, boolean suppressor) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = cd != null ? cd.copyTag() : new CompoundTag();
        if (scope > SCOPE_NONE) tag.putInt("FleetScope", scope); else tag.remove("FleetScope");
        if (suppressor) tag.putBoolean("FleetSuppressor", true); else tag.remove("FleetSuppressor");
        if (tag.isEmpty()) stack.remove(DataComponents.CUSTOM_DATA);
        else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static Item scopeItem(int scope) {
        return switch (scope) {
            case SCOPE_REFLEX   -> Fleet.ironReflexSight;
            case SCOPE_TACTICAL -> Fleet.tacticalScope;
            case SCOPE_SNIPER   -> Fleet.sniperScope;
            default             -> null;
        };
    }

    private static int scopeFromItem(ItemStack stack) {
        if (stack.is(Fleet.ironReflexSight)) return SCOPE_REFLEX;
        if (stack.is(Fleet.tacticalScope))   return SCOPE_TACTICAL;
        if (stack.is(Fleet.sniperScope))     return SCOPE_SNIPER;
        return SCOPE_NONE;
    }

    /** Attach a module from offhand (Shift+RMB) or strip installed modules if offhand is empty. */
    static boolean toggleModule(ServerPlayer player, ItemStack gunStack) {
        ItemStack off = player.getOffhandItem();
        int curScope = getScope(gunStack);
        boolean curSup = hasSuppressor(gunStack);

        int newScope = scopeFromItem(off);
        if (newScope > SCOPE_NONE) {
            if (!player.hasInfiniteMaterials()) off.shrink(1);
            if (curScope > SCOPE_NONE && !player.hasInfiniteMaterials()) {
                Item prev = scopeItem(curScope);
                if (prev != null) player.getInventory().placeItemBackInInventory(new ItemStack(prev));
            }
            setMods(gunStack, newScope, curSup);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.8f, 1.4f);
            player.sendOverlayMessage(Component.translatable("fleet.modAttached",
                Component.translatable("fleet.scopeName" + newScope)));
            return true;
        }
        if (off.is(Fleet.suppressor)) {
            if (curSup) return false;
            if (!player.hasInfiniteMaterials()) off.shrink(1);
            setMods(gunStack, curScope, true);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.8f, 1.2f);
            player.sendOverlayMessage(Component.translatable("fleet.modAttached",
                Component.translatable("item.tidal_fleet.suppressor")));
            return true;
        }
        if (off.isEmpty() && (curScope > SCOPE_NONE || curSup)) {
            if (!player.hasInfiniteMaterials()) {
                if (curScope > SCOPE_NONE) {
                    Item prev = scopeItem(curScope);
                    if (prev != null) player.getInventory().placeItemBackInInventory(new ItemStack(prev));
                }
                if (curSup) player.getInventory().placeItemBackInInventory(new ItemStack(Fleet.suppressor));
            }
            setMods(gunStack, SCOPE_NONE, false);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.7f, 1.3f);
            player.sendOverlayMessage(Component.translatable("fleet.modsRemoved"));
            return true;
        }
        return false;
    }

    private static int selectAmmo(ServerPlayer player, int defaultKind) {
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
        public final float muzzleZ;
        public final boolean scoped;

        FirearmItem(Properties props, int projectileKind, int pellets, double muzzleSpeed,
                    double spread, float damage, int cooldownTicks, double recoilPush, float soundPitch,
                    float adsFovScale, double adsSpreadScale, float adsX, float adsY, float adsZ,
                    float muzzleZ, boolean scoped) {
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
            this.muzzleZ = muzzleZ;
            this.scoped = scoped;
        }

        /** Normal RMB = smooth ADS on client; Shift+RMB = attach module from offhand or detach installed modules. */
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (hand == InteractionHand.MAIN_HAND && player.isShiftKeyDown()) {
                if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                    if (toggleModule(sp, player.getItemInHand(hand))) return InteractionResult.SUCCESS;
                }
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        boolean tryFire(ServerLevel srv, ServerPlayer player, ItemStack stack, InteractionHand hand, boolean aiming) {
            if (player.getCooldowns().isOnCooldown(stack)) return false;
            int chosenKind = selectAmmo(player, projectileKind);
            if (chosenKind < 0) {
                Helm.fail(player, "needLeadShot");
                return false;
            }
            int scope = getScope(stack);
            boolean suppressed = hasSuppressor(stack);

            int spawnKind = pellets > 1 ? Ballistics.GRAPESHOT : chosenKind;
            Ballistics.Spec ammoSpec = Ballistics.spec(chosenKind);
            double speedMult = ammoSpec.speedScale() * (suppressed ? 0.93 : 1.0);
            float dmgMult = chosenKind == Ballistics.SWIFT_SHOT ? 0.72f
                          : chosenKind == Ballistics.HEAVY_SLUG ? 1.45f : 1.0f;

            Vec3 aim = player.getLookAngle().normalize();
            Vec3 muzzle = player.getEyePosition().add(aim.scale(0.85));
            Vec3 carrierVel = Ballistics.carrierVelocity(player);
            Ship aboard = player.getVehicle() instanceof Ship s ? s : Course.aboard(player);
            int ignoreShip = aboard != null ? aboard.getId() : -1;

            double scopeTight = switch (scope) {
                case SCOPE_REFLEX   -> 0.55;
                case SCOPE_TACTICAL -> 0.30;
                case SCOPE_SNIPER   -> 0.15;
                default             -> 1.0;
            };
            double effSpread = (aiming ? spread * Math.min(adsSpreadScale, scopeTight) : spread)
                * (suppressed ? 0.85 : 1.0);

            for (int i = 0; i < pellets; i++) {
                Cannonball shot = new Cannonball(srv, player, muzzle, spawnKind, damage * dmgMult, ignoreShip);
                shot.setDeltaMovement(Ballistics.launchVelocity(
                    aim, muzzleSpeed * speedMult, carrierVel, effSpread, srv.getRandom()));
                srv.addFreshEntity(shot);
            }

            if (suppressed) {
                // Quiet muffled suppressor thump and zero smoke
                srv.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.ARROW_SHOOT,
                    SoundSource.PLAYERS, 0.35f, 1.85f + srv.getRandom().nextFloat() * 0.12f);
            } else {
                srv.sendParticles(ParticleTypes.SMOKE, muzzle.x, muzzle.y - 0.25, muzzle.z,
                    pellets > 1 ? 4 : 2, 0.06, 0.04, 0.06, 0.01);
                srv.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.PLAYERS, pellets > 1 ? 1.15f : 0.85f, soundPitch + srv.getRandom().nextFloat() * 0.12f);
            }

            if (recoilPush > 0 && !player.isPassenger()) {
                double supDamp = suppressed ? 0.72 : 1.0;
                Vec3 kick = aim.scale(-recoilPush * (aiming ? 0.65 : 1.0) * supDamp);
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
