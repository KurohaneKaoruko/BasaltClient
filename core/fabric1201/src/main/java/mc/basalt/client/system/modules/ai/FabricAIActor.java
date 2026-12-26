package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mc.basalt.client.utils.ScaffoldPlacement;
import mc.basalt.client.system.modules.tweaks.FabricReach;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Uses only the selected account's connection, world, inventory and explicitly authorized input. */
public final class FabricAIActor implements AIActor {
    private static final java.util.List<FabricAIActor> LIVE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final AIClientInput foregroundInput = new AIClientInput();
    public interface Context {
        boolean ready();
        boolean foreground();
        LocalPlayer player();
        ClientLevel level();
        MultiPlayerGameMode gameMode();
        void run(Runnable action);
    }
    private final Context context;
    private final String name;
    private final UUID identity;
    private final double radius;
    private final Input input = new Input();
    private volatile Frame frame;
    private boolean closed, paused, mining, eating;
    private AIControlService.PlannedAction action;
    private CompletableFuture<String> pending;
    private Vec3 origin;
    private Object actionLevel;
    private int elapsed, budget, waypoint, ticks;
    private List<AIControlPathfinder.Node> route = List.of();
    private String finished;
    private volatile AIScriptTask.Config scriptConfig;
    private final AIMiningStorage storage = new AIMiningStorage();
    private AIStationScript.Run station;
    @Override public boolean supportsStations() { return true; }
    @Override public void station(AIStationScript.Run run) { station = run; }
    private boolean ownsMenu(LocalPlayer player) { return storage.owns(player) || station != null && station.owns(player); }

    public FabricAIActor(Context context, UUID identity, String name, double radius) {
        if (!Double.isFinite(radius) || radius < 4 || radius > 64) throw new IllegalArgumentException("账号 AI 活动半径必须在 4～64 格之间。");
        if (!context.ready()) throw new IllegalStateException("请选择已连接、就绪的账号。");
        this.context = context; this.identity = identity; this.name = name; this.radius = radius;
        AIAccounts.controlled(identity, true); context.run(this::publish); LIVE.add(this);
    }
    @Override public Frame frame() { return frame; }
    @Override public String name() { return name; }
    @Override public double radius() { return radius; }
    @Override public String message() { return !connected() ? "账号连接已关闭" : paused ? "账号 AI 已暂停" : context.foreground() ? "前台账号 · AI 已就绪" : "后台账号 · AI 已就绪"; }
    @Override public boolean connected() { return !closed && context.ready(); }
    @Override public boolean remoteAccount() { return !net.minecraft.client.Minecraft.getInstance().hasSingleplayerServer(); }
    @Override public boolean controlsForeground() { return connected() && context.foreground(); }
    @Override public boolean waitingForScreen() {
        var client = net.minecraft.client.Minecraft.getInstance();
        return controlsForeground() && client.screen != null && !(ownsMenu(context.player())
                && client.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen
                && screen.getMenu() == context.player().containerMenu);
    }
    @Override public void scriptSafety(AIScriptTask.Config config) {
        scriptConfig = config;
        if (config == null) {
            AIStationScript.Run old = station;
            station = null;
            if (context.ready()) context.run(() -> {
                if (old != null) old.release(context.player());
                if (storage.owns(context.player())) context.player().closeContainer();
                storage.clear();
            });
        }
    }
    @Override public CompletableFuture<AIScriptTask.Sample> observeScript(AIScriptTask.Request request) {
        CompletableFuture<AIScriptTask.Sample> result = new CompletableFuture<>();
        context.run(() -> {
            try {
                if (!connected() || paused) { result.complete(AIScriptTask.Sample.blocked("账号不可用或已暂停。")); return; }
                result.complete(request.config().expedition()
                        ? AIMiningWorld.observe(context.level(), context.player(), context.gameMode().getPlayerMode() == GameType.SURVIVAL, request, storage)
                        : AIScriptWorld.observe(context.level(), context.player(), context.gameMode().getPlayerMode() == GameType.SURVIVAL, request));
            } catch (RuntimeException failure) { result.completeExceptionally(failure); }
        });
        return result;
    }
    @Override public String targetDescription() { return "the explicitly selected Minecraft account " + name; }
    public Input input() { return input; }

