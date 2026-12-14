package fleet;

import com.mojang.blaze3d.vertex.*;
import java.util.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** Data copied during extraction, in ship-local coordinates. */
final class DeckVisuals {
    record Quad(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int tint) {}
    private final List<Quad> quads=new ArrayList<>();
    private static Vec3 top(Ship s,BlockPos p) { return DeckLayout.local(s.point(p).add(0,.52,0),s.position(),s.getYRot()); }
    private void rod(Vec3 a,Vec3 b,double radius,int color) {
        var axis=b.subtract(a).normalize();
        if(axis.lengthSqr()<.5) return;
        var u=axis.cross(Math.abs(axis.y)>.9?new Vec3(1,0,0):new Vec3(0,1,0)).normalize().scale(radius);
        var v=axis.cross(u);
        var sides=new Vec3[]{u,v,u.scale(-1),v.scale(-1)};
        for(int i=0;i<4;i++) {
            var left=sides[i]; var right=sides[(i+1)%4];
            quads.add(new Quad(a.add(left),b.add(left),b.add(right),a.add(right),color));
        }
    }
    private void cable(Vec3 start,Vec3 end,boolean chain,double sag) {
        int n=Math.clamp((int)Math.ceil(start.distanceTo(end)*5),1,650);
        var prev=start;
        for(int i=1;i<=n;i++) {
            double k=(double)i/n;
            var at=start.lerp(end,k).add(0,-sag*4*k*(1-k),0);
            rod(prev,at,chain?(i%2==0?.064:.043):.043,chain?(i%2==0?0xff454758:0xff9aa0a8):
                    (i%2==0?0xffc6904e:0xff966033));
            prev=at;
        }
    }
    void extract(Ship ship,float delta) {
        quads.clear();
        var cam=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().position();
        if(ship.position().distanceToSqr(cam)>72*72) return;
        SeaVisuals.extract(ship,delta,quads);
        var moor=ship.mooring;
        if(moor.anchor!=null) {
            var bow=top(ship,moor.hawse);
            Vec3 iron=DeckLayout.local(moor.iron,ship.position(),ship.getYRot());
            cable(top(ship,moor.anchor),bow,true,0);
            cable(bow,iron.add(0,.68,0),true,0);
            int black=0xff4a4b55;
            rod(iron,iron.add(0,.78,0),.1,black);
            rod(iron.add(-.28,.6,0),iron.add(.28,.6,0),.07,0xffb59053);
            for(int i:new int[]{-1,1}) {
                rod(iron,iron.add(i*.32,.12,0),.1,black);
                rod(iron.add(i*.32,.12,0),iron.add(i*.39,.3,0),.08,black);
            }
        }
        if(moor.shore!=null) {
            Vec3 start=top(ship,moor.bollard);
            Vec3 end=DeckLayout.local(moor.shore.getCenter(),ship.position(),ship.getYRot());
            cable(start,end,false,Math.clamp((moor.rope-start.distanceTo(end))*.43,0,.8));
        }
        if(ship.bilge==null) return;
        var wet=ship.bilge.wet;
        wet.forEach((p,h)->{
            double x=p.getX()-.5,z=p.getZ()-.5,y=ship.height(p),surface=y+h;
            if(h<.99999 || !wet.containsKey(p.above())) {
                var a=new Vec3(x,surface,z);
                int alpha=0x9a000000;
                int tint=alpha | ((p.getX()+p.getZ())%2==0?0x338cce:0x3089c7);
                quads.add(new Quad(a,a.add(0,0,1),a.add(1,0,1),a.add(1,0,0),tint));
            }
            for(var side:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var near=p.relative(side);
                double low=Math.max(y,ship.height(near)+wet.getOrDefault(near,0d));
                if(!wet.containsKey(near)) low=y;
                if(low>=surface-.001) continue;
                Vec3 middle=new Vec3(x+.5+side.getStepX()*.5,low,z+.5+side.getStepZ()*.5);
                var a=middle.add(side.getStepZ()*.5,0,side.getStepX()*.5);
                var b=middle.add(-side.getStepZ()*.5,0,-side.getStepX()*.5);
                quads.add(new Quad(a,b,b.add(0,surface-low,0),a.add(0,surface-low,0),0x823170b9));
            }
        });
    }
    private static void vertex(VertexConsumer out,PoseStack.Pose pose,Vec3 pos,int color,float u,float v,int light) {
        out.addVertex(pose,(float)pos.x,(float)pos.y,(float)pos.z).setColor(color).setUv(u,v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
    }
    void draw(PoseStack stack,SubmitNodeCollector out,int light) {
        if(quads.isEmpty()) return;
        var frozen=List.copyOf(quads);
        out.submitCustomGeometry(stack,RenderTypes.entityTranslucent(Identifier.withDefaultNamespace("textures/block/white_wool.png")),
            (pose,vertices)->{
                for(var q:frozen) {
                    vertex(vertices,pose,q.a,q.tint,0,0,light);
                    vertex(vertices,pose,q.b,q.tint,0,1,light);
                    vertex(vertices,pose,q.c,q.tint,1,1,light);
                    vertex(vertices,pose,q.d,q.tint,1,0,light);
                }
            });
    }
}
