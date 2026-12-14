package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import java.util.*;

import static net.minecraft.world.level.block.Blocks.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;
import static net.minecraft.core.Direction.NORTH;
import static net.minecraft.core.Direction.SOUTH;
import static net.minecraft.core.Direction.EAST;
import static net.minecraft.core.Direction.WEST;
import static net.minecraft.core.Direction.UP;

/** Local coordinates: the quay faces south. All pieces share the same floor datum. */
final class HarborPlan {
    final Map<BlockPos,BlockState> blocks = new LinkedHashMap<>();
    private static final Block BEAM = STRIPPED_DARK_OAK_LOG;
    private static final Block[] ROOF = {BRICK_STAIRS, DARK_OAK_STAIRS, WAXED_OXIDIZED_CUT_COPPER_STAIRS,
            DEEPSLATE_TILE_STAIRS, MUD_BRICK_STAIRS};
    private static final Block[] RIDGE = {BRICKS, DARK_OAK_PLANKS, WAXED_OXIDIZED_CUT_COPPER,
            DEEPSLATE_TILES, MUD_BRICKS};
    private static final Block[] PLASTER = {WHITE_TERRACOTTA, YELLOW_TERRACOTTA, CALCITE, TERRACOTTA, SMOOTH_SANDSTONE};
    private static final Block[] BENCH = {CRAFTING_TABLE, CARTOGRAPHY_TABLE, FLETCHING_TABLE, SMITHING_TABLE, LOOM};
    private static final Block[] BLOOMS = {POTTED_POPPY, POTTED_DANDELION, POTTED_AZURE_BLUET, POTTED_RED_TULIP};
    private final int palette;

    private HarborPlan(int palette) { this.palette=palette; }

    private void put(int x,int y,int z,BlockState state) { blocks.put(new BlockPos(x,y,z),state); }
    private void put(int x,int y,int z,Block block) { put(x,y,z,block.defaultBlockState()); }
    private BlockState facing(Block block, Direction dir) {
        BlockState state=block.defaultBlockState();
        return state.hasProperty(HORIZONTAL_FACING) ? state.setValue(HORIZONTAL_FACING,dir) : state.setValue(FACING,dir);
    }
    private void beam(int x,int y,int z,int length,boolean alongX) {
        var state=BEAM.defaultBlockState().setValue(AXIS,alongX?Direction.Axis.X:Direction.Axis.Z);
        for(int i=0;i<length;i++) put(x+(alongX?i:0),y,z+(alongX?0:i),state);
    }
    private void column(int x,int lo,int hi,int z,Block block) {
        for(int y=lo;y<=hi;y++) put(x,y,z,block);
    }
    private void floor(int x1,int x2,int z1,int z2,int y,Block block) {
        for(int x=x1;x<=x2;x++) for(int z=z1;z<=z2;z++) put(x,y,z,block);
    }
    private void lantern(int x,int y,int z) { put(x,y,z,LANTERN.defaultBlockState().setValue(HANGING,true)); }
    private void lamp(int x,int z) {
        put(x,1,z,STONE_BRICK_WALL);
        column(x,2,3,z,DARK_OAK_FENCE);
        put(x,4,z,LANTERN);
    }
    private void cargo(int x,int z) {
        put(x,1,z,facing(BARREL,SOUTH));
        put(x+1,1,z,facing(BARREL,UP));
        put(x,2,z,facing(BARREL,EAST));
        put(x+1,2,z,LANTERN);
    }
    private void flag(int x,int y,int z,int sign,Block color) {
        column(x,y,y+6,z,DARK_OAK_FENCE);
        for(int i=1;i<=4;i++) {
            put(x+sign*i,y+5,z,color);
            if(i<4) put(x+sign*i,y+4,z,i==2?YELLOW_WOOL:color);
            if(i<=2) put(x+sign*i,y+3,z,color);
        }
        put(x,y+7,z,LIGHTNING_ROD);
    }

    private void quay(int x1,int x2,int z1,int z2,boolean stone) {
        for(int x=x1;x<=x2;x++) for(int z=z1;z<=z2;z++) {
            boolean edge=x==x1 || x==x2 || z==z1 || z==z2;
            boolean post=(x==x1 || x==x2 || x%5==0) && (z==z1 || z==z2 || z%5==0);
            int stain=Math.floorMod(x*31+z*13+x*z,19);
            if(post) column(x,-5,0,z,stone?STONE_BRICKS:DARK_OAK_LOG);
            if(edge) put(x,-1,z,stone?MOSSY_STONE_BRICKS:DARK_OAK_PLANKS);
            if(stone) put(x,0,z,edge?POLISHED_ANDESITE:stain<2?ANDESITE:stain==4?CRACKED_STONE_BRICKS:STONE_BRICKS);
            else if(post) put(x,0,z,DARK_OAK_LOG);
            else if(edge || z%5==0) put(x,0,z,STRIPPED_SPRUCE_LOG.defaultBlockState()
                    .setValue(AXIS,x==x1 || x==x2?Direction.Axis.Z:Direction.Axis.X));
            else put(x,0,z,stain<3?OAK_PLANKS:SPRUCE_PLANKS);
        }
    }

    private void awning(int cx,int z,int span,Block color) {
        for(int x=-span;x<=span;x++) {
            Block cloth=x%2==0?WHITE_WOOL:color;
            Block carpet=x%2==0?WHITE_CARPET:color==RED_WOOL?RED_CARPET:CYAN_CARPET;
            for(int dz=-1;dz<=1;dz++) put(cx+x,4,z+dz,cloth);
            put(cx+x,5,z,carpet);
            put(cx+x,3,z+2,cloth);
            if(x%2==0) put(cx+x,4,z+2,carpet);
        }
        for(int s:new int[]{-1,1}) {
            column(cx+s*span,1,3,z-1,DARK_OAK_FENCE);
            column(cx+s*span,1,3,z+1,DARK_OAK_FENCE);
            lantern(cx+s*(span-1),3,z+1);
        }
    }

