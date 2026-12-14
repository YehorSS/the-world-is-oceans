package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.world.phys.EntityHitResult;
import org.lwjgl.glfw.GLFW;

public final class DeckClient {
    public static void walk(net.minecraft.client.player.LocalPlayer player) {
        if(player.isPassenger() || player.isSleeping() || player.isSpectator()) return;
        var ship=Course.frame(player,true);
        if(ship!=null) ClientPlayNetworking.send(new DeckStep(ship.getId(),player.position(),
            ship.frame().local(player.position())));
    }
    static void setup() {
        var key=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidal_fleet.remove",GLFW.GLFW_KEY_V,KeyMapping.Category.GAMEPLAY));
        ClientTickEvents.END_CLIENT_TICK.register(mc->{while(key.consumeClick()) if(mc.screen==null) use(mc,true);});
    }
    public static boolean use(Minecraft mc,boolean remove) {
        var player=mc.player;
        if(player==null || player.isPassenger() || player.isSpectator() || player.isSleeping()) return false;
        if(CannonScreen.handleClick(remove)) {
            player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            return true;
        }
        var hit=DeckActions.aim(player);
        if(hit==null) return false;
        var state=hit.part().state();
        if(!remove && state.is(Fleet.winch) && !player.isShiftKeyDown()) {
            SailScreen.open(mc,hit.ship());
            return true;
        }
        if(!remove && !state.is(Fleet.wheel) && !state.is(Fleet.anchor) && !state.is(Fleet.bollard)
                && !state.is(Fleet.cannon) && !state.is(net.minecraft.tags.BlockTags.BEDS) && !Cargo.holds(state)
                && !(player.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem)) return false;
        if(mc.hitResult instanceof EntityHitResult other && !(other.getEntity() instanceof Ship)
                && other.getLocation().distanceTo(player.getEyePosition())<hit.distance()) return false;
        if(remove && !hit.ship().ownedBy(player)) return false;
        ClientPlayNetworking.send(new DeckActions(hit.ship().getId(),hit.part().pos(),remove));
        player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return true;
    }
}
