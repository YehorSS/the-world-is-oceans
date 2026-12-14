package fleet.mixin;

import fleet.DeckPhysics;
import fleet.DeckStep;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class DeckStepMixin {
    @Shadow public ServerPlayer player;

    @Inject(method="handleMovePlayer", at=@At("HEAD"))
    private void fleetMoveStart(ServerboundMovePlayerPacket move, CallbackInfo ci) {
        DeckPhysics.pushSuppress();
    }

    @Inject(method="handleMovePlayer", at=@At("RETURN"))
    private void fleetMoveEnd(ServerboundMovePlayerPacket move, CallbackInfo ci) {
        DeckPhysics.popSuppress();
    }

    @ModifyVariable(method="handleMovePlayer",argsOnly=true,at=@At(value="INVOKE",
        target="Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getX(D)D",ordinal=0))
    private ServerboundMovePlayerPacket fleetStep(ServerboundMovePlayerPacket move) {
        return DeckStep.project(player,move);
    }
}
