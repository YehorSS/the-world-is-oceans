package fleet;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/**
 * War Thunder-style naval fire-control & binocular optics for modular shipboard cannons.
 * Displays live range-dependent horizontal traverse limits (+-deg), installed 3D module badges,
 * and [M] modular cannon workshop shortcut.
 */
public final class CannonScreen {
    static boolean manning;
    static boolean loaded;
    static int shipId = -1;
    static BlockPos cannonPos = BlockPos.ZERO;
    static int cannonKind = 0; // 0=standard cannon, 1=long culverin, 2=heavy bombard
    static int cannonMods = 0; // bitmask: 1=long_barrel, 2=rifled_breech, 4=heavy_chamber
    static float baseFacingYaw = 0f;
    static float recoil;
    private static float lastShipYaw = Float.NaN;
    private static net.minecraft.world.phys.Vec3 lastBreech = null;

    public static boolean isManningAny() {
        return manning;
    }

    static void initNetwork() {
        Ship.clientGunnerCheck = p -> manning && p == Minecraft.getInstance().player;
        ClientPlayNetworking.registerGlobalReceiver(Cannon.Sync.TYPE, (msg, ctx) -> {
            boolean changed = !msg.active() || shipId != msg.shipId() || !cannonPos.equals(msg.pos());
            manning = msg.active();
            loaded = msg.loaded();
            shipId = msg.shipId();
            cannonPos = msg.pos();
            cannonKind = msg.kind();
            cannonMods = msg.mods();
            baseFacingYaw = msg.facingYaw();
            if (changed) { recoil = 0f; lastShipYaw = Float.NaN; lastBreech = null; }
        });
        // Smooth client-side breech lock with exact xo/yo/zo alignment so aiming at 25+ knots has zero 20Hz jitter!
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!manning || shipId < 0 || mc.player == null || mc.level == null) {
                lastShipYaw = Float.NaN;
                lastBreech = null;
                return;
            }
            if (!(mc.level.getEntity(shipId) instanceof Ship s) || !s.isAlive()) {
                lastBreech = null;
                return;
            }
            var part = s.layout.at.get(cannonPos);
            if (part == null || !part.state().hasProperty(Furniture.FACING)) return;
            var facing = part.state().getValue(Furniture.FACING);
            var breechBlock = cannonPos.relative(facing.getOpposite());
            var currBreech = s.frame().point(breechBlock).add(0, 0.05, 0);
            var prevBreech = lastBreech != null ? lastBreech : s.prevFrame().point(breechBlock).add(0, 0.05, 0);
            mc.player.xo = prevBreech.x;
            mc.player.yo = prevBreech.y;
            mc.player.zo = prevBreech.z;
            mc.player.setPos(currBreech.x, currBreech.y, currBreech.z);
            mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            mc.player.setOnGround(true);
            lastBreech = currBreech;
            float sy = s.getYRot();
            if (!Float.isNaN(lastShipYaw)) {
                float dYaw = Mth.wrapDegrees(sy - lastShipYaw);
                if (Math.abs(dYaw) > 0.001f && Math.abs(dYaw) < 25f) {
                    mc.player.setYRot(mc.player.getYRot() + dYaw);
                }
            }
            lastShipYaw = sy;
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

    static float currentCenterYaw(Minecraft mc) {
        if (shipId >= 0 && mc.level != null && mc.level.getEntity(shipId) instanceof Ship s) {
            var part = s.layout.at.get(cannonPos);
            if (part != null && part.state().hasProperty(Furniture.FACING)) {
                float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                return Mth.rotLerp(pt, s.yRotO, s.getYRot()) + part.state().getValue(Furniture.FACING).toYRot();
            }
        }
        return baseFacingYaw;
    }

    /** Draw War Thunder-style naval binocular rangefinder, traverse stop indicator, and modular fire-control HUD. */
    static void renderArtillerySight(GuiGraphicsExtractor g) {
        if (!manning) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        int w = g.guiWidth(), h = g.guiHeight();
        int cx = w / 2, cy = h / 2;
        float zoom = FirearmClient.cannonZoomProgress();

        // 1. War Thunder naval binocular edge frame when zoomed
        if (zoom > 0.05f) {
            int alpha = (int) (185 * zoom);
            int mask = (alpha << 24) | 0x05090E;
            int barH = Math.max(12, (int) (h * 0.085f * zoom));
            int barW = Math.max(18, (int) (w * 0.075f * zoom));
            g.fill(0, 0, w, barH, mask);
            g.fill(0, h - barH, w, h, mask);
            g.fill(0, barH, barW, h - barH, mask);
            g.fill(w - barW, barH, w, h - barH, mask);
            int rim = ((int) (130 * zoom) << 24) | 0x6DE0C8;
            g.fill(barW, barH, w - barW, barH + 1, rim);
            g.fill(barW, h - barH - 1, w - barW, h - barH, rim);
        }

        // 2. Range-dependent traverse sector calculation
        float maxYaw = Cannon.maxTraverseDeg(cannonKind, cannonMods);
        float centerYaw = currentCenterYaw(mc);
        float rawRelYaw = Mth.wrapDegrees(mc.player.getYRot() - centerYaw);
        boolean traverseClamped = Math.abs(rawRelYaw) > maxYaw + 0.3f;
        float activeRelYaw = Mth.clamp(rawRelYaw, -maxYaw, maxYaw);

        int lineColor = cannonKind == 1 ? 0xCC7CF2DE : (cannonKind == 2 ? 0xCCFFC466 : 0xCCE8D999);
        int dimLine = 0x7790B4A8;
        int statusColor = traverseClamped ? 0xFFFF9E44 : (loaded ? 0xFF47F07A : 0xFFFF6854);
        int span = Math.min(w / 2 - 28, 220);

        g.fill(cx - span, cy, cx - 10, cy + 1, lineColor);
        g.fill(cx + 11, cy, cx + span + 1, cy + 1, lineColor);
        g.fill(cx, cy - 34, cx + 1, cy - 8, lineColor);
        g.fill(cx, cy + 8, cx + 1, cy + 72, lineColor);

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

        // Center aiming chevron
        g.fill(cx - 5, cy + 2, cx - 2, cy + 3, statusColor);
        g.fill(cx + 3, cy + 2, cx + 6, cy + 3, statusColor);
        g.fill(cx - 3, cy + 1, cx - 1, cy + 2, statusColor);
        g.fill(cx + 2, cy + 1, cx + 4, cy + 2, statusColor);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, statusColor);

