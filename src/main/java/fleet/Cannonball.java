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
    int sourceShipId = -1;
    private float powerMult = 1.0f;
    private int wallPenetrations = 0;

    Cannonball withPower(float mult) {
        this.powerMult = Math.clamp(mult, 0.5f, 3.0f);
        return this;
    }

    public Cannonball(EntityType<? extends Cannonball> type, Level level) {
        super(type, level);
    }

    public Cannonball(Level level, LivingEntity shooter, Vec3 pos) {
        this(level, shooter, pos, Ballistics.CANNONBALL, -1f, -1);
    }

    public Cannonball(Level level, LivingEntity shooter, Vec3 pos, int kind, float damageOverride, int ignoreShipId) {
        super(Fleet.cannonballEntity, pos.x, pos.y, pos.z, level, itemForKind(kind).getDefaultInstance());
        setOwner(shooter);
        entityData.set(KIND, kind);
        this.customDamage = damageOverride;
        this.sourceShipId = ignoreShipId;
    }

    private static Item itemForKind(int kind) {
        return switch (kind) {
            case Ballistics.CANNONBALL  -> Fleet.cannonball;
            case Ballistics.CHAIN_SHOT  -> Fleet.chainShot;
            case Ballistics.HEAVY_SHELL -> Fleet.heavyShell;
            case Ballistics.SWIFT_SHOT  -> Fleet.swiftShot;
            case Ballistics.HEAVY_SLUG  -> Fleet.heavySlug;
            default                     -> Fleet.leadShot;
        };
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(KIND, Ballistics.CANNONBALL);
    }

    int kind() { return entityData == null ? Ballistics.CANNONBALL : entityData.get(KIND); }
    int ricochetCount() { return ricochets; }
    boolean isSubmerged() { return submerged; }

    @Override protected Item getDefaultItem() {
        return itemForKind(kind());
    }

    /** Gravity and drag are integrated directly by our unified Ballistics + SeaPhysics engine. */
    @Override protected double getDefaultGravity() { return 0.0; }

    @Override public void tick() {
        int k = kind();
        Ballistics.Spec spec = Ballistics.spec(k);
        Vec3 prevPos = position();
        Vec3 vel = getDeltaMovement();

        if (++age > spec.maxAge()) { discard(); return; }

        // Server-authoritative offload: client only smoothly extrapolates projectile motion & smoke trail;
        // all heavy ballistics, wind drag, ricochets, ship raycasts, and damage run strictly on the server!
        if (level().isClientSide()) {
            setPos(prevPos.add(vel));
            if (spec.heavy() && age % 2 == 0) {
                level().addParticle(ParticleTypes.SMOKE, prevPos.x, prevPos.y, prevPos.z, 0, 0.01, 0);
            }
            return;
        }

        // 1. Unified SeaPhysics + Ballistics integration (server-side)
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
                handleShipImpact(srv, shipHit, vel, spec);
                return;
            }
        }

        // 3. Vanilla entity & terrain collision sweep
        super.tick();
        if (isRemoved()) return;

        // 4. Client trail particles (clear bullet tracer after 2 ticks so sightline stays unobstructed)
        if (level().isClientSide()) {
            if (submerged) {
                level().addParticle(ParticleTypes.BUBBLE, getX(), getY(), getZ(), 0, 0.02, 0);
            } else if (Ballistics.isCannonAmmo(k)) {
                level().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY(), getZ(), 0, 0.01, 0);
            } else if (age >= 2) {
                level().addParticle(k == Ballistics.SWIFT_SHOT ? ParticleTypes.END_ROD : ParticleTypes.SMOKE,
                    getX(), getY(), getZ(), 0, 0.0, 0);
            }
        }
    }

    private void handleShipImpact(ServerLevel srv, DeckLayout.Hit shipHit, Vec3 vel, Ballistics.Spec spec) {
        Ship ship = shipHit.ship();
        Part part = shipHit.part();
        var state = part.state();
        Vec3 hitWorld = ship.frame().world(shipHit.local().getLocation().subtract(0.5, 0, 0.5));
        var face = shipHit.local().getDirection();
        Vec3 worldNormal = ship.frame().worldDir(face.getStepX(), face.getStepY(), face.getStepZ()).normalize();
        setPos(hitWorld);

        // 1. Sails: tear canvas and punch straight through with minimal slowdown
        int k = kind();
        if (Sail.isSail(state)) {
            int wear = k == Ballistics.CHAIN_SHOT ? 20 : (spec.breaches() ? 8 : 2);
            ship.sailDamage(ship.sailDamage() + wear);
            srv.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, state),
                hitWorld.x, hitWorld.y, hitWorld.z, spec.heavy() ? 16 : 5, 0.25, 0.25, 0.25, 0.08);
            srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.WOOL_BREAK,
                SoundSource.BLOCKS, 1.0f, 0.9f);
            if (spec.breaches() || k == Ballistics.CHAIN_SHOT) {
                ship.breakPart(part.pos());
                if (k == Ballistics.CHAIN_SHOT) {
                    int torn = 0;
                    for (var dir : net.minecraft.core.Direction.values()) {
                        var adj = part.pos().relative(dir);
                        Part nb = ship.layout.at.get(adj);
                        if (nb != null && Sail.isSail(nb.state()) && ship.breakPart(adj) && ++torn >= 2) break;
                    }
                }
            }
            // Punch through sail canvas
            Vec3 through = vel.scale(spec.heavy() ? 0.88 : 0.74);
            setPos(hitWorld.add(vel.normalize().scale(0.55)));
            setDeltaMovement(through);
            return;
        }

        // 2. Grazing ricochet off solid hull armor at shallow angle
        boolean hardHull = state.getDestroySpeed(srv, net.minecraft.core.BlockPos.ZERO) >= 1.5f;
        Vec3 bounced = Ballistics.trySolidRicochet(vel, worldNormal, ricochets, hardHull);
        if (bounced != null) {
            ricochets++;
            setPos(hitWorld.add(worldNormal.scale(0.18)));
            setDeltaMovement(bounced);
            ship.applyRecoil(part.pos(), vel.normalize().scale(-1), spec.breaches() ? 6.0 : 1.0);
            srv.sendParticles(ParticleTypes.CRIT, hitWorld.x, hitWorld.y, hitWorld.z, 8, 0.15, 0.15, 0.15, 0.12);
            srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.ANVIL_PLACE,
                SoundSource.BLOCKS, 0.85f, 1.55f + 0.15f * ricochets);
            return;
        }

        // 3. Direct impact: material-accurate splinters + hull breach/destruction + splinter blast
        srv.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, state),
            hitWorld.x, hitWorld.y, hitWorld.z, spec.breaches() ? 22 : 7, 0.3, 0.3, 0.3, 0.14);

        if (spec.breaches() || k == Ballistics.CHAIN_SHOT) {
            double speed = vel.length();
            boolean heavyShell = k == Ballistics.HEAVY_SHELL;
            ship.applyRecoil(part.pos(), vel.normalize().scale(-1), (heavyShell ? 22.0 : 16.0) * powerMult);

            // Track attacking ship & player for sunk-ship counter + progressive NPC ship sinking
            var shooterPlayer = getOwner() instanceof net.minecraft.server.level.ServerPlayer sp ? sp : null;
            Ship attackerShip = sourceShipId >= 0 && srv.getEntity(sourceShipId) instanceof Ship src ? src : null;
            if (attackerShip == null && shooterPlayer != null) {
                attackerShip = shooterPlayer.getVehicle() instanceof Ship v ? v : Course.aboard(shooterPlayer);
            }
            ship.recordCombatHit(attackerShip, shooterPlayer, spec.breaches() || k == Ballistics.CHAIN_SHOT);
            if (ship.voyage >= 0) Piracy.onAttackNpcShip(shooterPlayer, ship);

            // Real visible hull breach crater on the struck ship (scales with shell & cannon caliber)
            double holeR = (heavyShell ? 2.25 : k == Ballistics.CHAIN_SHOT ? 1.1 : 1.55) * Math.sqrt(powerMult);
            int broken = ship.damageHullSphere(part.pos(), Math.min(3.0, holeR), false);
            // Cannonball-only ship flooding/sinking: puncture the bilge on hull hits (dock bumps never leak)
            if (spec.breaches() && ship.bilge != null) {
                ship.bilge.puncture(part.pos());
                ship.updateBilgeAfterHit();
            }
            // Distinct naval hull crunch at impact + crisp ship-hit confirmation sound for the shooter
            srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR,
                SoundSource.BLOCKS, 1.5f, 0.72f);
            if (getOwner() instanceof net.minecraft.server.level.ServerPlayer shooter) {
                srv.playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(), SoundEvents.BELL_BLOCK,
                    SoundSource.PLAYERS, 0.75f, 1.35f);
                srv.playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR,
                    SoundSource.PLAYERS, 0.45f, 0.85f);
            }

            // Wooden splinter blast hurts crew/entities behind the hit bulwark
            double radius = (heavyShell ? 4.2 : 3.2) * Math.sqrt(powerMult);
            AABB blast = AABB.ofSize(hitWorld, radius * 2, 4.5, radius * 2);
            for (LivingEntity victim : srv.getEntitiesOfClass(LivingEntity.class, blast)) {
                double d = victim.position().distanceTo(hitWorld);
                if (d < radius) {
                    float splinterDmg = (float) ((heavyShell ? 8.5 : 5.5) * (1.0 - d / radius));
                    victim.hurtServer(srv, damageSources().thrown(this, getOwner()), splinterDmg);
                    Vec3 away = victim.position().subtract(hitWorld).normalize();
                    victim.push(away.x * 0.45, 0.22, away.z * 0.45);
                }
            }

            // High-energy cannonballs can punch clean through thin wooden bulwarks
            if (broken > 0 && speed > 1.1) {
                srv.sendParticles(ParticleTypes.EXPLOSION, hitWorld.x, hitWorld.y, hitWorld.z, 1, 0.15, 0.15, 0.15, 0.0);
                srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.BLOCKS, 1.3f, 0.95f);
                setPos(hitWorld.add(vel.normalize().scale(0.85)));
                setDeltaMovement(vel.scale(0.45));
                return;
            }
            impact(srv, true);
        } else {
            // Fragile deck props (glass/lanterns) shatter from musket fire
            if (state.getDestroySpeed(srv, net.minecraft.core.BlockPos.ZERO) <= 0.6f) {
                ship.breakPart(part.pos());
            }
            srv.sendParticles(ParticleTypes.CRIT, hitWorld.x, hitWorld.y, hitWorld.z, 5, 0.12, 0.12, 0.12, 0.08);
            srv.playSound(null, hitWorld.x, hitWorld.y, hitWorld.z, SoundEvents.WOOD_HIT,
                SoundSource.BLOCKS, 0.9f, 1.1f);
            discard();
        }
    }

    @Override protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        if (level() instanceof ServerLevel srv) {
            Entity target = hit.getEntity();
            if (target instanceof Ship) return; // Handled cleanly by swept hull raycast above
            int k = kind();
            Ballistics.Spec spec = Ballistics.spec(k);
            Vec3 vel = getDeltaMovement();
            double speed = vel.length();
            boolean headshot = (k == Ballistics.LEAD_SHOT || k == Ballistics.SWIFT_SHOT || k == Ballistics.HEAVY_SLUG)
                && target instanceof LivingEntity
                && hit.getLocation().y >= target.getEyeY() - 0.28;
            float baseDmg = customDamage > 0 ? customDamage : spec.damage();
            float dmg = Ballistics.kineticDamage(baseDmg, speed, k, headshot, submerged);

            Entity owner = getOwner();
            target.hurtServer(srv, damageSources().thrown(this, owner), dmg);
            if (vel.lengthSqr() > 1e-4) {
                Vec3 push = vel.normalize().scale(spec.knockback() * (submerged ? 0.35 : 1.0));
                target.push(push.x, spec.heavy() ? 0.35 : 0.14, push.z);
            }
            if (headshot) {
                srv.sendParticles(ParticleTypes.CRIT, hit.getLocation().x, hit.getLocation().y, hit.getLocation().z,
                    12, 0.15, 0.15, 0.15, 0.15);
                srv.playSound(null, hit.getLocation().x, hit.getLocation().y, hit.getLocation().z,
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0f, 1.6f);
            }
            // Heavy cannonballs punch through soft targets if still moving fast
            if (spec.heavy() && speed > 1.0 && !target.isAlive()) {
                setDeltaMovement(vel.scale(0.75));
                return;
            }
            impact(srv, spec.heavy());
        }
    }

    @Override protected void onHitBlock(BlockHitResult hit) {
        if (level() instanceof ServerLevel srv) {
            var pos = hit.getBlockPos();
            var state = srv.getBlockState(pos);
            Vec3 vel = getDeltaMovement();
            var face = hit.getDirection();
            Vec3 normal = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
            float hardness = state.getDestroySpeed(srv, pos);

            // Grazing ricochet off hard stone/metal terrain
            Vec3 bounced = Ballistics.trySolidRicochet(vel, normal, ricochets, hardness >= 1.5f);
            if (bounced != null) {
                ricochets++;
                Vec3 loc = hit.getLocation();
                setPos(loc.add(normal.scale(0.12)));
                setDeltaMovement(bounced);
                srv.sendParticles(ParticleTypes.CRIT, loc.x, loc.y, loc.z, 8, 0.12, 0.12, 0.12, 0.12);
                srv.playSound(null, loc.x, loc.y, loc.z, SoundEvents.ANVIL_PLACE,
                    SoundSource.BLOCKS, 0.75f, 1.6f + 0.15f * ricochets);
                return;
            }

            // Material-accurate debris particles on block impact
            Vec3 loc = hit.getLocation();
            int k = kind();
            Ballistics.Spec spec = Ballistics.spec(k);
            srv.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, state),
                loc.x, loc.y, loc.z, spec.heavy() ? 22 : 6, 0.25, 0.25, 0.25, 0.14);

            // Real cannonball building/wall destruction (wood, planks, brick, cobble, stone, roofs, windows)
            if (Ballistics.isCannonAmmo(k)) {
                double baseRadius = (k == Ballistics.HEAVY_SHELL ? 2.45 : k == Ballistics.CHAIN_SHOT ? 1.15 : 1.75) * Math.sqrt(powerMult);
                double R = Math.min(3.4, baseRadius);
                float maxHardness = (k == Ballistics.HEAVY_SHELL || powerMult > 1.3f) ? 6.5f
                    : (k == Ballistics.CHAIN_SHOT ? 1.8f : 3.5f);
                int rCeil = (int) Math.ceil(R + 1.2);
                int debrisSent = 0;
                for (int dx = -rCeil; dx <= rCeil; dx++) {
                    for (int dy = -rCeil; dy <= rCeil; dy++) {
                        for (int dz = -rCeil; dz <= rCeil; dz++) {
                            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                            if (d > R + 1.2) continue;
                            var bp = pos.offset(dx, dy, dz);
                            var bs = srv.getBlockState(bp);
                            if (bs.isAir() || !bs.getFluidState().isEmpty()) continue;
                            float h = bs.getDestroySpeed(srv, bp);
                            if (h < 0f || h > 20f) continue; // never break bedrock/obsidian
                            boolean breakIt = (d <= R * 0.78 && h <= maxHardness)
                                || (d <= R && h <= 2.2f && srv.getRandom().nextDouble() < (1.0 - d / (R + 0.4)))
                                || (d <= R + 1.2 && h <= 0.6f); // shockwave shatters nearby glass/lanterns
                            if (breakIt) {
                                srv.destroyBlock(bp, false, getOwner());
                                if (debrisSent < 6) {
                                    srv.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, bs),
                                        bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.14);
                                    debrisSent++;
                                }
                            }
                        }
                    }
                }
                // Concussive blast hurts & knocks back entities inside/behind the breached wall
                double blastR = R + 1.6;
                for (LivingEntity victim : srv.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(loc, blastR * 2, blastR * 2, blastR * 2))) {
                    double d = victim.position().distanceTo(loc);
                    if (d < blastR) {
                        float dmg = (float) ((k == Ballistics.HEAVY_SHELL ? 12.0 : 7.0) * powerMult * (1.0 - d / blastR));
                        victim.hurtServer(srv, damageSources().thrown(this, getOwner()), dmg);
                        Vec3 away = victim.position().subtract(loc).normalize();
                        victim.push(away.x * 0.65, 0.3, away.z * 0.65);
                    }
                }
                // Distinct masonry/building impact rumble at impact + low stone thud confirmation for shooter
                srv.playSound(null, loc.x, loc.y, loc.z, SoundEvents.DEEPSLATE_BRICKS_BREAK,
                    SoundSource.BLOCKS, 1.6f, 0.62f);
                srv.playSound(null, loc.x, loc.y, loc.z, SoundEvents.ANVIL_LAND,
                    SoundSource.BLOCKS, 0.9f, 0.52f);
                if (getOwner() instanceof net.minecraft.server.level.ServerPlayer shooter) {
                    srv.playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(), SoundEvents.BASALT_BREAK,
                        SoundSource.PLAYERS, 0.70f, 0.55f);
                }
                // Punch through thin wooden walls if still moving fast
                if (hardness >= 0f && hardness <= 2.2f && wallPenetrations == 0 && vel.length() > 1.25) {
                    wallPenetrations++;
                    srv.sendParticles(ParticleTypes.EXPLOSION, loc.x, loc.y, loc.z, 1, 0.2, 0.2, 0.2, 0.0);
                    srv.playSound(null, loc.x, loc.y, loc.z, SoundEvents.GENERIC_EXPLODE.value(),
                        SoundSource.BLOCKS, 1.3f, 0.9f);
                    setPos(loc.add(vel.normalize().scale(0.85)));
                    setDeltaMovement(vel.scale(0.48));
                    return;
                }
                impact(srv, true);
                return;
            }

            // Fragile blocks (glass, leaves) shatter on firearm shots
            if (hardness >= 0f && hardness <= 0.45f) {
                srv.destroyBlock(pos, false, getOwner());
                setDeltaMovement(vel.scale(0.85));
                return;
            }
            impact(srv, spec.heavy());
            return;
        }
        super.onHitBlock(hit);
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
