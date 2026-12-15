package fleet;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Parchment-styled sheet for inspecting a sailor and assigning ship duties. */
final class CrewScreen extends LetterScreen {
    private final Crew.View info;
    private int dutyOrd;
    private boolean confirmFire;

    static void initNetwork() {
        ClientPlayNetworking.registerGlobalReceiver(Crew.View.TYPE, (view, ctx) ->
            ctx.client().setScreen(new CrewScreen(view)));
    }

    private CrewScreen(Crew.View info) {
        super(Component.literal(info.name()));
        this.info = info;
        this.dutyOrd = info.dutyOrd();
    }

    @Override protected void init() {
        int x = width / 2 - 148, y = height / 2 - 2;
        if (info.canManage()) {
            for (int i = 0; i < Crew.Duty.ALL.length; i++) {
                final int d = i;
                int bx = x + (i % 3) * 100;
                int by = y + (i / 3) * 23;
                addRenderableWidget(new InkButton(bx, by, 96,
                    Component.translatable(Crew.Duty.ALL[i].key()), d == dutyOrd, b -> {
                        dutyOrd = d;
                        ClientPlayNetworking.send(new Crew.Command(info.shipId(), info.slot(), d));
                        rebuildWidgets();
                    }));
            }
            addRenderableWidget(new InkButton(x, y + 50, 146,
                Component.translatable("fleet.crewBonusBtn", Crew.BONUS_COST), true, b -> {
                    ClientPlayNetworking.send(new Crew.Command(info.shipId(), info.slot(), 10));
                    onClose();
                }));
            addRenderableWidget(new InkButton(x + 150, y + 50, 146,
                Component.translatable(confirmFire ? "fleet.crewFireConfirm" : "fleet.crewFireBtn"), false, b -> {
                    if (!confirmFire) {
                        confirmFire = true;
                        rebuildWidgets();
                        return;
                    }
                    ClientPlayNetworking.send(new Crew.Command(info.shipId(), info.slot(), 11));
                    onClose();
                }));
        }
        addRenderableWidget(new InkButton(x, y + 76, 296, Component.translatable("gui.done"), false, b -> onClose()));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        int x = width / 2, y = height / 2;
        var role = Crew.Role.byOrdinal(info.roleOrd());
        int level = 1 + info.xp() / 100;
        line(g, Component.literal(info.name() + " · ").append(Component.translatable(role.key())), x, y - 95, WINE);
        line(g, Component.translatable("fleet.crewStats", level, info.xp() % 100, info.skill(), info.mood()), x, y - 74, INK);
        line(g, Component.translatable("fleet.crewWageLine", info.wage(), Component.translatable(Crew.Duty.byOrdinal(dutyOrd).key())), x, y - 58, NAVY);
        line(g, Component.literal("«").append(Component.translatable(info.dialogueKey())).append("»"), x, y - 36, INK);
        if (info.canManage()) {
            line(g, Component.translatable("fleet.crewDutyHeader"), x, y - 16, WINE);
        }
    }
}
