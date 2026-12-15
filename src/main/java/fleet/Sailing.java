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
        boolean headwind(double heading, double maxUpwindAngle) {
            return Math.abs(relative(heading)) >= maxUpwindAngle;
        }
        boolean headwind(double heading, boolean hasForeAft) {
            return Math.abs(relative(heading)) >= (hasForeAft ? 152 : 135);
        }
        boolean hurricane() { return tenths>=145; }
        int bestYard(double heading) {
            return headwind(heading)?0:(int)Math.round(relative(heading)/30)*15;
        }
        /**
         * Optimal leeward boom angle for fore-and-aft sails (opposite of square sails!):
         * Wide out (+-86 deg) when running downwind, ~43 deg on beam reach, sheeted tight (+-12..19 deg) close-hauled.
         */
        float bestForeAftBoom(double heading) {
            double rel = relative(heading);
            double abs = Math.abs(rel);
            if (abs >= 160) return 0f;
            double sign = rel >= 0 ? 1.0 : -1.0;
            return (float) (sign * Math.clamp(86.0 - abs * 0.48, 8.0, 86.0));
        }
        int tack(int sign) { return Math.floorMod(to+sign*120,360); }

        // Square sails (across the hull): best downwind & broad reach, dead above 135 deg off wind.
        double drive(double heading,int yard) {
            double diff=relative(heading);
            if(Math.abs(diff)>=135 || Math.abs(diff-yard)>=90) return 0;
            return Math.cos(Math.toRadians(diff-yard))*Math.cos(Math.toRadians(yard))
                *Math.min(1,(135-Math.abs(diff))/15);
        }

        // Fore-and-aft sails (along the hull): airfoil lift excels on beam reach (60..125 deg)
        // and points much closer to the wind (up to 152 deg, ~28 deg off headwind), weaker dead downwind.
        double foreAftDrive(double heading, int yard) {
            return foreAftDrive(heading, yard, 152.0);
        }

        double foreAftDrive(double heading, int yard, double maxAngle) {
            double absDiff = Math.abs(relative(heading));
            double limit = Math.clamp(maxAngle, 135.0, 162.0);
            if (absDiff >= limit) return 0;
            double base;
            if (absDiff < 30) base = 0.45 + 0.35 * (absDiff / 30.0);
            else if (absDiff <= 120) base = 0.80 + 0.25 * Math.sin(Math.toRadians((absDiff - 30) * 2.0));
            else base = 0.80 * ((limit - absDiff) / Math.max(15.0, limit - 120.0));
            double trimBonus = 0.72 + 0.28 * Math.cos(Math.toRadians(yard * 0.5));
            return Math.clamp(base * trimBonus, 0.0, 1.08);
        }

        // Terminal speed from exposed area per tonne (square-only legacy overload).
        double speedPerTick(double heading,int yard,double area,double mass) {
            return speedPerTick(heading, yard, area, 0, 135.0, mass);
        }

        double speedPerTick(double heading,int yard,double squareArea,double foreAftArea,double mass) {
            return speedPerTick(heading, yard, squareArea, foreAftArea, foreAftArea > 0 ? 152.0 : 135.0, mass);
        }

        // Combined rig terminal speed: square sails + fore-and-aft sails sum their aerodynamic thrust.
        double speedPerTick(double heading,int yard,double squareArea,double foreAftArea,double maxUpwind,double mass) {
            double totalArea = squareArea + foreAftArea;
            if(totalArea<=0 || tenths<=0 || mass<=0) return 0;
            double sqEff = squareArea * Math.pow(drive(heading, yard), .75);
            double faEff = foreAftArea * Math.pow(foreAftDrive(heading, yard, maxUpwind), .75);
            double effectiveDrive = (sqEff + faEff) / totalArea;
            if (effectiveDrive <= 0) return 0;
            double caught = speed() * Math.sqrt(totalArea / (totalArea + .42 * mass)) * effectiveDrive;
            return LIMIT * Math.tanh(caught / (20 * LIMIT));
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
