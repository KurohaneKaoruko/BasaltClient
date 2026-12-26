package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.InstantItemUse;
import mc.basalt.client.utils.ScaffoldPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class LiquidFiller extends Module {
    private final ModeSetting liquid = new ModeSetting("目标液体", "全部", "全部", "水", "岩浆");
    private final DoubleSetting range = new DoubleSetting("范围", 4.0, 1.0, 6.0, 0.1);
    private final BooleanSetting onlySource = new BooleanSetting("仅源头", true);
    private final BooleanSetting keepHotbar = new BooleanSetting("仅当前手持", false);

    private int delay;

    public LiquidFiller() {
        super("LiquidFiller", "液体填充", "用方块自动填平附近的液体。", Category.World);
        addSetting(liquid);
        addSetting(range);
        addSetting(onlySource);
        addSetting(keepHotbar);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        delay = 0;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (!InstantItemUse.canAutomate(mc) || !mc.player.mayBuild()) return;

        if (delay > 0) {
            delay--;
            return;
        }

        int slot = findBlockSlot();
        if (slot == -1) return;

        BlockPos center = mc.player.blockPosition();
        double reach = Math.min(range.get(), mc.player.blockInteractionRange());
        int r = (int) Math.ceil(reach);
        Vec3 eye = mc.player.getEyePosition();
        ItemStack stack = mc.player.getInventory().getItem(slot);
        BlockItem item = (BlockItem) stack.getItem();
        if (mc.player.getCooldowns().isOnCooldown(item) || !item.isEnabled(mc.level.enabledFeatures())) return;

        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r))) {
            if (eye.distanceToSqr(Vec3.atCenterOf(pos)) > reach * reach || mc.level.isOutsideBuildHeight(pos)
                    || !mc.level.hasChunkAt(pos) || !mc.level.getWorldBorder().isWithinBounds(pos)) continue;
            var fluid = mc.level.getFluidState(pos);
            if (fluid.isEmpty() || !mc.level.getBlockState(pos).canBeReplaced() || mc.level.getBlockState(pos).hasBlockEntity()) continue;
            if (onlySource.get() && !fluid.isSource()) continue;

            boolean isWater = fluid.is(net.minecraft.tags.FluidTags.WATER);
            boolean isLava = fluid.is(net.minecraft.tags.FluidTags.LAVA);
            if (liquid.get().equals("水") && !isWater) continue;
            if (liquid.get().equals("岩浆") && !isLava) continue;

            for (BlockHitResult hit : ScaffoldPlacement.supportFaces(mc.level, pos, eye, reach)) {
                var context = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, stack, hit);
                if (!context.canPlace() || !pos.equals(context.getClickedPos())) continue;
                var planned = item.getBlock().getStateForPlacement(context);
                if (planned == null || !planned.canSurvive(mc.level, pos) || !mc.level.isUnobstructed(planned, pos,
                        net.minecraft.world.phys.shapes.CollisionContext.of(mc.player))) continue;
                int previous = mc.player.getInventory().selected;
                try {
                    HotbarSelection.selectSlot(mc, slot);
                    var result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
                    if (result.shouldSwing()) mc.player.swing(InteractionHand.MAIN_HAND);
                    delay = result.consumesAction() ? 2 : 5;
                } finally {
                    HotbarSelection.selectSlot(mc, previous);
                }
                return;
            }
        }
        delay = 4;
    }

    private int findBlockSlot() {
        var inv = mc.player.getInventory();
        var slots = ScaffoldPlacement.blockSlots(inv.items, inv.selected, !keepHotbar.get());
        return slots.isEmpty() ? -1 : slots.get(0);
    }
}
