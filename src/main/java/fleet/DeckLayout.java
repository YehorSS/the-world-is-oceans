package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

final class DeckLayout {
    final Map<BlockPos,Part> at=new LinkedHashMap<>();
    final List<Section> sections=new ArrayList<>();
    /** A single broad-phase terrain check can skip up to 64 blocks in open water. */
    static final class Section {
        final List<Part> parts=new ArrayList<>();
        private AABB centers;
        void add(Part part) {
            parts.add(part);
            var p=part.pos();
            var box=AABB.ofSize(new Vec3(p.getX(),p.getY()+.5,p.getZ()),0,0,0);
            centers=centers==null?box:centers.minmax(box);
        }
        AABB bounds(HullFrame frame) {
            double x=centers.getXsize()+1.04,z=centers.getZsize()+1.04,y=centers.getYsize()+1.04;
            return AABB.ofSize(frame.world(centers.getCenter()),frame.spanX(x,y,z),frame.spanY(x,y,z),frame.spanZ(x,y,z));
        }
    }
    private final Map<BlockState,List<AABB>> shapes=new HashMap<>();
    int bottom=0,top=1;
    int stern,bow,beam=1;
    double radius=1;
    DeckLayout(List<Part> parts) {
        var groups=new LinkedHashMap<BlockPos,Section>();
        for(var part:parts) {
            var p=part.pos();
            at.put(p,part);
            var group=new BlockPos(p.getX()>>2,p.getY()>>2,p.getZ()>>2);
            groups.computeIfAbsent(group,k->new Section()).add(part);
            bottom=Math.min(bottom,p.getY()); top=Math.max(top,p.getY()+2);
            radius=Math.max(radius,Math.hypot(p.getX(),p.getZ())+1);
            shapes.computeIfAbsent(part.state(),s->s.getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).toAabbs());
        }
        sections.addAll(groups.values());
        for(var part:parts) if(part.pos().getY()<=bottom+1 && part.volume()>=.45) {
            stern=Math.min(stern,part.pos().getZ());
            bow=Math.max(bow,part.pos().getZ());
            beam=Math.max(beam,Math.abs(part.pos().getX()));
        }
    }
    AABB bounds(Vec3 center) {
        double tilt=radius*.26+1;
        double span=radius+.26*Math.max(top,-bottom);
        return new AABB(center.x-span,center.y+bottom-tilt,center.z-span,
                center.x+span,center.y+top+tilt,center.z+span);
    }
    static Vec3 local(Vec3 world,Vec3 center,float angle) {
        return world.subtract(center).yRot((float)Math.toRadians(angle));
    }
    /** Query just the columns touched by a walker, in the previous or current hull frame. */
    double query(AABB area,Vec3 center,float angle,float roll,float pitch,List<VoxelShape> output,double feet) {
        if(!bounds(center).inflate(.5).intersects(area)) return Double.NaN;
        var f=new HullFrame(center,angle,roll,pitch);
        var mid=f.local(area.getCenter());
        double w=area.getXsize(),h=area.getYsize(),d=area.getZsize();
        double dx=(w*Math.abs(f.xx)+h*Math.abs(f.yx)+d*Math.abs(f.zx))*.5+1.12;
        double dz=(w*Math.abs(f.xz)+h*Math.abs(f.yz)+d*Math.abs(f.zz))*.5+1.12;
        double highest=Double.NaN;
        var key=new BlockPos.MutableBlockPos();
        for(int x=(int)Math.ceil(mid.x-dx);x<=mid.x+dx;x++) for(int z=(int)Math.ceil(mid.z-dz);z<=mid.z+dz;z++) {
            double base=center.y+x*roll+z*pitch;
            for(int y=Math.max(bottom,(int)Math.floor((area.minY-base)/f.yy-1.8));y<=Math.min(top,(area.maxY-base)/f.yy+.24);y++) {
                var part=at.get(key.set(x,y,z));
                if(part==null) continue;
                var subBoxes = shapes.get(part.state());
                boolean multi = subBoxes.size() > 1;
                for(var shape:subBoxes) {
                    if (output != null && multi) {
                        double lx0 = x + shape.minX - .5, lx1 = x + shape.maxX - .5;
                        double lz0 = z + shape.minZ - .5, lz1 = z + shape.maxZ - .5;
                        double hr = Math.max(w, d) * .5;
                        if (mid.x + hr <= lx0 + .02 || mid.x - hr >= lx1 - .02 || mid.z + hr <= lz0 + .02 || mid.z - hr >= lz1 - .02)
                            continue;
                    }
                    Vec3 m=shape.getCenter();
                    var pos=f.world(x+m.x-.5,y+m.y,z+m.z-.5);
                    double sx=shape.getXsize(),sy=shape.getYsize(),sz=shape.getZsize();
                    // Keep floor/stair sub-boxes tight under rotated/tilted hulls so feet and heads don't snag on seams or stairs.
                    double spanX = output!=null && (multi || pos.y+sy*.5 <= area.minY+.58) ? Math.min(Math.max(sx, sz) + .04, f.spanX(sx,sy,sz)) : f.spanX(sx,sy,sz);
                    double spanZ = output!=null && (multi || pos.y+sy*.5 <= area.minY+.58) ? Math.min(Math.max(sx, sz) + .04, f.spanZ(sx,sy,sz)) : f.spanZ(sx,sy,sz);
                    if (output != null && multi) {
                        double rotX = sx * Math.abs(f.xx) + sz * Math.abs(f.zx);
                        double rotZ = sx * Math.abs(f.xz) + sz * Math.abs(f.zz);
                        spanX = Math.min(spanX, Math.max(Math.min(sx, sz), rotX * .82));
                        spanZ = Math.min(spanZ, Math.max(Math.min(sx, sz), rotZ * .82));
                    }
                    var box=AABB.ofSize(pos,spanX,sy*f.yy,spanZ);
                    if(!box.intersects(area)) continue;
                    if(output==null && Double.isNaN(feet)) return box.maxY;
                    if(output!=null) output.add(Shapes.create(box));
                    if(box.maxY-feet>-.36 && box.maxY-feet<.54 && (Double.isNaN(highest) || box.maxY>highest)) highest=box.maxY;
                }
            }
        }
        return highest;
    }

    record Hit(Ship ship,Part part,BlockHitResult local,double distance) {}
    Hit ray(Ship ship,Vec3 eye,Vec3 end) {
        var frame=ship.frame();
        Vec3 shift=new Vec3(.5,0,.5);
        Vec3 start=frame.local(eye).add(shift),stop=frame.local(end).add(shift);
        Hit best=null;
        for(var part:at.values()) {
            var p=part.pos();
            if(start.distanceToSqr(p.getCenter())>81) continue;
            var shape=part.state().getShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO);
            var hit=shape.clip(start,stop,p);
            if(hit==null) continue;
            double distance=hit.getLocation().distanceTo(start);
            if(best==null || distance<best.distance) best=new Hit(ship,part,hit,distance);
        }
        return best;
    }
}
