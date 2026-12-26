package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.mixin.IMultiPlayerGameModeAccessor;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.tweaks.TweakPlacement;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.InstantItemUse;
import mc.basalt.client.utils.RenderUtils;
import mc.basalt.client.utils.ScaffoldPlacement;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;

public class Scaffold extends Module {
    private final BooleanSetting replace = new BooleanSetting("创造模式替换脚下 / Creative replacement", false);
    private final BooleanSetting mainHandOnly = new BooleanSetting("仅用主手方块 / Main hand only", false, () -> !replacing(), null);
    private final ModeSetting heightMode = new ModeSetting("高度模式", "跟随脚下", new String[]{"跟随脚下", "锁定高度"}, () -> !replacing(), null);
    private final DoubleSetting offset = new DoubleSetting("目标层级(脚下=1)", 1, 1, 4, 1, () -> !replacing(), null);
    private final DoubleSetting layers = new DoubleSetting("连续铺设层数", 1, 1, 4, 1, () -> !replacing(), null);
    private final BooleanSetting autoSwitch = new BooleanSetting("自动选方块", true, this::allowOtherStacks, null);
    private final BooleanSetting useOffhand = new BooleanSetting("允许副手方块", true, this::allowOtherStacks, null);
    private final BooleanSetting swapBack = new BooleanSetting("放置后切回", false, () -> allowOtherStacks() && autoSwitch.get(), null);
    private final DoubleSetting delay = new DoubleSetting("放置间隔tick", 1, 1, 10, 1);
    private final BooleanSetting preview = new BooleanSetting("显示铺路预览", true);

    private ClientLevel lastLevel;
    private String lastHeightMode;
    private int lockedFeetY;
    private int cooldown;
    private List<BlockPos> targets = List.of();
    private String status = "待进入世界";

    public Scaffold() {
        super("Scaffold", "自动铺路", "可锁定高度、分层铺路或仅用主手方块。创造替换只用主手重铺脚下的一格。", Category.Movement);
        addSetting(replace);
        addSetting(mainHandOnly);
        addSetting(heightMode);
        addSetting(offset);
        addSetting(layers);
        addSetting(autoSwitch);
        addSetting(useOffhand);
        addSetting(swapBack);
        addSetting(delay);
        addSetting(preview);
    }

    private boolean replacing() {
        return replace.get() && mc != null && mc.gameMode != null && mc.player != null
                && mc.gameMode.getPlayerMode() == GameType.CREATIVE && mc.player.isCreative();
    }

    private boolean allowOtherStacks() {
        return !mainHandOnly.get() && !replacing();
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
            case "请用主手持建筑方块" -> "Hold a building block in your main hand";
            case "跳过受保护的路面" -> "Skipping protected floor";
            case "暂时无法替换" -> "Cannot replace here";
            case "正在替换路面" -> "Replacing the floor";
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
        boolean creative = replacing();
        // Never inherit a locked height or a multi-layer excavation from the ordinary paving settings.
        targets = creative ? List.of(mc.player.blockPosition().below())
                : ScaffoldPlacement.targets(mc.player.getX(), feetY, mc.player.getZ(), offset.get().intValue(), layers.get().intValue());
        if (mc.screen != null) {
            return;
        }
        if (!mc.player.mayBuild() || mc.player.isSpectator() || !mc.player.isAlive()) {
            status = "当前模式无法放置";
            return;
        }
        if (!InstantItemUse.canInteract(mc) || mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()) {
            status = "使用物品时暂停";
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }

        if (creative || mainHandOnly.get()) {
            if (!ScaffoldPlacement.isBuildingBlock(mc.player.getMainHandItem())) {
                status = "请用主手持建筑方块";
                return;
            }
            TweakPlacement.withFixedPlacement(() -> {
                if (creative) replaceFloor(targets.get(0));
                else pave(List.of(mc.player.getInventory().selected), false);
            });
            return;
        }
        var inventory = mc.player.getInventory();
        pave(ScaffoldPlacement.blockSlots(inventory.items, inventory.selected, autoSwitch.get()),
                useOffhand.get() && ScaffoldPlacement.isBuildingBlock(mc.player.getOffhandItem()));
    }

