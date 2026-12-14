package fleet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.saveddata.*;

final class Exchange extends SavedData {
    record Lot(String id,String author,String other,ItemStack stack,int price,long deadline,boolean job,boolean done) {
        static final Codec<Lot> CODEC=RecordCodecBuilder.create(i->i.group(
            Codec.STRING.fieldOf("id").forGetter(Lot::id),
            Codec.STRING.fieldOf("author").forGetter(Lot::author),
            Codec.STRING.fieldOf("other").forGetter(Lot::other),
            ItemStack.CODEC.fieldOf("stack").forGetter(Lot::stack),
            Codec.INT.fieldOf("price").forGetter(Lot::price),
            Codec.LONG.fieldOf("deadline").forGetter(Lot::deadline),
            Codec.BOOL.fieldOf("job").forGetter(Lot::job),
            Codec.BOOL.fieldOf("done").forGetter(Lot::done)).apply(i,Lot::new));

        String recipient() { return job || other.isEmpty() ? author : other; }
        int nextPrice() { return other.isEmpty() || job ? price : price+Math.max(1,price/10); }
    }

    record View(BlockPos desk,ItemStack stack,String info) implements CustomPacketPayload {
        static final Type<View> TYPE=new Type<>(Fleet.id("board"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.composite(
            BlockPos.STREAM_CODEC,View::desk,ItemStack.OPTIONAL_STREAM_CODEC,View::stack,
            ByteBufCodecs.STRING_UTF8,View::info,View::new);
        @Override public Type<View> type(){ return TYPE; }
    }

    static final SavedDataType<Exchange> TYPE=new SavedDataType<>(Fleet.id("exchange"),Exchange::new,
        Lot.CODEC.listOf().xmap(Exchange::new,e->e.lots),null);
    final List<Lot> lots=new ArrayList<>();
    Exchange() {}
    Exchange(List<Lot> loaded) { lots.addAll(loaded); }
    static Exchange get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static void setup() {
        PayloadTypeRegistry.clientboundPlay().register(View.TYPE,View.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var world=server.overworld();
            if(world.getGameTime()%20==0) get(world).settle(world,world.getGameTime());
        });
    }

    void settle(ServerLevel world,long now) {
        var it=lots.listIterator();
        while(it.hasNext()) {
            var l=it.next();
            if(l.done || now<l.deadline) continue;
            if(l.job) {
                Wallet.credit(world,l.author,l.price);
                it.remove();
            } else {
                if(!l.other.isEmpty()) Wallet.credit(world,l.author,l.price);
                it.set(new Lot(l.id,l.author,l.other,l.stack,l.price,l.deadline,false,true));
            }
            setDirty();
        }
    }

    void show(ServerPlayer player,BlockPos desk,int index) {
        String user=player.getStringUUID();
        var visible=lots.stream().filter(l -> !l.done || l.recipient().equals(user)).toList();
        int n=visible.size(), page=n==0?0:Math.floorMod(index,n);
        var l=n==0?null:visible.get(page);
        String info=page+","+n;
        if(l!=null) {
            int action=l.done ? 33 : l.author.equals(user) ? (l.other.isEmpty()?38:0) :
                l.job ? (l.other.isEmpty()?36:l.other.equals(user)?37:0) : l.other.equals(user)?0:32;
            info+=","+l.id+","+action+","+l.nextPrice()+","+Math.max(0,(l.deadline-player.level().getGameTime())/20)
                +","+(l.job?1:0)+","+l.price;
        }
        ServerPlayNetworking.send(player,new View(desk,l==null?ItemStack.EMPTY:l.stack,info));
    }

    void handle(ServerPlayer player, Port.Order order) {
        long now=player.level().getGameTime();
        settle(player.level(),now);
        int page=order.tier();
        if(order.action()!=30) {
            if(!transact(player,order,now)) { Helm.fail(player,"changed"); return; }
            setDirty();
        }
        show(player,order.desk(),page);
    }

    boolean transact(ServerPlayer player,Port.Order order,long now) {
        int action=order.action();
        String user=player.getStringUUID();
        if(action==31 || action==34 || action==35) {
            if(lots.stream().filter(l->l.author.equals(user)).count()>=12) return false;
            boolean job=action!=31;
            int price=order.quote();
            if(price!=5 && price!=20 && price!=100) return false;
            ItemStack stack;
            if(job) {
                if(!Wallet.change(player,-price)) return false;
                stack=action==34?new ItemStack(Items.OAK_LOG,8):new ItemStack(Items.COD,6);
            } else {
                stack=player.getMainHandItem().copy();
                if(stack.isEmpty()) return false;
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            }
            lots.add(0,new Lot(UUID.randomUUID().toString(),user,"",stack,price,now+12000,job,false));
            return true;
        }
        for(int i=0;i<lots.size();i++) {
            var l=lots.get(i);
            if(!l.id.equals(order.ship())) continue;
            boolean author=l.author.equals(user);
            if(l.done) {
                if(action!=33 || !l.recipient().equals(user)) return false;
                lots.remove(i);
                player.getInventory().placeItemBackInInventory(l.stack.copy());
                return true;
            }
            if(now>=l.deadline) return false;
            if(action==38 && author && l.other.isEmpty()) {
                lots.remove(i);
                if(l.job) Wallet.change(player,l.price);
                else player.getInventory().placeItemBackInInventory(l.stack.copy());
                return true;
            }
            if(author) return false;
            if(action==32 && !l.job && !user.equals(l.other) && order.quote()==l.nextPrice()
                && order.quote()<=1_000_000_000 && Wallet.change(player,-order.quote())) {
                if(!l.other.isEmpty()) Wallet.credit(player.level(),l.other,l.price);
                lots.set(i,new Lot(l.id,l.author,user,l.stack,order.quote(),l.deadline,false,false));
                return true;
            }
            if(action==36 && l.job && l.other.isEmpty()) {
                lots.set(i,new Lot(l.id,l.author,user,l.stack,l.price,l.deadline,true,false));
                return true;
            }
            if(action==37 && l.job && user.equals(l.other) &&
                Port.pay(player,l.stack.getItem(),l.stack.getCount())) {
                Wallet.change(player,l.price);
                lots.set(i,new Lot(l.id,l.author,user,l.stack,l.price,l.deadline,true,true));
                return true;
            }
            return false;
        }
        return false;
    }
}