    private void office(int tier) {
        awning(0,-2,3,CYAN_WOOL);
        put(0,4,0,STRIPPED_DARK_OAK_LOG.defaultBlockState().setValue(AXIS,Direction.Axis.Z));
        put(0,3,0,facing(Fleet.harborSign,SOUTH));
        for(int side:new int[]{-1,1}) {
            put(side,1,-2,SPRUCE_PLANKS);
            put(side*2,1,-2,facing(BARREL,SOUTH));
            put(side*2,2,-2,side>0?POTTED_AZURE_BLUET:FLOWER_POT);
            put(side,1,-4,BOOKSHELF);
            put(side,2,-4,side>0?LANTERN:BOOKSHELF);
        }
        put(0,1,-4,facing(LECTERN,SOUTH));
        put(0,1,-2,Fleet.port.defaultBlockState().setValue(Port.SIZE,tier));
        put(0,1,-1,RED_CARPET);
        for(int x=-2;x<=2;x++) put(x,0,1,SMOOTH_SANDSTONE);
    }

    // Seven-block timber frame with a walk-in ground floor, loft, shutters and a pitched roof.
    private void house(int cx,int cz,int style,int floors) {
        int eave=4*floors;
        int finish=(style+palette)%ROOF.length;
        Block plaster=PLASTER[finish];
        for(int f=0;f<floors;f++) {
            int base=f*4;
            if(f>0) floor(cx-2,cx+2,cz-2,cz+2,base,SPRUCE_PLANKS);
            for(int side:new int[]{-1,1}) {
                int wallX=cx+side*3,wallZ=cz+side*3;
                beam(cx-3,base+4,wallZ,7,true);
                beam(wallX,base+4,cz-3,7,false);
                for(int i=-3;i<=3;i++) {
                    boolean stud=Math.abs(i)==3 || Math.abs(i)==1;
                    for(int h=1;h<=3;h++) {
                        boolean pane=h==2 && !stud;
                        var material=stud?BEAM:pane?LIGHT_BLUE_STAINED_GLASS:h==1 && f==0?STONE_BRICKS:plaster;
                        put(cx+i,base+h,wallZ,material);
                        put(wallX,base+h,cz+i,material);
                    }
                }
                int window=cx+side*2;
                put(window,base+1,cz+4,SPRUCE_SLAB.defaultBlockState().setValue(SLAB_TYPE,SlabType.TOP));
                put(window,base+2,cz+4,BLOOMS[(style+f+(side+1)/2)%4]);
                put(window,base+3,cz+4,facing(DARK_OAK_STAIRS,NORTH).setValue(HALF,Half.TOP));
                put(cx+side,base+3,cz+3,facing(SPRUCE_TRAPDOOR,SOUTH).setValue(OPEN,true));
                for(int dz:new int[]{-2,0,2}) {
                    put(wallX+side,base+1,cz+dz,facing(DARK_OAK_TRAPDOOR,side<0?WEST:EAST)
                            .setValue(HALF,Half.TOP));
                }
                if(f>0) {
                    put(cx+side,base+1,cz+4,DARK_OAK_FENCE);
                    put(cx+side,base+2,cz+4,LANTERN);
                }
            }
            put(cx-2,base+1,cz-2,f==0?BENCH[style]:BOOKSHELF);
            put(cx-2,base+2,cz-2,LANTERN);
            put(cx-1,base+1,cz-2,facing(BARREL,SOUTH));
            put(cx-2,base+1,cz,SPRUCE_FENCE);
            put(cx-2,base+2,cz,SPRUCE_PRESSURE_PLATE);
            put(cx-2,base+1,cz+1,facing(SPRUCE_STAIRS,SOUTH));
            put(cx+2,base+1,cz+1,f==0?FURNACE:BOOKSHELF);
            put(cx+2,base+2,cz+1,f==0?FLOWER_POT:BLOOMS[finish%4]);
            if(f==floors-1) beam(cx-2,eave,cz+1,5,true);
            lantern(cx,base+3,cz+1);
            if(f>0) {
                put(cx,base+1,cz-1,facing(RED_BED,NORTH).setValue(BED_PART,BedPart.FOOT));
                put(cx,base+1,cz-2,facing(RED_BED,NORTH).setValue(BED_PART,BedPart.HEAD));
            }
        }
        for(int y=1;y<=eave-3;y++) put(cx+2,y,cz-2,facing(LADDER,SOUTH));
        put(cx,1,cz+3,facing(SPRUCE_DOOR,SOUTH));
        put(cx,2,cz+3,facing(SPRUCE_DOOR,SOUTH).setValue(DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER));
        put(cx,3,cz+3,STRIPPED_OAK_LOG.defaultBlockState().setValue(AXIS,Direction.Axis.X));
        put(cx,1,cz+2,style%2==0?RED_CARPET:BLUE_CARPET);
        for(int dx=-4;dx<=4;dx++) {
            int rise=4-Math.abs(dx);
            for(int z=cz-4;z<=cz+4;z++) {
                if(rise>0 && Math.abs(z-cz)==3)
                    column(cx+dx,eave+1,eave+rise,z,dx==0?BEAM:plaster);
                Block roof=Math.abs(z-cz)==4?DARK_OAK_STAIRS:ROOF[finish];
                put(cx+dx,eave+rise+1,z,dx==0?RIDGE[finish].defaultBlockState():
                    facing(roof,dx<0?EAST:WEST));
                if(Math.abs(dx)==4 && (z==cz-3 || z==cz+3))
                    put(cx+dx,eave,z,facing(SPRUCE_STAIRS,dx<0?EAST:WEST).setValue(HALF,Half.TOP));
            }
        }
        beam(cx-2,eave+1,cz+3,5,true);
        for(int s:new int[]{-1,1}) {
            put(cx+s,eave+2,cz+4,facing(SPRUCE_TRAPDOOR,SOUTH).setValue(OPEN,true));
            put(cx+s,eave+1,cz+4,facing(SPRUCE_STAIRS,NORTH).setValue(HALF,Half.TOP));
            put(cx+s*3,eave,cz+4,BEAM);
            if(floors>1) lantern(cx+s*3,eave-1,cz+4);
        }
        put(cx,eave+2,cz+3,facing(Fleet.gallery,SOUTH));
        put(cx,eave+1,cz+4,facing(Fleet.rail,SOUTH));
        put(cx,eave+4,cz+4,BEAM);
        lantern(cx,eave+3,cz+4);
        column(cx+2,eave+2,eave+5,cz-1,BRICKS);
        put(cx+2,eave+6,cz-1,BRICK_WALL);
        put(cx+2,eave+7,cz-1,BRICK_SLAB);
        if(floors>1) {
            floor(cx-1,cx+1,cz+4,cz+4,4,DARK_OAK_PLANKS);
            put(cx,5,cz+4,facing(Fleet.rail,SOUTH));
        }
    }

