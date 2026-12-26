package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.utils.BlockAutomation;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.HotbarSelection;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Harvests and replants one visible, reachable crop at a time. */
public class AutoReplant extends Module {
    private final DoubleSetting range = new DoubleSetting("范围", 3.5, 1.0, 6.0, 0.1);
    private final DoubleSetting delay = new DoubleSetting("放置延迟tick", 4.0, 0.0, 40.0, 1.0);
    private final BooleanSetting autoSwitch = new BooleanSetting("自动切换种子", true);

    private BlockPos harvestingPos;
    private AutoReplantPolicy.CropPlan harvestingPlan;
    private BlockPos pendingPlantPos;
    private AutoReplantPolicy.CropPlan pendingPlantPlan;
    private int pendingWaitTicks;
    private int timer;
    private ClientLevel activeLevel;
    private LocalPlayer selectionPlayer;
    private int originalSlot = -1;
    private int autoSelectedSlot = -1;
    private int lastObservedSlot = -1;
    private int manualPause;
    private int harvestTicks;

    public AutoReplant() {
        super("AutoReplant", "自动补种", "依次收割并补种附近可见且可达的成熟作物。", Category.World);
        addSetting(range);
        addSetting(delay);
        addSetting(autoSwitch);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        if (mc.isSameThread()) {
            stopAndRestore();
        } else {
            mc.execute(() -> {
                if (!isEnabled()) stopAndRestore();
            });
        }
        pendingPlantPos = null;
        pendingPlantPlan = null;
        pendingWaitTicks = 0;
        manualPause = 0;
        super.onDisable();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            stopAndRestore();
            return;
        }

        if (activeLevel != mc.level) {
            stopAndRestore();
            pendingPlantPos = null;
            pendingPlantPlan = null;
            pendingWaitTicks = 0;
            timer = 0;
            manualPause = 0;
            lastObservedSlot = -1;
            activeLevel = mc.level;
        }
        if (selectionPlayer != null && selectionPlayer != mc.player) {
            autoSelectedSlot = -1;
            originalSlot = -1;
            selectionPlayer = null;
            lastObservedSlot = -1;
            manualPause = 0;
            stopHarvesting();
            clearPendingPlant();
        }
        detectManualHotbarChange();

        if (manualPause > 0) manualPause--;
        if (manualPause > 0 || !BlockAutomation.canWork(mc, this)) {
            stopHarvesting();
            restoreAutoSelectedSlot();
            return;
        }
        if (timer > 0) {
            timer--;
            return;
        }