    private boolean inBounds(BlockPos pos) {
        return !mc.level.isOutsideBuildHeight(pos) && mc.level.getWorldBorder().isWithinBounds(pos) && mc.level.hasChunkAt(pos);
    }

    private void pave(List<Integer> slots, boolean offhand) {
        status = "路面已完整";
        for (BlockPos target : targets) {
            if (!inBounds(target)) {
                status = "目标超出世界范围";
                continue;
            }
            if (!mc.level.getBlockState(target).canBeReplaced()) continue;
            if (slots.isEmpty() && !offhand) {
                status = "缺少可用方块";
                return;
            }
            status = "等待支撑面";
            if (tryPlace(target, slots, offhand)) {
                return;
            }
        }
    }

    private boolean tryPlace(BlockPos target, List<Integer> slots, boolean offhand) {
        for (BlockHitResult hit : ScaffoldPlacement.supportFaces(mc.level, target, mc.player.getEyePosition(), mc.player.blockInteractionRange())) {
            for (int slot : slots) {
                if (canPlace(mc.player.getInventory().getItem(slot), InteractionHand.MAIN_HAND, hit, target)) {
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

    private void replaceFloor(BlockPos target) {
        if (!inBounds(target)) { status = "目标超出世界范围"; return; }
        ItemStack held = mc.player.getMainHandItem();
        BlockItem item = (BlockItem) held.getItem();
        BlockState floor = mc.level.getBlockState(target);
        if (floor.is(item.getBlock())) { status = "路面已完整"; return; }
        boolean breakFirst = !floor.canBeReplaced();
        if (!floor.getFluidState().isEmpty() || breakFirst && !ScaffoldPlacement.canReplaceFloor(mc.level, target, held)) {
            status = "跳过受保护的路面";
            return;
        }
        status = "暂时无法替换";
        Vec3 center = Vec3.atCenterOf(target);
        double reach = mc.player.blockInteractionRange();
        if (!InstantItemUse.canInteract(mc) || mc.player.getEyePosition().distanceToSqr(center) > reach * reach
                || !item.isEnabled(mc.level.enabledFeatures()) || mc.player.getCooldowns().isOnCooldown(item)
                || !TweakPlacement.canPlaceMainHandAt(target, Direction.UP)) return;
        // Click the vacated position itself, including on a one-block-wide bridge with no support below.
        BlockHitResult hit = new BlockHitResult(center, Direction.UP, target, false);
        if (breakFirst) {
            // The ordinary context would resolve to the cell ABOVE the still occupied floor.
            BlockPlaceContext planned = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, held, hit) {
                @Override public BlockPos getClickedPos() { return target; }
            };
            if (!fits(item, planned, target) || !replacing()) return;
            cooldown = Math.max(4, delay.get().intValue() - 1);
            if (!mc.gameMode.startDestroyBlock(target, Direction.UP) || !mc.level.getBlockState(target).isAir()) return;
        }
        if (!replacing() || !mc.player.getMainHandItem().is(item)
                || !canPlace(held, InteractionHand.MAIN_HAND, hit, target)) return;
        place(InteractionHand.MAIN_HAND, mc.player.getInventory().selected, hit);
        if (breakFirst && mc.level.getBlockState(target).is(item.getBlock())) status = "正在替换路面";
    }

    private boolean canPlace(ItemStack stack, InteractionHand hand, BlockHitResult hit, BlockPos target) {
        BlockPlaceContext context = new BlockPlaceContext(mc.player, hand, stack, hit);
        if (!context.canPlace() || !context.getClickedPos().equals(target)) {
            return false;
        }
        return fits((BlockItem) stack.getItem(), context, target);
    }

    private boolean fits(BlockItem item, BlockPlaceContext context, BlockPos target) {
        BlockState state = item.getBlock().getStateForPlacement(context);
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
                if (!inBounds(target)) continue;
                BlockState state = mc.level.getBlockState(target);
                if (replacing() ? state.getFluidState().isEmpty() && ScaffoldPlacement.isBuildingBlock(mc.player.getMainHandItem())
                        && (state.canBeReplaced() || ScaffoldPlacement.canReplaceFloor(mc.level, target, mc.player.getMainHandItem()))
                        : state.canBeReplaced()) {
                    RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(), new AABB(target).inflate(0.002), color);
                }
            }
        } finally {
            RenderUtils.end3D();
        }
    }
}
