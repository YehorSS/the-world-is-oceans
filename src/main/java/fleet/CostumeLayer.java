package fleet;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;

final class CostumeLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    static final Map<String, Integer> worn = new HashMap<>();
    private final PlayerModel captainModel;
    private final PlayerModel pirateModel;
    private final PlayerModel sailorModel;

    private CostumeLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent, boolean slim) {
        super(parent);
        this.captainModel = buildCostumeModel(Costumes.CAPTAIN, slim);
        this.pirateModel  = buildCostumeModel(Costumes.PIRATE, slim);
        this.sailorModel  = buildCostumeModel(Costumes.SAILOR, slim);
    }

    private static PlayerModel buildCostumeModel(int kind, boolean slim) {
        MeshDefinition mesh = PlayerModel.createMesh(new CubeDeformation(0.36f), slim);
        PartDefinition root = mesh.getRoot();
        PartDefinition head = root.getChild("head");
        PartDefinition body = root.getChild("body");
        PartDefinition lArm = root.getChild("left_arm");
        PartDefinition rArm = root.getChild("right_arm");
        PartDefinition lLeg = root.getChild("left_leg");
        PartDefinition rLeg = root.getChild("right_leg");

        if (kind == Costumes.CAPTAIN) {
            // Sculpted 3D tricorn hat + crown + side plume
            head.addOrReplaceChild("tricorn_crown", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-4.6f, -10.4f, -4.6f, 9.2f, 3.2f, 9.2f), PartPose.ZERO);
            head.addOrReplaceChild("tricorn_brim_front", CubeListBuilder.create()
                .texOffs(32, 0).addBox(-6.0f, -9.2f, -6.8f, 12.0f, 2.2f, 2.4f), PartPose.rotation(-0.22f, 0f, 0f));
            head.addOrReplaceChild("tricorn_brim_left", CubeListBuilder.create()
                .texOffs(32, 0).addBox(4.3f, -9.8f, -5.2f, 2.0f, 2.8f, 10.6f), PartPose.rotation(0f, 0f, -0.26f));
            head.addOrReplaceChild("tricorn_brim_right", CubeListBuilder.create()
                .texOffs(32, 0).addBox(-6.3f, -9.8f, -5.2f, 2.0f, 2.8f, 10.6f), PartPose.rotation(0f, 0f, 0.26f));
            head.addOrReplaceChild("tricorn_brim_back", CubeListBuilder.create()
                .texOffs(32, 0).addBox(-5.6f, -9.4f, 4.3f, 11.2f, 2.4f, 2.0f), PartPose.rotation(0.20f, 0f, 0f));
            head.addOrReplaceChild("captain_plume", CubeListBuilder.create()
                .texOffs(32, 8).addBox(4.8f, -13.6f, -2.5f, 1.4f, 4.5f, 4.2f), PartPose.rotation(-0.25f, 0f, 0.18f));

            // High collar, double-breasted lapels, wide belt + buckle, and coat tails
            body.addOrReplaceChild("collar", CubeListBuilder.create()
                .texOffs(16, 36).addBox(-4.6f, -1.6f, -2.6f, 9.2f, 2.2f, 5.2f), PartPose.ZERO);
            body.addOrReplaceChild("lapels", CubeListBuilder.create()
                .texOffs(16, 36).addBox(-4.4f, 0.4f, -2.9f, 8.8f, 7.5f, 1.0f), PartPose.ZERO);
            body.addOrReplaceChild("belt", CubeListBuilder.create()
                .texOffs(16, 28).addBox(-4.7f, 8.6f, -2.9f, 9.4f, 2.2f, 5.8f), PartPose.ZERO);
            body.addOrReplaceChild("buckle", CubeListBuilder.create()
                .texOffs(32, 8).addBox(-1.6f, 8.3f, -3.3f, 3.2f, 2.8f, 0.8f), PartPose.ZERO);
            body.addOrReplaceChild("coattail_back", CubeListBuilder.create()
                .texOffs(16, 20).addBox(-4.6f, 10.6f, 1.6f, 9.2f, 6.2f, 1.4f), PartPose.rotation(0.14f, 0f, 0f));
            body.addOrReplaceChild("coattail_left", CubeListBuilder.create()
                .texOffs(16, 20).addBox(3.4f, 10.4f, -2.5f, 1.4f, 5.4f, 5.0f), PartPose.rotation(0f, 0f, -0.08f));
            body.addOrReplaceChild("coattail_right", CubeListBuilder.create()
                .texOffs(16, 20).addBox(-4.8f, 10.4f, -2.5f, 1.4f, 5.4f, 5.0f), PartPose.rotation(0f, 0f, 0.08f));

            // Bold gold epaulets + folded sleeve cuffs
            lArm.addOrReplaceChild("epaulette_l", CubeListBuilder.create()
                .texOffs(32, 8).addBox(-1.4f, -2.8f, -2.7f, 5.2f, 1.8f, 5.4f), PartPose.ZERO);
            rArm.addOrReplaceChild("epaulette_r", CubeListBuilder.create()
                .texOffs(32, 8).addBox(-3.8f, -2.8f, -2.7f, 5.2f, 1.8f, 5.4f), PartPose.ZERO);
            lArm.addOrReplaceChild("cuff_l", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-1.4f, 6.8f, -2.6f, 4.8f, 2.4f, 5.2f), PartPose.ZERO);
            rArm.addOrReplaceChild("cuff_r", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-3.4f, 6.8f, -2.6f, 4.8f, 2.4f, 5.2f), PartPose.ZERO);

            // Turned-down sea boot cuffs
            lLeg.addOrReplaceChild("boot_l", CubeListBuilder.create()
                .texOffs(0, 36).addBox(-2.5f, 5.6f, -2.5f, 5.0f, 2.4f, 5.0f), PartPose.ZERO);
            rLeg.addOrReplaceChild("boot_r", CubeListBuilder.create()
                .texOffs(0, 36).addBox(-2.5f, 5.6f, -2.5f, 5.0f, 2.4f, 5.0f), PartPose.ZERO);
        } else if (kind == Costumes.PIRATE) {
            // Swept pirate hat + crimson bandana rim + sweeping feather
            head.addOrReplaceChild("pirate_crown", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-4.6f, -10.0f, -4.6f, 9.2f, 2.8f, 9.2f), PartPose.ZERO);
            head.addOrReplaceChild("pirate_brim_f", CubeListBuilder.create()
                .texOffs(32, 0).addBox(-6.2f, -8.8f, -6.6f, 12.4f, 2.0f, 2.4f), PartPose.rotation(-0.28f, 0f, 0.08f));
            head.addOrReplaceChild("pirate_brim_l", CubeListBuilder.create()
                .texOffs(32, 0).addBox(4.2f, -9.2f, -5.0f, 2.0f, 2.4f, 10.2f), PartPose.rotation(0f, 0f, -0.32f));
            head.addOrReplaceChild("pirate_brim_r", CubeListBuilder.create()
                .texOffs(32, 0).addBox(-6.2f, -9.2f, -5.0f, 2.0f, 2.4f, 10.2f), PartPose.rotation(0f, 0f, 0.32f));
            head.addOrReplaceChild("pirate_plume", CubeListBuilder.create()
                .texOffs(32, 8).addBox(-5.8f, -13.0f, -1.5f, 1.4f, 4.2f, 5.0f), PartPose.rotation(-0.35f, 0f, -0.22f));

            // Diagonal bandolier strap, wide crimson sash + buckle, and ragged coat tails
            body.addOrReplaceChild("bandolier", CubeListBuilder.create()
                .texOffs(16, 36).addBox(-1.2f, -0.5f, -3.0f, 2.4f, 10.5f, 6.0f), PartPose.rotation(0f, 0f, 0.42f));
            body.addOrReplaceChild("sash", CubeListBuilder.create()
                .texOffs(16, 28).addBox(-4.8f, 8.2f, -3.0f, 9.6f, 2.8f, 6.0f), PartPose.ZERO);
            body.addOrReplaceChild("buckle", CubeListBuilder.create()
                .texOffs(32, 8).addBox(-1.7f, 8.0f, -3.4f, 3.4f, 3.0f, 0.8f), PartPose.ZERO);
            body.addOrReplaceChild("coat_back", CubeListBuilder.create()
                .texOffs(16, 20).addBox(-4.6f, 10.6f, 1.6f, 9.2f, 5.4f, 1.4f), PartPose.rotation(0.18f, 0f, 0f));

            // Asymmetric leather pauldron + rugged cuffs + tall pirate boots
            rArm.addOrReplaceChild("pauldron_r", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-4.0f, -2.6f, -2.8f, 5.4f, 2.6f, 5.6f), PartPose.ZERO);
            lArm.addOrReplaceChild("cuff_l", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-1.4f, 7.0f, -2.6f, 4.8f, 2.2f, 5.2f), PartPose.ZERO);
            rArm.addOrReplaceChild("cuff_r", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-3.4f, 7.0f, -2.6f, 4.8f, 2.2f, 5.2f), PartPose.ZERO);
            lLeg.addOrReplaceChild("boot_l", CubeListBuilder.create()
                .texOffs(0, 36).addBox(-2.6f, 5.0f, -2.6f, 5.2f, 2.8f, 5.2f), PartPose.ZERO);
            rLeg.addOrReplaceChild("boot_r", CubeListBuilder.create()
                .texOffs(0, 36).addBox(-2.6f, 5.0f, -2.6f, 5.2f, 2.8f, 5.2f), PartPose.ZERO);
        } else {
            // Sailor: sculpted flat cap + trailing ribbons + wide naval back collar (guise) + belt
            head.addOrReplaceChild("sailor_cap_band", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-4.6f, -9.2f, -4.6f, 9.2f, 2.0f, 9.2f), PartPose.ZERO);
            head.addOrReplaceChild("sailor_cap_top", CubeListBuilder.create()
                .texOffs(32, 0).addBox(-5.3f, -10.8f, -5.3f, 10.6f, 1.8f, 10.6f), PartPose.ZERO);
            head.addOrReplaceChild("ribbon_l", CubeListBuilder.create()
                .texOffs(32, 8).addBox(0.8f, -8.0f, 4.5f, 1.2f, 4.8f, 0.8f), PartPose.rotation(0.24f, 0f, -0.10f));
            head.addOrReplaceChild("ribbon_r", CubeListBuilder.create()
                .texOffs(32, 8).addBox(-2.0f, -8.0f, 4.5f, 1.2f, 4.8f, 0.8f), PartPose.rotation(0.24f, 0f, 0.10f));

            body.addOrReplaceChild("sailor_collar", CubeListBuilder.create()
                .texOffs(16, 36).addBox(-4.8f, -0.4f, 1.9f, 9.6f, 5.4f, 1.2f), PartPose.rotation(0.08f, 0f, 0f));
            body.addOrReplaceChild("sailor_neckerchief", CubeListBuilder.create()
                .texOffs(16, 36).addBox(-2.4f, 0.0f, -2.9f, 4.8f, 4.2f, 0.9f), PartPose.ZERO);
            body.addOrReplaceChild("belt", CubeListBuilder.create()
                .texOffs(16, 28).addBox(-4.6f, 8.8f, -2.8f, 9.2f, 2.0f, 5.6f), PartPose.ZERO);

            lArm.addOrReplaceChild("cuff_l", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-1.4f, 7.2f, -2.5f, 4.8f, 2.0f, 5.0f), PartPose.ZERO);
            rArm.addOrReplaceChild("cuff_r", CubeListBuilder.create()
                .texOffs(40, 36).addBox(-3.4f, 7.2f, -2.5f, 4.8f, 2.0f, 5.0f), PartPose.ZERO);
        }

        return new PlayerModel(LayerDefinition.create(mesh, 64, 64).bakeRoot(), slim);
    }

    static int localCostume() {
        var p = Minecraft.getInstance().player;
        return p == null ? Costumes.NONE : worn.getOrDefault(p.getStringUUID(), Costumes.NONE);
    }

    static void setup() {
        ClientPlayNetworking.registerGlobalReceiver(Costumes.Sync.TYPE, (msg, ctx) -> {
            if (msg.costume() <= Costumes.NONE) worn.remove(msg.uuid());
            else worn.put(msg.uuid(), msg.costume());
        });
        LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, ctx) -> {
            if (renderer instanceof AvatarRenderer<?> avatar) {
                @SuppressWarnings("unchecked")
                var parent = (RenderLayerParent<AvatarRenderState, PlayerModel>) avatar;
                helper.register(new CostumeLayer(parent, false));
            }
        });
    }

    @Override public void submit(PoseStack poses, SubmitNodeCollector output, int light,
                                 AvatarRenderState state, float yRot, float xRot) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var entity = level.getEntity(state.id);
        if (!(entity instanceof Player player)) return;
        int id = worn.getOrDefault(player.getStringUUID(), Costumes.NONE);
        if (id <= Costumes.NONE) return;
        var tex = Costumes.textureFor(id);
        if (tex == null) return;
        PlayerModel model = id == Costumes.CAPTAIN ? captainModel
                          : id == Costumes.PIRATE  ? pirateModel
                          : sailorModel;
        model.setupAnim(state);
        output.submitModel(model, state, poses, RenderTypes.entityTranslucent(tex),
            light, OverlayTexture.NO_OVERLAY, -1, null, state.outlineColor, null);
    }
}
