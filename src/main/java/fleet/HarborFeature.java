package fleet;

import java.util.*;
import net.fabricmc.fabric.api.biome.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class HarborFeature extends Feature<NoneFeatureConfiguration> {
    static final ResourceKey<net.minecraft.world.level.levelgen.NoiseGeneratorSettings> ARCHIPELAGO =
        ResourceKey.create(Registries.NOISE_SETTINGS,Fleet.id("archipelago"));

    HarborFeature() { super(NoneFeatureConfiguration.CODEC); }

    static void setup() {
        var id = Fleet.id("harbor");
        Registry.register(BuiltInRegistries.FEATURE, id, new HarborFeature());
        BiomeModifications.addFeature(BiomeSelectors.tag(BiomeTags.IS_OCEAN)
            .or(BiomeSelectors.tag(BiomeTags.IS_BEACH)).or(BiomeSelectors.tag(BiomeTags.IS_RIVER)),
            GenerationStep.Decoration.SURFACE_STRUCTURES, ResourceKey.create(Registries.PLACED_FEATURE,id));
    }

    // One faction harbor/fortress per 36x36-chunk sea sector (~576 blocks) -> ~0.3% ocean surface coverage.
    static final int SECTOR = 36;
    record Site(int x,int z,int rank) {}
    static Site site(long seed,int sectorX,int sectorZ) {
        var rng=new SplittableRandom(seed ^ (sectorX*341873128712L + sectorZ*132897987541L));
        int x=sectorX*SECTOR+5+rng.nextInt(SECTOR-10);
        int z=sectorZ*SECTOR+5+rng.nextInt(SECTOR-10);
        int roll=rng.nextInt(100);
        return new Site(x,z,roll<15?2:roll<45?3:roll<80?4:5);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        var level = ctx.level();
        var center = new BlockPos((ctx.origin().getX() & ~15)+8, level.getSeaLevel(), (ctx.origin().getZ() & ~15)+8);
        boolean islands=ctx.chunkGenerator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator noise
            && noise.stable(ARCHIPELAGO);
        int tier;
        if (islands && !(level instanceof net.minecraft.server.level.ServerLevel)) {
            int cx=center.getX()>>4,cz=center.getZ()>>4;
            var candidate=site(level.getSeed(),Math.floorDiv(cx,SECTOR),Math.floorDiv(cz,SECTOR));
            if(candidate.x()!=cx || candidate.z()!=cz) return false;
            tier=candidate.rank();
        } else {
            if (!(level instanceof net.minecraft.server.level.ServerLevel) && ctx.random().nextInt(SECTOR * SECTOR)!=0) return false;
            int roll=ctx.random().nextInt(100);
            tier=roll<20?2:roll<60?3:roll<88?4:5;
        }
        for (int size=tier;size>=1;size--)
            if (build(level, center, size)) return true;
        return false;
    }

    /** Deterministic shipyard scale: 1 = standard (~45%), 2 = 2x Grand Shipyard (~35%), 5 = 5x Imperial Megadock (~20%). */
    static int scaleFor(long seed, BlockPos pos) {
        long h = seed ^ (pos.getX() * 341873128712L) ^ (pos.getZ() * 132897987541L);
        int roll = Math.floorMod((int) (h ^ (h >>> 32)), 100);
        return roll < 45 ? 1 : roll < 80 ? 2 : 5;
    }

    /** Architectural style 0..3 (Nordic, Azure, Sun, Corsair) combining kingdom culture with harbor variation. */
    static int styleFor(BlockPos pos) {
        return Math.floorMod(Kingdoms.cultureAt(pos) + Math.floorDiv(pos.getX(), 192) + Math.floorDiv(pos.getZ(), 192), 4);
    }

    static boolean build(LevelAccessor level, BlockPos center, int tier) {
        int culture = styleFor(center);
        boolean ok = HarborPlan.port(tier, culture).place(level, center, false);
        if (ok && !(level instanceof net.minecraft.server.level.ServerLevel)
                && level.getBlockState(center.offset(0, 0, -24)).isSolidRender()) {
            Kingdoms.buildCoastalRoad(level, center, Kingdoms.cultureAt(center));
        }
        return ok;
    }
}