        for (int i = 1; i <= 5; i++) {
            int dy = cy + 14 + i * 11;
            int half = Math.max(3, 14 - i * 2);
            g.fill(cx - half, dy, cx + half + 1, dy + 1, i % 2 == 0 ? lineColor : dimLine);
        }

        // 3. Live ballistic rangefinder, flight-time, and traverse sector telemetry
        double pitchDeg = Mth.clamp(-mc.player.getXRot(), -20.0, Cannon.maxElevationDeg(cannonKind));
        double pitchRad = Math.toRadians(Math.max(0.5, pitchDeg));
        double baseMuzzle = cannonKind == 1 ? 4.55 : (cannonKind == 2 ? 2.50 : 2.95);
        double muzzle = Cannon.effectiveMuzzleSpeed(baseMuzzle, cannonMods);
        double gTick = 0.028;
        double tTicks = pitchDeg > 0.5 ? (2.0 * muzzle * Math.sin(pitchRad) / gTick) : 0.0;
        double rangeBlocks = pitchDeg > 0.5 ? (muzzle * Math.cos(pitchRad) * tTicks * 0.85) : 0.0;
        double flightSec = tTicks / 20.0;

        int infoX = cx + 20;
        int infoY = cy - 46;
        String rangeTxt = pitchDeg > 0.5
            ? String.format(Locale.ROOT, "ДИСТ: %dм  (%.1fс)", (int) Math.round(rangeBlocks), flightSec)
            : "ДИСТ: ПРЯМАЯ НАВОДКА";
        g.text(mc.font, rangeTxt, infoX, infoY, 0xFF9DF7E5, true);
        g.text(mc.font, String.format(Locale.ROOT, "ВОЗВЫШ: %+.1f°", pitchDeg), infoX, infoY + 11, 0xFFFFE59E, true);
        String sectorTxt = String.format(Locale.ROOT, "СЕКТОР: %+.1f° / ±%.0f°%s",
            activeRelYaw, maxYaw, traverseClamped ? " [УПОР]" : "");
        g.text(mc.font, sectorTxt, infoX, infoY + 22, traverseClamped ? 0xFFFF6854 : 0xFFB9E8D8, true);
        if (zoom > 0.25f) {
            float baseMag = cannonKind == 1 ? 5.0f : (cannonKind == 2 ? 2.3f : 2.8f);
            if ((cannonMods & Cannon.MOD_BREECH) != 0) baseMag += 1.5f;
            g.text(mc.font, String.format(Locale.ROOT, "БИНОКЛЬ x%.1f", 1.0f + (baseMag - 1.0f) * zoom),
                infoX, infoY + 33, 0xFF7BE8FF, true);
        }

        // 4. Clean bottom fire-control panel with active module badges & [M] workshop key
        String gunName = cannonKind == 1 ? "ДАЛЬНОБОЙНАЯ КУЛЕВРИНА"
            : (cannonKind == 2 ? "ТЯЖЁЛАЯ МОРТИРА" : "КОРАБЕЛЬНАЯ ПУШКА");
        StringBuilder modBadges = new StringBuilder();
        if ((cannonMods & Cannon.MOD_BARREL) != 0) modBadges.append(" [СТВОЛ+]");
        if ((cannonMods & Cannon.MOD_BREECH) != 0) modBadges.append(" [ОПТИКА+]");
        if ((cannonMods & Cannon.MOD_CHAMBER) != 0) modBadges.append(" [КАМОРА+]");
        String header = gunName + modBadges;

        String stateTxt = loaded ? "● ЗАРЯЖЕНА  [ЛКМ — ОГОНЬ]" : "○ ПУСТА  [R — ЗАРЯДИТЬ]";
        String hintTxt = "ПКМ — Бинокль  ·  [M] — Модули пушки  ·  Shift — Выйти";
        int panelW = 286, panelH = 38;
        int px = cx - panelW / 2, py = h - 54;
        g.fill(px, py, px + panelW, py + panelH, 0xAA0C141D);
        g.fill(px, py, px + panelW, py + 1, lineColor);
        g.text(mc.font, header, cx - mc.font.width(header) / 2, py + 4, 0xFFFFE29A, true);
        g.text(mc.font, stateTxt, cx - mc.font.width(stateTxt) / 2, py + 15, statusColor, true);
        g.text(mc.font, hintTxt, cx - mc.font.width(hintTxt) / 2, py + 26, 0xFFB8CFD9, false);
    }
}
