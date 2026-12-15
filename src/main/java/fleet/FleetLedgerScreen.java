package fleet;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class FleetLedgerScreen extends LetterScreen {
    private final Screen parent;
    private int index;
    private EditBox nameInput;

    FleetLedgerScreen(Screen parent) {
        super(Component.translatable("fleet.ledgerTitle"));
        this.parent = parent;
    }

    @Override protected void init() {
        var summary = FleetClient.summary;
        int x = width / 2 - 148, y = height / 2 - 74;
        if (summary != null && !summary.ships().isEmpty()) {
            index = Math.floorMod(index, summary.ships().size());
            var ship = summary.ships().get(index);
            if (summary.ships().size() > 1) {
                addRenderableWidget(new InkButton(x, y, 42, Component.literal("←"), false, b -> {
                    index = Math.floorMod(index - 1, summary.ships().size());
                    rebuildWidgets();
                }));
                addRenderableWidget(new InkButton(x + 254, y, 42, Component.literal("→"), false, b -> {
                    index = Math.floorMod(index + 1, summary.ships().size());
                    rebuildWidgets();
                }));
            }
            Component restoreLabel = ship.lost()
                ? (ship.restoreCost() == 0
                    ? Component.translatable("fleet.restoreFree")
                    : Component.translatable("fleet.restorePaid", ship.restoreCost()))
                : Component.translatable("fleet.restoreOrFind");
            addRenderableWidget(new InkButton(x, y + 66, 296, restoreLabel, ship.lost(), b -> {
                ClientPlayNetworking.send(new ShipRegistry.Restore(ship.code()));
                onClose();
            }));
        }
        // Ship edit mode, blueprint/sail repair, and LAN/Radmin co-op sharing buttons
        addRenderableWidget(new InkButton(x, y + 88, 146, Component.translatable("fleet.editModeBtn"), false, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(1));
            onClose();
        }));
        addRenderableWidget(new InkButton(x + 150, y + 88, 146, Component.translatable("fleet.repairShipBtn"), true, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(2));
            onClose();
        }));
        addRenderableWidget(new InkButton(x, y + 110, 146, Component.translatable("fleet.coopPublicBtn"), false, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(3));
            onClose();
        }));
        addRenderableWidget(new InkButton(x + 150, y + 110, 146, Component.translatable("fleet.coopInviteBtn"), false, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(4));
            onClose();
        }));
        // Quick register & rename for the nearest ship (works anywhere, even near obstacles)
        nameInput = new EditBox(font, x, y + 133, 168, 18, Component.translatable("fleet.shipNameHint"));
        nameInput.setMaxLength(24);
        nameInput.setHint(Component.translatable("fleet.shipNameHint"));
        addRenderableWidget(nameInput);
        addRenderableWidget(new InkButton(x + 172, y + 132, 124, Component.translatable("fleet.registerHere"), true, b -> {
            ClientPlayNetworking.send(new ShipRegistry.RegisterShip(nameInput.getValue()));
            onClose();
        }));
        addRenderableWidget(new InkButton(x - 76, y + 155, 144, Component.translatable("fleet.guideBtn"), false,
            b -> minecraft.setScreen(new GuideScreen(this))));
        addRenderableWidget(new InkButton(x + 76, y + 155, 144, Component.translatable("gui.back"), false,
            b -> minecraft.setScreen(parent)));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        int x = width / 2, y = height / 2;
        var s = FleetClient.summary;
        long crowns = s == null ? FleetClient.crowns : s.crowns();
        int debt = s == null ? 0 : s.debt();
        int shipCount = s == null ? 0 : s.ships().size();
        int crewCount = s == null ? 0 : s.ships().stream().mapToInt(e -> e.crew().size()).sum();

        line(g, Component.translatable("fleet.ledgerHeader",
            String.format(Locale.ROOT, "%,d", crowns), shipCount, crewCount), x, y - 95, WINE);

        if (debt > 0) {
            line(g, Component.translatable("fleet.ledgerDebt", debt, s.fleetRoutes()), x, y - 78, WINE);
        } else if (s != null && s.fleetRoutes() > 0) {
            line(g, Component.translatable("fleet.ledgerFleet", s.fleetRoutes()), x, y - 78, NAVY);
        }

        if (s == null || s.ships().isEmpty()) {
            line(g, Component.translatable("fleet.ledgerEmpty"), x, y - 24, INK);
            line(g, Component.translatable("fleet.ledgerHint"), x, y - 6, NAVY);
            return;
        }

        int i = Math.floorMod(index, s.ships().size());
        var ship = s.ships().get(i);
        line(g, Component.translatable("fleet.ledgerShip",
            ship.code(), i + 1, s.ships().size()), x, y - 60, WINE);
        line(g, Component.translatable("fleet.ledgerSpecs",
            ship.blocks(),
            Component.translatable(ship.insured() ? "fleet.yes" : "fleet.no")), x, y - 42, INK);
        line(g, ship.lost()
            ? Component.translatable("fleet.statusLost")
            : Component.translatable("fleet.statusActive", ship.lastX(), ship.lastZ()),
            x, y - 26, ship.lost() ? WINE : NAVY);

        line(g, Component.translatable("fleet.crewHeader", ship.crew().size()), x, y - 18, INK);
        if (ship.crew().isEmpty()) {
            line(g, Component.translatable("fleet.crewEmpty"), x, y - 6, NAVY);
        } else {
            int shown = Math.min(Crew.MAX_CREW, ship.crew().size());
            for (int c = 0; c < Math.min(2, shown); c++) {
                line(g, Component.literal("• " + ship.crew().get(c)), x, y - 7 + c * 10, NAVY);
            }
            if (shown > 2) {
                line(g, Component.literal("+" + (shown - 2) + " ещё (/ship info)"), x, y - 7 + 20, NAVY);
            }
        }
    }
}
