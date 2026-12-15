package fleet;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side Modern Warfare-style firearm handling:
 * - RMB hold: smooth exponential ADS transition (model alignment + FOV zoom + optional sniper scope reticle)
 * - LMB press: instant ballistic shot packet + smooth first-person recoil kick (without breaking blocks)
 */
public final class FirearmClient {
    private static float adsProgress = 0f;
    private static float recoil = 0f;
    private static long lastNs = System.nanoTime();

    private static void tickSmooth() {
        long now = System.nanoTime();
        float dt = Math.clamp((now - lastNs) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastNs = now;

        Minecraft mc = Minecraft.getInstance();
        boolean holdingGun = mc.player != null && mc.screen == null
            && mc.player.getMainHandItem().getItem() instanceof Firearms.FirearmItem;
        boolean wantAds = holdingGun && mc.options.keyUse.isDown() && !mc.player.isSpectator();

        float target = wantAds ? 1.0f : 0.0f;
        float speed = wantAds ? 13.5f : 16.0f;
        float alpha = 1.0f - (float) Math.exp(-dt * speed);
        adsProgress += (target - adsProgress) * alpha;
        if (Math.abs(target - adsProgress) < 0.001f) adsProgress = target;

        if (recoil > 0.001f) {
            recoil *= (float) Math.exp(-dt * 14.0f);
        } else {
            recoil = 0f;
        }
    }

    private static float smoothstep(float t) {
        return t * t * (3.0f - 2.0f * t);
    }

    /** Called on LMB press from FirearmAttackMixin. Returns true if a firearm intercepted the click. */
    public static boolean handleLeftClick(Minecraft mc) {
        if (mc.player == null || mc.screen != null || mc.player.isSpectator()) return false;
        ItemStack stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof Firearms.FirearmItem)) return false;
        if (!mc.player.getCooldowns().isOnCooldown(stack)) {
            ClientPlayNetworking.send(new Firearms.Shoot(adsProgress > 0.35f));
            recoil = 1.0f;
        }
        return true;
    }

    public static boolean isHoldingFirearm(Minecraft mc) {
        return mc.player != null && mc.player.getMainHandItem().getItem() instanceof Firearms.FirearmItem;
    }

    /** Hide the 3D firearm model once fully scoped in so only the clean optic reticle is visible. */
    public static boolean hideModelInScope(ItemStack stack, ItemDisplayContext ctx) {
        if (!ctx.firstPerson() || !(stack.getItem() instanceof Firearms.FirearmItem gun) || !gun.scoped) return false;
        tickSmooth();
        return adsProgress >= 0.74f;
    }

    /** Smoothly align the 3D firearm into sightline during ADS and apply first-person recoil kick. */
    public static void applyFirstPersonTransform(ItemStack stack, ItemDisplayContext ctx, PoseStack poses) {
        if (!ctx.firstPerson() || !(stack.getItem() instanceof Firearms.FirearmItem gun)) return;
        tickSmooth();
        float s = smoothstep(adsProgress);
        float side = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND ? -1.0f : 1.0f;
        if (s > 0.001f) {
            poses.translate(gun.adsX * side * s, gun.adsY * s, gun.adsZ * s);
            poses.mulPose(Axis.YP.rotationDegrees(-2.5f * side * s));
            poses.mulPose(Axis.XP.rotationDegrees(-2.0f * s));
        }
        if (recoil > 0.001f) {
            float r = recoil * recoil;
            float damp = 1.0f - 0.35f * s;
            poses.translate(0.0f, 0.03f * r * damp, 0.14f * r * damp);
            poses.mulPose(Axis.XP.rotationDegrees(9.5f * r * damp));
        }
    }

    /** Smooth FOV zoom while aiming down sights. */
    public static float fovMultiplier(AbstractClientPlayer player) {
        if (player != Minecraft.getInstance().player) return 1.0f;
        tickSmooth();
        if (adsProgress <= 0.001f) return 1.0f;
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof Firearms.FirearmItem gun)) return 1.0f;
        float s = smoothstep(adsProgress);
        return 1.0f + (gun.adsFovScale - 1.0f) * s;
    }

    /** Draw clean circular spyglass optic with mil-dot reticle when fully scoped in with the sniper musket. */
    public static void renderScopeOverlay(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        ItemStack stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof Firearms.FirearmItem gun) || !gun.scoped) return;
        if (adsProgress < 0.74f) return;

        float fade = Math.clamp((adsProgress - 0.74f) / 0.26f, 0f, 1f);
        int dark = ((int) (fade * 245) << 24) | 0x04070B;
        int line = ((int) (fade * 220) << 24) | 0x0E151D;
        int brass = ((int) (fade * 240) << 24) | 0xD4A84F;

        int w = g.guiWidth(), h = g.guiHeight();
        int cx = w / 2, cy = h / 2;
        int r = (int) (Math.min(w, h) * 0.42f);

        // Solid top/bottom vignette outside the circle
        int yTop = Math.max(0, cy - r);
        int yBot = Math.min(h, cy + r);
        g.fill(0, 0, w, yTop, dark);
        g.fill(0, yBot, w, h, dark);

        // Circular aperture mask + thin brass rim (2px horizontal scanlines for zero cost)
        for (int y = yTop; y < yBot; y += 2) {
            int dy = y - cy;
            int dx = (int) Math.sqrt(Math.max(0.0, (double) r * r - (double) dy * dy));
            int xL = Math.max(0, cx - dx);
            int xR = Math.min(w, cx + dx);
            g.fill(0, y, xL, Math.min(y + 2, yBot), dark);
            g.fill(xR, y, w, Math.min(y + 2, yBot), dark);
            g.fill(Math.max(0, xL - 2), y, xL + 1, Math.min(y + 2, yBot), brass);
            g.fill(Math.max(0, xR - 1), y, Math.min(w, xR + 2), Math.min(y + 2, yBot), brass);
        }

        // Crisp thin crosshair + ballistic drop mil-dots below center
        g.fill(cx - r, cy, cx + r, cy + 1, line);
        g.fill(cx, cy - r, cx + 1, cy + r, line);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, brass);
        for (int i = 1; i <= 4; i++) {
            int dy = cy + i * (r / 6);
            int half = i % 2 == 0 ? 6 : 3;
            g.fill(cx - half, dy, cx + half + 1, dy + 1, brass);
        }
    }
}
