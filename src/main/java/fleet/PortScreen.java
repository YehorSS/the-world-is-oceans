package fleet;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

final class PortScreen extends LetterScreen {
    private final Port.Order offer;
    private boolean confirm;
    private boolean greeting;
    private int page;
    private int goodsPage;
    private int shipPage;
    private int selectedShip = 1; // 1..15 = catalog ship; 0 = player's own docked/built ship!
    private int hireRole;
    private final int[] market;

    private record ShipPreview(List<Part> parts, int blocks, int massTons, int sails, int cannons,
            double maxKnots, int minX, int maxX, int minY, int maxY, int minZ, int maxZ, double waterY) {}
    private static final Map<Integer, ShipPreview> PREVIEWS = new ConcurrentHashMap<>();

    private static ShipPreview buildPreview(List<Part> hull) {
        var h = new Hydrostatics(hull);
        int cannons = 0, minX = 0, maxX = 0, minY = 0, maxY = 0, minZ = 0, maxZ = 0;
        for (var p : hull) {
            if (Cannon.isCannon(p.state())) cannons++;
            minX = Math.min(minX, p.pos().getX()); maxX = Math.max(maxX, p.pos().getX());
            minY = Math.min(minY, p.pos().getY()); maxY = Math.max(maxY, p.pos().getY());
            minZ = Math.min(minZ, p.pos().getZ()); maxZ = Math.max(maxZ, p.pos().getZ());
        }
        double knots = h.canvas > 0
            ? new Sailing.Wind(0, 100).speedPerTick(0, 0, h.squarePower, h.foreAftPower, h.mass) * Sailing.KNOTS
            : 3.5;
        return new ShipPreview(hull, hull.size(), (int) Math.round(h.mass), h.canvas, cannons,
            knots, minX, maxX, minY, maxY, minZ, maxZ, h.equilibriumY());
    }

    private static ShipPreview previewFor(int cls) {
        return PREVIEWS.computeIfAbsent(cls, c -> buildPreview(Shipyard.design(c)));
    }