    @Override public CompletableFuture<String> execute(AIControlService.PlannedAction next, Vec3 origin, int tickBudget) {
        CompletableFuture<String> result = new CompletableFuture<>();
        context.run(() -> {
            if (!connected() || paused) { result.complete("账号不可用或已暂停"); return; }
            if (next.type().startsWith("script_") && (scriptConfig == null || !scriptConfig.allowsSpecial(next.type()))) { result.complete("未授权的脚本专用动作"); return; }
            if (pending != null) { result.complete("账号仍在执行上一动作"); return; }
            this.action = next; this.origin = origin; this.actionLevel = context.level(); this.elapsed = 0;
            this.budget = Math.min(1200, Math.max(80, tickBudget)); this.pending = result;
        });
        if (!context.ready()) result.complete("账号已断开连接");
        return result;
    }

    /** Called once per background physics step while that account's context is bound. */
    public void beforeTick() {
        input.forwardImpulse = input.leftImpulse = 0; input.jumping = input.shiftKeyDown = false;
        if (closed || paused) { reset("已释放账号的 AI 动作"); return; }
        if (action == null) return;
        LocalPlayer player = context.player();
        if (scriptConfig != null) {
            if (scriptConfig.expedition() && action.type().equals("script_open")) storage.accept(context.level(), player, scriptConfig.settings());
            String unsafe = scriptConfig.expedition() ? AIMiningWorld.unsafe(context.level(), player, scriptConfig, storage)
                    : AIScriptWorld.unsafe(context.level(), player, origin, Math.min(radius, scriptConfig.radius()),
                            scriptConfig.farm() || scriptConfig.defend() || station != null, ownsMenu(player), scriptConfig.defend());
            if (!unsafe.isEmpty()) { reset(unsafe); return; }
        }
        if (actionLevel != context.level() || !player.isAlive() || player.isSpectator()
                || context.gameMode().getPlayerMode() != GameType.SURVIVAL || !within(player.position())) { reset("账号世界、状态或活动边界已变化"); return; }
        if (++elapsed > budget) { reset("账号动作超时"); return; }
        try { runAction(player); }
        catch (RuntimeException failure) { reset("账号动作未完成，已释放输入"); }
    }

    public void afterTick() {
        if (closed || !context.ready()) return;
        if (++ticks % 5 == 0 || finished != null || frame == null) publish();
        if (finished != null) reset(finished);
    }

    private void runAction(LocalPlayer player) {
        switch (action.type()) {
            case "observe" -> finished = "";
            case "wait" -> { if (elapsed >= action.ticks()) finished = ""; }
            case "look" -> { player.setYRot(player.getYRot() + (float) action.yawDelta()); player.setXRot(Math.max(-89, Math.min(89, player.getXRot() + (float) action.pitchDelta()))); finished = ""; }
            case "select_hotbar" -> { player.getInventory().selected = action.sourceSlot(); finished = ""; }
            case "move", "jump" -> move(player);
            case "navigate", "collect", "script_walk" -> navigate(player);
            case "mine", "script_dig", "script_chop" -> mine(player);
            case "script_station" -> {
                if (station == null) finished = "设备任务已释放";
                else if (elapsed >= action.ticks()) finished = station.execute(scriptConfig, context.level(), player, context.gameMode(), origin);
            }
            case "script_harvest", "script_replant" -> finished = AIFarmClientActions.run(scriptConfig, origin, action, context.level(), player, context.gameMode());
            case "script_open", "script_deposit", "script_close" -> finished = AIMiningClientActions.run(scriptConfig, action, elapsed, context.level(), player, context.gameMode(), storage);
            case "place" -> place(player);
            case "inventory_move" -> inventory(player);
            case "craft" -> craft(player);
            case "eat" -> eat(player);
            case "attack" -> attack(player);
            default -> finished = "不支持此账号动作";
        }
    }

    private void move(LocalPlayer player) {
        double angle = Math.toRadians(player.getYRot());
        Vec3 direction = new Vec3(-Math.sin(angle) * action.forward() + Math.cos(angle) * action.strafe(), 0,
                Math.cos(angle) * action.forward() + Math.sin(angle) * action.strafe());
        if (direction.lengthSqr() == 0) { finished = "移动方向为空"; return; }
        BlockPos next = BlockPos.containing(player.position().add(direction.normalize().scale(0.6)));
        boolean jump = action.type().equals("jump");
        if ((!walkable(next) && !(jump && walkable(next.above()))) || !within(Vec3.atBottomCenterOf(next))) { finished = "前方地面不安全"; return; }
        input.forwardImpulse = action.forward(); input.leftImpulse = action.strafe(); input.jumping = jump && elapsed <= 3;
        if (elapsed >= action.ticks()) finished = "";
    }

