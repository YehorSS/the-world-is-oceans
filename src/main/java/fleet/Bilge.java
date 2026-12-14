package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.ToDoubleFunction;

/** Communicating cells within each sealed compartment share one horizontal free surface. */
final class Bilge {
    final Hydrostatics hydro;
    final double capacity;
    final boolean pump;
    final int keel;
    final List<List<BlockPos>> tanks;
    final double[] amounts;
    final Map<BlockPos,Double> wet=new HashMap<>();
    final LinkedHashSet<BlockPos> holes=new LinkedHashSet<>();
    BlockPos breach;
    double water,momentX,momentZ;
    int charge,cooldown,impactDelay;
    private double lastWater=-1;
    private float lastRoll,lastPitch;
    private double[] previous;

    Bilge(List<Part> parts,Hydrostatics hydro) {
        this.hydro=hydro;
        pump=parts.stream().anyMatch(p->p.state().is(Fleet.pump));
        keel=parts.stream().mapToInt(p->p.pos().getY()).min().orElse(0);
        if(hydro.rooms.isEmpty()) {
            var deck=parts.stream().filter(p->p.pos().getY()==keel && p.volume()>=.5)
                .map(p->p.pos().above()).distinct().toList();
            tanks=List.of(deck.isEmpty()?List.of(BlockPos.ZERO):deck);
            capacity=Math.max(1,deck.size()*.65);
        } else {
            tanks=hydro.rooms;
            capacity=hydro.roomAt.size();
        }
        amounts=new double[tanks.size()];
        previous=new double[amounts.length];
    }
    int tank(BlockPos p) {
        int exact=hydro.inside(p);
        if(exact>=0 || tanks.size()==1) return Math.max(0,exact);
        return hydro.roomAt.entrySet().stream().min(Comparator.comparingDouble(e->e.getKey().distSqr(p)))
            .orElseThrow().getValue();
    }
    int fullest() {
        int best=0;
        for(int i=1;i<amounts.length;i++) if(amounts[i]>amounts[best]) best=i;
        return best;
    }
    double limit(int i) { return hydro.rooms.isEmpty()?capacity:tanks.get(i).size(); }
    void puncture(BlockPos p) {
        holes.add(p);
        breach=holes.getFirst();
    }
    void repair(BlockPos p) {
        holes.remove(p);
        breach=holes.isEmpty()?null:holes.getFirst();
    }
    boolean impact(Part hit,Vec3 velocity) {
        if(impactDelay>0 || holes.contains(hit.pos()) || velocity.horizontalDistance()<.16 ||
            !(hit.state().is(BlockTags.PLANKS) || hit.state().is(BlockTags.LOGS)
                || hit.state().is(BlockTags.WOODEN_STAIRS) || hit.state().is(BlockTags.WOODEN_SLABS))) return false;
        puncture(hit.pos());
        impactDelay=40;
        return true;
    }
    void bail(int index,double volume) {
        if(index<0 || index>=amounts.length || amounts[index]<=0) index=fullest();
        amounts[index]=Math.max(0,amounts[index]-volume);
        water=Arrays.stream(amounts).sum();
    }
    void tick(ToDoubleFunction<BlockPos> pressure,float roll,float pitch) {
        if(impactDelay>0) impactDelay--;
        if(cooldown>0) cooldown--;
        for(var p:holes) {
            double depth=pressure.applyAsDouble(p)-.08;
            if(depth<=0) continue;
            int id=tank(p);
            // Water in the cell on the inside reduces the head at the hole.
            double inside=0;
            for(var side:net.minecraft.core.Direction.values())
                inside=Math.max(inside,wet.getOrDefault(p.relative(side),0d));
            double rate=.032*Math.sqrt(Math.clamp(depth-inside,0,4));
            amounts[id]=Math.min(limit(id),amounts[id]+rate);
        }
        water=Arrays.stream(amounts).sum();
        if(pump && charge>0 && water>0) {
            bail(fullest(),.065);
            charge--;
        }
        surface(roll,pitch);
    }

