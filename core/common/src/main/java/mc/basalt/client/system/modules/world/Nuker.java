package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.BlockAutomation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class Nuker extends Module {
    private final ModeSetting mode = new ModeSetting("模式", "球形", "球形", "平面", "同类");
    private final DoubleSetting range = new DoubleSetting("范围", 4.5, 1.0, 6.0, 0.1);
    private final BooleanSetting flatten = new BooleanSetting("仅平地以下", false);
    private final DoubleSetting delay = new DoubleSetting("破坏间隔tick", 2.0, 0.0, 20.0, 1.0);

    private int timer;
    private Block targetBlock;
    private BlockHitResult target;
    private Block breaking;
    private ClientLevel level;
    private String lastMode;
    private int elapsed;

    public Nuker() {
        super("Nuker", "范围破坏", "逐个破坏可触及的方块。同类模式先用准星选定方块类型，切换模式或重新开启可重选。", Category.World);
        addSetting(mode);
        addSetting(range);
        addSetting(flatten);
        addSetting(delay);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        timer = 0;
        targetBlock = null;
    }

    @EventHandler(priority = -20)
    public void onTick(TickEvent.Pre event) {
        if (level != mc.level || !mode.get().equals(lastMode)) {
            clearTarget();
            targetBlock = null;
            level = mc.level;
            lastMode = mode.get();
            timer = 0;
        }
        if (!BlockAutomation.canWork(mc, this)) { clearTarget(); return; }
        if (timer > 0) { timer--; return; }
        if (mode.get().equals("同类") && targetBlock == null) {
            if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                    || !eligible(hit.getBlockPos())) return;
            targetBlock = level.getBlockState(hit.getBlockPos()).getBlock();
        }
        if (target == null) {
            target = nearest();
            if (target == null) { timer = 4; return; }
            breaking = level.getBlockState(target.getBlockPos()).getBlock();
        }
        BlockPos pos = target.getBlockPos();
        if (++elapsed > 600 || !eligible(pos) || !level.getBlockState(pos).is(breaking)
                || (target = visible(pos)) == null || !BlockAutomation.mine(mc, this, pos, target.getDirection())) {
            clearTarget(); timer = 4; return;
        }
        mc.player.swing(InteractionHand.MAIN_HAND);
        if (!level.getBlockState(pos).is(breaking)) {
            clearTarget();
            timer = delay.get().intValue();
        }
    }

    private BlockHitResult nearest() {
        BlockPos center = mc.player.blockPosition();
        int r = (int) Math.ceil(range.get());
        Vec3 eye = mc.player.getEyePosition();
        double best = Double.POSITIVE_INFINITY;
        BlockHitResult result = null;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r + 1, r))) {
            double distance = eye.distanceToSqr(Vec3.atCenterOf(pos));
            if (distance >= best || !eligible(pos)) continue;
            BlockHitResult hit = visible(pos);
            if (hit == null) continue;
            best = distance;
            result = hit;
        }
        return result;
    }

    private boolean eligible(BlockPos pos) {
        int y = mc.player.getBlockY();
        if (mode.get().equals("平面") && pos.getY() != y || flatten.get() && pos.getY() > y
                || level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > range.get() * range.get()) return false;
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !state.hasBlockEntity() && state.getDestroySpeed(level, pos) >= 0
                && (targetBlock == null || state.is(targetBlock)) && level.mayInteract(mc.player, pos);
    }

    private BlockHitResult visible(BlockPos pos) {
        Vec3 eye = mc.player.getEyePosition();
        double reach = mc.player.blockInteractionRange();
        BlockHitResult hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(pos), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK && pos.equals(hit.getBlockPos())
                && eye.distanceToSqr(hit.getLocation()) <= reach * reach ? hit : null;
    }

    private void clearTarget() {
        BlockAutomation.release(mc, this);
        target = null;
        breaking = null;
        elapsed = 0;
    }

    @Override
    public void onDisable() {
        clearTarget();
        level = null;
        targetBlock = null;
    }
}
