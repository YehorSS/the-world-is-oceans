package fleet;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Illustrated parchment in-game handbook covering shipbuilding, square & fore-and-aft sails, pumps, cannons, and crew. */
final class GuideScreen extends LetterScreen {
    private static final int PAGES = 6;
    private final Screen parent;
    private int page;

    GuideScreen(Screen parent) {
        super(Component.translatable("fleet.guideTitle"));
        this.parent = parent;
    }

    @Override protected void init() {
        clearWidgets();
        int x = width / 2, y = height / 2;
        addRenderableWidget(new InkButton(x - 150, y + 86, 94, Component.translatable("fleet.guidePrev"), false, b -> {
            page = Math.floorMod(page - 1, PAGES);
        }));
        addRenderableWidget(new InkButton(x - 50, y + 86, 100, Component.translatable("gui.back"), false,
            b -> minecraft.setScreen(parent)));
        addRenderableWidget(new InkButton(x + 56, y + 86, 94, Component.translatable("fleet.guideNext"), false, b -> {
            page = Math.floorMod(page + 1, PAGES);
        }));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        int x = width / 2, y = height / 2;
        int left = x - 150;
        int maxW = 300;

        line(g, Component.translatable("fleet.guidePageTitle" + (page + 1)), x, y - 98, WINE);
        line(g, Component.literal((page + 1) + " / " + PAGES), x, y - 82, NAVY);

        int cursorY = y - 64;
        for (int lineIdx = 1; lineIdx <= 4; lineIdx++) {
            Component text = Component.translatable("fleet.guideP" + (page + 1) + "L" + lineIdx);
            List<FormattedCharSequence> wrapped = font.split(text, maxW);
            for (var seq : wrapped) {
                g.text(font, seq, left, cursorY, lineIdx == 1 ? WINE : INK, false);
                cursorY += 11;
            }
            cursorY += 4;
        }
    }
}
