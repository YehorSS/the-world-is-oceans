package fleet;

import com.mojang.blaze3d.vertex.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.phys.Vec3;

/** Pre-baked, neighbor-culled ship geometry so moving ships render in a handful of batched draw calls. */
final class HullMesh {
    private static final Direction[] DIRS = {
        Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null
    };

    private static final class Batch {
        // 8 floats per vertex: x, y, z, u, v, nx, ny, nz + 1 int argb shade
        float[] verts = new float[256];
        int[] colors = new int[32];
        int count;

        void add(BakedQuad q, float ox, float oy, float oz) {
            int needed = (count + 4) * 8;
            if (needed > verts.length) {
                verts = Arrays.copyOf(verts, Math.max(needed, verts.length * 2));
                colors = Arrays.copyOf(colors, verts.length / 8);
            }
            var dir = q.direction();
            float nx = dir.getStepX(), ny = dir.getStepY(), nz = dir.getStepZ();
            int shade = switch (dir) {
                case UP -> 0xFFFFFFFF;
                case DOWN -> 0xFF888888;
                case NORTH, SOUTH -> 0xFFCCCCCC;
                case EAST, WEST -> 0xFFA8A8A8;
            };
            for (int i = 0; i < 4; i++) {
                var p = q.position(i);
                long uv = q.packedUV(i);
                int off = (count + i) * 8;
                verts[off] = p.x() + ox;
                verts[off + 1] = p.y() + oy;
                verts[off + 2] = p.z() + oz;
                verts[off + 3] = UVPair.unpackU(uv);
                verts[off + 4] = UVPair.unpackV(uv);
                verts[off + 5] = nx;
                verts[off + 6] = ny;
                verts[off + 7] = nz;
                colors[count + i] = shade;
            }
            count += 4;
        }

        void draw(PoseStack poses, SubmitNodeCollector out, net.minecraft.client.renderer.rendertype.RenderType type, int light) {
            if (count == 0) return;
            final float[] v = verts;
            final int[] c = colors;
            final int n = count;
            out.submitCustomGeometry(poses, type, (pose, consumer) -> {
                for (int i = 0; i < n; i++) {
                    int off = i * 8;
                    consumer.addVertex(pose, v[off], v[off + 1], v[off + 2])
                        .setColor(c[i])
                        .setUv(v[off + 3], v[off + 4])
                        .setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(light)
                        .setNormal(pose, v[off + 5], v[off + 6], v[off + 7]);
                }
            });
        }
    }

    static final class SailGroup {
        final Vec3 pivot;
        final Batch yards, farYards, cloth, farCloth;
        boolean foreAft;
        SailGroup(Vec3 pivot) {
            this.pivot = pivot;
            this.yards = new Batch();
            this.farYards = new Batch();
            this.cloth = new Batch();
            this.farCloth = new Batch();
        }
    }

    record Rotator(Vec3 pivot, Direction.Axis axis, float speedMult, Batch batch) {}

    final List<Part> sourceParts;
    final boolean hugeHull;
    final Batch solid = new Batch();
    final Batch midFarSolid = new Batch(); // 48..72m: culled fine details, dynamic cannons/rudders still separate
    final Batch farSolid = new Batch();    // 72..384m: 1-draw-call full ship including static cannons, rudders & spires!
    final Batch translucent = new Batch();
    final Batch helmWheel = new Batch();
    Vec3 helmPivot;
    Direction helmFacing = Direction.NORTH;
    final List<SailGroup> sails = new ArrayList<>();
    final List<Rotator> rotators = new ArrayList<>();
    final List<Part> spires = new ArrayList<>();
    final List<Part> cannons = new ArrayList<>();
    final List<Part> rudders = new ArrayList<>();
    final List<Part> entities = new ArrayList<>();

    private static boolean isFineDetail(net.minecraft.world.level.block.state.BlockState s) {
        return s.is(Fleet.shroud) || s.is(Fleet.rail) || s.is(Fleet.gallery) || s.is(Fleet.bollard)
            || s.is(Fleet.harborSign) || s.is(net.minecraft.world.level.block.Blocks.LANTERN)
            || s.is(net.minecraft.tags.BlockTags.FENCES);
    }

