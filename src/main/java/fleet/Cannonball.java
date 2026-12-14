package fleet;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

public final class Cannonball extends ThrowableItemProjectile {
    private static final EntityDataAccessor<Integer> KIND =
        SynchedEntityData.defineId(Cannonball.class, EntityDataSerializers.INT);

    private int age;
    private int ricochets;
    private boolean submerged;
    private float customDamage = -1f;
    private int sourceShipId = -1;

    public Cannonball(EntityType<? extends Cannonball> type, Level level) {
        super(type, level);
    }

    public Cannonball(Level level, LivingEntity shooter, Vec3 pos) {
        this(level, shooter, pos, Ballistics.CANNONBALL, -1f, -1);
    }

    public Cannonball(Level level, LivingEntity shooter, Vec3 pos, int kind, float damageOverride, int ignoreShipId) {
        super(Fleet.cannonballEntity, pos.x, pos.y, pos.z, level,
            (kind == Ballistics.CANNONBALL ? Fleet.cannonball : Fleet.leadShot).getDefaultInstance());
        setOwner(shooter);
        entityData.set(KIND, kind);
        this.customDamage = damageOverride;
        this.sourceShipId = ignoreShipId;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(KIND, Ballistics.CANNONBALL);
    }

    int kind() { return entityData == null ? Ballistics.CANNONBALL : entityData.get(KIND); }
    int ricochetCount() { return ricochets; }
    boolean isSubmerged() { return submerged; }

    @Override protected Item getDefaultItem() {
        return kind() == Ballistics.CANNONBALL ? Fleet.cannonball : Fleet.leadShot;
    }

    /** Gravity and drag are integrated directly by our unified Ballistics + SeaPhysics engine. */
    @Override protected double getDefaultGravity() { return 0.0; }

    @Override public void tick() {
        int k = kind();
        Ballistics.Spec spec = Ballistics.spec(k);
        Vec3 prevPos = position();
        Vec3 vel = getDeltaMovement();

        if (++age > spec.maxAge()) { discard(); return; }

        // 1. Unified SeaPhysics + Ballistics integration
        SeaState sea = SeaPhysics.forLevel(level());
        double waterY = SeaPhysics.surfaceAt(level(), sea, prevPos.x, prevPos.y, prevPos.z);
        boolean inWaterNow = !Double.isNaN(waterY) && prevPos.y <= waterY;

        if (!inWaterNow) {
            Sailing.Wind wind = Sailing.sample(level().getGameTime(), sea.weather);
            vel = Ballistics.stepAir(vel, spec, wind);
            submerged = false;
        } else {
            if (!submerged) {
                Vec3 bounce = SeaPhysics.tryRicochet(sea, prevPos, vel, spec.heavy(), ricochets);
                if (bounce != null) {
                    ricochets++;
                    vel = bounce;
                    setPos(prevPos.x, waterY + 0.08, prevPos.z);
                    if (level() instanceof ServerLevel srv) {
                        srv.sendParticles(ParticleTypes.SPLASH, prevPos.x, waterY + 0.1, prevPos.z, 14, 0.25, 0.35, 0.25, 0.12);
                        srv.playSound(null, prevPos.x, waterY, prevPos.z, SoundEvents.GENERIC_SPLASH,
                            SoundSource.BLOCKS, 1.0f, 1.15f + 0.15f * ricochets);
                    }
                } else {
                    submerged = true;
                    vel = SeaPhysics.submergedStep(vel, spec.waterDrag(), spec.gravity() * 0.45);
                    if (level() instanceof ServerLevel srv) {
                        srv.sendParticles(ParticleTypes.SPLASH, prevPos.x, waterY + 0.1, prevPos.z,
                            spec.heavy() ? 20 : 6, 0.2, 0.3, 0.2, 0.1);
                        srv.playSound(null, prevPos.x, waterY, prevPos.z, SoundEvents.GENERIC_SPLASH,
                            SoundSource.BLOCKS, spec.heavy() ? 1.1f : 0.55f, 0.85f);
                    }
                }
            } else {
                vel = SeaPhysics.submergedStep(vel, spec.waterDrag(), spec.gravity() * 0.45);
                if (vel.lengthSqr() < 0.015) { discard(); return; }
            }
        }
        setDeltaMovement(vel);

        // 2. Swept continuous ship-hull raycast (zero tunneling at high muzzle speeds)
        Vec3 nextPos = prevPos.add(vel);
        if (level() instanceof ServerLevel srv) {
            Entity ignore = age <= 4 && sourceShipId >= 0 ? srv.getEntity(sourceShipId) : null;
            DeckLayout.Hit shipHit = Ballistics.sweepShips(srv, prevPos, nextPos, ignore);
            if (shipHit != null) {
                Ship ship = shipHit.ship();
                Vec3 hitWorld = ship.frame().world(shipHit.local().getLocation().subtract(0.5, 0, 0.5));
                setPos(hitWorld);
                if (spec.breaches()) {
                    if (ship.bilge != null) {
                        ship.bilge.puncture(shipHit.part().pos());
                        ship.syncWater();
                    }
                    ship.applyRecoil(shipHit.part().pos(), vel.normalize().scale(-1), 16.0);
                    impact(srv, true);
                } else {
                    srv.sendParticles(ParticleTypes.CRIT, hitWorld.x, hitWorld.y, hitWorld.z, 5, 0.12, 0.12, 0.12, 0.08);
                    srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.WOOD_HIT,
                        SoundSource.BLOCKS, 0.9f, 1.1f);
                    discard();
                }
                return;
            }
        }

