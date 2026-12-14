package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class BilgeScreen extends LetterScreen {
    private final Ship ship;
    private InkButton patch,bail,charge;
    private int delay,room;

    BilgeScreen(Ship ship) {
        super(Component.translatable("fleet.bilge"));
        this.ship=ship;
    }

    static void setup() {
        var key=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidal_fleet.bilge",GLFW.GLFW_KEY_B,KeyMapping.Category.GAMEPLAY));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while(key.consumeClick()) if(mc.player!=null && mc.screen==null) {
                var ship=Course.aboard(mc.player);
                if(ship!=null && ship.bilge!=null) mc.setScreen(new BilgeScreen(ship));
            }
        });
    }

    private InkButton action(int y,String label,int id) {
        return addRenderableWidget(new InkButton(width/2-132,y,264,Component.translatable(label),false,b -> {
            if(delay==0) {
                ClientPlayNetworking.send(new Maintenance(id+10*(room+1)));
                delay=10;
            }
        }));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override protected void init() {
        int y=height/2;
        for(int s:new int[]{-1,1})
            addRenderableWidget(new InkButton(width/2+(s<0?-133:109),y-79,24,Component.literal(s<0?"<":">"),false,
                b->room=Math.floorMod(room+s,ship.bilge.tanks.size())));
        patch=action(y-18,"fleet.patch",1);
        bail=action(y+6,"fleet.bail",2);
        charge=action(y+30,"fleet.charge",3);
        addRenderableWidget(new InkButton(width/2-132,y+67,264,Component.translatable("gui.done"),true,b->onClose()));
    }

    @Override public void tick() {
        if(minecraft.player==null || Course.aboard(minecraft.player)!=ship) { onClose(); return; }
        room=Math.min(room,ship.bilge.amounts.length-1);
        if(delay>0) delay--;
        patch.active=delay==0 && ship.bilge.holes.stream().anyMatch(p->ship.bilge.tank(p)==room);
        bail.active=delay==0 && ship.bilge.amounts[room]>0;
        charge.active=delay==0 && ship.power()>=0 && ship.power()<=30;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        super.extractRenderState(g,mx,my,delta);
        int x=width/2,y=height/2;
        room=Math.min(room,ship.bilge.amounts.length-1);
        line(g,Component.translatable("fleet.tank",room+1,ship.bilge.amounts.length),x,y-95,WINE);
        var hole=ship.bilge.holes.stream().filter(p->ship.bilge.tank(p)==room).findFirst();
        var status=hole.map(p->Component.translatable("fleet.location",p.getX(),p.getY(),p.getZ()))
            .orElse(Component.translatable("fleet.sealed"));
        line(g,status,x,y-72,hole.isPresent()?WINE:NAVY);
        int pct=(int)Math.ceil(100*ship.bilge.amounts[room]/ship.bilge.limit(room));
        line(g,Component.translatable("fleet.fill",pct),x,y-54,INK);
        g.fill(x-132,y-40,x+132,y-33,0xFF977246);
        g.fill(x-131,y-39,x+131,y-34,0xFFFFE6B8);
        g.fill(x-131,y-39,x-131+262*pct/100,y-34,pct>65?WINE:NAVY);
        line(g,Component.translatable(ship.power()<0?"fleet.nopump":"fleet.seconds",ship.power()),x,y+54,NAVY);
    }
}
