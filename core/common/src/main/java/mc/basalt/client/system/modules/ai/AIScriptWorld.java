package mc.basalt.client.system.modules.ai;

import mc.basalt.client.system.modules.player.AutoMine;
import mc.basalt.client.utils.HotbarSelection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Read only; call exclusively on the owning server thread or the bound account's client context. */
final class AIScriptWorld {
    private static final TagKey<Block> FORGE_ORES = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("forge", "ores"));
    private AIScriptWorld() { }

    static String unsafe(Level level, Player player, Vec3 origin, double radius) {
        return unsafe(level, player, origin, radius, false, false, false);
    }

    static String unsafe(Level level, Player player, Vec3 origin, double radius, boolean allowFull, boolean ownStorage) {
        return unsafe(level, player, origin, radius, allowFull, ownStorage, false);
    }

    static String unsafe(Level level, Player player, Vec3 origin, double radius, boolean allowFull, boolean ownStorage, boolean defending) {
        if (level == null || player == null || !player.isAlive() || player.isSpectator() || player.isCreative() || !player.mayBuild()) return "角色不在可工作的生存状态。";
        if (origin == null || player.position().distanceToSqr(origin) > radius * radius) return "已达到固定任务的活动边界。";
        if (player.getHealth() < Math.max(8, player.getMaxHealth() * 0.5) || player.getFoodData().getFoodLevel() <= 6) return "生命或饥饿值过低；请先恢复。";
        if (player.isOnFire() || player.isInWater() || player.isInLava() || player.fallDistance > 3
                || player.getVehicle() != null || player.isFallFlying()) return "角色处于液体、着火、坠落或乘骑等不安全状态。";
        if (player.containerMenu != player.inventoryMenu && !ownStorage || !player.inventoryMenu.getCarried().isEmpty() || player.isUsingItem()) return "请先结束物品使用并关闭容器。";
        boolean room = false;
        for (int slot = 0; slot < 36; slot++) if (player.getInventory().getItem(slot).isEmpty()) { room = true; break; }
        if (!room && !allowFull) return "背包没有空槽；固定任务已停止，不会丢弃或搬动物品。";
        BlockPos feet = player.blockPosition();
        if (!loaded(level, feet) || hazard(level.getBlockState(feet)) || hazard(level.getBlockState(feet.below()))) return "脚下或当前位置不安全。";
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos next = feet.relative(direction);
            if (!loaded(level, next) || hazard(level.getBlockState(next))) return "附近存在危险方块或未加载地形。";
        }
        if (defending) return AIDefendWorld.danger(level, player);
        if (!level.getEntities(player, player.getBoundingBox().inflate(6), entity -> entity instanceof Enemy && entity.isAlive()).isEmpty()) return "附近存在敌对生物；请先处理危险。";
        return "";
    }

    static AIScriptTask.Sample observe(Level level, Player player, boolean survival, AIScriptTask.Request request) {
        if (!survival) return AIScriptTask.Sample.blocked("固定任务只允许生存模式。");
        boolean canFinishPlanting = request.config().farm() && request.target() != null
                && request.farmPhase() != AIFarmTask.Phase.HARVEST;
        String unsafe = unsafe(level, player, request.origin(), request.config().radius(),
                canFinishPlanting || request.config().defend() || request.config().sow(), false, request.config().defend());
        if (!unsafe.isEmpty()) return AIScriptTask.Sample.blocked(unsafe);
        if (request.config().survey()) return survey(level, player, request);
        if (request.config().defend()) return AIDefendWorld.observe(level, player, request);
        if (request.config().farm()) return AIFarmWorld.observe(level, player, request);
        int items = inventoryCount(player);
        AIScriptTask.Target target = request.target();
        if (request.config().watch() && target != null && "watch:home".equals(target.identity()))
            return watchHome(level, player, request, items);
        if (request.config().chopping() && request.drops() == null) return AITreeWorld.observe(level, player, request, items);
        if (target == null) {
            if (!request.config().harvestsBlocks() || request.drops() != null) target = findItem(level, player, request);
            else target = findOre(level, player, request);
            if (target == null && request.config().watch() && AISurveyTask.arrived(Vec3.atBottomCenterOf(BlockPos.containing(request.origin())).subtract(player.position())))
                return sample(AIScriptTask.State.HOME, null, null, items, "");
            if (target == null) return sample(AIScriptTask.State.EMPTY, null, null, items, "");
        }
        if (!inside(request, target.center())) return AIScriptTask.Sample.blocked("目标已移出任务范围。");
        return target.item() ? item(level, player, request, target, items) : ore(level, player, request, target, items);
    }

    private static AIScriptTask.Sample watchHome(Level level, Player player, AIScriptTask.Request request, int items) {
        BlockPos home = BlockPos.containing(request.origin());
        AIScriptTask.Target target = request.target();
        if (target.entityId() != 0 || target.x() != home.getX() || target.y() != home.getY() || target.z() != home.getZ())
            return AIScriptTask.Sample.blocked("无效的守候点。");
        if (AISurveyTask.arrived(Vec3.atBottomCenterOf(home).subtract(player.position())))
            return sample(AIScriptTask.State.HOME, target, null, items, "");
        if (!route(level, player, request, home)) return AIScriptTask.Sample.blocked("返回守候点的路线已不可用。");
        return ready(target, AIScriptTask.action("navigate", 0, 0, 0, target.x(), target.y(), target.z(), 0, 0), items);
    }

    private static AIScriptTask.Sample survey(Level level, Player player, AIScriptTask.Request request) {
        AISurveyTask.View view = request.survey();
        if (view == null || view.phase() == null) return AIScriptTask.Sample.blocked("巡查阶段缺失；安全停止。");
        BlockPos origin = BlockPos.containing(request.origin());
        boolean returning = view.phase() == AISurveyTask.Phase.RETURNING;
        if (view.waypoint() < 0 || view.waypoint() > request.config().limit()
                || !returning && view.waypoint() == request.config().limit()) return AIScriptTask.Sample.blocked("巡查点超出固定上限。");
        AIScriptTask.Target target = request.target();
        String identity = returning ? "survey:home" : "survey:" + view.waypoint();
        BlockPos desired = origin;
        if (!returning) {
            AISurveyTask.Offset offset = AISurveyTask.offset(request.config().radius(), request.config().limit(), view.waypoint());
            desired = origin.offset(offset.x(), 0, offset.z());
        }
        if (target != null && (target.entityId() != 0 || !identity.equals(target.identity()) || target.x() != desired.getX()
                || target.z() != desired.getZ() || Math.abs(target.y() - desired.getY()) > (returning ? 0 : 1)))
            return AIScriptTask.Sample.blocked("巡查目标与当前路线不匹配。");
        if (target == null) target = returning ? surveyTarget(desired, identity) : surveyWaypoint(level, player, request, desired, identity);
        if (target == null) return surveySample(null, null, AISurveyTask.Report.event("skipped"));
        BlockPos position = new BlockPos(target.x(), target.y(), target.z());
        if (!inside(request, Vec3.atBottomCenterOf(position)) || !loaded(level, position)) return AIScriptTask.Sample.blocked("巡查位置不在已加载的任务范围内。");
        Vec3 delta = Vec3.atBottomCenterOf(position).subtract(player.position());
        boolean arrived = AISurveyTask.arrived(delta);
        // Both executors normally reach the exact feet block; count only a fresh, nearby observation.
        if (arrived) {
            if (returning) return surveySample(target, null, AISurveyTask.Report.event("home"));
            if (view.phase() == AISurveyTask.Phase.INSPECTING) return surveySample(target, null, surveyReport(level, player, request));
            return surveySample(target, null, AISurveyTask.Report.event("arrived"));
        }
        if (view.phase() == AISurveyTask.Phase.INSPECTING) return AIScriptTask.Sample.blocked("角色已离开待确认的巡查点；安全停止。");
        if (!route(level, player, request, position)) return AIScriptTask.Sample.blocked(returning ? "没有可安全返回起点的路径；原地停止。" : "已选巡查路线不再安全可达；原地停止。");
        return surveySample(target, AIScriptTask.action("navigate", 0, 0, 0, target.x(), target.y(), target.z(), 0, 0), AISurveyTask.Report.event("moving"));
    }

    private static AIScriptTask.Target surveyWaypoint(Level level, Player player, AIScriptTask.Request request, BlockPos desired, String identity) {
        for (int dy : new int[] {0, -1, 1}) {
            BlockPos candidate = desired.offset(0, dy, 0);
            if (loaded(level, candidate) && route(level, player, request, candidate)) return surveyTarget(candidate, identity);
        }
        return null;
    }

    private static AISurveyTask.Report surveyReport(Level level, Player player, AIScriptTask.Request request) {
        List<String> ores = new ArrayList<>(), drops = new ArrayList<>();
        BlockPos feet = player.blockPosition();
        // A small local, line-of-sight scan; never inspects hidden terrain, loads chunks, or mines.
        for (BlockPos position : BlockPos.betweenClosed(feet.offset(-4, -2, -4), feet.offset(4, 2, 4))) {
            Vec3 center = Vec3.atCenterOf(position);
            if (!inside(request, center) || player.position().distanceToSqr(center) > 16 || !loaded(level, position)) continue;
            BlockState state = level.getBlockState(position);
            if (isOre(state) && visible(level, player, position)) {
                ores.add(position.getX() + "," + position.getY() + "," + position.getZ());
                if (ores.size() == 64) break;
            }
        }
        List<ItemEntity> nearby = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(4), item -> item.isAlive()
                && !item.getItem().isEmpty() && inside(request, item.position()) && item.distanceToSqr(player) <= 16);
        nearby.sort(Comparator.comparingInt(Entity::getId));
        for (ItemEntity item : nearby) {
            if (!rayLoaded(level, player.getEyePosition(), item.position()) || !player.hasLineOfSight(item)) continue;
            drops.add(item.getUUID().toString());
            if (drops.size() == 64) break;
        }
        return new AISurveyTask.Report("surveyed", ores, drops);
    }

    private static AIScriptTask.Target surveyTarget(BlockPos position, String identity) {
        return new AIScriptTask.Target(position.getX(), position.getY(), position.getZ(), 0, identity);
    }
    private static AIScriptTask.Sample surveySample(AIScriptTask.Target target, AIControlService.PlannedAction action, AISurveyTask.Report report) {
        return new AIScriptTask.Sample(AIScriptTask.State.READY, target, action, 0, "", null, report);
    }

    private static AIScriptTask.Target findOre(Level level, Player player, AIScriptTask.Request request) {
        int radius = request.config().radius();
        BlockPos origin = BlockPos.containing(request.origin());
        List<BlockPos> candidates = new ArrayList<>();
        // Fixed bounds, no chunk loading, no underground flood fill or access to ore/xray caches.
        for (BlockPos position : BlockPos.betweenClosed(origin.offset(-radius, -3, -radius), origin.offset(radius, 3, radius))) {
            if (!loaded(level, position) || !inside(request, Vec3.atCenterOf(position))) continue;
            BlockState state = level.getBlockState(position);
            if (!isOre(state) || !safeOre(level, player, position) || !visible(level, player, position)) continue;
            candidates.add(position.immutable());
        }
        candidates.sort(Comparator.comparingDouble((BlockPos pos) -> player.distanceToSqr(Vec3.atCenterOf(pos)))
                .thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ));
        for (BlockPos position : candidates.subList(0, Math.min(16, candidates.size()))) {
            if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(position)) <= 3.5 * 3.5 || stand(level, player, request, position) != null) {
                return new AIScriptTask.Target(position.getX(), position.getY(), position.getZ(), 0, BuiltInRegistries.BLOCK.getKey(level.getBlockState(position).getBlock()).toString());
            }
        }
        return null;
    }

    private static AIScriptTask.Sample ore(Level level, Player player, AIScriptTask.Request request, AIScriptTask.Target target, int items) {
        BlockPos position = new BlockPos(target.x(), target.y(), target.z());
        if (!loaded(level, position)) return AIScriptTask.Sample.blocked("采矿位置已卸载。");
        BlockState state = level.getBlockState(position);
        if (state.isAir()) return sample(AIScriptTask.State.AIR, target, null, items, "");
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(target.identity()) || !isOre(state)
                || !safeOre(level, player, position) || !visible(level, player, position)) return AIScriptTask.Sample.blocked("矿石目标已变化、被遮挡或邻格不安全。");
        int slot = tool(player, state);
        if (slot < 0) return AIScriptTask.Sample.blocked("快捷栏没有适合采集且剩余耐久大于 5 的工具。");
        if (player.getEyePosition().distanceToSqr(target.center()) > 3.5 * 3.5) {
            BlockPos stand = stand(level, player, request, position);
            if (stand == null) return AIScriptTask.Sample.blocked("没有可供接近矿石的安全路径。");
            return ready(target, AIScriptTask.action("navigate", 0, 0, 0, stand.getX(), stand.getY(), stand.getZ(), 0, 0), items);
        }
        if (player.getInventory().selected != slot) return ready(target, AIScriptTask.action("select_hotbar", 0, 0, 0, 0, 0, 0, 0, slot), items);
        Vec3 delta = target.center().subtract(player.getEyePosition());
        double yaw = wrap(Math.toDegrees(Math.atan2(-delta.x, delta.z)) - player.getYRot());
        double pitch = -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.horizontalDistanceSqr()))) - player.getXRot();
        if (Math.abs(yaw) > 0.2 || Math.abs(pitch) > 0.2) return ready(target, AIScriptTask.action("look", 0, yaw, pitch, 0, 0, 0, 0, 0), items);
        return ready(target, AIScriptTask.action("mine", 160, 0, 0, target.x(), target.y(), target.z(), 0, 0), items);
    }

    private static AIScriptTask.Target findItem(Level level, Player player, AIScriptTask.Request request) {
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(12, 3, 12),
                item -> item.isAlive() && !item.hasPickUpDelay() && !item.getItem().isEmpty() && inside(request, item.position())
                        && item.distanceTo(player) <= 12 && (request.drops() == null || (request.config().chopping()
                        ? item.position().subtract(request.drops()).horizontalDistanceSqr() : item.position().distanceToSqr(request.drops())) <= 16));
        items.sort(Comparator.comparingDouble((ItemEntity item) -> item.distanceToSqr(player)).thenComparingInt(Entity::getId));
        for (ItemEntity item : items.subList(0, Math.min(16, items.size()))) {
            if (rayLoaded(level, player.getEyePosition(), item.position()) && player.hasLineOfSight(item) && route(level, player, request, item.blockPosition())) return new AIScriptTask.Target(item.getBlockX(), item.getBlockY(), item.getBlockZ(), item.getId(), item.getUUID().toString());
        }
        return null;
    }

    private static AIScriptTask.Sample item(Level level, Player player, AIScriptTask.Request request, AIScriptTask.Target target, int items) {
        Entity found = level.getEntity(target.entityId());
        if (!(found instanceof ItemEntity item) || !item.isAlive() || item.getItem().isEmpty()) return sample(AIScriptTask.State.MISSING, target, null, items, "");
        if (!item.getUUID().toString().equals(target.identity()) || !inside(request, item.position()) || item.hasPickUpDelay()
                || !rayLoaded(level, player.getEyePosition(), item.position()) || !player.hasLineOfSight(item) || item.distanceTo(player) > 12
                || !route(level, player, request, item.blockPosition())) return AIScriptTask.Sample.blocked("掉落物已变化或不再安全可达。");
        // Navigate first: the local collect executor deliberately never walks blindly around obstacles.
        if (item.distanceTo(player) > 2) return ready(target, AIScriptTask.action("navigate", 0, 0, 0, item.getBlockX(), item.getBlockY(), item.getBlockZ(), 0, 0), items);
        return ready(target, AIScriptTask.action("collect", 0, 0, 0, 0, 0, 0, item.getId(), 0, target.identity()), items);
    }

    static boolean canBreak(Level level, Player player, AIScriptTask.Config config, Vec3 origin,
                            AIControlService.PlannedAction action, BlockPos pos) {
        if (config.chopping()) return AITreeWorld.canChop(level, player, config, origin, action, pos);
        if (!config.mining() || !loaded(level, pos) || !usableTool(player.getMainHandItem(), level.getBlockState(pos))) return false;
        return config.expedition() ? AIMiningWorld.safeToMine(level, player, config, pos)
                : isOre(level.getBlockState(pos)) && safeOre(level, player, pos);
    }

    static boolean safeOre(Level level, Player player, BlockPos position) {
        if (!loaded(level, position) || position.getY() < player.getBlockY() || position.getY() > player.getBlockY() + 2
                || position.getX() == player.getBlockX() && position.getZ() == player.getBlockZ()) return false;
        BlockState state = level.getBlockState(position);
        if (state.isAir() || state.hasBlockEntity() || hazard(state) || state.getDestroySpeed(level, position) < 0) return false;
        for (Direction direction : Direction.values()) {
            BlockPos adjacent = position.relative(direction);
            if (!loaded(level, adjacent) || hazard(level.getBlockState(adjacent))) return false;
        }
        return true;
    }

    static boolean usableTool(ItemStack stack, BlockState state) {
        return HotbarSelection.canHarvest(stack, state) && (!stack.isDamageableItem() || stack.getMaxDamage() - stack.getDamageValue() > 5);
    }
    private static int tool(Player player, BlockState state) {
        int best = -1; double speed = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (usableTool(stack, state) && stack.getDestroySpeed(state) > speed) { best = slot; speed = stack.getDestroySpeed(state); }
        }
        return best;
    }
    static boolean isOre(BlockState state) { return AutoMine.isOre(state) || state.is(FORGE_ORES); }
    private static boolean visible(Level level, Player player, BlockPos target) {
        if (!rayLoaded(level, player.getEyePosition(), Vec3.atCenterOf(target))) return false;
        BlockHitResult hit = level.clip(new ClipContext(player.getEyePosition(), Vec3.atCenterOf(target), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target);
    }
    static boolean rayLoaded(Level level, Vec3 from, Vec3 to) {
        BlockPos start = BlockPos.containing(from), end = BlockPos.containing(to);
        if (!loaded(level, start) || !loaded(level, end)) return false;
        // Cover the whole chunk rectangle, including a ray that just grazes a chunk corner.
        for (int x = Math.min(start.getX(), end.getX()) >> 4; x <= (Math.max(start.getX(), end.getX()) >> 4); x++) {
            for (int z = Math.min(start.getZ(), end.getZ()) >> 4; z <= (Math.max(start.getZ(), end.getZ()) >> 4); z++) {
                if (!level.hasChunkAt(new BlockPos(x << 4, start.getY(), z << 4))) return false;
            }
        }
        return true;
    }
    private static BlockPos stand(Level level, Player player, AIScriptTask.Request request, BlockPos target) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos next = target.relative(direction);
            for (int offset : new int[] {0, -1, 1}) if (route(level, player, request, next.offset(0, offset, 0))) return next.offset(0, offset, 0);
        }
        return null;
    }
    private static boolean route(Level level, Player player, AIScriptTask.Request request, BlockPos target) {
        return !path(level, player, request, target).isEmpty();
    }
    static List<AIControlPathfinder.Node> path(Level level, Player player, AIScriptTask.Request request, BlockPos target) {
        if (!inside(request, Vec3.atBottomCenterOf(target))) return List.of();
        BlockPos origin = BlockPos.containing(request.origin()), from = player.blockPosition(); int radius = request.config().radius();
        var bounds = new AIControlPathfinder.Bounds(origin.getX() - radius, origin.getY() - 4, origin.getZ() - radius,
                origin.getX() + radius, origin.getY() + 5, origin.getZ() + radius);
        return AIControlPathfinder.findPath(node(from), node(target), bounds, 512,
                (x, y, z) -> cell(level, request.config(), request.origin(), new BlockPos(x, y, z))).nodes();
    }
    static AIControlPathfinder.Cell cell(Level level, AIScriptTask.Config config, Vec3 origin, BlockPos position) {
        if (!within(config, origin, config.radius(), Vec3.atBottomCenterOf(position)) || !loaded(level, position)) return AIControlPathfinder.Cell.BLOCKED;
        BlockState state = level.getBlockState(position);
        if (hazard(state) || state.hasBlockEntity()) return AIControlPathfinder.Cell.BLOCKED;
        if (state.getCollisionShape(level, position).isEmpty()) return AIControlPathfinder.Cell.OPEN;
        return state.isCollisionShapeFullBlock(level, position) ? AIControlPathfinder.Cell.SUPPORT : AIControlPathfinder.Cell.BLOCKED;
    }
    private static AIControlPathfinder.Node node(BlockPos position) { return new AIControlPathfinder.Node(position.getX(), position.getY(), position.getZ()); }
    static boolean inside(AIScriptTask.Request request, Vec3 position) { return request.origin() != null && position.distanceToSqr(request.origin()) <= request.config().radius() * request.config().radius(); }
    static boolean loaded(Level level, BlockPos position) { return !level.isOutsideBuildHeight(position) && level.hasChunkAt(position) && level.getWorldBorder().isWithinBounds(position); }
    static boolean hazard(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        return !state.getFluidState().isEmpty() || state.getBlock() instanceof FallingBlock || state.getBlock() instanceof TntBlock
                || id.contains("fire") || id.contains("cactus") || id.contains("magma") || id.contains("berry_bush")
                || id.contains("wither_rose") || id.contains("powder_snow") || id.contains("portal");
    }
    private static int inventoryCount(Player player) { int count = 0; for (int slot = 0; slot < 36; slot++) count += player.getInventory().getItem(slot).getCount(); return count; }
    static AIControlService.PlannedAction face(Player player, Vec3 point) {
        Vec3 delta = point.subtract(player.getEyePosition());
        double yaw = wrap(Math.toDegrees(Math.atan2(-delta.x, delta.z)) - player.getYRot());
        double pitch = Math.max(-89, Math.min(89, -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.horizontalDistanceSqr()))))) - player.getXRot();
        return AIScriptTask.action("look", 0, yaw, pitch, 0, 0, 0, 0, 0);
    }
    static boolean within(AIScriptTask.Config config, Vec3 origin, double radius, Vec3 at) {
        if (config != null && config.expedition()) return config.settings().inside(at, config.radius());
        double limit = config == null ? radius : Math.min(radius, config.radius());
        return origin == null ? config == null : at.distanceToSqr(origin) <= limit * limit;
    }
    private static double wrap(double angle) { double value = angle % 360; return value > 180 ? value - 360 : value < -180 ? value + 360 : value; }
    private static AIScriptTask.Sample sample(AIScriptTask.State state, AIScriptTask.Target target, AIControlService.PlannedAction action, int items, String message) { return new AIScriptTask.Sample(state, target, action, items, message); }
    static AIScriptTask.Sample ready(AIScriptTask.Target target, AIControlService.PlannedAction action, int items) { return sample(AIScriptTask.State.READY, target, action, items, ""); }
}
