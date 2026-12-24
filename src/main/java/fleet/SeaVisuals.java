package fleet;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Smooth, flicker-free, shader-safe 3D volumetric ocean waves.
 * Uses a continuous world-snapped undulating swell mesh textured with the exact animated
 * vanilla/resource-pack water_still.png and tinted with the biome's water color (plus soft foam
 * on tall crests), rendered via entityCutout so Iris/Complementary/BSL water shaders never lose
 * water depth or reflections.
 */
final class SeaVisuals {
    private static final Identifier WATER_TEX = Identifier.withDefaultNamespace("textures/block/water_still.png");
    private static final int HALF_CELLS = 12; // 24x24 grid * 2.0 blocks = 48x48 ocean swell field
    private static final int GRID = HALF_CELLS * 2 + 1; // 25 vertices per side
    private static final class GridCache {
        int gx = Integer.MIN_VALUE, gz = Integer.MIN_VALUE, waterY = Integer.MIN_VALUE;
        final boolean[] open = new boolean[GRID * GRID];
        final float[] damp = new float[GRID * GRID];
    }
    private static final java.util.Map<Ship, GridCache> SHIP_GRIDS = new java.util.WeakHashMap<>();

    private static int blendColor(int a, int b, float t) {
        t = Mth.clamp(t, 0f, 1f);
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) (ar + (br - ar) * t);
        int g = (int) (ag + (bg - ag) * t);
        int bl = (int) (ab + (bb - ab) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /**
     * Render a continuous, volumetric 3D water-wave surface around the player's ship using the
     * animated water_still texture and biome water tint (zero popping, zero z-fighting, shader-safe).
     */
    static void submitCrests(PoseStack poses, SubmitNodeCollector out, Ship ship, float delta, int light) {
        var mc = Minecraft.getInstance();
        if (!(ship.level() instanceof ClientLevel world)) return;
        var cam = mc.gameRenderer.getMainCamera().position();
        if (ship.position().distanceToSqr(cam) > 52 * 52) return;
        if (ship.voyage >= 0) return;

        long t0 = PerfDebug.start();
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

        double shipX = Mth.lerp(delta, ship.xOld, ship.getX());
        double shipY = Mth.lerp(delta, ship.yOld, ship.getY());
        double shipZ = Mth.lerp(delta, ship.zOld, ship.getZ());
        double baseY = (waterY + 0.875) - shipY;

        double time = world.getGameTime() + delta;
        var sea = new SeaState(time, ship.wind(), ship.weather());
        double stormBoost = 1.65 + ship.weather() * 1.45 + (ship.wind().hurricane() ? 0.95 : 0.0);
        double hullR = Math.max(ship.layout.beam, ship.layout.bow) + 1.8;
        double outerR = HALF_CELLS * 2.0 - 2.0;

        int waterColor = 0xFF3F76E4;
        try {
            waterColor = 0xFF000000 | (world.getBiome(bp).value().getWaterColor() & 0xFFFFFF);
        } catch (Throwable ignored) {}
        int crestTint = blendColor(waterColor, 0xFFEAF9FF, 0.72f);

        // Snap grid to 2.0-block world coordinates and cache water/damping mask per snapped cell
        // (eliminates ~3,125 world.getBlockState calls/frame so 1300+ block ships stay smooth!).
        double step = 2.0;
        int gx = (int) Math.floor(shipX / step);
        int gz = (int) Math.floor(shipZ / step);
        double ox = gx * step - HALF_CELLS * step;
        double oz = gz * step - HALF_CELLS * step;

        GridCache gc = SHIP_GRIDS.computeIfAbsent(ship, k -> new GridCache());
        if (gx != gc.gx || gz != gc.gz || waterY != gc.waterY) {
            gc.gx = gx; gc.gz = gz; gc.waterY = waterY;
            var probe = new BlockPos.MutableBlockPos();
            for (int ix = 0; ix < GRID; ix++) {
                double wx = ox + ix * step;
                for (int iz = 0; iz < GRID; iz++) {
                    double wz = oz + iz * step;
                    int idx = ix * GRID + iz;
                    probe.set((int) Math.floor(wx), waterY, (int) Math.floor(wz));
                    boolean open = world.getFluidState(probe).is(FluidTags.WATER) && world.getBlockState(probe.above()).isAir();
                    gc.open[idx] = open;
                    gc.damp[idx] = open ? (float) SeaState.damping(world, probe) : 0f;
                }
            }
        }

        float[] vy = new float[GRID * GRID];
        float[] vFoam = new float[GRID * GRID];
        boolean[] vOpen = gc.open;
        float[] vDamp = gc.damp;

        for (int ix = 0; ix < GRID; ix++) {
            double wx = ox + ix * step;
            for (int iz = 0; iz < GRID; iz++) {
                double wz = oz + iz * step;
                int idx = ix * GRID + iz;
                if (!vOpen[idx]) {
                    vy[idx] = (float) (baseY - 0.16);
                    continue;
                }
                double dist = Math.hypot(wx - shipX, wz - shipZ);
                double innerFade = Mth.clamp((dist - hullR) / 3.5, 0.0, 1.0);
                double outerFade = Mth.clamp((outerR - dist) / 5.0, 0.0, 1.0);
                double env = innerFade * outerFade;
                double raw = sea.height(wx, wz) * vDamp[idx];
                double h = (raw * stormBoost * 1.85) * env - (1.0 - env) * 0.14;
                vy[idx] = (float) (baseY + h);
                vFoam[idx] = (float) Mth.clamp((h - 0.28) / 0.55, 0.0, 1.0);
            }
        }

        // Animated water_still.png frame (32 vertical 16x16 frames, 2 ticks per frame)
        int frame = (int) ((world.getGameTime() / 2L) % 32L);
        float v0 = frame / 32f;
        float v1 = (frame + 1) / 32f;
        float relOx = (float) (ox - shipX);
        float relOz = (float) (oz - shipZ);
        final int baseCol = waterColor;
        final int peakCol = crestTint;

        int maxQuads = (GRID - 1) * (GRID - 1);
        float[] qPos = new float[maxQuads * 12];
        float[] qNorm = new float[maxQuads * 3];
        int[] qCol = new int[maxQuads * 4];
        int qCount = 0;

        for (int ix = 0; ix < GRID - 1; ix++) {
            for (int iz = 0; iz < GRID - 1; iz++) {
                int i00 = ix * GRID + iz;
                int i10 = (ix + 1) * GRID + iz;
                int i11 = (ix + 1) * GRID + (iz + 1);
                int i01 = ix * GRID + (iz + 1);
                if (!vOpen[i00] && !vOpen[i10] && !vOpen[i11] && !vOpen[i01]) continue;
                float y00 = vy[i00], y10 = vy[i10], y11 = vy[i11], y01 = vy[i01];
                // Slightly higher floor cut during fast travel avoids shader water z-fighting / TAA flicker
                double shipSpeed = Math.hypot(ship.getX() - ship.xOld, ship.getZ() - ship.zOld);
                float floorCut = (float) (baseY + (shipSpeed > 0.18 ? 0.07 : 0.025));
                // Only emit quads that actually rise above the water plane (smoothly clipped by sea surface)
                if (y00 <= floorCut && y10 <= floorCut && y11 <= floorCut && y01 <= floorCut) continue;

                float x0 = relOx + (float) (ix * step), x1 = x0 + (float) step;
                float z0 = relOz + (float) (iz * step), z1 = z0 + (float) step;
                int pOff = qCount * 12;
                qPos[pOff]      = x0; qPos[pOff + 1]  = y00; qPos[pOff + 2]  = z0;
                qPos[pOff + 3]  = x0; qPos[pOff + 4]  = y01; qPos[pOff + 5]  = z1;
                qPos[pOff + 6]  = x1; qPos[pOff + 7]  = y11; qPos[pOff + 8]  = z1;
                qPos[pOff + 9]  = x1; qPos[pOff + 10] = y10; qPos[pOff + 11] = z0;

                // Real 3D surface normal from wave slope for volumetric sun & shader shading
                float dhdx = ((y10 - y00) + (y11 - y01)) * 0.25f;
                float dhdz = ((y01 - y00) + (y11 - y10)) * 0.25f;
                float invLen = 1.0f / (float) Math.sqrt(dhdx * dhdx + 1.0f + dhdz * dhdz);
                int nOff = qCount * 3;
                qNorm[nOff] = -dhdx * invLen;
                qNorm[nOff + 1] = invLen;
                qNorm[nOff + 2] = -dhdz * invLen;

                int cOff = qCount * 4;
                qCol[cOff]     = blendColor(baseCol, peakCol, vFoam[i00]);
                qCol[cOff + 1] = blendColor(baseCol, peakCol, vFoam[i01]);
                qCol[cOff + 2] = blendColor(baseCol, peakCol, vFoam[i11]);
                qCol[cOff + 3] = blendColor(baseCol, peakCol, vFoam[i10]);
                qCount++;
            }
        }
        if (qCount == 0) { PerfDebug.seaVisuals(t0, 0); return; }

        final int count = qCount;
        out.submitCustomGeometry(poses, RenderTypes.entityCutout(WATER_TEX), (pose, consumer) -> {
            for (int q = 0; q < count; q++) {
                int p = q * 12, n = q * 3, c = q * 4;
                float nx = qNorm[n], ny = qNorm[n + 1], nz = qNorm[n + 2];
                consumer.addVertex(pose, qPos[p],     qPos[p + 1],  qPos[p + 2]).setColor(qCol[c]).setUv(0f, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
                consumer.addVertex(pose, qPos[p + 3], qPos[p + 4],  qPos[p + 5]).setColor(qCol[c + 1]).setUv(0f, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
                consumer.addVertex(pose, qPos[p + 6], qPos[p + 7],  qPos[p + 8]).setColor(qCol[c + 2]).setUv(1f, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
                consumer.addVertex(pose, qPos[p + 9], qPos[p + 10], qPos[p + 11]).setColor(qCol[c + 3]).setUv(1f, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
            }
        });
        PerfDebug.seaVisuals(t0, count);
    }

    /** Coherent breaking wave-crest foam spray around the player even when not aboard a ship. */
    static void tickOcean(ClientLevel world, Vec3 focus) {
        int waterY = world.getSeaLevel() - 1;
        var rand = world.getRandom();
        float weather = world.isThundering() ? 1f : world.isRaining() ? 0.5f : 0f;
        var wind = Sailing.sample(world.getGameTime(), weather);
        var sea = new SeaState(world.getGameTime(), wind, weather);
        double windRad = Math.toRadians(wind.to());
        double tx = Math.cos(windRad), tz = Math.sin(windRad);
        double driftX = Math.sin(windRad) * 0.05, driftZ = -Math.cos(windRad) * 0.05;
        double baseY = waterY + 0.92;
        int samples = weather > 0.3f ? 14 : 7;
        var probe = new BlockPos.MutableBlockPos();
        for (int i = 0; i < samples; i++) {
            double wx = focus.x + (rand.nextDouble() - 0.5) * 48.0;
            double wz = focus.z + (rand.nextDouble() - 0.5) * 48.0;
            probe.set((int) Math.floor(wx), waterY, (int) Math.floor(wz));
            if (!world.getFluidState(probe).is(FluidTags.WATER) || !world.getBlockState(probe.above()).isAir()) continue;
            double wave = sea.height(wx, wz) * SeaState.damping(world, probe);
            if (wave > 0.08) {
                double wy = baseY + wave * (1.8 + weather * 1.1);
                for (int k = -1; k <= 1; k++) {
                    world.addParticle(ParticleTypes.SPLASH, wx + tx * k * 0.65, wy, wz + tz * k * 0.65, driftX, 0.05 + wave * 0.09, driftZ);
                }
                if (wave > 0.14 || weather > 0.3f) {
                    world.addParticle(ParticleTypes.SPIT, wx, wy + 0.05, wz, driftX * 1.4, 0.02, driftZ * 1.4);
                }
            }
        }
    }

    static void tickParticles(Ship ship, ClientLevel world) {
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        double distSq = ship.position().distanceToSqr(cam);
        if (distSq > 56 * 56) return;

        long t0 = PerfDebug.start();
        var sea = new SeaState(world.getGameTime(), ship.wind(), ship.weather());
        RandomSource rand = world.getRandom();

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
        int spawned = 0;

        // Bow wave & V-shaped foam wake when underway
        double speed = Math.hypot(ship.getX() - ship.xOld, ship.getZ() - ship.zOld);
        if (speed > 0.025) {
            var frame = ship.frame();
            double intensity = Math.min(1.0, speed * 4.5);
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
