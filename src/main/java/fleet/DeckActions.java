package fleet;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

record DeckActions(int id,BlockPos target,boolean dismantle) implements CustomPacketPayload {
    static final Type<DeckActions> TYPE=new Type<>(Fleet.id("deck"));
    static final StreamCodec<RegistryFriendlyByteBuf,DeckActions> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,DeckActions::id,BlockPos.STREAM_CODEC,DeckActions::target,
            ByteBufCodecs.BOOL,DeckActions::dismantle,DeckActions::new);
    @Override public Type<DeckActions> type() { return TYPE; }
    static void setup() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE,CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE,(request,ctx)->{
            var player=ctx.player();
            if(player.isSpectator() || player.isPassenger() || player.isSleeping() || !player.isAlive()) return;
            var hit=aim(player);
            if(hit==null || hit.ship().getId()!=request.id || !hit.part().pos().equals(request.target)) return;
            interact(player,hit,request.dismantle);
        });
    }
    static DeckLayout.Hit aim(Player player) {
        var eye=player.getEyePosition();
        var end=eye.add(player.getLookAngle().scale(Math.min(7,player.blockInteractionRange())));
        var world=player.level();
        var hit=world.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        if(hit.getType()==HitResult.Type.BLOCK) end=hit.getLocation();
        var ray=new AABB(eye,end).inflate(.01);
        DeckLayout.Hit best=null;
        for(var ship:world.getEntitiesOfClass(Ship.class,ray.inflate(HullData.SEARCH),
            s->s.extent().intersects(ray))) {
            var picked=ship.layout.ray(ship,eye,end);
            if(picked!=null && (best==null || picked.distance()<best.distance())) best=picked;
        }
        return best;
    }
    static void interact(ServerPlayer player,DeckLayout.Hit hit,boolean dismantle) {
        var ship=hit.ship();
        var part=hit.part();
        var p=part.pos();
        var state=part.state();
        var hand=player.getMainHandItem();
        // Full Boarding, Grappling, Plundering & Ship Capture on NPC vessels!
        if (ship.voyage >= 0) {
            if (!dismantle) Boarding.interactNpcShip(player, ship, part);
            return;
        }
        if(!ship.canUse(player)) {
            if(!dismantle && state.is(BlockTags.BEDS)) ship.berths.sleep(player,part);
            else Helm.fail(player,"owner");
            return;
        }
        if(dismantle) { remove(ship,player,part); return; }
        if(player.isShiftKeyDown() && hand.getItem() instanceof BlockItem) { place(ship,player,hit);return; }
        if(Helm.isHelm(state)) { ship.interact(player,InteractionHand.MAIN_HAND,Vec3.ZERO);return; }
        if(Machinery.isFuelTankOrBunker(state) && ship.stokeBoiler(player, hand)) return;
        if(Cargo.interactive(state)) { ship.cargo.useInteractive(player,part);return; }
        if(state.is(BlockTags.BEDS)) { ship.berths.sleep(player,part);return; }
        if(state.is(Fleet.anchor)) { ship.mooring.toggleAnchor(player,p);return; }
        if(state.is(Fleet.bollard)) { ship.mooring.toggleRope(player,p);return; }
        if(Sail.isSail(state) || Mast.isMast(state)) {
            var held = player.getMainHandItem();
            if(ship.sailDamage()>0 && (player.hasInfiniteMaterials() || held.is(Items.STRING) || held.is(net.minecraft.tags.ItemTags.WOOL))) {
                ship.repairSails(player);
                return;
            }
        }
        if(state.is(Fleet.pump)) {
            boolean next = !ship.pumpActive;
            ship.setPumpActive(next);
            var wp = BlockPos.containing(ship.point(part.pos()));
            player.level().playSound(null, wp, net.minecraft.sounds.SoundEvents.BUCKET_EMPTY,
                net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, next ? 1.2f : 0.7f);
            player.level().sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                wp.getX() + 0.5, wp.getY() + 1.1, wp.getZ() + 0.5, next ? 18 : 6, 0.35, 0.4, 0.35, 0.12);
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(next ? "fleet.pumpOn" : "fleet.pumpOff"));
            return;
        }
        if(state.is(Fleet.fuelRefinery) && Machinery.useRefinery(player.level(), BlockPos.containing(ship.point(p)), player, hand)) return;
        if(state.is(Fleet.oilPump) && Machinery.useOilPump(player.level(), BlockPos.containing(ship.point(p)), player, hand)) return;
        if(Machinery.isBoilerOrEngine(state)) {
            if (ship.stokeBoiler(player, hand)) return;
            if (Machinery.isEngine(state) && !player.isShiftKeyDown()) {
                Machinery.sendUpgradeScreen(player, ship, p);
                return;
            }
            ship.cycleTelegraph(player, player.isShiftKeyDown());
            return;
        }
        if(Cannon.isCannon(state)) {
            if (player.isShiftKeyDown() && Cannon.tryAttachModuleItem(ship, p, state, player, hand)) return;
            Cannon.openOnDeck(ship,player,part);
            return;
        }
        if(hand.getItem() instanceof BlockItem) place(ship,player,hit);
    }

    private static boolean canEdit(Ship ship,ServerPlayer player,BlockPos p) {
        return ship.canBuild(player) && ship.berths.empty() && !ship.cargo.busy() &&
                !p.equals(ship.mooring.anchor) && !p.equals(ship.mooring.bollard) &&
                Helm.editable(player.level(),player,BlockPos.containing(ship.point(p)));
    }
    static boolean clear(Ship ship,BlockPos p) {
        var box=AABB.ofSize(ship.point(p).add(0,.5,0),.96,.96,.96);
        return !ship.level().getBlockCollisions(ship,box).iterator().hasNext()
            && ship.level().getEntitiesOfClass(LivingEntity.class,box,e->!e.isSpectator() && !(e instanceof Crew.Sailor)).isEmpty();
    }
    static void place(Ship ship,ServerPlayer player,DeckLayout.Hit hit) {
        var stack=player.getMainHandItem();
        boolean isShulker = stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock;
        if(!(stack.getItem() instanceof BlockItem item) || stack.has(DataComponents.BLOCK_ENTITY_DATA) ||
            (!isShulker && stack.has(DataComponents.CONTAINER) && !stack.get(DataComponents.CONTAINER).equals(
                net.minecraft.world.item.component.ItemContainerContents.EMPTY))) {
            Helm.fail(player,"attached"); return;
        }
        var state=item.getBlock().defaultBlockState();
        var face=hit.local().getDirection();
        var p=hit.part().pos().relative(face);
        Direction front=Direction.fromYRot(player.getYRot()-ship.getYRot());
        // Allow relocating the helm onto any open deck block of the player's own ship!
        if (Helm.isHelm(state)) {
            if (!canEdit(ship, player, p) || ship.layout.at.containsKey(p) || !clear(ship, p) || !HullData.fits(p)) {
                Helm.fail(player, "space");
                return;
            }
            ship.relocateHelm(p, front.getOpposite(), state.getBlock());
            if (!player.hasInfiniteMaterials()) stack.shrink(1);
            return;
        }
        if(!Part.allowed(state)) { Helm.fail(player,"material");return; }
        if(state.hasProperty(HORIZONTAL_FACING)) {
            Direction facing = state.is(Fleet.rudder) && face.getAxis().isHorizontal() ? face.getOpposite()
                : (state.is(Fleet.cutwater) || state.is(Fleet.figurehead)) && face.getAxis().isHorizontal() ? face
                : (state.is(BlockTags.BEDS) || state.is(BlockTags.WOODEN_STAIRS) || Cannon.isCannon(state) || state.is(Fleet.rudder))
                    ? front : front.getOpposite();
            if (Sail.isSail(state)) facing = Sail.autoFacing(state, face, hit.part().state(), facing);
            state = state.setValue(HORIZONTAL_FACING, facing);
        }
        if(state.hasProperty(FACING)) state=state.setValue(FACING,front.getOpposite());
        if(state.hasProperty(AXIS)) state=state.setValue(AXIS,face.getAxis());
        boolean top=face==Direction.DOWN || face!=Direction.UP && hit.local().getLocation().y-hit.part().pos().getY()>.5;
        if(state.hasProperty(SLAB_TYPE)) state=state.setValue(SLAB_TYPE,top?SlabType.TOP:SlabType.BOTTOM);
        if(state.hasProperty(HALF)) state=state.setValue(HALF,top?Half.TOP:Half.BOTTOM);
        var added=new ArrayList<Part>();
        added.add(new Part(p,state));
        if(state.is(BlockTags.BEDS)) added.add(new Part(p.relative(front),state.setValue(BED_PART,BedPart.HEAD)));
        if(Sail.isSail(state)) {
            var gaffCells = player.isShiftKeyDown() ? List.<BlockPos>of()
                : Sail.fillGaffFrame(p, state, pos -> { var pt = ship.layout.at.get(pos); return pt == null ? null : pt.state(); });
            if (!gaffCells.isEmpty()) {
                for (BlockPos target : gaffCells) {
                    if (ship.layout.at.containsKey(target) || !HullData.fits(target) || !canEdit(ship, player, target) || !clear(ship, target)) continue;
                    if (ship.parts.size() + added.size() >= HullData.LIMIT) break;
                    added.add(new Part(target, state));
                }
            } else {
                var abovePart = ship.layout.at.get(p.above());
                boolean underYard = abovePart != null && Mast.isMast(abovePart.state()) && abovePart.state().getValue(Mast.AXIS) != Direction.Axis.Y;
                Direction.Axis spanAxis = underYard ? abovePart.state().getValue(Mast.AXIS)
                    : abovePart != null && Sail.isSail(abovePart.state()) ? state.getValue(Sail.FACING).getClockWise().getAxis() : null;
                if (spanAxis != null) {
                    Direction[] dirs = spanAxis == Direction.Axis.X
                        ? new Direction[]{Direction.EAST, Direction.WEST}
                        : new Direction[]{Direction.NORTH, Direction.SOUTH};
                    for (Direction dir : dirs) {
                        for (int i = 1; i <= 16; i++) {
                            BlockPos target = p.relative(dir, i);
                            var up = ship.layout.at.get(target.above());
                            boolean match = up != null && (underYard
                                ? (Mast.isMast(up.state()) && up.state().getValue(Mast.AXIS) == spanAxis)
                                : Sail.isSail(up.state()));
                            if (!match) break;
                            if (ship.layout.at.containsKey(target) || !HullData.fits(target) || !canEdit(ship, player, target) || !clear(ship, target)) continue;
                            if (ship.parts.size() + added.size() >= HullData.LIMIT) break;
                            added.add(new Part(target, state));
                        }
                    }
                }
            }
        }
        if(ship.parts.size()+added.size()>HullData.LIMIT) { Helm.fail(player,"size");return; }
        for(var part:added) {
            var q=part.pos();
            if(!HullData.fits(q) || !canEdit(ship,player,q) || ship.layout.at.containsKey(q) ||
                q.getX()==0 && q.getZ()==0 && (q.getY()==1 || q.getY()==2) || !clear(ship,q)
                || part.state().is(BlockTags.BEDS) && !ship.layout.at.containsKey(q.below()) ||
                ship.gaps.contains(q) && !part.seals()) { Helm.fail(player,"space");return; }
        }
        var next=new ArrayList<>(ship.parts);
        int extraSails = 0;
        for(int idx = 0; idx < added.size(); idx++) {
            var part = added.get(idx);
            if (idx > 0 && Sail.isSail(state)) {
                if (!Sail.consumeSail(player, stack)) break;
                extraSails++;
            }
            var q=part.pos();
            if(ship.gaps.remove(q)) ship.bilge.repair(q);
            next.add(part);
            if(Cargo.holds(part.state())) {
                var box = ship.cargo.create(part);
                if (isShulker && stack.has(DataComponents.CONTAINER)) {
                    var contents = stack.get(DataComponents.CONTAINER);
                    if (contents != null) {
                        var items = net.minecraft.core.NonNullList.withSize(box.getContainerSize(), ItemStack.EMPTY);
                        contents.copyInto(items);
                        for (int s = 0; s < items.size(); s++) box.setItem(s, items.get(s));
                    }
                }
            }
        }
        Mast.connectParts(next);
        ship.setHull(next);
        stack.consume(1,player);
    }
    static void remove(Ship ship,ServerPlayer player,Part part) {
        var p=part.pos();
        boolean needsHardTool = part.state().is(Blocks.OBSIDIAN) || part.state().is(Blocks.IRON_BLOCK);
        if(Helm.isHelm(part.state()) || !canEdit(ship,player,p) || ship.bilge.holes.contains(p)
                || (needsHardTool && !player.hasInfiniteMaterials() && !player.hasCorrectToolForDrops(part.state()))) {
            Helm.fail(player,"busy");return;
        }
        var box=ship.cargo.boxes.get(p);
        boolean shulkerPart = part.state().getBlock() instanceof ShulkerBoxBlock;
        if(box!=null && ((!shulkerPart && !box.isEmpty()) || box instanceof Cargo.Galley f && f.lit() || box.isLocked())) {
            Helm.fail(player,"busy");return;
        }
        var removed=new HashSet<BlockPos>();
        removed.add(p);
        if(part.state().is(BlockTags.BEDS)) removed.add(p.relative(BedBlock.getConnectedDirection(part.state())));
        var next=new LinkedHashMap<>(ship.layout.at);
        removed.forEach(next::remove);
        boolean isRigging = Sail.isSail(part.state()) || Mast.isMast(part.state());
        boolean wasJoined = joined(ship.layout.at.keySet());
        if(next.size()<3 || (!isRigging && wasJoined && !joined(next.keySet()))) { Helm.fail(player,"split");return; }
        for(var q:removed) {
            var above=next.get(q.above());
            if(above!=null && above.state().is(BlockTags.BEDS)) { Helm.fail(player,"busy");return; }
        }
        if((part.state().is(Blocks.CHEST) || part.state().is(Blocks.TRAPPED_CHEST)) && part.state().getValue(ChestBlock.TYPE)!=ChestType.SINGLE) {
            var other=p.relative(ChestBlock.getConnectedDirection(part.state()));
            var block=next.get(other);
            if(block!=null) {
                var single=block.state().setValue(ChestBlock.TYPE,ChestType.SINGLE);
                next.put(other,new Part(other,single));
                var oBox = ship.cargo.boxes.get(other);
                if (oBox != null) oBox.setBlockState(single);
            }
        }
        var removedBox = ship.cargo.boxes.remove(p);
        var remaining = new ArrayList<>(next.values());
        Mast.connectParts(remaining);
        ship.setHull(remaining);
        if(!player.hasInfiniteMaterials()) {
            player.getMainHandItem().mineBlock(player.level(),part.state(),BlockPos.containing(ship.point(p)),player);
            var dropStack = new ItemStack(part.state().getBlock());
            if (shulkerPart && removedBox != null && !removedBox.isEmpty()) {
                var list = new ArrayList<ItemStack>(removedBox.getContainerSize());
                for (int s = 0; s < removedBox.getContainerSize(); s++) list.add(removedBox.getItem(s));
                dropStack.set(DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.fromItems(list));
            }
            Cannon.refundModules(player, part.state());
            player.getInventory().placeItemBackInInventory(dropStack);
        }
    }
    static boolean joined(Set<BlockPos> blocks) {
        var reached=new HashSet<BlockPos>();
        var next=new ArrayDeque<BlockPos>();
        next.add(BlockPos.ZERO);
        while(!next.isEmpty()) {
            var p=next.remove();
            if(!reached.add(p)) continue;
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        int m = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                        if (m != 1 && m != 2) continue;
                        var neighbor = p.offset(dx, dy, dz);
                        if (blocks.contains(neighbor) && !reached.contains(neighbor)) next.add(neighbor);
                    }
        }
        return reached.size()==blocks.size();
    }
}
