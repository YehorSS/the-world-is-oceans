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
    static ShipRegistry.Beacon beacon;
    static long beaconUntilMs;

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
        ClientPlayNetworking.registerGlobalReceiver(ShipRegistry.Beacon.TYPE,(msg,ctx) -> {
            beacon = msg;
            beaconUntilMs = System.currentTimeMillis() + 180_000L;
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
        CannonScreen.initNetwork();
        SailScreen.setup();
        BilgeScreen.setup();
        DeckClient.setup();
        CourseScreen.setup();
        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof Firearms.FirearmItem) {
                int scope = Firearms.getScope(stack);
                boolean sup = Firearms.hasSuppressor(stack);
                if (scope > Firearms.SCOPE_NONE) {
                    lines.add(Component.translatable("fleet.tooltipScope",
                        Component.translatable("fleet.scopeName" + scope)).withColor(0xFFD575));
                }
                if (sup) {
                    lines.add(Component.translatable("fleet.tooltipSuppressor").withColor(0x7FE3C3));
                }
                lines.add(Component.translatable("fleet.tooltipGunControls").withColor(0xA6B8C8));
                return;
            }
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
        EntityRendererRegistry.register(Fleet.crewNpc, ctx -> new HumanoidMobRenderer<Crew.Sailor, HarborNpcRenderer.State, HarborNpcRenderer.Model>(ctx, new HarborNpcRenderer.Model(), .42f) {
            @Override public HarborNpcRenderer.State createRenderState() { return new HarborNpcRenderer.State(); }
            @Override public net.minecraft.resources.Identifier getTextureLocation(HarborNpcRenderer.State s) { return HarborNpcRenderer.SKINS[s.look]; }
            @Override public void extractRenderState(Crew.Sailor npc, HarborNpcRenderer.State s, float partial) {
                super.extractRenderState(npc, s, partial);
                s.look = Math.clamp(npc.look(), 0, HarborNpcRenderer.SKINS.length - 1);
            }
        });
        EntityRendererRegistry.register(Fleet.cannonballEntity, ThrownItemRenderer::new);
        EntityRendererRegistry.register(Fleet.krakenTentacle, TentacleRenderer::new);
        CrewScreen.initNetwork();
        SeaMapScreen.initNetwork();
        EngineUpgradeScreen.initNetwork();
        ShipBlueprintScreen.setup();
        Fleet.openGuideClient = () -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.setScreen(new GuideScreen(mc.screen));
        };
        Fleet.openEngineGuideClient = () -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.setScreen(new EngineGuideScreen(mc.screen));
        };
        Fleet.openAtlasClient = () -> SeaMapScreen.requestOpen();
        CostumeLayer.setup();
        var perfKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(
            new net.minecraft.client.KeyMapping("key.tidal_fleet.perf", org.lwjgl.glfw.GLFW.GLFW_KEY_F8,
                net.minecraft.client.KeyMapping.Category.GAMEPLAY));
        var modKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(
            new net.minecraft.client.KeyMapping("key.tidal_fleet.customize", org.lwjgl.glfw.GLFW.GLFW_KEY_M,
                net.minecraft.client.KeyMapping.Category.GAMEPLAY));
        var mapKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(
            new net.minecraft.client.KeyMapping("key.tidal_fleet.atlas", org.lwjgl.glfw.GLFW.GLFW_KEY_N,
                net.minecraft.client.KeyMapping.Category.GAMEPLAY));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.level != null && mc.player != null && !mc.isPaused()) {
                SeaVisuals.tickOcean(mc.level, mc.player.position());
            }
            while (perfKey.consumeClick()) PerfDebug.enabled = !PerfDebug.enabled;
            while (mapKey.consumeClick()) {
                if (mc.screen == null) SeaMapScreen.requestOpen();
                else if (mc.screen instanceof SeaMapScreen) mc.setScreen(null);
            }
            while (modKey.consumeClick()) {
                if (mc.screen == null && CannonScreen.manning) {
                    mc.setScreen(new CannonModScreen());
                } else if (mc.screen instanceof CannonModScreen) {
                    mc.setScreen(null);
                } else if (mc.screen == null && FirearmClient.isHoldingFirearm(mc)) {
                    mc.setScreen(new FirearmModScreen());
                } else if (mc.screen instanceof FirearmModScreen) {
                    mc.setScreen(null);
                }
            }
        });
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            Fleet.id("perf_debug"), (graphics, tickCounter) -> renderPerfOverlay(graphics));
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            Fleet.id("ship_beacon"), (graphics, tickCounter) -> renderShipBeacon(graphics));
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            Fleet.id("firearm_scope"), (graphics, tickCounter) -> FirearmClient.renderScopeOverlay(graphics));
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            Fleet.id("cannon_sight"), (graphics, tickCounter) -> CannonScreen.renderArtillerySight(graphics));
    }

    private static final String[] COMPASS_ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
    private static void renderShipBeacon(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        var b = beacon;
        if (b == null) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null || mc.level == null || System.currentTimeMillis() > beaconUntilMs) {
            beacon = null;
            return;
        }
        double dx = (b.x() + 0.5) - mc.player.getX();
        double dz = (b.z() + 0.5) - mc.player.getZ();
        double dist = Math.hypot(dx, dz);
        if (dist < 7.0 || mc.player.getVehicle() instanceof Ship || Course.aboard(mc.player) != null) {
            beacon = null;
            return;
        }
        // Minecraft yaw: 0=+Z(S), 90=-X(W), 180=-Z(N), -90=+X(E). Target angle in same convention:
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double rel = net.minecraft.util.Mth.wrapDegrees(targetYaw - mc.player.getYRot());
        int sector = Math.floorMod((int) Math.round(rel / 45.0), 8);
        Component label = Component.translatable("fleet.beaconHud",
            COMPASS_ARROWS[sector], Math.round(dist), b.code(), b.x(), b.z());
        int textW = mc.font.width(label);
        int boxW = textW + 18;
        int left = (g.guiWidth() - boxW) / 2;
        int top = 8;
        g.fill(left, top, left + boxW, top + 18, 0xDD142233);
        g.fill(left, top, left + boxW, top + 1, 0xFFB88A49);
        g.fill(left, top + 17, left + boxW, top + 18, 0xFFB88A49);
        g.fill(left, top, left + 1, top + 18, 0xFFB88A49);
        g.fill(left + boxW - 1, top, left + boxW, top + 18, 0xFFB88A49);
        g.text(mc.font, label, left + 9, top + 5, 0xFFFFE58F, true);
    }

    private static long perfFlushMs = System.currentTimeMillis(), perfDumpMs = 0;
    private static List<String> perfLines = List.of();
    private static void renderPerfOverlay(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        if (!PerfDebug.enabled) return;
        PerfDebug.frames.incrementAndGet();
        long now = System.currentTimeMillis();
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (now - perfFlushMs >= 1000) {
            long f = Math.max(1, PerfDebug.frames.getAndSet(0));
            double deckMs = PerfDebug.deckMixinNs.getAndSet(0) / 1_000_000.0;
            long deckC = PerfDebug.deckMixinCalls.getAndSet(0);
            double tickMs = PerfDebug.shipTickNs.getAndSet(0) / 1_000_000.0;
            long tickN = PerfDebug.shipTickCount.getAndSet(0);
            double extMs = PerfDebug.hullExtractNs.getAndSet(0) / 1_000_000.0 / f;
            double subMs = PerfDebug.hullSubmitNs.getAndSet(0) / 1_000_000.0 / f;
            double seaMs = PerfDebug.seaVisualsNs.getAndSet(0) / 1_000_000.0 / f;
            long qPerFrame = PerfDebug.quadsDrawn.getAndSet(0) / f;
            long sPerFrame = PerfDebug.shipsDrawn.getAndSet(0) / f;
            int activeShips = mc.level == null ? 0 : Ship.activeCount(mc.level);
            int entities = mc.level == null ? 0 : (int) mc.level.entitiesForRendering().spliterator().estimateSize();
            perfLines = List.of(
                String.format(Locale.ROOT, "Ocean Perf [F8]  FPS: %d  Ships: %d (drawn %d)  Entities: ~%d", mc.getFps(), activeShips, sPerFrame, entities),
                String.format(Locale.ROOT, "Hull extract: %.3f ms/f  |  submit: %.3f ms/f  |  quads/f: %d", extMs, subMs, qPerFrame),
                String.format(Locale.ROOT, "SeaVisuals:   %.3f ms/f  |  Ship tick: %.2f ms/s (%d ticks)", seaMs, tickMs, tickN),
                String.format(Locale.ROOT, "DeckMixin:    %.2f ms/s (%d calls/s)  |  log: ocean_perf.txt", deckMs, deckC)
            );
            perfFlushMs = now;
            if (now - perfDumpMs >= 3000) {
                perfDumpMs = now;
                try {
                    java.nio.file.Files.writeString(mc.gameDirectory.toPath().resolve("ocean_perf.txt"),
                        String.join("\n", perfLines) + "\n",
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
                } catch (Exception ignored) {}
            }
        }
        int w = 316, h = 10 + perfLines.size() * 11;
        g.fill(4, 4, 4 + w, 4 + h, 0xCC0D1824);
        g.fill(4, 4, 4 + w, 5, 0xFFB88A49);
        int y = 9;
        for (int i = 0; i < perfLines.size(); i++) {
            g.text(mc.font, perfLines.get(i), 9, y, i == 0 ? 0xFFFFD575 : 0xFFD8ECF4, false);
            y += 11;
        }
    }

    static class State extends EntityRenderState {
        int shipId;
        float yaw, angle, boomAngle, drop, pennant, roll, pitch, rudderAngle, billow, wheelPhase, delta;
        boolean far, veryFar;
        Ship shipRef;
        HullMesh mesh;
        final List<MovingBlockRenderState> spires = new ArrayList<>();
        final List<MovingBlockRenderState> cannons = new ArrayList<>();
        final List<MovingBlockRenderState> rudders = new ArrayList<>();
        final List<net.minecraft.core.BlockPos> entityPositions = new ArrayList<>();
        final List<net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState> furniture = new ArrayList<>();
        final DeckVisuals details = new DeckVisuals();
    }

    static class Renderer extends EntityRenderer<Ship, State> {
        private final Map<net.minecraft.world.level.block.state.BlockState, net.minecraft.world.level.block.entity.BlockEntity> beCache = new HashMap<>();
        Renderer(EntityRendererProvider.Context context) { super(context); }
        @Override public State createRenderState() { return new State(); }
        @Override protected AABB getBoundingBoxForCulling(Ship ship) {
            return ship.extent().inflate(7);
        }

        @Override public void extractRenderState(Ship ship, State state, float delta) {
            long t0 = PerfDebug.start();
            super.extractRenderState(ship, state, delta);
            state.shipId = ship.getId();
            state.shipRef = ship;
            state.delta = delta;
            state.yaw = ship.getYRot(delta);
            state.roll=(float)Math.asin(ship.renderRoll(delta));
            state.pitch=(float)-Math.asin(ship.renderPitch(delta)/Math.cos(state.roll));
            var wind=ship.wind();
            // The pennant in the block model points along local +X.
            double flutter=Math.sin((ship.tickCount+delta)*(.14+.02*wind.speed()))*2.5;
            state.pennant=(float)(-90-wind.relative(state.yaw+180)+flutter);
            state.angle=net.minecraft.util.Mth.lerp(delta,ship.prevVisualAngle,ship.visualAngle);
            state.boomAngle=net.minecraft.util.Mth.lerp(delta,ship.prevVisualBoom,ship.visualBoom);
            state.drop=net.minecraft.util.Mth.lerp(delta,ship.prevVisualDrop,ship.visualDrop);
            state.rudderAngle=net.minecraft.util.Mth.lerp(delta,ship.prevVisualRudder,ship.visualRudder);
            state.billow=net.minecraft.util.Mth.lerp(delta,ship.prevVisualBillow,ship.visualBillow);
            state.wheelPhase=ship.renderWheelPhase(delta);
            state.spires.clear();
            state.cannons.clear();
            state.rudders.clear();
            state.entityPositions.clear();
            state.furniture.clear();
            state.details.extract(ship,delta);
            var level = (net.minecraft.client.multiplayer.ClientLevel) ship.level();
            var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().position();
            double distSq = ship.position().distanceToSqr(cam);
            // Smooth GPU LOD: full ultra-detailed mesh within 48 blocks, axis-aligned lightweight sails & hull beyond 48m
            // (cuts 115k quads/f down to ~15k with shaders while keeping the entire ship 100% visible up to 384m!)
            state.far = distSq > 48 * 48;
            state.veryFar = distSq > 72 * 72;
            // Warm interior/deck glow whenever lanterns or torches are mounted aboard the ship
            if (!ship.lightParts.isEmpty()) {
                int blockL = Math.max(13, (state.lightCoords >> 4) & 0xF);
                int skyL = (state.lightCoords >> 20) & 0xF;
                state.lightCoords = (skyL << 20) | (blockL << 4);
            }
            var mesh = state.mesh = HullMesh.get(ship);
            // Within 72m render animated 3D cannons/rudders/spires; beyond 72m out to 384m they are pre-baked in farSolid (1 draw call)!
            if (!state.veryFar && (!mesh.spires.isEmpty() || !mesh.cannons.isEmpty() || !mesh.rudders.isEmpty())) {
                var biome = level.getBiome(ship.blockPosition());
                for (Part part : mesh.spires) {
                    var block = new MovingBlockRenderState();
                    block.blockPos = ship.blockPosition();
                    block.randomSeedPos = part.pos();
                    block.blockState = part.state();
                    block.biome = biome;
                    block.cardinalLighting = level.cardinalLighting();
                    block.lightEngine = level.getLightEngine();
                    state.spires.add(block);
                }
                for (Part part : mesh.cannons) {
                    var block = new MovingBlockRenderState();
                    block.blockPos = ship.blockPosition();
                    block.randomSeedPos = part.pos();
                    block.blockState = part.state();
                    block.biome = biome;
                    block.cardinalLighting = level.cardinalLighting();
                    block.lightEngine = level.getLightEngine();
                    state.cannons.add(block);
                }
                for (Part part : mesh.rudders) {
                    var block = new MovingBlockRenderState();
                    block.blockPos = ship.blockPosition();
                    block.randomSeedPos = part.pos();
                    block.blockState = part.state();
                    block.biome = biome;
                    block.cardinalLighting = level.cardinalLighting();
                    block.lightEngine = level.getLightEngine();
                    state.rudders.add(block);
                }
            }
            if (distSq <= 96 * 96 && !mesh.entities.isEmpty()) {
                var dispatcher = net.minecraft.client.Minecraft.getInstance().getBlockEntityRenderDispatcher();
                for (Part part : mesh.entities) {
                    var ps = part.state();
                    if (ps.getBlock() instanceof net.minecraft.world.level.block.EntityBlock provider) {
                        var be = beCache.computeIfAbsent(ps, s -> provider.newBlockEntity(net.minecraft.core.BlockPos.ZERO, s));
                        if (be != null) {
                            extractBlockEntity(dispatcher, be, delta, cam, state.lightCoords, part.pos(), state);
                        }
                    }
                }
            }
            PerfDebug.hullExtract(t0);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static void extractBlockEntity(
                net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher dispatcher,
                net.minecraft.world.level.block.entity.BlockEntity be, float delta, net.minecraft.world.phys.Vec3 cam, int light,
                net.minecraft.core.BlockPos pos, State state) {
            net.minecraft.client.renderer.blockentity.BlockEntityRenderer renderer = dispatcher.getRenderer(be);
            if (renderer == null) return;
            try {
                // Bypass BlockPos.ZERO 64-block culling in tryExtractRenderState so beds, chests, banners, signs,
                // skulls, shulker boxes, bells, etc. ALWAYS render anywhere in the world with the ship's lighting!
                var data = renderer.createRenderState();
                renderer.extractRenderState(be, data, delta, cam, null);
                data.lightCoords = light;
                state.entityPositions.add(pos);
                state.furniture.add(data);
            } catch (Throwable ignored) {}
        }

        @Override public void submit(State state, PoseStack poses, SubmitNodeCollector output, CameraRenderState camera) {
            if (state.shipRef != null && !state.far && state.shipRef.position().distanceToSqr(camera.pos) < 36 * 36) {
                SeaVisuals.submitCrests(poses, output, state.shipRef, state.delta, state.lightCoords);
            }
            poses.pushPose();
            poses.mulPose(Axis.YP.rotationDegrees(-state.yaw));
            poses.pushPose();
            poses.mulPose(Axis.ZP.rotation(state.roll));
            poses.mulPose(Axis.XP.rotation(state.pitch));
            if (state.mesh != null) {
                state.mesh.submit(poses, output, state.angle, state.boomAngle, state.drop, state.billow, state.rudderAngle, state.wheelPhase, state.lightCoords, state.far, state.veryFar);
            }
            for (var block : state.spires) {
                var p = block.randomSeedPos;
                poses.pushPose();
                poses.translate(p.getX(), 0, p.getZ());
                poses.mulPose(Axis.YP.rotationDegrees(state.pennant));
                poses.translate(-0.5, p.getY(), -0.5);
                output.submitMovingBlock(poses, block);
                poses.popPose();
            }
            var mc = net.minecraft.client.Minecraft.getInstance();
            for (var block : state.cannons) {
                var p = block.randomSeedPos;
                poses.pushPose();
                if (CannonScreen.isManning(state.shipId, p) && mc.player != null) {
                    var facing = block.blockState.getValue(Furniture.FACING);
                    float maxArc = Cannon.maxTraverseDeg(Cannon.kindOf(block.blockState), Cannon.modMask(block.blockState));
                    float maxEl = Cannon.maxElevationDeg(Cannon.kindOf(block.blockState));
                    float aimYaw = net.minecraft.util.Mth.clamp(
                        net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - (state.yaw + facing.toYRot())), -maxArc, maxArc);
                    float elev = net.minecraft.util.Mth.clamp(-mc.player.getXRot(), -20f, maxEl);
                    float rec = CannonScreen.sampleRecoil() * 0.22f;
                    poses.translate(p.getX(), p.getY() + 0.62, p.getZ());
                    poses.mulPose(Axis.YP.rotationDegrees(-aimYaw));
                    if (facing.getAxis() == net.minecraft.core.Direction.Axis.Z) {
                        poses.mulPose(Axis.XP.rotationDegrees(facing == net.minecraft.core.Direction.NORTH ? elev : -elev));
                    } else {
                        poses.mulPose(Axis.ZP.rotationDegrees(facing == net.minecraft.core.Direction.EAST ? elev : -elev));
                    }
                    poses.translate(-facing.getStepX() * rec, 0, -facing.getStepZ() * rec);
                    poses.translate(-0.5, -0.62, -0.5);
                } else {
                    poses.translate(p.getX() - 0.5, p.getY(), p.getZ() - 0.5);
                }
                output.submitMovingBlock(poses, block);
                poses.popPose();
            }
            for (var block : state.rudders) {
                var p = block.randomSeedPos;
                var facing = block.blockState.getValue(Furniture.FACING);
                // Pivot around the rudder pintle flush against the sternpost rather than block center
                double px = facing.getStepX() * 0.33;
                double pz = facing.getStepZ() * 0.33;
                poses.pushPose();
                poses.translate(p.getX() + px, p.getY(), p.getZ() + pz);
                poses.mulPose(Axis.YP.rotationDegrees(state.rudderAngle));
                poses.translate(-0.5 - px, 0, -0.5 - pz);
                output.submitMovingBlock(poses, block);
                poses.popPose();
            }
            var beDispatcher = state.furniture.isEmpty() ? null
                : net.minecraft.client.Minecraft.getInstance().getBlockEntityRenderDispatcher();
            for (int i = 0; i < state.furniture.size(); i++) {
                var p = state.entityPositions.get(i);
                poses.pushPose();
                poses.translate(p.getX() - 0.5, p.getY(), p.getZ() - 0.5);
                beDispatcher.submit(state.furniture.get(i), poses, output, camera);
                poses.popPose();
            }
            poses.popPose();
            state.details.draw(poses,output,state.lightCoords);
            poses.popPose();
            super.submit(state, poses, output, camera);
        }
    }

    static final class TentacleState extends EntityRenderState {
        float swayPhase;
        final MovingBlockRenderState segBase = new MovingBlockRenderState();
        final MovingBlockRenderState segTip = new MovingBlockRenderState();
    }

    static final class TentacleRenderer extends EntityRenderer<SeaMonsters.Tentacle, TentacleState> {
        TentacleRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
        @Override public TentacleState createRenderState() { return new TentacleState(); }
        @Override public void extractRenderState(SeaMonsters.Tentacle e, TentacleState s, float delta) {
            super.extractRenderState(e, s, delta);
            s.swayPhase = (e.tickCount + delta) * 0.16f + e.getId();
            var level = (net.minecraft.client.multiplayer.ClientLevel) e.level();
            var bp = e.blockPosition();
            var biome = level.getBiome(bp);
            for (int i = 0; i < 2; i++) {
                var mb = i == 0 ? s.segBase : s.segTip;
                mb.blockPos = bp;
                mb.randomSeedPos = bp;
                mb.blockState = (i == 0
                    ? net.minecraft.world.level.block.Blocks.DARK_PRISMARINE
                    : net.minecraft.world.level.block.Blocks.PRISMARINE_BRICKS).defaultBlockState();
                mb.biome = biome;
                mb.cardinalLighting = level.cardinalLighting();
                mb.lightEngine = level.getLightEngine();
            }
        }
        @Override public void submit(TentacleState s, PoseStack poses, SubmitNodeCollector out, CameraRenderState cam) {
            poses.pushPose();
            for (int seg = 0; seg < 4; seg++) {
                float scale = 0.92f - seg * 0.16f;
                float tilt = (float) Math.sin(s.swayPhase + seg * 0.65f) * (10f + seg * 5f);
                poses.mulPose(Axis.ZP.rotationDegrees(tilt));
                poses.mulPose(Axis.XP.rotationDegrees(tilt * 0.6f));
                poses.pushPose();
                poses.scale(scale, 0.95f, scale);
                poses.translate(-0.5f, 0f, -0.5f);
                out.submitMovingBlock(poses, seg < 2 ? s.segBase : s.segTip);
                poses.popPose();
                poses.translate(0f, 0.86f, 0f);
            }
            poses.popPose();
            super.submit(s, poses, out, cam);
        }
    }
}









