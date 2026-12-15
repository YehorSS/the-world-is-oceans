package fleet;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Shader-safe 3D volumetric ocean wave crests, rolling whitecap foam ridges, bow wave, and V-wake.
 * Uses opaque/cutout geometry (entityCutoutNoCull) ONLY on raised wave crests — never translucent
 * quads — so Iris/Complementary/BSL water shaders keep 100% intact depth, reflections, and refraction
 * while displaying vivid rolling 3D waves in all weather conditions.
 */
final class SeaVisuals {
    private static float foamU0, foamV0, foamU1, foamV1;
    private static boolean uvLoaded;

    private static void ensureFoamUV() {
        if (uvLoaded) return;
        uvLoaded = true;
        try {
            var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
            var parts = new ArrayList<BlockStateModelPart>(2);
            models.get(Blocks.SNOW_BLOCK.defaultBlockState()).collectParts(RandomSource.create(1L), parts);
            if (!parts.isEmpty()) {
                var quads = parts.getFirst().getQuads(Direction.UP);
                if (!quads.isEmpty()) {
                    var q = quads.getFirst();
                    foamU0 = UVPair.unpackU(q.packedUV(0));
                    foamV0 = UVPair.unpackV(q.packedUV(0));
                    foamU1 = UVPair.unpackU(q.packedUV(2));
                    foamV1 = UVPair.unpackV(q.packedUV(2));
                    return;
                }
            }
        } catch (Throwable ignored) {}
        foamU0 = 0f; foamV0 = 0f; foamU1 = 0.0625f; foamV1 = 0.0625f;
    }

