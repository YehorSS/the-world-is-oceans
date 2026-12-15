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
    record Style(
        int id,
        Block stone, Block stoneAlt, Block stoneTrim, Block stoneStairs, Block stoneWall,
        Block wood, Block woodAlt, Block log, Block strippedLog, Block woodStairs, Block woodSlab, Block fence,
        Block roofStairs, Block roofBlock, Block plaster,
        Block bannerA, Block bannerB, Block glass
    ) {}

    private static final Style[] STYLES = {
        // 0: Nordic Timber & Deepslate Shipyard
        new Style(0, STONE_BRICKS, COBBLED_DEEPSLATE, POLISHED_DEEPSLATE, DEEPSLATE_TILE_STAIRS, DEEPSLATE_TILE_WALL,
            SPRUCE_PLANKS, DARK_OAK_PLANKS, DARK_OAK_LOG, STRIPPED_SPRUCE_LOG, SPRUCE_STAIRS, SPRUCE_SLAB, DARK_OAK_FENCE,
            DEEPSLATE_TILE_STAIRS, DEEPSLATE_TILES, WHITE_TERRACOTTA, BLUE_WOOL, CYAN_WOOL, LIGHT_BLUE_STAINED_GLASS),
        // 1: Azure Maritime Republic Arsenal
        new Style(1, CALCITE, POLISHED_ANDESITE, QUARTZ_BRICKS, QUARTZ_STAIRS, ANDESITE_WALL,
            OAK_PLANKS, BIRCH_PLANKS, OAK_LOG, STRIPPED_BIRCH_LOG, OAK_STAIRS, OAK_SLAB, OAK_FENCE,
            WAXED_OXIDIZED_CUT_COPPER_STAIRS, WAXED_OXIDIZED_CUT_COPPER, CALCITE, CYAN_WOOL, YELLOW_WOOL, CYAN_STAINED_GLASS),
        // 2: Sun Empire Sandstone Drydock
        new Style(2, SMOOTH_SANDSTONE, CUT_SANDSTONE, CHISELED_SANDSTONE, RED_SANDSTONE_STAIRS, SANDSTONE_WALL,
            ACACIA_PLANKS, JUNGLE_PLANKS, ACACIA_LOG, STRIPPED_ACACIA_LOG, ACACIA_STAIRS, ACACIA_SLAB, ACACIA_FENCE,
            BRICK_STAIRS, TERRACOTTA, YELLOW_TERRACOTTA, RED_WOOL, ORANGE_WOOL, ORANGE_STAINED_GLASS),
        // 3: Free Corsair Fortified Cove
        new Style(3, STONE_BRICKS, CRACKED_STONE_BRICKS, MOSSY_STONE_BRICKS, STONE_BRICK_STAIRS, STONE_BRICK_WALL,
            DARK_OAK_PLANKS, MANGROVE_PLANKS, MANGROVE_LOG, STRIPPED_DARK_OAK_LOG, DARK_OAK_STAIRS, DARK_OAK_SLAB, DARK_OAK_FENCE,
            MUD_BRICK_STAIRS, MUD_BRICKS, TERRACOTTA, RED_WOOL, BLACK_WOOL, YELLOW_STAINED_GLASS)
    };

    static final int[][] WING_OFFSETS = {
        {-34, 0}, {34, 0}, {0, -34},          // 2x Grand Shipyard wings (0..2)
        {-64, 2}, {64, 2}, {-44, 32}, {44, 32}, {0, -64} // 5x Imperial Megadock outer wings (3..7)
    };

    private final int palette;
    private final Style style;

    private HarborPlan(int palette) { this(palette, 0); }
    private HarborPlan(int palette, int styleId) {
        this.palette = palette;
        this.style = STYLES[Math.floorMod(styleId, STYLES.length)];
    }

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
        put(x,1,z,style.stoneWall());
        column(x,2,3,z,style.fence());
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
            if(post) column(x,-5,0,z,stone?style.stone():style.log());
            if(edge) put(x,-1,z,stone?style.stoneTrim():style.woodAlt());
            if(stone) put(x,0,z,edge?style.stoneTrim():stain<2?style.stoneAlt():stain==4?CRACKED_STONE_BRICKS:style.stone());
            else if(post) put(x,0,z,style.log());
            else if(edge || z%5==0) put(x,0,z,style.strippedLog().defaultBlockState()
                    .setValue(AXIS,x==x1 || x==x2?Direction.Axis.Z:Direction.Axis.X));
            else put(x,0,z,stain<3?style.woodAlt():style.wood());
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

    private void styleFlourish(int x, int z, Direction facing) {
        switch (style.id()) {
            case 0 -> { // Nordic stone brazier with iron frame
                put(x, 1, z, style.stoneTrim());
                put(x, 2, z, CAMPFIRE);
                for (var d : new Direction[]{NORTH, SOUTH, EAST, WEST}) {
                    if (d != facing) put(x + d.getStepX(), 2, z + d.getStepZ(), IRON_BARS);
                }
            }
            case 1 -> { // Azure classical quartz & copper arch pillar
                column(x, 1, 4, z, QUARTZ_PILLAR);
                put(x, 5, z, WAXED_OXIDIZED_CUT_COPPER);
                put(x, 6, z, LANTERN);
            }
            case 2 -> { // Sun Empire sandstone arch & desert oasis palm
                put(x, 1, z, CHISELED_SANDSTONE);
                column(x, 2, 4, z, JUNGLE_LOG);
                put(x, 5, z, JUNGLE_LEAVES.defaultBlockState().setValue(PERSISTENT, true));
                for (var d : new Direction[]{NORTH, SOUTH, EAST, WEST}) {
                    put(x + d.getStepX(), 4, z + d.getStepZ(), JUNGLE_LEAVES.defaultBlockState().setValue(PERSISTENT, true));
                }
            }
            default -> { // Corsair fortified embrasure with naval cannon
                put(x, 1, z, style.stone());
                put(x, 2, z, facing(Fleet.cannon, facing));
                put(x - facing.getStepZ(), 1, z + facing.getStepX(), style.stoneWall());
                put(x + facing.getStepZ(), 1, z - facing.getStepX(), style.stoneWall());
            }
        }
    }

    static HarborPlan port(int tier,long location) {
        int styleId = Math.floorMod(Long.hashCode(location), STYLES.length);
        var a=new HarborPlan(Math.floorMod(Long.hashCode(location),ROOF.length), styleId);
        int w=switch(tier) { case 1->12; case 2->13; case 3->19; default->22; };
        int dock=10+tier*2;
        a.quay(-w,w,-back(tier),1,tier>=3 || styleId==1 || styleId==2);
        a.quay(-7,-5,2,dock,styleId==1);
        a.quay(5,7,2,dock,styleId==1);
        a.slipway(dock);
        a.office(tier);
        a.house(-7,-5,1,tier==1?2:1);
        a.house(7,-5,tier==1?4:0,tier==1?1:2);
        a.market(10,4,a.style.bannerA());
        a.quay(8,12,2,7,styleId==1 || styleId==2);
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
                a.put(5*side,0,z,a.style.strippedLog());
                a.put(4*side,0,z,a.facing(LADDER,side<0?EAST:WEST));
            }
            a.cargo(side==-1?-10:8,0);
        }
        if(tier>=2) {
            a.crane(6,dock-3,1);
            a.quay(8,12,dock-4,dock-2,styleId==1);
            a.cargo(8,dock-2);
            a.flag(-6,9,dock-4,1,a.style.bannerA());
            a.styleFlourish(-6, dock - 1, SOUTH);
            a.styleFlourish(6, dock - 1, SOUTH);
            if(tier<=3) {
                a.house(-7,-14,2,2);
                a.house(7,-14,4,1);
                a.market(0,-12,a.style.bannerA());
                a.lamp(-3,-10);
                a.lamp(3,-10);
                a.garden(0,-16);
            }
        }
        if(tier>=3) {
            a.quay(8,w,6,dock-1,styleId==1 || styleId==2);
            a.lighthouse(w-3,dock-5);
            a.quay(-w,-13,2,dock-3,styleId==1 || styleId==2);
            a.market(-15,5,a.style.bannerB());
            a.house(-16,-4,0,2);
            a.house(16,-4,2,1);
            if(tier==3) a.cargo(-16,10);
            a.lamp(-w,dock-3);
            a.lamp(w,dock-1);
            for(int s:new int[]{-1,1}) {
                for(int z=-back(tier)+1;z<=-1;z++) {
                    if(z%5==0) {
                        a.put(w*s,1,z,a.style.stoneTrim());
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
                a.market(20*side,-11,side<0?a.style.bannerB():a.style.bannerA());
                a.lamp(3*side,-10);
                a.lamp(11*side,-10);
                a.lamp(21*side,0);
                if(tier==5) {
                    a.tower(side*20,-20,10,false,side);
                    for(int i=10;i<=18;i++) {
                        a.column(side*i,1,5,-22,a.style.stone());
                        if(i%2==0) a.put(side*i,6,-22,a.style.stoneTrim());
                    }
                }
            }
            a.house(-17,12,3,1);
            a.cargo(-21,2);
            a.market(12,10,a.style.bannerB());
        }
        return a;
    }

    /** Giant covered boat-building drydock hall with a framed warship keel & ribs inside. */
    private void coveredDrydock(int cx, int cz, int halfLen) {
        for (int z = cz - halfLen; z <= cz + halfLen; z++) {
            // Keel & curved ship ribs under construction
            put(cx, 1, z, style.strippedLog().defaultBlockState().setValue(AXIS, Direction.Axis.Z));
            if (Math.abs(z - cz) < halfLen - 1 && z % 2 == 0) {
                for (int s : new int[]{-1, 1}) {
                    put(cx + s, 1, z, facing(style.woodStairs(), s > 0 ? EAST : WEST));
                    put(cx + 2 * s, 2, z, facing(style.woodStairs(), s > 0 ? EAST : WEST));
                    put(cx + 3 * s, 3, z, style.log());
                    put(cx + 3 * s, 4, z, style.wood());
                }
            }
            // High arched timber/masonry shed pillars & pitched roof
            boolean bay = (z - cz) % 4 == 0;
            if (bay) {
                for (int s : new int[]{-1, 1}) {
                    column(cx + s * 5, 1, 8, z, style.log());
                    put(cx + s * 5, 1, z, style.stoneTrim());
                    put(cx + s * 4, 8, z, facing(style.woodStairs(), s < 0 ? WEST : EAST).setValue(HALF, Half.TOP));
                    lantern(cx + s * 4, 7, z);
                }
                beam(cx - 5, 9, z, 11, true);
                column(cx, 6, 8, z, IRON_CHAIN);
            }
            for (int dx = -6; dx <= 6; dx++) {
                int rise = 6 - Math.abs(dx);
                int ry = 9 + (rise + 1) / 2;
                if (dx == 0) {
                    put(cx, ry + 1, z, bay ? LANTERN.defaultBlockState() : style.roofBlock().defaultBlockState());
                } else {
                    put(cx + dx, ry, z, facing(style.roofStairs(), dx < 0 ? EAST : WEST));
                }
            }
        }
        // Shipwright's forge & timber stacks beside the drydock
        put(cx - 6, 1, cz - 2, ANVIL);
        put(cx - 6, 1, cz - 1, facing(BLAST_FURNACE, EAST));
        put(cx - 6, 1, cz, SMITHING_TABLE);
        put(cx - 6, 1, cz + 1, LAVA_CAULDRON);
        for (int z = cz - 2; z <= cz + 2; z++) {
            put(cx + 6, 1, z, style.log().defaultBlockState().setValue(AXIS, Direction.Axis.Z));
            if (z % 2 == 0) put(cx + 6, 2, z, style.strippedLog().defaultBlockState().setValue(AXIS, Direction.Axis.Z));
        }
    }

    /** Towering overhead truss bridge gantry crane spanning across dual warship drydocks. */
    private void bridgeGantry(int x1, int x2, int z, int height) {
        for (int x : new int[]{x1, x2}) {
            for (int dz : new int[]{-1, 1}) {
                column(x, 1, height, z + dz, style.log());
                put(x, 1, z + dz, style.stoneTrim());
                put(x, height / 2, z + dz, IRON_BLOCK);
            }
            put(x, height + 1, z, LANTERN);
        }
        beam(x1, height, z - 1, x2 - x1 + 1, true);
        beam(x1, height, z + 1, x2 - x1 + 1, true);
        for (int x = x1 + 1; x < x2; x++) {
            put(x, height + 1, z, style.woodSlab());
            if ((x - x1) % 3 == 0) {
                put(x, height, z, IRON_BLOCK);
                column(x, height - 4, height - 1, z, IRON_CHAIN);
                put(x, height - 5, z, style.strippedLog().defaultBlockState().setValue(AXIS, Direction.Axis.Z));
            }
        }
    }

    /** Multi-story Maritime Arsenal & Sail-Loft warehouse. */
    private void navalArsenal(int cx, int cz, int floors) {
        int h = floors * 4;
        for (int dx = -6; dx <= 6; dx++) for (int dz = -4; dz <= 4; dz++) {
            boolean wall = Math.abs(dx) == 6 || Math.abs(dz) == 4;
            for (int y = 1; y <= h; y++) {
                if (y % 4 == 0) {
                    put(cx + dx, y, cz + dz, wall ? style.stoneTrim() : style.wood());
                    continue;
                }
                if (!wall) continue;
                if (dz == 4 && Math.abs(dx) <= 1 && y <= 3) continue; // wide cargo entrance
                boolean pillar = Math.abs(dx) == 6 && Math.abs(dz) == 4 || Math.abs(dx) % 3 == 0 || Math.abs(dz) % 2 == 0;
                boolean win = (y % 4 == 2) && !pillar;
                Block mat = pillar ? style.stoneTrim() : win ? style.glass() : (y < 4 ? style.stone() : style.plaster());
                put(cx + dx, y, cz + dz, mat);
            }
        }
        for (int dx = -7; dx <= 7; dx++) {
            int rise = Math.max(0, 5 - Math.abs(dx));
            for (int dz = -5; dz <= 5; dz++) {
                put(cx + dx, h + 1 + rise, cz + dz, dx == 0
                    ? style.roofBlock().defaultBlockState()
                    : facing(style.roofStairs(), dx < 0 ? EAST : WEST));
            }
        }
        for (int s : new int[]{-1, 1}) {
            put(cx + s * 4, 1, cz - 2, facing(BARREL, SOUTH));
            put(cx + s * 4, 2, cz - 2, facing(BARREL, UP));
            put(cx + s * 3, 1, cz - 2, LOOM);
            put(cx + s * 2, 1, cz + 5, style.stoneTrim());
            put(cx + s * 2, 2, cz + 5, LANTERN);
            flag(cx + s * 6, h + 2, cz + 4, s, style.bannerA());
        }
        put(cx, h + 6, cz, Fleet.spire);
    }

    /** Monumental Sea-Gate Fortress guarding the mouth of a 5x Imperial Megadock. */
    private void seaGateFortress(int sign) {
        quay(-12, 12, -10, 10, true);
        // Crenellated curtain wall facing the ocean (south) and outer flank
        for (int x = -12; x <= 12; x++) {
            column(x, 1, 5, 10, style.stone());
            put(x, 6, 10, Math.abs(x) % 2 == 0 ? style.stoneTrim() : style.stoneWall());
            if (Math.abs(x) % 5 == 0 && Math.abs(x) <= 10) {
                put(x, 6, 9, facing(Fleet.cannon, SOUTH));
            }
        }
        int flank = sign * 12;
        for (int z = -10; z <= 10; z++) {
            column(flank, 1, 5, z, style.stone());
            put(flank, 6, z, Math.abs(z) % 2 == 0 ? style.stoneTrim() : style.stoneWall());
        }
        // Colossal lighthouse-bastion on the channel-facing corner
        lighthouse(-sign * 5, 2);
        tower(sign * 7, -4, 13, true, sign);
        flag(-sign * 10, 6, 8, -sign, style.bannerA());
        for (int z = -8; z <= 8; z += 4) {
            put(-sign * 12, 1, z, facing(Fleet.bollard, sign > 0 ? WEST : EAST));
            lamp(-sign * 10, z);
        }
        cargo(0, -6);
        styleFlourish(sign * 2, -6, NORTH);
    }

    /**
     * Build one modular architectural wing for 2x Grand Shipyards (wings 0..2)
     * and 5x Imperial Megadocks (wings 0..7).
     */
    static HarborPlan wing(int index, int styleId) {
        var a = new HarborPlan(Math.floorMod(styleId + index, ROOF.length), styleId);
        switch (index) {
            case 0 -> { // 2x West Covered Drydock Hall
                a.quay(-12, 12, -14, 14, true);
                a.coveredDrydock(0, 0, 8);
                a.crane(9, 10, -1);
                a.tower(-9, -11, 10, false, -1);
                a.cargo(-9, 8);
                a.styleFlourish(10, -10, EAST);
                a.styleFlourish(-10, 12, SOUTH);
                for (int z = -12; z <= 12; z += 6) a.lamp(11, z);
            }
            case 1 -> { // 2x East Commercial Arsenal & Cargo Pier
                a.quay(-12, 12, -14, 14, true);
                a.navalArsenal(1, -4, 2);
                a.crane(-8, 9, 1);
                a.crane(8, 9, -1);
                a.market(-7, -10, a.style.bannerA());
                a.market(7, 8, a.style.bannerB());
                a.cargo(-4, 11);
                a.cargo(4, 11);
                a.tower(9, -11, 11, false, 1);
                a.styleFlourish(-10, 12, SOUTH);
                for (int x = -10; x <= 10; x += 5) {
                    a.put(x, 1, 14, a.facing(Fleet.bollard, SOUTH));
                    a.lamp(x, 12);
                }
            }
            case 2 -> { // 2x North Shipwright Guild Quarter
                a.quay(-18, 18, -12, 12, true);
                a.guildhall(-3, false);
                a.house(-13, 3, 1, 2);
                a.house(13, 3, 3, 2);
                a.garden(-13, -7);
                a.garden(13, -7);
                a.market(-5, 8, a.style.bannerA());
                a.market(5, 8, a.style.bannerB());
                a.styleFlourish(-16, 10, SOUTH);
                a.styleFlourish(16, 10, SOUTH);
                for (int x = -16; x <= 16; x += 8) a.lamp(x, 11);
            }
            case 3 -> { // 5x Far-West Dual Warship Slipway Basin
                a.quay(-14, 14, -14, 14, true);
                a.coveredDrydock(-6, 0, 9);
                a.coveredDrydock(7, 0, 9);
                a.bridgeGantry(-12, 12, 11, 13);
                a.tower(-11, -11, 14, true, -1);
                a.styleFlourish(-12, 13, SOUTH);
                a.styleFlourish(12, 13, SOUTH);
            }
            case 4 -> { // 5x Far-East Imperial Fleet Outfitting Basin
                a.quay(-14, 14, -14, 14, true);
                a.navalArsenal(0, -5, 3);
                a.crane(-10, 10, 1);
                a.crane(10, 10, -1);
                a.tower(11, -11, 14, true, 1);
                a.market(-9, 5, a.style.bannerA());
                a.market(9, 5, a.style.bannerB());
                a.garden(0, 9);
                a.styleFlourish(-12, 13, SOUTH);
                a.styleFlourish(12, 13, SOUTH);
            }
            case 5 -> a.seaGateFortress(-1); // 5x South-West Sea-Gate Fortress
            case 6 -> a.seaGateFortress(1);  // 5x South-East Sea-Gate Fortress
            default -> { // 5x Far-North Imperial Admiralty Citadel
                a.quay(-20, 20, -14, 14, true);
                a.guildhall(-4, true);
                a.house(-15, 4, 0, 2);
                a.house(15, 4, 2, 2);
                a.garden(-15, -7);
                a.garden(15, -7);
                a.tower(-17, -11, 15, true, -1);
                a.tower(17, -11, 15, true, 1);
                for (int x = -16; x <= 16; x++) {
                    a.column(x, 1, 5, -14, a.style.stone());
                    if (Math.abs(x) % 2 == 0) a.put(x, 6, -14, a.style.stoneTrim());
                }
                a.styleFlourish(-8, 12, SOUTH);
                a.styleFlourish(8, 12, SOUTH);
            }
        }
        return a;
    }

    /** Extend a piling/foundation column straight down through water/kelp (and optionally shallow air) to solid seabed. */
    static void drivePiling(LevelAccessor level, BlockPos from, BlockState mat, int flags, boolean bridgeAir) {
        int minY = Math.max(level.getMinY() + 1, from.getY() - 56);
        int airLeft = bridgeAir ? 12 : 0;
        BlockPos.MutableBlockPos cur = from.mutable();
        for (int y = from.getY() - 1; y >= minY; y--) {
            cur.setY(y);
            BlockState existing = level.getBlockState(cur);
            if (existing.isSolidRender()) break;
            if (!existing.getFluidState().isEmpty()) {
                level.setBlock(cur, mat, flags);
            } else if (airLeft > 0 && (existing.isAir() || existing.canBeReplaced())) {
                airLeft--;
                level.setBlock(cur, mat, flags);
            } else {
                break;
            }
        }
    }

    /** Place a multi-chunk wing over open water on a live ServerLevel (rejects if chunks unloaded or land blocks deck). */
    boolean placeWing(LevelAccessor level, BlockPos origin) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (var rel : blocks.keySet()) {
            if (rel.getX() < minX) minX = rel.getX();
            if (rel.getX() > maxX) maxX = rel.getX();
            if (rel.getZ() < minZ) minZ = rel.getZ();
            if (rel.getZ() > maxZ) maxZ = rel.getZ();
        }
        // Ensure all spanned chunks are loaded before placing
        for (int cx = (origin.getX() + minX) >> 4; cx <= (origin.getX() + maxX) >> 4; cx++) {
            for (int cz = (origin.getZ() + minZ) >> 4; cz <= (origin.getZ() + maxZ) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) return false;
            }
        }
        // Reject only if solid terrain/build obstructs the quay deck (y == 0)
        int blocked = 0, deckCells = 0;
        for (var rel : blocks.keySet()) {
            if (rel.getY() != 0) continue;
            deckCells++;
            var p = origin.offset(rel);
            if (!level.getWorldBorder().isWithinBounds(p)) return false;
            var cur = level.getBlockState(p);
            if (!cur.isAir() && !cur.is(WATER)) blocked++;
        }
        if (deckCells > 0 && blocked > deckCells / 6) return false;

        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (var entry : blocks.entrySet()) {
            var p = origin.offset(entry.getKey());
            if (p.getY() >= origin.getY() || level.getBlockState(p).is(WATER)) {
                level.setBlock(p, entry.getValue(), flags);
            }
        }
        // Drive every quay piling (y == -5) all the way down through water to the seabed
        for (var entry : blocks.entrySet()) {
            if (entry.getKey().getY() == -5) {
                drivePiling(level, origin.offset(entry.getKey()), entry.getValue(), flags, false);
            }
        }
        for (var entry : blocks.entrySet()) {
            var state = entry.getValue();
            if (state.is(IRON_BARS) || state.is(DARK_OAK_FENCE) || state.is(OAK_FENCE) || state.is(ACACIA_FENCE)
                    || state.is(STONE_BRICK_WALL) || state.is(DEEPSLATE_TILE_WALL) || state.is(ANDESITE_WALL)
                    || state.is(SANDSTONE_WALL) || state.is(Fleet.rail) || state.is(Fleet.mast)) {
                var p = origin.offset(entry.getKey());
                var connected = Block.updateFromNeighbourShapes(state, level, p);
                if (connected != state) level.setBlock(p, connected, flags);
            }
        }
        return true;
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
        // Drive every quay piling (y == -5) all the way down through water to the seabed
        for(var entry:blocks.entrySet()) {
            if(entry.getKey().getY()==-5)
                drivePiling(level,origin.offset(entry.getKey()),entry.getValue(),flags,false);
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


