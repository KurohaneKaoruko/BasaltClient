package mc.basalt.addons.tfc.station;

import mc.basalt.client.system.modules.ai.AIScriptTask;
import mc.basalt.client.system.modules.ai.AIStationScript;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A task never retargets another machine, even after a pause or a foreground switch. */
abstract class StationTask<T extends BlockEntity> implements AIStationScript {
    final AIScriptTask.Config config;
    private final Class<T> type;
    private T machine;
    private BlockPos pos;
    int count;
    int waits;
    StationTask(AIScriptTask.Config config, Class<T> type) { this.config = config; this.type = type; }

    @Override public final Progress step(ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode, Vec3 origin) {
        if (!player.onGround() || player.isShiftKeyDown() || player.isUsingItem() || !player.containerMenu.getCarried().isEmpty())
            return stop("请站稳并结束物品操作。");
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = ray(level, player, eye.add(player.getLookAngle().scale(4.5)));
        if (machine == null) {
            if (hit == null || !type.isInstance(level.getBlockEntity(hit.getBlockPos()))) return stop("请先对准要使用的群峦设备。");
            pos = hit.getBlockPos().immutable();
            machine = type.cast(level.getBlockEntity(pos));
        }
        double max = config.radius() * config.radius();
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos) || machine.isRemoved()
                || level.getBlockEntity(pos) != machine || Vec3.atCenterOf(pos).distanceToSqr(origin) > max
                || eye.distanceToSqr(Vec3.atCenterOf(pos)) > 4.5 * 4.5) return stop("设备已变化、卸载或超出范围。");
        if (hit == null || !pos.equals(hit.getBlockPos())) return stop("设备不在准星内，已停止以免误操作。");
        return work(level, player, mode, machine, hit);
    }
    @Override public void release(LocalPlayer player) { machine = null; }
    abstract Progress work(ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode, T machine, BlockHitResult hit);
    final BlockHitResult ray(ClientLevel level, LocalPlayer player, Vec3 end) {
        Vec3 eye = player.getEyePosition();
        BlockPos from = BlockPos.containing(eye), to = BlockPos.containing(end);
        for (int x = Math.min(from.getX(), to.getX()) >> 4; x <= (Math.max(from.getX(), to.getX()) >> 4); x++)
            for (int z = Math.min(from.getZ(), to.getZ()) >> 4; z <= (Math.max(from.getZ(), to.getZ()) >> 4); z++)
                if (!level.hasChunkAt(new BlockPos(x << 4, from.getY(), z << 4))) return null;
        var hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }
    final boolean use(LocalPlayer player, MultiPlayerGameMode mode, BlockHitResult hit) {
        if (!mode.useItemOn(player, InteractionHand.MAIN_HAND, hit).consumesAction()) return false;
        player.swing(InteractionHand.MAIN_HAND);
        waits = 0;
        return true;
    }
    final Progress active(String phase, String message) { return Progress.active(count, phase, message); }
    final Progress waitFor(String phase, String message, int max) {
        return ++waits > max ? stop(phase + "超时，未重复操作。") : active(phase, message);
    }
    final Progress stop(String reason) { return new Progress(count, "已停止", reason, true, false); }
    final Progress done(String reason) { return new Progress(count, "已完成", reason, true, true); }
}
