package fleet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

record Part(BlockPos pos, BlockState state) {
    static final Codec<Part> CODEC = RecordCodecBuilder.create(i -> i.group(
        BlockPos.CODEC.fieldOf("pos").forGetter(Part::pos),
        BlockState.CODEC.fieldOf("state").forGetter(Part::state)
    ).apply(i, Part::new));

    Part rotate(int turns) {
        Rotation rotation = Rotation.values()[Math.floorMod(turns, 4)];
        return new Part(pos.rotate(rotation), state.rotate(rotation));
    }

    double volume() {
        if (state.is(Fleet.anchor)) return .32;
        if (Fleet.oarlock != null && state.is(Fleet.oarlock)) return .18;
        if (Fleet.steamBoiler != null && state.is(Fleet.steamBoiler)) return .85;
        if (Machinery.isEngine(state)) return .76;
        if (Fleet.fuelTank != null && state.is(Fleet.fuelTank)) return .80;
        if (Fleet.coalBunker != null && state.is(Fleet.coalBunker)) return .82;
        if (Fleet.fuelPipe != null && state.is(Fleet.fuelPipe)) return .12;
        if (Fleet.driveShaft != null && state.is(Fleet.driveShaft)) return .18;
        if (Fleet.paddleWheel != null && state.is(Fleet.paddleWheel)) return .48;
        if (Machinery.isScrewPropeller(state)) return .28;
        if (Fleet.smokestack != null && state.is(Fleet.smokestack)) return .30;
        if (Fleet.exhaustPipe != null && state.is(Fleet.exhaustPipe)) return .14;
        if (Fleet.cargoCrate != null && state.is(Fleet.cargoCrate)) return .90;
        if (state.is(Fleet.cutwater)) return .92;
        if (state.is(Fleet.figurehead)) return .55;
        if (Cannon.isCannon(state)) return .55;
        if (state.is(Fleet.rudder)) return .35;
        if (state.is(BlockTags.BEDS)) return .42;
        if (state.is(net.minecraft.world.level.block.Blocks.CHEST)) return .72;
        if (state.is(Fleet.harborSign)) return 0.14;
        if (state.is(Fleet.bollard)) return 0.2;
        if (state.is(Fleet.shroud)) return 0.01;
        if (state.is(Fleet.rail)) return 0.16;
        if (Sail.isSail(state)) return 0.02;
        if (Mast.isMast(state) || state.is(Fleet.spire)) return 0.1;
        if (state.is(BlockTags.WOODEN_FENCES)) return 0.18;
        if (state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.WOODEN_DOORS)
            || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WOOL_CARPETS)
            || state.is(net.minecraft.world.level.block.Blocks.LANTERN)
            || state.is(net.minecraft.world.level.block.Blocks.SOUL_LANTERN)
            || state.is(net.minecraft.world.level.block.Blocks.TORCH)
            || state.is(net.minecraft.world.level.block.Blocks.WALL_TORCH)
            || state.is(net.minecraft.world.level.block.Blocks.LADDER)
            || state.is(net.minecraft.world.level.block.Blocks.GLASS_PANE)) return 0.08;
        if (state.is(BlockTags.WOODEN_STAIRS)) return 0.75;
        if (state.is(BlockTags.WOODEN_SLABS) && !doubleSlab()) return 0.5;
        return 1;
    }

    private boolean doubleSlab() {
        return state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE)
            == net.minecraft.world.level.block.state.properties.SlabType.DOUBLE;
    }

    double mass() {
        if (state.is(Fleet.anchor)) return 1.35;
        if (Fleet.oarlock != null && state.is(Fleet.oarlock)) return 0.14;
        if (Fleet.steamBoiler != null && state.is(Fleet.steamBoiler)) return 1.45;
        if (Machinery.isEngine(state)) return 1.05;
        if (Fleet.fuelTank != null && state.is(Fleet.fuelTank)) return 0.55;
        if (Fleet.coalBunker != null && state.is(Fleet.coalBunker)) return 0.65;
        if (Fleet.fuelPipe != null && state.is(Fleet.fuelPipe)) return 0.08;
        if (Fleet.driveShaft != null && state.is(Fleet.driveShaft)) return 0.16;
        if (Fleet.paddleWheel != null && state.is(Fleet.paddleWheel)) return 0.38;
        if (Machinery.isScrewPropeller(state)) return 0.36;
        if (Fleet.smokestack != null && state.is(Fleet.smokestack)) return 0.20;
        if (Fleet.exhaustPipe != null && state.is(Fleet.exhaustPipe)) return 0.10;
        if (Fleet.cargoCrate != null && state.is(Fleet.cargoCrate)) return 1.60;
        if (state.is(Fleet.cutwater)) return 0.36;
        if (state.is(Fleet.figurehead)) return 0.24;
        if (Cannon.isCannon(state)) return 0.65;
        if (state.is(Fleet.rudder)) return 0.22;
        if (state.is(BlockTags.BEDS)) return .15;
        if (state.is(net.minecraft.world.level.block.Blocks.FURNACE)) return 1.4;
        if (state.is(Fleet.harborSign)) return 0.08;
        if (state.is(Fleet.bollard)) return 0.36;
        if (state.is(net.minecraft.world.level.block.Blocks.IRON_BLOCK)) return 3.5;
        if (state.is(net.minecraft.world.level.block.Blocks.OBSIDIAN)) return 2.4;
        if (state.is(Fleet.shroud)) return 0.02;
        if (state.is(Fleet.rail)) return 0.11;
        if (Sail.isSail(state)) return 0.035;
        if (Mast.isMast(state)) return 0.12;
        if (state.is(Fleet.spire)) return 0.08;
        if (state.is(BlockTags.WOOL)) return 0.08;
        if (state.is(BlockTags.WOODEN_SLABS) && doubleSlab()) return 0.48;
        if (state.is(BlockTags.WOODEN_FENCES) || state.is(BlockTags.WOODEN_SLABS)) return 0.24;
        if (state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.WOODEN_DOORS)
            || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WOOL_CARPETS)
            || state.is(net.minecraft.world.level.block.Blocks.LANTERN)
            || state.is(net.minecraft.world.level.block.Blocks.SOUL_LANTERN)
            || state.is(net.minecraft.world.level.block.Blocks.TORCH)
            || state.is(net.minecraft.world.level.block.Blocks.WALL_TORCH)
            || state.is(net.minecraft.world.level.block.Blocks.LADDER)
            || state.is(net.minecraft.world.level.block.Blocks.GLASS_PANE)) return 0.08;
        return 0.5;
    }

    boolean seals() {
        if (state.is(Fleet.cutwater)) return true;
        if (state.is(BlockTags.WOODEN_STAIRS) || state.is(BlockTags.WOODEN_SLABS)
            || state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.WOODEN_DOORS)) return true;
        return volume()==1 && !(state.getBlock() instanceof Furniture) && !Cargo.holds(state);
    }

    static boolean allowed(BlockState s) {
        if(!s.getFluidState().isEmpty() && !s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED))
            return false;
        if(s.hasBlockEntity()) return Cargo.holds(s) || Cargo.interactive(s) || s.is(BlockTags.BEDS);
        return
            (s.is(net.minecraft.world.level.block.Blocks.IRON_BLOCK) || s.is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
            || s.is(net.minecraft.world.level.block.Blocks.COPPER_BLOCK) || s.is(net.minecraft.world.level.block.Blocks.WAXED_COPPER_BLOCK)
            || s.is(net.minecraft.world.level.block.Blocks.IRON_BARS) || s.is(net.minecraft.world.level.block.Blocks.IRON_CHAIN)
            || s.getBlock() instanceof Furniture || Machinery.isConduit(s) || Sail.isSail(s) || Mast.isMast(s) || s.is(Fleet.spire)
            || Cargo.interactive(s)
            || s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(BlockTags.WOOL) || s.is(BlockTags.WOOL_CARPETS)
            || s.is(BlockTags.WOODEN_FENCES) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOODEN_STAIRS)
            || s.is(BlockTags.WOODEN_TRAPDOORS) || s.is(BlockTags.WOODEN_DOORS) || s.is(BlockTags.FENCE_GATES)
            || s.is(net.minecraft.world.level.block.Blocks.LANTERN) || s.is(net.minecraft.world.level.block.Blocks.SOUL_LANTERN)
            || s.is(net.minecraft.world.level.block.Blocks.TORCH) || s.is(net.minecraft.world.level.block.Blocks.WALL_TORCH)
            || s.is(net.minecraft.world.level.block.Blocks.LADDER)
            || s.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE)
            || s.is(net.minecraft.world.level.block.Blocks.GLASS) || s.is(net.minecraft.world.level.block.Blocks.GLASS_PANE));
    }
}




