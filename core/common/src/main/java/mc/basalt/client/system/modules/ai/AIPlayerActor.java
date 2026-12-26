package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.mixin.AIPlayerListAccess;
import mc.basalt.client.utils.ScaffoldPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/** Owns one server-side player. Live world access is confined to its integrated server thread. */
final class AIPlayerActor implements AIActor {
    private static final java.util.Map<UUID, AIPlayerActor> MANAGED = new java.util.concurrent.ConcurrentHashMap<>();

    private final MinecraftServer server;
    private final UUID owner;
    private final String name;
    private final double radius;
    private final AtomicLong revision = new AtomicLong();
    private volatile boolean closed;
    private volatile boolean paused;
    private volatile AIManualInput manual;
    private volatile Frame frame;
    private volatile String message = "正在加入单人世界";
    private AIPlayerEntity player;
    private AIControlService.PlannedAction action;
    private CompletableFuture<String> pending;
    private Vec3 origin;
    private int elapsed;
    private int budget;
    private int ticks;
    private BlockState miningState;
    private BlockPos miningPos;
    private boolean eatingStarted;
    private List<AIControlPathfinder.Node> route = List.of();
    private int waypoint;
    private AIControlPathfinder.Bounds routeBounds;
    private String finished;
    private JsonArray knownRecipes = new JsonArray();
    private volatile AIScriptTask.Config scriptConfig;
    private final AIMiningStorage storage = new AIMiningStorage();

    AIPlayerActor(MinecraftServer server, UUID owner, String name, double radius) {
        this.server = server;
        this.owner = owner;
        this.name = name;
        this.radius = radius;
    }

    static boolean validName(String name) { return name != null && name.matches("[A-Za-z0-9_]{1,16}"); }
    static UUID identity(UUID owner, String name) {
        return UUID.nameUUIDFromBytes(("Basalt:AIPlayer:" + owner + ":" + name).getBytes(StandardCharsets.UTF_8));
    }
    public Frame frame() { return frame; }
    public String name() { return name; }
    public double radius() { return radius; }
    static boolean isManaged(UUID id) { return MANAGED.containsKey(id) || AIAccounts.controlled(id); }
    public String message() { return message; }
    @Override public void scriptSafety(AIScriptTask.Config config) {
        scriptConfig = config;
        if (config == null) server.execute(() -> { if (player != null && storage.owns(player)) player.closeContainer(); storage.clear(); });
    }
    @Override public CompletableFuture<AIScriptTask.Sample> observeScript(AIScriptTask.Request request) {
        long generation = revision.get();
        return server.submit(() -> {
            if (closed || paused || player == null || generation != revision.get()) return AIScriptTask.Sample.blocked("固定任务观察已取消。");
            return request.config().expedition()
                    ? AIMiningWorld.observe(player.serverLevel(), player, player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, request, storage)
                    : AIScriptWorld.observe(player.serverLevel(), player, player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, request);
        });
    }
    @Override public boolean connected() { return !closed && server.getPlayerList().getPlayer(owner) != null; }
    boolean belongsTo(MinecraftServer server) { return this.server == server; }

    public CompletableFuture<Boolean> sendChat(String message, java.util.Set<UUID> audience, java.util.function.BooleanSupplier allowed) {
        return server.submit(() -> {
            if (closed || paused || player == null || !player.isAlive() || !allowed.getAsBoolean()
                    || !AICommunication.validMessage(message) || message.isBlank()) return false;
            boolean listeners = server.getPlayerList().getPlayers().stream()
                    .anyMatch(other -> audience.contains(other.getUUID()) && !isManaged(other.getUUID()) && other != player);
            if (!listeners) return false;
            server.getPlayerList().broadcastChatMessage(net.minecraft.network.chat.PlayerChatMessage.unsigned(player.getUUID(), message),
                    player, net.minecraft.network.chat.ChatType.bind(net.minecraft.network.chat.ChatType.CHAT, player));
            return true;
        });
    }

