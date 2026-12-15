package fleet;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;

/** A port employee is bound to one specific counter and has a small working area. */
final class HarborNpc extends PathfinderMob implements Npc {
    // Keep ordinals stable for the population mask and appearance ids in saves.
    enum Job {
        SHIPWRIGHT(1,-6,8,2,0), MERCHANT(1,7,7,2,1), CLERK(1,0,-1,0,2),
        SAILOR(1,6,12,3,2), BROKER(2,-2,-4,2,3), KEEPER(3,16,9,2,0),
        CAPTAIN(4,2,-7,3,2), CHANCELLOR(5,0,-10,1,2);

        final int tier,dx,dz,radius,page;
        Job(int tier,int dx,int dz,int radius,int page) {
            this.tier=tier; this.dx=dx; this.dz=dz; this.radius=radius; this.page=page;
        }
        String key() { return "fleet.npc."+name().toLowerCase(Locale.ROOT); }
        int bit() { return 1<<ordinal(); }
        static final Job[] ALL=values();
        static Job of(int look) { return ALL[Math.clamp(look/2,0,ALL.length-1)]; }
        static int roster(int tier) {
            int mask=0;
            for(var job:ALL) if(job.tier<=tier) mask|=job.bit();
            return mask;
        }
    }

    private static final EntityDataAccessor<Integer> LOOK=SynchedEntityData.defineId(HarborNpc.class,EntityDataSerializers.INT);
    private BlockPos counter,post;
    private boolean officeWorker;
    private int officeSlot;
    private int pause;
    HarborNpc(EntityType<? extends HarborNpc> type,Level level) {
        super(type,level);
        setPersistenceRequired();
    }
    int look() { return entityData.get(LOOK); }
    Job job() { return Job.of(look()); }
    boolean isOfficeWorker() { return officeWorker; }
    int officeSlot() { return officeSlot; }
    static Component nameOf(int look) {
        var key=Job.of(look).key();
        return Component.translatable(key+"."+(look&1)).append(" · ").append(Component.translatable(key));
    }
    @Override protected Component getTypeName() { return nameOf(look()); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(LOOK,0);
    }
    void assign(BlockPos desk,BlockPos station,int appearance) {
        counter=desk.immutable();
        post=station.immutable();
        entityData.set(LOOK,Math.clamp(appearance,0,Job.ALL.length*2-1));
        setHomeTo(post,Math.max(1,job().radius));
    }
    void assignOffice(BlockPos desk,BlockPos station,int appearance,int slot) {
        officeWorker=true;
        officeSlot=slot;
        assign(desk,station,appearance);
    }
    @Override protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if(counter!=null) {
            out.putLong("Harbor",counter.asLong());
            out.putLong("Station",post.asLong());
            out.putInt("Appearance",look());
            out.putBoolean("OfficeWorker",officeWorker);
            out.putInt("OfficeSlot",officeSlot);
        }
    }
    @Override protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        officeWorker=in.getBooleanOr("OfficeWorker",false);
        officeSlot=in.getIntOr("OfficeSlot",0);
        in.getLong("Harbor").ifPresent(desk->assign(BlockPos.of(desk),
            BlockPos.of(in.getLongOr("Station",blockPosition().asLong())),in.getIntOr("Appearance",0)));
    }
    static boolean clear(ServerLevel level,BlockPos p) {
        return level.isLoaded(p) && level.getBlockState(p.below()).isSolidRender() &&
                level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir();
    }
    @Override protected void registerGoals() {
        goalSelector.addGoal(0,new FloatGoal(this));
        goalSelector.addGoal(1,new LookAtPlayerGoal(this,Player.class,6,0.12f));
        goalSelector.addGoal(2,new RandomLookAroundGoal(this));
    }
    @Override protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if(post==null || tickCount<pause || (tickCount+getId())%100!=0 || !getNavigation().isDone()) return;
        int phase = Crew.dayPhase(level);
        var target = post;
        if (phase == 3) {
            // Night schedule: rest near sheltered spot or stay quietly at post
            var rest = post.offset(0, 0, -2);
            if (clear(level, rest)) target = rest;
        } else if (phase == 2 && counter != null && !officeWorker) {
            // Evening schedule: stroll toward the pier/lanterns
            var pier = counter.offset(Math.clamp(job().dx / 2, -4, 4), 0, 5);
            if (clear(level, pier)) target = pier;
        } else if (phase == 1) {
            int radius = officeWorker ? 1 : job().radius;
            if (radius > 0 && isWithinHome() && random.nextBoolean())
                target = post.offset(random.nextInt(2 * radius + 1) - radius, 0, random.nextInt(2 * radius + 1) - radius);
        }
        if (!target.equals(blockPosition()) && clear(level, target)) {
            getNavigation().moveTo(target.getX() + .5, target.getY(), target.getZ() + .5, phase == 3 ? .55 : .75);
        } else if (counter != null && phase <= 1 && target.equals(post)) {
            getLookControl().setLookAt(counter.getX() + .5, counter.getY() + 1.0, counter.getZ() + .5, 25, 20);
        }
    }

    String dialogueKey(ServerLevel level) {
        if (officeWorker) {
            return Crew.dayPhase(level) == 3 ? "fleet.npc.office.night" : "fleet.npc.office.work." + (officeSlot % 3);
        }
        if (level.isThundering()) return "fleet.npc.talk.storm." + (look() & 1);
        int phase = Crew.dayPhase(level);
        if (phase == 0) return "fleet.npc.talk.morning." + (look() & 1);
        if (phase == 2) return "fleet.npc.talk.evening." + (look() & 1);
        if (phase == 3) return "fleet.npc.talk.night." + (look() & 1);
        return job().key() + ".line." + (look() & 1);
    }
    boolean serves(BlockPos desk) {
        return isAlive() && desk.equals(counter) && desk.closerToCenterThan(position(),32);
    }
    static boolean nearby(ServerPlayer player,BlockPos desk) {
        if(!desk.closerToCenterThan(player.position(),38)) return false;
        return !player.level().getEntitiesOfClass(HarborNpc.class,player.getBoundingBox().inflate(5),
                npc->npc.serves(desk) && npc.distanceToSqr(player)<=25 && player.hasLineOfSight(npc)).isEmpty();
    }
    @Override protected InteractionResult mobInteract(Player player,InteractionHand hand) {
        if(player.isSpectator()) return InteractionResult.PASS;
        if(player instanceof ServerPlayer visitor) {
            if(counter==null || !serves(counter) || !level().isLoaded(counter) ||
                    !level().getBlockState(counter).is(Fleet.port)) return InteractionResult.PASS;
            getNavigation().stop();
            pause=tickCount+400;
            getLookControl().setLookAt(player,35,30);
            visitor.sendSystemMessage(nameOf(look()).copy().append(": ")
                .append(Component.translatable(dialogueKey(visitor.level()))));
            Port.open(visitor,counter,look()+1);
        }
        return InteractionResult.SUCCESS;
    }
    @Override public void die(DamageSource cause) {
        super.die(cause);
        if(!officeWorker && counter!=null && level() instanceof ServerLevel server) {
            var markets=Economy.get(server);
            var city=markets.towns.get(counter.asLong());
            if(city!=null) {
                city.crewMask&=~job().bit();
                markets.setDirty();
            }
        }
    }
}
