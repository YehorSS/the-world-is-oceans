package fleet;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Interactive Sea Atlas & Archipelago Chart [N]:
 * Displays discovered ports (export/import goods, kingdom, diplomacy), wind & ocean currents,
 * your registered ships, co-op friends, and nearby pirates. Click any marker to set the HUD Compass Beacon!
 */
final class SeaMapScreen extends Screen {
    private static SeaAtlas.Snapshot latest;
    private double panX, panZ;
    private double blocksPerPx = 6.0; // zoom level: 1.5 .. 28 blocks/px

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(SeaAtlas.Snapshot.TYPE, (snap, ctx) -> {
            latest = snap;
            var mc = ctx.client();
            if (!(mc.screen instanceof SeaMapScreen)) {
                mc.setScreen(new SeaMapScreen());
            }
        });
    }

    static void requestOpen() {
        if (ClientPlayNetworking.canSend(SeaAtlas.Request.TYPE)) {
            ClientPlayNetworking.send(new SeaAtlas.Request());
        } else {
            Minecraft.getInstance().setScreen(new SeaMapScreen());
        }
    }

    SeaMapScreen() {
        super(Component.translatable("fleet.atlasTitle"));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        int cx = width / 2;
        int bot = height - 28;
        addRenderableWidget(Button.builder(Component.literal("＋"), b -> blocksPerPx = Math.max(1.5, blocksPerPx * 0.7))
            .bounds(cx - 154, bot, 28, 20).build());
        addRenderableWidget(Button.builder(Component.literal("－"), b -> blocksPerPx = Math.min(28.0, blocksPerPx * 1.4))
            .bounds(cx - 122, bot, 28, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("fleet.atlasCenterBtn"), b -> { panX = 0; panZ = 0; })
            .bounds(cx - 88, bot, 114, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
            .bounds(cx + 32, bot, 122, 20).build());
    }

    @Override public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY > 0) blocksPerPx = Math.max(1.5, blocksPerPx * 0.8);
        else if (scrollY < 0) blocksPerPx = Math.min(28.0, blocksPerPx * 1.25);
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        panX -= dx * blocksPerPx;
        panZ -= dy * blocksPerPx;
        return true;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        var mc = Minecraft.getInstance();
        if (mc.player == null || latest == null) return false;
        int mapL = width / 2 - 168, mapT = 24, mapR = width / 2 + 168, mapB = height - 34;
        double mx = event.x(), my = event.y();
        if (mx < mapL || mx > mapR || my < mapT || my > mapB) return false;
        int cx = (mapL + mapR) / 2, cy = (mapT + mapB) / 2;
        double centerX = mc.player.getX() + panX, centerZ = mc.player.getZ() + panZ;

        for (var p : latest.ports()) {
            int sx = cx + (int) Math.round((p.x() - centerX) / blocksPerPx);
            int sy = cy + (int) Math.round((p.z() - centerZ) / blocksPerPx);
            if (Math.abs(mx - sx) <= 7 && Math.abs(my - sy) <= 7) {
                String name = Component.translatable("fleet.stage" + p.stage()).getString();
                FleetClient.beacon = new ShipRegistry.Beacon(name, p.x(), mc.level != null ? mc.level.getSeaLevel() + 1 : 64, p.z());
                FleetClient.beaconUntilMs = System.currentTimeMillis() + 300_000L;
                mc.gui.setOverlayMessage(Component.translatable("fleet.atlasWaypointSet", name, p.x(), p.z()), false);
                return true;
            }
        }
        for (var v : latest.vessels()) {
            int sx = cx + (int) Math.round((v.x() - centerX) / blocksPerPx);
            int sy = cy + (int) Math.round((v.z() - centerZ) / blocksPerPx);
            if (Math.abs(mx - sx) <= 7 && Math.abs(my - sy) <= 7) {
                FleetClient.beacon = new ShipRegistry.Beacon(v.label(), v.x(), 64, v.z());
                FleetClient.beaconUntilMs = System.currentTimeMillis() + 300_000L;
                mc.gui.setOverlayMessage(Component.translatable("fleet.atlasWaypointSet", v.label(), v.x(), v.z()), false);
                return true;
            }
        }
        return false;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        var mc = Minecraft.getInstance();
        int mapL = width / 2 - 168, mapT = 24, mapR = width / 2 + 168, mapB = height - 34;
        int cx = (mapL + mapR) / 2, cy = (mapT + mapB) / 2;

        // Nautical parchment & deep sea chart frame
        g.fill(mapL - 3, mapT - 3, mapR + 3, mapB + 3, 0xFF3E2918);
        g.fill(mapL - 1, mapT - 1, mapR + 1, mapB + 1, 0xFFC89B54);
        g.fillGradient(mapL, mapT, mapR, mapB, 0xFF10263A, 0xFF0A1A28);

        double px = mc.player != null ? mc.player.getX() : 0;
        double pz = mc.player != null ? mc.player.getZ() : 0;
        double centerX = px + panX, centerZ = pz + panZ;

        // Latitude/longitude grid + local ocean current vectors
        int gridStep = 32;
        for (int gx = mapL + gridStep; gx < mapR; gx += gridStep) g.fill(gx, mapT, gx + 1, mapB, 0x1E6BB5D8);
        for (int gy = mapT + gridStep; gy < mapB; gy += gridStep) g.fill(mapL, gy, mapR, gy + 1, 0x1E6BB5D8);

        g.centeredText(font, title, cx, 9, 0xFFFFE29A);

        String hoveredTip = null;
        if (latest != null) {
            // Wind & Wanted header inside chart top bar
            String stars = latest.wantedStars() > 0 ? "  ·  Розыск: " + "★".repeat(latest.wantedStars()) : "";
            String header = String.format(Locale.ROOT, "Ветер: %d° (%.1f м/с)  ·  Масштаб: 1:%d%s",
                latest.windToDeg(), latest.windSpeed(), (int) Math.round(blocksPerPx), stars);
            g.text(font, header, mapL + 8, mapT + 6, latest.wantedStars() >= 2 ? 0xFFFF7A66 : 0xFFAEE6F5, true);

            // Draw discovered ports
            for (var p : latest.ports()) {
                int sx = cx + (int) Math.round((p.x() - centerX) / blocksPerPx);
                int sy = cy + (int) Math.round((p.z() - centerZ) / blocksPerPx);
                if (sx < mapL + 6 || sx > mapR - 6 || sy < mapT + 18 || sy > mapB - 8) continue;
                int col = p.corsair() ? 0xFFFF4D4D
                    : (p.relation() == Kingdoms.ALLY ? 0xFF4AF28B
                    : (p.relation() == Kingdoms.WAR ? 0xFFFF8833 : 0xFFFFD66B));
                int sz = p.stage() >= 3 ? 4 : 3;
                g.fill(sx - sz, sy - sz, sx + sz + 1, sy + sz + 1, 0xFF09131C);
                g.fill(sx - sz + 1, sy - sz + 1, sx + sz, sy + sz, col);
                if (Math.abs(mx - sx) <= 7 && Math.abs(my - sy) <= 7) {
                    String nation = p.corsair() ? "Пиратская бухта"
                        : Component.translatable(Kingdoms.NATION_KEYS[Mth.clamp(p.culture(), 0, 3)]).getString();
                    String exp = Component.translatable("fleet.good" + p.exportGood()).getString();
                    String imp = Component.translatable("fleet.good" + p.importGood()).getString();
                    hoveredTip = nation + " [" + p.x() + ", " + p.z() + "] · Экспорт: " + exp + " · Импорт: " + imp + " (ЛКМ — маяк)";
                }
            }

            // Draw player ships, friends & pirates
            for (var v : latest.vessels()) {
                int sx = cx + (int) Math.round((v.x() - centerX) / blocksPerPx);
                int sy = cy + (int) Math.round((v.z() - centerZ) / blocksPerPx);
                if (sx < mapL + 6 || sx > mapR - 6 || sy < mapT + 18 || sy > mapB - 8) continue;
                int col = v.kind() == 2 ? 0xFFFF3B3B : (v.kind() == 1 ? 0xFF66F7FF : 0xFF7CFF9B);
                g.fill(sx - 3, sy - 3, sx + 4, sy + 4, col);
                if (blocksPerPx <= 8.0) {
                    g.text(font, v.label(), sx + 5, sy - 4, col, true);
                }
                if (Math.abs(mx - sx) <= 7 && Math.abs(my - sy) <= 7) {
                    hoveredTip = v.label() + " [" + v.x() + ", " + v.z() + "] (ЛКМ — маяк)";
                }
            }
        }

        // Draw current player marker
        int selfX = cx + (int) Math.round((px - centerX) / blocksPerPx);
        int selfY = cy + (int) Math.round((pz - centerZ) / blocksPerPx);
        if (selfX >= mapL + 4 && selfX <= mapR - 4 && selfY >= mapT + 4 && selfY <= mapB - 4) {
            g.fill(selfX - 3, selfY - 3, selfX + 4, selfY + 4, 0xFFFFFFFF);
            g.fill(selfX - 2, selfY - 2, selfX + 3, selfY + 3, 0xFF2AD4FF);
        }

        String footer = hoveredTip != null ? hoveredTip
            : "Перетаскивание — обзор · Колёсико — зум · ЛКМ по порту/кораблю — проложить курс на компасе";
        g.centeredText(font, font.plainSubstrByWidth(footer, mapR - mapL - 12), cx, mapB - 12,
            hoveredTip != null ? 0xFFFFE59E : 0xFF9AC2D4);
        super.extractRenderState(g, mx, my, delta);
    }
}