    private void navigate(LocalPlayer player) {
        BlockPos target = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        boolean collect = action.type().equals("collect");
        if (collect) {
            Entity entity = context.level().getEntity(action.entityId());
            if (!(entity instanceof ItemEntity drop) || !drop.isAlive()) { finished = ""; return; }
            if (scriptConfig != null && !scriptConfig.expedition() && (!drop.getUUID().toString().equals(action.itemId())
                    || !within(drop.position()) || !AIScriptWorld.rayLoaded(context.level(), player.getEyePosition(), drop.position())
                    || !player.hasLineOfSight(drop))) { finished = "拾取目标身份、视线或范围已变化"; return; }
            if (drop.distanceTo(player) > 12 || drop.hasPickUpDelay()) { finished = "掉落物不在可拾取范围"; return; }
            target = drop.blockPosition();
        }
        if (route.isEmpty()) {
            BlockPos start = player.blockPosition();
            var bounds = new AIControlPathfinder.Bounds(start.getX() - 32, start.getY() - 6, start.getZ() - 32, start.getX() + 32, start.getY() + 6, start.getZ() + 32);
            route = AIControlPathfinder.findPath(node(start), node(target), bounds, 4096, this::cell).nodes();
            waypoint = Math.min(1, route.size());
            if (route.isEmpty()) { finished = "未找到安全路径"; return; }
        }
        Vec3 targetDelta = Vec3.atBottomCenterOf(target).subtract(player.position());
        boolean arrived = scriptConfig != null && (scriptConfig.survey() || scriptConfig.watch() && !collect) ? AISurveyTask.arrived(targetDelta)
                : scriptConfig != null && (scriptConfig.farm() || scriptConfig.defend() || scriptConfig.chopping()) ? targetDelta.length() <= 0.35
                : targetDelta.length() <= (collect ? 0.55 : action.type().equals("script_walk") ? 0.3 : 1.8);
        if (arrived) { finished = ""; return; }
        if (waypoint >= route.size()) { finished = ""; return; }
        var point = route.get(waypoint); Vec3 to = new Vec3(point.x() + 0.5, point.y(), point.z() + 0.5);
        if (to.distanceTo(player.position()) < (scriptConfig != null && (scriptConfig.farm() || scriptConfig.chopping()) ? 0.22 : 0.45)) { waypoint++; return; }
        if (!walkable(new BlockPos(point.x(), point.y(), point.z())) || !within(to)) { finished = "路径已变化或超出范围"; return; }
        Vec3 delta = to.subtract(player.position());
        player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        input.forwardImpulse = 1; input.jumping = delta.y > 0.5 && player.onGround();
    }

    private void mine(LocalPlayer player) {
        BlockPos target = new BlockPos(action.targetX(), action.targetY(), action.targetZ()); BlockState state = context.level().getBlockState(target);
        if (mining && state.isAir()) { finished = ""; return; }
        if (scriptConfig != null && !AIScriptWorld.canBreak(context.level(), player, scriptConfig, origin, action, target)) {
            finished = scriptConfig.chopping() ? "树干、树冠、斧头或周围环境已变化" : "脚本工具耐久或矿石邻格不再安全";
            return;
        }
        BlockHitResult hit = sight(player);
        if (!target.equals(hit.getBlockPos()) || hit.getType() != HitResult.Type.BLOCK || !FabricReach.canReach(player, target)
                || state.hasBlockEntity() || hazard(state) || state.isAir() || !player.hasCorrectToolForDrops(state) || state.getDestroySpeed(context.level(), target) < 0) { finished = "挖掘目标或工具不适合"; return; }
        if (!mining) { mining = true; context.gameMode().startDestroyBlock(target, hit.getDirection()); }
        else context.gameMode().continueDestroyBlock(target, hit.getDirection());
        player.swing(InteractionHand.MAIN_HAND);
        if (elapsed >= action.ticks()) finished = context.level().getBlockState(target).isAir() ? "" : "挖掘时间已用尽";
    }