    private void crane(int x,int z,int sign) {
        column(x,1,8,z,BEAM);
        for(int y:new int[]{1,3,7}) put(x,y,z,IRON_BLOCK);
        beam(x+(sign<0?-5:-2),8,z,8,true);
        for(int i=1;i<=3;i++) {
            put(x+sign*i,4+i,z,facing(SPRUCE_STAIRS,sign>0?WEST:EAST).setValue(HALF,Half.TOP));
            put(x+sign*i,5+i,z,STRIPPED_SPRUCE_LOG);
        }
        put(x-sign*2,7,z,STONE_BRICKS);
        put(x-sign*2,6,z,STONE_BRICK_SLAB.defaultBlockState().setValue(SLAB_TYPE,SlabType.TOP));
        column(x+sign*5,4,7,z,IRON_CHAIN);
        put(x+sign*5,3,z,facing(BARREL,SOUTH));
        put(x,9,z,LANTERN);
        put(x,2,z+1,facing(Fleet.winch,SOUTH));
        put(x,1,z+1,SPRUCE_PLANKS);
        put(x,1,z-1,GRINDSTONE);
        for(int i=1;i<=4;i++) {
            put(x+sign*i,9,z,facing(SPRUCE_TRAPDOOR,SOUTH));
        }
        put(x-sign*2,9,z,facing(Fleet.bollard,SOUTH));
        put(x+sign*5,9,z,facing(Fleet.winch,SOUTH));
    }

    private void slipway(int end) {
        // Dry keel, ribs, loose timber, hoisting chain and two work platforms.
        quay(-12,-8,2,end-1,false);
        for(int z=3;z<end-1;z++) {
            put(-10,1,z,STRIPPED_DARK_OAK_LOG.defaultBlockState().setValue(AXIS,Direction.Axis.Z));
            if(z%2==0) for(int s:new int[]{-1,1}) {
                put(-10+s,1,z,facing(OAK_STAIRS,s==1?EAST:WEST));
                put(-10+2*s,2,z,facing(SPRUCE_STAIRS,s==1?EAST:WEST));
                if(z<end-4) put(-10+2*s,3,z,STRIPPED_SPRUCE_LOG);
            }
        }
        for(int x:new int[]{-12,-8}) {
            column(x,1,6,3,BEAM);
            put(x,7,3,LANTERN);
        }
        beam(-12,6,3,5,true);
        column(-10,3,5,3,IRON_CHAIN);
        put(-10,2,3,STRIPPED_OAK_LOG);
        column(-10,1,3,end-2,BEAM);
        put(-10,4,end-2,SPRUCE_SLAB);
        put(-6,1,3,STONECUTTER);
        put(-6,1,4,CRAFTING_TABLE);
        crane(-6,end-4,-1);
        for(int z=4;z<=7;z++) put(-7,1,z,SPRUCE_LOG.defaultBlockState().setValue(AXIS,Direction.Axis.Z));
        for(int s:new int[]{-1,1}) {
            int x=-10+2*s;
            put(x,4,4,facing(Fleet.bollard,SOUTH));
            put(x,5,4,facing(SPRUCE_STAIRS,NORTH).setValue(HALF,Half.TOP));
            put(x,6,4,SPRUCE_SLAB);
            put(x,2,2,facing(Fleet.shroud,SOUTH));
            put(x,3,2,facing(Fleet.shroud,SOUTH));
            put(x,1,2,facing(Fleet.winch,SOUTH));
        }
        put(-10,6,4,facing(Fleet.harborSign,SOUTH));
        put(-10,7,4,SPRUCE_SLAB);
        beam(-12,6,4,2,true);
        beam(-9,6,4,2,true);
        put(-10,7,3,SPRUCE_SLAB);
    }

