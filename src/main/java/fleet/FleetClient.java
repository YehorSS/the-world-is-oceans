package fleet;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.screens.inventory.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;

public class FleetClient implements ClientModInitializer {
    static long crowns;
    static ShipRegistry.Summary summary;

    private static String crewPreview(ShipRegistry.Summary s) {
        if (s == null) return "";
        var all = new ArrayList<String>();
        for (var ship : s.ships()) all.addAll(ship.crew());
        if (all.isEmpty()) return "";
        if (all.size() == 1) return all.getFirst();
        if (all.size() == 2) return all.get(0) + ", " + all.get(1);
        return all.get(0) + ", " + all.get(1) + " +" + (all.size() - 2);
    }

    @Override public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Wallet.TYPE,(msg,ctx) -> crowns=msg.amount());
        ClientPlayNetworking.registerGlobalReceiver(ShipRegistry.Summary.TYPE,(msg,ctx) -> {
            summary = msg;
            crowns = msg.crowns();
        });
        ScreenEvents.AFTER_INIT.register((mc,screen,w,h) -> {
            if (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) {
                int panelW = 162, right = w - 5, left = right - panelW, top = 4, panelH = 78;
                Screens.getWidgets(screen).add(Button.builder(Component.translatable("fleet.openLedger"),
                    b -> mc.setScreen(new FleetLedgerScreen(screen)))
                    .bounds(left, top + panelH + 3, panelW, 18).build());
                Screens.getWidgets(screen).add(Button.builder(Component.translatable("fleet.unequipCostume"),
                    b -> ClientPlayNetworking.send(new Costumes.Unequip()))
                    .bounds(left, top + panelH + 23, panelW, 18).build());
                ScreenEvents.afterExtract(screen).register((ui,g,x,y,delta) -> {
                    var s = summary;
                    long money = s == null ? crowns : s.crowns();
                    int debt = s == null ? 0 : s.debt();
                    int ships = s == null ? 0 : s.ships().size();
                    int lost = s == null ? 0 : (int) s.ships().stream().filter(ShipRegistry.Entry::lost).count();
                    int crew = s == null ? 0 : s.ships().stream().mapToInt(e -> e.crew().size()).sum();
                    String who = crewPreview(s);
                    int costumeId = CostumeLayer.localCostume();

                    g.fill(left, top, right, top + panelH, 0xDD142233);
                    g.fill(left, top, right, top + 1, 0xFFB88A49);
                    g.fill(left, top + panelH - 1, right, top + panelH, 0xFFB88A49);
                    g.fill(left, top, left + 1, top + panelH, 0xFFB88A49);
                    g.fill(right - 1, top, right, top + panelH, 0xFFB88A49);

                    g.text(mc.font, Component.translatable("fleet.hudTitle"), left + 6, top + 5, 0xFFFFD575, true);
                    Component moneyLine = debt > 0
                        ? Component.translatable("fleet.hudMoneyDebt", String.format(Locale.ROOT, "%,d", money), debt)
                        : Component.translatable("fleet.wallet", String.format(Locale.ROOT, "%,d", money));
                    g.text(mc.font, moneyLine, left + 6, top + 17, 0xFFFFE9B5, false);

                    Component shipLine = lost > 0
                        ? Component.translatable("fleet.hudShipsLost", ships, lost)
                        : Component.translatable("fleet.hudShips", ships);
                    g.text(mc.font, shipLine, left + 6, top + 29, lost > 0 ? 0xFFFF9B6A : 0xFFB8E2EC, false);

                    Component crewLine = Component.translatable("fleet.hudCrew", crew);
                    g.text(mc.font, crewLine, left + 6, top + 40, 0xFFD9E6EE, false);
                    if (!who.isEmpty()) {
                        String trimmed = mc.font.plainSubstrByWidth(who, panelW - 12);
                        g.text(mc.font, trimmed, left + 6, top + 50, 0xFF9EC5D1, false);
                    } else {
                        g.text(mc.font, Component.translatable("fleet.hudNoCrew"), left + 6, top + 50, 0xFF7D93A0, false);
                    }

                    // Dedicated cosmetic costume slot display (does not use armor slots)
                    g.fill(left + 4, top + 61, right - 4, top + 62, 0x55B88A49);
                    if (costumeId > Costumes.NONE) {
                        g.item(Costumes.itemFor(costumeId).getDefaultInstance(), left + 4, top + 61);
                        g.text(mc.font, Component.translatable(Costumes.keyFor(costumeId)), left + 22, top + 65, 0xFFFFD575, false);
                    } else {
                        g.text(mc.font, Component.translatable("fleet.costumeSlotEmpty"), left + 6, top + 65, 0xFF8CA4B2, false);
                    }
                });
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(Launch.TYPE, (request, ctx) ->
            ctx.client().setScreen(new LetterScreen(Component.translatable("block.tidal_fleet.helm")) {
                @Override protected void init() {
                    addRenderableWidget(new InkButton(width/2-109,height/2+21,218,
                        Component.translatable("fleet.launch"),true,b -> {
                            ClientPlayNetworking.send(request);
                            onClose();
                        }));
                    addRenderableWidget(new InkButton(width/2-109,height/2+46,218,
                        Component.translatable("gui.cancel"),false,b -> onClose()));
                }
                @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor g,int mx,int my,float delta) {
                    super.extractRenderState(g,mx,my,delta);
                    line(g,title,width/2,height/2-95,WINE);
                    g.pose().pushMatrix().translate(width/2-24,height/2-68).scale(3,3);
                    g.item(new net.minecraft.world.item.ItemStack(Fleet.wheel),0,0);
                    g.pose().popMatrix();
                    line(g,Component.translatable("fleet.letter"),width/2,height/2-10,INK);
                    line(g,Component.translatable("fleet.direction"),width/2,height/2+2,NAVY);
                }
            }));
        PortScreen.initNetwork();
        SailScreen.setup();
        BilgeScreen.setup();
        DeckClient.setup();
        CourseScreen.setup();
        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (!(stack.getItem() instanceof net.minecraft.world.item.BlockItem item)) return;
            var state = item.getBlock().defaultBlockState();
            if (!Part.allowed(state)) return;
            var part = new Part(net.minecraft.core.BlockPos.ZERO, state);
            lines.add(Component.translatable("fleet.buoyancy",
                String.format(Locale.ROOT, "%.2f", part.volume()/part.mass()),
                String.format(Locale.ROOT, "%.3f", part.mass()),
                String.format(Locale.ROOT, "%.2f", part.volume())).withColor(0x55CDBD));
        });
        EntityRendererRegistry.register(Fleet.ship, Renderer::new);
        EntityRendererRegistry.register(Fleet.harborNpc, HarborNpcRenderer::new);
        EntityRendererRegistry.register(Fleet.cannonballEntity, ThrownItemRenderer::new);
        CostumeLayer.setup();
    }

    static class State extends EntityRenderState {
        float yaw, angle, drop, pennant,roll,pitch;
        final List<net.minecraft.world.phys.Vec3> pivots=new ArrayList<>();
        final List<MovingBlockRenderState> blocks = new ArrayList<>();
        final DeckVisuals details=new DeckVisuals();
        final Map<Integer,net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState> furniture=new HashMap<>();
    }

    static class Renderer extends EntityRenderer<Ship, State> {
        private final Map<net.minecraft.world.level.block.state.BlockState, net.minecraft.world.level.block.entity.BlockEntity> beCache = new HashMap<>();
        Renderer(EntityRendererProvider.Context context) { super(context); }
        @Override public State createRenderState() { return new State(); }
        @Override protected AABB getBoundingBoxForCulling(Ship ship) {
            return ship.extent().inflate(7);
        }

        @Override public void extractRenderState(Ship ship, State state, float delta) {
            super.extractRenderState(ship, state, delta);
            state.yaw = ship.getYRot(delta);
            state.roll=(float)Math.asin(ship.renderRoll(delta));
            state.pitch=(float)-Math.asin(ship.renderPitch(delta)/Math.cos(state.roll));
            var wind=ship.wind();
            // The pennant in the block model points along local +X.
            double flutter=Math.sin((ship.tickCount+delta)*(.14+.02*wind.speed()))*2.5;
            state.pennant=(float)(-90-wind.relative(state.yaw+180)+flutter);
            state.angle=ship.visualAngle;
            state.drop=ship.visualDrop;
            state.pivots.clear();
            state.blocks.clear();
            state.furniture.clear();
            state.details.extract(ship,delta);
            var level = (net.minecraft.client.multiplayer.ClientLevel) ship.level();
            var biome = level.getBiome(ship.blockPosition());
            var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().position();
            double distSq = ship.position().distanceToSqr(cam);
            boolean far = distSq > 96 * 96;
            boolean drawBe = distSq <= 64 * 64;
            var dispatcher = drawBe ? net.minecraft.client.Minecraft.getInstance().getBlockEntityRenderDispatcher() : null;
            for (Part part : ship.parts) {
                var ps = part.state();
                if (far && (ps.is(Fleet.shroud) || ps.is(Fleet.bollard) || ps.is(Fleet.harborSign)
                        || ps.is(Fleet.pump) || ps.is(Fleet.anchor) || ps.is(Fleet.winch))) continue;
                var block = new MovingBlockRenderState();
                block.blockPos = net.minecraft.core.BlockPos.containing(ship.point(part.pos()));
                block.randomSeedPos = part.pos();
                block.blockState = ps;
                block.biome = biome;
                block.cardinalLighting = level.cardinalLighting();
                block.lightEngine = level.getLightEngine();
                if (drawBe && ps.getBlock() instanceof net.minecraft.world.level.block.EntityBlock provider) {
                    var be = beCache.computeIfAbsent(ps, s -> provider.newBlockEntity(net.minecraft.core.BlockPos.ZERO, s));
                    if (be != null) {
                        be.setLevel(level);
                        var data = dispatcher.tryExtractRenderState(be, delta, null);
                        if (data != null) state.furniture.put(state.blocks.size(), data);
                    }
                }
                state.blocks.add(block);
                state.pivots.add(ship.pivots.get(part.pos()));
            }
        }

        @Override public void submit(State state, PoseStack poses, SubmitNodeCollector output, CameraRenderState camera) {
            poses.pushPose();
            poses.mulPose(Axis.YP.rotationDegrees(-state.yaw));
            poses.pushPose();
            poses.mulPose(Axis.ZP.rotation(state.roll));
            poses.mulPose(Axis.XP.rotation(state.pitch));
            int i = 0;
            for (var block : state.blocks) {
                var p = block.randomSeedPos;
                poses.pushPose();
                if(block.blockState.is(Fleet.spire)) {
                    poses.translate(p.getX(),0,p.getZ());
                    poses.mulPose(Axis.YP.rotationDegrees(state.pennant));
                    poses.translate(-p.getX(),0,-p.getZ());
                }
                var pivot=state.pivots.get(i);
                if(pivot!=null) {
                    poses.translate(pivot.x,pivot.y,pivot.z);
                    poses.mulPose(Axis.YP.rotationDegrees(-state.angle));
                    if(block.blockState.is(Fleet.sail)) poses.scale(1,state.drop,1);
                    poses.translate(-pivot.x,-pivot.y,-pivot.z);
                }
                poses.translate(p.getX()-0.5,p.getY(),p.getZ()-0.5);
                var furniture=state.furniture.get(i++);
                if(furniture!=null) net.minecraft.client.Minecraft.getInstance().getBlockEntityRenderDispatcher()
                    .submit(furniture,poses,output,camera);
                else output.submitMovingBlock(poses, block);
                poses.popPose();
            }
            poses.popPose();
            state.details.draw(poses,output,state.lightCoords);
            poses.popPose();
            super.submit(state, poses, output, camera);
        }
    }
}