    private static void addSimpleSail(Batch b, BakedQuad sample, float ox, float oy, float oz, boolean alongX) {
        int needed = (b.count + 8) * 8;
        if (needed > b.verts.length) {
            b.verts = Arrays.copyOf(b.verts, Math.max(needed, b.verts.length * 2));
            b.colors = Arrays.copyOf(b.colors, b.verts.length / 8);
        }
        float u0 = UVPair.unpackU(sample.packedUV(0)), v0 = UVPair.unpackV(sample.packedUV(0));
        float u1 = UVPair.unpackU(sample.packedUV(2)), v1 = UVPair.unpackV(sample.packedUV(2));
        // Align 2-quad sail sheet accurately along X (square sail) or Z (fore-and-aft sail) for 20x fewer quads with identical silhouette!
        float[][] front = alongX
            ? new float[][]{{.5f,0,0,u0,v1},{.5f,0,1,u1,v1},{.5f,1,1,u1,v0},{.5f,1,0,u0,v0}}
            : new float[][]{{0,0,.5f,u0,v1},{1,0,.5f,u1,v1},{1,1,.5f,u1,v0},{0,1,.5f,u0,v0}};
        float[][] back = alongX
            ? new float[][]{{.5f,1,0,u0,v0},{.5f,1,1,u1,v0},{.5f,0,1,u1,v1},{.5f,0,0,u0,v1}}
            : new float[][]{{0,1,.5f,u0,v0},{1,1,.5f,u1,v0},{1,0,.5f,u1,v1},{0,0,.5f,u0,v1}};
        for (int s = 0; s < 2; s++) {
            float[][] quad = s == 0 ? front : back;
            float nx = alongX ? (s == 0 ? 1f : -1f) : 0f;
            float nz = alongX ? 0f : (s == 0 ? 1f : -1f);
            int shade = s == 0 ? 0xFFF2F0E6 : 0xFFD2D0C6;
            for (int i = 0; i < 4; i++) {
                int off = (b.count + i) * 8;
                b.verts[off] = quad[i][0] + ox;
                b.verts[off + 1] = quad[i][1] + oy;
                b.verts[off + 2] = quad[i][2] + oz;
                b.verts[off + 3] = quad[i][3];
                b.verts[off + 4] = quad[i][4];
                b.verts[off + 5] = nx;
                b.verts[off + 6] = 0;
                b.verts[off + 7] = nz;
                b.colors[b.count + i] = shade;
            }
            b.count += 4;
        }
    }

    private static boolean hasCustomBeRenderer(net.minecraft.world.level.block.state.BlockState s) {
        return !(s.is(net.minecraft.world.level.block.Blocks.BARREL)
            || s.is(net.minecraft.world.level.block.Blocks.FURNACE)
            || s.is(net.minecraft.world.level.block.Blocks.SMOKER)
            || s.is(net.minecraft.world.level.block.Blocks.BLAST_FURNACE)
            || s.is(net.minecraft.world.level.block.Blocks.BREWING_STAND)
            || s.is(net.minecraft.world.level.block.Blocks.HOPPER)
            || s.is(net.minecraft.world.level.block.Blocks.DROPPER)
            || s.is(net.minecraft.world.level.block.Blocks.DISPENSER)
            || s.is(net.minecraft.world.level.block.Blocks.LECTERN));
    }

    private static boolean isLargeQuad(BakedQuad q) {
        float minX = 99f, maxX = -99f, minY = 99f, maxY = -99f, minZ = 99f, maxZ = -99f;
        for (int i = 0; i < 4; i++) {
            var p = q.position(i);
            if (p.x() < minX) minX = p.x(); if (p.x() > maxX) maxX = p.x();
            if (p.y() < minY) minY = p.y(); if (p.y() > maxY) maxY = p.y();
            if (p.z() < minZ) minZ = p.z(); if (p.z() > maxZ) maxZ = p.z();
        }
        float sx = maxX - minX, sy = maxY - minY, sz = maxZ - minZ;
        return Math.max(sx, Math.max(sy, sz)) >= 0.24f;
    }

