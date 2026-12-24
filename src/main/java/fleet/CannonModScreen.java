package fleet;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** M-key modular cannon customization overlay: install/remove range, accuracy, and power 3D modules live! */
final class CannonModScreen extends Screen {
    private Button barrelBtn, breechBtn, chamberBtn;

    CannonModScreen() {
        super(Component.translatable("fleet.cannonModTitle"));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        int cx = width / 2;
        int y = height - 66;
        barrelBtn = addRenderableWidget(Button.builder(modLabel(Cannon.MOD_BARREL, "fleet.cmod.barrel"),
            b -> toggle(Cannon.MOD_BARREL)).bounds(cx - 186, y, 120, 20).build());
        breechBtn = addRenderableWidget(Button.builder(modLabel(Cannon.MOD_BREECH, "fleet.cmod.breech"),
            b -> toggle(Cannon.MOD_BREECH)).bounds(cx - 60, y, 120, 20).build());
        chamberBtn = addRenderableWidget(Button.builder(modLabel(Cannon.MOD_CHAMBER, "fleet.cmod.chamber"),
            b -> toggle(Cannon.MOD_CHAMBER)).bounds(cx + 66, y, 120, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
            .bounds(cx - 60, height - 42, 120, 18).build());
    }

    private Component modLabel(int bit, String key) {
        boolean on = (CannonScreen.cannonMods & bit) != 0;
        return Component.literal((on ? "✓ " : "+ ")).append(Component.translatable(key));
    }

    private void toggle(int bit) {
        ClientPlayNetworking.send(new Cannon.ModAction(bit));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (barrelBtn != null) barrelBtn.setMessage(modLabel(Cannon.MOD_BARREL, "fleet.cmod.barrel"));
        if (breechBtn != null) breechBtn.setMessage(modLabel(Cannon.MOD_BREECH, "fleet.cmod.breech"));
        if (chamberBtn != null) chamberBtn.setMessage(modLabel(Cannon.MOD_CHAMBER, "fleet.cmod.chamber"));
        int cx = width / 2;
        int top = height - 104;
        g.fill(cx - 194, top, cx + 194, height - 18, 0xD80E1620);
        g.fill(cx - 194, top, cx + 194, top + 1, 0xFFB88A49);
        g.fill(cx - 194, height - 19, cx + 194, height - 18, 0xFFB88A49);

        int kind = CannonScreen.cannonKind;
        int mods = CannonScreen.cannonMods;
        double baseSpd = kind == 1 ? 4.55 : (kind == 2 ? 2.50 : 2.95);
        double spd = Cannon.effectiveMuzzleSpeed(baseSpd, mods);
        double pwr = Cannon.effectivePower(kind == 1 ? 1.15 : (kind == 2 ? 1.75 : 1.0), mods);
        int accPct = (mods & Cannon.MOD_BREECH) != 0 ? 165 : 100;
        float arc = Cannon.maxTraverseDeg(kind, mods);

        g.centeredText(font, title, cx, top + 5, 0xFFFFD575);
        String stats = String.format(Locale.ROOT,
            "Скорость ядра: %.2f  ·  Точность: %d%%  ·  Мощь: %.2fx  ·  Сектор поворота: ±%.0f°",
            spd, accPct, pwr, arc);
        g.centeredText(font, stats, cx, top + 18, 0xFF9DF7E5);
        super.extractRenderState(g, mx, my, delta);
    }
}
