package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Lightweight Modern Warfare Cubed-style M-key attachment customization overlay. */
final class FirearmModScreen extends Screen {
    FirearmModScreen() {
        super(Component.translatable("fleet.modScreenTitle"));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        int cx = width / 2;
        int y1 = height - 74;
        int y2 = height - 48;

        // Scope row
        addRenderableWidget(Button.builder(Component.translatable("fleet.modIron"), b -> send(0, Firearms.SCOPE_NONE))
            .bounds(cx - 172, y1, 82, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("fleet.scopeName1"), b -> send(0, Firearms.SCOPE_REFLEX))
            .bounds(cx - 86, y1, 84, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("fleet.scopeName2"), b -> send(0, Firearms.SCOPE_TACTICAL))
            .bounds(cx + 2, y1, 84, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("fleet.scopeName3"), b -> send(0, Firearms.SCOPE_SNIPER))
            .bounds(cx + 90, y1, 84, 20).build());

        // Muzzle row
        addRenderableWidget(Button.builder(Component.translatable("fleet.modNoSup"), b -> send(1, 0))
            .bounds(cx - 130, y2, 126, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("fleet.modSup"), b -> send(1, 1))
            .bounds(cx + 4, y2, 126, 20).build());
    }

    private void send(int slot, int value) {
        ClientPlayNetworking.send(new Firearms.SetMod(slot, value));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int cx = width / 2;
        int top = height - 98;
        g.fill(cx - 182, top, cx + 182, height - 18, 0xCC111924);
        g.fill(cx - 182, top, cx + 182, top + 1, 0xFFB88A49);
        g.fill(cx - 182, height - 19, cx + 182, height - 18, 0xFFB88A49);

        ItemStack stack = minecraft != null && minecraft.player != null
            ? minecraft.player.getMainHandItem() : ItemStack.EMPTY;
        int scope = Firearms.getScope(stack);
        boolean sup = Firearms.hasSuppressor(stack);
        Component status = Component.translatable("fleet.modStatus",
            scope == 0 ? Component.translatable("fleet.modIron") : Component.translatable("fleet.scopeName" + scope),
            Component.translatable(sup ? "fleet.modSup" : "fleet.modNoSup"));
        g.centeredText(font, title, cx, top + 5, 0xFFFFD575);
        g.centeredText(font, status, cx, top + 15, 0xFFA6D8E8);
        super.extractRenderState(g, mx, my, delta);
    }
}
