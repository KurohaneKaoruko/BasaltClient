package mc.basalt.client.system.modules.ai;

import mc.basalt.client.utils.TreeHarvest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Bounded, read-only scan of the selected character's world. No foreground player or module state. */
final class AITreeWorld {
    private static final double REACH_SQUARED = 4.25 * 4.25;
    private AITreeWorld() { }

    static AIScriptTask.Sample observe(Level level, Player player, AIScriptTask.Request request, int items) {
        AIScriptTask.Target target = request.target();
        if (target != null) {
            BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
            if (!AIScriptWorld.inside(request, target.center()) || !AIScriptWorld.loaded(level, pos))
                return AIScriptTask.Sample.blocked("树干超出任务范围或已卸载。");
            if (level.getBlockState(pos).isAir()) return new AIScriptTask.Sample(AIScriptTask.State.AIR, target, null, items, "");
            if (!id(level.getBlockState(pos)).equals(target.identity()) || !safe(level, player, pos))
                return AIScriptTask.Sample.blocked("树干、树冠或周围环境已变化，已停止砍伐。");
            var next = approach(level, player, request, pos, items);
            return next == null ? AIScriptTask.Sample.blocked("已无法安全接近树干。") : next;
        }
        if (axe(player, null) < 0) return noAxe();
        int r = request.config().radius();
        BlockPos origin = BlockPos.containing(request.origin());
        List<BlockPos> trunks = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-r, -3, -r), origin.offset(r, 6, r))) {
            if (!AIScriptWorld.inside(request, Vec3.atCenterOf(pos)) || !AIScriptWorld.loaded(level, pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && upright(state) && !level.getBlockState(pos.below()).is(state.getBlock())) trunks.add(pos.immutable());
        }
        trunks.sort(Comparator.comparingDouble((BlockPos p) -> player.distanceToSqr(Vec3.atCenterOf(p)))
                .thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
        int paths = 0;
        for (BlockPos pos : trunks) {
            if (!safe(level, player, pos)) continue;
            var next = approach(level, player, request, pos, items);
            if (next != null) return next;
            if (++paths >= 8) break;
        }
        return new AIScriptTask.Sample(AIScriptTask.State.EMPTY, null, null, items, "");
    }

    private static AIScriptTask.Sample noAxe() {
        return AIScriptTask.Sample.blocked("请在该 AI 的快捷栏放入适合砍树且剩余耐久大于 5 的斧头。");
    }

    private static AIScriptTask.Sample approach(Level level, Player player, AIScriptTask.Request request, BlockPos pos, int items) {
        BlockState state = level.getBlockState(pos);
        int slot = axe(player, state);
        if (slot < 0) return noAxe();
        var target = new AIScriptTask.Target(pos.getX(), pos.getY(), pos.getZ(), 0, id(state));
        Vec3 aim = visiblePoint(level, player, pos);
        if (aim == null) return null;
        if (player.getEyePosition().distanceToSqr(target.center()) > REACH_SQUARED) {
            // Look for a stand at ground height even when the remaining trunk is overhead.
            List<BlockPos> stands = new ArrayList<>();
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos at = pos.relative(direction).offset(0, player.getBlockY() - pos.getY() + dy, 0);
                    Vec3 eye = Vec3.atBottomCenterOf(at).add(0, player.getEyeHeight(), 0);
                    if (eye.distanceToSqr(target.center()) <= REACH_SQUARED && !at.equals(player.blockPosition())
                            && AIScriptWorld.cell(level, request.config(), request.origin(), at.below()) == AIControlPathfinder.Cell.SUPPORT)
                        stands.add(at);
                }
            }
            stands.sort(Comparator.comparingDouble(at -> player.distanceToSqr(Vec3.atBottomCenterOf(at))));
            for (BlockPos at : stands) {
                if (!AIScriptWorld.path(level, player, request, at).isEmpty())
                    return AIScriptWorld.ready(target, AIScriptTask.action("navigate", 0, 0, 0, at.getX(), at.getY(), at.getZ(), 0, 0), items);
            }
            return null;
        }
        if (player.getInventory().selected != slot)
            return AIScriptWorld.ready(target, AIScriptTask.action("select_hotbar", 0, 0, 0, 0, 0, 0, 0, slot), items);
        var look = AIScriptWorld.face(player, aim);
        if (Math.abs(look.yawDelta()) > 0.2 || Math.abs(look.pitchDelta()) > 0.2) return AIScriptWorld.ready(target, look, items);
        return AIScriptWorld.ready(target, AIScriptTask.action("script_chop", 400, 0, 0, target.x(), target.y(), target.z(), 0, slot, target.identity()), items);
    }

    private static int axe(Player player, BlockState state) {
        int selected = player.getInventory().selected, best = -1;
        float speed = -1;
        for (int i = 0; i < 9; i++) {
            int slot = (selected + i) % 9;
            ItemStack stack = player.getInventory().getItem(slot);
            if (!TreeHarvest.usableAxe(stack, 5)) continue;
            if (state == null) return slot;
            if (AIScriptWorld.usableTool(stack, state) && stack.getDestroySpeed(state) > speed) {
                best = slot; speed = stack.getDestroySpeed(state);
            }
        }
        return best;
    }

    static boolean upright(BlockState state) {
        return TreeHarvest.isTrunk(state) && (!state.hasProperty(BlockStateProperties.AXIS)
                || state.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y);
    }

    private static String id(BlockState state) { return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(); }

    // Close to a trunk the log above can hide the block centre while the side is exposed.
    private static Vec3 visiblePoint(Level level, Player player, BlockPos pos) {
        Vec3 eye = player.getEyePosition(), center = Vec3.atCenterOf(pos);
        if (!AIScriptWorld.rayLoaded(level, eye, center)) return null;
        for (Direction side : Direction.values()) {
            Vec3 normal = Vec3.atLowerCornerOf(side.getNormal());
            if (eye.subtract(center).dot(normal) <= 0.5) continue;
            Vec3 point = center.add(normal.scale(0.48));
            var hit = level.clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
            if (hit.getType() == HitResult.Type.BLOCK && pos.equals(hit.getBlockPos())) return point;
        }
        return null;
    }

    private static boolean safe(Level level, Player player, BlockPos pos) {
        if (!AIScriptWorld.loaded(level, pos) || pos.equals(player.blockPosition().below()) || !level.mayInteract(player, pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (!upright(state) || state.getDestroySpeed(level, pos) < 0 || AIScriptWorld.hazard(state)) return false;
        for (Direction direction : Direction.values()) {
            BlockPos adjacent = pos.relative(direction);
            if (!AIScriptWorld.loaded(level, adjacent)) return false;
            BlockState neighbor = level.getBlockState(adjacent);
            if (neighbor.hasBlockEntity() || AIScriptWorld.hazard(neighbor)
                    || direction == Direction.DOWN && TreeHarvest.isTrunk(neighbor)) return false;
        }
        return TreeHarvest.hasCanopy(level, pos, state.getBlock());
    }

    static boolean canChop(Level level, Player player, AIScriptTask.Config config, Vec3 origin,
                           AIControlService.PlannedAction action, BlockPos pos) {
        return config.chopping() && action.type().equals("script_chop") && action.sourceSlot() == player.getInventory().selected
                && pos.equals(new BlockPos(action.targetX(), action.targetY(), action.targetZ()))
                && AIScriptWorld.within(config, origin, config.radius(), Vec3.atCenterOf(pos))
                && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= REACH_SQUARED
                && TreeHarvest.usableAxe(player.getMainHandItem(), 5) && safe(level, player, pos)
                && id(level.getBlockState(pos)).equals(action.itemId()) && player.hasCorrectToolForDrops(level.getBlockState(pos));
    }
}
