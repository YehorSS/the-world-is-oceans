package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Orthonormal ship axes shared by buoyancy, deck movement, ray picking and the renderer. */
final class HullFrame {
    private final Vec3 origin;
    final double xx,xy,xz,yx,yy,yz,zx,zy,zz;
    HullFrame(Vec3 origin,float yaw,float roll,float pitch) {
        this.origin=origin;
        double a=Math.toRadians(yaw),c=Math.cos(a),s=Math.sin(a);
        double cr=Math.sqrt(1-roll*roll),sp=pitch/cr,cp=Math.sqrt(1-sp*sp);
        xx=c*cr; xy=-c*roll*cp+s*sp; xz=-c*roll*sp-s*cp;
        yx=roll; yy=cr*cp; yz=pitch;
        zx=s*cr; zy=-s*roll*cp-c*sp; zz=c*cp-s*roll*sp;
    }
    Vec3 point(BlockPos p) { return world(p.getX(),p.getY(),p.getZ()); }
    Vec3 world(Vec3 local) { return world(local.x,local.y,local.z); }
    Vec3 world(double x,double y,double z) {
        return origin.add(x*xx+y*xy+z*xz,x*yx+y*yy+z*yz,x*zx+y*zy+z*zz);
    }
    Vec3 local(Vec3 world) {
        double x=world.x-origin.x,y=world.y-origin.y,z=world.z-origin.z;
        return new Vec3(x*xx+y*yx+z*zx,x*xy+y*yy+z*zy,x*xz+y*yz+z*zz);
    }
    Vec3 localDir(Vec3 v) {
        return new Vec3(v.x*xx+v.y*yx+v.z*zx, v.x*xy+v.y*yy+v.z*zy, v.x*xz+v.y*yz+v.z*zz);
    }
    Vec3 worldDir(double x,double y,double z) {
        return new Vec3(x*xx+y*xy+z*xz, x*yx+y*yy+z*yz, x*zx+y*zy+z*zz);
    }
    double spanX(double x,double y,double z) { return Math.abs(xx)*x+Math.abs(xy)*y+Math.abs(xz)*z; }
    double spanY(double x,double y,double z) { return Math.abs(yx)*x+yy*y+Math.abs(yz)*z; }
    double spanZ(double x,double y,double z) { return Math.abs(zx)*x+Math.abs(zy)*y+Math.abs(zz)*z; }
}
