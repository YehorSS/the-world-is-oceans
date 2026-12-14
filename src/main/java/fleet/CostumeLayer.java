package fleet;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.CubeDeformation;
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
    private final PlayerModel overlay;

    private CostumeLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent, boolean slim) {
        super(parent);
        var mesh = PlayerModel.createMesh(new CubeDeformation(0.32f), slim);
        this.overlay = new PlayerModel(net.minecraft.client.model.geom.builders.LayerDefinition.create(mesh, 64, 64).bakeRoot(), slim);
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
        overlay.setupAnim(state);
        output.submitModel(overlay, state, poses, RenderTypes.entityTranslucent(tex),
            light, OverlayTexture.NO_OVERLAY, -1, null, state.outlineColor, null);
    }
}
