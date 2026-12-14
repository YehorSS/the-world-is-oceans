package fleet;

import java.util.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

/** Only crest geometry is added above actual surface water. No chunk meshes or fluid blocks are replaced. */
final class SeaVisuals {
    private static final Map<Ship,SeaVisuals> patches=new WeakHashMap<>();
    private final int radius,side;
    private final double[] damping;
    private final Vec3[] grid;
    private int x0,y0,z0,color;
    private long refreshed=Long.MIN_VALUE;
    private boolean valid;
    private SeaVisuals(Ship ship) {
        radius=ship.voyage>=0 ? 10 : Math.clamp((int)ship.layout.radius+8,12,18);
        side=2*radius+1;
        damping=new double[side*side];
        grid=new Vec3[side*side];
    }
    private void update(Ship ship,ClientLevel world) {
        var p=ship.blockPosition();
        x0=p.getX()-radius;
        z0=p.getZ()-radius;
        refreshed=world.getGameTime();
        valid=false;
        for(int i=1;i>=ship.layout.bottom-2;i--) {
            var top=p.above(i);
            if(!world.getFluidState(top).is(FluidTags.WATER)) continue;
            if(!world.getBlockState(top.above()).isAir()) return;
            y0=top.getY();
            color=BiomeColors.getAverageWaterColor(world,top);
            valid=true;
            break;
        }
        if(!valid) return;
        var q=new BlockPos.MutableBlockPos();
        for(int z=0;z<side;z+=2) for(int x=0;x<side;x+=2) {
            q.set(x0+x,y0,z0+z);
            var fluid=world.getFluidState(q);
            damping[z*side+x]=fluid.is(FluidTags.WATER) && fluid.isSource() && world.getBlockState(q.above()).isAir()
                ?SeaState.damping(world,q):0;
        }
    }
    static void extract(Ship ship,float delta,List<DeckVisuals.Quad> out) {
        long t0 = PerfDebug.start();
        var cam=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().position();
        double distSq=ship.position().distanceToSqr(cam);
        if(distSq>56*56) return;
        int before = out.size();
        var patch=patches.computeIfAbsent(ship,SeaVisuals::new);
        var world=(ClientLevel)ship.level();
        if(patch.refreshed==Long.MIN_VALUE || world.getGameTime()-patch.refreshed>=24 ||
                Math.abs(ship.getX()-patch.x0-patch.radius)>5 || Math.abs(ship.getZ()-patch.z0-patch.radius)>5)
            patch.update(ship,world);
        if(patch.valid) patch.draw(ship,world,delta,out,2);
        PerfDebug.seaVisuals(t0, out.size() - before);
    }
    private void draw(Ship ship,ClientLevel world,float delta,List<DeckVisuals.Quad> out,int step) {
        var sea=new SeaState(world.getGameTime()-1+delta,ship.wind(),ship.weather());
        Vec3 at=ship.getPosition(delta);
        double base=y0+8d/9-at.y;
        double yaw=Math.toRadians(ship.getYRot(delta)),c=Math.cos(yaw),s=Math.sin(yaw);
        double speed=Math.min(1,Math.hypot(ship.getX()-ship.xOld,ship.getZ()-ship.zOld)*3.2);
        double time=(world.getGameTime()+delta)*.15;
        for(int z=0;z<side;z+=step) for(int x=0;x<side;x+=step) {
            int idx=z*side+x;
            if(damping[idx]==0) { grid[idx]=null; continue; }
            double wx=x0+x+.5,wz=z0+z+.5;
            double dx=wx-at.x,dz=wz-at.z;
            double fade=Math.clamp((radius-2-Math.sqrt(dx*dx+dz*dz))/5,0,1);
            if(fade==0) { grid[idx]=null; continue; }
            double wave=sea.height(wx,wz)*damping[idx]*fade;
            double u=dx*c+dz*s,v=dz*c-dx*s;
            double wake=0;
            if(speed>.04 && v<ship.layout.bow && v>ship.layout.stern-10) {
                double aft=ship.layout.bow-v;
                double edge=Math.abs(Math.abs(u)-Math.min(ship.layout.beam+.75,aft*.72)-aft*.19);
                wake=Math.max(0,1-edge*.9)*Math.min(1,(v-ship.layout.stern+10)/6)*speed*fade;
            }
            double height=wave+wake*.15;
            var a=grid[idx]=new Vec3(u,base+height,v);
            if(x<step || z<step) continue;
            var b=grid[idx-step]; var d=grid[idx-side*step]; var e=grid[idx-side*step-step];
            if(b==null || d==null || e==null || Math.max(Math.max(a.y,b.y),Math.max(d.y,e.y))<base+.018) continue;
            double slope=(a.y-e.y)*2;
            int shade=(int)Math.clamp((height/sea.energy)*42+slope*30,0,58);
            int blue=0x5c000000 | (Math.min(255,((color>>16)&255)+shade)<<16) |
                (Math.min(255,((color>>8)&255)+shade+36)<<8) | Math.min(255,(color&255)+32);
            out.add(new DeckVisuals.Quad(e,b,a,d,blue));
            double foam=Math.max(wake,(height-.24)/.45);
            if(foam>.32 && height>.01) {
                double r=.13+Math.min(1,foam)*.32;
                double t=.4+.2*Math.sin(wx*3.2+wz*1.7-time);
                var from=a.lerp(b,t).add(0,.012,0);
                var to=a.lerp(b,t+r*.72).add(0,.012,0);
                var inset=d.subtract(a).scale(.12);
                out.add(new DeckVisuals.Quad(from,to,to.add(inset),from.add(inset),0xb5cffaff));
            }
        }
    }
}
