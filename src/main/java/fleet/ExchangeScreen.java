package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ExchangeScreen extends LetterScreen {
    final Exchange.View view;
    final String[] fields;
    int amount=5;
    ExchangeScreen(Exchange.View view) {
        super(Component.translatable("fleet.exchange"));
        this.view=view;
        fields=view.info().split(",");
    }

    private int num(int i) { return Integer.parseInt(fields[i]); }

    private void button(int action,int x,int y,int w,String key,Object... values) {
        addRenderableWidget(new InkButton(x,y,w,Component.translatable(key,values),action==32 || action==33,b->{
            if(action==0) { amount=amount==5?20:amount==20?100:5; rebuildWidgets(); return; }
            int page=action<0?num(0)+(action==-1?-1:1):0;
            int price=action==32?num(4):amount;
            ClientPlayNetworking.send(new Port.Order(view.desk(),action<0?30:action,
                fields.length>2?fields[2]:"",price,page,""));
            onClose();
        }));
    }

    @Override protected void init() {
        int x=width/2-150,y=height/2;
        if(num(1)>0) {
            button(-1,x,y-37,34,"<");
            button(-2,x+266,y-37,34,">");
            if(num(3)!=0) button(num(3),x+38,y-37,224,"fleet.action"+num(3),num(4));
        }
        button(0,x,y+12,88,"fleet.amount",amount);
        button(31,x+92,y+12,208,"fleet.list");
        button(34,x,y+37,148,"fleet.jobwood");
        button(35,x+152,y+37,148,"fleet.jobfish");
        addRenderableWidget(new InkButton(x,y+64,300,Component.translatable("gui.done"),true,b->onClose()));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        super.extractRenderState(g,mx,my,delta);
        int x=width/2,y=height/2;
        line(g,title.copy().append("  •  ").append(Component.translatable("fleet.wallet",FleetClient.crowns)),x,y-96,WINE);
        if(num(1)==0) line(g,Component.translatable("fleet.empty"),x,y-66,INK);
        else {
            g.item(view.stack(),x-136,y-75);
            if(mx>=x-136 && mx<x-120 && my>=y-75 && my<y-59) g.setTooltipForNextFrame(font,view.stack(),mx,my);
            line(g,Component.literal((num(0)+1)+"/"+num(1)+"   ").append(view.stack().getHoverName())
                .append(" ×"+view.stack().getCount()),x,y-77,INK);
            line(g,Component.translatable("fleet.lot"+num(6),num(7),num(5)),x,y-59,NAVY);
        }
        line(g,Component.translatable("fleet.post"),x,y-3,WINE);
    }
}

