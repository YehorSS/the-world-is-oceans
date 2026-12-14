package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

final class CannonScreen extends LetterScreen {
    private final int shipId;
    private final BlockPos pos;
    private boolean loaded;
    private int yaw;
    private int pitch;

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Cannon.Open.TYPE, (msg, ctx) ->
            ctx.client().setScreen(new CannonScreen(msg)));
    }

    private CannonScreen(Cannon.Open open) {
        super(Component.translatable("block.tidal_fleet.cannon"));
        this.shipId = open.shipId();
        this.pos = open.pos();
        this.loaded = open.loaded();
        this.yaw = open.yaw();
        this.pitch = open.pitch();
    }

    @Override public boolean isPauseScreen() { return false; }

    private void send(int action) {
        ClientPlayNetworking.send(new Cannon.Control(shipId, pos, action, yaw, pitch));
    }

    @Override protected void init() {
        int x = width / 2, y = height / 2;
        // Yaw (left/right)
        addRenderableWidget(new InkButton(x - 130, y - 48, 44, Component.literal("◀ -5°"), false, b -> {
            yaw = Math.clamp(yaw - 5, -45, 45);
            send(0);
        }));
        addRenderableWidget(new InkButton(x + 86, y - 48, 44, Component.literal("+5° ▶"), false, b -> {
            yaw = Math.clamp(yaw + 5, -45, 45);
            send(0);
        }));
        // Pitch (elevation up/down)
        addRenderableWidget(new InkButton(x - 130, y - 20, 44, Component.literal("▼ -5°"), false, b -> {
            pitch = Math.clamp(pitch - 5, -15, 45);
            send(0);
        }));
        addRenderableWidget(new InkButton(x + 86, y - 20, 44, Component.literal("+5° ▲"), false, b -> {
            pitch = Math.clamp(pitch + 5, -15, 45);
            send(0);
        }));
        // Load & Fire buttons
        addRenderableWidget(new InkButton(x - 130, y + 26, 126,
            Component.translatable(loaded ? "fleet.cannonLoadedBtn" : "fleet.cannonLoadBtn"), !loaded, b -> send(1)));
        addRenderableWidget(new InkButton(x + 4, y + 26, 126,
            Component.translatable("fleet.cannonFireBtn"), loaded, b -> send(2)));
        addRenderableWidget(new InkButton(x - 130, y + 54, 260,
            Component.translatable("gui.done"), false, b -> onClose()));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        int x = width / 2, y = height / 2;
        line(g, title, x, y - 95, WINE);
        line(g, Component.translatable(loaded ? "fleet.cannonReady" : "fleet.cannonEmptyStatus"),
            x, y - 74, loaded ? NAVY : WINE);
        line(g, Component.translatable("fleet.cannonYaw", yaw), x, y - 42, INK);
        line(g, Component.translatable("fleet.cannonPitch", pitch), x, y - 14, INK);
        int estRange = (int) Math.round(Math.max(12, 92 * Math.cos(Math.toRadians(pitch)) * Math.max(0.25, Math.sin(Math.toRadians(Math.max(5, pitch + 15))))));
        line(g, Component.translatable("fleet.cannonRange", estRange), x, y + 8, NAVY);
    }
}
