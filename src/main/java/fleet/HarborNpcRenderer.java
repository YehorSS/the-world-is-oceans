package fleet;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

final class HarborNpcRenderer extends HumanoidMobRenderer<HarborNpc,HarborNpcRenderer.State,HarborNpcRenderer.Model> {
    static final class State extends HumanoidRenderState { int look; }
    private static final Identifier[] SKINS=new Identifier[HarborNpc.Job.ALL.length*2];
    static {
        for(int i=0;i<SKINS.length;i++) SKINS[i]=Fleet.id("textures/entity/harbor/"+i+".png");
    }
    HarborNpcRenderer(EntityRendererProvider.Context context) { super(context,new Model(),.42f); }
    @Override public State createRenderState() { return new State(); }
    @Override public Identifier getTextureLocation(State state) { return SKINS[state.look]; }
    @Override public void extractRenderState(HarborNpc npc,State state,float partial) {
        super.extractRenderState(npc,state,partial);
        state.look=npc.look();
    }

    static final class Model extends HumanoidModel<State> {
        Model() { super(make()); }
        // The lower half of each atlas contains swatches for the 3D clothing.
        private static void box(CubeListBuilder part,int color,float x,float y,float z,float w,float h,float d) {
            part.texOffs(color%2*64,32+color/2*16).addBox(x,y,z,w,h,d);
        }
        private static ModelPart make() {
            var mesh=HumanoidModel.createMesh(CubeDeformation.NONE,0);
            var head=mesh.getRoot().getChild("head");
            var body=mesh.getRoot().getChild("body");
            var hair=CubeListBuilder.create();
            box(hair,4,-3.6f,-6,3,7,9,2);
            box(hair,4,-2,-1,4,4,6,2);
            box(hair,2,-2.1f,2,4,4.2f,1,2.1f);
            head.addOrReplaceChild("queue",hair,PartPose.ZERO);
            for(var job:HarborNpc.Job.ALL) {
                var hat=CubeListBuilder.create();
                var coat=CubeListBuilder.create();
                switch(job) {
                    case SHIPWRIGHT -> {
                        box(hat,3,-4.6f,-7,-4.5f,9.2f,2,9);
                        for(int x:new int[]{-4,1}) {
                            box(hat,2,x,-7.7f,-5,3,3,1);
                            box(hat,9,x+.5f,-7.2f,-5.2f,2,2,.5f);
                        }
                        box(coat,3,-3,3,-2.4f,6,10,1);
                        box(coat,6,-3.1f,8,-2.7f,6.2f,2,1);
                        box(coat,2,-2,7,-3,1,4,1);
                        box(coat,9,1,6,-3,1,5,1);
                    }
                    case MERCHANT -> {
                        box(hat,8,-5,-9,-5,10,3,10);
                        box(hat,1,-4,-10,-4,8,2,8);
                        box(hat,2,-1,-8,-5.4f,2,2,1);
                        box(hat,1,-4.9f,-6,1,1,8,2);
                        box(coat,1,-4.3f,9,-2.3f,8.6f,4,4.6f);
                        box(coat,3,1,8,-3.2f,3,3,1);
                        box(coat,2,2,9,-3.4f,1,1,1);
                    }
                    case CLERK -> {
                        box(hat,8,-4.6f,-8,-4.6f,9.2f,2,9.2f);
                        box(hat,1,-4,-9,-4,8,1,8);
                        box(hat,2,-4,-6.5f,-4.8f,8,.6f,1);
                        box(hat,5,3,-11,-3,1,5,1);
                        box(hat,5,4,-12,-3,1,3,1);
                        box(coat,5,-3,-.4f,-2.4f,6,2,1);
                        box(coat,1,-1,1,-2.6f,2,3,1);
                    }
                    case SAILOR -> {
                        box(hat,5,-4.6f,-8.4f,-4.6f,9.2f,2.4f,9.2f);
                        box(hat,8,-4.7f,-6.8f,-4.7f,9.4f,1,9.4f);
                        box(hat,1,-1,-9.5f,-1,2,1.5f,2);
                        box(coat,1,-4.1f,0,-2.5f,8.2f,1.6f,5);
                        box(coat,1,-1,1,-2.8f,2,3,1);
                    }
                    case BROKER -> {
                        box(hat,8,-5,-7,-5,10,1,10);
                        box(hat,8,-4.1f,-11,-4.1f,8.2f,4,8.2f);
                        box(hat,1,-4.3f,-8.6f,-4.3f,8.6f,1.6f,8.6f);
                        box(hat,2,-3.8f,-4.5f,-4.6f,3,3,.6f);
                        box(hat,9,-3.3f,-4,-4.8f,2,2,.5f);
                        box(coat,8,-4,6,1.8f,8,9,1);
                        box(coat,1,-2,1,-2.4f,4,1.5f,1);
                    }
                    case KEEPER -> {
                        box(hat,8,-5.5f,-6.8f,-5.5f,11,1,11);
                        box(hat,8,-4.6f,-9,-4.6f,9.2f,3,9.2f);
                        box(hat,6,-4.7f,-7.4f,-4.7f,9.4f,.7f,9.4f);
                        box(coat,8,-4.5f,-.2f,-2.5f,9,3,5);
                        box(coat,6,-1.5f,5,-3,3,4,1);
                        box(coat,2,-1,6,-3.2f,2,2,.5f);
                    }
                    case CAPTAIN -> {
                        box(hat,8,-5.8f,-7,-5,11.6f,1,10);
                        box(hat,8,-4.4f,-9,-4.3f,8.8f,2,8.6f);
                        box(hat,8,-5.8f,-9,-5,11.6f,2,1);
                        box(hat,2,-5.8f,-9.4f,-5.1f,11.6f,.6f,1);
                        box(hat,2,-1,-9.4f,-5.3f,2,3,1);
                        for(int s:new int[]{-1,1}) {
                            box(hat,8,s<0?-5.8f:4.8f,-8.5f,-4,1,2,7);
                            box(coat,2,s<0?-5:2,-.4f,-2.4f,3,1.3f,4.8f);
                        }
                        box(hat,5,4,-11,0,1.5f,4,2);
                        box(hat,5,5,-12,1,1.5f,3,2);
                    }
                    case CHANCELLOR -> {
                        box(hat,8,-4.6f,-9,-4.6f,9.2f,3,9.2f);
                        box(hat,2,-4.8f,-7.3f,-4.8f,9.6f,1,9.6f);
                        box(hat,1,-3.5f,-10,-3.5f,7,1,7);
                        box(hat,2,-1,-9.5f,-5,2,3,1);
                        box(coat,1,-4.3f,0,1.9f,8.6f,14,1);
                        box(coat,5,-4.4f,-.1f,-2.6f,8.8f,2,5.2f);
                        box(coat,2,-1,2,-2.8f,2,3,1);
                    }
                }
                head.addOrReplaceChild(job.name(),hat,PartPose.ZERO);
                body.addOrReplaceChild(job.name(),coat,PartPose.ZERO);
            }
            return LayerDefinition.create(mesh,128,128).bakeRoot();
        }
        @Override public void setupAnim(State state) {
            super.setupAnim(state);
            head.getChild("queue").visible=(state.look&1)==1;
            for(var job:HarborNpc.Job.ALL) {
                boolean active=state.look/2==job.ordinal();
                head.getChild(job.name()).visible=active;
                body.getChild(job.name()).visible=active;
            }
        }
    }
}