    private void market(int x,int z,Block color) {
        awning(x,z,2,color);
        for(int i=-1;i<=1;i++) put(x+i,1,z+1,facing(BARREL,SOUTH));
        put(x,2,z+1,color==RED_WOOL?MELON:PUMPKIN);
        put(x-1,2,z+1,POTTED_FERN);
        put(x+1,2,z+1,SEA_PICKLE.defaultBlockState().setValue(WATERLOGGED,false));
        put(x,1,z-1,COMPOSTER);
        put(x-1,1,z-1,HAY_BLOCK);
        put(x+1,1,z-1,facing(BARREL,UP));
        put(x+1,2,z-1,LANTERN);
        put(x,1,z, color==RED_WOOL?RED_CARPET:CYAN_CARPET);
    }

    // A timber signal loft for yards too small for a masonry lighthouse.
    private void beacon(int x,int z) {
        quay(x-3,x+3,z-3,z+3,false);
        for(int s:new int[]{-1,1}) {
            for(int t:new int[]{-1,1}) {
                column(x+s*2,1,7,z+t*2,BEAM);
                put(x+s*2,1,z+t*2,STONE_BRICKS);
                put(x+s*2,5,z+t*2,CHISELED_STONE_BRICKS);
                put(x+s*2,6,z+t*3,facing(SPRUCE_STAIRS,t<0?SOUTH:NORTH).setValue(HALF,Half.TOP));
                put(x+s*3,6,z+t*2,facing(SPRUCE_STAIRS,s<0?EAST:WEST).setValue(HALF,Half.TOP));
                column(x+s*2,8,11,z+t*2,STRIPPED_SPRUCE_LOG);
            }
            beam(x-2,4,z+s*2,5,true);
            beam(x+s*2,4,z-2,5,false);
            for(int i=-2;i<=2;i++) {
                put(x+s*3,8,z+i,facing(Fleet.rail,s<0?WEST:EAST));
                put(x+i,8,z+s*3,facing(Fleet.rail,s<0?NORTH:SOUTH));
            }
            put(x+s,1,z-1,facing(BARREL,SOUTH));
            put(x+s,2,z-1,LANTERN);
            put(x+s*2,3,z+3,facing(Fleet.harborSign,SOUTH));
            put(x+s*2,4,z+3,SPRUCE_SLAB);
            lantern(x+s,3,z+2);
        }
        floor(x-2,x+2,z-2,z+2,7,DARK_OAK_PLANKS);
        for(int dx=-3;dx<=3;dx++) for(int dz=-3;dz<=3;dz++) {
            int r=Math.max(Math.abs(dx),Math.abs(dz));
            if(r==3) {
                put(x+dx,7,z+dz,SPRUCE_PLANKS);
                if(Math.abs(dx)==3 && Math.abs(dz)==3) {
                    put(x+dx,8,z+dz,BEAM);
                    put(x+dx,9,z+dz,LANTERN);
                }
            }
            int y=14-r;
            Direction slope=Math.abs(dx)>Math.abs(dz)?(dx>0?WEST:EAST):(dz>0?NORTH:SOUTH);
            put(x+dx,y,z+dz,r==0?WAXED_OXIDIZED_CUT_COPPER.defaultBlockState():
                    facing(r==3?DARK_OAK_STAIRS:WAXED_OXIDIZED_CUT_COPPER_STAIRS,slope));
            if(r<3) put(x+dx,y-1,z+dz,STRIPPED_SPRUCE_LOG);
        }
        for(int y=1;y<=7;y++) {
            put(x+1,y,z-2,BEAM);
            put(x+1,y,z-1,facing(LADDER,SOUTH));
        }
        put(x,8,z,CHISELED_STONE_BRICKS);
        column(x,9,10,z,SEA_LANTERN);
        for(var dir:new Direction[]{EAST,WEST,NORTH,SOUTH}) {
            int dx=x+dir.getStepX(),dz=z+dir.getStepZ();
            put(dx,9,dz,ORANGE_STAINED_GLASS);
            put(dx,10,dz,YELLOW_STAINED_GLASS);
        }
        put(x,11,z,IRON_CHAIN);
        put(x,12,z,IRON_CHAIN);
        put(x,15,z,Fleet.spire);
    }

    private void lighthouse(int x,int z) {
        quay(x-3,x+3,z-3,z+3,true);
        for(int y=1;y<=17;y++) {
            int r=y<4?3:2;
            for(int i=-r;i<=r;i++) for(int j=-r;j<=r;j++) {
                int d=Math.abs(i)+Math.abs(j);
                if(d>2*r-1 || Math.max(Math.abs(i),Math.abs(j))<r && d<2*r-1) continue;
                if(i==0 && j<0 && y<=3) continue;
                Block material=y<=3?STONE_BRICKS:(y/3)%2==0?CALCITE:RED_TERRACOTTA;
                if(y>3 && y%4==1 && (i==0 || j==0)) material=LIGHT_BLUE_STAINED_GLASS;
                put(x+i,y,z+j,material);
            }
        }
        for(int y=1;y<=19;y++) {
            put(x,y,z+1,BEAM);
            put(x,y,z,facing(LADDER,NORTH));
        }
        for(int dx=-3;dx<=3;dx++) for(int dz=-3;dz<=3;dz++) {
            int d=Math.abs(dx)+Math.abs(dz);
            int r=Math.max(Math.abs(dx),Math.abs(dz));
            if(d>5 || r==0) continue;
            put(x+dx,18,z+dz,DEEPSLATE_TILES);
            if(r==3) put(x+dx,19,z+dz,IRON_BARS);
            if(r<=2) {
                if(r==2) column(x+dx,19,21,z+dz,d==4?BEAM:GLASS);
                else column(x+dx,19,21,z+dz,SEA_LANTERN);
            }
            put(x+dx,22,z+dz,WAXED_OXIDIZED_CUT_COPPER);
            if(r<3) put(x+dx,23,z+dz,WAXED_WEATHERED_CUT_COPPER);
        }
        column(x,20,24,z,SEA_LANTERN);
        put(x,25,z,LIGHTNING_ROD);
        for(int s:new int[]{-1,1}) for(int i=-1;i<=1;i++) {
            put(x+i,17,z+s*3,facing(DEEPSLATE_TILE_STAIRS,s<0?SOUTH:NORTH).setValue(HALF,Half.TOP));
            put(x+s*3,17,z+i,facing(DEEPSLATE_TILE_STAIRS,s<0?EAST:WEST).setValue(HALF,Half.TOP));
            put(x+i,4,z+s*3,facing(STONE_BRICK_STAIRS,s<0?SOUTH:NORTH));
            put(x+s*3,4,z+i,facing(STONE_BRICK_STAIRS,s<0?EAST:WEST));
        }
        put(x,4,z-3,CHISELED_STONE_BRICKS);
        lantern(x,3,z-3);
        put(x,1,z-3,facing(DARK_OAK_DOOR,NORTH));
        put(x,2,z-3,facing(DARK_OAK_DOOR,NORTH).setValue(DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER));
    }

