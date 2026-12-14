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

    // One candidate per 8x8-chunk sea sector. The margins separate neighboring ports.
    record Site(int x,int z,int rank) {}
    static Site site(long seed,int sectorX,int sectorZ) {
        var rng=new SplittableRandom(seed ^ (sectorX*341873128712L + sectorZ*132897987541L));
        int x=sectorX*8+1+rng.nextInt(6);
        int z=sectorZ*8+1+rng.nextInt(6);
        int roll=rng.nextInt(100);
        return new Site(x,z,roll<36?1:roll<64?2:roll<82?3:roll<95?4:5);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        var level = ctx.level();
        var center = new BlockPos((ctx.origin().getX() & ~15)+8, level.getSeaLevel(), (ctx.origin().getZ() & ~15)+8);
        boolean islands=ctx.chunkGenerator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator noise
            && noise.stable(ARCHIPELAGO);
        int tier;
        if (islands && !(level instanceof net.minecraft.server.level.ServerLevel)) {
            int cx=center.getX()>>4,cz=center.getZ()>>4;
            var candidate=site(level.getSeed(),cx>>3,cz>>3);
            if(candidate.x()!=cx || candidate.z()!=cz) return false;
            tier=candidate.rank();
        } else {
            if (!(level instanceof net.minecraft.server.level.ServerLevel) && ctx.random().nextInt(360)!=0) return false;
            int roll=ctx.random().nextInt(100);
            tier=roll<50?1:roll<80?2:3;
        }
        for (int size=tier;size>=1;size--)
            if (build(level, center, size)) return true;
        return false;
    }

    static boolean build(LevelAccessor level, BlockPos center, int tier) {
        int culture = Kingdoms.cultureAt(center);
        boolean ok = HarborPlan.port(tier, culture).place(level, center, false);
        if (ok && !(level instanceof net.minecraft.server.level.ServerLevel)
                && level.getBlockState(center.offset(0, 0, -24)).isSolidRender()) {
            Kingdoms.buildCoastalRoad(level, center, culture);
        }
        return ok;
    }
}
