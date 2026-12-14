package fleet;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class SailScreen extends LetterScreen {
    private final Ship ship;
    private int angle,drop;
    SailScreen(Ship ship) {
        super(Component.translatable("block.tidal_fleet.winch"));
        this.ship=ship;
        angle=ship.angle();
        drop=ship.drop();
    }
    static void open(Minecraft mc,Ship ship) {
        if(ship.canTrim(mc.player)) mc.setScreen(new SailScreen(ship));
        else mc.player.sendOverlayMessage(Component.translatable(ship.hasSails()?"fleet.needwinch":"fleet.noSails"));
    }
    static void setup() {
        var key=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidal_fleet.trim",GLFW.GLFW_KEY_R,KeyMapping.Category.GAMEPLAY));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while(key.consumeClick()) if(mc.player!=null && mc.screen==null) {
                if(CannonScreen.handleReloadKey()) continue;
                var s=Course.aboard(mc.player);
                if(s!=null) open(mc,s);
            }
        });
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        if(minecraft.player==null || !ship.isAlive() || Course.aboard(minecraft.player)!=ship) onClose();
    }
    private void send(int quarters) {
        ClientPlayNetworking.send(new Trim(ship.getId(),quarters,angle));
        onClose();
    }
    @Override protected void init() {
        int x=width/2,y=height/2;
        for(int sign:new int[]{-1,1}) {
            int side=x+(sign<0?-41:111);
            addRenderableWidget(new InkButton(side,y-49,31,Component.literal(sign<0?"−":"+"),false,
                b->drop=Math.clamp(drop+sign,0,4)));
            addRenderableWidget(new InkButton(side,y-23,31,Component.literal(sign<0?"<":">"),false,
                b->angle=Math.clamp(angle+sign*15,-75,75)));
        }
        addRenderableWidget(new InkButton(x-140,y+58,89,Component.translatable("fleet.catch"),false,b->{
            if(ship.wind().headwind(ship.bearing())) return;
            angle=ship.wind().bestYard(ship.bearing());
            if(drop==0) drop=4;
        }));
        addRenderableWidget(new InkButton(x-46,y+58,94,Component.translatable("fleet.settrim"),true,b->send(drop)));
        addRenderableWidget(new InkButton(x+53,y+58,87,Component.translatable("fleet.furl"),false,b->send(0)));
        if(ship.sailDamage()>0)
            addRenderableWidget(new InkButton(x-140,y+80,280,Component.translatable("fleet.repairSails",ship.sailDamage()),false,b->send(-1)));
    }
    private static String decimal(double v) { return String.format(Locale.ROOT,"%.1f",v); }
    static Component windLabel(Sailing.Wind wind) {
        return Component.translatable("fleet.wind",Component.translatable("fleet.dir"+((wind.to()+22)/45%8)),
                wind.to(),decimal(wind.speed()));
    }
    static Component forecast(Ship ship,int heading,int quarters,int angle) {
        var wind=ship.wind();
        if(!ship.hasSails()) return Component.translatable("fleet.noSails");
        if(wind.headwind(heading)) return Component.translatable("fleet.upwind",wind.tack(-1),wind.tack(1));
        if(quarters==0) return Component.translatable("fleet.furled");
        double knots=wind.speedPerTick(heading,angle,ship.area(quarters),ship.mass())*Sailing.KNOTS;
        return Component.translatable("fleet.forecast",decimal(knots),wind.bestYard(heading));
    }
    // Top of the dial is the bow. Air and yard use the same signed angle as the world model.
    private void dial(GuiGraphicsExtractor g,int x,int y) {
        for(int i=-42;i<=42;i++) {
            int w=(int)Math.sqrt(42*42-i*i);
            g.fill(x-w,y+i,x+w+1,y+i+1,GOLD);
            if(w>2) g.fill(x-w+1,y+i,x+w,y+i+1,0xFFFAEAC4);
        }
        for(int a=0;a<360;a+=15) {
            double r=Math.toRadians(a);
            int u=x+(int)Math.round(38*Math.sin(r)),v=y-(int)Math.round(38*Math.cos(r));
            int size=a%90==0?1:0;
            g.fill(u-size,v-size,u+size+1,v+size+1,a==0?WINE:GOLD);
        }
        for(int i=-23;i<=20;i++) {
            int half=Math.min(8,Math.min((i+24)/2,26-i));
            g.fill(x-half,y+i,x+half+1,y+i+1,INK);
            if(half>2) g.fill(x-half+2,y+i,x+half-1,y+i+1,0xFFD19D56);
        }
        g.pose().pushMatrix().translate(x,y).rotate((float)Math.toRadians(ship.wind().relative(ship.bearing())));
        for(int i:new int[]{-16,16}) {
            g.fill(i-1,-21,i+1,23,0xff117883);
            for(int j=0;j<=5;j++) g.fill(i-j,-23+j,i+j+1,-22+j,0xff117883);
        }
        g.pose().popMatrix();
        g.pose().pushMatrix().translate(x,y).rotate((float)Math.toRadians(angle));
        g.fill(-29,-2,30,2,WINE);
        g.fill(-25,-3,26,-2,GOLD);
        g.fill(-25,-3-drop*2,26,-3,0xffFFFADE);
        g.fill(-3,-3,4,4,INK);
        g.fill(-1,-1,2,2,0xffFFD570);
        g.pose().popMatrix();
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        super.extractRenderState(g,mx,my,delta);
        int x=width/2,y=height/2;
        line(g,title,x,y-95,WINE);
        line(g,windLabel(ship.wind()),x,y-73,NAVY);
        dial(g,x-94,y-15);
        line(g,Component.translatable("fleet.drop",drop*25),x+50,y-43,INK);
        line(g,Component.translatable("fleet.angle",angle),x+50,y-17,INK);
        line(g,Component.translatable("fleet.load",decimal(ship.area(drop)),decimal(ship.mass())),x+50,y+7,NAVY);
        line(g,forecast(ship,ship.bearing(),drop,angle),x,y+37,ship.wind().headwind(ship.bearing())?WINE:NAVY);
        if(ship.sailDamage()==0) line(g,Component.translatable("fleet.dial",ship.bearing()),x,y+86,INK);
    }
}