    private static double floor(BlockPos p,float roll,float pitch) {
        return p.getY()*Math.sqrt(1-roll*roll-pitch*pitch)+p.getX()*roll+p.getZ()*pitch;
    }
    void surface(float roll,float pitch) {
        if(lastWater==water && (water==0 || Math.abs(roll-lastRoll)+Math.abs(pitch-lastPitch)<.00025)
                && Arrays.equals(amounts,previous)) return;
        lastWater=water; lastRoll=roll; lastPitch=pitch;
        System.arraycopy(amounts,0,previous,0,amounts.length);
        wet.clear(); momentX=0; momentZ=0;
        for(int i=0;i<amounts.length;i++) {
            if(amounts[i]<=0) continue;
            var cells=tanks.get(i);
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            for(var p:cells) {
                double y=floor(p,roll,pitch);
                lo=Math.min(lo,y); hi=Math.max(hi,y+1);
            }
            for(int step=0;step<24;step++) {
                double middle=(lo+hi)/2,volume=0;
                for(var p:cells) volume+=Math.clamp(middle-floor(p,roll,pitch),0,1);
                if(volume<amounts[i]) lo=middle;
                else hi=middle;
            }
            for(var p:cells) {
                double amount=Math.clamp(hi-floor(p,roll,pitch),0,1);
                if(amount<.000001) continue;
                wet.put(p,amount);
                momentX+=amount*p.getX(); momentZ+=amount*p.getZ();
            }
        }
    }

    void transfer(Bilge old,Set<BlockPos> removedWalls) {
        if(old==null) return;
        charge=pump?old.charge:0;
        impactDelay=old.impactDelay; cooldown=old.cooldown;
        for(var p:old.holes) if(!removedWalls.contains(p)) puncture(p);
        // Keep the water at its local coordinates if a partition was inserted or removed.
        for(var e:old.wet.entrySet()) {
            Integer id=hydro.roomAt.get(e.getKey());
            if(id!=null) amounts[id]+=e.getValue();
        }
        double left=Math.max(0,old.water-Arrays.stream(amounts).sum());
        for(int i=0;i<amounts.length && left>0;i++) {
            double add=Math.min(left,limit(i)-amounts[i]);
            amounts[i]+=add; left-=add;
        }
        water=Arrays.stream(amounts).sum();
    }

    CompoundTag snapshot() {
        var tag=new CompoundTag();
        tag.putIntArray("holes",holes.stream().mapToInt(HullData::pack).toArray());
        tag.putIntArray("levels",Arrays.stream(amounts).mapToInt(v->(int)Math.ceil(v*1000)).toArray());
        return tag;
    }
    void sync(CompoundTag tag) {
        holes.clear(); breach=null;
        for(int hole:tag.getIntArray("holes").orElse(new int[0])) puncture(HullData.unpack(hole));
        int[] levels=tag.getIntArray("levels").orElse(new int[0]);
        for(int i=0;i<amounts.length;i++) amounts[i]=i<levels.length?levels[i]/1000d:0;
        water=Arrays.stream(amounts).sum();
    }
    void save(ValueOutput out) {
        out.store("Leaks",BlockPos.CODEC.listOf(),List.copyOf(holes));
        out.store("Compartments",com.mojang.serialization.Codec.DOUBLE.listOf(),Arrays.stream(amounts).boxed().toList());
        out.putInt("PumpCharge",charge);
    }
    void load(ValueInput in) {
        in.read("Leaks",BlockPos.CODEC.listOf()).ifPresent(list->list.forEach(this::puncture));
        in.read("Breach",BlockPos.CODEC).ifPresent(this::puncture);
        var saved=in.read("Compartments",com.mojang.serialization.Codec.DOUBLE.listOf())
            .orElse(List.of(in.getDoubleOr("BilgeWater",0)));
        for(int i=0;i<Math.min(amounts.length,saved.size());i++) amounts[i]=Math.clamp(saved.get(i),0,limit(i));
        water=Arrays.stream(amounts).sum();
        charge=pump?Math.clamp(in.getIntOr("PumpCharge",0),0,1200):0;
        surface(0,0);
    }
}
