package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mc.basalt.client.utils.AddonOres;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Live expedition observations. Always runs in the AI player's own world/thread, never loads chunks. */
final class AIMiningWorld {
    private AIMiningWorld() { }

    static JsonArray catalog() {
        JsonArray entries = new JsonArray();
        // Large modpacks can exhaust the UI budget before the addon's ores are registered in iteration order.
        for (boolean addon : new boolean[]{true, false}) {
            for (var block : BuiltInRegistries.BLOCK) {
                if (entries.size() >= 4096) return entries;
                if (AddonOres.contains(block) != addon || !selectable(block.defaultBlockState())) continue;
                JsonObject item = new JsonObject();
                item.addProperty("id", BuiltInRegistries.BLOCK.getKey(block).toString());
                item.addProperty("name", block.getName().getString());
                entries.add(item);
            }
        }
        return entries;
    }

    static boolean selectable(BlockState state) {
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return !state.hasBlockEntity() && !AIScriptWorld.hazard(state)
                && (AIScriptWorld.isOre(state) || path.contains("_ore") || path.startsWith("ore/")
                || path.contains("/ore/") || path.endsWith("/ore"));
    }

    static AIScriptTask.Sample observe(Level level, Player player, boolean survival, AIScriptTask.Request request, AIMiningStorage storage) {
        if (request.mining() == null || !request.config().expedition()) return AIScriptTask.Sample.blocked("缺少搜矿状态。");
        String unsafe = unsafe(level, player, request.config(), storage);
        if (!survival || !unsafe.isEmpty()) return AIScriptTask.Sample.blocked(!survival ? "自动搜矿只支持生存模式。" : unsafe);
        var work = request.mining();
        if (work.phase() == AIMiningTask.Phase.VERIFYING) {
            var at = work.verify();
            if (at == null || !AIScriptWorld.loaded(level, pos(at))) return AIScriptTask.Sample.blocked("挖掘校验位置已卸载。");
            boolean air = level.getBlockState(pos(at)).isAir();
            return sample(player, air ? "broken" : "verifying", null, null, "");
        }
        return switch (work.phase()) {
            case PREPARING -> home(level, player, request, true);
            case RETURNING -> home(level, player, request, false);
            case RESUMING -> resume(level, player, request);
            case STORING -> store(level, player, request, storage);
            case COLLECTING -> collect(level, player, request);
            case SEARCHING -> search(level, player, request);
            default -> AIScriptTask.Sample.blocked("搜矿阶段无效。");
        };
    }

    static String unsafe(Level level, Player player, AIScriptTask.Config config, AIMiningStorage storage) {
        String problem = AIScriptWorld.unsafe(level, player, config.settings().base(), Double.MAX_VALUE, true,
                storage != null && storage.owns(player));
        if (!problem.isEmpty()) return problem;
        if (!level.dimension().location().toString().equals(config.settings().dimension())) return "基地维度与 AI 玩家不一致。";
        if (!config.settings().inside(player.position(), config.radius())) return "AI 玩家已到达搜矿区域或高度边界。";
        return "";
    }

