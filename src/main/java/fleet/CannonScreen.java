package fleet;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;

/**
 * War Thunder-style naval fire-control & binocular optics for shipboard cannons.
 * While manning a cannon, first-person hands & held items are completely hidden (spectator-like view)
 * and LMB/RMB are dedicated to firing and binocular zoom without swinging or using held items.
 */
public final class CannonScreen {
    static boolean manning;
    static boolean loaded;
    static int shipId = -1;
    static BlockPos cannonPos = BlockPos.ZERO;
    static int cannonKind = 0; // 0=standard cannon, 1=long culverin, 2=heavy bombard
    static float recoil;

    public static boolean isManningAny() {
        return manning;
    }

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Cannon.Sync.TYPE, (msg, ctx) -> {
            manning = msg.active();
            loaded = msg.loaded();
            shipId = msg.shipId();
            cannonPos = msg.pos();
            cannonKind = msg.kind();
            if (!manning) recoil = 0f;
        });
    }

    static boolean isManning(int id, BlockPos pos) {
        return manning && shipId == id && cannonPos.equals(pos);
    }

    static float sampleRecoil() {
        float r = recoil;
        recoil = Math.max(0f, recoil * 0.86f - 0.01f);
        return r;
    }

    public static boolean handleClick(boolean attack) {
        if (!manning) return false;
        if (attack) {
            if (loaded) {
                recoil = 1.0f;
                ClientPlayNetworking.send(new Cannon.Action(2)); // LMB: FIRE along optical sightline
            } else {
                ClientPlayNetworking.send(new Cannon.Action(1)); // LMB while empty: LOAD shell
            }
        } else if (!loaded) {
            ClientPlayNetworking.send(new Cannon.Action(1)); // RMB while empty: LOAD; while loaded RMB = binocular zoom
        }
        return true;
    }

    static boolean handleReloadKey() {
        if (!manning) return false;
        ClientPlayNetworking.send(new Cannon.Action(1));
        return true;
    }

    /** Draw War Thunder-style naval binocular rangefinder, horizontal lead scale, and fire-control telemetry. */
    static void renderArtillerySight(GuiGraphicsExtractor g) {
        if (!manning) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        int w = g.guiWidth(), h = g.guiHeight();
        int cx = w / 2, cy = h / 2;
        float zoom = FirearmClient.cannonZoomProgress();

        // 1. War Thunder naval binocular edge frame when zoomed (keeps full central view crystal clear)
        if (zoom > 0.05f) {
            int alpha = (int) (185 * zoom);
            int mask = (alpha << 24) | 0x05090E;
            int barH = Math.max(12, (int) (h * 0.085f * zoom));
            int barW = Math.max(18, (int) (w * 0.075f * zoom));
            g.fill(0, 0, w, barH, mask);
            g.fill(0, h - barH, w, h, mask);
            g.fill(0, barH, barW, h - barH, mask);
            g.fill(w - barW, barH, w, h - barH, mask);
            // Crisp thin brass-green optical rim
            int rim = ((int) (130 * zoom) << 24) | 0x6DE0C8;
            g.fill(barW, barH, w - barW, barH + 1, rim);
            g.fill(barW, h - barH - 1, w - barW, h - barH, rim);
        }

        // 2. Full-width War Thunder horizontal naval lead scale (-16 .. +16 mils)
        int lineColor = cannonKind == 1 ? 0xCC7CF2DE : (cannonKind == 2 ? 0xCCFFC466 : 0xCCE8D999);
        int dimLine = 0x7790B4A8;
        int statusColor = loaded ? 0xFF47F07A : 0xFFFF6854;
        int span = Math.min(w / 2 - 28, 220);

        // Main horizon hairline with clean central gap so target silhouette stays unobstructed
        g.fill(cx - span, cy, cx - 10, cy + 1, lineColor);
        g.fill(cx + 11, cy, cx + span + 1, cy + 1, lineColor);
        // Upper & lower vertical stadia centerline
        g.fill(cx, cy - 34, cx + 1, cy - 8, lineColor);
        g.fill(cx, cy + 8, cx + 1, cy + 72, lineColor);

        // Horizontal lead ticks with numbered markers (4, 8, 12, 16)
        int stepPx = Math.max(12, span / 16);
        for (int m = 1; m <= 16; m++) {
            int dx = m * stepPx;
            if (dx > span) break;
            boolean major = (m % 4 == 0);
            int th = major ? 6 : 3;
            g.fill(cx - dx, cy - th, cx - dx + 1, cy + th + 1, major ? lineColor : dimLine);
            g.fill(cx + dx, cy - th, cx + dx + 1, cy + th + 1, major ? lineColor : dimLine);
            if (major) {
                String lbl = Integer.toString(m);
                int tw = mc.font.width(lbl);
                g.text(mc.font, lbl, cx - dx - tw / 2, cy + 8, 0xCCBFD8D2, false);
                g.text(mc.font, lbl, cx + dx - tw / 2, cy + 8, 0xCCBFD8D2, false);
            }
        }

        // Center aiming chevron (War Thunder naval style)
        g.fill(cx - 5, cy + 2, cx - 2, cy + 3, statusColor);
        g.fill(cx + 3, cy + 2, cx + 6, cy + 3, statusColor);
        g.fill(cx - 3, cy + 1, cx - 1, cy + 2, statusColor);
        g.fill(cx + 2, cy + 1, cx + 4, cy + 2, statusColor);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, statusColor);

        // Ballistic drop stadia ticks (100m, 150m, 200m, 250m, 300m)
        for (int i = 1; i <= 5; i++) {
            int dy = cy + 14 + i * 11;
            int half = Math.max(3, 14 - i * 2);
            g.fill(cx - half, dy, cx + half + 1, dy + 1, i % 2 == 0 ? lineColor : dimLine);
        }

        // 3. Live ballistic rangefinder & flight-time telemetry
        double pitchDeg = -mc.player.getXRot();
        double pitchRad = Math.toRadians(Math.max(0.5, pitchDeg));
        double muzzle = cannonKind == 1 ? 4.55 : (cannonKind == 2 ? 2.50 : 2.95); // blocks/tick
        double gTick = 0.028;
        // Estimate horizontal range & flight time accounting for air drag (~0.85 factor)
        double tTicks = pitchDeg > 0.5 ? (2.0 * muzzle * Math.sin(pitchRad) / gTick) : 0.0;
        double rangeBlocks = pitchDeg > 0.5 ? (muzzle * Math.cos(pitchRad) * tTicks * 0.85) : 0.0;
        double flightSec = tTicks / 20.0;

        int infoX = cx + 20;
        int infoY = cy - 42;
        String rangeTxt = pitchDeg > 0.5
            ? String.format(Locale.ROOT, "ДИСТ: %dм  (%.1fс)", (int) Math.round(rangeBlocks), flightSec)
            : "ДИСТ: ПРЯМАЯ НАВОДКА";
        g.text(mc.font, rangeTxt, infoX, infoY, 0xFF9DF7E5, true);
        g.text(mc.font, String.format(Locale.ROOT, "УГОЛ: %+.1f°", pitchDeg), infoX, infoY + 11, 0xFFFFE59E, true);
        if (zoom > 0.25f) {
            float mag = cannonKind == 1 ? 5.0f : (cannonKind == 2 ? 2.3f : 2.8f);
            g.text(mc.font, String.format(Locale.ROOT, "БИНОКЛЬ x%.1f", 1.0f + (mag - 1.0f) * zoom),
                infoX, infoY + 22, 0xFF7BE8FF, true);
        }

        // 4. Clean bottom fire-control panel
        String gunName = cannonKind == 1 ? "ДАЛЬНОБОЙНАЯ КУЛЕВРИНА"
            : (cannonKind == 2 ? "ТЯЖЁЛАЯ МОРТИРА" : "КОРАБЕЛЬНАЯ ПУШКА");
        String stateTxt = loaded ? "● ЗАРЯЖЕНА  [ЛКМ — ОГОНЬ]" : "○ ПУСТА  [R — ЗАРЯДИТЬ]";
        String hintTxt = "ПКМ — Бинокль  ·  Shift — Выйти";
        int panelW = 248, panelH = 38;
        int px = cx - panelW / 2, py = h - 54;
        g.fill(px, py, px + panelW, py + panelH, 0xAA0C141D);
        g.fill(px, py, px + panelW, py + 1, lineColor);
        g.text(mc.font, gunName, cx - mc.font.width(gunName) / 2, py + 4, 0xFFFFE29A, true);
        g.text(mc.font, stateTxt, cx - mc.font.width(stateTxt) / 2, py + 15, statusColor, true);
        g.text(mc.font, hintTxt, cx - mc.font.width(hintTxt) / 2, py + 26, 0xFFB8CFD9, false);
    }
}
