package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.StringSetting;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.theme.Lang;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Owns separately selectable AI sessions for integrated players and connected account identities. */
public final class AIPlayer extends Module {
    private final StringSetting playerName = new StringSetting("玩家名称 / Player name", "BasaltAI");
    private final DoubleSetting radius = new DoubleSetting("任务活动半径 / Task radius", 32, 4, 64, 1);
    private final Map<String, AIPlayerSession> sessions = new LinkedHashMap<>();
    private final AISessionMemory emptyWorkspaceMemory = AISessionMemory.inMemory();
    private String selectedId = "";
    // Selected-session aliases preserve the existing command and optional web-panel target.
    private AIActor actor;
    private AIControlService service;
    private CompletableFuture<Void> joining;
    private AIControlServer panel;
    private AIControlService panelService;
    final BooleanSetting progressReports = new BooleanSetting("本机工作汇报 / Local progress reports", true, null, value -> updateCommunication());
    final BooleanSetting chatEnabled = new BooleanSetting("AI 聊天 / AI chat", false, null, value -> updateCommunication());
    private boolean selecting;

    public AIPlayer() {
        super("AIPlayer", "AI 玩家", "通过独立会话分别操控多个玩家或账号，每个会话拥有自己的对话、任务和状态。", Category.Misc);
        addSetting(playerName); addSetting(radius); addSetting(progressReports); addSetting(chatEnabled);
    }

    private String nextPlayerName(List<AIAccounts.Entry> accounts) {
        String base = AIPlayerActor.validName(playerName.get()) ? playerName.get() : "BasaltAI";
        for (int suffix = 1; suffix < 1000; suffix++) {
            String tail = suffix == 1 ? "" : Integer.toString(suffix);
            String candidate = base.substring(0, Math.min(base.length(), 16 - tail.length())) + tail;
            boolean usedBySession = sessions.values().stream().anyMatch(session -> session.name.equalsIgnoreCase(candidate));
            boolean usedByAccount = accounts.stream().anyMatch(account -> account.name().equalsIgnoreCase(candidate));
            if (!usedBySession && !usedByAccount) return candidate;
        }
        throw new IllegalStateException("无法生成未使用的 AI 玩家名称。");
    }

    @Override public void onEnable() {
        if (mc == null || mc.level == null) return;
        try {
            discoverAccounts();
            AIPlayerSession current = visibleSelected();
            if (current == null) return;
            selectSession(current.id);
            start(current);
        }
        catch (RuntimeException failure) { reject(failure.getMessage()); }
    }

    private void start(AIPlayerSession session) {
        AIControl control = (AIControl) Modules.get().getByName("AIControl");
        if (session.account != null && session.account.equals(mc.getUser().getProfileId()) && control.isEnabled()) control.disable();
        session.start(mc, control.sharedModels()); syncSelected();
    }

    @EventHandler public void tick(TickEvent.Post event) {
        if (SessionIsolation.isBackgroundContext()) return;
        if (mc.level == null || mc.player == null) {
            if (hasAccountSessions()) return;
            onDisable(); return;
        }
        if (sessions.isEmpty()) return;
        for (AIPlayerSession session : List.copyOf(sessions.values())) {
            try { session.tick(); }
            catch (RuntimeException failure) {
                BasaltClient.LOG.warn("AI session stopped ({})", failure.getClass().getSimpleName());
                session.message = "此会话已停止，请检查角色连接与名称后重试。"; session.close();
            }
        }
        syncSelected();
        AIControl.syncAccountMouse();
    }

    private void syncSelected() {
        AIPlayerSession session = visibleSelected();
        actor = session == null ? null : session.actor; service = session == null ? null : session.service; joining = session == null ? null : session.joining;
        if (panelService == service) return;
        if (panel != null) { panel.close(); panel = null; }
        panelService = service;
        if (service != null) {
            panel = new AIControlServer(service, 8766);
            try { panel.start(); } catch (Exception failure) { panel.close(); panel = null; }
        }
    }

    private void updateCommunication() {
        if (selecting) return;
        AIPlayerSession session = visibleSelected();
        if (session == null) return;
        boolean chatChanged = session.chat != chatEnabled.get();
        session.reports = progressReports.get(); session.chat = chatEnabled.get();
        if (chatChanged && session.communication != null) session.communication.settingsChanged();
    }

