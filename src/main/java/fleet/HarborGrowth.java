package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.ChunkPos;

final class HarborGrowth {
    static boolean welcome(ServerLevel world,BlockPos desk,Economy.City city) {
        int tier=city.stage+1;
        int before=city.crewMask;
        if(before==HarborNpc.Job.roster(tier) || !world.getBlockState(desk.above(3)).is(Blocks.WHITE_WOOL))
            return false;
        for(var job:HarborNpc.Job.ALL) {
            if(job.tier>tier || (before&job.bit())!=0) continue;
            var station=desk.offset(job.dx,0,job.dz);
            if(job==HarborNpc.Job.KEEPER && tier>=4 && city.expansion==0)
                station=desk.offset(19,0,3+tier*2);
            // A pier can straddle the simulation boundary. Let the server load the
            // existing entities before checking for, or creating, its employee.
            if(!world.areEntitiesActuallyLoadedAndTicking(ChunkPos.containing(station))) continue;
            var present=world.getEntitiesOfClass(HarborNpc.class,new net.minecraft.world.phys.AABB(desk).inflate(32),
                npc->npc.serves(desk) && !npc.isOfficeWorker() && npc.job()==job);
            if(!present.isEmpty()) { city.crewMask|=job.bit(); continue; }
            // Older docks and expanded towns can have a different footprint.
            if(!HarborNpc.clear(world,station)) {
                station=null;
                for(var nearby:BlockPos.spiralAround(desk.south(),8,Direction.EAST,Direction.SOUTH)) {
                    if(world.areEntitiesActuallyLoadedAndTicking(ChunkPos.containing(nearby)) && HarborNpc.clear(world,nearby) &&
                        world.getEntitiesOfClass(LivingEntity.class,new net.minecraft.world.phys.AABB(nearby).inflate(.3)).isEmpty()) {
                        station=nearby.immutable();
                        break;
                    }
                }
                if(station==null) continue;
            }
            var npc=new HarborNpc(Fleet.harborNpc,world);
            int variant=new SplittableRandom(world.getSeed() ^ desk.asLong() ^ job.ordinal()).nextInt(2);
            npc.assign(desk,station,job.ordinal()*2+variant);
            npc.snapTo(station,job.dx>0?60:job.dx<0?-60:0,0);
            if(world.addFreshEntity(npc)) city.crewMask|=job.bit();
        }
        return before!=city.crewMask;
    }

    /** Spawn physical office clerks at dedicated workstations around the port desk for hired office staff. */
    static int spawnOfficeStaff(ServerLevel world, BlockPos desk, Economy.City city) {
        int totalStaff = 0;
        for (var office : city.offices.values()) totalStaff += office.staff;
        int desired = Math.min(3, totalStaff);
        if (desired <= 0) return 0;
        int[][] offsets = {{-2, -1}, {2, -1}, {0, -3}};
        var existing = world.getEntitiesOfClass(HarborNpc.class, new net.minecraft.world.phys.AABB(desk).inflate(24),
            npc -> npc.serves(desk) && npc.isOfficeWorker());
        Set<Integer> occupied = new HashSet<>();
        for (var npc : existing) occupied.add(npc.officeSlot());
        int spawned = 0;
        for (int slot = 0; slot < desired; slot++) {
            if (occupied.contains(slot)) continue;
            BlockPos station = desk.offset(offsets[slot][0], 0, offsets[slot][1]);
            if (!HarborNpc.clear(world, station)) {
                station = null;
                for (var nearby : BlockPos.spiralAround(desk.north(), 6, Direction.EAST, Direction.SOUTH)) {
                    if (HarborNpc.clear(world, nearby) &&
                        world.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(nearby).inflate(.3)).isEmpty()) {
                        station = nearby.immutable();
                        break;
                    }
                }
                if (station == null) continue;
            }
            // Place a workstation barrel next to the office clerk if space is free
            BlockPos workbench = station.north();
            if (world.getBlockState(workbench).isAir() && world.getBlockState(workbench.below()).isSolidRender()) {
                world.setBlock(workbench, Blocks.LECTERN.defaultBlockState(), 2);
            }
            var npc = new HarborNpc(Fleet.harborNpc, world);
            int jobOrd = slot == 0 ? HarborNpc.Job.CLERK.ordinal()
                : (slot == 1 ? HarborNpc.Job.BROKER.ordinal() : HarborNpc.Job.MERCHANT.ordinal());
            npc.assignOffice(desk, station, jobOrd * 2 + (slot & 1), slot);
            npc.snapTo(station, 0, 0);
            if (world.addFreshEntity(npc)) spawned++;
        }
        return spawned;
    }

    /** Expand 2x Grand Shipyards (3 wings) and 5x Imperial Megadocks (8 wings) smoothly across loaded chunks. */
    static boolean expandScale(ServerLevel world, BlockPos desk, Economy.City city) {
        if (Math.abs(desk.getY() - (world.getSeaLevel() + 1)) > 2) return false;
        BlockPos origin = desk.offset(0, -1, 2);
        int scale = HarborFeature.scaleFor(world.getSeed(), origin);
        if (scale <= 1) return false;
        return expandScale(world, desk, city, scale, HarborFeature.styleFor(origin));
    }

    static boolean expandScale(ServerLevel world, BlockPos desk, Economy.City city, int scale, int styleId) {
        int wingCount = scale >= 5 ? HarborPlan.WING_OFFSETS.length : (scale >= 2 ? 3 : 0);
        if (wingCount == 0) return false;
        int fullMask = (1 << wingCount) - 1;
        if ((city.wingMask & fullMask) == fullMask) return false;
        BlockPos origin = desk.offset(0, -1, 2);
        for (int i = 0; i < wingCount; i++) {
            int bit = 1 << i;
            if ((city.wingMask & bit) != 0) continue;
            int[] off = HarborPlan.WING_OFFSETS[i];
            BlockPos wingOrigin = origin.offset(off[0], 0, off[1]);
            // Skip until chunks around the wing are loaded; if land permanently blocks it, mark attempted once loaded
            if (!world.isLoaded(wingOrigin)) continue;
            boolean placed = HarborPlan.wing(i, styleId).placeWing(world, wingOrigin);
            if (placed) {
                city.wingMask |= bit;
                if (i == 2 && city.north < 48) city.north = 48;
                if (i == 7 && city.north < 80) city.north = 80;
                return true;
            }
            // If all wing chunks are loaded and terrain blocked placement, mark skipped so we don't retry forever
            if (world.isLoaded(wingOrigin.offset(-14, 0, -14)) && world.isLoaded(wingOrigin.offset(14, 0, 14))) {
                city.wingMask |= bit;
                return true;
            }
        }
        return false;
    }

    static boolean extend(ServerLevel world, BlockPos desk, Economy.City city) {
        var edge=desk.offset(0,-1,2-city.north);
        int stage=city.stage+1;
        var site=new net.minecraft.world.phys.AABB(edge.offset(0,0,-7)).inflate(14,12,8);
        if(!world.getEntitiesOfClass(Ship.class,site).isEmpty()) return false;
        if(!HarborPlan.district(stage).place(world,edge,true)) return false;
        city.north+=14;
        city.expansion++;
        return true;
    }
}
