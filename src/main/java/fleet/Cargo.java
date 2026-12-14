package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.*;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.*;

/** Detached vanilla inventories are saved only on the server, never in the render snapshot. */
public final class Cargo {
    final Ship ship;
    final Map<BlockPos,BaseContainerBlockEntity> boxes=new HashMap<>();
    double mass,momentX,momentZ,inertia;
    // One full stack of blocks weighs as much as one installed block.
    void weigh() {
        mass=momentX=momentZ=inertia=0;
        boxes.forEach((p,box)->{
            double load=0;
            for(int i=0;i<box.getContainerSize();i++) {
                var stack=box.getItem(i);
                if(stack.isEmpty()) continue;
                double weight=stack.getItem() instanceof net.minecraft.world.item.BlockItem item ?
                    new Part(p,item.getBlock().defaultBlockState()).mass():.25;
                load+=weight*stack.getCount()/stack.getMaxStackSize();
            }
            mass+=load;
            momentX+=load*p.getX();
            momentZ+=load*p.getZ();
            inertia+=load*(1+p.getX()*p.getX()+p.getZ()*p.getZ());
        });
    }
    private final Map<ServerPlayer,AbstractContainerMenu> viewers=new HashMap<>();
    Cargo(Ship ship) { this.ship=ship; }

    static boolean holds(BlockState s) {
        return s.is(Blocks.CHEST) || s.is(Blocks.BARREL) || s.is(Blocks.FURNACE);
    }
    boolean valid(Player player,BlockPos p,BaseContainerBlockEntity box) {
        return ship.isAlive() && player.level()==ship.level() && ship.ownedBy(player) &&
                boxes.get(p)==box && ship.point(p).distanceToSqr(player.getEyePosition())<49;
    }

    public final class Galley extends FurnaceBlockEntity {
        Galley(BlockPos pos,BlockState state) { super(pos,state); }
        @Override public boolean stillValid(Player player) { return valid(player,getBlockPos(),this); }
        @Override public void setChanged() {}
        boolean lit() { return dataAccess.get(0)>0; }
    }

    BaseContainerBlockEntity create(Part part) {
        BlockPos p=part.pos();
        BlockState s=part.state();
        BaseContainerBlockEntity box;
        if(s.is(Blocks.FURNACE)) box=new Galley(p,s);
        else if(s.is(Blocks.CHEST)) box=new ChestBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
            @Override public void startOpen(ContainerUser who) {}
            @Override public void stopOpen(ContainerUser who) {}
        };
        else box=new BarrelBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
            @Override public void startOpen(ContainerUser who) {}
            @Override public void stopOpen(ContainerUser who) {}
        };
        box.setLevel(ship.level());
        boxes.put(p,box);
        return box;
    }
    private void copyInto(BaseContainerBlockEntity box,CompoundTag tag) {
        box.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,ship.registryAccess(),tag));
    }
    boolean capture(ServerLevel world,BlockPos base,int turns,Player player) {
        for(var part:ship.parts) {
            if(!holds(part.state())) continue;
            var at=base.offset(part.rotate(turns).pos());
            if(!(world.getBlockEntity(at) instanceof BaseContainerBlockEntity original) ||
                    original instanceof RandomizableContainerBlockEntity loot && loot.getLootTable()!=null ||
                    !original.canOpen(player)) return false;
            for(var user:world.players()) {
                if(user.containerMenu!=user.inventoryMenu && at.closerToCenterThan(user.position(),12))
                    user.closeContainer();
            }
            copyInto(create(part),original.saveWithoutMetadata(world.registryAccess()));
        }
        return true;
    }
    boolean restore(ServerLevel world,BlockPos base,int turns) {
        for(var part:ship.parts) {
            var box=boxes.get(part.pos());
            if(box==null) continue;
            var at=base.offset(part.rotate(turns).pos());
            if(!(world.getBlockEntity(at) instanceof BaseContainerBlockEntity target) ||
                    target.getType()!=box.getType()) return false;
            copyInto(target,box.saveWithoutMetadata(world.registryAccess()));
            target.setChanged();
        }
        return true;
    }
    void save(ValueOutput out) {
        var list=out.childrenList("Cargo");
        boxes.forEach((p,box)->{
            var child=list.addChild();
            child.putInt("Pos",HullData.pack(p));
            child.store("Contents",CompoundTag.CODEC,box.saveWithoutMetadata(ship.registryAccess()));
        });
    }
    void load(ValueInput in) {
        boxes.clear();
        for(var part:ship.parts) if(holds(part.state())) create(part);
        for(var entry:in.childrenListOrEmpty("Cargo")) {
            var box=boxes.get(HullData.unpack(entry.getIntOr("Pos",0)));
            if(box!=null) entry.read("Contents",CompoundTag.CODEC).ifPresent(tag->copyInto(box,tag));
        }
    }
    boolean busy() {
        viewers.entrySet().removeIf(e->e.getKey().containerMenu!=e.getValue() || e.getKey().isRemoved());
        return !viewers.isEmpty();
    }
    boolean loaded() { return boxes.values().stream().anyMatch(b->!b.isEmpty() || b instanceof Galley f && f.lit()); }
    void open(ServerPlayer player,BlockPos p) {
        var box=boxes.get(p);
        if(box==null || !box.stillValid(player) || !box.canOpen(player)) return;
        MenuProvider provider=box;
        var state=box.getBlockState();
        if(state.is(Blocks.CHEST)) {
            if(ship.layout.at.containsKey(p.above())) { Helm.fail(player,"space"); return; }
            var side=state.getValue(ChestBlock.TYPE);
            if(side!=ChestType.SINGLE) {
                var other=boxes.get(p.relative(ChestBlock.getConnectedDirection(state)));
                if(other==null || !other.canOpen(player) || ship.layout.at.containsKey(other.getBlockPos().above())) return;
                var pair=side==ChestType.RIGHT?new CompoundContainer(box,other):new CompoundContainer(other,box);
                provider=new SimpleMenuProvider((id,inv,user)->ChestMenu.sixRows(id,inv,pair),
                        net.minecraft.network.chat.Component.translatable("container.chestDouble"));
            }
        }
        if(player.openMenu(provider).isPresent()) viewers.put(player,player.containerMenu);
    }
    void tick(ServerLevel world) {
        if(ship.tickCount<=1 || ship.tickCount%10==0) weigh();
        if(boxes.isEmpty()) return;
        for(var box:boxes.values()) if(box instanceof Galley stove) {
            var s=stove.getBlockState();
            AbstractFurnaceBlockEntity.serverTick(world,stove.getBlockPos(),s,stove);
            if(s.getValue(AbstractFurnaceBlock.LIT)!=stove.lit()) {
                var lit=s.setValue(AbstractFurnaceBlock.LIT,stove.lit());
                stove.setBlockState(lit);
                ship.changeState(stove.getBlockPos(),lit);
            }
        }
    }
}
