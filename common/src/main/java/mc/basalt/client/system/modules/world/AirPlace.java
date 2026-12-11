package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.InstantItemUse;
import mc.basalt.client.utils.RenderUtils;
import mc.basalt.client.utils.ScaffoldPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Uses vanilla's replaceable clicked-block handling to request an unsupported block placement. */
public final class AirPlace extends Module {
    private final DoubleSetting distance = new DoubleSetting("放置距离", 2.5, 1.0, 4.5, 0.1);
    private final DoubleSetting interval = new DoubleSetting("放置间隔tick", 4, 1, 20, 1);
    private final BooleanSetting preview = new BooleanSetting("显示目标预览", true);
    private BlockPos target;
    private Object world;
    private int cooldown;

    public AirPlace() {
        super("AirPlace", "空中放置", "持方块对空处按住右键，请求在准星距离处放置；由服务器校验并扣除物品。", Category.World);
        addSetting(distance);
        addSetting(interval);
        addSetting(preview);
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (world != mc.level) reset();
        world = mc.level;
        target = null;
        if (cooldown > 0) cooldown--;
        if (!InstantItemUse.canInteract(mc) || !mc.player.mayBuild() || mc.options.keyAttack.isDown()) return;
        InteractionHand hand = hand();
        if (hand == null) return;
        BlockHitResult hit = placementHit(hand);
        if (hit == null) return;
        target = hit.getBlockPos();
        if (!mc.options.keyUse.isDown() || cooldown > 0) return;
        var result = mc.gameMode.useItemOn(mc.player, hand, hit);
        if (result.shouldSwing()) mc.player.swing(hand);
        cooldown = interval.get().intValue();
    }

    private InteractionHand hand() {
        if (ScaffoldPlacement.isBuildingBlock(mc.player.getMainHandItem())) return InteractionHand.MAIN_HAND;
        // Vanilla still processes the held use key later in the tick. An occupied main hand could
        // otherwise throw a pearl or start another use immediately after our offhand placement.
        if (mc.player.getMainHandItem().isEmpty() && ScaffoldPlacement.isBuildingBlock(mc.player.getOffhandItem())) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    private BlockHitResult placementHit(InteractionHand hand) {
        Vec3 eye = mc.player.getEyePosition();
        double reach = Math.min(distance.get(), mc.player.blockInteractionRange());
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY
                && eye.distanceToSqr(mc.hitResult.getLocation()) <= reach * reach) return null;
        Vec3 end = eye.add(mc.player.getLookAngle().scale(reach));
        var traced = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, mc.player));
        if (traced.getType() != HitResult.Type.MISS) return null;
        BlockPos pos = BlockPos.containing(end);
        if (!mc.level.hasChunkAt(pos) || mc.level.isOutsideBuildHeight(pos)
                || !mc.level.getWorldBorder().isWithinBounds(pos) || !mc.level.getBlockState(pos).isAir()) return null;
        // Clicking the replaceable cell itself makes BlockPlaceContext choose that cell, without a support block.
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        if (eye.distanceToSqr(hit.getLocation()) > mc.player.blockInteractionRange() * mc.player.blockInteractionRange()) return null;
        var stack = mc.player.getItemInHand(hand);
        BlockPlaceContext context = new BlockPlaceContext(mc.player, hand, stack, hit);
        var state = ((BlockItem) stack.getItem()).getBlock().getStateForPlacement(context);
        return context.canPlace() && context.getClickedPos().equals(pos) && state != null && state.canSurvive(mc.level, pos)
                && mc.level.isUnobstructed(state, pos, CollisionContext.of(mc.player)) ? hit : null;
    }

    @EventHandler
    public void onRender(Render3DEvent event) {
        if (!preview.get() || target == null || mc.level != world || mc.screen != null) return;
        RenderUtils.begin3D();
        try {
            RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(), new AABB(target).inflate(0.002),
                    0xB0000000 | (ThemeManager.get().accent() & 0xFFFFFF));
        } finally {
            RenderUtils.end3D();
        }
    }

    private void reset() {
        target = null;
        world = null;
        cooldown = 0;
    }
}