    private void tower(int x,int z,int height,boolean royal,int sign) {
        for(int dx=-2;dx<=2;dx++) for(int dz=-2;dz<=2;dz++) {
            boolean corner=Math.abs(dx)==2 && Math.abs(dz)==2;
            boolean side=Math.abs(dx)==2 || Math.abs(dz)==2;
            for(int y=1;y<=height;y++) {
                if(y<=2 && dz==2 && dx==0) continue;
                if(!side && y%5!=0) continue;
                Block stone=corner?POLISHED_ANDESITE:((y+dx+dz)%7==0?CRACKED_STONE_BRICKS:STONE_BRICKS);
                if(side && y%5==3 && (dx==0 || dz==0)) stone=ORANGE_STAINED_GLASS;
                if(y%5==0) stone=DEEPSLATE_TILES;
                put(x+dx,y,z+dz,stone);
            }
            if(corner) put(x+dx,height+1,z+dz,CHISELED_STONE_BRICKS);
        }
        for(int y=1;y<=height;y++) put(x,y,z-1,facing(LADDER,SOUTH));
        for(int i=0;i<4;i++) {
            int r=3-i, y=height+1+2*i;
            for(int dx=-r;dx<=r;dx++) for(int dz=-r;dz<=r;dz++) {
                if(Math.max(Math.abs(dx),Math.abs(dz))!=r) continue;
                Direction dir=Math.abs(dx)>Math.abs(dz)?(dx>0?WEST:EAST):(dz>0?NORTH:SOUTH);
                put(x+dx,y,z+dz,facing(royal?DEEPSLATE_TILE_STAIRS:WAXED_OXIDIZED_CUT_COPPER_STAIRS,dir));
                if(i>0) put(x+dx,y-1,z+dz,royal?DEEPSLATE_TILES:WAXED_OXIDIZED_CUT_COPPER);
            }
        }
        if(royal) flag(x,height+8,z,sign,BLUE_WOOL);
        else put(x,height+8,z,LIGHTNING_ROD);
        put(x+1,1,z,LANTERN);
        put(x-1,1,z,facing(BARREL,UP));
        for(int y=3;y<height;y+=5) {
            put(x,y,z+3,facing(Fleet.gallery,SOUTH));
            put(x,y-1,z+3,CHISELED_STONE_BRICKS);
        }
        for(int s:new int[]{-1,1}) {
            for(int y=5;y<=height;y+=5) {
                for(int i=-2;i<=2;i++) {
                    put(x+i,y,z+s*3,facing(STONE_BRICK_STAIRS,s<0?SOUTH:NORTH).setValue(HALF,Half.TOP));
                    put(x+s*3,y,z+i,facing(STONE_BRICK_STAIRS,s<0?EAST:WEST).setValue(HALF,Half.TOP));
                }
            }
        }
        for(int s:new int[]{-1,1}) for(int y=5;y<=height;y+=5) {
            put(x+s*2,y,z+3,CHISELED_STONE_BRICKS);
            lantern(x+s*2,y-1,z+3);
        }
    }