    private void place(LocalPlayer player) {
        BlockPos target = new BlockPos(action.targetX(), action.targetY(), action.targetZ()); ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof BlockItem block) || !ScaffoldPlacement.isBuildingBlock(held) || hazard(block.getBlock().defaultBlockState())
                || !BuiltInRegistries.ITEM.getKey(held.getItem()).toString().equals(action.itemId()) || !within(Vec3.atCenterOf(target))
                || !context.level().hasChunkAt(target) || !context.level().getBlockState(target).canBeReplaced()) { finished = "放置目标或主手方块不可用"; return; }
        for (var hit : ScaffoldPlacement.supportFaces(context.level(), target, player.getEyePosition(), FabricReach.blockReach(player))) {
            var placement = new net.minecraft.world.item.context.BlockPlaceContext(player, InteractionHand.MAIN_HAND, held, hit);
            if (placement.getClickedPos().equals(target) && context.gameMode().useItemOn(player, InteractionHand.MAIN_HAND, hit).consumesAction()) { player.swing(InteractionHand.MAIN_HAND); finished = ""; return; }
        }
        finished = "没有可用的放置支撑面";
    }

    private void inventory(LocalPlayer player) {
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { finished = "背包菜单不可操作"; return; }
        var from = player.inventoryMenu.getSlot(action.sourceSlot()); var to = player.inventoryMenu.getSlot(action.targetSlot());
        if (!from.hasItem() || to.hasItem() || !from.mayPickup(player) || !to.mayPlace(from.getItem())) { finished = "背包槽位不适合"; return; }
        click(action.sourceSlot(), ClickType.PICKUP); click(action.targetSlot(), ClickType.PICKUP);
        if (!player.inventoryMenu.getCarried().isEmpty()) click(action.sourceSlot(), ClickType.PICKUP);
        finished = player.inventoryMenu.getCarried().isEmpty() ? "" : "背包仍有鼠标持物";
    }

    private void craft(LocalPlayer player) {
        var menu = player.inventoryMenu;
        if (player.containerMenu != menu || !menu.getCarried().isEmpty()) { finished = "背包菜单不可合成"; return; }
        if (elapsed == 1) {
            var recipe = context.level().getRecipeManager().byKey(new ResourceLocation(action.recipeId())).orElse(null);
            if (!(recipe instanceof CraftingRecipe crafting) || !crafting.canCraftInDimensions(2, 2) || !player.getRecipeBook().contains(recipe)) { finished = "配方未解锁或不是背包配方"; return; }
            context.gameMode().handlePlaceRecipe(menu.containerId, recipe, false); return;
        }
        if (!menu.getSlot(0).hasItem()) { if (elapsed > 80) finished = "合成材料不足或服务器未响应"; return; }
        for (int slot = 9; slot < 45; slot++) {
            if (menu.getSlot(slot).hasItem() || !menu.getSlot(slot).mayPlace(menu.getSlot(0).getItem())) continue;
            click(0, ClickType.PICKUP); click(slot, ClickType.PICKUP);
            for (int ingredient = 1; ingredient <= 4; ingredient++) click(ingredient, ClickType.QUICK_MOVE);
            finished = ""; return;
        }
        finished = "背包没有空位";
    }

    private void click(int slot, ClickType type) { context.gameMode().handleInventoryMouseClick(context.player().inventoryMenu.containerId, slot, 0, type, context.player()); }
    private void eat(LocalPlayer player) {
        if (!eating) {
            var food = player.getMainHandItem().getItem().getFoodProperties();
            if (!player.canEat(false) || food == null || !food.getEffects().isEmpty()) { finished = "主手没有合适食物"; return; }
            eating = true; context.gameMode().useItem(player, InteractionHand.MAIN_HAND);
        } else if (!player.isUsingItem() && elapsed > 5) finished = "";
    }
    private void attack(LocalPlayer player) {
        var entity = context.level().getEntity(action.entityId());
        if (scriptConfig != null && !AIDefendWorld.canAttack(context.level(), player, scriptConfig, origin, action, entity)) {
            finished = AIActor.REOBSERVE;
            return;
        }
        if (!(entity instanceof LivingEntity enemy) || !(entity instanceof Enemy) || !enemy.isAlive() || entity.distanceTo(player) > 3
                || !player.hasLineOfSight(entity) || entity.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize().dot(player.getLookAngle()) < 0.9) { finished = "准星处没有可攻击的敌对生物"; return; }
        if (player.getAttackStrengthScale(0.5f) < 1) return;
        context.gameMode().attack(player, entity); player.swing(InteractionHand.MAIN_HAND); finished = "";
    }

    private boolean within(Vec3 at) { return AIScriptWorld.within(scriptConfig, origin, radius, at); }
    private static AIControlPathfinder.Node node(BlockPos pos) { return new AIControlPathfinder.Node(pos.getX(), pos.getY(), pos.getZ()); }
    private boolean walkable(BlockPos pos) { return cell(pos.getX(), pos.getY(), pos.getZ()) == AIControlPathfinder.Cell.OPEN
            && cell(pos.getX(), pos.getY() + 1, pos.getZ()) == AIControlPathfinder.Cell.OPEN && cell(pos.getX(), pos.getY() - 1, pos.getZ()) == AIControlPathfinder.Cell.SUPPORT; }
    private AIControlPathfinder.Cell cell(int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z); ClientLevel level = context.level();
        if (scriptConfig != null && !scriptConfig.expedition()) return AIScriptWorld.cell(level, scriptConfig, origin, pos);
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) return AIControlPathfinder.Cell.BLOCKED;
        BlockState state = level.getBlockState(pos);
        if (hazard(state)) return AIControlPathfinder.Cell.BLOCKED;
        return state.getCollisionShape(level, pos).isEmpty() ? AIControlPathfinder.Cell.OPEN : state.isFaceSturdy(level, pos, Direction.UP) ? AIControlPathfinder.Cell.SUPPORT : AIControlPathfinder.Cell.BLOCKED;
    }
    private static boolean hazard(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        return !state.getFluidState().isEmpty() || state.getBlock() instanceof FallingBlock || state.getBlock() instanceof TntBlock
                || id.contains("fire") || id.contains("cactus") || id.contains("magma") || id.contains("berry_bush") || id.contains("wither_rose") || id.contains("powder_snow") || id.contains("portal");
    }
    private BlockHitResult sight(LocalPlayer player) { Vec3 eye = player.getEyePosition(); return context.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(FabricReach.blockReach(player))), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)); }

    private void publish() {
        if (!context.ready()) return;
        LocalPlayer player = context.player(); ClientLevel level = context.level(); JsonObject json = new JsonObject();
        json.addProperty("available", true); json.addProperty("x", player.getX()); json.addProperty("y", player.getY()); json.addProperty("z", player.getZ());
        json.addProperty("yaw", player.getYRot()); json.addProperty("pitch", player.getXRot()); json.addProperty("health", player.getHealth()); json.addProperty("maxHealth", player.getMaxHealth());
        json.addProperty("food", player.getFoodData().getFoodLevel()); json.addProperty("onGround", player.onGround()); json.addProperty("selectedHotbarSlot", player.getInventory().selected);
        json.addProperty("dimension", level.dimension().location().toString()); json.addProperty("mode", remoteAccount() ? "multiplayer" : "singleplayer"); json.addProperty("gameMode", context.gameMode().getPlayerMode().getName());
        json.addProperty("dayTime", level.getDayTime() % 24000); json.addProperty("raining", level.isRaining()); json.addProperty("thundering", level.isThundering());
        JsonArray hotbar = new JsonArray(), inventory = new JsonArray(), hands = new JsonArray(), online = new JsonArray();
        for (int slot = 0; slot < 36; slot++) item(slot < 9 ? hotbar : inventory, slot, player.getInventory().getItem(slot));
        item(hands, -1, player.getMainHandItem()); item(hands, -2, player.getOffhandItem()); json.add("hotbar", hotbar); json.add("inventory", inventory); json.add("hands", hands);
        for (var info : player.connection.getOnlinePlayers()) { JsonObject entry = new JsonObject(); entry.addProperty("id", info.getProfile().getId().toString()); entry.addProperty("name", info.getProfile().getName()); online.add(entry); }
        json.add("onlinePlayers", online);
        BlockHitResult hit = sight(player); json.addProperty("crosshairBlock", "none");
        if (hit.getType() == HitResult.Type.BLOCK) { json.addProperty("crosshairBlock", BuiltInRegistries.BLOCK.getKey(level.getBlockState(hit.getBlockPos()).getBlock()).toString()); JsonObject pos = new JsonObject(); pos.addProperty("x", hit.getBlockPos().getX()); pos.addProperty("y", hit.getBlockPos().getY()); pos.addProperty("z", hit.getBlockPos().getZ()); json.add("crosshairBlockPosition", pos); }
        JsonArray items = new JsonArray(), enemies = new JsonArray();
        for (var entity : level.getEntities(player, player.getBoundingBox().inflate(12), candidate -> candidate instanceof ItemEntity || candidate instanceof Enemy)) {
            if (items.size() + enemies.size() >= 64) break;
            JsonObject entry = new JsonObject(); entry.addProperty("entityId", entity.getId()); entry.addProperty("x", entity.getX()); entry.addProperty("y", entity.getY()); entry.addProperty("z", entity.getZ()); entry.addProperty("distance", entity.distanceTo(player));
            if (entity instanceof ItemEntity drop) { entry.addProperty("item", BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).toString()); entry.addProperty("count", drop.getItem().getCount()); entry.addProperty("pickupReady", !drop.hasPickUpDelay()); items.add(entry); }
            else { entry.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()); enemies.add(entry); }
        }
        json.add("nearbyItems", items); json.add("nearbyEnemies", enemies);
        JsonArray recipes = new JsonArray();
        for (var recipeId : level.getRecipeManager().getRecipeIds().toList()) {
            if (recipes.size() >= 64) break;
            var holder = level.getRecipeManager().byKey(recipeId).orElse(null);
            if (!(holder instanceof CraftingRecipe recipe) || !recipe.canCraftInDimensions(2, 2) || !player.getRecipeBook().contains(holder)) continue;
            JsonObject entry = new JsonObject(); entry.addProperty("recipeId", recipeId.toString()); ItemStack result = recipe.getResultItem(level.registryAccess()); entry.addProperty("resultItem", BuiltInRegistries.ITEM.getKey(result.getItem()).toString()); entry.addProperty("resultCount", result.getCount()); entry.addProperty("supports2x2", true); recipes.add(entry);
        }
        json.add("knownRecipes", recipes); frame = new Frame(level, identity, player.position(), json.toString(), player.isAlive());
    }
    private static void item(JsonArray array, int slot, ItemStack stack) { if (stack.isEmpty()) return; JsonObject entry = new JsonObject(); entry.addProperty("slot", slot); entry.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()); entry.addProperty("count", stack.getCount()); array.add(entry); }

    @Override public CompletableFuture<Boolean> sendChat(String text, Set<UUID> audience, BooleanSupplier allowed) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        context.run(() -> {
            boolean listener = context.player().connection.getOnlinePlayers().stream().anyMatch(info -> audience.contains(info.getProfile().getId()) && !AIPlayerActor.isManaged(info.getProfile().getId()));
            if (closed || paused || !allowed.getAsBoolean() || !listener || !AICommunication.validMessage(text) || text.isBlank()) { result.complete(false); return; }
            context.player().connection.sendChat(text); result.complete(true);
        });
        if (!context.ready()) result.complete(false); return result;
    }
    @Override public void pause(boolean value) { paused = value; if (value) stopActions(); }
    @Override public void stopActions() { if (context.ready()) context.run(() -> reset("账号动作已停止")); else reset("账号已断开"); }
    private void reset(String result) {
        foregroundInput.release(input);
        input.forwardImpulse = input.leftImpulse = 0; input.jumping = false;
        if (context.ready()) { if (mining) context.gameMode().stopDestroyBlock(); if (eating) context.gameMode().releaseUsingItem(context.player()); }
        CompletableFuture<String> completion = pending; pending = null; action = null; mining = eating = false; route = List.of(); finished = null;
        if (completion != null) completion.complete(result);
    }
    public static void beforeLocalTick(LocalPlayer player) {
        for (FabricAIActor actor : LIVE) if (actor.controlsForeground() && actor.context.player() == player) actor.beforeForegroundTick();
    }
    public static void afterLocalTick(LocalPlayer player) {
        for (FabricAIActor actor : LIVE) if (actor.controlsForeground() && actor.context.player() == player) actor.afterTick();
    }
    private void beforeForegroundTick() {
        LocalPlayer player = context.player();
        if (action != null && action.type().equals("script_open") && scriptConfig != null) storage.accept(context.level(), player, scriptConfig.settings());
        if (!foregroundInput.prepare(player, input, action != null && !paused, ownsMenu(player))) return;
        if (foregroundInput.manualInput(player)) { reset("检测到手动接管；账号任务已停止"); return; }
        beforeTick(); foregroundInput.aimed(player);
    }
    @Override public void close() { if (closed) return; stopActions(); scriptSafety(null); closed = true; LIVE.remove(this); AIAccounts.controlled(identity, false); frame = null; }
}
