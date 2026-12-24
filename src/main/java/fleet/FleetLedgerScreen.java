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
        int x = width / 2 - 148, y = height / 2 - 76;
        if (summary != null && !summary.ships().isEmpty()) {
            index = Math.floorMod(index, summary.ships().size());
            var ship = summary.ships().get(index);
            if (summary.ships().size() > 1) {
                addRenderableWidget(new InkButton(x, y, 38, Component.literal("←"), false, b -> {
                    index = Math.floorMod(index - 1, summary.ships().size());
                    rebuildWidgets();
                }));
                addRenderableWidget(new InkButton(x + 258, y, 38, Component.literal("→"), false, b -> {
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
        addRenderableWidget(new InkButton(x, y + 89, 146, Component.translatable("fleet.editModeBtn"), false, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(1));
            onClose();
        }));
        addRenderableWidget(new InkButton(x + 150, y + 89, 146, Component.translatable("fleet.repairShipBtn"), true, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(2));
            onClose();
        }));
        addRenderableWidget(new InkButton(x, y + 112, 146, Component.translatable("fleet.coopPublicBtn"), false, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(3));
            onClose();
        }));
        addRenderableWidget(new InkButton(x + 150, y + 112, 146, Component.translatable("fleet.coopInviteBtn"), false, b -> {
            ClientPlayNetworking.send(new ShipRegistry.DockAction(4));
            onClose();
        }));
        // Quick register & rename for the nearest ship (works anywhere, even near obstacles)
        nameInput = new EditBox(font, x, y + 136, 168, 18, Component.translatable("fleet.shipNameHint"));
        nameInput.setMaxLength(24);
        nameInput.setHint(Component.translatable("fleet.shipNameHint"));
        addRenderableWidget(nameInput);
        addRenderableWidget(new InkButton(x + 172, y + 135, 124, Component.translatable("fleet.registerHere"), true, b -> {
            ClientPlayNetworking.send(new ShipRegistry.RegisterShip(nameInput.getValue()));
            onClose();
        }));
        addRenderableWidget(new InkButton(x, y + 159, 96, Component.translatable("fleet.atlasBtn"), false,
            b -> SeaMapScreen.requestOpen()));
        addRenderableWidget(new InkButton(x + 100, y + 159, 96, Component.translatable("fleet.guideBtn"), false,
            b -> minecraft.setScreen(new GuideScreen(this))));
        addRenderableWidget(new InkButton(x + 200, y + 159, 96, Component.translatable("gui.back"), false,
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
            String.format(Locale.ROOT, "%,d", crowns), shipCount, crewCount), x, y - 98, WINE);

        if (debt > 0) {
            line(g, Component.translatable("fleet.ledgerDebt", debt, s.fleetRoutes()), x, y - 86, WINE);
        } else if (s != null && s.fleetRoutes() > 0) {
            line(g, Component.translatable("fleet.ledgerFleet", s.fleetRoutes()), x, y - 86, NAVY);
        }

        if (s == null || s.ships().isEmpty()) {
            line(g, Component.translatable("fleet.ledgerEmpty"), x, y - 46, INK);
            line(g, Component.translatable("fleet.ledgerHint"), x, y - 32, NAVY);
            return;
        }

        int i = Math.floorMod(index, s.ships().size());
        var ship = s.ships().get(i);
        line(g, Component.translatable("fleet.ledgerShip",
            ship.code(), i + 1, s.ships().size()), x, y - 70, WINE);
        var specLine = Component.translatable("fleet.ledgerSpecs",
            ship.blocks(),
            Component.translatable(ship.insured() ? "fleet.yes" : "fleet.no"));
        if (ship.sunk() > 0) specLine = specLine.copy().append(" · ☠ " + ship.sunk());
        line(g, specLine, x, y - 51, INK);
        line(g, ship.lost()
            ? Component.translatable("fleet.statusLost")
            : Component.translatable("fleet.statusActive", ship.lastX(), ship.lastZ()),
            x, y - 39, ship.lost() ? WINE : NAVY);

        String crewLine;
        if (ship.crew().isEmpty()) {
            crewLine = Component.translatable("fleet.crewEmpty").getString();
        } else {
            crewLine = Component.translatable("fleet.crewHeader", ship.crew().size()).getString()
                + " " + String.join(", ", ship.crew());
        }
        line(g, Component.literal(font.plainSubstrByWidth(crewLine, 286)), x, y - 26, INK);
    }
}
