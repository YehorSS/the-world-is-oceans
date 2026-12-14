package fleet;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.Random;

abstract class LetterScreen extends Screen {
    static final int INK=0xFF3B251C, WINE=0xFF862E25, NAVY=0xFF183D46, GOLD=0xFFB88A49;

    LetterScreen(Component title) { super(title); }

    protected void line(GuiGraphicsExtractor g,Component text,int x,int y,int color) {
        g.text(font,text,x-font.width(text)/2,y,color,false);
    }

    private static void frame(GuiGraphicsExtractor g,int l,int t,int r,int b,int color) {
        g.fill(l,t,r,t+1,color);
        g.fill(l,b-1,r,b,color);
        g.fill(l,t,l+1,b,color);
        g.fill(r-1,t,r,b,color);
    }

    private static void stamp(GuiGraphicsExtractor g,int x,int y) {
        for(int i=0;i<20;i++) {
            g.fill(x-6-i/4,y+i,x-1-i/4,y+i+1,0xFF842B23);
            g.fill(x+1+i/4,y+i,x+6+i/4,y+i+1,0xFFA0372B);
        }
        for(int r : new int[]{13,12,10,9}) {
            int color=switch(r) { case 13->0xFF5C241D; case 12->0xFFB8412B; case 10->0xFFDE7850; default->0xFF922D24; };
            for(int i=-r;i<=r;i++){
                int w=(int)Math.sqrt(r*r-i*i);
                g.fill(x-w,y+i,x+w+1,y+i+1,color);
            }
        }
        int gold=0xFFFFDB93;
        frame(g,x-2,y-7,x+3,y-2,gold);
        g.fill(x-1,y-3,x+2,y+7,gold);
        g.fill(x-5,y-1,x+6,y,gold);
        for(int i=0;i<5;i++){
            g.fill(x-6+i,y+2+i,x-4+i,y+4+i,gold);
            g.fill(x+5-i,y+2+i,x+7-i,y+4+i,gold);
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        int x=width/2,y=height/2,w=Math.min(172,x-2),h=111;
        g.fill(x-w+1,y-h+5,x+w+5,y+h+6,0x770D0F14);
        g.fill(x-w-2,y-h+3,x+w-2,y+h+3,0xFFB99359);
        g.fillGradient(x-w,y-h,x+w,y+h,0xFFF9E7BC,0xFFEAC88D);
        var random=new Random(1805);
        for(int i=0;i<265;i++) {
            int a=x-w+random.nextInt(2*w-8),b=y-h+random.nextInt(h*2);
            g.fill(a,b,a+1+random.nextInt(7),b+1,i%3==0?0x22FFFFFF:0x11542A18);
        }
        for(int i=-55;i<=59;i+=14) g.fill(x-w+11,y+i,x+w-11,y+i+1,0x185D3D24);
        frame(g,x-w,y-h,x+w,y+h,0xFF573622);
        frame(g,x-w+4,y-h+4,x+w-4,y+h-4,GOLD);
        frame(g,x-w+7,y-h+7,x+w-7,y+h-7,0xFF956436);
        for(int side:new int[]{-1,1}) for(int vertical:new int[]{-1,1}){
            int a=x+side*(w-7),b=y+vertical*(h-7);
            g.fill(a-3,b-3,a+4,b+4,WINE);
            g.fill(a-1,b-1,a+2,b+2,0xFFFFDB93);
        }
        g.fill(x-w+23,y-84,x+w-23,y-83,GOLD);
        g.fill(x-w+23,y-82,x+w-23,y-81,0x887D5429);
        // Compass rose printed in the margin.
        int a=x-w+24,b=y-92;
        for(int i=-8;i<=8;i++) {
            int r=(8-Math.abs(i))/3;
            g.fill(a-r,b+i,a+r+1,b+i+1,i<0?WINE:NAVY);
            g.fill(a+i,b-r,a+i+1,b+r+1,i<0?NAVY:WINE);
        }
        stamp(g,x+w-23,y-97);
        super.extractRenderState(g,mx,my,delta);
    }

    static class InkButton extends Button {
        private final boolean emphasis;
        InkButton(int x,int y,int width,Component text,boolean emphasis,OnPress handler) {
            super(x,y,width,20,text,handler,DEFAULT_NARRATION);
            this.emphasis=emphasis;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            int l=getX(),t=getY(),r=l+getWidth(),b=t+getHeight();
            boolean hot=active && isHoveredOrFocused();
            int color=hot?WINE:emphasis?NAVY:0x55FFF2CE;
            g.fill(l+1,t+1,r-1,b-1,color);
            frame(g,l,t,r,b,hot?0xFF5D171B:emphasis?0xFF1E2E30:0xFFBA8D53);
            if(hot || emphasis) {
                g.fill(l+3,t+8,l+6,t+11,0xFFFFD88B);
                g.fill(r-6,t+8,r-3,t+11,0xFFFFD88B);
            }
            var font=Minecraft.getInstance().font;
            var text=getMessage();
            float scale=Math.min(1f,(getWidth()-14f)/Math.max(1,font.width(text)));
            g.pose().pushMatrix().translate((l+r)*0.5f,t+10f).scale(scale,scale);
            g.text(font,text,-font.width(text)/2,-4,!active?0xFF927955:hot||emphasis?0xFFFFE9B5:INK,false);
            g.pose().popMatrix();
        }
    }
}