    private ShipPreview playerShipPreview() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || offer.ship().isEmpty()) return null;
        for (Ship s : mc.level.getEntitiesOfClass(Ship.class, new AABB(offer.desk()).inflate(72),
                e -> !e.isRemoved() && offer.ship().equals(e.getStringUUID()))) {
            if (!s.parts.isEmpty()) return buildPreview(s.parts);
        }
        return null;
    }

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Exchange.View.TYPE, (view, ctx) ->
            ctx.client().setScreen(new ExchangeScreen(view)));
        ClientPlayNetworking.registerGlobalReceiver(Port.Order.TYPE, (offer, ctx) ->
            ctx.client().setScreen(new PortScreen(offer)));
    }

    private PortScreen(Port.Order offer) {
        super(Component.translatable("fleet.port" + offer.tier()));
        this.offer = offer;
        greeting = offer.action() > 0;
        market = Arrays.stream(offer.market().split(",")).mapToInt(Integer::parseInt).toArray();
        if (offer.quote() != 0) selectedShip = 0; // Highlight player's own nearby ship immediately if present!
    }

    private int m(int i) { return i < market.length ? market[i] : 0; }
    private String number() {
        if (offer.ship().isEmpty()) return "";
        return offer.ship().substring(0, Math.min(8, offer.ship().length())).toUpperCase(Locale.ROOT);
    }

    private void button(int action, int x, int y, int w, Component label) {
        boolean active = (action == -page - 1) || (action == 0)
            || (page == 0 && action <= -19 && action >= -40 && (-action - 19) == selectedShip);
        addRenderableWidget(new InkButton(x, y, w, label, active, b -> {
            if (action == -10) {
                goodsPage = 1 - goodsPage;
                rebuildWidgets();
                return;
            }
            if (action == -11) {
                int maxCls = Shipyard.maxClassForTier(offer.tier());
                int pages = (maxCls + 2) / 3;
                shipPage = (shipPage + 1) % Math.max(1, pages);
                selectedShip = Math.min(maxCls, shipPage * 3 + 1);
                confirm = false;
                rebuildWidgets();
                return;
            }
            if (action == -12) {
                hireRole = (hireRole + 1) % Crew.Role.ALL.length;
                rebuildWidgets();
                return;
            }
            if (action <= -19 && action >= -40) {
                selectedShip = -action - 19; // 0 = My Ship, 1..15 = Catalog class
                confirm = false;
                rebuildWidgets();
                return;
            }
            if (action < 0) {
                page = -action - 1;
                greeting = false;
                confirm = false;
                rebuildWidgets();
                return;
            }
            if (action == 2 && !confirm) {
                confirm = true;
                b.setMessage(Component.translatable("fleet.confirm", number(), Math.abs(offer.quote())));
                return;
            }
            if (action != 0) ClientPlayNetworking.send(new Port.Order(offer.desk(), action, offer.ship(),
                offer.quote(), action == 30 ? 0 : offer.tier(), offer.market()));
            onClose();
        }));
    }

    @Override protected void init() {
        int x = width / 2 - 150, y = height / 2 - 76;
        if (greeting) {
            int target = HarborNpc.Job.of(offer.action() - 1).page;
            button(target == 3 ? 30 : -target - 1, x, y + 106, 300, Component.translatable(target == 3 ? "fleet.board" : "fleet.tab" + target));
            button(0, x, y + 130, 300, Component.translatable("gui.done"));
            return;
        }
        for (int i = 0; i < 4; i++) {
            button(-i - 1, x + i * 60, y, 58, Component.translatable("fleet.tab" + i));
        }
        button(30, x + 240, y, 60, Component.translatable("fleet.board"));
        y += 27;
        if (page == 0) {
            int maxCls = Shipyard.maxClassForTier(offer.tier());
            if (selectedShip > maxCls) selectedShip = maxCls;
            if (selectedShip == 0 && offer.quote() == 0) selectedShip = 1;
            int pages = (maxCls + 2) / 3;
            if (shipPage >= pages) shipPage = 0;
            int start = shipPage * 3 + 1;
            int end = Math.min(maxCls, start + 2);

            // Left column: 3 catalog ship buttons per page + page switcher + "My Ship" button
            for (int cls = start; cls <= end; cls++) {
                String clsKey = "fleet." + NavalArchitect.KEYS[cls - 1];
                String prefix = (cls == selectedShip) ? "▸ " : "";
                String title = prefix + Component.translatable(clsKey).getString() + " · " + Port.price(cls);
                button(-19 - cls, x, y + 21 * (cls - start), 124,
                    Component.literal(font.plainSubstrByWidth(title, 114)));
            }
            if (pages > 1) {
                button(-11, x, y + 65, 124, Component.translatable("fleet.moreShips", shipPage + 1, pages));
            }
            if (offer.quote() != 0) {
                String myLabel = (selectedShip == 0 ? "▸ " : "")
                    + Component.translatable("fleet.myShipBtn", Math.abs(offer.quote())).getString();
                button(-19, x, y + 87, 124, Component.literal(font.plainSubstrByWidth(myLabel, 114)));
            }

            // Right column below the 3D Isometric Miniature & Live Specs: Buy OR Sell/Register/Insure!
            if (selectedShip == 0 && offer.quote() != 0) {
                int saleVal = Math.abs(offer.quote());
                button(2, x + 130, y + 87, 170, Component.translatable("fleet.sell", number(), saleVal));
                if (offer.quote() < 0) {
                    button(1, x, y + 109, 124, Component.translatable("fleet.registerShort"));
                } else if (m(20) == 0) {
                    button(22, x, y + 109, 124, Component.translatable("fleet.insure", m(21)));
                }
            } else {
                int cls = Math.clamp(selectedShip, 1, maxCls);
                String clsName = Component.translatable("fleet." + NavalArchitect.KEYS[cls - 1]).getString();
                button(100 + cls, x + 130, y + 87, 170,
                    Component.literal(font.plainSubstrByWidth("Купить: " + clsName + " · " + Port.price(cls) + " кр.", 160)));
            }
        } else if (page == 1) {
            var city = new Economy.City(1, 0);
            city.stage = m(0);
            city.warehouse = m(15);
            city.exportGood = m(13);
            city.importGood = m(14);
            city.stock = new int[]{m(2), m(3), m(4), m(10), m(11), m(12)};
            int base = goodsPage * 3;
            for (int row = 0; row < 3; row++) {
                int g = base + row;
                int sellAct = g < 3 ? 6 + g : 50 + (g - 3);
                int buyAct = g < 3 ? 9 + g : 53 + (g - 3);
                var label = Component.translatable("fleet.batch" + g);
                button(sellAct, x, y + 22 * row, 148, Component.translatable("fleet.give", label, city.price(g)));
                button(buyAct, x + 152, y + 22 * row, 148, Component.translatable("fleet.take", label, city.buy(g)));
            }
            button(-10, x, y + 68, 148, Component.translatable(goodsPage == 0 ? "fleet.moreGoods" : "fleet.baseGoods"));
            if (m(15) < 3)
                button(23, x + 152, y + 68, 148, Component.translatable("fleet.warehouse", m(15), Economy.WAREHOUSE_COST));
            button(12, x, y + 90, 148, Component.translatable("fleet.barterShort"));
            button(16, x + 152, y + 90, 148, Component.translatable("fleet.convertShort"));
        } else if (page == 2) {
            if (m(5) == 0) {
                button(13, x, y, 148, Component.translatable("fleet.merchant"));
                button(14, x + 152, y, 148, Component.translatable("fleet.pirate"));
            } else {
                button(15, x, y, 148, Component.translatable("fleet.collect" + m(5), m(6)));
                if (m(7) < 3) button(18, x + 152, y, 148, Component.translatable("fleet.hire", m(7)));
            }
            if (!offer.ship().isEmpty()) {
                var role = Crew.Role.byOrdinal(hireRole);
                button(-12, x, y + 23, 134, Component.translatable("fleet.rolePick", Component.translatable(role.key())));
                button(80 + hireRole, x + 138, y + 23, 162,
                    Component.translatable("fleet.hireRole", Component.translatable(role.key()), role.hireCost));
            }
            if (m(8) == 0) button(17, x, y + 46, 300, Component.translatable("fleet.rule" + m(0)));
            if (m(8) == 1) {
                button(20, x, y + 46, 108, Component.translatable("fleet.tax" + m(0), m(9)));
                button(24, x + 111, y + 46, 62, Component.translatable("fleet.taxRate", m(16)));
                button(60, x + 176, y + 46, 64, Component.translatable("fleet.diplomacyBtn"));
                button(21, x + 243, y + 46, 57, Component.translatable("fleet.resign"));
                for (int b = 0; b < 6; b++) {
                    int bx = x + (b % 3) * 101;
                    int by = y + 70 + (b / 3) * 22;
                    button(61 + b, bx, by, 98, Component.translatable("fleet.bldgBtn." + Kingdoms.BUILDING_KEYS[b]));
                }
            }
        } else {
            button(25, x, y, 148, Component.translatable("fleet.loanTake", Economy.LOAN_STEP));
            if (m(17) > 0) button(26, x + 152, y, 148, Component.translatable("fleet.loanPay", Math.min(m(17), Economy.LOAN_STEP)));
            if (m(18) < 3) button(27, x, y + 21, 148, Component.translatable("fleet.fleetSend", m(18), Economy.FLEET_CHARTER_COST));
            if (m(18) > 0) button(28, x + 152, y + 21, 148, Component.translatable("fleet.fleetStop"));
            button(90, x, y + 42, 148, Component.translatable("fleet.freightTakeBtn", Piracy.FREIGHT_DEPOSIT));
            button(91, x + 152, y + 42, 148, Component.translatable("fleet.freightDeliverBtn"));
            button(92, x, y + 63, 148, Component.translatable("fleet.contrabandBuyBtn", Piracy.CONTRABAND_BUY));
            button(93, x + 152, y + 63, 148, Component.translatable("fleet.contrabandSellBtn", Piracy.CONTRABAND_SELL));
            button(95, x, y + 84, 148, Component.translatable("fleet.marqueBtn", Piracy.MARQUE_COST));
            button(94, x + 152, y + 84, 148, Component.translatable("fleet.clearWantedBtn"));
        }
        button(0, x + (page == 0 && selectedShip == 0 && (offer.quote() < 0 || m(20) == 0) ? 130 : 0),
            y + (page == 0 ? 109 : 120),
            (page == 0 && selectedShip == 0 && (offer.quote() < 0 || m(20) == 0)) ? 170 : 300,
            Component.translatable("gui.done"));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int x = width / 2, y = height / 2;
        if (greeting) {
            var job = HarborNpc.Job.of(offer.action() - 1);
            line(graphics, HarborNpc.nameOf(offer.action() - 1), x, y - 95, WINE);
            var item = switch (job) {
                case SHIPWRIGHT -> Fleet.wheel.asItem();
                case MERCHANT -> Items.EMERALD;
                case CLERK -> Items.WRITABLE_BOOK;
                case SAILOR -> Fleet.sail.asItem();
                case BROKER -> Items.PAPER;
                case KEEPER -> Items.LANTERN;
                case CAPTAIN -> Items.SPYGLASS;
                case CHANCELLOR -> Items.GOLD_INGOT;
            };
            graphics.pose().pushMatrix().translate(x - 22, y - 74).scale(2.75f, 2.75f);
            graphics.item(item.getDefaultInstance(), 0, 0);
            graphics.pose().popMatrix();
            line(graphics, Component.translatable(job.key() + ".hello"), x, y - 21, INK);
            line(graphics, Component.translatable(job.key() + ".tip"), x, y - 6, NAVY);
            line(graphics, Component.translatable("fleet.stage" + m(0)), x, y + 12, WINE);
            return;
        }
        line(graphics, Component.translatable("fleet.stage" + m(0))
            .append("   •   ").append(Component.translatable("fleet.wallet", FleetClient.crowns)), x, y - 95, WINE);
        if (page == 0) {
            ShipPreview pv = selectedShip == 0 ? playerShipPreview() : previewFor(Math.max(1, selectedShip));
            if (pv == null) pv = previewFor(1);
            drawIsometricShipCard(graphics, width / 2 - 20, height / 2 - 49, 170, pv, selectedShip);
        } else if (page == 1) {
            line(graphics, Component.translatable("fleet.spec",
                Component.translatable("fleet.good" + m(13)),
                Component.translatable("fleet.good" + m(14))), x, y + 63, NAVY);
        } else if (page == 2) {
            if (m(8) != 1) {
                line(graphics, m(0) < 4 ?
                    Component.translatable("fleet.progress", m(1), 16 * (m(0) + 1)) :
                    Component.translatable("fleet.stage4"), x, y + 34, NAVY);
                line(graphics, Component.translatable("fleet.portTaxInfo", m(16), m(15)), x, y + 48, INK);
            } else {
                line(graphics, Component.translatable("fleet.portTaxInfo", m(16), m(15)), x, y + 66, INK);
            }
        } else {
            var stat = m(23) == 1
                ? Component.translatable("fleet.bankruptStatus", m(17))
                : Component.translatable("fleet.loanStatus", m(17), Economy.LOAN_MAX)
                    .append(" · ").append(Component.translatable("fleet.routesStatus", m(18), m(19), m(22)));
            line(graphics, Component.literal(font.plainSubstrByWidth(stat.getString(), 296)), x, y + 58, m(23) == 1 ? WINE : NAVY);
        }
    }

    /**
     * Detailed 3D Isometric Turntable Renderer:
     * Projects every block of the ship (catalog or player's own custom-built vessel) in 3D perspective
     * with live slow turntable rotation, depth-sorted 3-face shading (top/left/right), and waterline plane.
     */
    private void drawIsometricShipCard(GuiGraphicsExtractor g, int px, int py, int pw, ShipPreview pv, int cls) {
        int boxH = 60;
        // Deep admiralty blueprint frame with subtle grid & brass border
        g.fill(px, py, px + pw, py + boxH, 0xF00E1B2A);
        for (int gx = px + 14; gx < px + pw; gx += 14) g.fill(gx, py + 1, gx + 1, py + boxH - 1, 0x1A5BA4CF);
        for (int gy = py + 12; gy < py + boxH; gy += 12) g.fill(px + 1, gy, px + pw - 1, gy + 1, 0x1A5BA4CF);
        g.fill(px, py, px + pw, py + 1, 0xFFC89B54);
        g.fill(px, py + boxH - 1, px + pw, py + boxH, 0xFFC89B54);
        g.fill(px, py, px + 1, py + boxH, 0xFFC89B54);
        g.fill(px + pw - 1, py, px + pw, py + boxH, 0xFFC89B54);

        // Smooth gentle turntable oscillation around classic 3/4 naval bow-quarter view (~38 deg +- 18 deg)
        double t = (System.currentTimeMillis() % 9000L) / 9000.0 * Math.PI * 2.0;
        double yaw = Math.toRadians(36.0 + 18.0 * Math.sin(t));
        double cosY = Math.cos(yaw), sinY = Math.sin(yaw);
        double pitchSin = 0.42, pitchCos = 0.907; // ~25 deg elevation look-down

        double midX = (pv.minX + pv.maxX) * 0.5;
        double midY = (pv.minY + pv.maxY) * 0.5;
        double midZ = (pv.minZ + pv.maxZ) * 0.5;
        double spanLen = Math.max(8, Math.hypot(pv.maxZ - pv.minZ + 2, pv.maxX - pv.minX + 2));
        double spanH = Math.max(6, pv.maxY - pv.minY + 2);
        float scale = (float) Math.min((pw - 18.0) / spanLen, (boxH - 10.0) / (spanH * pitchCos + 3.0));
        int halfW = Math.max(1, Math.round(scale * 0.55f));
        int halfH = Math.max(1, Math.round(scale * 0.48f));
        float cx = px + pw * 0.5f;
        float cy = py + boxH * 0.54f;

        // Waterline translucent horizon shimmer at pv.waterY
        int wy = (int) Math.clamp(cy - (pv.waterY - midY) * pitchCos * scale, py + 4, py + boxH - 3);
        g.fill(px + 2, wy, px + pw - 2, py + boxH - 1, 0x38207AB8);
        g.fill(px + 2, wy, px + pw - 2, wy + 1, 0x8852C5F2);

        // Depth-sort parts back-to-front along camera ray
        int n = pv.parts.size();
        Integer[] order = new Integer[n];
        double[] depths = new double[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
            var p = pv.parts.get(i).pos();
            double dx = p.getX() - midX, dy = p.getY() - midY, dz = p.getZ() - midZ;
            double rz = -dx * sinY + dz * cosY;
            depths[i] = rz * pitchCos + dy * pitchSin;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> depths[i]));

        for (int idx : order) {
            Part part = pv.parts.get(idx);
            var p = part.pos();
            double dx = p.getX() - midX, dy = p.getY() - midY, dz = p.getZ() - midZ;
            double rx = dx * cosY + dz * sinY;
            double rz = -dx * sinY + dz * cosY;
            int sx = Math.round((float) (cx + rx * scale));
            int sy = Math.round((float) (cy - (dy * pitchCos - rz * pitchSin * 0.55) * scale));
            if (sx - halfW < px + 1 || sx + halfW >= px + pw - 1 || sy - halfH < py + 1 || sy + halfH >= py + boxH - 1) {
                continue;
            }
            int base = colorOf(part.state());
            boolean thin = Sail.isSail(part.state()) || Mast.isMast(part.state()) || part.state().is(Fleet.rail) || part.state().is(Fleet.shroud);
            if (thin) {
                int tw = Mast.isMast(part.state()) ? Math.max(1, halfW / 2) : halfW;
                g.fill(sx - tw, sy - halfH, sx + tw + 1, sy + halfH + 1, base);
            } else {
                // 3-face isometric voxel: bright top cap, sunlit left side, shaded right side
                int topCol = shade(base, 1.16f);
                int leftCol = shade(base, 0.96f);
                int rightCol = shade(base, 0.76f);
                int capH = Math.max(1, halfH / 2);
                g.fill(sx - halfW, sy - halfH, sx + halfW + 1, sy - halfH + capH, topCol);
                g.fill(sx - halfW, sy - halfH + capH, sx, sy + halfH + 1, leftCol);
                g.fill(sx, sy - halfH + capH, sx + halfW + 1, sy + halfH + 1, rightCol);
            }
        }

        // Title badge in top-left corner of blueprint box
        String badge = cls == 0
            ? ("Мой корабль #" + number())
            : Component.translatable("fleet." + NavalArchitect.KEYS[Math.clamp(cls, 1, NavalArchitect.COUNT) - 1]).getString();
        g.text(font, font.plainSubstrByWidth(badge, pw - 8), px + 4, py + 3, 0xFFFFE29A, true);

        // Detailed 2-line naval specification readout underneath blueprint
        int lenM = pv.maxZ - pv.minZ + 1;
        int beamM = pv.maxX - pv.minX + 1;
        String s1 = String.format(Locale.ROOT, "%d×%dм · %d бл. · %d т", lenM, beamM, pv.blocks, pv.massTons);
        String s2 = String.format(Locale.ROOT, "Паруса: %dм² · Орудия: %d · ~%.1f узл.", pv.sails, pv.cannons, pv.maxKnots);
        g.text(font, font.plainSubstrByWidth(s1, pw), px + 1, py + boxH + 3, INK, false);
        g.text(font, font.plainSubstrByWidth(s2, pw), px + 1, py + boxH + 13, NAVY, false);
    }

    private static int colorOf(BlockState st) {
        if (Sail.isSail(st)) {
            if (st.is(Fleet.spinnakerSail)) return 0xFFE86F5C;
            if (st.is(Fleet.stormSail)) return 0xFFD28B4E;
            if (st.is(Fleet.junkSail)) return 0xFFD96548;
            if (st.is(Fleet.lateenSail) || st.is(Fleet.crabClawSail)) return 0xFFF2DFBA;
            return 0xFFF5F2E8;
        }
        if (st.is(Fleet.figurehead) || Helm.isHelm(st)) return 0xFFFFD54F;
        if (st.is(Fleet.cutwater)) return 0xFFB87B3E;
        if (st.is(Fleet.gallery)) return 0xFFE6B85C;
        if (Cannon.isCannon(st)) return st.is(Fleet.longCannon) ? 0xFF546270 : st.is(Fleet.heavyMortar) ? 0xFF2B3038 : 0xFF3C444F;
        if (Mast.isMast(st) || st.is(Fleet.rudder)) return 0xFF5E3B1E;
        if (st.getLightEmission() > 0) return 0xFFFFE57F;
        if (st.is(Blocks.BIRCH_PLANKS) || st.is(Blocks.BIRCH_STAIRS) || st.is(Blocks.BIRCH_SLAB)) return 0xFFD8C79C;
        if (st.is(Blocks.DARK_OAK_PLANKS) || st.is(Blocks.DARK_OAK_LOG) || st.is(Blocks.DARK_OAK_STAIRS)) return 0xFF4C321C;
        if (st.is(Blocks.ACACIA_PLANKS) || st.is(Blocks.ACACIA_STAIRS)) return 0xFFB5653B;
        if (st.is(Blocks.MANGROVE_PLANKS) || st.is(Blocks.CRIMSON_PLANKS)) return 0xFF7D332D;
        if (st.is(Blocks.BAMBOO_PLANKS) || st.is(Blocks.BAMBOO_BLOCK)) return 0xFFC9B464;
        if (st.is(Blocks.JUNGLE_PLANKS)) return 0xFFA37652;
        if (st.is(Blocks.OAK_PLANKS) || st.is(Blocks.OAK_STAIRS)) return 0xFFA6834E;
        if (st.is(BlockTags.BEDS)) return 0xFFC93B3B;
        if (st.is(Blocks.CHEST) || st.is(Blocks.BARREL)) return 0xFF9C6934;
        return 0xFF7A5230;
    }

    private static int shade(int argb, float mult) {
        int r = Math.clamp(Math.round(((argb >> 16) & 0xFF) * mult), 0, 255);
        int g = Math.clamp(Math.round(((argb >> 8) & 0xFF) * mult), 0, 255);
        int b = Math.clamp(Math.round((argb & 0xFF) * mult), 0, 255);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
