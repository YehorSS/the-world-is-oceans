package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Continuous wave field shared by every hull. Directions stay fixed in world space;
 * the wind changes each train's energy, never its phase at distant coordinates. */
final class SeaState {
    private static final double STEP=Math.PI/4;
    private static final double TWO_PI=Math.PI*2;
    private record Train(double x,double z,double phase,double amplitude) {
        double at(double px,double pz) { return amplitude*Math.sin(x*px+z*pz-phase); }
    }
    private final Train a,b,c,d;
    final double weather;
    final double energy;
    SeaState(double tick,Sailing.Wind wind,double weather) {
        this.weather=weather;
        energy=(.095+.012*wind.speed()+.49*weather)*(wind.hurricane()?1.35:1.0);
        double direction=wind.to()/45d;
        int sector=(int)direction;
        double blend=direction-sector;
        blend=blend*blend*(3-2*blend);
        // Dispersion of deep water gravity waves, plus two shorter crossing swells.
        a=train(tick,sector*STEP,23,energy*.84*(1-blend));
        b=train(tick,(sector+1)*STEP,23,energy*.84*blend);
        c=train(tick,.94,14,energy*.44);
        d=train(tick,-1.23,9,energy*.21);
    }
    private static Train train(double tick,double dir,double length,double amplitude) {
        double k=TWO_PI/length;
        return new Train(k*Math.sin(dir),-k*Math.cos(dir),Math.sqrt(9.81*k)*tick/20,amplitude);
    }
    double height(double x,double z) {
        return a.at(x,z)+b.at(x,z)+c.at(x,z)+d.at(x,z);
    }
    private static boolean water(Level world,BlockPos pos) { return world.getFluidState(pos).is(FluidTags.WATER); }
    static double damping(Level world,BlockPos top) {
        return !water(world,top.below())?.23:!water(world,top.below(2))?.55:!water(world,top.below(3))?.82:1;
    }
    double surface(Level world,BlockPos top,double x,double z) {
        return top.getY()+world.getFluidState(top).getHeight(world,top)+damping(world,top)*height(x,z);
    }
    // Ordinary displacement saturates at one metre. For a breach we also need the pressure below it.
    double depth(Level world,Vec3 point,boolean pressure) {
        var p=BlockPos.containing(point);
        if(!world.isLoaded(p)) return 0;
        var top=p;
        if(!water(world,top)) {
            if(!world.getBlockState(top).isAir() || !water(world,top.below())) return 0;
            top=top.below();
        } else if(water(world,top.above())) {
            top=top.above();
            if(!pressure && water(world,top.above())) return 1;
            if(pressure) while(top.getY()<p.getY()+12 && water(world,top.above())) top=top.above();
        }
        return Math.max(0,surface(world,top,point.x,point.z)-point.y);
    }
    double resistance(Vec3 at,double radians) {
        double dx=-Math.sin(radians)*2,dz=Math.cos(radians)*2;
        double slope=(height(at.x+dx,at.z+dz)-height(at.x-dx,at.z-dz))*.25;
        return Math.clamp(1-1.6*slope-.12*weather,.48,1.12);
    }
}
