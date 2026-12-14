package fleet;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.syncher.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;

/** Network snapshots use the synced block registry. Saves keep named block states. */
final class HullData {
    static final int LIMIT=8192, RADIUS=64, DOWN=24, UP=64, SEARCH=88;
    static final EntityDataSerializer<CompoundTag> SERIALIZER=EntityDataSerializer.forValueType(ByteBufCodecs.COMPOUND_TAG);
    static void register() {
        net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityDataRegistry.register(Fleet.id("hull_data"),SERIALIZER);
    }
    static boolean fits(BlockPos p) {
        return Math.abs(p.getX())<=RADIUS && Math.abs(p.getZ())<=RADIUS && p.getY()>=-DOWN && p.getY()<=UP;
    }
    static int pack(BlockPos p) { return (p.getX()&255)<<16 | (p.getY()&255)<<8 | (p.getZ()&255); }
    static BlockPos unpack(int i) { return new BlockPos((byte)(i>>16),(byte)(i>>8),(byte)i); }

    static CompoundTag encode(List<Part> hull,Collection<BlockPos> gaps) {
        var tag=new CompoundTag();
        int[] data=new int[2*hull.size()];
        int n=0;
        for(var part:hull) {
            data[n++]=pack(part.pos());
            data[n++]=Block.getId(part.state());
        }
        tag.putIntArray("parts",data);
        tag.putIntArray("gaps",gaps.stream().mapToInt(HullData::pack).toArray());
        return tag;
    }
    static List<Part> decode(CompoundTag tag) {
        var data=tag.getIntArray("parts").orElseThrow();
        var result=new ArrayList<Part>(data.length/2);
        for(int i=0;i<data.length;i+=2) result.add(new Part(unpack(data[i]),Block.stateById(data[i+1])));
        return List.copyOf(result);
    }
}