    /**
     * Render 3D sculpted breaking wave-crest ridges around the ship using entityCutoutNoCull
     * (100% compatible with Iris/Complementary/BSL water shaders).
     */
    static void submitCrests(PoseStack poses, SubmitNodeCollector out, Ship ship, float delta, int light) {
        var mc = Minecraft.getInstance();
        if (!(ship.level() instanceof ClientLevel world)) return;
        var cam = mc.gameRenderer.getMainCamera().position();
        if (ship.position().distanceToSqr(cam) > 48 * 48) return;
        // Only draw the wave field around the player's closest/ridden ship to avoid duplicate overlapping meshes
        if (ship.voyage >= 0) return;

        long t0 = PerfDebug.start();
        ensureFoamUV();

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

        double shipX = net.minecraft.util.Mth.lerp(delta, ship.xOld, ship.getX());
        double shipY = net.minecraft.util.Mth.lerp(delta, ship.yOld, ship.getY());
        double shipZ = net.minecraft.util.Mth.lerp(delta, ship.zOld, ship.getZ());
        double baseY = (waterY + 0.88) - shipY;

        double time = world.getGameTime() + delta;
        var sea = new SeaState(time, ship.wind(), ship.weather());
        double windRad = Math.toRadians(ship.wind().to());
        // Ridge tangent perpendicular to wind direction
        float tx = (float) Math.cos(windRad);
        float tz = (float) Math.sin(windRad);
        float wxDir = (float) Math.sin(windRad);
        float wzDir = (float) -Math.cos(windRad);

        double stormBoost = 1.0 + ship.weather() * 1.35 + (ship.wind().hurricane() ? 0.9 : 0.0);
        double cutoff = ship.weather() > 0.3 ? 0.025 : 0.045;
        double hullR2 = Math.pow(Math.max(ship.layout.beam, ship.layout.bow) + 1.6, 2);

        // Precompute visible 3D crest prisms on a 2.5-block world-snapped grid (no swimming artifacts)
        double step = 2.5;
        double gx0 = Math.floor((shipX - 24.0) / step) * step;
        double gz0 = Math.floor((shipZ - 24.0) / step) * step;
        float[] verts = new float[256 * 24]; // 8 verts (2 sloped faces) per crest, 3 floats each
        int[] cols = new int[256 * 2];
        int crests = 0;
        var probe = new BlockPos.MutableBlockPos();

        for (double wx = gx0; wx <= shipX + 24.0 && crests < 256; wx += step) {
            for (double wz = gz0; wz <= shipZ + 24.0 && crests < 256; wz += step) {
                double dx = wx - shipX, dz = wz - shipZ;
                double d2 = dx * dx + dz * dz;
                if (d2 < hullR2 || d2 > 24.0 * 24.0) continue;
                probe.set((int) Math.floor(wx), waterY, (int) Math.floor(wz));
                if (!world.getFluidState(probe).is(FluidTags.WATER) || !world.getBlockState(probe.above()).isAir()) continue;
                double h = sea.height(wx, wz) * SeaState.damping(world, probe);
                if (h <= cutoff) continue;

                float peakH = (float) Math.min(1.65, (0.14 + (h - cutoff) * 2.4) * stormBoost);
                float halfLen = (float) Math.min(2.1, 0.85 + h * 3.0);
                float halfWid = (float) Math.min(1.2, 0.42 + h * 1.5);
                float cx = (float) dx, cy = (float) baseY, cz = (float) dz;

                int off = crests * 24;
                // Ridge line top endpoints A and B, and windward/leeward base skirt endpoints
                float ax = cx - tx * halfLen, az = cz - tz * halfLen;
                float bx = cx + tx * halfLen, bz = cz + tz * halfLen;
                float fx = wxDir * halfWid, fz = wzDir * halfWid;

                // Front sloped face (facing into wind)
                verts[off]      = ax + fx; verts[off + 1]  = cy - 0.03f; verts[off + 2]  = az + fz;
                verts[off + 3]  = bx + fx; verts[off + 4]  = cy - 0.03f; verts[off + 5]  = bz + fz;
                verts[off + 6]  = bx;      verts[off + 7]  = cy + peakH; verts[off + 8]  = bz;
                verts[off + 9]  = ax;      verts[off + 10] = cy + peakH; verts[off + 11] = az;

                // Back sloped face (leeward foam slope)
                verts[off + 12] = ax;      verts[off + 13] = cy + peakH; verts[off + 14] = az;
                verts[off + 15] = bx;      verts[off + 16] = cy + peakH; verts[off + 17] = bz;
                verts[off + 18] = bx - fx; verts[off + 19] = cy - 0.03f; verts[off + 20] = bz - fz;
                verts[off + 21] = ax - fx; verts[off + 22] = cy - 0.03f; verts[off + 23] = az - fz;

                cols[crests * 2] = 0xFFD9F3FA;     // front crest aqua-white
                cols[crests * 2 + 1] = 0xFFF4FBFF; // top/back bright sea-foam
                crests++;
            }
        }
        if (crests == 0) { PerfDebug.seaVisuals(t0, 0); return; }

        final int count = crests;
        final float u0 = foamU0, v0 = foamV0, u1 = foamU1, v1 = foamV1;
        out.submitCustomGeometry(poses, RenderTypes.entityCutout(TextureAtlas.LOCATION_BLOCKS), (pose, consumer) -> {
            for (int c = 0; c < count; c++) {
                int off = c * 24;
                int colF = cols[c * 2];
                int colB = cols[c * 2 + 1];
                // Front face
                consumer.addVertex(pose, verts[off], verts[off + 1], verts[off + 2]).setColor(colF).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                consumer.addVertex(pose, verts[off + 3], verts[off + 4], verts[off + 5]).setColor(colF).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                consumer.addVertex(pose, verts[off + 6], verts[off + 7], verts[off + 8]).setColor(colB).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                consumer.addVertex(pose, verts[off + 9], verts[off + 10], verts[off + 11]).setColor(colB).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                // Back face
                consumer.addVertex(pose, verts[off + 12], verts[off + 13], verts[off + 14]).setColor(colB).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                consumer.addVertex(pose, verts[off + 15], verts[off + 16], verts[off + 17]).setColor(colB).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                consumer.addVertex(pose, verts[off + 18], verts[off + 19], verts[off + 20]).setColor(colF).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
                consumer.addVertex(pose, verts[off + 21], verts[off + 22], verts[off + 23]).setColor(colF).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
            }
        });
        PerfDebug.seaVisuals(t0, count * 2);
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
        int samples = weather > 0.3f ? 16 : 9;
        var probe = new BlockPos.MutableBlockPos();
        for (int i = 0; i < samples; i++) {
            double wx = focus.x + (rand.nextDouble() - 0.5) * 52.0;
            double wz = focus.z + (rand.nextDouble() - 0.5) * 52.0;
            probe.set((int) Math.floor(wx), waterY, (int) Math.floor(wz));
            if (!world.getFluidState(probe).is(FluidTags.WATER) || !world.getBlockState(probe.above()).isAir()) continue;
            double wave = sea.height(wx, wz) * SeaState.damping(world, probe);
            if (wave > 0.04) {
                double wy = baseY + wave * (1.2 + weather * 0.9);
                // Coherent 3-point breaking crest ribbon perpendicular to wind
                for (int k = -1; k <= 1; k++) {
                    world.addParticle(ParticleTypes.SPLASH, wx + tx * k * 0.7, wy, wz + tz * k * 0.7, driftX, 0.05 + wave * 0.10, driftZ);
                }
                if (wave > 0.10 || weather > 0.3f) {
                    world.addParticle(ParticleTypes.SPIT, wx, wy + 0.06, wz, driftX * 1.5, 0.025, driftZ * 1.5);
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
