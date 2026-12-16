package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;

/** Client-side state and per-caliber artillery sights for mouse-aimed cannon control. */
final class CannonScreen {
    static boolean manning;
    static boolean loaded;
    static int shipId = -1;
    static BlockPos cannonPos = BlockPos.ZERO;
    static int cannonKind = 0; // 0=standard cannon, 1=long culverin, 2=heavy bombard
    static float recoil;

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

    static boolean handleClick(boolean attack) {
        if (!manning) return false;
        if (attack) {
            if (loaded) {
                recoil = 1.0f;
                ClientPlayNetworking.send(new Cannon.Action(2)); // LMB: FIRE along mouse look
            } else {
                ClientPlayNetworking.send(new Cannon.Action(1)); // LMB while empty: LOAD shell
            }
        } else if (!loaded) {
            ClientPlayNetworking.send(new Cannon.Action(1)); // RMB while empty: LOAD shell; while loaded RMB zooms
        }
        return true;
    }

    static boolean handleReloadKey() {
        if (!manning) return false;
        ClientPlayNetworking.send(new Cannon.Action(1));
        return true;
    }

    /** Draw a distinct ballistic artillery sight tailored to the manned cannon caliber. */
    static void renderArtillerySight(GuiGraphicsExtractor g) {
        if (!manning) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        int statusColor = loaded ? 0xFF55E67A : 0xFFFF6B57;
        int pitchDeg = (int) Math.round(-mc.player.getXRot());

        if (cannonKind == 1) {
            // Long Culverin: wide precision rangefinder reticle with lead ticks & 5 drop stadia lines
            int cyan = 0xDD6CE8D5;
            g.fill(cx - 46, cy, cx - 8, cy + 1, cyan);
            g.fill(cx + 9, cy, cx + 47, cy + 1, cyan);
            g.fill(cx, cy - 22, cx + 1, cy - 6, cyan);
            g.fill(cx, cy + 6, cx + 1, cy + 56, cyan);
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, statusColor);
            for (int dx : new int[]{-32, -18, 18, 32}) {
                g.fill(cx + dx, cy - 3, cx + dx + 1, cy + 4, cyan);
            }
            for (int i = 1; i <= 5; i++) {
                int dy = cy + i * 10;
                int half = Math.max(3, 14 - i * 2);
                g.fill(cx - half, dy, cx + half + 1, dy + 1, 0xCCFFD575);
            }
            g.text(mc.font, String.format("%+d°", pitchDeg), cx + 14, cy - 12, 0xFF9BEFE3, true);
        } else if (cannonKind == 2) {
            // Heavy Bombard: siege mortar blast-zone ring + heavy elevation ladder
            int gold = 0xDDFFB54C;
            int r = 24;
            for (int a = 0; a < 360; a += 10) {
                double rad = Math.toRadians(a);
                int px = cx + (int) Math.round(Math.cos(rad) * r);
                int py = cy + (int) Math.round(Math.sin(rad) * r);
                g.fill(px, py, px + 2, py + 2, gold);
            }
            g.fill(cx - 6, cy, cx + 7, cy + 1, statusColor);
            g.fill(cx, cy - 6, cx + 1, cy + 7, statusColor);
            for (int i = 1; i <= 4; i++) {
                int dy = cy + r + i * 9;
                int half = 12 - i * 2;
                g.fill(cx - half, dy, cx + half + 1, dy + 1, 0xDDFF7B54);
            }
            g.text(mc.font, String.format("%+d°", pitchDeg), cx + r + 6, cy - 4, 0xFFFFC978, true);
        } else {
            // Standard Naval Cannon: classic brass naval crosshair with 3 drop ticks
            int brass = 0xDDDFB459;
            g.fill(cx - 26, cy, cx - 5, cy + 1, brass);
            g.fill(cx + 6, cy, cx + 27, cy + 1, brass);
            g.fill(cx, cy - 16, cx + 1, cy - 5, brass);
            g.fill(cx, cy + 6, cx + 1, cy + 36, brass);
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, statusColor);
            for (int i = 1; i <= 3; i++) {
                int dy = cy + i * 10;
                int half = 10 - i * 2;
                g.fill(cx - half, dy, cx + half + 1, dy + 1, brass);
            }
            g.text(mc.font, String.format("%+d°", pitchDeg), cx + 10, cy - 11, 0xFFFFE29A, true);
        }
    }
}
