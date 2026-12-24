package fleet;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;

/** Visual blueprint handbook for marine steam, gas, and petrol propulsion systems. */
final class EngineGuideScreen extends Screen {
    private static final int PAGES = 7;
    private static final int PAPER_TOP = 0xFFF7E5BC, PAPER_BOT = 0xFFE8C68A;
    private static final int BP_TOP = 0xFF0E2236, BP_BOT = 0xFF15324D;
    private static final int INK = LetterScreen.INK, WINE = LetterScreen.WINE, NAVY = LetterScreen.NAVY, GOLD = LetterScreen.GOLD;
    private final Screen parent;
    private int page;
    private ItemStack hoveredStack = ItemStack.EMPTY;

    EngineGuideScreen(Screen parent) {
        super(Component.translatable("fleet.engGuideTitle"));
        this.parent = parent;
    }

    @Override protected void init() {
        clearWidgets();
        int cx = width / 2, cy = height / 2;
        int halfW = Math.min(194, cx - 6);
        int btnY = cy + 92;
        addRenderableWidget(new LetterScreen.InkButton(cx - halfW + 10, btnY, 82, Component.translatable("fleet.guidePrev"), false,
            b -> { page = Math.floorMod(page - 1, PAGES); init(); }));
        addRenderableWidget(new LetterScreen.InkButton(cx - 42, btnY, 84, Component.translatable("gui.back"), false,
            b -> minecraft.setScreen(parent)));
        addRenderableWidget(new LetterScreen.InkButton(cx + halfW - 92, btnY, 82, Component.translatable("fleet.guideNext"), false,
            b -> { page = Math.floorMod(page + 1, PAGES); init(); }));

        // Compact page-number tabs along the top right
        int tabStart = cx + halfW - 10 - PAGES * 16;
        for (int i = 0; i < PAGES; i++) {
            final int idx = i;
            addRenderableWidget(new LetterScreen.InkButton(tabStart + i * 16, cy - 110, 15,
                Component.literal(Integer.toString(i + 1)), i == page, b -> {
                    page = idx;
                    init();
                }));
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hoveredStack = ItemStack.EMPTY;
        int cx = width / 2, cy = height / 2;
        int halfW = Math.min(194, cx - 6);
        int halfH = 118;
        int l = cx - halfW, r = cx + halfW, t = cy - halfH, b = cy + halfH;

        // Parchment book spread background
        g.fill(l + 2, t + 4, r + 5, b + 5, 0x770D0F14);
        g.fillGradient(l, t, r, b, PAPER_TOP, PAPER_BOT);
        frame(g, l, t, r, b, 0xFF573622);
        frame(g, l + 4, t + 4, r - 4, b - 4, GOLD);
        g.fill(l + 10, t + 28, r - 10, t + 29, GOLD);

        // Header title (auto-scaled so long titles never collide with 1..7 page tabs)
        Component hTitle = Component.translatable("fleet.engGuideP" + (page + 1) + "Title");
        int maxHeaderW = (halfW * 2) - 28 - PAGES * 16;
        int hw = font.width(hTitle);
        if (hw <= maxHeaderW) {
            g.text(font, hTitle, l + 12, t + 12, WINE, false);
        } else {
            float sc = maxHeaderW / (float) hw;
            g.pose().pushMatrix().translate(l + 12, t + 12).scale(sc, sc);
            g.text(font, hTitle, 0, 0, WINE, false);
            g.pose().popMatrix();
        }

        // Blueprint schematic canvas
        int bx = l + 10, by = t + 33, bw = (halfW - 10) * 2, bh = 104;
        g.fillGradient(bx, by, bx + bw, by + bh, BP_TOP, BP_BOT);
        for (int gx = bx + 12; gx < bx + bw; gx += 12) g.fill(gx, by + 1, gx + 1, by + bh - 1, 0x16FFFFFF);
        for (int gy = by + 12; gy < by + bh; gy += 12) g.fill(bx + 1, gy, bx + bw - 1, gy + 1, 0x16FFFFFF);
        frame(g, bx, by, bx + bw, by + bh, 0xFF4B7FA3);

        long now = System.currentTimeMillis();
        switch (page) {
            case 0 -> drawOverviewSchematic(g, bx, by, bw, bh, mx, my, now);
            case 1 -> drawEngineComparison(g, bx, by, bw, bh, mx, my);
            case 2 -> drawFuelPiping(g, bx, by, bw, bh, mx, my, now);
            case 3 -> drawExhaustComparison(g, bx, by, bw, bh, mx, my, now);
            case 4 -> drawDriveShafts(g, bx, by, bw, bh, mx, my, now);
            case 5 -> drawBridgeAndTelegraph(g, bx, by, bw, bh, mx, my, now);
            default -> drawStepByStepChecklist(g, bx, by, bw, bh, mx, my);
        }

        // Concise explanatory notes below the blueprint
        int textY = by + bh + 6;
        int maxTextW = bw - 4;
        for (int i = 1; i <= 3; i++) {
            Component txt = Component.translatable("fleet.engGuideP" + (page + 1) + "L" + i);
            List<FormattedCharSequence> lines = font.split(txt, maxTextW);
            for (var seq : lines) {
                if (textY > b - 34) break;
                g.text(font, seq, bx + 2, textY, i == 1 ? WINE : INK, false);
                textY += 10;
            }
            textY += 2;
        }

        super.extractRenderState(g, mx, my, delta);
        if (!hoveredStack.isEmpty()) g.setTooltipForNextFrame(font, hoveredStack, mx, my);
    }

    /** Page 1: Full side-cutaway schematic matching the user's drawing (Tank -> Pipe -> Engine + Exhaust -> 90° Shaft -> Propeller). */
    private void drawOverviewSchematic(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my, long now) {
        int cx = bx + bw / 2;
        int waterY = by + 70;
        // Animated water level & hull deck line
        g.fill(bx + 1, waterY, bx + bw - 1, by + bh - 1, 0x661C6EA4);
        int waveShift = (int) ((now / 120L) % 16);
        for (int wx = bx + 4 + waveShift; wx < bx + bw - 8; wx += 16)
            g.fill(wx, waterY, wx + 8, waterY + 2, 0x9980D8FF);
        g.fill(bx + 42, by + 62, bx + bw - 34, by + 65, 0xFF8B6239); // deck line
        g.text(font, Component.translatable("fleet.engDiagramWater"), bx + bw - 58, waterY + 18, 0xFF9CD8FF, false);

        // Bridge helm on upper deck (wheelhouse)
        node(g, Fleet.bridgeHelm, cx - 8, by + 10, mx, my, 0xFF284B63);
        g.text(font, Component.translatable("fleet.engLblBridge"), cx + 14, by + 14, 0xFFFFD88A, false);

        // Exhaust rising straight up from engine
        int engX = cx - 44, engY = by + 44;
        drawPipeBar(g, engX + 6, by + 18, engX + 10, engY, 0xFF8D99AE);
        node(g, Fleet.exhaustPipe, engX, by + 24, mx, my, 0xFF203A4F);
        drawSmoke(g, engX + 8, by + 18, now, 0xCCD0DCE5);
        g.text(font, Component.translatable("fleet.engLblExhaust"), engX - 44, by + 12, 0xFFB8E2EC, false);

        // Petrol engine block
        node(g, Fleet.petrolEngine, engX, engY, mx, my, 0xFF5A2A27);
        g.text(font, Component.translatable("fleet.engLblEngine"), engX - 8, engY + 21, 0xFFFFD88A, false);

        // Right side: Fuel Tank -> Fuel Pipe -> Engine (animated orange fuel pulses moving left)
        int tankX = cx + 82, tankY = engY;
        drawPipeBar(g, engX + 18, engY + 6, tankX - 2, engY + 10, 0xFFD08C3A);
        drawFlowPulse(g, tankX - 4, engX + 20, engY + 7, now, 0xFFFFB703, true);
        node(g, Fleet.fuelPipe, cx + 10, engY, mx, my, 0xFF223D54);
        node(g, Fleet.fuelPipe, cx + 46, engY, mx, my, 0xFF223D54);
        node(g, Fleet.fuelTank, tankX, tankY, mx, my, 0xFF3A4F41);
        g.text(font, Component.translatable("fleet.engLblFuelPipe"), cx + 4, engY - 12, 0xFFFFC870, false);
        g.text(font, Component.translatable("fleet.engLblTank"), tankX - 6, tankY + 21, 0xFFA8E6CF, false);

        // Left side: Engine -> Horizontal Drive Shaft -> 90° downward shaft -> Underwater Propeller
        int elbowX = engX - 52;
        int propY = waterY + 10;
        drawPipeBar(g, elbowX + 6, engY + 6, engX - 2, engY + 10, 0xFFAAB4BE);
        drawPipeBar(g, elbowX + 6, engY + 6, elbowX + 10, propY, 0xFFAAB4BE);
        drawFlowPulse(g, engX - 4, elbowX + 8, engY + 7, now, 0xFF7FE3FF, true);
        drawVerticalPulse(g, elbowX + 7, engY + 10, propY - 2, now, 0xFF7FE3FF);
        node(g, Fleet.driveShaft, elbowX + 26, engY, mx, my, 0xFF223D54);
        node(g, Fleet.driveShaft, elbowX, engY, mx, my, 0xFF2E4F6B);
        node(g, Fleet.propeller, elbowX, propY, mx, my, 0xFF1D4E73);
        g.text(font, Component.translatable("fleet.engLblShaft"), elbowX - 38, engY + 4, 0xFF9EDBFF, false);
        g.text(font, Component.translatable("fleet.engLblProp"), elbowX + 22, propY + 4, 0xFF80F2FF, false);
    }

    /** Page 2: Visual side-by-side comparison of Steam, Gas, and Petrol engines. */
    private void drawEngineComparison(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my) {
        int colW = (bw - 16) / 3;
        drawEngineCard(g, bx + 4, by + 5, colW - 2, bh - 10, mx, my,
            "fleet.engCardSteam", Fleet.steamBoiler, Fleet.steamEngine, Fleet.smokestack, Items.COAL, 5, 2, 0xFFE09F3E);
        drawEngineCard(g, bx + 8 + colW, by + 5, colW - 2, bh - 10, mx, my,
            "fleet.engCardGas", Fleet.gasEngine, Fleet.exhaustPipe, Fleet.fuelTank, Fleet.gasCylinder, 4, 4, 0xFF56CFE1);
        drawEngineCard(g, bx + 12 + colW * 2, by + 5, colW - 2, bh - 10, mx, my,
            "fleet.engCardPetrol", Fleet.petrolEngine, Fleet.exhaustPipe, Fleet.fuelTank, Fleet.fuelCanister, 5, 5, 0xFFFF6B6B);
    }

    private void drawEngineCard(GuiGraphicsExtractor g, int x, int y, int w, int h, int mx, int my,
            String titleKey, ItemLike a, ItemLike b, ItemLike c, ItemLike fuel, int power, int start, int accent) {
        g.fill(x, y, x + w, y + h, 0x550A1826);
        frame(g, x, y, x + w, y + h, accent);
        g.text(font, Component.translatable(titleKey), x + 5, y + 5, accent, false);
        int iy = y + 20;
        node(g, a, x + 5, iy, mx, my, 0xFF1F384D);
        node(g, b, x + 29, iy, mx, my, 0xFF1F384D);
        node(g, c, x + 53, iy, mx, my, 0xFF1F384D);
        node(g, fuel, x + 77, iy, mx, my, 0xFF2E3A28);
        drawStatBar(g, x + 6, y + 48, w - 12, Component.translatable("fleet.engStatPower"), power, accent);
        drawStatBar(g, x + 6, y + 68, w - 12, Component.translatable("fleet.engStatStart"), start, 0xFF7AE582);
    }

    private void drawStatBar(GuiGraphicsExtractor g, int x, int y, int w, Component label, int filled, int color) {
        g.text(font, label, x, y, 0xFFD9E6EE, false);
        int segW = Math.max(8, (w - 12) / 5);
        for (int i = 0; i < 5; i++) {
            int sx = x + i * (segW + 2);
            g.fill(sx, y + 10, sx + segW, y + 15, i < filled ? color : 0x44FFFFFF);
        }
    }

    /** Page 3: Fuel tanks, coal bunkers, and 6-way fuel pipe connections. */
    private void drawFuelPiping(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my, long now) {
        int leftX = bx + 20, rightX = bx + bw - 54;
        // Row 1: Coal Bunker -> Fuel Pipes -> Steam Boiler
        int r1 = by + 16;
        node(g, Items.COAL, leftX, r1, mx, my, 0xFF2B2D42);
        node(g, Fleet.coalBunker, leftX + 26, r1, mx, my, 0xFF3E3A36);
        drawPipeBar(g, leftX + 46, r1 + 6, rightX - 2, r1 + 10, 0xFFD08C3A);
        drawFlowPulse(g, leftX + 48, rightX - 4, r1 + 7, now, 0xFFFFB703, false);
        node(g, Fleet.fuelPipe, bx + bw / 2 - 26, r1, mx, my, 0xFF1E374D);
        node(g, Fleet.fuelPipe, bx + bw / 2 + 12, r1, mx, my, 0xFF1E374D);
        node(g, Fleet.steamBoiler, rightX, r1, mx, my, 0xFF5A2A27);
        g.text(font, Component.translatable("fleet.engBonusFuel"), bx + bw / 2 - 42, r1 + 21, 0xFF80ED99, false);

        // Row 2: Fuel Canister + Fuel Tank -> Fuel Pipes -> Gas / Petrol Engine
        int r2 = by + 62;
        node(g, Fleet.fuelCanister, leftX, r2, mx, my, 0xFF4D2929);
        node(g, Fleet.fuelTank, leftX + 26, r2, mx, my, 0xFF3A4F41);
        drawPipeBar(g, leftX + 46, r2 + 6, rightX - 2, r2 + 10, 0xFFD08C3A);
        drawFlowPulse(g, leftX + 48, rightX - 4, r2 + 7, now, 0xFFFF6B6B, false);
        node(g, Fleet.fuelPipe, bx + bw / 2 - 26, r2, mx, my, 0xFF1E374D);
        node(g, Fleet.fuelPipe, bx + bw / 2 + 12, r2, mx, my, 0xFF1E374D);
        node(g, Fleet.petrolEngine, rightX, r2, mx, my, 0xFF5A2A27);
        node(g, Fleet.gasEngine, rightX + 22, r2, mx, my, 0xFF2B4C59);
        g.text(font, Component.translatable("fleet.engBonusAutoFeed"), bx + 20, r2 + 22, 0xFFFFD88A, false);
    }

    /** Page 4: Wide Smokestack (Steam) vs Slim Exhaust Pipe (Gas & Petrol). */
    private void drawExhaustComparison(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my, long now) {
        int mid = bx + bw / 2;
        g.fill(mid, by + 6, mid + 1, by + bh - 18, 0x44FFFFFF);

        // Left: Steam + Wide Smokestack
        int lx = bx + bw / 4 - 8;
        drawSmoke(g, lx + 8, by + 12, now, 0xDDCCCCCC);
        node(g, Fleet.smokestack, lx, by + 18, mx, my, 0xFF253A4B);
        node(g, Fleet.smokestack, lx, by + 40, mx, my, 0xFF253A4B);
        node(g, Fleet.steamBoiler, lx - 14, by + 64, mx, my, 0xFF5A2A27);
        node(g, Fleet.steamEngine, lx + 12, by + 64, mx, my, 0xFF5A2A27);
        g.text(font, Component.translatable("fleet.engExSteam"), bx + 10, by + 8, 0xFFFFD88A, false);
        g.text(font, Component.translatable("fleet.engBonusExhaust"), bx + 10, by + 22, 0xFF80ED99, false);

        // Right: Gas / Petrol + Slim Exhaust Pipe
        int rx = bx + (bw * 3) / 4 - 8;
        drawSmoke(g, rx + 8, by + 12, now, 0xBB9CD8FF);
        node(g, Fleet.exhaustPipe, rx, by + 18, mx, my, 0xFF253A4B);
        node(g, Fleet.exhaustPipe, rx, by + 40, mx, my, 0xFF253A4B);
        node(g, Fleet.gasEngine, rx - 14, by + 64, mx, my, 0xFF2B4C59);
        node(g, Fleet.petrolEngine, rx + 12, by + 64, mx, my, 0xFF5A2A27);
        g.text(font, Component.translatable("fleet.engExMotor"), mid + 8, by + 8, 0xFF7FE3FF, false);
        g.text(font, Component.translatable("fleet.engBonusExhaust"), mid + 8, by + 22, 0xFF80ED99, false);

        g.text(font, Component.translatable("fleet.engExWarning"), bx + 12, by + bh - 13, 0xFFFF8E72, false);
    }

    /** Page 5: Mechanical Drive Shaft with 90° underwater drop to Propeller and lateral Paddlewheels. */
    private void drawDriveShafts(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my, long now) {
        int mid = bx + bw / 2;
        int waterY = by + 66;
        g.fill(bx + 1, waterY, bx + bw - 1, by + bh - 1, 0x661C6EA4);
        g.fill(mid, by + 6, mid + 1, by + bh - 4, 0x44FFFFFF);

        // Left: 90-deg drop to underwater Propeller
        g.text(font, Component.translatable("fleet.engShaftPropTitle"), bx + 8, by + 6, 0xFF80F2FF, false);
        int engX = bx + 116, engY = by + 26, elbowX = bx + 38, propY = waterY + 10;
        drawPipeBar(g, elbowX + 6, engY + 6, engX, engY + 10, 0xFFAAB4BE);
        drawPipeBar(g, elbowX + 6, engY + 6, elbowX + 10, propY, 0xFFAAB4BE);
        drawFlowPulse(g, engX - 2, elbowX + 8, engY + 7, now, 0xFF7FE3FF, true);
        drawVerticalPulse(g, elbowX + 7, engY + 10, propY - 2, now, 0xFF7FE3FF);
        node(g, Fleet.petrolEngine, engX, engY, mx, my, 0xFF5A2A27);
        node(g, Fleet.driveShaft, bx + 78, engY, mx, my, 0xFF223D54);
        node(g, Fleet.driveShaft, elbowX, engY, mx, my, 0xFF2E4F6B);
        node(g, Fleet.driveShaft, elbowX, by + 48, mx, my, 0xFF223D54);
        node(g, Fleet.propeller, elbowX, propY, mx, my, 0xFF1D4E73);
        g.text(font, Component.translatable("fleet.engBonusShaft"), bx + 64, waterY + 14, 0xFF80ED99, false);

        // Right: Side Paddlewheels from Steam Engine
        g.text(font, Component.translatable("fleet.engShaftPaddleTitle"), mid + 8, by + 6, 0xFFFFD88A, false);
        int rcx = mid + bw / 4 - 8, ry = by + 46;
        drawPipeBar(g, rcx - 50, ry + 6, rcx + 64, ry + 10, 0xFFAAB4BE);
        drawFlowPulse(g, rcx, rcx - 48, ry + 7, now, 0xFFFFD88A, true);
        drawFlowPulse(g, rcx + 16, rcx + 62, ry + 7, now, 0xFFFFD88A, false);
        node(g, Fleet.paddleWheel, rcx - 60, ry, mx, my, 0xFF3E4A36);
        node(g, Fleet.driveShaft, rcx - 30, ry, mx, my, 0xFF223D54);
        node(g, Fleet.steamEngine, rcx, ry, mx, my, 0xFF5A2A27);
        node(g, Fleet.driveShaft, rcx + 30, ry, mx, my, 0xFF223D54);
        node(g, Fleet.paddleWheel, rcx + 60, ry, mx, my, 0xFF3E4A36);
        g.text(font, Component.translatable("fleet.engBonusShaft"), mid + 28, waterY + 14, 0xFF80ED99, false);
    }

    /** Page 6: Modern Bridge Control Console & Engine Order Telegraph diagram. */
    private void drawBridgeAndTelegraph(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my, long now) {
        // Large 3D Bridge Helm showcase on left
        int hx = bx + 20, hy = by + 22;
        g.fill(hx - 6, hy - 6, hx + 46, hy + 46, 0x66081421);
        frame(g, hx - 6, hy - 6, hx + 46, hy + 46, 0xFF56CFE1);
        ItemStack helmStack = new ItemStack(Fleet.bridgeHelm);
        g.pose().pushMatrix().translate(hx, hy).scale(2.5f, 2.5f);
        g.item(helmStack, 0, 0);
        g.pose().popMatrix();
        if (mx >= hx - 6 && mx < hx + 46 && my >= hy - 6 && my < hy + 46) hoveredStack = helmStack;
        g.text(font, Component.translatable("fleet.engBridgeBonus"), hx - 8, hy + 52, 0xFF80ED99, false);

        // Telegraph order strip on right
        int tx = bx + 92, ty = by + 16;
        g.text(font, Component.translatable("fleet.engTelegraphHint"), tx, ty, 0xFFFFD88A, false);
        int active = (int) ((now / 900L) % 6) - 1; // cycles -1..4
        int cellW = Math.max(36, (bw - 108) / 6);
        for (int ord = -1; ord <= 4; ord++) {
            int cx = tx + (ord + 1) * (cellW + 2);
            int cy = ty + 18;
            boolean on = ord == active;
            int col = ord == -1 ? 0xFFB83B3B : ord == 0 ? 0xFF4A5759 : ord == 4 ? 0xFFD95D39 : 0xFF2D8A68;
            g.fill(cx, cy, cx + cellW, cy + 24, on ? col : 0x5512263A);
            frame(g, cx, cy, cx + cellW, cy + 24, on ? 0xFFFFE599 : 0xFF4B7FA3);
            Component lbl = Component.translatable("fleet.tgBtn." + ord);
            g.text(font, lbl, cx + (cellW - font.width(lbl)) / 2, cy + 8, on ? 0xFFFFFFFF : 0xFFB8D4E3, false);
        }
        g.text(font, Component.translatable("fleet.engTelegraphKeys"), tx, ty + 52, 0xFFB8E2EC, false);
        g.text(font, Component.translatable("fleet.engTelegraphRmb"), tx, ty + 66, 0xFFD9E6EE, false);
    }

    /** Page 7: 5-step visual build checklist + Class 17 ready-built Motor Launch tip. */
    private void drawStepByStepChecklist(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int mx, int my) {
        ItemLike[][] steps = {
            { Items.SPRUCE_PLANKS, Fleet.cutwater },
            { Fleet.propeller, Fleet.rudder },
            { Fleet.petrolEngine, Fleet.driveShaft },
            { Fleet.fuelTank, Fleet.fuelPipe },
            { Fleet.bridgeHelm, Fleet.exhaustPipe }
        };
        int stepW = (bw - 24) / 5;
        for (int i = 0; i < 5; i++) {
            int sx = bx + 6 + i * (stepW + 3), sy = by + 10;
            g.fill(sx, sy, sx + stepW, sy + 68, 0x550A1826);
            frame(g, sx, sy, sx + stepW, sy + 68, 0xFF56CFE1);
            g.text(font, Component.literal((i + 1) + "."), sx + 4, sy + 4, 0xFFFFD88A, false);
            node(g, steps[i][0], sx + (stepW - 18) / 2, sy + 16, mx, my, 0xFF1F384D);
            node(g, steps[i][1], sx + (stepW - 18) / 2, sy + 40, mx, my, 0xFF1F384D);
            if (i < 4) g.text(font, Component.literal("→"), sx + stepW - 2, sy + 32, 0xFFFFD88A, false);
        }
        g.text(font, Component.translatable("fleet.engClass17Tip"), bx + 10, by + bh - 16, 0xFF80ED99, false);
    }

    private void node(GuiGraphicsExtractor g, ItemLike item, int x, int y, int mx, int my, int bg) {
        g.fill(x - 1, y - 1, x + 17, y + 17, bg);
        frame(g, x - 1, y - 1, x + 17, y + 17, 0x887EC4E8);
        ItemStack stack = new ItemStack(item);
        g.item(stack, x, y);
        if (mx >= x - 1 && mx < x + 17 && my >= y - 1 && my < y + 17) hoveredStack = stack;
    }

    private static void drawPipeBar(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        g.fill(Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2), Math.max(y1, y2), color);
    }

