package fleet;

import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.glfw.GLFW;

/** Live interactive Ship Blueprint & Powertrain Schematic screen ([B] or button in Telegraph). */
final class ShipBlueprintScreen extends Screen {
    private final Ship ship;
    private final Screen parent;
    private boolean sideView = false;
    private ItemStack hovered = ItemStack.EMPTY;

    ShipBlueprintScreen(Ship ship, Screen parent) {
        super(Component.translatable("fleet.blueprintTitle"));
        this.ship = ship;
        this.parent = parent;
    }

    static void setup() {
        var key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.tidal_fleet.blueprint", GLFW.GLFW_KEY_B, KeyMapping.Category.GAMEPLAY));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) {
                if (mc.player == null || mc.screen != null) continue;
                Ship s = mc.player.getVehicle() instanceof Ship v ? v : Course.aboard(mc.player);
                if (s != null) mc.setScreen(new ShipBlueprintScreen(s, null));
            }
        });
    }

    @Override protected void init() {
        clearWidgets();
        int cx = width / 2, cy = height / 2;
        int halfW = Math.min(210, cx - 6);
        int btnY = cy + 92;
        addRenderableWidget(new EngineUpgradeScreen.DarkButton(cx - halfW + 10, btnY, 126, 20,
            Component.translatable(sideView ? "fleet.bpTopView" : "fleet.bpSideView"), true, b -> {
                sideView = !sideView;
                init();
            }));
        addRenderableWidget(new EngineUpgradeScreen.DarkButton(cx + halfW - 110, btnY, 100, 20,
            Component.translatable("gui.back"), false, b -> minecraft.setScreen(parent)));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hovered = ItemStack.EMPTY;
        int cx = width / 2, cy = height / 2;
        int halfW = Math.min(210, cx - 6), halfH = 120;
        int l = cx - halfW, r = cx + halfW, t = cy - halfH, b = cy + halfH;

        g.fill(l + 3, t + 4, r + 5, b + 5, 0x88070B12);
        g.fillGradient(l, t, r, b, 0xFF0E2134, 0xFF14314C);
        frame(g, l, t, r, b, 0xFF56CFE1);
        frame(g, l + 3, t + 3, r - 3, b - 3, 0x66B88A49);

        g.text(font, title, l + 12, t + 9, 0xFFFFD88A, true);

        // Left: Blueprint grid canvas (clean 10px gap above bottom button bar!)
        int bx = l + 10, by = t + 24, bh = 180;
        int totalInnerW = (halfW - 10) * 2;
        int bw = (int) (totalInnerW * 0.54);
        g.fill(bx, by, bx + bw, by + bh, 0xFF0A1929);
        for (int gx = bx + 14; gx < bx + bw; gx += 14) g.fill(gx, by + 1, gx + 1, by + bh - 1, 0x16FFFFFF);
        for (int gy = by + 14; gy < by + bh; gy += 14) g.fill(bx + 1, gy, bx + bw - 1, gy + 1, 0x16FFFFFF);
        frame(g, bx, by, bx + bw, by + bh, 0xFF4B7FA3);

        drawShipSchematic(g, bx, by, bw, bh, mx, my);

        // Right: Telemetry & Powertrain stats panel (auto-scaled text so nothing ever clips!)
        int sx = bx + bw + 8, sy = by, sw = r - 10 - sx;
        int maxTextW = Math.max(40, sw - 12);
        g.fill(sx, sy, sx + sw, sy + bh, 0x99081421);
        frame(g, sx, sy, sx + sw, sy + bh, 0xFF3C6E91);

        var pt = ship.powertrain;
        double hp = ship.computePowerHp();
        double mass = ship.mass();
        int blocks = ship.parts.size();
        int holes = ship.bilge != null ? ship.bilge.holes.size() : 0;
        int integrity = Math.clamp(100 - holes * 14, 5, 100);
        int upgCount = Machinery.summarizeUpgrades(ship.engineUpgrades).totalInstalled();

        int ty = sy + 6;
        fitText(g, Component.translatable("fleet.bpTelemetry"), sx + 6, ty, maxTextW, 0xFFFFD88A); ty += 13;
        fitText(g, Component.translatable("fleet.bpPower", String.format(Locale.ROOT, "%.0f", hp)), sx + 6, ty, maxTextW, hp > 0 ? 0xFF80ED99 : 0xFFB8C8D4); ty += 11;
        fitText(g, Component.translatable("fleet.bpMass", String.format(Locale.ROOT, "%.1f", mass)), sx + 6, ty, maxTextW, 0xFFD9E6EE); ty += 11;
        fitText(g, Component.translatable("fleet.bpIntegrity", integrity, blocks), sx + 6, ty, maxTextW, integrity >= 80 ? 0xFF7FE3C3 : 0xFFFF8E72); ty += 11;
        fitText(g, Component.translatable("fleet.bpHoles", holes), sx + 6, ty, maxTextW, holes == 0 ? 0xFF80ED99 : 0xFFFF6B6B); ty += 13;

        g.fill(sx + 5, ty - 2, sx + sw - 5, ty - 1, 0x55B88A49);
        fitText(g, Component.translatable("fleet.bpEngines", pt.totalEngines(), pt.boilers()), sx + 6, ty + 1, maxTextW, 0xFFFFC870); ty += 12;
        fitText(g, Component.translatable("fleet.bpPipes", pt.pipedEngines(), pt.fuelTanks() + pt.coalBunkers()), sx + 6, ty, maxTextW, 0xFFFFB703); ty += 11;
        fitText(g, Component.translatable("fleet.bpShafts", pt.shaftCoupledPropulsors().size(), pt.mergedShaftEngines()), sx + 6, ty, maxTextW, 0xFF7FE3FF); ty += 11;
        fitText(g, Component.translatable("fleet.bpExhausts", pt.matchedExhausts()), sx + 6, ty, maxTextW, 0xFFB8E2EC); ty += 11;
        fitText(g, Component.translatable("fleet.bpUpgrades", upgCount), sx + 6, ty, maxTextW, 0xFFE0B1FF); ty += 14;

        g.fill(sx + 5, ty - 2, sx + sw - 5, ty - 1, 0x55B88A49);
        legend(g, sx + 6, ty + 2, maxTextW - 11, 0xFFFF595E, "fleet.bpLegEngine");
        legend(g, sx + 6, ty + 13, maxTextW - 11, 0xFFFFB703, "fleet.bpLegFuel");
        legend(g, sx + 6, ty + 24, maxTextW - 11, 0xFF56CFE1, "fleet.bpLegShaft");
        legend(g, sx + 6, ty + 35, maxTextW - 11, 0xFF80ED99, "fleet.bpLegProp");

        super.extractRenderState(g, mx, my, delta);
        if (!hovered.isEmpty()) g.setTooltipForNextFrame(font, hovered, mx, my);
    }

    private void fitText(GuiGraphicsExtractor g, Component txt, int x, int y, int maxW, int color) {
        int w = font.width(txt);
        if (w <= maxW) {
            g.text(font, txt, x, y, color, false);
        } else {
            float sc = maxW / (float) w;
            g.pose().pushMatrix().translate(x, y).scale(sc, sc);
            g.text(font, txt, 0, 0, color, false);
            g.pose().popMatrix();
        }
    }

    private void legend(GuiGraphicsExtractor g, int x, int y, int maxW, int col, String key) {
        g.fill(x, y + 1, x + 7, y + 8, col);
        fitText(g, Component.translatable(key), x + 11, y, maxW, 0xFFD9E6EE);
    }

    private void drawShipSchematic(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my) {
        if (ship.parts.isEmpty()) return;
        int minU = Integer.MAX_VALUE, maxU = Integer.MIN_VALUE, minV = Integer.MAX_VALUE, maxV = Integer.MIN_VALUE;
        for (Part p : ship.parts) {
            int u = sideView ? p.pos().getZ() : p.pos().getX();
            int v = sideView ? -p.pos().getY() : -p.pos().getZ();
            if (u < minU) minU = u; if (u > maxU) maxU = u;
            if (v < minV) minV = v; if (v > maxV) maxV = v;
        }
        int spanU = Math.max(1, maxU - minU + 1);
        int spanV = Math.max(1, maxV - minV + 1);
        int cell = Math.clamp(Math.min((bw - 18) / spanU, (bh - 18) / spanV), 3, 14);
        int ox = bx + (bw - spanU * cell) / 2;
        int oy = by + (bh - spanV * cell) / 2;

        for (Part p : ship.parts) {
            int u = sideView ? p.pos().getZ() : p.pos().getX();
            int v = sideView ? -p.pos().getY() : -p.pos().getZ();
            int px = ox + (u - minU) * cell;
            int py = oy + (v - minV) * cell;
            g.fill(px, py, px + cell, py + cell, 0x387096B8);
        }

        for (Part p : ship.parts) {
            int col = machineryColor(p.state());
            if (col == 0) continue;
            int u = sideView ? p.pos().getZ() : p.pos().getX();
            int v = sideView ? -p.pos().getY() : -p.pos().getZ();
            int px = ox + (u - minU) * cell;
            int py = oy + (v - minV) * cell;
            g.fill(px, py, px + cell, py + cell, col);
            frame(g, px, py, px + cell, py + cell, 0xAAFFFFFF);
            if (mx >= px && mx < px + cell && my >= py && my < py + cell) {
                hovered = new ItemStack(p.state().getBlock());
            }
        }
    }

    private static int machineryColor(BlockState s) {
        if (Machinery.isEngine(s) || (Fleet.steamBoiler != null && s.is(Fleet.steamBoiler))) return 0xFFFF595E;
        if (Machinery.isFuelTankOrBunker(s) || (Fleet.fuelPipe != null && s.is(Fleet.fuelPipe))) return 0xFFFFB703;
        if (Fleet.driveShaft != null && s.is(Fleet.driveShaft)) return 0xFF56CFE1;
        if (Machinery.isPropulsor(s)) return 0xFF80ED99;
        if ((Fleet.smokestack != null && s.is(Fleet.smokestack)) || (Fleet.exhaustPipe != null && s.is(Fleet.exhaustPipe))) return 0xFFB8E2EC;
        if (Helm.isHelm(s)) return 0xFFE0B1FF;
        return 0;
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int c) {
        g.fill(l, t, r, t + 1, c); g.fill(l, b - 1, r, b, c);
        g.fill(l, t, l + 1, b, c); g.fill(r - 1, t, r, b, c);
    }
}
