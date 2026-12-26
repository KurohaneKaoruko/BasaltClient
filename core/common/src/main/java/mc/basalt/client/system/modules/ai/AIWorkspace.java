package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.modules.Modules;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native GUI access to the same controllers and model library used by the optional web panels. */
public final class AIWorkspace implements AutoCloseable {
    private final AIControl control;
    private final AIPlayer player;
    private final AIControlService settings;
    private final ExecutorService connectionTests = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Basalt-AI-Connection-Test");
        thread.setDaemon(true);
        return thread;
    });

    public AIWorkspace() {
        this((AIControl) Modules.get().getByName("AIControl"), (AIPlayer) Modules.get().getByName("AIPlayer"));
    }

    AIWorkspace(AIControl control, AIPlayer player) {
        this.control = control;
        this.player = player;
        settings = new AIControlService(null, control.sharedModels());
    }

    private AIControlService controller(boolean additionalPlayer) {
        return additionalPlayer ? player.workspaceService() : control.workspaceService();
    }

    public JsonObject status(boolean additionalPlayer) {
        if (additionalPlayer) player.discoverAccounts();
        AIControlService controller = controller(additionalPlayer);
        JsonObject result = additionalPlayer ? player.sessionStatus(settings) : (controller == null ? settings : controller).status();
        if (!additionalPlayer) result.addProperty("enabled", control.isEnabled());
        if (!additionalPlayer && controller == null) {
            String selectedModel = control.accountModelId();
            if (!selectedModel.isEmpty()) {
                JsonObject selected = settings.useSessionModel(selectedModel);
                if (!selected.has("error")) result = selected;
            }
            result.add("memory", control.memory().state());
            result.add("conversation", control.conversation());
        }
        if (!additionalPlayer) result.addProperty("sessionId", control.accountSessionId());
        result.addProperty("controlTarget", additionalPlayer ? "ai_player" : "local_player");
        result.addProperty("progressReports", additionalPlayer ? player.progressReports.get() : control.progressReports.get());
        result.addProperty("chatEnabled", additionalPlayer ? player.chatEnabled.get() : control.chatEnabled.get());
        return result;
    }

    public void setEnabled(boolean additionalPlayer, boolean enabled) {
        if (additionalPlayer) player.setSessionEnabled(enabled); else control.setEnabled(enabled);
        ConfigManager.save();
    }

    public void communication(boolean additionalPlayer, boolean progressReports, boolean chatEnabled) {
        if (additionalPlayer) { player.progressReports.set(progressReports); player.chatEnabled.set(chatEnabled); }
        else { control.progressReports.set(progressReports); control.chatEnabled.set(chatEnabled); }
        ConfigManager.save();
    }

    public JsonObject send(boolean additionalPlayer, String message, boolean newTask, boolean autonomous) {
        AIControlService controller = controller(additionalPlayer);
        if (controller == null) return unavailable();
        if (message == null || message.isBlank() || message.length() > 2000) return error("消息须为 1–2000 字。");
        return controller.sendMessage(message.strip(), newTask ? "task" : "auto", autonomous);
    }

    public JsonObject pause(boolean additionalPlayer, boolean paused) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.requestPause(paused);
    }

    public JsonObject script(boolean additionalPlayer, String kind, int radius, int limit, int seconds) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.submitScript(kind, radius, limit, seconds);
    }

    public JsonObject script(boolean additionalPlayer, String kind, int radius, int limit, int seconds, JsonObject mining) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.submitScript(kind, radius, limit, seconds, mining);
    }

    public JsonObject miningCatalog() { return settings.miningCatalog(); }

    public JsonObject executionMode(boolean additionalPlayer, String mode) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.executionMode(mode);
    }

    public JsonObject stop(boolean additionalPlayer) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.requestEmergencyStop();
    }

    public JsonObject confirm(boolean additionalPlayer, String taskId) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.confirm(taskId);
    }

    private AISessionMemory memory(boolean additionalPlayer) {
        AISessionMemory memory = additionalPlayer ? player.memory() : control.memory();
        settings.protectMemory(memory); return memory;
    }

    public JsonObject compaction(boolean additionalPlayer, String mode, int contextCharacters, int turns) {
        return memory(additionalPlayer).configureCompaction(mode, contextCharacters, turns)
                ? status(additionalPlayer) : error("压缩阈值无效：上下文 4000–128000 字符，对话次数 1–1000。");
    }

    public JsonObject compaction(boolean additionalPlayer, String mode, int contextCharacters, int turns, int tokenThreshold) {
        return memory(additionalPlayer).configureCompaction(mode, contextCharacters, turns, tokenThreshold)
                ? status(additionalPlayer) : error("请将字符设为 4000–128000，输入 Token 设为 512–2000000，对话次数设为 1–1000。");
    }

    public JsonObject compactNow(boolean additionalPlayer) {
        memory(additionalPlayer).compactNow(); return status(additionalPlayer);
    }

    public JsonObject saveNote(boolean additionalPlayer, String id, String text) {
        String noteId = id == null || id.isBlank() ? java.util.UUID.randomUUID().toString() : id;
        return memory(additionalPlayer).putNote(noteId, text) ? status(additionalPlayer) : error("记忆须为 1–1000 字，最多保留 16 条。");
    }

    public JsonObject removeNote(boolean additionalPlayer, String id) {
        return memory(additionalPlayer).removeNote(id) ? status(additionalPlayer) : error("这条记忆不存在。");
    }

    public JsonObject saveChecklistStep(boolean additionalPlayer, String taskId, String stepId, String text) {
        String id = stepId == null || stepId.isBlank() ? java.util.UUID.randomUUID().toString() : stepId;
        return memory(additionalPlayer).putChecklistStep(taskId, id, text, false, "")
                ? status(additionalPlayer) : error("清单项目须为 1–280 字，每个任务最多 48 项。");
    }

    public JsonObject checkStep(boolean additionalPlayer, String taskId, String stepId, boolean complete) {
        return memory(additionalPlayer).setStepCompleted(taskId, stepId, complete) ? status(additionalPlayer) : error("找不到这个清单项目。");
    }

    public JsonObject continueTask(boolean additionalPlayer, String taskId, boolean autonomous) {
        AIControlService controller = controller(additionalPlayer);
        return controller == null ? unavailable() : controller.continueTask(taskId, autonomous);
    }

    public JsonObject archiveTask(boolean additionalPlayer, String taskId) {
        AIControlService controller = controller(additionalPlayer);
        if (controller != null) return controller.archiveTask(taskId);
        return memory(additionalPlayer).finishTask(taskId, "cancelled", "用户已归档此任务。")
                ? status(additionalPlayer) : error("找不到这个任务的记忆。");
    }

    public JsonObject saveModel(JsonObject draft) {
        return settings.configureModel(value(draft, "id"), value(draft, "name"), value(draft, "endpoint"),
                value(draft, "model"), value(draft, "key").toCharArray(),
                draft.has("clearKey") && draft.get("clearKey").getAsBoolean(), value(draft, "profile"),
                value(draft, "userAgent"), value(draft, "xTitle"), value(draft, "httpReferer"),
                value(draft, "extraHeaderName"), value(draft, "extraHeaderValue"), value(draft, "protocol"));
    }

    public CompletableFuture<JsonObject> testModel(JsonObject draft) {
        JsonObject captured = draft.deepCopy();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return settings.testModel(value(captured, "id"), value(captured, "endpoint"), value(captured, "model"),
                        value(captured, "key").toCharArray(), value(captured, "profile"), value(captured, "userAgent"),
                        value(captured, "xTitle"), value(captured, "httpReferer"), value(captured, "extraHeaderName"),
                        value(captured, "extraHeaderValue"), value(captured, "protocol"));
            } finally { captured.remove("key"); }
        }, connectionTests);
    }

    public JsonObject selectModel(String id) { return selectModel(false, id); }
    public JsonObject selectModel(boolean additionalPlayer, String id) {
        if (!additionalPlayer) {
            AIControlService controller = control.workspaceService();
            JsonObject result = controller == null ? settings.useSessionModel(id) : controller.useSessionModel(id);
            if (!result.has("error")) {
                control.accountModelId(id);
                ConfigManager.save();
            }
            return result;
        }
        JsonObject result = player.selectModel(id); ConfigManager.save(); return result == null ? status(true) : result;
    }
    public void selectSession(String id) { player.selectSession(id); ConfigManager.save(); }
    public String addSession(String name, String account, double radius) {
        String id = player.addSession(name, account.isBlank() ? null : java.util.UUID.fromString(account), radius); ConfigManager.save(); return id;
    }
    public void startAccountSession(java.util.UUID accountId, double radius) {
        // Resolve again on click. The foreground may have changed since the last render.
        AIAccounts.Entry connected = AIAccounts.entries().stream().filter(entry -> entry.id().equals(accountId)).findFirst().orElse(null);
        String name;
        if (connected != null) {
            if (!connected.ready()) throw new IllegalStateException("请选择已就绪的账号。");
            name = connected.name();
        } else {
            AIAccounts.ManagedEntry saved = AIAccounts.managedAccounts().stream().filter(entry -> entry.id().equals(accountId))
                    .findFirst().orElseThrow(() -> new IllegalStateException("该账号已不在账户列表中。"));
            if (!saved.canConnect()) throw new IllegalStateException(saved.connectionHint());
            name = saved.name();
        }
        player.selectOrCreateAccountSession(name, accountId, radius);
        setEnabled(true, true);
        if (!player.selectedEnabled()) throw new IllegalStateException(player.status());
    }
    public void removeSession(String id) { player.removeSession(id); ConfigManager.save(); }
    public JsonObject removeModel(String id) { return settings.removeModel(id); }
    public JsonObject scope(String mode, List<String> fields) { return settings.updateGameAccessScope(mode, fields); }

    private static String value(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }

    private static JsonObject unavailable() { return error("请先在 AI 页面启动所选账号会话。"); }
    private static JsonObject error(String message) {
        JsonObject result = new JsonObject();
        result.addProperty("ok", false);
        result.addProperty("error", message);
        return result;
    }

    @Override public void close() {
        connectionTests.shutdownNow();
        settings.close();
    }
}
