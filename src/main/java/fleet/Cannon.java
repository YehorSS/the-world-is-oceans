package fleet;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

final class Cannon extends Furniture {
    private static final Map<UUID, Long> cooldowns = new WeakHashMap<>();

    Cannon(Properties properties) { super(properties); }

    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                                    BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Fleet.cannonball) && !player.hasInfiniteMaterials()) return InteractionResult.PASS;
        if (level instanceof ServerLevel srv && player instanceof ServerPlayer sp) {
            Direction facing = state.getValue(FACING);
            Vec3 dir = new Vec3(facing.getStepX(), 0.14, facing.getStepZ()).normalize();
            Vec3 muzzle = Vec3.atCenterOf(pos).add(dir.scale(0.85)).add(0, 0.12, 0);
            fire(srv, sp, muzzle, dir, stack);
        }
        return InteractionResult.SUCCESS;
    }

    static boolean fireFromDeck(Ship ship, ServerPlayer player, Part part) {
        var hand = player.getMainHandItem();
        if (!hand.is(Fleet.cannonball) && !player.hasInfiniteMaterials()) {
            Helm.fail(player, "needCannonball");
            return false;
        }
        Direction localFacing = part.state().getValue(FACING);
        var frame = ship.frame();
        Vec3 base = frame.point(part.pos()).add(0, 0.62, 0);
        Vec3 ahead = frame.point(part.pos().relative(localFacing)).add(0, 0.62, 0);
        Vec3 dir = ahead.subtract(base).normalize().add(0, 0.12, 0).normalize();
        Vec3 muzzle = base.add(dir.scale(0.95));
        return fire((ServerLevel) ship.level(), player, muzzle, dir, hand);
    }

    static boolean fire(ServerLevel world, ServerPlayer player, Vec3 muzzle, Vec3 dir, ItemStack ammo) {
        long now = world.getGameTime();
        long ready = cooldowns.getOrDefault(player.getUUID(), 0L);
        if (now < ready) return false;
        if (!player.hasInfiniteMaterials()) {
            if (!ammo.is(Fleet.cannonball)) return false;
            ammo.consume(1, player);
        }
        cooldowns.put(player.getUUID(), now + 30);
        Cannonball ball = new Cannonball(world, player, muzzle);
        ball.setDeltaMovement(dir.scale(1.85));
        world.addFreshEntity(ball);
        world.sendParticles(ParticleTypes.FLAME, muzzle.x, muzzle.y, muzzle.z, 8, 0.12, 0.12, 0.12, 0.08);
        world.sendParticles(ParticleTypes.LARGE_SMOKE, muzzle.x, muzzle.y, muzzle.z, 12, 0.2, 0.2, 0.2, 0.05);
        world.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(),
            SoundSource.BLOCKS, 1.6f, 0.78f + world.getRandom().nextFloat() * 0.18f);
        return true;
    }
}
