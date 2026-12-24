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
 * Client-side Modern Warfare-style firearm handling with modular scopes & suppressors:
 * - RMB hold: smooth exponential ADS transition (model alignment + FOV zoom + scope reticle)
 * - LMB press: instant ballistic shot packet + smooth first-person recoil kick (without breaking blocks)
 */
public final class FirearmClient {
    private static float adsProgress = 0f;
    private static float cannonZoom = 0f;
    private static float inspectProgress = 0f;
    private static float recoil = 0f;
    private static long lastNs = System.nanoTime();

    public static ItemStack scopeRenderStack(ItemStack stack, Firearms.FirearmItem gun) {
        int scope = effectiveScope(stack, gun);
        return switch (scope) {
            case Firearms.SCOPE_REFLEX   -> new ItemStack(Fleet.ironReflexSight);
            case Firearms.SCOPE_TACTICAL -> new ItemStack(Fleet.tacticalScope);
            case Firearms.SCOPE_SNIPER   -> new ItemStack(Fleet.sniperScope);
            default                      -> ItemStack.EMPTY;
        };
    }

    public static ItemStack suppressorRenderStack(ItemStack stack) {
        return Firearms.hasSuppressor(stack) ? new ItemStack(Fleet.suppressor) : ItemStack.EMPTY;
    }

    private static int effectiveScope(ItemStack stack, Firearms.FirearmItem gun) {
        int mod = Firearms.getScope(stack);
        if (mod > Firearms.SCOPE_NONE) return mod;
        return gun.scoped ? Firearms.SCOPE_TACTICAL : Firearms.SCOPE_NONE;
    }

    private static void tickSmooth() {
        long now = System.nanoTime();
        float dt = Math.clamp((now - lastNs) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastNs = now;

        Minecraft mc = Minecraft.getInstance();
        ItemStack stack = mc.player != null ? mc.player.getMainHandItem() : ItemStack.EMPTY;
        boolean holdingGun = mc.player != null && mc.screen == null
            && stack.getItem() instanceof Firearms.FirearmItem;
        // Shift+RMB is used to attach/detach modules, so do not enter ADS while sneaking
        boolean wantAds = holdingGun && mc.options.keyUse.isDown()
            && !mc.player.isSpectator() && !mc.player.isShiftKeyDown();

        int scope = holdingGun ? effectiveScope(stack, (Firearms.FirearmItem) stack.getItem()) : Firearms.SCOPE_NONE;
        float target = wantAds ? 1.0f : 0.0f;
        float speed = wantAds ? (scope == Firearms.SCOPE_REFLEX ? 17.5f : 13.5f) : 16.0f;
        float alpha = 1.0f - (float) Math.exp(-dt * speed);
        adsProgress += (target - adsProgress) * alpha;
        if (Math.abs(target - adsProgress) < 0.001f) adsProgress = target;

        // Smooth optical zoom when manning any cannon (RMB hold for high zoom)
        float czTarget = (CannonScreen.manning && mc.screen == null && mc.options.keyUse.isDown()) ? 1.0f : 0.0f;
        cannonZoom += (czTarget - cannonZoom) * (1.0f - (float) Math.exp(-dt * 12.0f));
        if (Math.abs(czTarget - cannonZoom) < 0.001f) cannonZoom = czTarget;

        // Track firearm M-key or cannon M-key inspect state
        float inspTarget = mc.screen instanceof FirearmModScreen ? 1.0f : 0.0f;
        inspectProgress += (inspTarget - inspectProgress) * (1.0f - (float) Math.exp(-dt * 10.0f));
        if (Math.abs(inspTarget - inspectProgress) < 0.001f) inspectProgress = inspTarget;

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
            recoil = Firearms.hasSuppressor(stack) ? 0.65f : 1.0f;
        }
        return true;
    }

    public static boolean isHoldingFirearm(Minecraft mc) {
        return mc.player != null && mc.player.getMainHandItem().getItem() instanceof Firearms.FirearmItem;
    }

    public static float cannonZoomProgress() {
        return smoothstep(cannonZoom);
    }

    /** Hide vanilla Minecraft crosshair whenever aiming down sights or manning a cannon. */
    public static boolean hideCrosshair() {
        if (CannonScreen.manning) return true;
        return adsProgress > 0.35f && isHoldingFirearm(Minecraft.getInstance());
    }

    /** Hide the 3D firearm model once fully scoped into a 2x/4x optical scope so only the clean reticle is visible. */
    public static boolean hideModelInScope(ItemStack stack, ItemDisplayContext ctx) {
        if (!ctx.firstPerson() || !(stack.getItem() instanceof Firearms.FirearmItem gun)) return false;
        tickSmooth();
        int scope = effectiveScope(stack, gun);
        return (scope == Firearms.SCOPE_TACTICAL || scope == Firearms.SCOPE_SNIPER) && adsProgress >= 0.74f;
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
        float insp = smoothstep(inspectProgress);
        if (insp > 0.001f) {
            poses.translate(-0.24f * side * insp, 0.06f * insp, -0.08f * insp);
            poses.mulPose(Axis.YP.rotationDegrees(46.0f * side * insp));
            poses.mulPose(Axis.ZP.rotationDegrees(-10.0f * side * insp));
        }
        if (recoil > 0.001f) {
            float r = recoil * recoil;
            float damp = 1.0f - 0.35f * s;
            poses.translate(0.0f, 0.03f * r * damp, 0.14f * r * damp);
            poses.mulPose(Axis.XP.rotationDegrees(9.5f * r * damp));
        }
    }

