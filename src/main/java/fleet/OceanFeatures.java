package fleet;

import java.util.*;
import net.fabricmc.fabric.api.biome.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class OceanFeatures extends Feature<NoneFeatureConfiguration> {
    static final int TROPICAL = 0, VOLCANIC = 1, CORAL_REEF = 2, SUNKEN_CITY = 3, OIL_FIELD = 4;

    OceanFeatures() { super(NoneFeatureConfiguration.CODEC); }

    static void setup() {
        var id = Fleet.id("ocean_landmark");
        Registry.register(BuiltInRegistries.FEATURE, id, new OceanFeatures());
        BiomeModifications.addFeature(BiomeSelectors.tag(BiomeTags.IS_OCEAN),
            GenerationStep.Decoration.SURFACE_STRUCTURES, ResourceKey.create(Registries.PLACED_FEATURE, id));
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        var level = ctx.level();
        var center = new BlockPos((ctx.origin().getX() & ~15) + 8, level.getSeaLevel(), (ctx.origin().getZ() & ~15) + 8);
        int cx = center.getX() >> 4, cz = center.getZ() >> 4;
        // One landmark per 32x32 ocean chunk sector (~512 blocks), skipping harbor candidate chunks
        int sx = Math.floorDiv(cx, 32), sz = Math.floorDiv(cz, 32);
        var rng = new SplittableRandom(level.getSeed() ^ (sx * 9182736451L + sz * 1928374657L));
        int targetX = sx * 32 + 4 + rng.nextInt(24);
        int targetZ = sz * 32 + 4 + rng.nextInt(24);
        if (!(level instanceof net.minecraft.server.level.ServerLevel) && (cx != targetX || cz != targetZ)) return false;

        // Require open ocean water at center
        if (!level.getBlockState(center.below()).is(Blocks.WATER) || !level.getBlockState(center).isAir()) return false;
        var harborSite = HarborFeature.site(level.getSeed(), Math.floorDiv(cx, HarborFeature.SECTOR), Math.floorDiv(cz, HarborFeature.SECTOR));
        if (Math.abs(harborSite.x() - cx) <= 2 && Math.abs(harborSite.z() - cz) <= 2) return false;

        int kind = rng.nextInt(5);
        return build(level, center, kind, rng);
    }

    static boolean build(LevelAccessor level, BlockPos center, int kind, SplittableRandom rng) {
        return switch (kind) {
            case TROPICAL -> buildTropical(level, center, rng);
            case VOLCANIC -> buildVolcanic(level, center, rng);
            case CORAL_REEF -> buildCoralReef(level, center, rng);
            case OIL_FIELD -> buildOilField(level, center, rng);
            default -> buildSunkenCity(level, center, rng);
        };
    }

    /** Offshore seabed crude oil deposit with a small surface marker buoy so ships can spot & pump oil. */
    private static boolean buildOilField(LevelAccessor level, BlockPos c, SplittableRandom rng) {
        int bedY = -8;
        for (int dy = -2; dy >= -28; dy--) {
            if (!level.getBlockState(c.offset(0, dy, 0)).is(Blocks.WATER)) { bedY = dy; break; }
        }
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            double d = Math.hypot(dx, dz);
            if (d > 4.2) continue;
            Block b = (d <= 2.6 || rng.nextInt(3) == 0) ? Fleet.oilDeposit : Blocks.BLACKSTONE;
            level.setBlock(c.offset(dx, bedY, dz), b.defaultBlockState(), 2);
            level.setBlock(c.offset(dx, bedY - 1, dz), Blocks.BLACKSTONE.defaultBlockState(), 2);
        }
        // Small steel offshore marker buoy at waterline with a lantern & starter oil/fuel chest
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            level.setBlock(c.offset(dx, 0, dz), Blocks.WAXED_COPPER_BLOCK.defaultBlockState(), 2);
        level.setBlock(c.offset(0, 1, 0), Fleet.oilPump.defaultBlockState(), 2);
        level.setBlock(c.offset(0, 2, 0), Blocks.LANTERN.defaultBlockState(), 2);
        level.setBlock(c.offset(1, 1, 0), Blocks.CHEST.defaultBlockState(), 2);
        if (level.getBlockEntity(c.offset(1, 1, 0)) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Fleet.crudeOilBucket, 1));
            chest.setItem(1, new ItemStack(Fleet.fuelCanister, 2));
            chest.setItem(2, new ItemStack(Fleet.gasCylinder, 1));
        }
        return true;
    }

    private static boolean buildTropical(LevelAccessor level, BlockPos c, SplittableRandom rng) {
        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            double d = Math.hypot(dx, dz);
            if (d > 6.3) continue;
            int top = (int) Math.round(3.2 * (1.0 - d / 6.5));
            for (int y = -4; y <= top; y++) {
                Block b = y == top ? (d < 3.2 ? Blocks.GRASS_BLOCK : Blocks.SAND) : (y < 0 ? Blocks.SANDSTONE : Blocks.SAND);
                level.setBlock(c.offset(dx, y, dz), b.defaultBlockState(), 2);
            }
            HarborPlan.drivePiling(level, c.offset(dx, -4, dz), Blocks.SANDSTONE.defaultBlockState(), 2, false);
        }
        // Two palm trees
        palm(level, c.offset(-2, 3, -1), 1, 0);
        palm(level, c.offset(2, 3, 2), -1, 1);
        level.setBlock(c.offset(1, 3, -2), Blocks.MELON.defaultBlockState(), 2);
        placeTreasure(level, c.offset(0, 2, 0), TROPICAL, rng);
        return true;
    }

    private static void palm(LevelAccessor level, BlockPos base, int leanX, int leanZ) {
        BlockPos top = base;
        for (int i = 0; i < 6; i++) {
            top = base.offset(i >= 3 ? leanX : 0, i, i >= 4 ? leanZ : 0);
            level.setBlock(top, Blocks.JUNGLE_LOG.defaultBlockState(), 2);
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) + Math.abs(dz) <= 3 && (dx == 0 || dz == 0 || Math.abs(dx) == 1 && Math.abs(dz) == 1))
                level.setBlock(top.offset(dx, 1, dz), Blocks.JUNGLE_LEAVES.defaultBlockState(), 2);
        }
        for (var dir : Direction.Plane.HORIZONTAL)
            level.setBlock(top.relative(dir, 2), Blocks.JUNGLE_LEAVES.defaultBlockState(), 2);
    }

    private static boolean buildVolcanic(LevelAccessor level, BlockPos c, SplittableRandom rng) {
        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            double d = Math.hypot(dx, dz);
            if (d > 6.5) continue;
            int h = (int) Math.round(11.5 * (1.0 - d / 6.8));
            boolean crater = d <= 1.9;
            for (int y = -5; y <= h; y++) {
                if (crater && y >= h - 3) {
                    level.setBlock(c.offset(dx, y, dz), (y == h - 3 ? Blocks.LAVA : Blocks.AIR).defaultBlockState(), 2);
                } else {
                    Block b = (d < 2.6 && y == h) ? Blocks.MAGMA_BLOCK
                        : rng.nextInt(14) == 0 ? Blocks.GOLD_ORE
                        : rng.nextInt(8) == 0 ? Blocks.IRON_ORE
                        : rng.nextBoolean() ? Blocks.BASALT : Blocks.BLACKSTONE;
                    level.setBlock(c.offset(dx, y, dz), b.defaultBlockState(), 2);
                }
            }
            HarborPlan.drivePiling(level, c.offset(dx, -5, dz), Blocks.BASALT.defaultBlockState(), 2, false);
        }
        placeTreasure(level, c.offset(4, 2, 0), VOLCANIC, rng);
        return true;
    }

    private static boolean buildCoralReef(LevelAccessor level, BlockPos c, SplittableRandom rng) {
        Block[] corals = {Blocks.BRAIN_CORAL_BLOCK, Blocks.TUBE_CORAL_BLOCK, Blocks.BUBBLE_CORAL_BLOCK,
            Blocks.HORN_CORAL_BLOCK, Blocks.FIRE_CORAL_BLOCK};
        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            double d = Math.hypot(dx, dz);
            if (d > 6.2) continue;
            int top = -1 - rng.nextInt(3);
            for (int y = -6; y <= top; y++) {
                Block b = (y == top && rng.nextInt(9) == 0) ? Blocks.SEA_LANTERN : corals[rng.nextInt(corals.length)];
                level.setBlock(c.offset(dx, y, dz), b.defaultBlockState(), 2);
            }
            HarborPlan.drivePiling(level, c.offset(dx, -6, dz), Blocks.SANDSTONE.defaultBlockState(), 2, false);
        }
        placeTreasure(level, c.offset(0, -2, 0), CORAL_REEF, rng);
        return true;
    }

    private static boolean buildSunkenCity(LevelAccessor level, BlockPos c, SplittableRandom rng) {
        int floorY = -8;
        // Prismarine plaza
        for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
            Block b = (Math.abs(dx) == 5 || Math.abs(dz) == 5) ? Blocks.DARK_PRISMARINE
                : rng.nextInt(4) == 0 ? Blocks.MOSSY_STONE_BRICKS : Blocks.PRISMARINE_BRICKS;
            level.setBlock(c.offset(dx, floorY, dz), b.defaultBlockState(), 2);
            level.setBlock(c.offset(dx, floorY - 1, dz), Blocks.PRISMARINE.defaultBlockState(), 2);
            if ((dx == -5 || dx == 0 || dx == 5) && (dz == -5 || dz == 0 || dz == 5))
                HarborPlan.drivePiling(level, c.offset(dx, floorY - 1, dz), Blocks.DARK_PRISMARINE.defaultBlockState(), 2, false);
        }
        // Four corner temple columns + arches + sea lanterns
        for (int sx : new int[]{-4, 4}) for (int sz : new int[]{-4, 4}) {
            for (int y = 1; y <= 5; y++)
                level.setBlock(c.offset(sx, floorY + y, sz),
                    (y == 5 ? Blocks.SEA_LANTERN : Blocks.PRISMARINE_BRICKS).defaultBlockState(), 2);
        }
        for (int i = -3; i <= 3; i++) {
            level.setBlock(c.offset(i, floorY + 5, -4), Blocks.DARK_PRISMARINE.defaultBlockState(), 2);
            level.setBlock(c.offset(i, floorY + 5, 4), Blocks.DARK_PRISMARINE.defaultBlockState(), 2);
        }
        // Central altar & sunken treasure chest
        level.setBlock(c.offset(0, floorY + 1, 0), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
        placeTreasure(level, c.offset(0, floorY + 2, 0), SUNKEN_CITY, rng);
        return true;
    }

    private static void placeTreasure(LevelAccessor level, BlockPos pos, int kind, SplittableRandom rng) {
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 2);
        if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Fleet.ancientDoubloon, 1 + rng.nextInt(kind == SUNKEN_CITY ? 4 : 2)));
            chest.setItem(1, new ItemStack(Fleet.seaPearl, 1 + rng.nextInt(kind == CORAL_REEF ? 4 : 2)));
            chest.setItem(2, new ItemStack(Fleet.seaAmber, 1 + rng.nextInt(kind == VOLCANIC ? 4 : 2)));
            chest.setItem(3, new ItemStack(Items.EMERALD, 2 + rng.nextInt(4)));
            chest.setItem(4, new ItemStack(Fleet.cannonball, 2 + rng.nextInt(5)));
            if (kind == SUNKEN_CITY) chest.setItem(5, new ItemStack(rng.nextBoolean() ? Fleet.cutlass : Fleet.rapier));
            else chest.setItem(5, new ItemStack(Items.GOLD_INGOT, 3 + rng.nextInt(5)));
        }
    }
}