    private static void drawFlowPulse(GuiGraphicsExtractor g, int fromX, int toX, int y, long now, int color, boolean rightToLeft) {
        int dist = Math.abs(toX - fromX);
        if (dist < 4) return;
        int phase = (int) ((now / 45L) % dist);
        int px = rightToLeft ? fromX - phase : fromX + phase;
        g.fill(px - 2, y, px + 3, y + 3, color);
    }

    private static void drawVerticalPulse(GuiGraphicsExtractor g, int x, int topY, int botY, long now, int color) {
        int dist = Math.max(4, botY - topY);
        int py = topY + (int) ((now / 45L) % dist);
        g.fill(x, py - 2, x + 3, py + 3, color);
    }

    private static void drawSmoke(GuiGraphicsExtractor g, int x, int baseY, long now, int color) {
        for (int i = 0; i < 3; i++) {
            int rise = (int) (((now / 90L) + i * 5) % 14);
            int sx = x + ((i - 1) * 3) + (rise / 5);
            int sy = baseY - rise;
            g.fill(sx - 1, sy - 1, sx + 2, sy + 2, color);
        }
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int color) {
        g.fill(l, t, r, t + 1, color);
        g.fill(l, b - 1, r, b, color);
        g.fill(l, t, l + 1, b, color);
        g.fill(r - 1, t, r, b, color);
    }
}