    private UUID foregroundAccount() {
        return AIAccounts.entries().stream().filter(AIAccounts.Entry::foreground).map(AIAccounts.Entry::id).findFirst().orElse(null);
    }

    /** Discover identities without connecting, enabling a controller, or moving a task. */
    void discoverAccounts() {
        if (mc == null || mc.player == null || mc.level == null) return;
        var control = (AIControl) Modules.get().getByName("AIControl");
        List<AIAccounts.Entry> accounts = AIAccounts.entries();
        if (mc.hasSingleplayerServer()) accounts = List.of(new AIAccounts.Entry(mc.getUser().getProfileId(), mc.getUser().getName(), true, true));
        for (AIAccounts.Entry account : accounts) {
            AIPlayerSession known = sessions.values().stream().filter(session -> account.id().equals(session.account)).findFirst().orElse(null);
            if (known == null && sessions.size() < 8) {
                String id = UUID.randomUUID().toString();
                if (account.foreground() && control != null) id = control.memory().state().get("sessionId").getAsString();
                known = new AIPlayerSession(id, account.name(), account.id(), radius.get());
                if (account.foreground() && control != null) {
                    known.adoptMemory(control.memory()); known.modelId = control.accountModelId();
                }
                sessions.put(known.id, known);
            }
            if (known != null && selectedId.isEmpty()) selectSession(known.id);
        }
    }

    private List<AIPlayerSession> visibleSessions() { return List.copyOf(sessions.values()); }

    static List<AIPlayerSession> localSessions() {
        if (!Modules.initialized() || !(Modules.get().getByName("AIPlayer") instanceof AIPlayer ai)) return List.of();
        return ai.sessions.values().stream().filter(s -> s.actor instanceof AIPlayerActor local
                && s.service != null && s.joining == null && local.frame() != null && local.frame().alive()
                && local.belongsTo(ai.mc.getSingleplayerServer())).toList();
    }

    private AIPlayerSession visibleSelected() {
        AIPlayerSession current = sessions.get(selectedId);
        return current != null ? current : visibleSessions().stream().findFirst().orElse(null);
    }

    JsonArray sessionViews() {
        JsonArray result = new JsonArray();
        UUID foreground = mc != null && mc.player != null ? mc.getUser().getProfileId() : foregroundAccount();
        for (AIPlayerSession session : visibleSessions()) {
            JsonObject view = session.view(); view.addProperty("foreground", session.account != null && session.account.equals(foreground)); result.add(view);
        }
        return result;
    }
    String selectedSessionId() { AIPlayerSession session = visibleSelected(); return session == null ? "" : session.id; }
    boolean selectedEnabled() { AIPlayerSession session = visibleSelected(); return session != null && (session.service != null || session.connectionAttempt != null); }

    void selectSession(String id) {
        AIPlayerSession session = sessions.get(id);
        if (session == null) throw new IllegalArgumentException("会话不存在。");
        selectedId = id; selecting = true;
        try { progressReports.set(session.reports); chatEnabled.set(session.chat); }
        finally { selecting = false; }
        syncSelected();
    }

    String addSession(String name, UUID account, double range) {
        if (sessions.size() >= 8) throw new IllegalArgumentException("最多保留 8 个 AI 会话。");
        if (sessions.values().stream().anyMatch(session -> account != null ? account.equals(session.account) : session.account == null && session.name.equalsIgnoreCase(name)))
            throw new IllegalArgumentException("这个玩家或账号已经有 AI 会话。");
        AIPlayerSession session = new AIPlayerSession(UUID.randomUUID().toString(), name, account, range);
        sessions.put(session.id, session); selectSession(session.id); return session.id;
    }

    String selectOrCreateAccountSession(String name, UUID account, double range) {
        if (account == null) throw new IllegalArgumentException("缺少账号身份。");
        AIPlayerSession existing = sessions.values().stream()
                .filter(session -> account.equals(session.account)).findFirst().orElse(null);
        // A failed or cancelled name-based attempt already owns the conversation for this offline identity.
        if (existing == null && account.equals(net.minecraft.core.UUIDUtil.createOfflinePlayerUUID(name))) {
            existing = sessions.values().stream().filter(session -> session.account == null && session.offlineLogin
                    && name.equalsIgnoreCase(session.name)).findFirst().orElse(null);
            if (existing != null) existing.account = account;
        }
        if (existing != null) {
            selectSession(existing.id);
            return existing.id;
        }
        return addSession(name, account, range);
    }

