package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AutoDoor extends Module {
    private static final int MAX_TRACKED_DOORS = 16;

    private final DoubleSetting distance = new DoubleSetting("触发距离", 2.5, 1.0, 5.0, 0.1);
    private final BooleanSetting doors = new BooleanSetting("普通门", true);
    private final BooleanSetting trapdoors = new BooleanSetting("活板门", true);
    private final BooleanSetting closeBehind = new BooleanSetting("身后关门", false);

    private int delay;
    private int duplicateWindow;
    private BlockPos lastAttemptedPos;
    private final Set<TrackedDoor> openedDoors = new LinkedHashSet<>();
    private final List<PendingOpen> pendingOpens = new ArrayList<>();
    private Object trackedLevel;

    public AutoDoor() {
        super("AutoDoor", "自动开门", "走向门时自动打开（可选身后关门）。", Category.World);
        addSetting(distance);
        addSetting(doors);
        addSetting(trapdoors);
        addSetting(closeBehind);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        delay = 0;
        duplicateWindow = 0;
        lastAttemptedPos = null;
        openedDoors.clear();
        pendingOpens.clear();
        trackedLevel = null;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        openedDoors.clear();
        pendingOpens.clear();
        trackedLevel = null;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        if (trackedLevel != mc.level) {
            openedDoors.clear();
            pendingOpens.clear();
            trackedLevel = mc.level;
        }

        if (duplicateWindow > 0 && --duplicateWindow == 0) {
            lastAttemptedPos = null;
        }

        if (!mc.player.isAlive() || mc.player.isSpectator()) {
            openedDoors.clear();
            pendingOpens.clear();
            return;
        }
        if (mc.screen != null || mc.player.containerMenu != mc.player.inventoryMenu
                || mc.player.isUsingItem() || mc.options.keyUse.isDown()) return;

        if (!closeBehind.get() || !doors.get()) {
            openedDoors.clear();
            pendingOpens.clear();
        } else {
            confirmPendingOpen();
        }

        if (delay > 0) {
            delay--;
            return;
        }

        if (closeBehind.get() && tryCloseBehind()) return;

        // 仅在行走时触发
        if (mc.player.input.forwardImpulse <= 0 && !mc.options.keyUp.isDown()) return;

        // Respect both the configured distance and the client's actual block interaction reach.
        double reach = Math.min(distance.get(), mc.player.blockInteractionRange());
        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(mc.player.getLookAngle().scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return;

        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        BlockPos attemptPos = state.getBlock() instanceof DoorBlock ? lowerDoorPos(pos, state) : pos;
        if (hit.getLocation().distanceToSqr(eye) > reach * reach) return;

        if (!isClosedTarget(state, doors.get(), trapdoors.get())) {
            if (attemptPos.equals(lastAttemptedPos)) {
                lastAttemptedPos = null;
                duplicateWindow = 0;
            }
            return;
        }
        if (attemptPos.equals(lastAttemptedPos) && duplicateWindow > 0) return;

        BlockPos lowerPos = state.getBlock() instanceof DoorBlock ? lowerDoorPos(pos, state) : null;
        BlockState lowerState = lowerPos == null ? null : mc.level.getBlockState(lowerPos);
        BlockState upperState = lowerPos == null ? null : mc.level.getBlockState(lowerPos.above());
        boolean validDoorPair = lowerPos != null && isDoorPair(lowerState, upperState, false);
        BlockState expectedOpenLower = validDoorPair ? lowerState.setValue(DoorBlock.OPEN, true) : null;
        BlockState expectedOpenUpper = validDoorPair ? upperState.setValue(DoorBlock.OPEN, true) : null;
        boolean consumed = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit).consumesAction();
        lastAttemptedPos = attemptPos;
        duplicateWindow = 20;
        delay = 4;
        if (consumed) {
            mc.player.swing(InteractionHand.MAIN_HAND);
            if (closeBehind.get() && validDoorPair) {
                pendingOpens.add(new PendingOpen(lowerPos, expectedOpenLower, expectedOpenUpper, 20));
                confirmPendingOpen();
            }
        }
    }

    private void confirmPendingOpen() {
        Iterator<PendingOpen> iterator = pendingOpens.iterator();
        while (iterator.hasNext()) {
            PendingOpen pending = iterator.next();
            BlockState current = mc.level.getBlockState(pending.lowerPos);
            BlockState upper = mc.level.getBlockState(pending.lowerPos.above());
            if (current.equals(pending.expectedOpenLower) && upper.equals(pending.expectedOpenUpper)) {
                TrackedDoor tracked = new TrackedDoor(pending.lowerPos, current, upper);
                if (!openedDoors.contains(tracked) && openedDoors.size() >= MAX_TRACKED_DOORS) {
                    openedDoors.remove(openedDoors.iterator().next());
                }
                openedDoors.add(tracked);
                iterator.remove();
            } else if (!(current.getBlock() instanceof DoorBlock)
                    || !(upper.getBlock() instanceof DoorBlock) || --pending.ticksRemaining <= 0) {
                iterator.remove();
            }
        }
    }

    private boolean tryCloseBehind() {
        Iterator<TrackedDoor> iterator = openedDoors.iterator();
        while (iterator.hasNext()) {
            TrackedDoor tracked = iterator.next();
            BlockState state = mc.level.getBlockState(tracked.lowerPos());
            BlockState upper = mc.level.getBlockState(tracked.lowerPos().above());
            if (!state.equals(tracked.lowerState()) || !upper.equals(tracked.upperState())
                    || !isDoorPair(state, upper, true)) {
                iterator.remove();
                continue;
            }
            if (playerOccupiesDoor(tracked.lowerPos())) continue;

            BlockHitResult hit = closeHit(tracked.lowerPos(), state);
            if (hit == null) continue;

            var result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            lastAttemptedPos = tracked.lowerPos();
            duplicateWindow = 20;
            delay = 4;
            if (result.consumesAction()) {
                mc.player.swing(InteractionHand.MAIN_HAND);
                iterator.remove();
            }
            return true;
        }
        return false;
    }

    private BlockHitResult closeHit(BlockPos lowerPos, BlockState state) {
        double reach = Math.min(distance.get(), mc.player.blockInteractionRange());
        Vec3 eye = mc.player.getEyePosition();
        var shape = state.getShape(mc.level, lowerPos);
        var bounds = shape.bounds();
        if (bounds.minX >= bounds.maxX || bounds.minY >= bounds.maxY || bounds.minZ >= bounds.maxZ) return null;

        Vec3 target = new Vec3(lowerPos.getX() + (bounds.minX + bounds.maxX) * 0.5,
                lowerPos.getY() + (bounds.minY + bounds.maxY) * 0.5,
                lowerPos.getZ() + (bounds.minZ + bounds.maxZ) * 0.5);
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, target,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getLocation().distanceToSqr(eye) > reach * reach) return null;

        BlockState hitState = mc.level.getBlockState(hit.getBlockPos());
        return hitState.getBlock() instanceof DoorBlock
                && lowerPos.equals(lowerDoorPos(hit.getBlockPos(), hitState)) ? hit : null;
    }

    private boolean playerOccupiesDoor(BlockPos lowerPos) {
        AABB doorBounds = new AABB(lowerPos.getX(), lowerPos.getY(), lowerPos.getZ(),
                lowerPos.getX() + 1, lowerPos.getY() + 2, lowerPos.getZ() + 1);
        return mc.player.getBoundingBox().intersects(doorBounds);
    }

    private static BlockPos lowerDoorPos(BlockPos pos, BlockState state) {
        return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
    }

    private static boolean isDoorPair(BlockState lower, BlockState upper, boolean open) {
        return lower.getBlock() instanceof DoorBlock && upper.getBlock() == lower.getBlock()
                && lower.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                && upper.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                && lower.getValue(DoorBlock.OPEN) == open && upper.getValue(DoorBlock.OPEN) == open;
    }

    /** Returns whether this state is an enabled, closed door or trapdoor. */
    private static boolean isClosedTarget(BlockState state, boolean doorsEnabled, boolean trapdoorsEnabled) {
        if (state.getBlock() instanceof DoorBlock) {
            return doorsEnabled && !state.getValue(DoorBlock.OPEN);
        }
        if (state.getBlock() instanceof TrapDoorBlock) {
            return trapdoorsEnabled && !state.getValue(TrapDoorBlock.OPEN);
        }
        return false;
    }

    private record TrackedDoor(BlockPos lowerPos, BlockState lowerState, BlockState upperState) { }

    private static final class PendingOpen {
        private final BlockPos lowerPos;
        private final BlockState expectedOpenLower;
        private final BlockState expectedOpenUpper;
        private int ticksRemaining;

        private PendingOpen(BlockPos lowerPos, BlockState expectedOpenLower, BlockState expectedOpenUpper, int ticksRemaining) {
            this.lowerPos = lowerPos;
            this.expectedOpenLower = expectedOpenLower;
            this.expectedOpenUpper = expectedOpenUpper;
            this.ticksRemaining = ticksRemaining;
        }
    }
}