    private void guildhall(int z,boolean royal) {
        int h=royal?14:9;
        for(int dx=-5;dx<=5;dx++) for(int dz=-4;dz<=4;dz++) {
            boolean facade=Math.abs(dz)==4;
            int x=Math.abs(dx);
            for(int y=1;y<=h;y++) {
                if(y==5 || y==10) {
                    put(dx,y,z+dz,facade || x==5 ? POLISHED_ANDESITE : DARK_OAK_PLANKS);
                    continue;
                }
                if(!facade && x<5) continue;
                if(dz==4 && x<=1 && y<=3) continue;
                Block mat=royal?STONE_BRICKS:SMOOTH_SANDSTONE;
                if(x==5 || facade && x%2==0) mat=royal?POLISHED_DEEPSLATE:BEAM;
                else if(y%5==2 || y%5==3) mat=royal?BLUE_STAINED_GLASS:LIGHT_BLUE_STAINED_GLASS;
                put(dx,y,z+dz,mat);
            }
            if(dz>=-3 && dz<=3 && x<=1) put(dx,1,z+dz,royal?BLUE_CARPET:RED_CARPET);
        }
        for(int dx=-6;dx<=6;dx++) {
            int rise=6-Math.abs(dx);
            for(int dz=-5;dz<=5;dz++) {
                if(Math.abs(dz)==4 && rise>0) column(dx,h+1,h+rise,z+dz,royal?STONE_BRICKS:CALCITE);
                put(dx,h+rise+1,z+dz,dx==0?DEEPSLATE_BRICKS.defaultBlockState():
                        facing(royal?DEEPSLATE_TILE_STAIRS:WAXED_OXIDIZED_CUT_COPPER_STAIRS,dx<0?EAST:WEST));
            }
        }
        for(int side:new int[]{-1,1}) {
            column(side*2,1,4,z+5,CHISELED_STONE_BRICKS);
            put(side*2,5,z+5,LANTERN);
            column(side*4,2,h-1,z+5,royal?BLUE_WOOL:CYAN_WOOL);
            put(side*4,h-1,z+5,YELLOW_WOOL);
            for(int y=2;y<h;y+=5) {
                put(side*3,y,z+4,facing(Fleet.gallery,SOUTH));
                put(side*3,y+1,z+4,facing(Fleet.gallery,SOUTH));
                floor(side*3,side*3,z+5,z+5,y-1,POLISHED_ANDESITE);
                put(side*3,y,z+5,facing(Fleet.rail,SOUTH));
            }
            for(int y=1;y<=h;y++) put(side*4,y,z-3,facing(LADDER,SOUTH));
            for(int y=1;y<=h;y+=5) {
                column(side*3,y,y+2,z-3,BOOKSHELF);
                put(side*3,y,z,LANTERN);
                put(side*2,y,z+1,facing(DARK_OAK_STAIRS,side<0?WEST:EAST));
            }
            tower(side*8,z+1,royal?17:11,royal,side);
        }
        beam(-2,4,z+5,5,true);
        put(0,4,z+5,royal?GOLD_BLOCK:CHISELED_STONE_BRICKS);
        // Backlit quatrefoil framed by stone ribs in the gable.
        for(int dx=-2;dx<=2;dx++) for(int dy=-2;dy<=2;dy++) {
            int r=Math.abs(dx)+Math.abs(dy);
            if(r>2) continue;
            int y=h+3+dy;
            put(dx,y,z+4,r==2?CHISELED_STONE_BRICKS:SEA_LANTERN);
            if(r==0) put(dx,y,z+5,YELLOW_STAINED_GLASS);
            if(r==1) put(dx,y,z+5,royal?BLUE_STAINED_GLASS:CYAN_STAINED_GLASS);
            if(r==2 && (dx==0 || dy==0)) put(dx,y,z+5,WAXED_WEATHERED_CUT_COPPER);
        }
        beam(-4,h,z+5,9,true);
        // The dais sits at the end of the carpet. Keep both side aisles open to the ladders.
        floor(-1,1,z-3,z-2,1,POLISHED_DEEPSLATE);
        for(int i=-1;i<=1;i++) put(i,1,z-1,facing(POLISHED_DEEPSLATE_STAIRS,NORTH));
        put(0,2,z-2,facing(DARK_OAK_STAIRS,NORTH));
        column(0,2,3,z-3,royal?BLUE_WOOL:RED_WOOL);
        put(0,4,z-3,royal?GOLD_BLOCK:CHISELED_STONE_BRICKS);
        for(int s:new int[]{-1,1}) {
            put(s,2,z-2,DARK_OAK_SLAB);
            column(s,2,3,z-3,BEAM);
            put(s,4,z-3,SEA_LANTERN);
            for(int y=1;y<h;y+=5) {
                for(int dz:new int[]{-1,1}) {
                    put(5*s,y+1,z+dz,facing(Fleet.gallery,s<0?EAST:WEST));
                    put(5*s,y+2,z+dz,facing(Fleet.gallery,s<0?EAST:WEST));
                    put(4*s,y,z+dz,facing(DARK_OAK_STAIRS,s<0?WEST:EAST));
                }
                put(4*s,y,z,CHISELED_STONE_BRICKS);
                put(4*s,y+1,z,LANTERN);
                put(5*s,y+2,z,royal?BLUE_WOOL:CYAN_WOOL);
                put(5*s,y+3,z,CHISELED_STONE_BRICKS);
            }
            for(int dx=1;dx<=3;dx++) {
                put(s*dx,5,z+5,POLISHED_ANDESITE);
                put(s*dx,6,z+5,facing(Fleet.rail,SOUTH));
            }
            put(s*2,4,z+6,facing(Fleet.harborSign,SOUTH));
            put(s*2,5,z+6,STONE_BRICK_SLAB);
            for(int y=6;y<h;y+=5) {
                put(s*2,y,z-2,facing(LECTERN,SOUTH));
                put(s*2,y,z-3,facing(BARREL,SOUTH));
                put(s*2,y+1,z-3,BLOOMS[(y+s)%4]);
                put(s*3,y,z+2,BOOKSHELF);
                for(int dz=-1;dz<=1;dz++)
                    put(s*2,y,z+dz,facing(DARK_OAK_STAIRS,s<0?WEST:EAST));
            }
        }
        put(0,5,z+5,POLISHED_ANDESITE);
        put(0,6,z+5,facing(Fleet.rail,SOUTH));
        for(int y=4;y<=h;y+=5) {
            if(y==h) beam(-4,y+1,z+2,9,true);
            for(int dx=-1;dx<=1;dx++) put(dx,y,z+2,IRON_CHAIN);
            lantern(-1,y-1,z+2);
            lantern(1,y-1,z+2);
        }
        for(int y=6;y<h;y+=5) {
            floor(-1,1,z-1,z+1,y,SPRUCE_PLANKS);
            put(-1,y+1,z-1,FLOWER_POT);
            put(1,y+1,z+1,POTTED_FERN);
            put(0,y+1,z,LANTERN);
        }
    }

