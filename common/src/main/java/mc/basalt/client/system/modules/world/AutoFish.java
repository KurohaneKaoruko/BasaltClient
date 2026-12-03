package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.HotbarSelection;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class AutoFish extends Module {
    private final DoubleSetting reelSensitivity = new DoubleSetting("咬钩灵敏度", 0.04, 0.01, 0.15, 0.01);
    private final DoubleSetting recastDelay = new DoubleSetting("重抛延迟tick", 20.0, 5.0, 100.0, 5.0);
    private final DoubleSetting reelDelay = new DoubleSetting("收竿延迟tick", 10.0, 1.0, 40.0, 1.0);
    private final BooleanSetting autoSwitch = new BooleanSetting("自动拿鱼竿", true);
    private final BooleanSetting stopWhenFull = new BooleanSetting("鱼满暂停", false);
    private final BooleanSetting requireWaterTarget = new BooleanSetting("仅看向水面", false);

    private int waitTimer;
    private boolean reeling;
    private int biteTicks;
    private Player switchedPlayer;
    private int originalSlot = -1;
    private int autoSelectedSlot = -1;
    private int lastObservedSlot = -1;
    private boolean manualOverride;

    public AutoFish() {
        super("AutoFish", "自动钓鱼", "自动收竿和抛竿。", Category.World);
        addSetting(reelSensitivity);
        addSetting(recastDelay);
        addSetting(reelDelay);
        addSetting(autoSwitch);
        addSetting(stopWhenFull);
        addSetting(requireWaterTarget);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        waitTimer = 0;
        reeling = false;
        resetBiteDetection();
        switchedPlayer = null;
        originalSlot = -1;
        autoSelectedSlot = -1;
        lastObservedSlot = -1;
        manualOverride = false;
    }

    @Override
    public void onDisable() {
        if (mc.isSameThread()) {
            restoreAutoSelectedSlot();
        } else {
            mc.execute(() -> {
                if (!isEnabled()) restoreAutoSelectedSlot();
            });
        }
        waitTimer = 0;
        reeling = false;
        resetBiteDetection();
        manualOverride = false;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        Player player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null) return;

        if (switchedPlayer != null && switchedPlayer != player) {
            clearAutoSelection();
            lastObservedSlot = -1;
            manualOverride = false;
        }
        detectManualHotbarChange(player);

        // TickEvent.Pre 在客户端主线程派发；所有背包与物品操作仅在此处执行。
        if (mc.screen != null || player.containerMenu != player.inventoryMenu
                || !player.isAlive() || player.isDeadOrDying() || player.isSpectator()
                || player.isUsingItem() || mc.options.keyUse.isDown()) {
            resetBiteDetection();
            return;
        }

        if (stopWhenFull.get() && isInventoryFull()) {
            restoreAutoSelectedSlot();
            resetBiteDetection();
            return;
        }
        if (requireWaterTarget.get() && !isLookingAtWater()) {
            resetBiteDetection();
            return;
        }

        if (!autoSwitch.get() && isAutoSelected(player)) {
            restoreAutoSelectedSlot();
        }

        InteractionHand fishingHand = AutoFishPolicy.preferredHand(
                player.getMainHandItem().is(Items.FISHING_ROD),
                player.getOffhandItem().is(Items.FISHING_ROD));
        if (fishingHand == null) {
            int slot = findRodSlot();
            if (slot == -1) {
                restoreAutoSelectedSlot();
                reeling = false;
                resetBiteDetection();
                return;
            }
            if (!autoSwitch.get() || manualOverride) return;
            originalSlot = player.getInventory().selected;
            autoSelectedSlot = slot;
            switchedPlayer = player;
            HotbarSelection.selectSlot(mc, slot);
            lastObservedSlot = player.getInventory().selected;
            waitTimer = 5;
            resetBiteDetection();
            return;
        }
        if (fishingHand == InteractionHand.OFF_HAND && isAutoSelected(player)) {
            restoreAutoSelectedSlot();
        }

        if (waitTimer > 0) {
            waitTimer--;
            return;
        }

        FishingHook hook = player.fishing;
        if (hook == null) {
            resetBiteDetection();
            if (!reeling) {
                mc.gameMode.useItem(player, fishingHand);
                player.swing(fishingHand);
                waitTimer = 10;
            } else {
                reeling = false;
                waitTimer = recastDelay.get().intValue();
            }
            return;
        }

        if (reeling) return;

        // 连续两次下沉采样才算咬钩；收竿后锁定到当前鱼钩消失，避免同一次事件重复触发。
        if (!hook.isInWater() || hook.tickCount <= 20) {
            resetBiteDetection();
            return;
        }
        double velocityY = hook.getDeltaMovement().y;
        if (velocityY < -reelSensitivity.get()) {
            biteTicks = Math.min(2, biteTicks + 1);
            if (biteTicks >= 2) {
                mc.gameMode.useItem(player, fishingHand);
                player.swing(fishingHand);
                reeling = true;
                waitTimer = reelDelay.get().intValue();
                return;
            }
        } else {
            biteTicks = 0;
        }
    }

    private boolean isLookingAtWater() {
        if (mc.level == null || mc.player == null) return false;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(mc.player.getViewVector(1.0F).scale(32));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY, mc.player));
        return hit.getType() == HitResult.Type.BLOCK
                && mc.level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER);
    }

    private void detectManualHotbarChange(Player player) {
        int selected = player.getInventory().selected;
        if (lastObservedSlot < 0) {
            lastObservedSlot = selected;
            return;
        }
        if (selected == lastObservedSlot) return;

        boolean moduleSelection = isAutoSelected(player) && selected == autoSelectedSlot;
        lastObservedSlot = selected;
        if (!moduleSelection) {
            clearAutoSelection();
            manualOverride = true;
            resetBiteDetection();
        }
    }

    private boolean isAutoSelected(Player player) {
        return switchedPlayer == player && autoSelectedSlot >= 0;
    }

    private void restoreAutoSelectedSlot() {
        Player player = mc.player;
        if (player != null && isAutoSelected(player)
                && player.getInventory().selected == autoSelectedSlot
                && originalSlot >= 0 && originalSlot < 9) {
            HotbarSelection.selectSlot(mc, originalSlot);
            lastObservedSlot = player.getInventory().selected;
        }
        clearAutoSelection();
    }

    private void clearAutoSelection() {
        switchedPlayer = null;
        originalSlot = -1;
        autoSelectedSlot = -1;
    }

    private void resetBiteDetection() {
        biteTicks = 0;
    }

    private boolean isInventoryFull() {
        if (mc.player == null) return false;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) return false;
        }
        return true;
    }

    private int findRodSlot() {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(Items.FISHING_ROD)) return i;
        }
        return -1;
    }
}
