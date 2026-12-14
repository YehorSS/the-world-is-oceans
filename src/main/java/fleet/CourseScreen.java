package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class CourseScreen extends LetterScreen {
    private final Ship ship;
    private int heading;
    CourseScreen(Ship ship) {
        super(Component.translatable("fleet.course"));
        this.ship=ship;
        heading=ship.target();
    }
    static void setup() {
        var key=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidal_fleet.course",GLFW.GLFW_KEY_C,KeyMapping.Category.GAMEPLAY));
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            while(key.consumeClick()) if(mc.player!=null && mc.screen==null) {
                var ship=Course.aboard(mc.player);
                if(ship!=null) mc.setScreen(new CourseScreen(ship));
            }
        });
    }
    private void send(int bearing) {
        ClientPlayNetworking.send(new Course(ship.getId(),bearing));
        onClose();
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override protected void init() {
        int x=width/2,y=height/2;
        for(int i=0;i<8;i++) {
            int chosen=i*45;
            addRenderableWidget(new InkButton(x-138+i*35,y-55,32,Component.translatable("fleet.dir"+i),
                    false,b->heading=chosen));
        }
        for(int sign:new int[]{-1,1}) {
            int a=x+(sign<0?-138:67);
            addRenderableWidget(new InkButton(a,y-29,34,Component.literal(sign<0?"−10":"+10"),false,
                    b->heading=Math.floorMod(heading+sign*10,360)));
            addRenderableWidget(new InkButton(a+37,y-29,34,Component.literal(sign<0?"−1":"+1"),false,
                    b->heading=Math.floorMod(heading+sign,360)));
        }
        for(int i=-1;i<=1;i++) {
            int side=i;
            var title=Component.translatable(i==0?"fleet.downwind":i<0?"fleet.portTack":"fleet.starboardTack");
            addRenderableWidget(new InkButton(x-138+(i+1)*93,y-3,90,title,false,
                    b->heading=ship.wind().tack(side)));
        }
        addRenderableWidget(new InkButton(x-138,y+45,134,Component.translatable("fleet.engage"),true,b->send(heading)));
        addRenderableWidget(new InkButton(x+4,y+45,134,Component.translatable("fleet.stop"),false,b->send(-1)));
    }
    @Override public void tick() {
        if(minecraft.player==null || !ship.isAlive() || Course.aboard(minecraft.player)!=ship) onClose();
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        super.extractRenderState(g,mx,my,delta);
        int x=width/2,y=height/2;
        line(g,title,x,y-95,WINE);
        line(g,SailScreen.windLabel(ship.wind()),x,y-73,NAVY);
        line(g,Component.literal(heading+"°"),x,y-23,INK);
        line(g,SailScreen.forecast(ship,heading,ship.drop(),ship.angle()),x,y+26,ship.wind().headwind(heading)?WINE:NAVY);
        line(g,ship.courseLabel(),x,y+72,INK);
        line(g,Component.translatable("fleet.courseHint"),x,y+86,NAVY);
    }
}