        if (pendingPlantPos != null) {
            tryPlantPendingCrop();
            return;
        }
        if (harvestingPos != null) {
            continueHarvesting();
            return;
        }
        startNearestHarvest();
    }

    private void startNearestHarvest() {
        BlockPos center = mc.player.blockPosition();
        int radius = (int) Math.ceil(range.get());
        double reach = Math.min(range.get(), mc.player.blockInteractionRange());
        double closestDistance = Double.POSITIVE_INFINITY;
        BlockPos closestPos = null;
        AutoReplantPolicy.CropPlan closestPlan = null;
        BlockHitResult closestHit = null;

        for (BlockPos scanPos : BlockPos.betweenClosed(
                center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius))) {
            if (!inBounds(scanPos)) continue;
            BlockState state = mc.level.getBlockState(scanPos);
            AutoReplantPolicy.CropPlan plan = AutoReplantPolicy.cropPlan(state.getBlock());
            if (plan == null || !AutoReplantPolicy.isMature(state)) continue;
            if (!hasSeedAvailable(plan.seed())) continue;

            BlockHitResult hit = visibleBlockHit(scanPos, reach);
            if (hit == null) continue;
            double distance = mc.player.getEyePosition().distanceToSqr(hit.getLocation());
            if (!AutoReplantPolicy.isHarvestCandidate(true, distance, reach * reach, true)
                    || !AutoReplantPolicy.isBetterTarget(distance, closestDistance)) continue;

            closestDistance = distance;
            closestPos = scanPos.immutable();
            closestPlan = plan;
            closestHit = hit;
        }

        if (closestPos == null || closestPlan == null || closestHit == null) return;
        harvestingPos = closestPos;
        harvestingPlan = closestPlan;
        harvestTicks = 0;
        continueHarvesting(closestHit);
    }

    private void continueHarvesting() {
        if (harvestingPos == null || harvestingPlan == null) return;
        if (!inBounds(harvestingPos)) { stopHarvesting(); return; }
        BlockState state = mc.level.getBlockState(harvestingPos);
        if (state.isAir()) {
            queueReplant();
            return;
        }
        if (!state.is(harvestingPlan.crop()) || !AutoReplantPolicy.isMature(state) || !hasSeedAvailable(harvestingPlan.seed())) {
            stopHarvesting();
            return;
        }

        double reach = Math.min(range.get(), mc.player.blockInteractionRange());
        BlockHitResult hit = visibleBlockHit(harvestingPos, reach);
        if (hit == null) {
            stopHarvesting();
            return;
        }
        continueHarvesting(hit);
    }

    private void continueHarvesting(BlockHitResult hit) {
        if (++harvestTicks > 100 || !BlockAutomation.mine(mc, this, hit.getBlockPos(), hit.getDirection())) {
            stopHarvesting();
            timer = 10;
            return;
        }
        mc.player.swing(InteractionHand.MAIN_HAND);
        if (harvestingPos != null && mc.level.getBlockState(harvestingPos).isAir()) {
            queueReplant();
        }
    }

    private void queueReplant() {
        BlockAutomation.release(mc, this);
        pendingPlantPos = harvestingPos;
        pendingPlantPlan = harvestingPlan;
        pendingWaitTicks = 20;
        harvestingPos = null;
        harvestingPlan = null;
    }

    private void tryPlantPendingCrop() {
        BlockPos cropPos = pendingPlantPos;
        AutoReplantPolicy.CropPlan plan = pendingPlantPlan;
        if (cropPos == null || plan == null || !inBounds(cropPos) || !inBounds(cropPos.below())) {
            clearPendingPlant();
            return;
        }

        BlockState cropSpace = mc.level.getBlockState(cropPos);
        if (!cropSpace.isAir()) {
            if (pendingWaitTicks-- > 0 && AutoReplantPolicy.cropPlan(cropSpace.getBlock()) != null) return;
            clearPendingPlant();
            return;
        }

        BlockPos soilPos = cropPos.below();
        BlockState soil = mc.level.getBlockState(soilPos);
        BlockState cropDefault = plan.crop().defaultBlockState();
        double reach = Math.min(range.get(), mc.player.blockInteractionRange());
        BlockHitResult soilHit = visibleTopFaceHit(soilPos, reach);
        boolean reachable = soilHit != null;
        if (!AutoReplantPolicy.mayPlant(true, soil.is(plan.soil()), cropDefault.canSurvive(mc.level, cropPos),
                true, reachable)) {
            clearPendingPlant();
            return;
        }

        InteractionHand hand = matchingSeedHand(plan.seed());
        if (hand == null && autoSwitch.get()) {
            int slot = findSeedSlot(plan.seed());
            if (slot >= 0) {
                if (selectSeedSlot(slot)) hand = InteractionHand.MAIN_HAND;
                else restoreAutoSelectedSlot();
            }
        }
        if (hand == null) {
            clearPendingPlant();
            return;
        }

        if (!AutoReplantPolicy.mayPlant(true, true, true,
                mc.player.getItemInHand(hand).is(plan.seed()), reachable)) {
            restoreAutoSelectedSlot();
            clearPendingPlant();
            return;
        }

        BlockHitResult placementHit = new BlockHitResult(soilHit.getLocation(), Direction.UP, soilPos, false);
        if (mc.gameMode.useItemOn(mc.player, hand, placementHit).consumesAction()) {
            mc.player.swing(hand);
            timer = delay.get().intValue();
        }
        restoreAutoSelectedSlot();
        clearPendingPlant();
    }

    private boolean inBounds(BlockPos pos) {
        return !mc.level.isOutsideBuildHeight(pos) && mc.level.hasChunkAt(pos) && mc.level.getWorldBorder().isWithinBounds(pos);
    }

    private BlockHitResult visibleBlockHit(BlockPos pos, double reach) {
        return visibleBlockHit(pos, reach,
                new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), false);
    }

    private BlockHitResult visibleTopFaceHit(BlockPos pos, double reach) {
        var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        if (shape.isEmpty()) return null;
        return visibleBlockHit(pos, reach,
                new Vec3(pos.getX() + 0.5, pos.getY() + AutoReplantPolicy.soilAim(shape), pos.getZ() + 0.5), true);
    }

    private BlockHitResult visibleBlockHit(BlockPos pos, double reach, Vec3 target, boolean requireTopFace) {
        Vec3 eye = mc.player.getEyePosition();
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, target,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)
                || eye.distanceToSqr(hit.getLocation()) > reach * reach) return null;
        if (requireTopFace && hit.getDirection() != Direction.UP) return null;
        return hit;
    }

    private InteractionHand matchingSeedHand(Item seed) {
        if (mc.player.getOffhandItem().is(seed)) return InteractionHand.OFF_HAND;
        return mc.player.getMainHandItem().is(seed) ? InteractionHand.MAIN_HAND : null;
    }

    private int findSeedSlot(Item seed) {
        for (int slot = 0; slot < 9; slot++) {
            if (mc.player.getInventory().getItem(slot).is(seed)) return slot;
        }
        return -1;
    }

    private boolean hasSeedAvailable(Item seed) {
        return matchingSeedHand(seed) != null
                || autoSwitch.get() && findSeedSlot(seed) >= 0;
    }

    private boolean selectSeedSlot(int slot) {
        if (slot < 0 || slot >= 9 || mc.player.getInventory().selected == slot) return false;
        if (autoSelectedSlot < 0) originalSlot = mc.player.getInventory().selected;
        autoSelectedSlot = slot;
        selectionPlayer = mc.player;
        HotbarSelection.selectSlot(mc, slot);
        lastObservedSlot = slot;
        return mc.player.getInventory().selected == slot;
    }

    private void detectManualHotbarChange() {
        int selected = mc.player.getInventory().selected;
        if (lastObservedSlot < 0) {
            lastObservedSlot = selected;
            return;
        }
        if (selected == lastObservedSlot) return;

        boolean moduleSelection = autoSelectedSlot >= 0 && selected == autoSelectedSlot;
        lastObservedSlot = selected;
        if (moduleSelection) return;

        // Yield to the user's slot change, then resume without discarding a pending replant.
        manualPause = 13;
        stopHarvesting();
        restoreAutoSelectedSlot();
    }

    private void restoreAutoSelectedSlot() {
        if (mc.player != null && mc.player == selectionPlayer && autoSelectedSlot >= 0 && originalSlot >= 0
                && mc.player.getInventory().selected == autoSelectedSlot) {
            HotbarSelection.selectSlot(mc, originalSlot);
            lastObservedSlot = mc.player.getInventory().selected;
        }
        autoSelectedSlot = -1;
        originalSlot = -1;
        selectionPlayer = null;
    }

    private void stopHarvesting() {
        BlockAutomation.release(mc, this);
        harvestingPos = null;
        harvestingPlan = null;
    }

    private void stopAndRestore() {
        stopHarvesting();
        restoreAutoSelectedSlot();
    }

    private void clearPendingPlant() {
        pendingPlantPos = null;
        pendingPlantPlan = null;
        pendingWaitTicks = 0;
    }

    private void resetState() {
        stopAndRestore();
        clearPendingPlant();
        timer = 0;
        activeLevel = null;
        lastObservedSlot = -1;
        manualPause = 0;
    }
}