    private HullMesh(Ship ship) {
        this.sourceParts = ship.parts;
        this.hugeHull = ship.parts.size() > 450;
        var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        var modelParts = new ArrayList<BlockStateModelPart>(4);
        var rand = RandomSource.create(42L);
        var sailMap = new LinkedHashMap<Vec3, SailGroup>();

        for (Part part : ship.parts) {
            var state = part.state();
            if ((Fleet.paddleWheel != null && state.is(Fleet.paddleWheel))
                    || Machinery.isScrewPropeller(state)) {
                var pos = part.pos();
                float ox = pos.getX() - 0.5f, oy = pos.getY(), oz = pos.getZ() - 0.5f;
                Direction f = state.getValue(Furniture.FACING);
                Vec3 rPivot = new Vec3(pos.getX(), pos.getY() + 0.5, pos.getZ());
                Batch rBatch = new Batch();
                modelParts.clear();
                rand.setSeed(pos.asLong());
                models.get(state).collectParts(rand, modelParts);
                float rx = ox - (float) rPivot.x, ry = oy - (float) rPivot.y, rz = oz - (float) rPivot.z;
                for (var mp : modelParts) {
                    for (var dir : DIRS) {
                        var quads = mp.getQuads(dir);
                        for (int i = 0; i < quads.size(); i++) {
                            var q = quads.get(i);
                            rBatch.add(q, rx, ry, rz);
                            if (isLargeQuad(q)) farSolid.add(q, ox, oy, oz);
                        }
                    }
                }
                rotators.add(new Rotator(rPivot, f.getAxis(), Machinery.isScrewPropeller(state) ? Machinery.propellerSpinSpeed(state) : 1.0f, rBatch));
                continue;
            }
            boolean dynamicPart = false;
            if (state.is(Fleet.spire)) { spires.add(part); dynamicPart = true; }
            else if (Cannon.isCannon(state)) { cannons.add(part); dynamicPart = true; }
            else if (state.is(Fleet.rudder)) { rudders.add(part); dynamicPart = true; }

            if (dynamicPart) {
                // Pre-bake static pose into farSolid so ships 72..384m away render ALL cannons/rudders/spires in 1 single draw call!
                var pos = part.pos();
                float ox = pos.getX() - 0.5f, oy = pos.getY(), oz = pos.getZ() - 0.5f;
                modelParts.clear();
                rand.setSeed(pos.asLong());
                models.get(state).collectParts(rand, modelParts);
                for (var mp : modelParts) {
                    for (var dir : DIRS) {
                        var quads = mp.getQuads(dir);
                        for (int i = 0; i < quads.size(); i++) {
                            var q = quads.get(i);
                            if (isLargeQuad(q)) farSolid.add(q, ox, oy, oz);
                        }
                    }
                }
                continue;
            }
            if (state.getBlock() instanceof EntityBlock && hasCustomBeRenderer(state)) {
                entities.add(part);
            }

            var pos = part.pos();
            float ox = pos.getX() - 0.5f, oy = pos.getY(), oz = pos.getZ() - 0.5f;
            var pivot = ship.pivots.get(pos);
            // Move horizontal mast_joint stubs on a vertical mast pole into the adjacent yardarm's rotating SailGroup
            if (pivot == null && Mast.isMast(state) && state.getValue(Mast.AXIS) == Direction.Axis.Y) {
                var bare = state.setValue(Mast.NORTH, false).setValue(Mast.SOUTH, false)
                    .setValue(Mast.EAST, false).setValue(Mast.WEST, false).setValue(Mast.DOWN, false);
                var bareParts = new ArrayList<BlockStateModelPart>(4);
                rand.setSeed(pos.asLong());
                models.get(bare).collectParts(rand, bareParts);
                int bareCount = bareParts.size();
                var jointDirs = new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
                var jointProps = new net.minecraft.world.level.block.state.properties.BooleanProperty[]{
                    Mast.NORTH, Mast.SOUTH, Mast.EAST, Mast.WEST
                };
                for (int j = 0; j < 4; j++) {
                    if (!state.getValue(jointProps[j])) continue;
                    Vec3 adjPivot = ship.pivots.get(pos.relative(jointDirs[j]));
                    if (adjPivot == null) continue;
                    state = state.setValue(jointProps[j], false);
                    SailGroup adjGroup = sailMap.computeIfAbsent(adjPivot, SailGroup::new);
                    var dirParts = new ArrayList<BlockStateModelPart>(4);
                    rand.setSeed(pos.asLong());
                    models.get(bare.setValue(jointProps[j], true)).collectParts(rand, dirParts);
                    float jx = ox - (float) adjPivot.x, jy = oy - (float) adjPivot.y, jz = oz - (float) adjPivot.z;
                    for (int k = bareCount; k < dirParts.size(); k++) {
                        for (var dir : DIRS) {
                            var quads = dirParts.get(k).getQuads(dir);
                            for (int qi = 0; qi < quads.size(); qi++) adjGroup.yards.add(quads.get(qi), jx, jy, jz);
                        }
                    }
                }
            }
            Batch targetCutout = solid;
            Batch targetTrans = translucent;
            SailGroup sailGroup = null;
            if (pivot != null) {
                sailGroup = sailMap.computeIfAbsent(pivot, SailGroup::new);
                if (Sail.isSail(state) && (Sail.specOf(state).foreAft() || state.getValue(Sail.FACING).getAxis() == Direction.Axis.X)) {
                    sailGroup.foreAft = true;
                }
                targetCutout = Sail.isSail(state) ? sailGroup.cloth : sailGroup.yards;
                targetTrans = targetCutout;
                ox -= (float) pivot.x;
                oy -= (float) pivot.y;
                oz -= (float) pivot.z;
            }

            boolean detail = pivot == null && isFineDetail(state);
            boolean isHelm = Helm.isHelm(state);
            Direction hf = isHelm ? state.getValue(Furniture.FACING) : Direction.NORTH;
            if (isHelm) {
                helmFacing = hf;
                helmPivot = new Vec3(pos.getX() + hf.getStepX() * 0.285, pos.getY() + 0.625, pos.getZ() + hf.getStepZ() * 0.285);
            }
            boolean simpleSailAdded = false;
            modelParts.clear();
            var model = models.get(state);
            rand.setSeed(pos.asLong());
            model.collectParts(rand, modelParts);
            for (var mp : modelParts) {
                for (var dir : DIRS) {
                    if (dir != null && pivot == null) {
                        var neighbor = ship.layout.at.get(pos.relative(dir));
                        // Cull faces behind true full opaque cubes, and vertical seams between stacked identical cutwaters/galleries
                        if (neighbor != null && (neighbor.state().isSolidRender()
                                || (dir.getAxis() == Direction.Axis.Y && neighbor.state().equals(state)
                                    && (state.is(Fleet.cutwater) || state.is(Fleet.gallery))))) continue;
                    }
                    var quads = mp.getQuads(dir);
                    for (int i = 0; i < quads.size(); i++) {
                        var q = quads.get(i);
                        if (isHelm) {
                            float cx = 0, cz = 0;
                            for (int vi = 0; vi < 4; vi++) {
                                var vp = q.position(vi);
                                cx += vp.x(); cz += vp.z();
                            }
                            cx *= 0.25f; cz *= 0.25f;
                            double along = (cx - 0.5) * hf.getStepX() + (cz - 0.5) * hf.getStepZ();
                            if (along > 0.16) {
                                helmWheel.add(q, ox - (float) helmPivot.x, oy - (float) helmPivot.y, oz - (float) helmPivot.z);
                                continue;
                            }
                        }
                        boolean trans = (q.materialInfo().flags() & BakedQuad.FLAG_TRANSLUCENT) != 0;
                        if (trans) targetTrans.add(q, ox, oy, oz);
                        else {
                            targetCutout.add(q, ox, oy, oz);
                            if (pivot == null && !detail) {
                                midFarSolid.add(q, ox, oy, oz);
                                farSolid.add(q, ox, oy, oz);
                            }
                            if (sailGroup != null && !Sail.isSail(state) && isLargeQuad(q)) {
                                sailGroup.farYards.add(q, ox, oy, oz);
                            }
                            if (sailGroup != null && Sail.isSail(state) && !simpleSailAdded) {
                                boolean alongX = state.getValue(Sail.FACING).getAxis() == Direction.Axis.X;
                                addSimpleSail(sailGroup.farCloth, q, ox, oy, oz, alongX);
                                simpleSailAdded = true;
                            }
                        }
                    }
                }
            }
        }
        sails.addAll(sailMap.values());
    }

