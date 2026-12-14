package fleet;

/** Gameplay units: a block is one metre, a tick is 1/20 s, a full block of water weighs one tonne. */
final class Sailing {
    static final double KNOTS=20*1.94384;
    private static final double LIMIT=.78;
    private Sailing() {}

    // Bearings increase clockwise from north. This is where the air is going.
    record Wind(int to,int tenths) {
        double speed() { return tenths/10d; }
        int packed() { return tenths<<9 | to; }
        static Wind unpack(int packed) { return new Wind(packed&511,packed>>>9); }
        double relative(double heading) {
            double diff=(to-heading)%360;
            return diff>180?diff-360:diff< -180?diff+360:diff;
        }
        boolean headwind(double heading) { return Math.abs(relative(heading))>=135; }
        boolean hurricane() { return tenths>=145; }
        int bestYard(double heading) {
            return headwind(heading)?0:(int)Math.round(relative(heading)/30)*15;
        }
        int tack(int sign) { return Math.floorMod(to+sign*120,360); }

        // Wind projected onto the cloth and then onto the keel. Fade out at the edge of the no-go sector.
        double drive(double heading,int yard) {
            double diff=relative(heading);
            if(Math.abs(diff)>=135 || Math.abs(diff-yard)>=90) return 0;
            return Math.cos(Math.toRadians(diff-yard))*Math.cos(Math.toRadians(yard))
                *Math.min(1,(135-Math.abs(diff))/15);
        }

        // Terminal speed from exposed area per tonne, with diminishing returns for very large rigs.
        double speedPerTick(double heading,int yard,double area,double mass) {
            if(area<=0 || tenths<=0 || mass<=0) return 0;
            double caught=speed()*Math.sqrt(area/(area+.42*mass))*Math.pow(drive(heading,yard),.75);
            return LIMIT*Math.tanh(caught/(20*LIMIT));
        }
    }

    static Wind sample(long ticks,double weather) {
        double seconds=ticks/20d;
        double direction=180+.36*seconds+27*Math.sin(seconds/88)+5*Math.sin(seconds/14)
                +weather*11*Math.sin(seconds/7);
        double speed=8+2.7*Math.sin(seconds/51)+1.4*Math.sin(seconds/12)+.65*Math.sin(seconds/2.5)
                +weather*(5.5+2.2*Math.sin(seconds/4));
        if(weather>=0.85) speed+=2.5+1.4*Math.sin(seconds/6);
        return new Wind(Math.floorMod((int)Math.round(direction),360),(int)Math.round(speed*10));
    }

    /** Large-scale divergence-free ocean gyre currents (blocks/tick). */
    static net.minecraft.world.phys.Vec3 current(double x,double z) {
        double s=1d/420d;
        double sx=x*s, sz=z*s;
        double vx=Math.cos(sz)*Math.sin(sx)*.048 + Math.cos(sz*1.9+1.1)*.018;
        double vz=-Math.sin(sz)*Math.cos(sx)*.048 + Math.sin(sx*1.7-.7)*.018;
        return new net.minecraft.world.phys.Vec3(vx,0,vz);
    }

    static double response(double mass,int crew) {
        return (1+.075*Math.clamp(crew,0,3))/(6+2.8*Math.sqrt(mass));
    }
}
