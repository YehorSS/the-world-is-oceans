package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.world.phys.EntityHitResult;
import org.lwjgl.glfw.GLFW;

public final class DeckClient {
    public static void walk(net.minecraft.client.player.LocalPlayer player) {
        if(player.isPassenger() || player.isSleeping() || player.isSpectator() || CannonScreen.manning) return;
        var ship=Course.frame(player,true);
        if(ship!=null) ClientPlayNetworking.send(new DeckStep(ship.getId(),player.position(),
            ship.frame().local(player.position())));
    }
    static void setup() {
        var key=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidal_fleet.remove",GLFW.GLFW_KEY_V,KeyMapping.Category.GAMEPLAY));
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            // Keep carried entities' previous-tick pose (xo/yo/zo/yRotO) aligned with the ship's
            // previous-tick pose regardless of entity tick order, eliminating high-speed 20Hz sawtooth jitter.
            for (var c : Ship.clientCarries) {
                var e = c.entity();
                if (e == mc.player && CannonScreen.manning) continue;
                if (!e.isRemoved() && e.tickCount > c.entityTick()) {
                    e.xo -= c.dx();
                    e.yo -= c.dy();
                    e.zo -= c.dz();
                    if (Math.abs(c.dYaw()) > 0.0001f) e.yRotO -= c.dYaw();
                }
            }
            Ship.clientCarries.clear();
            if (mc.level != null && mc.player != null) {
                for (Ship s : Ship.intersecting(mc.level, mc.player.getBoundingBox().inflate(56))) {
                    if (!s.parts.isEmpty()) SeaVisuals.tickParticles(s, mc.level);
                }
            }
            var b = FleetClient.beacon;
            if (b != null && mc.level != null && mc.player != null && mc.player.tickCount % 4 == 0) {
                for (int dy = 2; dy <= 18; dy += 4) {
                    mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD,
                        b.x() + 0.5, b.y() + dy, b.z() + 0.5, 0, 0.04, 0);
                }
            }
            while(key.consumeClick()) if(mc.screen==null) use(mc,true);
            ShipAudio.tick(mc);
        });
    }
    public static boolean use(Minecraft mc,boolean remove) {
        var player=mc.player;
        if(player==null || player.isPassenger() || player.isSpectator() || player.isSleeping()) return false;
        if(CannonScreen.handleClick(remove)) {
            return true;
        }
        var hit=DeckActions.aim(player);
        if(hit==null) return false;
        if(!remove && hit.ship().voyage>=0) {
            ClientPlayNetworking.send(new DeckActions(hit.ship().getId(),hit.part().pos(),false));
            player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            return true;
        }
        var state=hit.part().state();
        if(!remove && state.is(Fleet.winch) && !player.isShiftKeyDown()) {
            SailScreen.open(mc,hit.ship());
            return true;
        }
        if(!remove && !Helm.isHelm(state) && !state.is(Fleet.anchor) && !state.is(Fleet.bollard)
                && !state.is(Fleet.pump) && !Machinery.isBoilerOrEngine(state)
                && !Cannon.isCannon(state) && !state.is(net.minecraft.tags.BlockTags.BEDS) && !Cargo.interactive(state)
                && !(Sail.isSail(state) || Mast.isMast(state))
                && !(player.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem)) return false;
        if(mc.hitResult instanceof EntityHitResult other && !(other.getEntity() instanceof Ship)
                && other.getLocation().distanceTo(player.getEyePosition())<hit.distance()) return false;
        ClientPlayNetworking.send(new DeckActions(hit.ship().getId(),hit.part().pos(),remove));
        player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return true;
    }
}