    private static final Map<Ship, HullMesh> cache = new WeakHashMap<>();

    static HullMesh get(Ship ship) {
        var existing = cache.get(ship);
        if (existing != null && existing.sourceParts == ship.parts) return existing;
        var built = new HullMesh(ship);
        cache.put(ship, built);
        return built;
    }

    void submit(PoseStack poses, SubmitNodeCollector output, float angle, float boomAngle, float drop, float billow, float rudderAngle, float wheelPhase, int light, boolean far, boolean veryFar) {
        long t0 = PerfDebug.start();
        Batch hull = veryFar ? farSolid : (far ? midFarSolid : solid);
        int quads = (hull.count + (veryFar ? 0 : translucent.count)) / 4;
        var cutoutType = RenderTypes.entityCutoutCull(TextureAtlas.LOCATION_BLOCKS);
        hull.draw(poses, output, cutoutType, light);
        if (!veryFar) translucent.draw(poses, output, RenderTypes.entityTranslucent(TextureAtlas.LOCATION_BLOCKS), light);
        if (!veryFar && !rotators.isEmpty()) {
            for (var rot : rotators) {
                if (rot.batch.count == 0) continue;
                poses.pushPose();
                poses.translate(rot.pivot.x, rot.pivot.y, rot.pivot.z);
                float deg = wheelPhase * rot.speedMult;
                poses.mulPose(rot.axis == Direction.Axis.X
                    ? com.mojang.math.Axis.XP.rotationDegrees(deg)
                    : com.mojang.math.Axis.ZP.rotationDegrees(deg));
                rot.batch.draw(poses, output, cutoutType, light);
                quads += rot.batch.count / 4;
                poses.popPose();
            }
        }
        if (!veryFar && helmWheel.count > 0 && helmPivot != null) {
            poses.pushPose();
            poses.translate(helmPivot.x, helmPivot.y, helmPivot.z);
            float spin = rudderAngle * 7.0f; // +-240 deg smooth wheel spin
            if (helmFacing.getAxis() == Direction.Axis.Z) {
                poses.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(helmFacing == Direction.NORTH ? -spin : spin));
            } else {
                poses.mulPose(com.mojang.math.Axis.XP.rotationDegrees(helmFacing == Direction.EAST ? -spin : spin));
            }
            helmWheel.draw(poses, output, cutoutType, light);
            quads += helmWheel.count / 4;
            poses.popPose();
        }
        var sailType = RenderTypes.entityCutout(TextureAtlas.LOCATION_BLOCKS);
        for (var group : sails) {
            poses.pushPose();
            poses.translate(group.pivot.x, group.pivot.y, group.pivot.z);
            // Fore-and-aft booms auto-sheet to the leeward wind side (+-12 deg close-hauled to +-88 deg downwind);
            // square yardarms brace to the manual/auto yard trim (+-55 deg).
            float swing = group.foreAft ? -boomAngle : Math.clamp(-angle * 0.85f, -55f, 55f);
            poses.mulPose(com.mojang.math.Axis.YP.rotationDegrees(swing));
            Batch yardBatch = (far || veryFar) && group.farYards.count > 0 ? group.farYards : group.yards;
            yardBatch.draw(poses, output, sailType, light);
            quads += yardBatch.count / 4;
            Batch clothBatch = (far || veryFar || hugeHull) ? group.farCloth : group.cloth;
            if (clothBatch.count > 0) {
                poses.pushPose();
                if (group.foreAft) {
                    // Fore-and-aft sails billow sideways (along X) perpendicular to the longitudinal cloth
                    poses.scale(1f + billow * 0.35f, drop, 1f);
                } else {
                    poses.scale(1f, drop, 1f + billow * 0.35f);
                }
                clothBatch.draw(poses, output, sailType, light);
                quads += clothBatch.count / 4;
                poses.popPose();
            }
            poses.popPose();
        }
        PerfDebug.hullSubmit(t0, quads);
    }
}