        // 3. Vanilla entity & terrain collision sweep
        super.tick();
        if (isRemoved()) return;

        // 4. Client trail particles
        if (level().isClientSide()) {
            if (submerged) {
                level().addParticle(ParticleTypes.BUBBLE, getX(), getY(), getZ(), 0, 0.02, 0);
            } else if (k == Ballistics.CANNONBALL) {
                level().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY(), getZ(), 0, 0.01, 0);
            } else if (k == Ballistics.LEAD_SHOT && age % 2 == 0) {
                level().addParticle(ParticleTypes.SMOKE, getX(), getY(), getZ(), 0, 0.005, 0);
            }
        }
    }

    @Override protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        if (level() instanceof ServerLevel srv) {
            Entity target = hit.getEntity();
            if (target instanceof Ship) return; // Handled cleanly by swept hull raycast above
            Ballistics.Spec spec = Ballistics.spec(kind());
            float dmg = customDamage > 0 ? customDamage : spec.damage();
            if (submerged) dmg *= 0.4f;
            Entity owner = getOwner();
            target.hurtServer(srv, damageSources().thrown(this, owner), dmg);
            Vec3 vel = getDeltaMovement();
            if (vel.lengthSqr() > 1e-4) {
                Vec3 push = vel.normalize().scale(spec.knockback() * (submerged ? 0.35 : 1.0));
                target.push(push.x, spec.heavy() ? 0.35 : 0.12, push.z);
            }
            impact(srv, spec.heavy());
        }
    }

    @Override protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);
        if (level() instanceof ServerLevel srv) impact(srv, Ballistics.spec(kind()).heavy());
    }

    private void impact(ServerLevel srv, boolean heavy) {
        if (heavy) {
            srv.sendParticles(ParticleTypes.EXPLOSION, getX(), getY(), getZ(), 2, 0.2, 0.2, 0.2, 0.0);
            srv.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY(), getZ(), 10, 0.35, 0.35, 0.35, 0.06);
            srv.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.BLOCKS, 1.4f, 0.9f + srv.getRandom().nextFloat() * 0.2f);
        } else {
            srv.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 4, 0.1, 0.1, 0.1, 0.03);
            srv.playSound(null, getX(), getY(), getZ(), SoundEvents.ARROW_HIT,
                SoundSource.PLAYERS, 0.7f, 1.3f);
        }
        discard();
    }
}
