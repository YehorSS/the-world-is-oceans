package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import java.util.List;
import java.util.Locale;

final class PortScreen extends LetterScreen {
    private final Port.Order offer;
    private boolean confirm;
    private boolean greeting;
    private int page;
    private int goodsPage;
    private int shipPage;
    private int selectedShip = 1;
    private int hireRole;
    private final int[] market;

    private record ShipPreview(List<Part> parts, int blocks, int massTons, int sails, int cannons,
            double maxKnots, int minZ, int maxZ, int minY, int maxY, double waterY) {}
    private static final java.util.Map<Integer, ShipPreview> PREVIEWS = new java.util.concurrent.ConcurrentHashMap<>();

    private static ShipPreview previewFor(int cls) {
        return PREVIEWS.computeIfAbsent(cls, c -> {
            var hull = Shipyard.design(c);
            var h = new Hydrostatics(hull);
            int cannons = 0, minZ = 0, maxZ = 0, minY = 0, maxY = 0;
            for (var p : hull) {
                if (Cannon.isCannon(p.state())) cannons++;
                minZ = Math.min(minZ, p.pos().getZ());
                maxZ = Math.max(maxZ, p.pos().getZ());
                minY = Math.min(minY, p.pos().getY());
                maxY = Math.max(maxY, p.pos().getY());
            }
            double knots = h.canvas > 0
                ? new Sailing.Wind(0, 100).speedPerTick(0, 0, h.canvas, h.mass) * Sailing.KNOTS
                : 3.5;
            return new ShipPreview(hull, hull.size(), (int) Math.round(h.mass), h.canvas, cannons,
                knots, minZ, maxZ, minY, maxY, h.equilibriumY());
        });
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
        market = java.util.Arrays.stream(offer.market().split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private int m(int i) { return i < market.length ? market[i] : 0; }
    private String number() { return offer.ship().isEmpty() ? "" : offer.ship().substring(0, 8).toUpperCase(Locale.ROOT); }

    private void button(int action, int x, int y, int w, Component label) {
        addRenderableWidget(new InkButton(x, y, w, label, action == -page - 1 || action == 0, b -> {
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
                rebuildWidgets();
                return;
            }
            if (action <= -20 && action >= -30) {
                selectedShip = -action - 19;
                rebuildWidgets();
                return;
            }
            if (action == -12) {
                hireRole = (hireRole + 1) % Crew.Role.ALL.length;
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
                b.setMessage(Component.translatable("fleet.confirm", number(), offer.quote()));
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
        y += 29;
        if (page == 0) {
            int maxCls = Shipyard.maxClassForTier(offer.tier());
            selectedShip = Math.clamp(selectedShip, 1, maxCls);
            int pages = (maxCls + 2) / 3;
            if (shipPage >= pages) shipPage = 0;
            int start = shipPage * 3 + 1;
            int end = Math.min(maxCls, start + 2);
            // Left column: ship class selector buttons
            for (int cls = start; cls <= end; cls++) {
                String clsName = switch (cls) {
                    case 1 -> "Плот";
                    case 2 -> "Шлюп";
                    case 3 -> "Куттер";
                    case 4 -> "Шхуна";
                    case 5 -> "Бриг";
                    case 6 -> "Каравелла";
                    default -> "Галеон";
                };
                String prefix = cls == selectedShip ? "▸ " : "";
                button(-19 - cls, x, y + 22 * (cls - start), 124, Component.literal(prefix + clsName + " · " + Port.price(cls)));
            }
            if (pages > 1) {
                button(-11, x, y + 68, 124, Component.translatable("fleet.moreShips", shipPage + 1, pages));
            }
            // Right column: Buy selected ship button (below miniature & specs)
            int buyAct = selectedShip <= 3 ? (2 + selectedShip) : (66 + selectedShip);
            button(buyAct, x + 132, y + 72, 168, Component.translatable("fleet.buy" + selectedShip, Port.price(selectedShip)));

            // Bottom row: docked ship register / sell / insure
            if (offer.quote() != 0) {
                if (offer.quote() < 0) {
                    button(1, x, y + 96, 300, Component.translatable("fleet.register", number()));
                } else {
                    button(2, x, y + 96, 148, Component.translatable("fleet.sell", number(), offer.quote()));
                    if (m(20) == 0)
                        button(22, x + 152, y + 96, 148, Component.translatable("fleet.insure", m(21)));
                }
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
            if (m(18) < 3) button(27, x, y + 24, 148, Component.translatable("fleet.fleetSend", m(18), Economy.FLEET_CHARTER_COST));
            if (m(18) > 0) button(28, x + 152, y + 24, 148, Component.translatable("fleet.fleetStop"));
        }
        button(0, x, y + 120, 300, Component.translatable("gui.done"));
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
            drawShipPreview(graphics, width / 2 - 18, height / 2 - 47, 168, 70, selectedShip);
            if (offer.quote() == 0) line(graphics, Component.translatable("fleet.none"), x, y + 58, NAVY);
            else if (m(20) == 1) line(graphics, Component.translatable("fleet.insuredBadge"), x + 75, y + 58, NAVY);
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
            line(graphics, m(23) == 1
                ? Component.translatable("fleet.bankruptStatus", m(17))
                : Component.translatable("fleet.loanStatus", m(17), Economy.LOAN_MAX), x, y + 10, m(23) == 1 ? WINE : INK);
            line(graphics, Component.translatable("fleet.routesStatus", m(18), m(19), m(22)), x, y + 26, NAVY);
            if (m(24) == 0) line(graphics, Component.translatable("fleet.needPort"), x, y + 42, WINE);
        }
    }

    private void drawShipPreview(GuiGraphicsExtractor g, int px, int py, int pw, int ph, int cls) {
        var pv = previewFor(cls);
        int boxH = 46;
        // Dark-navy blueprint box for the live 2D side-profile ship miniature
        g.fill(px, py, px + pw, py + boxH, 0xE6102030);
        g.fill(px, py, px + pw, py + 1, 0xFFB88A49);
        g.fill(px, py + boxH - 1, px + pw, py + boxH, 0xFFB88A49);
        g.fill(px, py, px + 1, py + boxH, 0xFFB88A49);
        g.fill(px + pw - 1, py, px + pw, py + boxH, 0xFFB88A49);

        int spanZ = Math.max(1, pv.maxZ - pv.minZ + 1);
        int spanY = Math.max(1, pv.maxY - pv.minY + 1);
        float scale = Math.min((pw - 12f) / spanZ, (boxH - 8f) / spanY);
        int cell = Math.max(1, (int) Math.ceil(scale));
        float ox = px + (pw - spanZ * scale) * 0.5f;
        float oy = py + boxH - 4 - (0 - pv.minY) * scale;

        // Ocean waterline band inside miniature
        int waterPy = (int) Math.clamp(py + boxH - 4 - (pv.waterY - pv.minY) * scale, py + 2, py + boxH - 2);
        g.fill(px + 1, waterPy, px + pw - 1, py + boxH - 1, 0x552277B8);

        // Draw every block in 2D side profile (bow -> right, stern -> left)
        for (var part : pv.parts) {
            var st = part.state();
            int color = 0xFF8C5A32;
            if (Sail.isSail(st)) color = st.is(Fleet.lateenSail) || st.is(Fleet.junkSail) ? 0xFFE6C58C : 0xFFF5F1E3;
            else if (Mast.isMast(st)) color = 0xFF5A371C;
            else if (st.is(Fleet.wheel)) color = 0xFFFFD54F;
            else if (Cannon.isCannon(st)) color = 0xFF333C47;
            else if (st.is(Fleet.rudder)) color = 0xFF4B2E16;
            else if (st.getLightEmission() > 0) color = 0xFFFFE57F;
            int sx = (int) (ox + (part.pos().getZ() - pv.minZ) * scale);
            int sy = (int) (py + boxH - 4 - (part.pos().getY() - pv.minY + 1) * scale);
            if (sx >= px + 1 && sx + cell <= px + pw - 1 && sy >= py + 1 && sy + cell <= py + boxH - 1) {
                g.fill(sx, sy, sx + cell, sy + cell, color);
            }
        }

        // Live specs underneath miniature
        String s1 = String.format(Locale.ROOT, "Блоки: %d · Масса: %dт", pv.blocks, pv.massTons);
        String s2 = String.format(Locale.ROOT, "Паруса: %dм² · Пушки: %d · %.1f узл.", pv.sails, pv.cannons, pv.maxKnots);
        g.text(font, font.plainSubstrByWidth(s1, pw), px + 2, py + boxH + 3, INK, false);
        g.text(font, font.plainSubstrByWidth(s2, pw), px + 2, py + boxH + 13, NAVY, false);
    }
}
