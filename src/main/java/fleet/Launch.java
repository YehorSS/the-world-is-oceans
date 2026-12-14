package fleet;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

record Launch(BlockPos pos) implements CustomPacketPayload {
    static final Type<Launch> TYPE = new Type<>(Fleet.id("launch"));
    static final StreamCodec<RegistryFriendlyByteBuf, Launch> CODEC =
        StreamCodec.composite(BlockPos.STREAM_CODEC, Launch::pos, Launch::new);
    @Override public Type<Launch> type() { return TYPE; }
}