    /** Smooth FOV zoom while aiming down sights or manning a cannon (RMB zooms all cannons). */
    public static float fovMultiplier(AbstractClientPlayer player) {
        if (player != Minecraft.getInstance().player) return 1.0f;
        tickSmooth();
        if (CannonScreen.manning) {
            float base = CannonScreen.cannonKind == 1 ? 0.62f : 0.90f;
            float zoomed = switch (CannonScreen.cannonKind) {
                case 1 -> 0.20f; // Long Culverin: ~5x optical spotting zoom
                case 2 -> 0.44f; // Heavy Bombard: ~2.3x siege zoom
                default -> 0.36f; // Standard Cannon: ~2.8x naval sight zoom
            };
            if ((CannonScreen.cannonMods & Cannon.MOD_BREECH) != 0) zoomed *= 0.72f; // Rifled Breech optic boost!
            return base + (zoomed - base) * smoothstep(cannonZoom);
        }
        if (adsProgress <= 0.001f) return 1.0f;
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof Firearms.FirearmItem gun)) return 1.0f;
        int scope = effectiveScope(stack, gun);
        float targetFov = switch (scope) {
            case Firearms.SCOPE_REFLEX   -> 0.58f;
            case Firearms.SCOPE_TACTICAL -> 0.30f;
            case Firearms.SCOPE_SNIPER   -> 0.14f;
            default                      -> Math.min(gun.adsFovScale, 0.62f);
        };
        float s = smoothstep(adsProgress);
        return 1.0f + (targetFov - 1.0f) * s;
    }

    /** Draw reflex dot or circular 2x/4x optical reticle when aiming down sights. */
    public static void renderScopeOverlay(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        ItemStack stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof Firearms.FirearmItem gun)) return;
        int scope = effectiveScope(stack, gun);
        if (scope == Firearms.SCOPE_NONE) return;

        int w = g.guiWidth(), h = g.guiHeight();
        int cx = w / 2, cy = h / 2;

        // 1. Reflex red/gold dot + minimal brass frame
        if (scope == Firearms.SCOPE_REFLEX) {
            if (adsProgress < 0.45f) return;
            float fade = Math.clamp((adsProgress - 0.45f) / 0.55f, 0f, 1f);
            int dot = ((int) (fade * 255) << 24) | 0xFF3A3A;
            int ring = ((int) (fade * 170) << 24) | 0xD4A84F;
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, dot);
            g.fill(cx - 14, cy, cx - 8, cy + 1, ring);
            g.fill(cx + 9, cy, cx + 15, cy + 1, ring);
            g.fill(cx, cy - 14, cx + 1, cy - 8, ring);
            g.fill(cx, cy + 9, cx + 1, cy + 15, ring);
            return;
        }

        // 2. Clean circular 2x Tactical or 4x Sniper optic (3D gun model is hidden)
        if (adsProgress < 0.74f) return;
        float fade = Math.clamp((adsProgress - 0.74f) / 0.26f, 0f, 1f);
        int dark = ((int) (fade * 245) << 24) | 0x04070B;
        int line = ((int) (fade * 220) << 24) | 0x0E151D;
        int accent = ((int) (fade * 240) << 24) | (scope == Firearms.SCOPE_SNIPER ? 0xD4A84F : 0x6FE3C1);

        int r = (int) (Math.min(w, h) * (scope == Firearms.SCOPE_SNIPER ? 0.43f : 0.36f));
        int yTop = Math.max(0, cy - r);
        int yBot = Math.min(h, cy + r);
        g.fill(0, 0, w, yTop, dark);
        g.fill(0, yBot, w, h, dark);

        for (int y = yTop; y < yBot; y += 2) {
            int dy = y - cy;
            int dx = (int) Math.sqrt(Math.max(0.0, (double) r * r - (double) dy * dy));
            int xL = Math.max(0, cx - dx);
            int xR = Math.min(w, cx + dx);
            g.fill(0, y, xL, Math.min(y + 2, yBot), dark);
            g.fill(xR, y, w, Math.min(y + 2, yBot), dark);
            g.fill(Math.max(0, xL - 2), y, xL + 1, Math.min(y + 2, yBot), accent);
            g.fill(Math.max(0, xR - 1), y, Math.min(w, xR + 2), Math.min(y + 2, yBot), accent);
        }

        g.fill(cx - r, cy, cx + r, cy + 1, line);
        g.fill(cx, cy - r, cx + 1, cy + r, line);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, accent);
        int ticks = scope == Firearms.SCOPE_SNIPER ? 5 : 2;
        for (int i = 1; i <= ticks; i++) {
            int dy = cy + i * (r / (ticks + 2));
            int half = i % 2 == 0 ? 6 : 3;
            g.fill(cx - half, dy, cx + half + 1, dy + 1, accent);
        }
    }
}
