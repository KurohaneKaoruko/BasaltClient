package mc.basalt.addons.tfc.station;

import mc.basalt.client.system.modules.ai.AIScriptTask;
import net.dries007.tfc.common.blockentities.QuernBlockEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

final class QuernTask extends StationTask<QuernBlockEntity> {
    private enum Phase { LOAD, LOADING, START, GRINDING, TAKE, TAKING, VERIFY }
    private Phase phase = Phase.LOAD;
    private ItemStack material, product;
    private int remaining, beforePickup;
    QuernTask(AIScriptTask.Config config) { super(config, QuernBlockEntity.class); }

    @Override Progress work(ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode, QuernBlockEntity mill, BlockHitResult hit) {
        if (mill.isConnectedToNetwork()) return stop("该磨已连接动力网络，不能手动控制。");
        ItemStack input = StationAccess.slot(mill, QuernBlockEntity.SLOT_INPUT);
        ItemStack output = StationAccess.slot(mill, QuernBlockEntity.SLOT_OUTPUT);
        if (phase == Phase.LOAD) {
            if (!mill.hasHandstone() || mill.isGrinding() || !output.isEmpty()) return stop("请先装好磨石，取走已有产物，等待手磨闲置。");
            material = (input.isEmpty() ? player.getMainHandItem() : input).copy();
            if (material.isEmpty()) return stop("请手持原料或先将原料放入手磨。");
            product = StationAccess.grind(level, material);
            if (product.isEmpty() || product.getCount() > product.getMaxStackSize()) return stop("找不到当前可用的研磨配方或产量超限。");
            remaining = material.getCount();
            if (input.isEmpty()) {
                if (remaining > config.limit()) return stop("手持原料多于上限，请先分组或手动预装原料。");
                if (!mill.isItemValid(QuernBlockEntity.SLOT_INPUT, material) || player.getInventory().getFreeSlot() < 0) return stop("手磨不接受该原料或背包已满。");
                if (handle(local(hit))) return aim(level, player, mill, true);
                if (!use(player, mode, hit)) return stop("手磨未接受原料。");
                phase = Phase.LOADING;
                return active("装料", "等待手磨确认原料和数量。");
            }
            phase = Phase.START;
        }
        if (!input.isEmpty() && !input.is(material.getItem()) || !output.isEmpty() && !output.is(product.getItem()))
            return stop("手磨中的原料或产物已被替换。");
        if (phase == Phase.LOADING) {
            ItemStack held = player.getMainHandItem();
            if (!held.isEmpty() && (!held.is(material.getItem()) || held.getCount() != remaining)
                    || !input.isEmpty() && input.getCount() != remaining) return stop("手磨装入数量与预期不符。");
            if (input.isEmpty() || !held.isEmpty()) return waitFor("装料", "等待手磨和快捷栏同步。", 18);
            phase = Phase.START;
            return active("核对装料", "重新检查原料数量和磨石状态。");
        }
        if (phase == Phase.START) {
            if (!mill.hasHandstone() || mill.isGrinding() || !output.isEmpty() || input.getCount() != remaining)
                return stop("磨石耗尽或手磨被其他操作占用。");
            ItemStack result = StationAccess.grind(level, input);
            if (!result.is(product.getItem()) || result.getCount() != product.getCount()) return stop("研磨配方或实际产量已变化。");
            if (player.getInventory().getFreeSlot() < 0) return stop("请先腾出背包空间。");
            if (!player.getMainHandItem().isEmpty()) {
                for (int slot = 0; slot < 9; slot++) if (player.getInventory().getItem(slot).isEmpty()) {
                    player.getInventory().selected = slot;
                    return active("准备空手", "切换至空快捷栏格。");
                }
                return stop("转动手磨需要一个空快捷栏格。");
            }
            if (!stone(local(hit))) return aim(level, player, mill, true);
            if (!use(player, mode, hit)) return stop("手磨未能启动，请检查配方和磨石。");
            phase = Phase.GRINDING;
            return active("研磨", "等待手磨完成本次加工。");
        }
        if (phase == Phase.GRINDING) {
            var state = StationPolicy.ground(remaining, input.getCount(), product.getCount(), output.getCount(), mill.isGrinding());
            if (state == StationPolicy.Result.CHANGED) return stop("手磨数量变化异常，已停止。");
            if (state == StationPolicy.Result.WAIT) return waitFor("研磨", "等待原料减少和产物出现。", 60);
            remaining--;
            phase = Phase.TAKE;
        }
        if (mill.isGrinding() || input.getCount() != remaining) return stop("取料时手磨状态已变化。");
        if (phase == Phase.TAKE) {
            if (output.getCount() != product.getCount() || !player.getMainHandItem().isEmpty() || player.getInventory().getFreeSlot() < 0)
                return stop("取料前产物、手持物或背包空间已变化。");
            if (!base(local(hit))) return aim(level, player, mill, false);
            beforePickup = inventoryCount(player);
            if (!use(player, mode, hit)) return stop("未能从磨座取出产物。");
            phase = Phase.TAKING;
            return active("取料", "等待产物进入背包。");
        }
        if (!output.isEmpty() || inventoryCount(player) - beforePickup != product.getCount()) {
            if (phase == Phase.VERIFY) return stop("取料结果已回滚或发生变化，未重复取料。");
            return waitFor("取料", "等待背包和磨座同步。", 18);
        }
        // A normal useItemOn also predicts inventory changes on the local client.
        if (phase == Phase.TAKING) {
            phase = Phase.VERIFY;
            return active("复核产物", "确认磨座已清空且背包新增数量稳定。");
        }
        count++;
        if (count >= config.limit() || remaining == 0) return done("已研磨并取回 " + count + " 份产物。");
        phase = Phase.START;
        return active("准备研磨", "已确认取回产物，剩余原料 " + remaining + " 件。");
    }
    private int inventoryCount(LocalPlayer player) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(product.getItem())) total += stack.getCount();
        }
        return total;
    }
    private static Vec3 local(BlockHitResult hit) { return hit.getLocation().subtract(Vec3.atLowerCornerOf(hit.getBlockPos())); }
    private static boolean handle(Vec3 p) { return p.y >= 0.84 && p.x > 0.25 && p.x < 0.36 && p.z > 0.25 && p.z < 0.36; }
    private static boolean stone(Vec3 p) { return StationPolicy.stone(p.x, p.y, p.z) && !handle(p); }
    private static boolean base(Vec3 p) { return p.y < 0.60 || p.y < 0.64 && (p.x < 0.16 || p.x > 0.84 || p.z < 0.16 || p.z > 0.84); }
    private Progress aim(ClientLevel level, LocalPlayer player, QuernBlockEntity mill, boolean top) {
        double[] offsets = top ? new double[]{0.70, 0.50, 0.30} : new double[]{0.06, 0.94, 0.50};
        for (double x : offsets) for (double z : offsets) {
            Vec3 point = Vec3.atLowerCornerOf(mill.getBlockPos()).add(x, top ? 0.83 : 0.56, z);
            Vec3 delta = point.subtract(player.getEyePosition());
            var hit = ray(level, player, player.getEyePosition().add(delta.normalize().scale(4.5)));
            if (hit == null || !hit.getBlockPos().equals(mill.getBlockPos()) || !(top ? stone(local(hit)) : base(local(hit)))) continue;
            player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
            player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.horizontalDistanceSqr()))));
            return waitFor("瞄准", top ? "对准磨石。" : "对准磨座。", 64);
        }
        return stop("当前位置看不到磨石或磨座，请换一个站位。");
    }
}