    void removeSession(String id) {
        AIPlayerSession session = sessions.remove(id);
        if (session != null) session.close();
        if (id.equals(selectedId)) {
            selectedId = "";
            AIPlayerSession next = visibleSessions().stream().findFirst().orElse(null);
            if (next != null) selectSession(next.id);
        }
        syncSelected();
    }

    public void setSessionEnabled(boolean value) {
        AIPlayerSession session = visibleSelected();
        if (session == null) throw new IllegalStateException("请先选择一个账号会话。");
        if (!value) { session.close(); syncSelected(); return; }
        if (!isEnabled()) { enable(); return; }
        start(session);
    }

    JsonObject sessionStatus(AIControlService fallback) {
        AIPlayerSession session = visibleSelected();
        JsonObject result = session != null && session.service != null ? session.service.status() : fallback.status();
        if (session == null) {
            result.addProperty("enabled", false);
            result.addProperty("actorMessage", "请先选择账号会话");
            result.addProperty("actorName", ""); result.addProperty("sessionId", "");
            result.add("memory", emptyWorkspaceMemory.state()); result.add("conversation", new JsonArray());
        }
        if (session != null && session.service == null && session.lastStatus != null) {
            for (String key : List.of("snapshot", "task", "queue", "history", "conversation")) {
                if (session.lastStatus.has(key)) result.add(key, session.lastStatus.get(key).deepCopy());
            }
        }
        if (session != null && session.service == null && !session.modelId.isEmpty()) {
            for (var value : result.getAsJsonArray("models")) {
                JsonObject model = value.getAsJsonObject();
                if (!model.get("id").getAsString().equals(session.modelId)) continue;
                model.entrySet().stream().filter(entry -> !entry.getKey().equals("id") && !entry.getKey().equals("name"))
                        .forEach(entry -> result.add(entry.getKey(), entry.getValue().deepCopy()));
                result.addProperty("activeModelId", session.modelId); break;
            }
        }
        if (session != null) {
            result.addProperty("connecting", session.connectionAttempt != null);
            result.addProperty("enabled", session.service != null); result.addProperty("actorMessage", session.actor == null ? session.message : session.actor.message());
            fallback.protectMemory(session.memory());
            result.add("memory", session.memory().state());
            result.add("conversation", session.conversation.snapshot());
            result.addProperty("actorName", session.name); result.addProperty("sessionId", session.id);
            result.addProperty("progressReports", session.reports); result.addProperty("chatEnabled", session.chat);
        } else {
            result.addProperty("progressReports", progressReports.get()); result.addProperty("chatEnabled", chatEnabled.get());
        }
        result.add("sessions", sessionViews()); result.addProperty("accountSupport", AIAccounts.available());
        result.addProperty("foreground", session != null && session.account != null && mc != null && mc.player != null && session.account.equals(mc.getUser().getProfileId()));
        List<AIAccounts.Entry> connected = AIAccounts.entries();
        result.addProperty("nextPlayerName", nextPlayerName(connected));
        JsonArray accounts = new JsonArray();
        for (AIAccounts.Entry entry : connected) {
            JsonObject account = new JsonObject(); account.addProperty("id", entry.id().toString()); account.addProperty("name", entry.name());
            account.addProperty("foreground", entry.foreground()); account.addProperty("ready", entry.ready()); accounts.add(account);
        }
        result.add("accounts", accounts); return result;
    }

    JsonObject selectModel(String id) {
        AIPlayerSession session = visibleSelected();
        if (session == null) return new JsonObject();
        if (session.service == null) { session.modelId = id; return null; }
        JsonObject result = session.service.useSessionModel(id); if (!result.has("error")) session.modelId = id; return result;
    }

    public JsonObject captureSessions() {
        JsonObject result = new JsonObject(); result.addProperty("selected", selectedId);
        JsonArray entries = new JsonArray(); sessions.values().forEach(session -> entries.add(session.metadata())); result.add("sessions", entries); return result;
    }

