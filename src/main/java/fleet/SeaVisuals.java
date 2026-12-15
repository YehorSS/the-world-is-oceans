package fleet;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Shader-safe ocean waves, whitecap crests, bow wave, and V-wake foam.
 * Uses pure particles driven by the exact SeaState height field instead of translucent entity quads,
 * so Iris/Complementary/BSL water shaders never lose depth or clip under the ship.
 */
final class SeaVisuals {
    static void tickParticles(Ship ship, ClientLevel world) {
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        double distSq = ship.position().distanceToSqr(cam);
        if (distSq > 56 * 56) return;

        long t0 = PerfDebug.start();
        var sea = new SeaState(world.getGameTime(), ship.wind(), ship.weather());
        RandomSource rand = world.getRandom();
        Vec3 at = ship.position();

        // Find surface water Y once near the ship
        int waterY = Integer.MIN_VALUE;
        BlockPos bp = ship.blockPosition();
        for (int dy = 2; dy >= ship.layout.bottom - 2; dy--) {
            BlockPos probe = bp.above(dy);
            if (world.getFluidState(probe).is(FluidTags.WATER) && world.getBlockState(probe.above()).isAir()) {
                waterY = probe.getY();
                break;
            }
        }
        if (waterY == Integer.MIN_VALUE) { PerfDebug.seaVisuals(t0, 0); return; }

        double baseY = waterY + 0.90;
        double windRad = Math.toRadians(ship.wind().to());
        double driftX = Math.sin(windRad) * 0.04;
        double driftZ = -Math.cos(windRad) * 0.04;
        int spawned = 0;

        // 1. Living whitecap wave crests around the ship (more dense & taller in wind/storm)
        int samples = ship.weather() > 0.3 ? 18 : 10;
        int radius = ship.voyage >= 0 ? 12 : 20;
        var probe = new BlockPos.MutableBlockPos();
        for (int i = 0; i < samples; i++) {
            double rx = (rand.nextDouble() - 0.5) * 2.0 * radius;
            double rz = (rand.nextDouble() - 0.5) * 2.0 * radius;
            double wx = at.x + rx, wz = at.z + rz;
            probe.set((int) Math.floor(wx), waterY, (int) Math.floor(wz));
            if (!world.getFluidState(probe).is(FluidTags.WATER) || !world.getBlockState(probe.above()).isAir()) continue;
            double damp = SeaState.damping(world, probe);
            double wave = sea.height(wx, wz) * damp;
            if (wave > 0.09) {
                double wy = baseY + wave;
                world.addParticle(ParticleTypes.SPLASH, wx, wy, wz, driftX, 0.04 + wave * 0.08, driftZ);
                if (wave > 0.16 || ship.weather() > 0.4) {
                    world.addParticle(ParticleTypes.SPIT, wx, wy + 0.04, wz, driftX * 1.4, 0.02, driftZ * 1.4);
                }
                spawned++;
            }
        }

        // 2. Bow wave & V-shaped foam wake when underway
        double speed = Math.hypot(ship.getX() - ship.xOld, ship.getZ() - ship.zOld);
        if (speed > 0.025) {
            var frame = ship.frame();
            double intensity = Math.min(1.0, speed * 4.5);
            // Bow spray on both cheeks of the stem
            for (int side : new int[]{-1, 1}) {
                Vec3 bow = frame.world(side * (ship.layout.beam * 0.55 + 0.35), 0, ship.layout.bow - 0.4);
                double wy = baseY + sea.height(bow.x, bow.z);
                world.addParticle(ParticleTypes.SPLASH, bow.x, wy + 0.08, bow.z,
                    (rand.nextDouble() - 0.5) * 0.08, 0.06 + intensity * 0.12, (rand.nextDouble() - 0.5) * 0.08);
                if (rand.nextFloat() < intensity) {
                    world.addParticle(ParticleTypes.SPIT, bow.x, wy + 0.06, bow.z,
                        (rand.nextDouble() - 0.5) * 0.05, 0.03, (rand.nextDouble() - 0.5) * 0.05);
                }
                spawned++;
            }
            // Twin V-wake foam ribbons trailing behind the stern
            int wakePoints = 2 + (int) (intensity * 3);
            for (int k = 0; k < wakePoints; k++) {
                double aft = rand.nextDouble() * 8.0;
                double spread = ship.layout.beam * 0.65 + aft * 0.28;
                int side = rand.nextBoolean() ? 1 : -1;
                Vec3 wake = frame.world(side * spread, 0, ship.layout.stern - 0.5 - aft);
                double wy = baseY + sea.height(wake.x, wake.z);
                world.addParticle(ParticleTypes.BUBBLE_POP, wake.x, wy + 0.03, wake.z, 0, 0.01, 0);
                if (rand.nextFloat() < 0.65f * intensity) {
                    world.addParticle(ParticleTypes.SPIT, wake.x, wy + 0.02, wake.z, 0, 0.008, 0);
                }
                spawned++;
            }
        }
        PerfDebug.seaVisuals(t0, spawned);
    }
}
