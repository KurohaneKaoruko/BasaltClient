package mc.basalt.client.system.modules.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only plot selection and final interaction checks, shared by all account types. */
final class AIFarmWorld {
    private static final Map<String, String> SEEDS = Map.of("minecraft:wheat", "minecraft:wheat_seeds",
            "minecraft:carrots", "minecraft:carrot", "minecraft:potatoes", "minecraft:potato", "minecraft:beetroots", "minecraft:beetroot_seeds");
    private static final double REACH = 3.5;
    private AIFarmWorld() { }

    private static String seed(BlockState state) {
        return SEEDS.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }
    private static String item(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
    private static Map<String, Integer> hotbar(Player player) {
        Map<String, Integer> slots = new LinkedHashMap<>();
        for (int i = -1; i < 9; i++) {
            int slot = i < 0 ? player.getInventory().selected : i;
            String id = item(player.getInventory().getItem(slot));
            if (SEEDS.containsValue(id)) slots.putIfAbsent(id, slot);
        }
        return slots;
    }
    private static boolean plot(Level level, BlockPos pos) {
        return AIScriptWorld.loaded(level, pos) && AIScriptWorld.loaded(level, pos.below())
                && level.getBlockState(pos.below()).is(Blocks.FARMLAND);
    }
    private static boolean mature(BlockState state, String expected) {
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state) && expected.equals(seed(state));
    }
    private static String chooseSeed(Level level, BlockPos pos, Map<String, Integer> slots) {
        // Prefer a neighbouring crop when filling gaps. Leave a mixed or unsupplied row unchanged.
        String adjacent = null;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos other = pos.relative(direction);
            if (!AIScriptWorld.loaded(level, other)) return null;
            String id = seed(level.getBlockState(other));
            if (id == null) continue;
            if (adjacent != null && !adjacent.equals(id)) return null;
            adjacent = id;
        }
        return adjacent == null ? slots.keySet().iterator().next() : adjacent;
    }
    private static Vec3 aim(BlockPos pos, boolean harvest) {
        return Vec3.atBottomCenterOf(pos).add(0, harvest ? 0.35 : -0.1, 0);
    }
    private static boolean matches(BlockHitResult hit, BlockPos pos, boolean harvest) {
        return hit.getType() == HitResult.Type.BLOCK && (harvest ? hit.getBlockPos().equals(pos)
                : hit.getBlockPos().equals(pos.below()) && hit.getDirection() == Direction.UP);
    }
    private static boolean reachable(Level level, Player player, Vec3 eye, BlockPos pos, boolean harvest) {
        Vec3 soil = aim(pos, false);
        if (eye.distanceToSqr(soil) > REACH * REACH || !AIScriptWorld.rayLoaded(level, eye, soil)) return false;
        if (harvest && !matches(level.clip(new ClipContext(eye, aim(pos, true), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY, player)), pos, true)) return false;
        // Preview the second ray with only this crop removed. No changes to the world.
        var context = new ClipContext(eye, soil, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player) {
            @Override public VoxelShape getBlockShape(BlockState state, BlockGetter world, BlockPos at) {
                return harvest && at.equals(pos) ? Shapes.empty() : super.getBlockShape(state, world, at);
            }
        };
        return matches(level.clip(context), pos, false);
    }
    private static BlockHitResult crosshair(Level level, Player player, BlockPos pos, boolean harvest) {
        Vec3 eye = player.getEyePosition(), end = eye.add(player.getLookAngle().scale(REACH));
        if (!AIScriptWorld.rayLoaded(level, eye, end)) return null;
        var hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        return matches(hit, pos, harvest) ? hit : null;
    }
    static BlockHitResult checkedHit(Level level, Player player, AIScriptTask.Config config, Vec3 origin,
                                     AIControlService.PlannedAction action) {
        BlockPos pos = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        boolean harvest = action.type().equals("script_harvest");
        if (config == null || !config.farm() || !config.allowsSpecial(action.type()) || !player.mayBuild()
                || !AIScriptWorld.within(config, origin, config.radius(), Vec3.atCenterOf(pos)) || !plot(level, pos)
                || !SEEDS.containsValue(action.itemId()) || !action.itemId().equals(item(player.getMainHandItem()))) return null;
        BlockState state = level.getBlockState(pos);
        if (harvest ? !mature(state, action.itemId()) || player.getInventory().getFreeSlot() < 0 : !state.isAir()) return null;
        if (config.sow() && !action.itemId().equals(chooseSeed(level, pos, hotbar(player)))) return null;
        if (!reachable(level, player, player.getEyePosition(), pos, harvest)) return null;
        return crosshair(level, player, pos, harvest);
    }

    static AIScriptTask.Sample observe(Level level, Player player, AIScriptTask.Request request) {
        var phase = request.farmPhase();
        var target = request.target();
        if (phase == null) return AIScriptTask.Sample.blocked("农田阶段缺失。");
        if (target == null) return find(level, player, request);
        BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
        if (!target.farm() || !AIScriptWorld.inside(request, target.center()) || !plot(level, pos))
            return AIScriptTask.Sample.blocked("原耕地已变化、越界或卸载。");
        String id = target.identity().substring("farm:".length());
        BlockState state = level.getBlockState(pos);
        if (phase == AIFarmTask.Phase.VERIFY_HARVEST || phase == AIFarmTask.Phase.VERIFY_PLANT) {
            var evidence = AIScriptTask.State.MISSING;
            if (state.isAir()) evidence = AIScriptTask.State.AIR;
            else if (state.getBlock() instanceof CropBlock crop && !crop.isMaxAge(state) && id.equals(seed(state)))
                evidence = AIScriptTask.State.SEEDLING;
            return new AIScriptTask.Sample(evidence, target, null, 0, "");
        }
        boolean harvest = phase == AIFarmTask.Phase.HARVEST;
        if (harvest ? !mature(state, id) : !state.isAir()) return AIScriptTask.Sample.blocked("作物种类、成熟度或空地已变化。");
        Integer slot = hotbar(player).get(id);
        if (slot == null) return AIScriptTask.Sample.blocked("快捷栏中缺少对应种子，已停止。");
        var result = approach(level, player, request, pos, id, slot, harvest, new Search());
        return result == null ? AIScriptTask.Sample.blocked("没有可安全操作该耕地的站位。") : result;
    }

    private static final class Search { int routes = 8; }
    private static AIScriptTask.Sample find(Level level, Player player, AIScriptTask.Request request) {
        var slots = hotbar(player);
        if (slots.isEmpty()) return AIScriptTask.Sample.blocked("请先将小麦种子、胡萝卜、马铃薯或甜菜种子放入快捷栏。");
        boolean harvest = !request.config().sow();
        int radius = request.config().radius();
        BlockPos origin = BlockPos.containing(request.origin());
        var search = new Search();
        boolean missing = false, unreachable = false;
        // Short scan first for dense fields. Only a bounded shortlist can invoke A*.
        for (int pass = 0; pass < 2; pass++) {
            BlockPos center = pass == 0 ? player.blockPosition() : origin;
            int r = pass == 0 ? 4 : radius;
            var plots = new ArrayList<BlockPos>();
            for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r, -3, -r), center.offset(r, 3, r))) {
                if (!AIScriptWorld.inside(request, Vec3.atCenterOf(pos)) || !AIScriptWorld.loaded(level, pos)) continue;
                var state = level.getBlockState(pos);
                if (harvest ? !(state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) : !state.isAir()) continue;
                if (plot(level, pos)) plots.add(pos.immutable());
            }
            plots.sort(Comparator.comparingDouble(pos -> player.distanceToSqr(Vec3.atCenterOf(pos))));
            int candidates = 0;
            for (BlockPos pos : plots) {
                String id = harvest ? seed(level.getBlockState(pos)) : chooseSeed(level, pos, slots);
                if (id == null) continue;
                if (!slots.containsKey(id)) { missing = true; continue; }
                if (pass == 0 && !reachable(level, player, player.getEyePosition(), pos, harvest)) continue;
                if (++candidates > 48 || pass == 1 && search.routes <= 0) break;
                var result = approach(level, player, request, pos, id, slots.get(id), harvest, search);
                if (result != null) return result;
                unreachable = true;
            }
        }
        if (unreachable) return AIScriptTask.Sample.blocked("附近耕地没有可安全操作的站位或视线。");
        if (missing) return AIScriptTask.Sample.blocked("剩余地块没有匹配的快捷栏种子，已跳过。");
        return new AIScriptTask.Sample(AIScriptTask.State.EMPTY, null, null, 0, "");
    }
    private static AIScriptTask.Sample approach(Level level, Player player, AIScriptTask.Request request, BlockPos pos,
                                               String id, int slot, boolean harvest, Search search) {
        var target = new AIScriptTask.Target(pos.getX(), pos.getY(), pos.getZ(), 0, "farm:" + id);
        if (!reachable(level, player, player.getEyePosition(), pos, harvest)) {
            if (search.routes <= 0) return null;
            var stands = new ArrayList<BlockPos>();
            for (BlockPos stand : BlockPos.betweenClosed(pos.offset(-3, -1, -3), pos.offset(3, 1, 3))) {
                if (stand.equals(player.blockPosition()) || !AIScriptWorld.inside(request, Vec3.atBottomCenterOf(stand))
                        || !AIScriptWorld.loaded(level, stand.below()) || !AIScriptWorld.loaded(level, stand.above())) continue;
                var floor = level.getBlockState(stand.below());
                if (floor.is(Blocks.FARMLAND) || !floor.isCollisionShapeFullBlock(level, stand.below())
                        || !level.getBlockState(stand).getCollisionShape(level, stand).isEmpty()
                        || !level.getBlockState(stand.above()).getCollisionShape(level, stand.above()).isEmpty()) continue;
                if (reachable(level, player, Vec3.atBottomCenterOf(stand).add(0, player.getEyeHeight(), 0), pos, harvest))
                    stands.add(stand.immutable());
            }
            stands.sort(Comparator.comparingDouble(at -> player.distanceToSqr(Vec3.atBottomCenterOf(at))));
            for (var stand : stands) {
                if (search.routes-- <= 0) break;
                var path = AIScriptWorld.path(level, player, request, stand);
                if (path.size() < 2) continue;
                var step = path.get(Math.min(10, path.size() - 1));
                return AIScriptWorld.ready(target, AIScriptTask.action("navigate", 0, 0, 0, step.x(), step.y(), step.z(), 0, 0), 0);
            }
            return null;
        }
        if (player.getInventory().selected != slot)
            return AIScriptWorld.ready(target, AIScriptTask.action("select_hotbar", 0, 0, 0, 0, 0, 0, 0, slot), 0);
        if (crosshair(level, player, pos, harvest) == null)
            return AIScriptWorld.ready(target, AIScriptWorld.face(player, aim(pos, harvest)), 0);
        return AIScriptWorld.ready(target, AIScriptTask.action(harvest ? "script_harvest" : "script_replant", 1, 0, 0,
                pos.getX(), pos.getY(), pos.getZ(), 0, 0, id), 0);
    }
}