    private void garden(int x,int z) {
        floor(x-1,x+1,z-1,z+1,1,STONE_BRICKS);
        floor(x-1,x+1,z-1,z+1,2,MOSS_BLOCK);
        column(x,3,6,z,OAK_LOG);
        for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++)
            put(x+i,7,z+j,OAK_LEAVES.defaultBlockState().setValue(PERSISTENT,true));
        for(int i=-2;i<=2;i++) for(int j=-2;j<=2;j++) {
            if(Math.abs(i)+Math.abs(j)>3 || i==0 && j==0) continue;
            put(x+i,5,z+j,OAK_LEAVES.defaultBlockState().setValue(PERSISTENT,true));
            put(x+i,6,z+j,FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(PERSISTENT,true));
        }
        put(x+1,3,z,POPPY);
        put(x-1,3,z,DANDELION);
    }

    // Two open workshops face each other across the lane to the next district.
    private void arcade(int z) {
        for(int s:new int[]{-1,1}) {
            int left=s<0?-12:2;
            for(int i=0;i<11;i++) {
                int x=left+i;
                boolean end=i==0 || i==10;
                for(int dz=0;dz<5;dz++) {
                    int rise=2-Math.abs(2-dz);
                    if(end && rise>0) column(x,5,4+rise,z+dz,STRIPPED_BIRCH_LOG);
                    Block trim=end?DARK_OAK_STAIRS:s<0?BRICK_STAIRS:WAXED_OXIDIZED_CUT_COPPER_STAIRS;
                    put(x,5+rise,z+dz,rise==2?DARK_OAK_PLANKS.defaultBlockState():facing(trim,dz<2?SOUTH:NORTH));
                }
                if(i==1 || i==5 || i==9) {
                    for(int dz:new int[]{1,3}) {
                        column(x,1,3,z+dz,BEAM);
                        put(x,1,z+dz,CHISELED_STONE_BRICKS);
                    }
                    beam(x,4,z,5,false);
                    lantern(x,3,z);
                } else if(!end) {
                    put(x,1,z+1,facing(Fleet.rail,NORTH));
                    put(x,3,z+1,facing(SPRUCE_TRAPDOOR,NORTH).setValue(OPEN,true));
                    put(x,1,z+3,facing(BARREL,SOUTH));
                }
            }
            beam(left,4,z+1,11,true);
            beam(left,4,z+3,11,true);
            for(int i:new int[]{3,7}) {
                int x=left+i;
                put(x,1,z+1,s<0?(i==3?LOOM:CARTOGRAPHY_TABLE):(i==3?STONECUTTER:SMITHING_TABLE));
                put(x,2,z+3,i==3?LANTERN:BLOOMS[palette%4]);
                put(x+1,2,z+3,i==3?POTTED_FERN:FLOWER_POT);
                put(x-1,2,z+3,facing(Fleet.winch,SOUTH));
                put(x-1,1,z+2,s<0?WHITE_CARPET:RED_CARPET);
                put(x,1,z+2,s<0?CYAN_CARPET:RED_CARPET);
                put(x+1,1,z+2,WHITE_CARPET);
            }
            put(2*s,5,z+2,facing(Fleet.gallery,s<0?EAST:WEST));
            put(2*s,6,z+2,BEAM);
            put(2*s,8,z+2,Fleet.spire);
        }
        // A three-wide passage leads to the north expansion bridge.
        for(int s:new int[]{-1,1}) {
            column(s*2,1,4,z,BEAM);
            put(s*2,1,z,CHISELED_STONE_BRICKS);
            put(s,3,z,facing(DARK_OAK_STAIRS,s<0?WEST:EAST).setValue(HALF,Half.TOP));
            for(int dz=0;dz<4;dz++)
                put(2*s,5,z+dz,facing(DARK_OAK_STAIRS,s<0?EAST:WEST));
        }
        beam(-2,4,z,5,true);
        for(int dz=0;dz<4;dz++) {
            for(int s:new int[]{-1,1}) put(s,6,z+dz,facing(SPRUCE_STAIRS,s<0?EAST:WEST));
            put(0,7,z+dz,DARK_OAK_SLAB);
        }
        column(0,5,6,z,BEAM);
        put(0,5,z+3,BEAM);
        put(0,6,z+3,facing(Fleet.gallery,SOUTH));
        put(0,3,z,facing(Fleet.harborSign,NORTH));
        lantern(0,4,z+3);
    }

    private void timberWalk(int width,int length) {
        for(int side:new int[]{-1,1}) {
            int x=side*width;
            for(int z=-length;z<=0;z++) {
                if(z%4==0) {
                    put(x,1,z,STRIPPED_DARK_OAK_LOG);
                    put(x,2,z,LANTERN);
                } else put(x,1,z,facing(Fleet.rail,side<0?WEST:EAST));
            }
        }
    }

    static int back(int tier) { return switch(tier) { case 1->14; case 2->23; case 3->18; default->23; }; }

    static HarborPlan port(int tier) { return port(tier,0); }

    static HarborPlan port(int tier,long location) {
        var a=new HarborPlan(Math.floorMod(Long.hashCode(location),ROOF.length));
        int w=switch(tier) { case 1->12; case 2->13; case 3->19; default->22; };
        int dock=10+tier*2;
        a.quay(-w,w,-back(tier),1,tier>=3);
        a.quay(-7,-5,2,dock,false);
        a.quay(5,7,2,dock,false);
        a.slipway(dock);
        a.office(tier);
        a.house(-7,-5,1,tier==1?2:1);
        a.house(7,-5,tier==1?4:0,tier==1?1:2);
        a.market(10,4,RED_WOOL);
        a.quay(8,12,2,7,false);
        a.cargo(6,8);
        if(tier<=2) {
            a.timberWalk(w,back(tier)-5);
            a.arcade(-back(tier));
            a.beacon(11,tier==1?dock-1:dock+1);
            a.quay(8,9,dock-1,dock,false);
        }
        for(int side:new int[]{-1,1}) {
            a.lamp(5*side,dock);
            a.lamp(4*side,1);
            a.lamp(11*side,-1);
            for(int z=3;z<dock-1;z+=4) {
                a.put(5*side,1,z,a.facing(Fleet.bollard,side<0?EAST:WEST));
                a.put(5*side,0,z,STRIPPED_DARK_OAK_LOG);
                a.put(4*side,0,z,a.facing(LADDER,side<0?EAST:WEST));
            }
            a.cargo(side==-1?-10:8,0);
        }
        if(tier>=2) {
            a.crane(6,dock-3,1);
            a.quay(8,12,dock-4,dock-2,false);
            a.cargo(8,dock-2);
            a.flag(-6,9,dock-4,1,CYAN_WOOL);
            if(tier<=3) {
                a.house(-7,-14,2,2);
                a.house(7,-14,4,1);
                a.market(0,-12,RED_WOOL);
                a.lamp(-3,-10);
                a.lamp(3,-10);
                a.garden(0,-16);
            }
        }
        if(tier>=3) {
            a.quay(8,w,6,dock-1,false);
            a.lighthouse(w-3,dock-5);
            a.quay(-w,-13,2,dock-3,false);
            a.market(-15,5,RED_WOOL);
            a.house(-16,-4,0,2);
            a.house(16,-4,2,1);
            if(tier==3) a.cargo(-16,10);
            a.lamp(-w,dock-3);
            a.lamp(w,dock-1);
            for(int s:new int[]{-1,1}) {
                for(int z=-back(tier)+1;z<=-1;z++) {
                    if(z%5==0) {
                        a.put(w*s,1,z,CHISELED_STONE_BRICKS);
                        a.put(w*s,2,z,LANTERN);
                    } else a.put(w*s,1,z,a.facing(Fleet.rail,s<0?WEST:EAST));
                }
                for(int x=2;x<w;x++) {
                    if(x%5==0) a.lamp(s*x,-back(tier));
                    else a.put(s*x,1,-back(tier),a.facing(Fleet.rail,NORTH));
                }
            }
        }
        if(tier>=4) {
            a.guildhall(-17,tier==5);
            for(int side:new int[]{-1,1}) {
                a.house(14*side,-14,side<0?4:1,2);
                a.garden(21*side,-5);
                a.market(20*side,-11,side<0?CYAN_WOOL:RED_WOOL);
                a.lamp(3*side,-10);
                a.lamp(11*side,-10);
                a.lamp(21*side,0);
                if(tier==5) {
                    a.tower(side*20,-20,10,false,side);
                    for(int i=10;i<=18;i++) {
                        a.column(side*i,1,5,-22,STONE_BRICKS);
                        if(i%2==0) a.put(side*i,6,-22,CHISELED_STONE_BRICKS);
                    }
                }
            }
            a.house(-17,12,3,1);
            a.cargo(-21,2);
            a.market(12,10,CYAN_WOOL);
        }
        return a;
    }

    static HarborPlan district(int stage) {
        var a=new HarborPlan(stage%ROOF.length);
        int w=stage==4?11:stage==1?6:9;
        a.quay(-1,1,-2,-1,false);
        a.quay(-w,w,-14,-3,true);
        a.lamp(-2,-3);
        a.lamp(2,-3);
        if(stage==4) {
            a.guildhall(-9,true);
        } else if(stage==1) {
            a.house(-2,-9,4,1);
            a.cargo(3,-6);
            a.lamp(5,-11);
        } else {
            a.house(-5,-9,0,stage==3?2:1);
            a.house(5,-9,2,2);
            if(stage==3) a.flag(0,1,-12,1,BLUE_WOOL);
            else a.put(0,1,-12,WATER_CAULDRON);
        }
        return a;
    }

    boolean place(LevelAccessor level,BlockPos origin,boolean growth) {
        // Reject the whole piece if there is terrain, a player build or an unloaded edge.
        for(var rel:blocks.keySet()) {
            if(rel.getY()<0) continue;
            var p=origin.offset(rel);
            if(growth && (!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p))) return false;
            if(!level.getBlockState(p).isAir()) return false;
            if(rel.getY()==0 && !level.getBlockState(p.below()).is(WATER)) return false;
        }
        int flags=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for(var entry:blocks.entrySet()) {
            var p=origin.offset(entry.getKey());
            if(p.getY()>=origin.getY() || level.getBlockState(p).is(WATER))
                level.setBlock(p,entry.getValue(),flags);
        }
        // Connect railings and walls only once the neighboring posts exist.
        for(var entry:blocks.entrySet()) {
            var state=entry.getValue();
            if(state.is(IRON_BARS) || state.is(DARK_OAK_FENCE) || state.is(STONE_BRICK_WALL) || state.is(Fleet.rail) || state.is(Fleet.mast)) {
                var p=origin.offset(entry.getKey());
                var connected=Block.updateFromNeighbourShapes(state,level,p);
                if(connected!=state) level.setBlock(p,connected,flags);
            }
        }
        return true;
    }
}