    private static AIScriptTask.Sample search(Level level, Player player, AIScriptTask.Request request) {
        var target = request.target();
        if (target != null && target.identity().equals("explore")) {
            if (arrived(player, pos(target))) return sample(player, "explored", target, null, "");
            var action = approach(level, player, request, pos(target), true);
            if (action != null) return sample(player, "working", target, action, "");
            return sample(player, "explored", target, null, "此探索分支不可达。");
        }
        if (target != null && request.config().settings().ores().contains(target.identity())) {
            if (!AIScriptWorld.loaded(level, pos(target)) || !id(level.getBlockState(pos(target))).equals(target.identity()))
                return sample(player, "explored", target, null, "矿物已变化。");
            var action = ore(level, player, request, pos(target));
            if (action != null) return sample(player, "working", target, action, "");
            return AIScriptTask.Sample.blocked("目标矿物暂不可安全挖掘；请检查工具、邻格或路径。");
        }
        ArrayList<BlockPos> candidates = new ArrayList<>();
        BlockPos center = player.blockPosition();
        // A bounded local survey, including buried server-sent blocks; no generated-world oracle or xray cache.
        for (var cursor : BlockPos.betweenClosed(center.offset(-10, -8, -10), center.offset(10, 8, 10))) {
            if (!inside(level, request, cursor) || !request.config().settings().ores().contains(id(level.getBlockState(cursor)))) continue;
            if (safeToMine(level, player, request.config(), cursor)) candidates.add(cursor.immutable());
        }
        candidates.sort(Comparator.comparingDouble((BlockPos at) -> player.distanceToSqr(Vec3.atCenterOf(at)))
                .thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
        if (!candidates.isEmpty() && candidates.stream().noneMatch(at -> tool(player, level.getBlockState(at)) >= 0))
            return AIScriptTask.Sample.blocked("快捷栏没有适合目标矿物且耐久大于 5 的工具；请补充工具。");
        for (var at : candidates.subList(0, Math.min(8, candidates.size()))) {
            var action = ore(level, player, request, at);
            if (action != null) return sample(player, "working", target(at, id(level.getBlockState(at))), action, "");
        }
        return explore(level, player, request);
    }

    private static AIScriptTask.Sample explore(Level level, Player player, AIScriptTask.Request request) {
        BlockPos start = player.blockPosition();
        ArrayList<BlockPos> goals = new ArrayList<>();
        for (Direction direction : Direction.Plane.HORIZONTAL) for (int dy : new int[] {0, -3, 3}) {
            BlockPos goal = start.relative(direction, 5).offset(0, dy, 0);
            if (!inside(level, request, goal) || request.mining().explored().stream().anyMatch(old -> old.distSqr(goal) < 16)) continue;
            goals.add(goal);
        }
        goals.sort(Comparator.comparingDouble((BlockPos at) -> explorationScore(at, request)).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
        for (BlockPos goal : goals) {
            var action = approach(level, player, request, goal, true);
            if (action != null) return sample(player, "working", target(goal, "explore"), action, "");
        }
        return sample(player, "exploration_exhausted", null, null, "");
    }

    private static double explorationScore(BlockPos at, AIScriptTask.Request request) {
        double novelty = request.mining().explored().stream().mapToDouble(old -> old.distSqr(at)).min().orElse(1000);
        return -Math.min(1000, novelty) + Math.abs(at.getY() - request.config().settings().baseY()) * 0.2;
    }

    private static AIControlService.PlannedAction ore(Level level, Player player, AIScriptTask.Request request, BlockPos target) {
        if (!safeToMine(level, player, request.config(), target)) return null;
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(target)) <= 3.5 * 3.5 && visible(level, player, target))
            return miningAction(level, player, target, "mine");
        for (Direction direction : Direction.Plane.HORIZONTAL) for (int dy : new int[] {0, -1, 1}) {
            BlockPos stand = target.relative(direction).offset(0, dy, 0);
            var action = approach(level, player, request, stand, true);
            if (action != null) return action;
        }
        return null;
    }

    private static AIScriptTask.Sample home(Level level, Player player, AIScriptTask.Request request, boolean preparing) {
        BlockPos base = request.config().settings().baseBlock();
        if (arrived(player, base)) return sample(player, "at_base", null, null, "");
        var trail = request.mining().trail(); int index = request.mining().trailIndex();
        if (!preparing && index >= 0 && index < trail.size()) {
            BlockPos point = trail.get(index);
            if (arrived(player, point)) return sample(player, "return_step", null, null, "");
            var action = approach(level, player, request, point, false);
            if (action != null) return sample(player, "working", null, action, "");
            return AIScriptTask.Sample.blocked("原回程路线被阻挡或卸载；已停下，不会带满包强行挖路。");
        }
        var action = approach(level, player, request, base, false);
        return action == null ? AIScriptTask.Sample.blocked("没有通往基地的已加载安全路径；请让基地和 AI 起点保持可达。")
                : sample(player, "working", null, action, "");
    }

