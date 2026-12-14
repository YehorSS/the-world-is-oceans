package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;

/** Client-side state for first-person mouse-aimed cannon control (LMB/RMB fire, R reload, Shift leave). */
final class CannonScreen {
    static boolean manning;
    static boolean loaded;
    static int shipId = -1;
    static BlockPos cannonPos = BlockPos.ZERO;
    static float recoil;

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Cannon.Sync.TYPE, (msg, ctx) -> {
            manning = msg.active();
            loaded = msg.loaded();
            shipId = msg.shipId();
            cannonPos = msg.pos();
            if (!manning) recoil = 0f;
        });
    }

    static boolean isManning(int id, BlockPos pos) {
        return manning && shipId == id && cannonPos.equals(pos);
    }

    static float sampleRecoil() {
        float r = recoil;
        recoil = Math.max(0f, recoil * 0.86f - 0.01f);
        return r;
    }

    static boolean handleClick(boolean attack) {
        if (!manning) return false;
        if (attack || loaded) {
            if (loaded) recoil = 1.0f;
            ClientPlayNetworking.send(new Cannon.Action(2)); // FIRE along mouse look
        } else {
            ClientPlayNetworking.send(new Cannon.Action(1)); // LOAD cannonball
        }
        return true;
    }

    static boolean handleReloadKey() {
        if (!manning) return false;
        ClientPlayNetworking.send(new Cannon.Action(1));
        return true;
    }
}