    public void restoreSessions(JsonObject root) {
        if (root == null || !root.has("sessions") || !root.get("sessions").isJsonArray() || !sessions.isEmpty()) return;
        for (var value : root.getAsJsonArray("sessions")) {
            if (sessions.size() >= 8) break;
            try {
                JsonObject entry = value.getAsJsonObject();
                AIPlayerSession session = new AIPlayerSession(entry.get("id").getAsString(), entry.get("name").getAsString(),
                        entry.has("accountId") ? UUID.fromString(entry.get("accountId").getAsString()) : null, entry.get("radius").getAsDouble());
                session.offlineLogin = entry.has("kind") && "offline".equals(entry.get("kind").getAsString());
                session.modelId = entry.has("modelId") && entry.get("modelId").getAsString().matches("[0-9a-fA-F-]{36}") ? entry.get("modelId").getAsString() : "";
                session.reports = !entry.has("progressReports") || entry.get("progressReports").getAsBoolean();
                session.chat = entry.has("chatEnabled") && entry.get("chatEnabled").getAsBoolean();
                if (sessions.values().stream().noneMatch(existing -> session.account != null ? session.account.equals(existing.account) : existing.account == null && existing.name.equalsIgnoreCase(session.name))) sessions.putIfAbsent(session.id, session);
            } catch (RuntimeException invalid) { /* A malformed session does not discard the others. */ }
        }
        String preferred = root.has("selected") ? root.get("selected").getAsString() : "";
        selectedId = sessions.containsKey(preferred) ? preferred : sessions.keySet().stream().findFirst().orElse("");
        AIPlayerSession selected = sessions.get(selectedId);
        if (selected != null) selectSession(selectedId);
    }

    private void reject(String text) {
        NotificationManager.error(Lang.get("AI 玩家", "AI player"), text == null ? "无法启动会话。" : text);
        if (mc.player != null) CommandManager.addChatMessage(text == null ? "无法启动会话。" : text);
    }
    public void pause(boolean paused) { if (service != null) service.requestPause(paused); }
    public void stopTask() { if (service != null) service.requestEmergencyStop(); }
    public String status() {
        AIPlayerSession session = visibleSelected();
        return session == null ? "没有 AI 账号会话" : session.name + " · " + session.message;
    }
    AIControlService workspaceService() { AIPlayerSession session = visibleSelected(); return session == null ? null : session.service; }
    AISessionMemory memory() { AIPlayerSession session = visibleSelected(); return session == null ? emptyWorkspaceMemory : session.memory(); }
    public boolean hasAccountSessions() { return sessions.values().stream().anyMatch(session ->
            session.account != null && session.service != null || session.connectionAttempt != null || session.joining != null); }
    public static void foregroundAccountChanged(UUID id) {
        if (!Modules.initialized() || !(Modules.get().getByName("AIPlayer") instanceof AIPlayer players)) return;
        // Rendering an account does not replace its identity, controller, or selected workspace.
        players.discoverAccounts(); players.syncSelected();
    }

    static AIControlService foregroundService() {
        if (!Modules.initialized() || !(Modules.get().getByName("AIPlayer") instanceof AIPlayer players)) return null;
        return players.sessions.values().stream().filter(session -> session.service != null && session.actor != null && session.actor.controlsForeground())
                .map(session -> session.service).findFirst().orElse(null);
    }
    public static void shutdownActive() {
        if (Modules.initialized() && Modules.get().getByName("AIPlayer") instanceof AIPlayer ai) ai.onDisable();
    }
    public static CompletableFuture<?> flushMemories() {
        if (!Modules.initialized() || !(Modules.get().getByName("AIPlayer") instanceof AIPlayer ai)) return CompletableFuture.completedFuture(true);
        return CompletableFuture.allOf(ai.sessions.values().stream().map(session -> AIControl.requireSaved(session.conversation.memory())).toArray(CompletableFuture<?>[]::new));
    }
    @Override public void onDisable() {
        AILocalControl.release();
        if (panel != null) { panel.close(); panel = null; }
        sessions.values().forEach(AIPlayerSession::close); actor = null; service = null; joining = null; panelService = null;
        AIControl.syncAccountMouse();
    }
}
