package fleet;

import java.util.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Interactive 6-slot Engine Customization & Upgrade screen opened by RMB on any ship engine. */
final class EngineUpgradeScreen extends Screen {
    private final int shipId;
    private final BlockPos enginePos;
    private final int[] slots = new int[Machinery.UPGRADE_SLOTS];
    private int selectedSlot = 0;
    private ItemStack hovered = ItemStack.EMPTY;

    EngineUpgradeScreen(int shipId, BlockPos enginePos, List<Integer> serverSlots) {
        super(Component.translatable("fleet.engUpgTitle"));
        this.shipId = shipId;
        this.enginePos = enginePos;
        for (int i = 0; i < Machinery.UPGRADE_SLOTS && i < serverSlots.size(); i++) {
            slots[i] = serverSlots.get(i);
        }
    }

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Machinery.OpenUpgrade.TYPE, (msg, ctx) ->
            ctx.client().execute(() -> {
                if (ctx.client().screen instanceof EngineUpgradeScreen cur && cur.shipId == msg.shipId() && cur.enginePos.equals(msg.pos())) {
                    for (int i = 0; i < Machinery.UPGRADE_SLOTS && i < msg.slots().size(); i++) cur.slots[i] = msg.slots().get(i);
                } else {
                    ctx.client().setScreen(new EngineUpgradeScreen(msg.shipId(), msg.pos(), msg.slots()));
                }
            }));
    }

    @Override protected void init() {
        clearWidgets();
        int cx = width / 2, cy = height / 2;
        int startX = cx - 129;
        for (int i = 0; i < Machinery.UPGRADE_SLOTS; i++) {
            final int sIdx = i;
            addRenderableWidget(new DarkButton(startX + i * 44, cy - 38, 38, 16,
                Component.literal("#" + (i + 1)), i == selectedSlot, b -> {
                    selectedSlot = sIdx;
                    init();
                }));
        }
        addRenderableWidget(new DarkButton(cx - 134, cy - 16, 128, 18,
            Component.translatable("fleet.engUpgRemove"), false, b ->
                ClientPlayNetworking.send(new Machinery.UpgradeAction(shipId, enginePos, selectedSlot, 0))));
        addRenderableWidget(new DarkButton(cx + 6, cy - 16, 128, 18,
            Component.translatable("fleet.blueprintBtn"), true, b -> {
                var ship = ship();
                if (ship != null) minecraft.setScreen(new ShipBlueprintScreen(ship, this));
            }));

        // 10 installable upgrade cards (2 rows of 5, clean icon + owned count, no overlapping text)
        for (int id = 1; id <= Machinery.UPGRADE_COUNT; id++) {
            final int uId = id;
            int row = (id - 1) / 5, col = (id - 1) % 5;
            int bx = cx - 176 + col * 72;
            int by = cy + 16 + row * 32;
            addRenderableWidget(new DarkButton(bx, by, 66, 26, Component.empty(), false, b ->
                ClientPlayNetworking.send(new Machinery.UpgradeAction(shipId, enginePos, selectedSlot, uId))));
        }

        addRenderableWidget(new DarkButton(cx - 54, cy + 88, 108, 20,
            Component.translatable("gui.done"), false, b -> onClose()));
    }

    private Ship ship() {
        var mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getEntity(shipId) instanceof Ship s ? s : null;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hovered = ItemStack.EMPTY;
        int cx = width / 2, cy = height / 2;
        int l = cx - 190, r = cx + 190, t = cy - 116, b = cy + 116;

        g.fill(l + 3, t + 4, r + 5, b + 5, 0x88080D14);
        g.fillGradient(l, t, r, b, 0xFF13263A, 0xFF0C1A29);
        frame(g, l, t, r, b, 0xFF4B7FA3);
        frame(g, l + 3, t + 3, r - 3, b - 3, 0x88B88A49);

        var s = ship();
        Part engPart = s != null ? s.layout.at.get(enginePos) : null;
        ItemStack engStack = engPart != null ? new ItemStack(engPart.state().getBlock()) : new ItemStack(Fleet.petrolEngine);
        g.pose().pushMatrix().translate(l + 12, t + 10).scale(1.5f, 1.5f);
        g.item(engStack, 0, 0);
        g.pose().popMatrix();
        if (mx >= l + 10 && mx < l + 38 && my >= t + 8 && my < t + 36) hovered = engStack;

        // Clean two-row header: title on line 1, engine name left + bonuses right on line 2 (zero overlap!)
        g.text(font, title, l + 44, t + 10, 0xFFFFD88A, true);
        double pSum = 0, eSum = 0, rSum = 0;
        for (int id : slots) {
            if (id > 0) {
                pSum += Machinery.upgradePowerBonus(id);
                eSum += Machinery.upgradeEconomyBonus(id);
                rSum += Machinery.upgradeRpmBonus(id);
            }
        }
        String stats = String.format(Locale.ROOT, "+%.0f%% PWR  +%.0f%% ECO  +%.0f%% RPM", pSum * 100, eSum * 100, rSum * 100);
        int statsW = font.width(stats);
        g.text(font, Component.literal(stats), r - 12 - statsW, t + 23, 0xFF80ED99, false);
        int maxNameW = (r - 20 - statsW) - (l + 44);
        String engName = font.plainSubstrByWidth(engStack.getHoverName().getString(), Math.max(40, maxNameW));
        g.text(font, Component.literal(engName), l + 44, t + 23, 0xFFB8E2EC, false);
        g.fill(l + 10, t + 38, r - 10, t + 39, 0x55B88A49);

        // 6 installed-upgrade slot boxes cleanly aligned above #1..#6 buttons
        int startX = cx - 129;
        for (int i = 0; i < Machinery.UPGRADE_SLOTS; i++) {
            int sx = startX + i * 44 + 11, sy = cy - 62;
            g.fill(sx - 2, sy - 2, sx + 18, sy + 18, i == selectedSlot ? 0xCC2A4D6E : 0x88081421);
            frame(g, sx - 2, sy - 2, sx + 18, sy + 18, i == selectedSlot ? 0xFFFFD88A : 0xFF4B7FA3);
            if (slots[i] > 0) {
                var it = Machinery.upgradeItem(slots[i]);
                if (it != null) {
                    ItemStack st = new ItemStack(it);
                    g.item(st, sx, sy);
                    if (mx >= sx - 2 && mx < sx + 18 && my >= sy - 2 && my < sy + 18) hovered = st;
                }
            }
        }

        super.extractRenderState(g, mx, my, delta);

        // Render 3D icon + owned count neatly inside each of the 10 upgrade buttons
        var player = minecraft.player;
        for (int id = 1; id <= Machinery.UPGRADE_COUNT; id++) {
            int row = (id - 1) / 5, col = (id - 1) % 5;
            int bx = cx - 176 + col * 72;
            int by = cy + 16 + row * 32;
            var it = Machinery.upgradeItem(id);
            if (it == null) continue;
            ItemStack st = new ItemStack(it);
            g.item(st, bx + 6, by + 5);
            int owned = player != null ? (player.hasInfiniteMaterials() ? 99 : player.getInventory().countItem(it)) : 0;
            String cnt = owned >= 99 ? "∞" : ("×" + owned);
            g.text(font, Component.literal(cnt), bx + 60 - font.width(cnt), by + 9, owned > 0 ? 0xFF80ED99 : 0xFFFF7B7B, false);
            if (mx >= bx && mx < bx + 66 && my >= by && my < by + 26) hovered = st;
        }
        if (!hovered.isEmpty()) g.setTooltipForNextFrame(font, hovered, mx, my);
    }

    /** High-contrast dark blueprint button for EngineUpgradeScreen and ShipBlueprintScreen. */
    static final class DarkButton extends Button {
        private final boolean accent;
        DarkButton(int x, int y, int w, int h, Component text, boolean accent, OnPress handler) {
            super(x, y, w, h, text, handler, DEFAULT_NARRATION);
            this.accent = accent;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            int l = getX(), t = getY(), r = l + getWidth(), b = t + getHeight();
            boolean hot = active && isHoveredOrFocused();
            int bg = hot ? 0xFF285175 : accent ? 0xFF1C3F5E : 0xFF11263B;
            int border = hot ? 0xFFFFD88A : accent ? 0xFF56CFE1 : 0xFF3E6B8C;
            g.fill(l + 1, t + 1, r - 1, b - 1, bg);
            frame(g, l, t, r, b, border);
            var msg = getMessage();
            if (msg.getString().isEmpty()) return;
            var font = Minecraft.getInstance().font;
            float scale = Math.min(1f, (getWidth() - 8f) / Math.max(1, font.width(msg)));
            g.pose().pushMatrix().translate((l + r) * 0.5f, (t + b) * 0.5f).scale(scale, scale);
            g.text(font, msg, -font.width(msg) / 2, -4, hot ? 0xFFFFF3C4 : accent ? 0xFF9EEFFF : 0xFFE6F1F8, false);
            g.pose().popMatrix();
        }
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int c) {
        g.fill(l, t, r, t + 1, c); g.fill(l, b - 1, r, b, c);
        g.fill(l, t, l + 1, b, c); g.fill(r - 1, t, r, b, c);
    }
}
