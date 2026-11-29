package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.mixin.IMultiPlayerGameModeAccessor;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.RenderUtils;
import mc.basalt.client.utils.ScaffoldPlacement;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;

public class Scaffold extends Module {
    private final ModeSetting heightMode = new ModeSetting("高度模式", "跟随脚下", "跟随脚下", "锁定高度");
    private final DoubleSetting offset = new DoubleSetting("目标层级(脚下=1)", 1, 1, 4, 1);
    private final DoubleSetting layers = new DoubleSetting("连续铺设层数", 1, 1, 4, 1);
    private final BooleanSetting autoSwitch = new BooleanSetting("自动选方块", true);
    private final BooleanSetting useOffhand = new BooleanSetting("允许副手方块", true);
    private final BooleanSetting swapBack = new BooleanSetting("放置后切回", false);
    private final DoubleSetting delay = new DoubleSetting("放置间隔tick", 1, 1, 10, 1);
    private final BooleanSetting preview = new BooleanSetting("显示铺路预览", true);

    private ClientLevel lastLevel;
    private String lastHeightMode;
    private int lockedFeetY;
    private int cooldown;
    private List<BlockPos> targets = List.of();
    private String status = "待进入世界";

    public Scaffold() {
        super("Scaffold", "自动铺路", "按配置层级自动铺路；目标层级决定离脚下几格，连续层数决定路面厚度。", Category.Movement);
        addSetting(heightMode);
        addSetting(offset);
        addSetting(layers);
        addSetting(autoSwitch);
        addSetting(useOffhand);
        addSetting(swapBack);
        addSetting(delay);
        addSetting(preview);
    }

    @Override
    public void onEnable() {
        lastLevel = null;
        lastHeightMode = null;
        cooldown = 0;
        targets = List.of();
        status = "待进入世界";
    }

    @Override
    public void onDisable() {
        targets = List.of();
        lastLevel = null;
    }

    public String getStatus() {
        if (!isEnabled()) {
            return Lang.get("已关闭", "Disabled");
        }
        String english = switch (status) {
            case "缺少可用方块" -> "No building blocks";
            case "等待支撑面" -> "Waiting for support";
            case "正在铺路" -> "Placing blocks";
            case "放置未成功" -> "Placement rejected";
            case "路面已完整" -> "Layers complete";
            case "界面打开时暂停" -> "Paused in menus";
            case "使用物品时暂停" -> "Paused while using an item";
            case "当前模式无法放置" -> "Cannot build in this game mode";
            case "目标超出世界范围" -> "Outside world bounds";
            default -> "Waiting for world";
        };
        return Lang.get(status, english);
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            targets = List.of();
            lastLevel = null;
            cooldown = 0;
            status = "待进入世界";
            return;
        }
        if (lastLevel != mc.level || !heightMode.get().equals(lastHeightMode)) {
            lockedFeetY = mc.player.blockPosition().getY();
            lastLevel = mc.level;
            lastHeightMode = heightMode.get();
        }
        int feetY = heightMode.get().equals("锁定高度") ? lockedFeetY : mc.player.blockPosition().getY();
        targets = ScaffoldPlacement.targets(mc.player.getX(), feetY, mc.player.getZ(), offset.get().intValue(), layers.get().intValue());
        if (mc.screen != null) {
            status = "界面打开时暂停";
            return;
        }
        if (!mc.player.mayBuild() || mc.player.isSpectator() || !mc.player.isAlive()) {
            status = "当前模式无法放置";
            return;
        }
        if (mc.player.isUsingItem()) {
            status = "使用物品时暂停";
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }

        List<ItemStack> hotbar = new ArrayList<>();
        for (int slot = 0; slot < 9; slot++) {
            hotbar.add(mc.player.getInventory().getItem(slot));
        }
        List<Integer> slots = ScaffoldPlacement.blockSlots(hotbar, mc.player.getInventory().selected, autoSwitch.get());
        boolean offhand = useOffhand.get() && ScaffoldPlacement.isBuildingBlock(mc.player.getOffhandItem());
        status = "路面已完整";
        for (BlockPos target : targets) {
            if (!mc.level.getBlockState(target).canBeReplaced()) {
                continue;
            }
            if (mc.level.isOutsideBuildHeight(target) || !mc.level.getWorldBorder().isWithinBounds(target)) {
                status = "目标超出世界范围";
                continue;
            }
            if (slots.isEmpty() && !offhand) {
                status = "缺少可用方块";
                return;
            }
            status = "等待支撑面";
            if (tryPlace(target, hotbar, slots, offhand)) {
                return;
            }
        }
    }

    private boolean tryPlace(BlockPos target, List<ItemStack> hotbar, List<Integer> slots, boolean offhand) {
        for (BlockHitResult hit : ScaffoldPlacement.supportFaces(mc.level, target, mc.player.getEyePosition(), mc.player.blockInteractionRange())) {
            for (int slot : slots) {
                if (canPlace(hotbar.get(slot), InteractionHand.MAIN_HAND, hit, target)) {
                    place(InteractionHand.MAIN_HAND, slot, hit);
                    return true;
                }
            }
            if (offhand && canPlace(mc.player.getOffhandItem(), InteractionHand.OFF_HAND, hit, target)) {
                place(InteractionHand.OFF_HAND, mc.player.getInventory().selected, hit);
                return true;
            }
        }
        return false;
    }

    private boolean canPlace(ItemStack stack, InteractionHand hand, BlockHitResult hit, BlockPos target) {
        BlockPlaceContext context = new BlockPlaceContext(mc.player, hand, stack, hit);
        if (!context.canPlace() || !context.getClickedPos().equals(target)) {
            return false;
        }
        BlockState state = ((BlockItem) stack.getItem()).getBlock().getStateForPlacement(context);
        return state != null && state.canSurvive(mc.level, target)
                && mc.level.isUnobstructed(state, target, CollisionContext.of(mc.player));
    }

    private void place(InteractionHand hand, int slot, BlockHitResult hit) {
        int previous = mc.player.getInventory().selected;
        try {
            if (hand == InteractionHand.MAIN_HAND && previous != slot) {
                selectSlot(slot);
            }
            InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
            if (result.shouldSwing()) {
                mc.player.swing(hand);
            }
            status = result.consumesAction() ? "正在铺路" : "放置未成功";
            cooldown = Math.max(0, delay.get().intValue() - 1);
        } finally {
            if (hand == InteractionHand.MAIN_HAND && swapBack.get() && previous != slot) {
                selectSlot(previous);
            }
        }
    }

    private void selectSlot(int slot) {
        mc.player.getInventory().selected = slot;
        ((IMultiPlayerGameModeAccessor) mc.gameMode).basalt$syncSelectedSlot();
    }

    @EventHandler
    public void onRender(Render3DEvent event) {
        if (!preview.get() || mc.level == null || mc.player == null || targets.isEmpty()) {
            return;
        }
        RenderUtils.begin3D();
        try {
            int color = 0xA0000000 | (ThemeManager.get().accent() & 0xFFFFFF);
            for (BlockPos target : targets) {
                if (mc.level.getBlockState(target).canBeReplaced()) {
                    RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(), new AABB(target).inflate(0.002), color);
                }
            }
        } finally {
            RenderUtils.end3D();
        }
    }
}
