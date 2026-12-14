package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Client-side state for first-person mouse-aimed cannon control (LMB/RMB fire, R reload, Shift leave). */
final class CannonScreen {
    static boolean manning;
    static boolean loaded;

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Cannon.Sync.TYPE, (msg, ctx) -> {
            manning = msg.active();
            loaded = msg.loaded();
        });
    }

    static boolean handleClick(boolean attack) {
        if (!manning) return false;
        if (attack || loaded) {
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
