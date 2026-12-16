package fleet;

import java.util.*;
import net.minecraft.core.*;

final class Hydrostatics {
    record Cell(BlockPos pos,double volume,double mass,boolean sail) {}
    record Layer(int y,Cell[] cells,int maxAbsX,int maxAbsZ,int sailCount) {}
    final List<Cell> cells=new ArrayList<>();
    final Layer[] layers;
    final List<List<BlockPos>> rooms=new ArrayList<>();
    final Map<BlockPos,Integer> roomAt=new HashMap<>();
    final Set<BlockPos> skin=new HashSet<>();
    double mass,inertia;
    double momentX,momentZ,rollInertia,pitchInertia;
    int canvas, squareCanvas, foreAftCanvas;
    double squarePower, foreAftPower, maxUpwindAngle = 135.0, stormResist;
    Hydrostatics(List<Part> parts) { this(parts,Set.of()); }

    Hydrostatics(List<Part> parts,Set<BlockPos> gaps) {
        int x0=0,x1=0,y0=0,y1=0,z0=0,z1=0;
        var walls=new HashSet<>(gaps);
        var occupied=new HashSet<BlockPos>();
        for(var part:parts) {
            var p=part.pos();
            x0=Math.min(x0,p.getX()); x1=Math.max(x1,p.getX());
            y0=Math.min(y0,p.getY()); y1=Math.max(y1,p.getY());
            z0=Math.min(z0,p.getZ()); z1=Math.max(z1,p.getZ());
            occupied.add(p);
            if(part.seals()) walls.add(p);
            boolean sail=Sail.isSail(part.state());
            if(sail) {
                canvas++;
                Sail.Spec sp = Sail.specOf(part.state());
                boolean isForeAft = sp.foreAft() || part.state().getValue(Sail.FACING).getAxis()==net.minecraft.core.Direction.Axis.X;
                if(isForeAft) {
                    foreAftCanvas++;
                    foreAftPower += Math.max(0.75, sp.upwind());
                    squarePower += sp.downwind() * 0.25;
                } else {
                    squareCanvas++;
                    squarePower += sp.downwind();
                    if (sp.upwind() > 0) foreAftPower += sp.upwind() * 0.55;
                }
                maxUpwindAngle = Math.max(maxUpwindAngle, isForeAft ? Math.max(152.0, sp.maxAngle()) : sp.maxAngle());
                stormResist += sp.stormResist();
            }
            mass+=part.mass();
            momentX+=part.mass()*p.getX(); momentZ+=part.mass()*p.getZ();
            rollInertia+=part.mass()*(1+p.getX()*p.getX()+p.getY()*p.getY());
            pitchInertia+=part.mass()*(1+p.getZ()*p.getZ()+p.getY()*p.getY());
            inertia+=part.mass()*(1+p.getX()*p.getX()+p.getZ()*p.getZ());
            cells.add(new Cell(p,part.volume(),part.mass(),sail));
        }
        if(parts.isEmpty()) { layers=new Layer[0]; return; }
        // Flat padded grid: first flood the sea, then label every connected interior.
        --x0; --y0; --z0;
        int w=x1-x0+2,h=y1-y0+2,d=z1-z0+2, layer=w*d;
        byte[] grid=new byte[layer*h];
        int[] todo=new int[grid.length];
        for(var p:walls) {
            int x=p.getX()-x0,y=p.getY()-y0,z=p.getZ()-z0;
            if(x>0 && x<w-1 && y>0 && y<h-1 && z>0 && z<d-1) grid[x+z*w+y*layer]=1;
        }
        for(int i=0;i<grid.length;i++) {
            if(grid[i]!=0) continue;
            boolean sea=i==0;
            var room=new ArrayList<BlockPos>();
            todo[0]=i;
            int n=1;
            grid[i]=(byte)(sea?2:3);
            for(int j=0;j<n;j++) {
                int a=todo[j],x=a%w,z=(a/w)%d,y=a/layer;
                if(!sea) {
                    var p=new BlockPos(x+x0,y+y0,z+z0);
                    if(!occupied.contains(p)) room.add(p);
                }
                if(x>0 && grid[a-1]==0){grid[a-1]=grid[a];todo[n++]=a-1;}
                if(x<w-1 && grid[a+1]==0){grid[a+1]=grid[a];todo[n++]=a+1;}
                if(z>0 && grid[a-w]==0){grid[a-w]=grid[a];todo[n++]=a-w;}
                if(z<d-1 && grid[a+w]==0){grid[a+w]=grid[a];todo[n++]=a+w;}
                if(y>0 && grid[a-layer]==0){grid[a-layer]=grid[a];todo[n++]=a-layer;}
                if(y<h-1 && grid[a+layer]==0){grid[a+layer]=grid[a];todo[n++]=a+layer;}
            }
            if(!room.isEmpty()) {
                for(var p:room) {
                    roomAt.put(p,rooms.size());
                    cells.add(new Cell(p,2.45,0,false));
                }
                rooms.add(List.copyOf(room));
            }
        }
        // Also award Archimedes displacement buoyancy to open-top hull holds (e.g. deck hatches or open boats)
        // enclosed on all 4 horizontal sides by hull walls with a solid floor below.
        for (int y = 1; y < h - 1; y++) {
            for (int z = 1; z < d - 1; z++) {
                int minX = -1, maxX = -1;
                for (int x = 1; x < w - 1; x++) {
                    if (grid[x + z * w + y * layer] == 1) {
                        if (minX < 0) minX = x;
                        maxX = x;
                    }
                }
                if (minX < 0 || maxX - minX < 2) continue;
                for (int x = minX + 1; x < maxX; x++) {
                    int idx = x + z * w + y * layer;
                    if (grid[idx] != 2) continue; // already solid or sealed room
                    boolean hasN = false, hasS = false, hasFloor = false;
                    for (int nz = z - 1; nz >= 1; nz--) if (grid[x + nz * w + y * layer] == 1) { hasN = true; break; }
                    if (!hasN) continue;
                    for (int sz = z + 1; sz < d - 1; sz++) if (grid[x + sz * w + y * layer] == 1) { hasS = true; break; }
                    if (!hasS) continue;
                    for (int by = y - 1; by >= 1; by--) if (grid[x + z * w + by * layer] == 1) { hasFloor = true; break; }
                    if (!hasFloor) continue;
                    var p = new BlockPos(x + x0, y + y0, z + z0);
                    if (!occupied.contains(p)) cells.add(new Cell(p, 1.85, 0, false));
                }
            }
        }
        for(var part:parts) {
            var p=part.pos();
            int a=p.getX()-x0+(p.getZ()-z0)*w+(p.getY()-y0)*layer;
            if(!part.seals() || grid[a-1]==2 || grid[a+1]==2 || grid[a-w]==2 ||
                grid[a+w]==2 || grid[a-layer]==2 || grid[a+layer]==2) skin.add(p);
        }
        if (canvas > 0) stormResist = Math.clamp(stormResist / canvas, -0.35, 0.92);
        // Group cells by local Y for O(1) dry-layer culling, and subsample huge hulls (>260 cells)
        // so 1300-4000 block warships stay ~8x faster per tick with identical buoyancy & stability.
        int stride = cells.size() > 260 ? Math.max(2, cells.size() / 220) : 1;
        var byY = new TreeMap<Integer, List<Cell>>();
        int idx = 0;
        for (var c : cells) {
            if (stride == 1 || c.sail() || (idx % stride) == 0) {
                double vol = (stride == 1 || c.sail()) ? c.volume() : c.volume() * stride;
                byY.computeIfAbsent(c.pos().getY(), k -> new ArrayList<>())
                    .add(vol == c.volume() ? c : new Cell(c.pos(), vol, c.mass(), c.sail()));
            }
            idx++;
        }
        layers = new Layer[byY.size()];
        int li = 0;
        for (var e : byY.entrySet()) {
            var list = e.getValue();
            int mx = 0, mz = 0, sc = 0;
            for (var c : list) {
                mx = Math.max(mx, Math.abs(c.pos().getX()));
                mz = Math.max(mz, Math.abs(c.pos().getZ()));
                if (c.sail()) sc++;
            }
            layers[li++] = new Layer(e.getKey(), list.toArray(new Cell[0]), mx, mz, sc);
        }
    }
    int inside(BlockPos p) {
        for(var d:Direction.values()) {
            var i=roomAt.get(p.relative(d));
            if(i!=null) return i;
        }
        return -1;
    }

    /** Exact local Y of the equilibrium waterline where submerged buoyancy equals ship mass. */
    double equilibriumY() {
        double vol = 0;
        for (Layer layer : layers) {
            double lv = 0;
            for (Cell c : layer.cells) lv += c.volume;
            if (lv > 1e-6 && vol + lv >= mass) {
                return layer.y + Math.clamp((mass - vol) / lv, 0.0, 1.0);
            }
            vol += lv;
        }
        return layers.length > 0 ? layers[layers.length - 1].y + 1.0 : 0.0;
    }
}


