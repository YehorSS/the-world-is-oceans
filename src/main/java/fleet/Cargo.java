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
                double weight = Fleet.cargoCrate != null && stack.is(Fleet.cargoCrate.asItem()) ? 3.5 * stack.getCount()
                    : (stack.getItem() instanceof net.minecraft.world.item.BlockItem item ?
                        new Part(p,item.getBlock().defaultBlockState()).mass():.25) * stack.getCount()/stack.getMaxStackSize();
                load+=weight;
            }
            mass+=load;
            momentX+=load*p.getX();
            momentZ+=load*p.getZ();
            inertia+=load*(1+p.getX()*p.getX()+p.getZ()*p.getZ());
        });
    }
    private final Map<ServerPlayer,AbstractContainerMenu> viewers=new HashMap<>();
    Cargo(Ship ship) { this.ship=ship; }

    static boolean isCustomTank(BlockState s) {
        return s != null && ((Fleet.fuelTank != null && s.is(Fleet.fuelTank))
            || (Fleet.coalBunker != null && s.is(Fleet.coalBunker)));
    }

    static boolean holds(BlockState s) {
        return s.is(Blocks.CHEST) || s.is(Blocks.TRAPPED_CHEST) || s.is(Blocks.BARREL)
            || s.is(Blocks.FURNACE) || s.is(Blocks.SMOKER) || s.is(Blocks.BLAST_FURNACE)
            || s.is(Blocks.BREWING_STAND) || s.is(Blocks.HOPPER)
            || s.is(Blocks.DISPENSER) || s.is(Blocks.DROPPER)
            || s.getBlock() instanceof ShulkerBoxBlock
            || isCustomTank(s);
    }

    static boolean interactive(BlockState s) {
        return holds(s)
            || s.is(Blocks.CRAFTING_TABLE) || s.is(Blocks.ENDER_CHEST)
            || s.is(Blocks.ANVIL) || s.is(Blocks.CHIPPED_ANVIL) || s.is(Blocks.DAMAGED_ANVIL)
            || s.is(Blocks.GRINDSTONE) || s.is(Blocks.SMITHING_TABLE) || s.is(Blocks.STONECUTTER)
            || s.is(Blocks.LOOM) || s.is(Blocks.CARTOGRAPHY_TABLE) || s.is(Blocks.ENCHANTING_TABLE)
            || s.is(Blocks.BELL) || s.is(Blocks.NOTE_BLOCK) || s.is(Blocks.LEVER)
            || s.is(net.minecraft.tags.BlockTags.DOORS)
            || s.is(net.minecraft.tags.BlockTags.TRAPDOORS)
            || s.is(net.minecraft.tags.BlockTags.FENCE_GATES);
    }

    boolean valid(Player player,BlockPos p,BaseContainerBlockEntity box) {
        return ship.isAlive() && player.level()==ship.level() && ship.canUse(player) &&
                boxes.get(p)==box && ship.point(p).distanceToSqr(player.getEyePosition())<49;
    }

    private boolean stillNear(Player player, BlockPos p) {
        return ship.isAlive() && player.level() == ship.level() && ship.canUse(player)
            && ship.layout.at.containsKey(p) && ship.point(p).distanceToSqr(player.getEyePosition()) < 49;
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
        else if(s.is(Blocks.SMOKER)) box=new SmokerBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
        };
        else if(s.is(Blocks.BLAST_FURNACE)) box=new BlastFurnaceBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
        };
        else if(s.is(Blocks.BREWING_STAND)) box=new BrewingStandBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
        };
        else if(s.is(Blocks.HOPPER)) box=new HopperBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
        };
        else if(s.is(Blocks.DROPPER)) box=new DropperBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
        };
        else if(s.is(Blocks.DISPENSER)) box=new DispenserBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
        };
        else if(s.getBlock() instanceof ShulkerBoxBlock shulker) box=new ShulkerBoxBlockEntity(shulker.getColor(),p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
            @Override public void startOpen(ContainerUser who) {}
            @Override public void stopOpen(ContainerUser who) {}
        };
        else if(s.is(Blocks.CHEST) || s.is(Blocks.TRAPPED_CHEST)) box=new ChestBlockEntity(p,s) {
            @Override public boolean stillValid(Player player) { return valid(player,p,this); }
            @Override public void setChanged() {}
            @Override public void startOpen(ContainerUser who) {}
            @Override public void stopOpen(ContainerUser who) {}
        };
        else box=new BarrelBlockEntity(p, isCustomTank(s) ? Blocks.BARREL.defaultBlockState() : s) {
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
            if (isCustomTank(part.state())) { create(part); continue; }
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
            if (isCustomTank(part.state())) {
                if (!box.isEmpty()) Containers.dropContents(world, at, box);
                box.clearContent();
                continue;
            }
            if(!(world.getBlockEntity(at) instanceof BaseContainerBlockEntity target) ||
                    target.getType()!=box.getType()) return false;
            copyInto(target,box.saveWithoutMetadata(world.registryAccess()));
            target.setChanged();
        }
        return true;
    }
    void dropAt(ServerLevel world, BlockPos localPos) {
        var box = boxes.remove(localPos);
        if (box == null || box.isEmpty()) return;
        Containers.dropContents(world, BlockPos.containing(ship.point(localPos)), box);
        box.clearContent();
    }

    void dropAll(ServerLevel world) {
        if (boxes.isEmpty()) return;
        for (var p : new ArrayList<>(boxes.keySet())) dropAt(world, p);
    }

    /** Re-key all detached containers by -delta when the helm is relocated so zero items are lost. */
    void shiftAll(BlockPos delta) {
        if (boxes.isEmpty()) return;
        record SavedBox(BlockPos newPos, BlockState state, CompoundTag tag) {}
        var saved = new ArrayList<SavedBox>(boxes.size());
        boxes.forEach((pos, box) -> {
            Part existing = ship.layout.at.get(pos);
            BlockState origState = existing != null ? existing.state() : box.getBlockState();
            saved.add(new SavedBox(pos.subtract(delta), origState, box.saveWithoutMetadata(ship.registryAccess())));
        });
        boxes.clear();
        for (var sb : saved) {
            if (holds(sb.state())) {
                copyInto(create(new Part(sb.newPos(), sb.state())), sb.tag());
            }
        }
    }

    net.minecraft.world.item.ItemStack consumePrioritized(List<BlockPos> priority,
            java.util.function.Predicate<net.minecraft.world.item.ItemStack> pred) {
        for (BlockPos p : priority) {
            var box = boxes.get(p);
            if (box == null) continue;
            for (int i = 0; i < box.getContainerSize(); i++) {
                var st = box.getItem(i);
                if (!st.isEmpty() && pred.test(st)) {
                    var taken = st.copyWithCount(1);
                    st.shrink(1);
                    return taken;
                }
            }
        }
        return consumeMatching(pred);
    }

    net.minecraft.world.item.ItemStack consumeMatching(java.util.function.Predicate<net.minecraft.world.item.ItemStack> pred) {
        for (var box : boxes.values()) {
            for (int i = 0; i < box.getContainerSize(); i++) {
                var st = box.getItem(i);
                if (!st.isEmpty() && pred.test(st)) {
                    var taken = st.copyWithCount(1);
                    st.shrink(1);
                    return taken;
                }
            }
        }
        return net.minecraft.world.item.ItemStack.EMPTY;
    }

    int removeMatching(java.util.function.Predicate<net.minecraft.world.item.ItemStack> pred, int maxCount) {
        int removed = 0;
        for (var box : boxes.values()) {
            for (int i = 0; i < box.getContainerSize() && removed < maxCount; i++) {
                var st = box.getItem(i);
                if (!st.isEmpty() && pred.test(st)) {
                    int take = Math.min(st.getCount(), maxCount - removed);
                    st.shrink(take);
                    removed += take;
                }
            }
        }
        return removed;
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

    /** Full NBT snapshot of every container on the ship (chests, barrels, furnaces, fuel tanks, coal bunkers) for keepInventory. */
    CompoundTag snapshotTag() {
        var root = new CompoundTag();
        boxes.forEach((p, box) -> {
            if (!box.isEmpty()) {
                root.put(Integer.toString(HullData.pack(p)), box.saveWithoutMetadata(ship.registryAccess()));
            }
        });
        return root;
    }

    /** Restore all saved containers & items onto the ship after keepInventory respawn. */
    void restoreFromTag(CompoundTag root) {
        if (root == null || root.isEmpty()) return;
        for (var part : ship.parts) {
            if (holds(part.state()) && !boxes.containsKey(part.pos())) create(part);
        }
        for (String key : root.keySet()) {
            try {
                BlockPos pos = HullData.unpack(Integer.parseInt(key));
                var box = boxes.get(pos);
                if (box != null) root.getCompound(key).ifPresent(tag -> copyInto(box, tag));
            } catch (NumberFormatException ignored) {}
        }
        weigh();
        syncTankLevels();
    }
    boolean busy() {
        viewers.entrySet().removeIf(e->e.getKey().containerMenu!=e.getValue() || e.getKey().isRemoved());
        return !viewers.isEmpty();
    }
    boolean loaded() { return boxes.values().stream().anyMatch(b->!b.isEmpty() || b instanceof Galley f && f.lit()); }
    void open(ServerPlayer player,BlockPos p) {
        var box=boxes.get(p);
        if (box == null) {
            var part = ship.layout.at.get(p);
            if (part != null && holds(part.state())) box = create(part);
        }
        if(box==null || !box.stillValid(player) || !box.canOpen(player)) return;
        MenuProvider provider=box;
        var state=box.getBlockState();
        if(state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST)) {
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

    /** Open any workstation, ender chest, door, trapdoor, fence gate, lever, bell, or note block aboard a moving ship! */
    boolean useInteractive(ServerPlayer player, Part part) {
        BlockPos p = part.pos();
        BlockState s = part.state();
        if (holds(s)) { open(player, p); return true; }
        var srv = player.level();
        var wp = BlockPos.containing(ship.point(p));
        var access = ContainerLevelAccess.create(srv, wp);
        if (s.is(Blocks.ENDER_CHEST)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> ChestMenu.threeRows(id, inv, pl.getEnderChestInventory()),
                net.minecraft.network.chat.Component.translatable("container.enderchest")));
            srv.playSound(null, wp, net.minecraft.sounds.SoundEvents.ENDER_CHEST_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, 0.7f, 1.0f);
            return true;
        }
        if (s.is(Blocks.CRAFTING_TABLE)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new CraftingMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.crafting")));
            return true;
        }
        if (s.is(Blocks.ANVIL) || s.is(Blocks.CHIPPED_ANVIL) || s.is(Blocks.DAMAGED_ANVIL)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new AnvilMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.repair")));
            return true;
        }
        if (s.is(Blocks.GRINDSTONE)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new GrindstoneMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.grindstone_title")));
            return true;
        }
        if (s.is(Blocks.SMITHING_TABLE)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new SmithingMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.upgrade")));
            return true;
        }
        if (s.is(Blocks.STONECUTTER)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new StonecutterMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.stonecutter")));
            return true;
        }
        if (s.is(Blocks.LOOM)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new LoomMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.loom")));
            return true;
        }
        if (s.is(Blocks.CARTOGRAPHY_TABLE)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new CartographyTableMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.cartography_table")));
            return true;
        }
        if (s.is(Blocks.ENCHANTING_TABLE)) {
            player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> new EnchantmentMenu(id, inv, access) { @Override public boolean stillValid(Player who) { return stillNear(who, p); } },
                net.minecraft.network.chat.Component.translatable("container.enchant")));
            return true;
        }
        if (s.is(Blocks.BELL)) {
            srv.playSound(null, wp, net.minecraft.sounds.SoundEvents.BELL_BLOCK, net.minecraft.sounds.SoundSource.BLOCKS, 2.0f, 1.0f);
            return true;
        }
        if (s.is(Blocks.NOTE_BLOCK)) {
            srv.playSound(null, wp, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HARP.value(), net.minecraft.sounds.SoundSource.RECORDS, 1.0f, 1.0f);
            return true;
        }
        if (s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)) {
            boolean nextOpen = !s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN);
            var updated = new ArrayList<>(ship.parts);
            for (int i = 0; i < updated.size(); i++) {
                Part cur = updated.get(i);
                if (cur.pos().equals(p)) {
                    updated.set(i, new Part(p, cur.state().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, nextOpen)));
                } else if (s.getBlock() instanceof DoorBlock && (cur.pos().equals(p.above()) || cur.pos().equals(p.below()))
                        && cur.state().getBlock() == s.getBlock()) {
                    updated.set(i, new Part(cur.pos(), cur.state().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, nextOpen)));
                }
            }
            ship.setHull(updated, false);
            srv.playSound(null, wp, nextOpen ? net.minecraft.sounds.SoundEvents.WOODEN_DOOR_OPEN : net.minecraft.sounds.SoundEvents.WOODEN_DOOR_CLOSE,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.9f, 1.0f);
            return true;
        }
        if (s.is(Blocks.LEVER) && s.hasProperty(LeverBlock.POWERED)) {
            boolean nextPow = !s.getValue(LeverBlock.POWERED);
            var updated = new ArrayList<>(ship.parts);
            for (int i = 0; i < updated.size(); i++) {
                if (updated.get(i).pos().equals(p)) updated.set(i, new Part(p, s.setValue(LeverBlock.POWERED, nextPow)));
            }
            ship.setHull(updated, false);
            srv.playSound(null, wp, net.minecraft.sounds.SoundEvents.LEVER_CLICK, net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, nextPow ? 0.6f : 0.5f);
            return true;
        }
        return false;
    }

    void syncTankLevels() {
        for (var e : boxes.entrySet()) {
            Part part = ship.layout.at.get(e.getKey());
            if (part == null || !part.state().hasProperty(Machinery.FuelTankBlock.LEVEL)) continue;
            var box = e.getValue();
            double fill = 0.0;
            for (int i = 0; i < box.getContainerSize(); i++) {
                var st = box.getItem(i);
                if (!st.isEmpty()) fill += st.getCount() / (double) Math.max(1, st.getMaxStackSize());
            }
            int lv = fill <= 0.0 ? 0 : Math.min(4, 1 + (int) Math.floor((fill / 8.0) * 3.999));
            if (part.state().getValue(Machinery.FuelTankBlock.LEVEL) != lv) {
                ship.changeState(e.getKey(), part.state().setValue(Machinery.FuelTankBlock.LEVEL, lv));
            }
        }
    }

    void tick(ServerLevel world) {
        if(ship.tickCount<=1 || ship.tickCount%10==0) {
            weigh();
            syncTankLevels();
        }
        if(boxes.isEmpty()) return;
        for(var box:boxes.values()) if(box instanceof AbstractFurnaceBlockEntity stove) {
            var s=stove.getBlockState();
            AbstractFurnaceBlockEntity.serverTick(world,stove.getBlockPos(),s,stove);
            boolean isLit = stove instanceof Galley g ? g.lit() : s.getValue(AbstractFurnaceBlock.LIT);
            if(stove instanceof Galley && s.getValue(AbstractFurnaceBlock.LIT)!=isLit) {
                var lit=s.setValue(AbstractFurnaceBlock.LIT,isLit);
                stove.setBlockState(lit);
                ship.changeState(stove.getBlockPos(),lit);
            }
        }
    }
}