    private static AIScriptTask.Sample resume(Level level, Player player, AIScriptTask.Request request) {
        var trail = request.mining().trail(); int index = request.mining().trailIndex();
        if (index >= trail.size()) return sample(player, "resumed", null, null, "");
        BlockPos point = trail.get(index);
        if (arrived(player, point)) return sample(player, "resume_step", null, null, "");
        var action = approach(level, player, request, point, false);
        return action == null ? AIScriptTask.Sample.blocked("返回工作点的路线已改变；物资已留在基地。") : sample(player, "working", null, action, "");
    }

    private static AIScriptTask.Sample collect(Level level, Player player, AIScriptTask.Request request) {
        Vec3 around = request.drops();
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(8, 4, 8),
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && (around == null || item.position().distanceToSqr(around) <= 25));
        items.sort(Comparator.comparingDouble((ItemEntity item) -> item.distanceToSqr(player)).thenComparingInt(Entity::getId));
        boolean unreachableDrops = false;
        for (ItemEntity item : items.subList(0, Math.min(8, items.size()))) {
            if (!inside(level, request, item.blockPosition())) continue;
            unreachableDrops = true;
            if (item.hasPickUpDelay()) return sample(player, "working", null, AIScriptTask.action("wait", 5, 0, 0, 0, 0, 0, 0, 0), "等待掉落物可拾取。");
            var target = new AIScriptTask.Target(item.getBlockX(), item.getBlockY(), item.getBlockZ(), item.getId(), item.getUUID().toString());
            if (item.distanceTo(player) <= 1.5 && level.getBlockState(item.blockPosition()).getCollisionShape(level, item.blockPosition()).isEmpty()
                    && level.getBlockState(item.blockPosition().above()).getCollisionShape(level, item.blockPosition().above()).isEmpty())
                return sample(player, "working", target, AIScriptTask.action("collect", 0, 0, 0, 0, 0, 0, item.getId(), 0), "");
            var action = approach(level, player, request, item.blockPosition(), true);
            if (action != null) return sample(player, "working", target, action, "");
        }
        if (unreachableDrops) return AIScriptTask.Sample.blocked("仍有掉落物无法安全接近；已停止，不会误报已收齐。");
        return sample(player, "drops_done", null, null, "");
    }

    private static AIScriptTask.Sample store(Level level, Player player, AIScriptTask.Request request, AIMiningStorage storage) {
        if (AIMiningStorage.cargo(player) == 0) {
            if (storage.owns(player)) return sample(player, "working", request.target(), action("script_close", storage.position(), 0), "");
            return sample(player, "stored", null, null, "");
        }
        if (storage.owns(player)) {
            for (int slot = 0; slot < 36; slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (!stack.isEmpty() && !AIMiningStorage.supply(stack) && storage.room(player, stack))
                    return sample(player, "working", target(storage.position(), "storage"), action("script_deposit", storage.position(), slot), "");
            }
            return sample(player, "chest_full", target(storage.position(), "storage"), action("script_close", storage.position(), 0), "");
        }
        ArrayList<BlockPos> chests = new ArrayList<>();
        BlockPos base = request.config().settings().baseBlock(); int radius = request.config().settings().storageRadius();
        for (var at : BlockPos.betweenClosed(base.offset(-radius, -4, -radius), base.offset(radius, 4, radius))) {
            if (AIMiningStorage.chest(level, at, request.config().settings()) && !request.mining().rejectedChests().contains(at)) chests.add(at.immutable());
        }
        chests.sort(Comparator.comparingDouble((BlockPos at) -> player.distanceToSqr(Vec3.atCenterOf(at))).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
        for (BlockPos chest : chests.subList(0, Math.min(32, chests.size()))) {
            if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(chest)) <= 3.5 * 3.5 && visible(level, player, chest)) {
                var look = look(player, chest);
                return sample(player, "working", target(chest, "storage"), look == null ? action("script_open", chest, 0) : look, "");
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                var approach = approach(level, player, request, chest.relative(side), false);
                if (approach != null) return sample(player, "working", target(chest, "storage"), approach, "");
            }
        }
        return AIScriptTask.Sample.blocked("基地附近没有可达且有空间的箱子或木桶；背包已保留，请清理存储后重新启动。");
    }

    private static AIControlService.PlannedAction approach(Level level, Player player, AIScriptTask.Request request, BlockPos goal, boolean dig) {
        if (!inside(level, request, goal)) return null;
        BlockPos start = player.blockPosition();
        if (start.distManhattan(goal) > 40) return null;
        int minY = Math.max(request.config().settings().minY() - 1, Math.min(start.getY(), goal.getY()) - 3);
        int maxY = Math.min(request.config().settings().maxY() + 2, Math.max(start.getY(), goal.getY()) + 4);
        var bounds = new AIControlPathfinder.Bounds(Math.min(start.getX(), goal.getX()) - 3, minY, Math.min(start.getZ(), goal.getZ()) - 3,
                Math.max(start.getX(), goal.getX()) + 3, maxY, Math.max(start.getZ(), goal.getZ()) + 3);
        var path = AIMiningRoute.find(node(start), node(goal), bounds, 2048, dig,
                (x, y, z) -> cell(level, player, request, new BlockPos(x, y, z), dig));
        if (!path.reached() || path.nodes().size() < 2) return null;
        var next = path.nodes().get(1); BlockPos feet = new BlockPos(next.x(), next.y(), next.z());
        List<BlockPos> clear = new ArrayList<>();
        if (feet.getY() > start.getY()) clear.add(start.above(2));
        if (feet.getY() < start.getY()) clear.add(feet.above(2));
        clear.add(feet.above()); clear.add(feet);
        for (BlockPos at : clear) {
            if (level.getBlockState(at).getCollisionShape(level, at).isEmpty()) continue;
            if (!dig || !safeToMine(level, player, request.config(), at) || !visible(level, player, at)) return null;
            return miningAction(level, player, at, "script_dig");
        }
        return action("script_walk", feet, 0);
    }

    private static AIMiningRoute.Cell cell(Level level, Player player, AIScriptTask.Request request, BlockPos at, boolean dig) {
        if (!AIScriptWorld.loaded(level, at) || !horizontal(request, at)) return AIMiningRoute.Cell.BLOCKED;
        BlockState state = level.getBlockState(at);
        if (AIScriptWorld.hazard(state) || state.hasBlockEntity()) return AIMiningRoute.Cell.BLOCKED;
        if (state.getCollisionShape(level, at).isEmpty()) return AIMiningRoute.Cell.OPEN;
        if (!state.isFaceSturdy(level, at, Direction.UP)) return AIMiningRoute.Cell.BLOCKED;
        return dig && safeToMine(level, player, request.config(), at) && tool(player, state) >= 0 ? AIMiningRoute.Cell.DIG : AIMiningRoute.Cell.SOLID;
    }

    static boolean safeToMine(Level level, Player player, AIScriptTask.Config config, BlockPos at) {
        if (!config.expedition() || !AIScriptWorld.loaded(level, at) || !config.settings().inside(Vec3.atBottomCenterOf(at), config.radius())
                || at.getX() == player.getBlockX() && at.getZ() == player.getBlockZ() && at.getY() <= player.getBlockY()) return false;
        BlockState state = level.getBlockState(at);
        if (state.isAir() || state.hasBlockEntity() || AIScriptWorld.hazard(state) || state.getDestroySpeed(level, at) < 0 || !natural(state, config)) return false;
        for (Direction side : Direction.values()) {
            BlockPos next = at.relative(side);
            if (!AIScriptWorld.loaded(level, next) || AIScriptWorld.hazard(level.getBlockState(next))) return false;
        }
        return true;
    }

    private static boolean natural(BlockState state, AIScriptTask.Config config) {
        String id = id(state);
        if (selectable(state)) return config.settings().ores().contains(id);
        return state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.DIRT) || state.is(BlockTags.TERRACOTTA)
                || id.startsWith("tfc:rock/raw/") || id.startsWith("tfc:rock/hardened/");
    }
    private static int tool(Player player, BlockState state) {
        int slot = -1; float speed = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (AIScriptWorld.usableTool(stack, state) && stack.getDestroySpeed(state) > speed) { slot = i; speed = stack.getDestroySpeed(state); }
        }
        return slot;
    }
    private static AIControlService.PlannedAction miningAction(Level level, Player player, BlockPos at, String type) {
        int slot = tool(player, level.getBlockState(at));
        if (slot < 0) return null;
        if (player.getInventory().selected != slot) return AIScriptTask.action("select_hotbar", 0, 0, 0, 0, 0, 0, 0, slot);
        var look = look(player, at);
        return look == null ? new AIControlService.PlannedAction(type, 0, 0, 600, 0, 0, at.getX(), at.getY(), at.getZ(), 0, 0, 0, id(level.getBlockState(at)), "") : look;
    }
    private static AIControlService.PlannedAction look(Player player, BlockPos at) {
        Vec3 delta = Vec3.atCenterOf(at).subtract(player.getEyePosition());
        double yaw = ((Math.toDegrees(Math.atan2(-delta.x, delta.z)) - player.getYRot()) % 360 + 540) % 360 - 180;
        double pitch = -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.horizontalDistanceSqr()))) - player.getXRot();
        return Math.abs(yaw) <= 0.2 && Math.abs(pitch) <= 0.2 ? null : AIScriptTask.action("look", 0, yaw, pitch, 0, 0, 0, 0, 0);
    }
    private static boolean visible(Level level, Player player, BlockPos at) {
        if (!AIScriptWorld.rayLoaded(level, player.getEyePosition(), Vec3.atCenterOf(at))) return false;
        var hit = level.clip(new ClipContext(player.getEyePosition(), Vec3.atCenterOf(at), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(at);
    }
    private static boolean horizontal(AIScriptTask.Request request, BlockPos at) {
        Vec3 base = request.config().settings().base();
        double dx = at.getX() + .5 - base.x, dz = at.getZ() + .5 - base.z;
        return dx * dx + dz * dz <= request.config().radius() * request.config().radius();
    }
    private static boolean inside(Level level, AIScriptTask.Request request, BlockPos at) {
        return AIScriptWorld.loaded(level, at) && request.config().settings().inside(Vec3.atBottomCenterOf(at), request.config().radius());
    }
    private static boolean arrived(Player player, BlockPos at) {
        return player.position().subtract(Vec3.atBottomCenterOf(at)).horizontalDistanceSqr() < .36 && Math.abs(player.getY() - at.getY()) < .65;
    }
    private static AIScriptTask.Target target(BlockPos at, String id) { return new AIScriptTask.Target(at.getX(), at.getY(), at.getZ(), 0, id); }
    private static BlockPos pos(AIScriptTask.Target target) { return new BlockPos(target.x(), target.y(), target.z()); }
    private static AIControlPathfinder.Node node(BlockPos pos) { return new AIControlPathfinder.Node(pos.getX(), pos.getY(), pos.getZ()); }
    private static String id(BlockState state) { return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(); }
    private static AIControlService.PlannedAction action(String type, BlockPos at, int slot) {
        return AIScriptTask.action(type, 0, 0, 0, at.getX(), at.getY(), at.getZ(), 0, slot);
    }
    private static AIScriptTask.Sample sample(Player player, String event, AIScriptTask.Target target, AIControlService.PlannedAction action, String message) {
        int empty = 0, items = 0;
        for (int slot = 0; slot < 36; slot++) { var stack = player.getInventory().getItem(slot); if (stack.isEmpty()) empty++; items += stack.getCount(); }
        return new AIScriptTask.Sample(AIScriptTask.State.READY, target, action, items, message,
                new AIMiningTask.Report(event, player.position(), AIMiningStorage.cargo(player), empty <= 1));
    }
}
