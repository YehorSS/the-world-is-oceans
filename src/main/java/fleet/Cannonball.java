package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

public final class Cannonball extends ThrowableItemProjectile {
    private int age;

    public Cannonball(EntityType<? extends Cannonball> type, Level level) {
        super(type, level);
    }

    public Cannonball(Level level, LivingEntity shooter, Vec3 pos) {
        super(Fleet.cannonballEntity, pos.x, pos.y, pos.z, level, Fleet.cannonball.getDefaultInstance());
        setOwner(shooter);
    }

    @Override protected Item getDefaultItem() { return Fleet.cannonball; }
    @Override protected double getDefaultGravity() { return 0.038; }

    @Override public void tick() {
        super.tick();
        if (++age > 200) { discard(); return; }
        if (level().isClientSide()) {
            level().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY(), getZ(), 0, 0.01, 0);
            return;
        }
        if (level() instanceof ServerLevel srv) {
            var hitShips = srv.getEntitiesOfClass(Ship.class, getBoundingBox().inflate(0.6), s -> s.isAlive() && !s.parts.isEmpty());
            for (var ship : hitShips) {
                var local = ship.frame().local(position());
                var p = BlockPos.containing(local.x + 0.5, local.y, local.z + 0.5);
                if (ship.layout.at.containsKey(p)) {
                    if (ship.bilge != null) {
                        ship.bilge.puncture(p);
                        ship.syncWater();
                    }
                    impact(srv);
                    return;
                }
            }
        }
    }

    @Override protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        if (level() instanceof ServerLevel srv) {
            Entity target = hit.getEntity();
            Entity owner = getOwner();
            target.hurtServer(srv, damageSources().thrown(this, owner), 14.0f);
            Vec3 push = getDeltaMovement().normalize().scale(0.85);
            target.push(push.x, 0.35, push.z);
            impact(srv);
        }
    }

    @Override protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);
        if (level() instanceof ServerLevel srv) impact(srv);
    }

    private void impact(ServerLevel srv) {
        srv.sendParticles(ParticleTypes.EXPLOSION, getX(), getY(), getZ(), 2, 0.2, 0.2, 0.2, 0.0);
        srv.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY(), getZ(), 10, 0.35, 0.35, 0.35, 0.06);
        srv.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(),
            SoundSource.BLOCKS, 1.4f, 0.9f + srv.getRandom().nextFloat() * 0.2f);
        discard();
    }
}
