package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.core.UUIDUtil;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Metadata and bounded conversation survive stop/start; live players and tasks belong to one session. */
final class AIPlayerSession implements AutoCloseable {
    final String id;
    final String name;
    UUID account;
    final double radius;
    final AIControlConversation conversation = new AIControlConversation();
    private boolean memoryBound;
    boolean reports = true, chat;
    String modelId = "", message = "尚未启动";
    AIActor actor;
    AIControlService service;
    AICommunication communication;
    CompletableFuture<Void> joining;
    CompletableFuture<UUID> connectionAttempt;
    boolean offlineLogin;
    JsonObject lastStatus;

    AIPlayerSession(String id, String name, UUID account, double radius) {
        if (!id.matches("[0-9a-fA-F-]{36}") || !AIPlayerActor.validName(name) || radius < 4 || radius > 64 || !Double.isFinite(radius))
            throw new IllegalArgumentException("会话名称或活动半径无效。");
        this.id = UUID.fromString(id).toString(); this.name = name; this.account = account; this.radius = radius;
    }

    void start(Minecraft client, AIControlService.ModelState models) {
        if (service != null || joining != null) return;
        if (client == null || client.player == null || client.level == null) throw new IllegalStateException("请先进入游戏。");
        if (client.getSingleplayerServer() == null && needsConnection()) {
            if (!AIAccounts.available()) throw new IllegalStateException("当前加载器不支持多人账号连接。");
            offlineLogin = account == null || account.equals(UUIDUtil.createOfflinePlayerUUID(name));
            message = "正在后台连接，可关闭面板继续游戏";
            connectionAttempt = offlineLogin ? AIAccounts.connectOfflineForAI(name) : AIAccounts.connectBackground(account);
            joining = connectionAttempt.thenAccept(connectedAccount -> {
                account = connectedAccount;
                startController(client, models);
            }).whenComplete((ignored, failure) -> {
                connectionAttempt = null;
                if (failure != null) message = connectionFailure(failure);
            });
            return;
        }
        startController(client, models);
    }

    private boolean needsConnection() {
        return account == null || AIAccounts.entries().stream().noneMatch(entry -> account.equals(entry.id()));
    }

    private void startController(Minecraft client, AIControlService.ModelState models) {
        memory();
        actor = account == null ? new AIPlayerActor(client.getSingleplayerServer(), client.player.getUUID(), name, radius)
                : client.hasSingleplayerServer() && account.equals(client.getUser().getProfileId())
                ? AIClientAccount.attach(client, radius) : AIAccounts.attach(account, radius);
        try {
            service = new AIControlService(client, models, actor, conversation);
            service.useSessionModel(modelId);
            communication = new AICommunication(client, service, actor, () -> reports, () -> chat);
            joining = actor instanceof AIPlayerActor local ? local.spawn() : CompletableFuture.completedFuture(null);
            message = "正在启动";
        } catch (RuntimeException failure) {
            if (communication != null) { communication.close(); communication = null; }
            if (service != null) { service.close(); service = null; }
            if (actor != null) { actor.close(); actor = null; }
            throw failure;
        }
    }

    void tick() {
        if (joining != null) {
            if (!joining.isDone()) return;
            try { joining.join(); }
            catch (RuntimeException failure) {
                // A local actor exists before its server-side spawn completes. Never tick a failed join.
                String reason = actor instanceof AIPlayerActor ? "单人 AI 加入失败：" + failureReason(failure) : connectionFailure(failure);
                close();
                message = reason;
                return;
            }
            joining = null;
        }
        if (service == null) return;
        if (!actor.connected()) { message = "角色连接已关闭"; close(); return; }
        service.tick(); communication.tick(); message = actor.message();
    }

    JsonObject metadata() {
        JsonObject result = new JsonObject();
        result.addProperty("id", id); result.addProperty("name", name);
        result.addProperty("kind", account != null ? "account" : offlineLogin ? "offline" : "singleplayer");
        if (account != null) result.addProperty("accountId", account.toString());
        result.addProperty("radius", radius); result.addProperty("modelId", modelId);
        result.addProperty("progressReports", reports); result.addProperty("chatEnabled", chat);
        return result;
    }

    AISessionMemory memory() {
        if (!memoryBound && BasaltClient.PLATFORM != null) {
            UUID stableId = UUID.fromString(id);
            var controller = Modules.get().getByName("AIControl");
            conversation.bindMemory(controller instanceof AIControl control ? control.sessionMemory(stableId)
                    : AISessionMemory.open(BasaltClient.PLATFORM.getGameDir().resolve("basalt"), stableId));
            memoryBound = true;
        }
        return conversation.memory();
    }

    void adoptMemory(AISessionMemory memory) {
        if (memoryBound || service != null) return;
        if (!id.equals(memory.sessionId().toString())) throw new IllegalArgumentException("记忆与账号会话身份不一致。");
        conversation.bindMemory(memory); memoryBound = true;
    }

    JsonObject view() {
        JsonObject result = metadata(); result.addProperty("enabled", service != null);
        result.addProperty("connecting", connectionAttempt != null);
        result.addProperty("message", actor == null ? message : actor.message());
        result.addProperty("paused", service != null && service.isPaused()); return result;
    }

    @Override public void close() {
        if (AILocalControl.controls(this)) AILocalControl.release();
        if (connectionAttempt != null) {
            connectionAttempt.cancel(false);
            message = "已取消后台连接";
        } else if (service != null && actor.connected()) message = "会话已关闭";
        connectionAttempt = null;
        if (communication != null) { communication.close(); communication = null; }
        if (service != null) {
            service.requestEmergencyStop(); lastStatus = service.status(); service.close(); service = null;
        }
        if (actor != null) { actor.close(); actor = null; }
        if (joining != null) joining.cancel(false);
        joining = null;
        conversation.memory().flushAsync();
    }

    private static String failureReason(Throwable failure) {
        Throwable cause = failure;
        for (int i = 0; i < 8 && cause.getCause() != null; i++) cause = cause.getCause();
        String reason = cause.getMessage() == null ? "无法创建角色连接" : cause.getMessage();
        return reason.length() > 240 ? reason.substring(0, 240) + "…" : reason;
    }

    private String connectionFailure(Throwable failure) {
        String reason = failureReason(failure);
        String normalized = reason.toLowerCase(java.util.Locale.ROOT);
        if (offlineLogin && (normalized.contains("verify") || normalized.contains("invalid session")
                || normalized.contains("authenticat") || normalized.contains("正版")
                || normalized.contains("验证用户名") || normalized.contains("离线登录"))) {
            return "服务器拒绝离线登录。请在“玩家会话”中选择“添加后台账号”，使用已登录的账号。";
        }
        return "后台连接失败：" + reason;
    }
}