    CompletableFuture<Void> spawn() {
        return server.submit(() -> {
            if (closed) return;
            if (!validName(name)) throw new IllegalArgumentException("玩家名称须为 1–16 位字母、数字或下划线");
            ServerPlayer host = server.getPlayerList().getPlayer(owner);
            if (host == null || !server.isSingleplayer()) throw new IllegalStateException("请先进入单人世界");
            if (server.getPlayerList().getPlayerByName(name) != null) throw new IllegalStateException("该玩家名称已在世界中使用");
            UUID id = identity(owner, name);
            if (id.equals(owner) || server.getPlayerList().getPlayer(id) != null) throw new IllegalStateException("AI 玩家已存在");
            AIPlayerEntity created = AIPlayerPlatform.create(server, host.serverLevel(), new GameProfile(id, name), this);
            player = created;
            boolean registered = false;
            try {
                var saved = AIPlayerPlatform.load(server, created);
                created.setUUID(id);
                boolean restore = saved != null && created.isAlive();
                ServerLevel level = host.serverLevel();
                if (restore && saved.contains("Dimension", 8)) {
                    ServerLevel savedLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                            ResourceLocation.parse(saved.getString("Dimension"))));
                    if (savedLevel != null) level = savedLevel;
                }
                created.setServerLevel(level);
                created.gameMode.setLevel(level);
                created.setGameMode(GameType.SURVIVAL);
                if (restore) level.getChunk(created.blockPosition());
                if (!restore || !safeSpawn(created, created.position())) {
                    created.setServerLevel(host.serverLevel());
                    created.gameMode.setLevel(host.serverLevel());
                    Vec3 landing = spawnNear(host, created);
                    if (landing == null) throw new IllegalStateException("附近没有可供 AI 玩家站立的安全位置");
                    created.moveTo(landing.x, landing.y, landing.z, host.getYRot(), 0);
                    if (!created.isAlive()) {
                        created.setHealth(created.getMaxHealth());
                        created.deathTime = 0;
                        created.getFoodData().setFoodLevel(20);
                    }
                }
                created.setYHeadRot(created.getYRot());
                created.initInventoryMenu();
                var list = server.getPlayerList();
                MANAGED.put(id, this);
                ((AIPlayerListAccess) list).basalt$aiPlayers().add(created);
                ((AIPlayerListAccess) list).basalt$aiPlayersByUuid().put(id, created);
                registered = true;
                list.broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(created)));
                created.serverLevel().addNewPlayer(created);
                server.getCustomBossEvents().onPlayerConnect(created);
                if (!restore) {
                    list.broadcastSystemMessage(Component.translatable("multiplayer.player.joined", created.getDisplayName()), false);
                }
                message = restore ? "AI 玩家已恢复" : "AI 玩家已加入";
                publish(created);
            } catch (RuntimeException failure) {
                MANAGED.remove(id, this);
                if (registered) server.getPlayerList().remove(created);
                else created.getAdvancements().stopListening();
                created.getTextFilter().leave();
                created.localConnection.close();
                player = null;
                throw failure;
            }
        });
    }

    private static Vec3 spawnNear(ServerPlayer host, ServerPlayer bot) {
        BlockPos center = host.blockPosition();
        for (int r = 2; r <= 4; r++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
                    for (int y : new int[] {0, 1, -1, 2, -2}) {
                        Vec3 at = Vec3.atBottomCenterOf(center.offset(x, y, z));
                        if (safeSpawn(bot, at)) return at;
                    }
                }
            }
        }
        return null;
    }

    private static boolean safeSpawn(ServerPlayer player, Vec3 at) {
        ServerLevel level = player.serverLevel();
        BlockPos feet = BlockPos.containing(at);
        return level.hasChunkAt(feet) && !level.isOutsideBuildHeight(feet) && level.getWorldBorder().isWithinBounds(feet)
                && safeCell(level, feet) != AIControlPathfinder.Cell.BLOCKED
                && safeCell(level, feet.below()) == AIControlPathfinder.Cell.SUPPORT
                && level.noCollision(player, player.getBoundingBox().move(at.subtract(player.position())));
    }

    public CompletableFuture<String> execute(AIControlService.PlannedAction next, Vec3 taskOrigin, int tickBudget) {
        CompletableFuture<String> result = new CompletableFuture<>();
        long generation = revision.get();
        server.execute(() -> {
            if (closed || paused || generation != revision.get() || player == null || !player.isAlive()) {
                result.complete("AI 玩家不可用或已暂停");
                return;
            }
            if (next.type().startsWith("script_") && (scriptConfig == null || !scriptConfig.allowsSpecial(next.type()))) {
                result.complete("未授权的脚本专用动作"); return;
            }
            if (pending != null) { result.complete("AI 玩家仍在执行上一动作"); return; }
            origin = taskOrigin == null ? player.position() : taskOrigin;
            action = next;
            elapsed = 0;
            budget = tickBudget;
            finished = null;
            pending = result;
        });
        return result;
    }

    public void pause(boolean paused) { this.paused = paused; if (paused) stopActions(); }

    void manual(AIManualInput next) {
        AIManualInput previous = manual;
        manual = next;
        if (previous != null) server.execute(() -> { if (player != null) previous.release(player); });
    }

    public void stopActions() {
        revision.incrementAndGet();
        server.execute(() -> reset("动作已停止"));
    }

    void beforeTick(AIPlayerEntity player) {
        try {
            AIManualInput input = manual;
            if (input != null && !closed && paused && server.getPlayerList().getPlayer(owner) != null) {
                try { input.tick(player); }
                catch (RuntimeException failure) {
                    input.failed = true;
                    BasaltClient.LOG.warn("Manual AI control stopped", failure);
                }
                return;
            }
            if (closed || paused || server.getPlayerList().getPlayer(owner) == null) {
                reset("AI 玩家已暂停或主人已离开");
                return;
            }
            player.xxa = 0;
            player.zza = 0;
            player.setJumping(false);
            if (action == null) return;
            AIScriptTask.Config safety = scriptConfig;
            if (safety != null) {
                if (safety.expedition() && action.type().equals("script_open")) storage.accept(player.serverLevel(), player, safety.settings());
                String unsafe = safety.expedition() ? AIMiningWorld.unsafe(player.serverLevel(), player, safety, storage)
                        : AIScriptWorld.unsafe(player.serverLevel(), player, origin, Math.min(radius, safety.radius()), safety.farm() || safety.defend(), false, safety.defend());
                if (!unsafe.isEmpty()) { finished = unsafe; return; }
            }
            if (!player.isAlive() || player.isSpectator() || !withinBounds(player.position())
                    || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
                finished = "AI 玩家状态改变或已到达活动范围边界";
                return;
            }
            if (++elapsed > Math.min(1200, Math.max(80, budget))) { finished = "动作超时"; return; }
            runAction(player);
        } catch (RuntimeException error) {
            BasaltClient.LOG.warn("AI player action stopped", error);
            finished = "AI 玩家动作失败，已停止；详见日志";
        }
    }

    void afterTick(AIPlayerEntity player) {
        try {
            if (++ticks % 5 == 0 || finished != null || frame == null) publish(player);
            if (finished != null) {
                String result = finished;
                reset(result);
            }
        } catch (RuntimeException error) {
            BasaltClient.LOG.warn("Could not observe AI player", error);
            reset("无法读取 AI 玩家状态");
        }
    }

    private void runAction(AIPlayerEntity player) {
        switch (action.type()) {
            case "observe" -> finished = "";
            case "look" -> {
                player.setYRot(player.getYRot() + (float) action.yawDelta());
                player.setYHeadRot(player.getYRot());
                player.setXRot(Math.max(-89, Math.min(89, player.getXRot() + (float) action.pitchDelta())));
                finished = "";
            }
            case "wait" -> { if (elapsed >= action.ticks()) finished = ""; }
            case "select_hotbar" -> { player.getInventory().selected = action.sourceSlot(); finished = ""; }
            case "move", "jump" -> movement(player);
            case "navigate", "collect" -> navigate(player);
            case "script_walk" -> { if (scriptConfig == null || !scriptConfig.expedition()) finished = "非脚本寻路已拒绝"; else navigate(player); }
            case "mine", "script_chop" -> mine(player);
            case "script_dig" -> { if (scriptConfig == null || !scriptConfig.expedition()) finished = "非脚本挖路已拒绝"; else mine(player); }
            case "script_harvest", "script_replant" -> farm(player);
            case "script_open", "script_deposit", "script_close" -> store(player);
            case "place" -> place(player);
            case "attack" -> attack(player);
            case "eat" -> eat(player);
            case "inventory_move" -> inventory(player);
            case "craft" -> craft(player);
            default -> finished = "此动作尚不支持 AI 玩家";
        }
    }

    private void movement(AIPlayerEntity player) {
        if (elapsed > action.ticks()) { finished = ""; return; }
        double yaw = Math.toRadians(player.getYRot());
        Vec3 direction = new Vec3(-Math.sin(yaw) * action.forward() + Math.cos(yaw) * action.strafe(), 0,
                Math.cos(yaw) * action.forward() + Math.sin(yaw) * action.strafe()).normalize();
        if (!walkable(player, player.position().add(direction.scale(0.65)), "jump".equals(action.type()))) {
            finished = "前方地形不安全或存在障碍";
            return;
        }
        player.zza = action.forward();
        player.xxa = action.strafe();
        if (elapsed == 1 && "jump".equals(action.type()) && player.onGround()) player.jumpFromGround();
    }

    private boolean walkable(ServerPlayer player, Vec3 at, boolean step) {
        if (!withinBounds(at)) return false;
        ServerLevel level = player.serverLevel();
        BlockPos feet = BlockPos.containing(at);
        if (!level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)) return false;
        boolean floor = safeCell(level, feet.below()) == AIControlPathfinder.Cell.SUPPORT;
        boolean raised = step && safeCell(level, feet) == AIControlPathfinder.Cell.SUPPORT
                && safeCell(level, feet.above()) == AIControlPathfinder.Cell.OPEN;
        double lift = raised ? 1 : 0;
        return (floor || raised) && level.noCollision(player, player.getBoundingBox()
                .move(at.x - player.getX(), lift, at.z - player.getZ()));
    }

    private AIControlPathfinder.Cell navigationCell(AIPlayerEntity player, BlockPos pos) {
        return scriptConfig == null || scriptConfig.expedition() ? safeCell(player.serverLevel(), pos)
                : AIScriptWorld.cell(player.serverLevel(), scriptConfig, origin, pos);
    }

    private void navigate(AIPlayerEntity player) {
        BlockPos target = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        if ("collect".equals(action.type())) {
            Entity entity = player.serverLevel().getEntity(action.entityId());
            if (!(entity instanceof ItemEntity item) || !item.isAlive()) { finished = ""; return; }
            if (scriptConfig != null && !scriptConfig.expedition() && (!item.getUUID().toString().equals(action.itemId())
                    || !withinBounds(item.position()) || !AIScriptWorld.rayLoaded(player.serverLevel(), player.getEyePosition(), item.position())
                    || !player.hasLineOfSight(item))) { finished = "拾取目标身份、视线或范围已变化"; return; }
            if (item.hasPickUpDelay() || item.distanceTo(player) > 12) { finished = "掉落物不可拾取或距离过远"; return; }
            if (item.distanceTo(player) < 0.65) { finished = ""; return; }
            target = item.blockPosition();
        }
        if (!withinBounds(Vec3.atBottomCenterOf(target))) { finished = "目标超出活动范围"; return; }
        if (route.isEmpty()) {
            BlockPos from = player.blockPosition();
            routeBounds = new AIControlPathfinder.Bounds(from.getX() - 36, from.getY() - 5, from.getZ() - 36,
                    from.getX() + 36, from.getY() + 5, from.getZ() + 36);
            var result = AIControlPathfinder.findPath(node(from), node(target), routeBounds, 4096,
                    (x, y, z) -> navigationCell(player, new BlockPos(x, y, z)));
            if (!result.reached()) { finished = "未找到已加载地形中的安全路径"; return; }
            route = result.nodes();
            waypoint = 1;
        }
        if (waypoint >= route.size()) { finished = ""; return; }
        var next = route.get(waypoint);
        Vec3 to = new Vec3(next.x() + 0.5, next.y(), next.z() + 0.5);
        Vec3 delta = to.subtract(player.position());
        if (delta.horizontalDistanceSqr() < 0.08 && Math.abs(delta.y) < 0.6) { waypoint++; return; }
        if (!AIControlPathfinder.canTraverse(route.get(waypoint - 1), next, routeBounds,
                (x, y, z) -> navigationCell(player, new BlockPos(x, y, z)))) {
            finished = "路径上的方块已变化";
            return;
        }
        player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        player.setYHeadRot(player.getYRot());
        if (delta.y > 0.5 && player.onGround()) player.jumpFromGround();
        player.zza = 1;
    }

    private void mine(AIPlayerEntity player) {
        BlockPos target = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        BlockState state = player.serverLevel().getBlockState(target);
        if (miningState != null && state.isAir()) { finished = ""; return; }
        if (scriptConfig != null && !AIScriptWorld.canBreak(player.serverLevel(), player, scriptConfig, origin, action, target)) {
            finished = scriptConfig.chopping() ? "树干、树冠、斧头或周围环境已变化" : "脚本工具耐久或矿石邻格不再安全";
            return;
        }
        BlockHitResult hit = sight(player);
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target)
                || !AIPlayerPlatform.canReach(player, target) || state.hasBlockEntity()
                || state.isAir() || !state.getFluidState().isEmpty() || hazardous(state)
                || state.getDestroySpeed(player.serverLevel(), target) < 0 || !player.hasCorrectToolForDrops(state)) {
            finished = "挖掘目标不可达、工具不适合或方块不安全";
            return;
        }
        if (miningState == null) {
            miningState = state;
            miningPos = target;
            player.gameMode.handleBlockBreakAction(target, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                    hit.getDirection(), player.serverLevel().getMaxBuildHeight(), 0);
        } else if (!miningState.equals(state)) { finished = "挖掘目标发生变化"; return; }
        player.swing(InteractionHand.MAIN_HAND);
        if (state.getDestroyProgress(player, player.serverLevel(), target) * elapsed >= 1) {
            player.gameMode.handleBlockBreakAction(target, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                    hit.getDirection(), player.serverLevel().getMaxBuildHeight(), 0);
            if (player.serverLevel().getBlockState(target).isAir()) finished = "";
        }
        if (elapsed >= action.ticks()) finished = player.serverLevel().getBlockState(target).isAir() ? "" : "挖掘时间用尽";
    }

    private void farm(AIPlayerEntity player) {
        var level = player.serverLevel();
        var hit = AIFarmWorld.checkedHit(level, player, scriptConfig, origin, action);
        if (hit == null || !AIPlayerPlatform.canReach(player, hit.getBlockPos())) {
            finished = "耕地、种子、准星或操作范围已变化。";
            return;
        }
        if (action.type().equals("script_harvest")) {
            if (level.getBlockState(hit.getBlockPos()).getDestroyProgress(player, level, hit.getBlockPos()) < 1) {
                finished = "无法安全收获该作物。"; return;
            }
            player.gameMode.handleBlockBreakAction(hit.getBlockPos(), ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                    hit.getDirection(), level.getMaxBuildHeight(), 0);
        } else if (!player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction()) {
            finished = "播种请求被拒绝。"; return;
        }
        player.swing(InteractionHand.MAIN_HAND);
        finished = "";
    }

    private void place(AIPlayerEntity player) {
        BlockPos target = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof BlockItem block) || !ScaffoldPlacement.isBuildingBlock(stack)
                || !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(action.itemId())
                || hazardous(block.getBlock().defaultBlockState())
                || block.getBlock().defaultBlockState().hasBlockEntity() || !withinBounds(Vec3.atCenterOf(target))
                || !player.serverLevel().hasChunkAt(target) || !player.serverLevel().getBlockState(target).canBeReplaced()) {
            finished = "目标或当前建筑方块不可用";
            return;
        }
        for (Direction side : Direction.values()) if (!player.serverLevel().hasChunkAt(target.relative(side))) {
            finished = "放置位置周围的区块尚未加载";
            return;
        }
        for (BlockHitResult hit : ScaffoldPlacement.supportFaces(player.serverLevel(), target, player.getEyePosition(), 4.5)) {
            BlockPos support = hit.getBlockPos();
            Vec3 at = hit.getLocation();
            var visible = player.serverLevel().clip(new ClipContext(player.getEyePosition(), at.add(Vec3.atCenterOf(support).subtract(at).scale(0.01)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (visible.getType() != HitResult.Type.BLOCK || !visible.getBlockPos().equals(support)) continue;
            if (!new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit).getClickedPos().equals(target)) continue;
            if (player.gameMode.useItemOn(player, player.serverLevel(), stack, InteractionHand.MAIN_HAND, hit).consumesAction()) {
                player.swing(InteractionHand.MAIN_HAND);
                finished = "";
                return;
            }
        }
        finished = "没有可见且可触及的放置支撑面";
    }

    private void attack(AIPlayerEntity player) {
        if (scriptConfig != null && !scriptConfig.defend()) { finished = "脚本未授权攻击动作"; return; }
        Entity entity = player.serverLevel().getEntity(action.entityId());
        if (scriptConfig != null && !AIDefendWorld.canAttack(player.serverLevel(), player, scriptConfig, origin, action, entity)) {
            finished = AIActor.REOBSERVE; return;
        }
        if (!(entity instanceof LivingEntity living) || !(entity instanceof Enemy) || !living.isAlive()
                || entity.distanceTo(player) > 3 || !player.hasLineOfSight(entity)) {
            finished = "敌对生物不可达";
            return;
        }
        Vec3 direction = entity.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize();
        if (direction.dot(player.getLookAngle()) < 0.9) { finished = "请先看向目标敌对生物"; return; }
        if (player.getAttackStrengthScale(0.5f) < 1) return;
        player.attack(entity);
        player.swing(InteractionHand.MAIN_HAND);
        finished = "";
    }

    private void eat(AIPlayerEntity player) {
        if (!eatingStarted) {
            if (!player.canEat(false) || !AIPlayerPlatform.food(player.getMainHandItem())) { finished = "当前物品不是可食用的普通食物"; return; }
            eatingStarted = true;
            player.gameMode.useItem(player, player.serverLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
        } else if (!player.isUsingItem()) finished = "";
    }

    private void inventory(AIPlayerEntity player) {
        var menu = player.inventoryMenu;
        var from = menu.getSlot(action.sourceSlot());
        var to = menu.getSlot(action.targetSlot());
        if (!menu.getCarried().isEmpty() || !from.hasItem() || to.hasItem() || !from.mayPickup(player)
                || !to.mayPlace(from.getItem())) { finished = "背包槽位不可移动"; return; }
        menu.clicked(action.sourceSlot(), 0, ClickType.PICKUP, player);
        menu.clicked(action.targetSlot(), 0, ClickType.PICKUP, player);
        if (!menu.getCarried().isEmpty()) menu.clicked(action.sourceSlot(), 0, ClickType.PICKUP, player);
        menu.broadcastChanges();
        finished = "";
    }

    private void craft(AIPlayerEntity player) {
        var menu = player.inventoryMenu;
        if (!menu.getCarried().isEmpty()) { finished = "手持槽位有物品，无法合成"; return; }
        if (elapsed == 1 && !AIPlayerPlatform.craft(player, ResourceLocation.parse(action.recipeId()))) {
            finished = "配方未解锁或不支持背包合成";
            return;
        }
        if (elapsed < 2) return;
        if (!menu.getSlot(0).hasItem() || !menu.getCarried().isEmpty()) { finished = "合成材料不足或手持槽位有物品"; return; }
        ItemStack output = menu.getSlot(0).getItem();
        int destination = -1;
        for (int slot = 9; slot < 45; slot++) {
            if (!menu.getSlot(slot).hasItem() && menu.getSlot(slot).mayPlace(output)) { destination = slot; break; }
        }
        if (destination < 0) { finished = "背包没有空位存放合成物"; return; }
        menu.clicked(0, 0, ClickType.PICKUP, player);
        menu.clicked(destination, 0, ClickType.PICKUP, player);
        for (int slot = 1; slot <= 4; slot++) menu.clicked(slot, 0, ClickType.QUICK_MOVE, player);
        menu.broadcastChanges();
        finished = "";
    }

    private void store(AIPlayerEntity player) {
        AIScriptTask.Config config = scriptConfig;
        BlockPos at = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        if (config == null || !config.expedition() || !AIMiningStorage.chest(player.serverLevel(), at, config.settings())
                || player.position().distanceToSqr(Vec3.atCenterOf(at)) > 36) { finished = "存储动作不在已授权基地箱子范围"; return; }
        if (action.type().equals("script_close")) {
            if (storage.owns(player)) player.closeContainer(); storage.clear(); finished = ""; return;
        }
        if (action.type().equals("script_open")) {
            if (elapsed == 1) {
                var hit = sight(player);
                if (player.containerMenu != player.inventoryMenu || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(at)) { finished = "箱子不在视线内或已有其他容器"; return; }
                storage.opening(at);
                player.gameMode.useItemOn(player, player.serverLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
            }
            if (storage.accept(player.serverLevel(), player, config.settings())) finished = "";
            else if (elapsed > 80) finished = "箱子无法打开或权限不足";
            return;
        }
        if (!storage.owns(player) || !storage.at(at)) { finished = "存储菜单已改变"; return; }
        if (elapsed == 1) {
            int slot = storage.begin(player, action.sourceSlot());
            if (slot < 0) { finished = "箱子已满或物品不可存入"; return; }
            player.containerMenu.clicked(slot, 0, ClickType.QUICK_MOVE, player);
            player.containerMenu.broadcastChanges();
        }
        if (storage.transferred(player)) finished = "";
        else if (elapsed > 40) finished = "未确认箱子存入；已停止，不会重复点击";
    }

    private boolean withinBounds(Vec3 at) {
        AIScriptTask.Config config = scriptConfig;
        return AIScriptWorld.within(config, origin, radius, at);
    }
    private static AIControlPathfinder.Node node(BlockPos pos) { return new AIControlPathfinder.Node(pos.getX(), pos.getY(), pos.getZ()); }

    private static boolean hazardous(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        return state.getBlock() instanceof FallingBlock || state.getBlock() instanceof TntBlock
                || !state.getFluidState().isEmpty() || id.contains("fire") || id.contains("cactus")
                || id.contains("magma") || id.contains("berry_bush") || id.contains("wither_rose")
                || id.contains("powder_snow") || id.contains("portal");
    }

    private static AIControlPathfinder.Cell safeCell(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) return AIControlPathfinder.Cell.BLOCKED;
        BlockState state = level.getBlockState(pos);
        if (hazardous(state)) return AIControlPathfinder.Cell.BLOCKED;
        if (state.getCollisionShape(level, pos).isEmpty()) return AIControlPathfinder.Cell.OPEN;
        return state.isFaceSturdy(level, pos, Direction.UP) ? AIControlPathfinder.Cell.SUPPORT : AIControlPathfinder.Cell.BLOCKED;
    }

    static BlockHitResult sight(ServerPlayer player) {
        Vec3 from = player.getEyePosition();
        return player.serverLevel().clip(new ClipContext(from, from.add(player.getLookAngle().scale(4.5)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    private void publish(ServerPlayer player) {
        JsonObject json = new JsonObject();
        json.addProperty("available", true);
        json.addProperty("actor", "ai_player");
        json.addProperty("playerName", name);
        json.addProperty("alive", player.isAlive());
        json.addProperty("dimension", player.serverLevel().dimension().location().toString());
        json.addProperty("x", player.getX()); json.addProperty("y", player.getY()); json.addProperty("z", player.getZ());
        json.addProperty("yaw", player.getYRot()); json.addProperty("pitch", player.getXRot());
        json.addProperty("health", player.getHealth()); json.addProperty("maxHealth", player.getMaxHealth());
        json.addProperty("food", player.getFoodData().getFoodLevel());
        json.addProperty("air", player.getAirSupply());
        json.addProperty("experienceTotal", player.totalExperience);
        json.addProperty("experienceProgress", player.experienceProgress);
        json.addProperty("experienceLevel", player.experienceLevel);
        json.addProperty("attackCooldown", player.getAttackStrengthScale(0.5f));
        json.addProperty("onGround", player.onGround());
        json.addProperty("gameMode", player.gameMode.getGameModeForPlayer().getName());
        json.addProperty("mode", "singleplayer");
        json.addProperty("dayTime", player.serverLevel().getDayTime() % 24000);
        json.addProperty("raining", player.serverLevel().isRaining());
        json.addProperty("thundering", player.serverLevel().isThundering());
        json.addProperty("biome", player.serverLevel().getBiome(player.blockPosition()).unwrapKey().map(key -> key.location().toString()).orElse("unknown"));
        json.addProperty("selectedHotbarSlot", player.getInventory().selected);
        JsonArray hotbar = new JsonArray(), inventory = new JsonArray(), armor = new JsonArray(), hands = new JsonArray();
        for (int slot = 0; slot < 36; slot++) item(slot < 9 ? hotbar : inventory, slot, player.getInventory().getItem(slot));
        int armorSlot = 0;
        for (ItemStack stack : player.getArmorSlots()) item(armor, armorSlot++, stack);
        item(hands, -1, player.getMainHandItem()); item(hands, -2, player.getOffhandItem());
        json.add("hotbar", hotbar); json.add("inventory", inventory); json.add("armor", armor); json.add("hands", hands);
        if (ticks % 20 == 0 || frame == null) knownRecipes = AIPlayerPlatform.recipes(player);
        json.add("knownRecipes", knownRecipes);
        json.addProperty("knownRecipeCountLowerBound", knownRecipes.size());
        json.addProperty("recipesTruncated", knownRecipes.size() >= 64);
        BlockHitResult hit = sight(player);
        json.addProperty("crosshairBlock", "none");
        if (hit.getType() == HitResult.Type.BLOCK) {
            json.addProperty("crosshairBlock", BuiltInRegistries.BLOCK.getKey(player.serverLevel().getBlockState(hit.getBlockPos()).getBlock()).toString());
            JsonObject pos = new JsonObject();
            pos.addProperty("x", hit.getBlockPos().getX()); pos.addProperty("y", hit.getBlockPos().getY()); pos.addProperty("z", hit.getBlockPos().getZ());
            json.add("crosshairBlockPosition", pos);
        }
        JsonArray enemies = new JsonArray(), items = new JsonArray();
        for (Entity entity : player.serverLevel().getEntities(player, player.getBoundingBox().inflate(12),
                candidate -> candidate instanceof Enemy || candidate instanceof ItemEntity)) {
            if (enemies.size() + items.size() >= 64) break;
            JsonObject entry = new JsonObject();
            entry.addProperty("entityId", entity.getId());
            entry.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
            entry.addProperty("x", entity.getX()); entry.addProperty("y", entity.getY()); entry.addProperty("z", entity.getZ());
            entry.addProperty("distance", entity.distanceTo(player));
            if (entity instanceof LivingEntity living) {
                entry.addProperty("health", living.getHealth()); entry.addProperty("visible", player.hasLineOfSight(entity)); enemies.add(entry);
                if (entity.distanceTo(player) <= 3 && player.hasLineOfSight(entity)
                        && entity.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize().dot(player.getLookAngle()) > 0.9) json.add("crosshairEntity", entry.deepCopy());
            }
            if (entity instanceof ItemEntity drop) {
                entry.addProperty("item", BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).toString());
                entry.addProperty("count", drop.getItem().getCount()); entry.addProperty("pickupReady", !drop.hasPickUpDelay()); items.add(entry);
            }
        }
        json.add("nearbyEnemies", enemies); json.add("nearbyItems", items);
        frame = new Frame(player.serverLevel(), player.getUUID(), player.position(), json.toString(), player.isAlive());
        if (!player.isAlive()) message = "AI 玩家已死亡；重新开启模块可重生，物品遵循世界死亡规则";
    }

    private static void item(JsonArray items, int slot, ItemStack stack) {
        if (stack.isEmpty()) return;
        JsonObject entry = new JsonObject();
        entry.addProperty("slot", slot); entry.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        entry.addProperty("count", stack.getCount()); items.add(entry);
    }

    private void reset(String result) {
        if (player != null) {
            player.xxa = 0; player.zza = 0; player.setJumping(false);
            if (miningPos != null) player.gameMode.handleBlockBreakAction(miningPos,
                    ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, Direction.UP, player.serverLevel().getMaxBuildHeight(), 0);
            if (eatingStarted && player.isUsingItem()) player.releaseUsingItem();
            if (action != null && "craft".equals(action.type())) {
                for (int slot = 1; slot <= 4; slot++) player.inventoryMenu.clicked(slot, 0, ClickType.QUICK_MOVE, player);
            }
        }
        action = null; miningState = null; miningPos = null; eatingStarted = false;
        route = List.of(); waypoint = 0; finished = null;
        CompletableFuture<String> completion = pending;
        pending = null;
        if (completion != null) completion.complete(result);
    }

    @Override public void close() {
        closed = true;
        manual(null);
        revision.incrementAndGet();
        UUID id = identity(owner, name);
        // While removal is queued the server can still tick this player. A stopped server may never drain its queue.
        if (!server.isRunning()) MANAGED.remove(id, this);
        server.execute(() -> {
            try {
                reset("AI 玩家已退出");
                if (player != null && server.getPlayerList().getPlayer(player.getUUID()) == player) {
                    player.inventoryMenu.removed(player);
                    server.getPlayerList().remove(player);
                    player.getTextFilter().leave();
                    player.disconnect();
                }
            } finally {
                MANAGED.remove(id, this);
                if (player != null) player.localConnection.close();
                player = null; frame = null; message = "AI 玩家已退出";
            }
        });
    }
}
