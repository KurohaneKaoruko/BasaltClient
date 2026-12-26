package mc.basalt.client.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIWorkspace;
import mc.basalt.client.system.modules.ai.AIAccounts;
import mc.basalt.client.system.modules.ai.AIClientPresets;
import mc.basalt.client.ui.renderer.UiPanelLayout;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Native AI workspace rendered with the same canvas, typography and input as the other GUI pages. */
public final class AIWorkspaceScreen extends IndependentUiScreen {
    private static final int TEXT = 0xFFF0F0F5, MUTED = 0xFF9699AB, QUIET = 0xFF686C80;
    private static final int PANEL = 0xFF1B1C24, BORDER = 0xFF2A2B36, ERROR = 0xFFF09AA6;
    private enum View { CHAT, SCRIPTS, STATE, MODELS, SCOPE, MEMORY, SESSIONS }
    private AIWorkspace workspace;
    private boolean autonomous = true, newTask, advanced, deleteModel, addingBackground, choosingSession;
    private int clientPresetIndex;
    private View view = View.CHAT;
    private String messageDraft = "";
    private final Map<String, String> sessionDrafts = new LinkedHashMap<>();
    private String currentSession = "", sessionName, sessionRadius = "32", removingSession = "";
    private float sessionsScroll, accountScroll;
    private UiPanelLayout.Box accountChoices;
    private float memoryScroll;
    private float scriptScroll;
    private final Map<String, AIScriptTaskPanel> scriptPanels = new LinkedHashMap<>();
    private final Set<String> selectedOres = new LinkedHashSet<>();
    private JsonArray oreCatalog;
    private String oreSearch = "", baseX = "", baseY = "", baseZ = "", baseDimension = "";
    private String storageRadius = "8", miningMinY = "-64", miningMaxY = "319";
    private int orePage;
    private final Map<String, JsonObject> miningDrafts = new LinkedHashMap<>();
    private String memorySession = "", noteId = "", noteText = "", checklistTask = "", checklistText = "";
    private String contextThreshold = "24000", turnThreshold = "12", tokenThreshold = "8000";
    private final Map<String, String> model = new LinkedHashMap<>();
    private record MessageLines(String text, List<String> lines) { }
    private final Map<Long, MessageLines> conversationLines = new LinkedHashMap<>();
    private float conversationWidth;
    private JsonObject state = new JsonObject();
    private String notice = "";
    private boolean error;
    private long refreshed;
    private float chatScroll, stateScroll, modelScroll, modelsScroll, scopeScroll;
    private UiPanelLayout.Box body, chatBox, modelList, editor;
    private CompletableFuture<JsonObject> testing;
    private String testedId;

    public AIWorkspaceScreen(Screen parent) {
        this(parent, true);
    }

    public static void openAccount(Screen parent, UUID accountId) {
        AIWorkspace setup = new AIWorkspace();
        try {
            setup.startAccountSession(accountId, 32);
        } finally {
            setup.close();
        }
        Minecraft.getInstance().setScreen(new AIWorkspaceScreen(parent, true));
    }

    /** Retained constructor for old commands; both former modes now open the account workspace. */
    public AIWorkspaceScreen(Screen parent, boolean ignoredLegacyMode) {
        super(Page.AI, parent);
        freshModel();
    }

    @Override protected void init() {
        super.init();
        if (workspace == null) workspace = new AIWorkspace();
        refresh();
    }

    @Override public void tick() {
        if (page() != Page.AI || workspace == null) return;
        if (System.nanoTime() - refreshed > 250_000_000L) refresh();
        if (testing != null && testing.isDone()) {
            try {
                JsonObject result = testing.join();
                if (testedId.equals(value(model, "id"))) feedback(result, tr("连接成功", "Connection successful"));
            } catch (RuntimeException failure) { notice = tr("连接测试已取消或失败", "Connection test cancelled or failed"); error = true; }
            testing = null;
        }
    }

    private void refresh() {
        state = workspace.status(true);
        String session = value(state, "sessionId");
        if (!session.equals(currentSession)) {
            if (!currentSession.isEmpty()) {
                sessionDrafts.put(currentSession, messageDraft);
                miningDrafts.put(currentSession, miningDraft());
            }
            currentSession = session;
            messageDraft = session.isEmpty() ? "" : sessionDrafts.getOrDefault(session, "");
            restoreMiningDraft(miningDrafts.get(session));
            conversationLines.clear(); chatScroll = stateScroll = scriptScroll = 0;
        }
        String memoryKey = session;
        if (!memoryKey.equals(memorySession)) {
            memorySession = memoryKey; noteId = noteText = checklistTask = checklistText = ""; memoryScroll = 0;
            JsonObject compression = object(object(object(state, "memory"), "compaction"), "settings");
            contextThreshold = compression.has("contextCharacters") ? value(compression, "contextCharacters") : "24000";
            tokenThreshold = compression.has("tokenThreshold") ? value(compression, "tokenThreshold") : "8000";
            turnThreshold = compression.has("turnThreshold") ? value(compression, "turnThreshold") : "12";
        }
        refreshed = System.nanoTime();
    }

    private static String tr(String zh, String en) { return Lang.get(zh, en); }
    private static String value(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }
    private static String value(Map<String, String> object, String key) { return object.getOrDefault(key, ""); }
    private static boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() && object.get(key).getAsBoolean();
    }
    private static JsonObject object(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonObject() ? object.getAsJsonObject(key) : new JsonObject();
    }
    private static JsonArray array(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonArray() ? object.getAsJsonArray(key) : new JsonArray();
    }
    private int accent() { return ThemeManager.get().accent(); }

    @Override protected void renderAi() {
        if (workspace == null) return;
        var panel = panelLayout();
        float x = panel.contentX(), y = panel.top(), w = panel.contentWidth();
        String selectedAccount = value(state, "actorName");
        String accountLabel = selectedAccount.isEmpty() ? tr("选择账号会话", "Choose account session")
                : selectedAccount + "  ·  " + (flag(state, "foreground") ? tr("当前画面", "On screen") : tr("独立会话", "Separate session"));
        button("ai-account-selector", accountLabel + (choosingSession ? "  ▲" : "  ▼"), x, y, w - 132, 30, choosingSession,
                () -> { clearTextFocus(); choosingSession = !choosingSession; });
        boolean connecting = flag(state, "connecting");
        boolean enabled = flag(state, "enabled") || connecting;
        button("ai-enabled", connecting ? tr("取消连接", "Cancel login") : enabled ? tr("停止此会话", "Stop session") : tr("启动此会话", "Start session"),
                x + w - 118, y, 118, 30, !enabled, () -> {
                     if (currentSession.isEmpty()) {
                        view = View.SESSIONS;
                         notice = tr("请先在左上角选择账号，或新建角色会话。", "Choose an account above or create a character session first.");
                        error = false;
                        return;
                    }
                     sessionAction(() -> workspace.setEnabled(true, !enabled));
                });
        float tabX = x, tabY = y + 42;
        for (View tab : View.values()) {
            String label = switch (tab) {
                case CHAT -> tr("对话", "Chat"); case STATE -> tr("状态与队列", "State & queue");
                case SCRIPTS -> tr("脚本任务", "Scripts");
                case MODELS -> tr("模型连接", "Models"); case SCOPE -> tr("读取范围", "Context");
                case MEMORY -> tr("记忆与清单", "Memory & tasks");
                case SESSIONS -> tr("账号会话", "Accounts");
            };
            float width = typeface.width(label, 11) + 22;
            if (tabX > x && tabX + width > x + w) { tabX = x; tabY += 32; }
            View destination = tab;
            button("ai-view:" + tab, label, tabX, tabY, width, 26, view == tab, () -> {
                clearTextFocus(); view = destination; notice = ""; deleteModel = false;
            });
            tabX += width + 5;
        }
        float controlsY = tabY + 36;
        button("ai-progress-reports", tr("本机汇报", "Local reports") + (flag(state, "progressReports") ? "  ✓" : ""), x, controlsY, 150, 26, flag(state, "progressReports"),
                () -> { workspace.communication(true, !flag(state, "progressReports"), flag(state, "chatEnabled")); refresh(); });
        button("ai-public-chat", ("script".equals(value(state, "executionMode")) ? tr("脚本：禁用模型聊天", "Scripts: no model chat") : tr("AI 聊天", "AI chat")) + (flag(state, "chatEnabled") ? "  ✓" : ""), x + 157, controlsY, 140, 26, flag(state, "chatEnabled"),
                () -> { workspace.communication(true, flag(state, "progressReports"), !flag(state, "chatEnabled")); refresh(); });
        hoverHint(tr("仅在本机左下角简要汇报；详细动作与决策说明保留在面板。", "Brief progress in your local chat only. The panel keeps detailed actions and decision explanations."), x, controlsY, 150, 26);
        hoverHint(tr("仅 LLM 模式允许由模型决定是否公开回复；脚本模式始终禁止读取聊天和发送模型回复。", "Model chat is available only in LLM mode. Script mode never reads chat or sends model replies."), x + 157, controlsY, 140, 26);
        body = new UiPanelLayout.Box(x, controlsY + 38, w, Math.max(80, panel.bottom() - controlsY - 63));
        switch (view) {
            case CHAT -> chat(); case STATE -> stateView(); case MODELS -> models(); case SCOPE -> scope();
            case SESSIONS -> sessions();
            case MEMORY -> memory();
            case SCRIPTS -> scripts();
        }
        String hint = notice.isEmpty() ? view == View.SCRIPTS || "script".equals(value(state, "executionMode"))
                ? tr("本地固定任务 · 无 API Key、无模型请求 · 停止后才可切换 LLM", "Local fixed tasks · No API key or model requests · Stop before switching to LLM") : view == View.CHAT
                ? tr("Enter 发送  ·  消息与选定观察将发送给当前模型", "Enter to send  ·  Messages and selected context go to the active model")
                : tr("模型库与读取范围共用；每个 AI 会话可选择自己的模型", "Shared model library and context; each AI session can select its own model") : notice;
        fit(hint, x, panel.bottom() - 16, w, 10, error && !notice.isEmpty() ? ERROR : MUTED);
        if (!notice.isEmpty()) {
            hoverHint(notice, x, panel.bottom() - 20, w, 24);
            hit("ai-notice", x, panel.bottom() - 20, w, 24, button -> {
                if (button == 0) minecraft.keyboardHandler.setClipboard(notice);
            });
        }
        if (choosingSession) accountPicker(x, y + 35, w - 132);
    }

    private void accountPicker(float x, float y, float w) {
        JsonArray sessions = array(state, "sessions");
        float available = Math.max(48, panelLayout().bottom() - y - 48);
        float listHeight = Math.min(sessions.size() * 43, available), height = listHeight + 43;
        accountScroll = clamp(accountScroll, sessions.size() * 43, listHeight);
        accountChoices = new UiPanelLayout.Box(x, y, w, listHeight);
        canvas.shadow(x, y + 4, w, height, 7, 9, 0x70000000);
        canvas.rect(x, y, w, height, 7, PANEL);
        canvas.border(x, y, w, height, 7, 1, BORDER);
        hit("ai-account-picker-block", x, y, w, height, button -> { });
        canvas.clip(x, y, w, listHeight);
        float rowY = y - accountScroll;
        for (JsonElement item : sessions) {
            JsonObject session = item.getAsJsonObject();
            String id = value(session, "id");
            String detail = flag(session, "foreground") ? tr("当前画面中的账号", "Account shown on screen") : tr("独立账号 / 角色", "Separate account / character");
            selectableRow("ai-account-choice:" + id, value(session, "name"), detail, x + 5, rowY + 4, w - 10, 39,
                    id.equals(currentSession), true, () -> { clearTextFocus(); workspace.selectSession(id); choosingSession = false; refresh(); });
            rowY += 43;
        }
        canvas.unclip(); scrollMark(accountChoices, sessions.size() * 43, accountScroll);
        button("ai-account-manage", tr("管理账号与会话…", "Manage accounts & sessions…"), x + 5, y + listHeight + 5, w - 10, 31, false,
                () -> { choosingSession = false; view = View.SESSIONS; clearTextFocus(); });
    }

    private void chat() {
        float x = body.x(), y = body.y(), w = body.width(), h = body.height();
        JsonObject task = object(state, "task");
        String summary = task.size() == 0 ? flag(state, "enabled") ? tr("等待目标", "Ready for a goal") : tr("会话尚未启动", "Session is not started")
                : taskState(value(task, "state")) + "  ·  " + value(task, "goal");
        boolean confirm = "awaiting_confirmation".equals(value(task, "state"));
        fit(summary, x + 2, y, w - (confirm ? 265 : 165), 12, TEXT);
        button("ai-pause", flag(state, "paused") ? tr("继续", "Resume") : tr("暂停", "Pause"), x + w - 150, y - 2, 70, 27, false,
                () -> feedback(workspace.pause(true, !flag(state, "paused")), tr("状态已更新", "State updated")));
        button("ai-stop", tr("急停", "Stop"), x + w - 73, y - 2, 73, 27, false,
                () -> feedback(workspace.stop(true), tr("任务已停止，队列已清空", "Task stopped and queue cleared")));
        if (confirm) button("ai-confirm", tr("确认动作", "Confirm"), x + w - 250, y - 2, 94, 27, true,
                () -> feedback(workspace.confirm(true, value(task, "id")), tr("已确认", "Confirmed")));
        String modeHint = flag(state, "foreground") ? tr("将控制当前画面中的账号；关闭 GUI 后执行，手动输入可接管。", "Controls the on-screen account after closing the GUI. Human input takes over.")
                : tr("所选账号独立行动，不接管当前画面中的角色。", "The selected account acts independently of your on-screen character.");
        JsonArray actions = array(task, "actions");
        if (confirm && actions.size() > 0) {
            int index = task.has("actionIndex") ? task.get("actionIndex").getAsInt() : 0;
            if (index >= 0 && index < actions.size()) modeHint = tr("确认下一步：", "Confirm next action: ") + actionDescription(actions.get(index).getAsJsonObject());
        }
        fit(modeHint, x + 2, y + 31, w, 10, MUTED);
        float composer = y + h - 77;
        chatBox = new UiPanelLayout.Box(x, y + 54, w, Math.max(30, composer - y - 65));
        card(chatBox);
        conversation(chatBox);
        textField("ai-message", messageDraft, tr("发送目标、补充指导，或直接提问…", "Send a goal, guidance, or a question…"),
                x, composer, w - 83, 35, 2000, false, text -> messageDraft = text);
        button("ai-send", tr("发送", "Send"), x + w - 76, composer, 76, 35, true, this::send);
        button("ai-autonomous", autonomous ? tr("自主执行  ✓", "Autonomous  ✓") : tr("逐步确认", "Confirm each step"),
                x, composer + 44, 130, 26, autonomous, () -> autonomous = !autonomous);
        button("ai-new-task", newTask ? tr("加入新任务  ✓", "New queued task  ✓") : tr("持续对话", "Ongoing conversation"),
                x + 137, composer + 44, 145, 26, newTask, () -> newTask = !newTask);
        String connection = value(state, "connection");
        fit(flag(state, "configured") ? value(state, "model") : tr("先配置模型", "Set up a model"),
                x + 298, composer + 50, w - (minecraft.level == null ? 300 : 429), 10, "multiplayer".equals(connection) ? ERROR : QUIET);
        if (minecraft.level != null) button("ai-back-to-game", tr("返回游戏", "Back to game"), x + w - 118, composer + 44, 118, 26, false,
                () -> minecraft.setScreen(null));
    }

    private void conversation(UiPanelLayout.Box box) {
        JsonArray entries = array(state, "conversation");
        if (conversationWidth != box.width()) { conversationLines.clear(); conversationWidth = box.width(); }
        var currentIds = new java.util.HashSet<Long>();
        List<List<String>> wrapped = new ArrayList<>();
        float total = 18;
        for (JsonElement entry : entries) {
            JsonObject message = entry.getAsJsonObject();
            long id = message.get("id").getAsLong(); currentIds.add(id);
            String content = value(message, "text");
            MessageLines cached = conversationLines.get(id);
            if (cached == null || !cached.text().equals(content)) {
                cached = new MessageLines(content, typeface.wrap(content, 12, box.width() - 32));
                conversationLines.put(id, cached);
            }
            List<String> lines = cached.lines();
            wrapped.add(lines); total += 29 + lines.size() * 18;
        }
        conversationLines.keySet().retainAll(currentIds);
        float maximum = Math.max(0, total - box.height());
        chatScroll = Math.min(maximum, Math.max(0, chatScroll));
        float y = box.y() + 12 - maximum + chatScroll;
        canvas.clip(box.x() + 1, box.y() + 1, box.width() - 2, box.height() - 2);
        for (int i = 0; i < entries.size(); i++) {
            JsonObject entry = entries.get(i).getAsJsonObject();
            String role = value(entry, "role");
            String name = switch (role) {
                case "user" -> tr("你", "You"); case "assistant" -> "AI";
                case "tool" -> tr("行动", "Action"); default -> tr("状态", "Status");
            };
            List<String> lines = wrapped.get(i);
            float entryHeight = 29 + lines.size() * 18;
            if (y + entryHeight >= box.y() && y < box.y() + box.height()) {
                text(name, box.x() + 14, y, 10, role.equals("user") ? accent() : QUIET);
                float lineY = y + 19;
                for (String line : lines) { text(line, box.x() + 14, lineY, 12, role.equals("tool") ? MUTED : TEXT); lineY += 18; }
            }
            y += entryHeight;
        }
        if (entries.isEmpty()) {
            text(tr("从一个目标开始", "Start with a goal"), box.x() + 20, box.y() + 20, 17, TEXT);
            List<String> lines = typeface.wrap(tr("先选择并启动账号会话，再告诉它要做什么。任务只使用这个账号的角色、背包与位置；若账号显示在当前画面，关闭界面后由 AI 执行。", "Select and start an account session, then give it a goal. It uses only that account's character, inventory and position. For the on-screen account, close the GUI to execute."), 12, box.width() - 44);
            float lineY = box.y() + 56;
            for (String line : lines) { text(line, box.x() + 20, lineY, 12, MUTED); lineY += 20; }
        }
        canvas.unclip();
        scrollMark(box, total, maximum - chatScroll);
    }

    private void send() {
        String message = messageDraft;
        if (message.isBlank()) { notice = tr("先输入消息或目标", "Enter a message or goal first"); error = true; return; }
        JsonObject result = workspace.send(true, message, newTask, autonomous);
        if (!result.has("error")) {
            messageDraft = ""; clearTextFocus(); chatScroll = 0;
        }
        feedback(result, tr("已发送", "Sent"));
    }

    private void scripts() {
        float total = scriptContent(0, false);
        float optionsHeight = Math.max(50, body.height() - 94);
        scriptScroll = clamp(scriptScroll, total, optionsHeight);
        canvas.clip(body.x(), body.y(), body.width(), optionsHeight);
        scriptContent(body.y() - scriptScroll, true);
        canvas.unclip(); scrollMark(new UiPanelLayout.Box(body.x(), body.y(), body.width(), optionsHeight), total, scriptScroll);
        scriptActions(body.y() + optionsHeight + 7);
    }

    private void field(String id, String label, String value, float x, float y, float width, int max, boolean secret, java.util.function.Consumer<String> changed) {
        fit(label, x, y, width, 11, MUTED);
        textField(id, value, "", x, y + 21, width, 31, max, secret, changed);
    }

    private float scriptContent(float top, boolean draw) {
        float x = body.x(), y = top, w = body.width();
        AIScriptTaskPanel panel = scriptPanel();
        y = paragraph(tr("任务目录 · 无需 LLM", "Task directory · No LLM"), x, y, w, 17, TEXT, draw) + 8;
        y = panel.directory(scriptRenderer(), x, y, w, value(state, "actorName"), !currentSession.isEmpty(), !Lang.isEn(), draw);
        y = panel.parameters(scriptRenderer(), x, y, w, !Lang.isEn(), draw) + 8;
        if (panel.selected().requiresMiningSettings()) y = miningOptions(x, y, w, draw);
        JsonObject task = object(state, "task"), script = object(task, "script");
        if (script.size() > 0) {
            if (script.has("phaseLabel")) y = paragraph(value(script, "phaseLabel") + (script.has("deposited") ? "  ·  " + tr("已存放 ", "Deposited ") + value(script, "deposited") : ""), x, y, w, 13, TEXT, draw) + 6;
            y = paragraph(tr("当前进度：", "Progress: ") + value(script, "quantity") + " / " + value(script, "limit") + "  ·  " + taskState(value(task, "state")), x, y, w, 13, TEXT, draw) + 6;
            y = paragraph(value(task, "message"), x, y, w, 11, MUTED, draw) + 8;
            if (script.has("harvested") && "farm_crops".equals(value(script, "kind")))
                y = paragraph(tr("已收获 ", "Harvested ") + value(script, "harvested") + tr("  ·  已补种 ", "  ·  Replanted ") + value(script, "replanted"), x, y, w, 11, MUTED, draw) + 6;
            if (script.has("returns")) y = paragraph(tr("已返程 ", "Returns ") + value(script, "returns"), x, y, w, 11, MUTED, draw) + 6;
            if (!value(script, "target").isEmpty()) y = paragraph(tr("目标：", "Target: ") + value(script, "target"), x, y, w, 11, QUIET, draw) + 6;
        }
        if (panel.selected().requiresMiningSettings()) y = paragraph(tr("搜矿会改动地形，请只在允许的区域使用。箱子都满、权限不足、缺工具、危险或回程受阻会停止并保留物品；不丢弃物品、不调用模型、不自动恢复旧任务。", "Excavation changes terrain. Stops for full/inaccessible storage, missing tools, danger or blocked return routes, preserving items. No dropping, model requests or automatic restoration of old tasks."), x, y, w, 11, QUIET, draw);
        return y - top + 12;
    }

    private AIScriptTaskPanel scriptPanel() { return scriptPanels.computeIfAbsent(currentSession, ignored -> new AIScriptTaskPanel()); }

    private AIScriptTaskPanel.Renderer scriptRenderer() {
        return new AIScriptTaskPanel.Renderer() {
            @Override public float paragraph(String value, float x, float y, float width, int size, boolean warning, boolean draw) {
                return AIWorkspaceScreen.this.paragraph(value, x, y, width, size, warning ? QUIET : MUTED, draw);
            }
            @Override public void button(String id, String label, float x, float y, float width, boolean selected, Runnable action) {
                AIWorkspaceScreen.this.button(id, label, x, y, width, 30, selected, () -> { clearTextFocus(); action.run(); });
            }
            @Override public void field(String id, String label, String value, String hint, float x, float y, float width, int length, java.util.function.Consumer<String> changed) {
                AIWorkspaceScreen.this.field(id, label, value, x, y, width, length, false, changed);
                hoverHint(hint, x, y, width, 19);
            }
        };
    }

    private void scriptActions(float y) {
        float x = body.x(), w = body.width(), half = (w - 8) / 2, small = (w - half - 16) / 2;
        button("ai-script-start", tr("启动所选任务", "Start selected task"), x, y, half, 32, true, () -> {
            try {
                AIScriptTaskPanel panel = scriptPanel(); var values = panel.parsed();
                JsonObject result = workspace.script(true, panel.selected().kind(), values.radius(), values.limit(), values.seconds(),
                        panel.selected().requiresMiningSettings() ? miningSettings() : null);
                feedback(result, flag(state, "foreground") ? tr("任务已交给当前账号；关闭 GUI 后执行", "Task assigned to the on-screen account. Close the GUI to run.")
                        : tr("任务已交给所选会话，当前角色保持手动", "Task assigned to selected session; your on-screen character remains manual."));
            } catch (IllegalArgumentException invalid) { notice = invalid.getMessage(); error = true; }
        });
        button("ai-script-pause", flag(state, "paused") ? tr("继续", "Resume") : tr("暂停", "Pause"), x + half + 8, y, small, 32, false,
                () -> feedback(workspace.pause(true, !flag(state, "paused")), tr("暂停状态已更新", "Pause updated")));
        button("ai-script-stop", tr("停止", "Stop"), x + half + small + 16, y, small, 32, false,
                () -> feedback(workspace.stop(true), tr("已停止并释放动作", "Stopped and released actions")));
        button("ai-script-mode", "script".equals(value(state, "executionMode")) ? tr("切换 LLM 模式", "Switch to LLM mode") : tr("仅使用脚本模式", "Use script-only mode"), x, y + 39, half, 28, false,
                () -> feedback(workspace.executionMode(true, "script".equals(value(state, "executionMode")) ? "llm" : "script"), tr("执行模式已切换", "Execution mode changed")));
        button("ai-script-reset", tr("重置此任务参数", "Reset task parameters"), x + half + 8, y + 39, half, 28, false,
                () -> { clearTextFocus(); scriptPanel().reset(); });
    }

    private float miningOptions(float x, float y, float w, boolean draw) {
        if (oreCatalog == null) oreCatalog = array(workspace.miningCatalog(), "ores");
        if (draw) field("ai-ore-filter", tr("搜索矿物名称或 ID · 可多选", "Search ore name or ID · multi-select"), oreSearch, x, y, w, 128, false, text -> { oreSearch = text; orePage = 0; });
        y += 63;
        String query = oreSearch.strip().toLowerCase(java.util.Locale.ROOT);
        List<JsonObject> matches = new ArrayList<>();
        for (JsonElement entry : oreCatalog) {
            JsonObject ore = entry.getAsJsonObject();
            if ((value(ore, "name") + " " + value(ore, "id")).toLowerCase(java.util.Locale.ROOT).contains(query)) matches.add(ore);
        }
        int pages = Math.max(1, (matches.size() + 5) / 6); orePage = Math.max(0, Math.min(orePage, pages - 1));
        for (int row = 0; row < 6 && orePage * 6 + row < matches.size(); row++) {
            JsonObject ore = matches.get(orePage * 6 + row); String id = value(ore, "id"); boolean selected = selectedOres.contains(id);
            if (draw) button("ai-ore-" + id, (selected ? "✓ " : "□ ") + value(ore, "name") + "  ·  " + id, x, y, w, 27, selected, () -> {
                if (selectedOres.contains(id)) selectedOres.remove(id);
                else if (selectedOres.size() < 64) selectedOres.add(id);
            });
            y += 32;
        }
        if (draw) {
            button("ai-ores-prev", "<", x, y, 34, 26, false, () -> orePage = Math.max(0, orePage - 1));
            fit((orePage + 1) + " / " + pages + "  ·  " + tr("已选 ", "Selected ") + selectedOres.size(), x + 43, y + 6, w - 86, 11, MUTED);
            button("ai-ores-next", ">", x + w - 34, y, 34, 26, false, () -> orePage = Math.min(pages - 1, orePage + 1));
        }
        y += 36;
        y = paragraph(String.join(", ", selectedOres), x, y, w, 10, QUIET, draw) + 12;
        if (draw) button("ai-base-here", tr("将所选账号的位置设为基地", "Set base to selected account position"), x, y, w, 30, false, () -> {
            JsonObject snapshot = object(state, "snapshot");
            if (!flag(snapshot, "available") || !snapshot.has("x") || !snapshot.has("y") || !snapshot.has("z")) {
                notice = tr("请先启动所选账号，并允许读取它的位置。", "Start the selected account and allow position observation first."); error = true; return;
            }
            baseX = Integer.toString((int) Math.floor(snapshot.get("x").getAsDouble()));
            baseY = Integer.toString((int) Math.floor(snapshot.get("y").getAsDouble()));
            baseZ = Integer.toString((int) Math.floor(snapshot.get("z").getAsDouble()));
            baseDimension = value(snapshot, "dimension");
        });
        y += 42;
        float third = (w - 16) / 3;
        if (draw) {
            field("ai-base-x", "Base X", baseX, x, y, third, 10, false, text -> baseX = text);
            field("ai-base-y", "Base Y", baseY, x + third + 8, y, third, 6, false, text -> baseY = text);
            field("ai-base-z", "Base Z", baseZ, x + 2 * (third + 8), y, third, 10, false, text -> baseZ = text);
            field("ai-base-dimension", tr("基地维度", "Base dimension"), baseDimension, x, y + 63, w, 256, false, text -> baseDimension = text);
            field("ai-store-radius", tr("基地附近找箱半径 · 2–16", "Storage search radius · 2–16"), storageRadius, x, y + 126, w, 2, false, text -> storageRadius = text);
            field("ai-mine-y-min", tr("最低工作 Y", "Minimum work Y"), miningMinY, x, y + 189, (w - 8) / 2, 6, false, text -> miningMinY = text);
            field("ai-mine-y-max", tr("最高工作 Y", "Maximum work Y"), miningMaxY, x + (w + 8) / 2, y + 189, (w - 8) / 2, 6, false, text -> miningMaxY = text);
        }
        return y + 258;
    }

    private JsonObject miningSettings() {
        JsonObject json = new JsonObject(); JsonArray ores = new JsonArray(); selectedOres.forEach(ores::add); json.add("ores", ores);
        json.addProperty("dimension", baseDimension); json.addProperty("baseX", Integer.parseInt(baseX.strip()));
        json.addProperty("baseY", Integer.parseInt(baseY.strip())); json.addProperty("baseZ", Integer.parseInt(baseZ.strip()));
        json.addProperty("storageRadius", Integer.parseInt(storageRadius.strip()));
        json.addProperty("minY", Integer.parseInt(miningMinY.strip())); json.addProperty("maxY", Integer.parseInt(miningMaxY.strip())); return json;
    }

    private JsonObject miningDraft() {
        JsonObject draft = new JsonObject(); JsonArray ores = new JsonArray(); selectedOres.forEach(ores::add); draft.add("ores", ores);
        String[] keys = {"baseX", "baseY", "baseZ", "dimension", "storage", "minY", "maxY"};
        String[] values = {baseX, baseY, baseZ, baseDimension, storageRadius, miningMinY, miningMaxY};
        for (int i = 0; i < keys.length; i++) draft.addProperty(keys[i], values[i]); return draft;
    }

    private void restoreMiningDraft(JsonObject draft) {
        selectedOres.clear(); oreSearch = ""; orePage = 0;
        if (draft == null) { baseX = baseY = baseZ = baseDimension = ""; storageRadius = "8"; miningMinY = "-64"; miningMaxY = "319"; return; }
        array(draft, "ores").forEach(id -> selectedOres.add(id.getAsString()));
        baseX = value(draft, "baseX"); baseY = value(draft, "baseY"); baseZ = value(draft, "baseZ"); baseDimension = value(draft, "dimension");
        storageRadius = value(draft, "storage"); miningMinY = value(draft, "minY"); miningMaxY = value(draft, "maxY");
    }

    private void stateView() {
        float total = stateContent(0, false);
        stateScroll = clamp(stateScroll, total, body.height());
        canvas.clip(body.x(), body.y(), body.width(), body.height());
        stateContent(body.y() - stateScroll, true);
        canvas.unclip(); scrollMark(body, total, stateScroll);
    }

    private float stateContent(float top, boolean draw) {
        float x = body.x(), w = body.width(), y = top;
        JsonObject snapshot = object(state, "snapshot"), task = object(state, "task");
        y = paragraph(tr("当前角色", "Current character"), x, y, w, 16, TEXT, draw) + 9;
        String actor = value(state, "actorMessage");
        y = paragraph(actor, x, y, w, 12, MUTED, draw) + 12;
        if (flag(snapshot, "available")) {
            y = paragraph(value(snapshot, "dimension") + "   " + value(snapshot, "gameMode"), x, y, w, 11, QUIET, draw);
            y = paragraph("XYZ  " + coordinate(snapshot, "x") + "  " + coordinate(snapshot, "y") + "  " + coordinate(snapshot, "z")
                    + "    " + tr("生命 ", "Health ") + value(snapshot, "health") + "    " + tr("饥饿 ", "Food ") + value(snapshot, "food"), x, y, w, 12, TEXT, draw) + 12;
        } else y = paragraph(tr("等待世界观察；进入世界并启动所选会话后更新。", "Waiting for observations. Enter a world and start the selected session."), x, y, w, 12, MUTED, draw) + 12;
        if (draw) {
            button("ai-player-settings", tr("管理账号会话", "Manage account sessions"), x, y, Math.min(240, w), 29, false,
                    () -> { clearTextFocus(); view = View.SESSIONS; });
        }
        y += 43;
        y = paragraph(tr("当前任务", "Current task"), x, y, w, 16, TEXT, draw) + 8;
        y = taskRow(task, x, y, w, draw);
        y += 18;
        JsonArray queue = array(state, "queue");
        y = paragraph(tr("等待队列", "Queue") + "  ·  " + queue.size(), x, y, w, 16, TEXT, draw) + 8;
        if (queue.isEmpty()) y = paragraph(tr("没有等待任务", "No queued tasks"), x, y, w, 12, QUIET, draw);
        for (JsonElement entry : queue) y = taskRow(entry.getAsJsonObject(), x, y, w, draw) + 10;
        y += 18;
        y = paragraph(tr("背包观察", "Inventory observation"), x, y, w, 16, TEXT, draw) + 8;
        JsonArray items = new JsonArray();
        array(snapshot, "hotbar").forEach(items::add); array(snapshot, "inventory").forEach(items::add);
        if (items.isEmpty()) y = paragraph(tr("背包为空或未开放背包读取", "Inventory empty or excluded from context"), x, y, w, 12, QUIET, draw);
        for (JsonElement entry : items) {
            JsonObject item = entry.getAsJsonObject();
            y = paragraph(value(item, "item") + "  × " + value(item, "count"), x, y, w, 12, MUTED, draw);
        }
        y += 18;
        y = paragraph(tr("最近任务", "Recent tasks"), x, y, w, 16, TEXT, draw) + 8;
        for (JsonElement entry : array(state, "history")) y = taskRow(entry.getAsJsonObject(), x, y, w, draw) + 10;
        return y - top + 10;
    }

    private float taskRow(JsonObject task, float x, float y, float w, boolean draw) {
        if (task.size() == 0) return paragraph(tr("尚无任务", "No task yet"), x, y, w, 12, QUIET, draw);
        y = paragraph(taskState(value(task, "state")) + "  ·  " + value(task, "goal"), x, y, w, 12, TEXT, draw);
        y = paragraph(value(task, "message"), x, y + 4, w, 11, MUTED, draw);
        if (task.has("steps")) y = paragraph(tr("已执行动作：", "Actions performed: ") + value(task, "steps"), x, y + 4, w, 10, QUIET, draw);
        for (JsonElement entry : array(task, "actions")) {
            y = paragraph("· " + actionDescription(entry.getAsJsonObject()), x + 6, y + 3, w - 6, 11, MUTED, draw);
        }
        return y;
    }

    private static String actionDescription(JsonObject action) {
        String type = value(action, "type");
        String label = switch (type) {
            case "observe" -> tr("观察", "Observe"); case "look" -> tr("转向", "Look");
            case "move" -> tr("移动", "Move"); case "jump" -> tr("跳跃", "Jump");
            case "navigate" -> tr("寻路", "Navigate"); case "wait" -> tr("等待", "Wait");
            case "select_hotbar" -> tr("选择快捷栏", "Select hotbar"); case "mine" -> tr("挖掘", "Mine");
            case "collect" -> tr("收集", "Collect"); case "place" -> tr("放置", "Place");
            case "inventory_move" -> tr("整理背包", "Move inventory item"); case "craft" -> tr("合成", "Craft");
            case "attack" -> tr("攻击敌对生物", "Attack hostile entity"); case "eat" -> tr("进食", "Eat"); default -> type;
        };
        if (List.of("navigate", "mine", "place").contains(type)) label += "  " + value(action, "targetX") + ", " + value(action, "targetY") + ", " + value(action, "targetZ");
        if (List.of("move", "jump", "wait").contains(type)) label += "  " + value(action, "ticks") + " ticks";
        if (type.equals("look")) label += "  " + value(action, "yawDelta") + "° / " + value(action, "pitchDelta") + "°";
        if (type.equals("select_hotbar") || type.equals("inventory_move")) label += "  " + value(action, "sourceSlot")
                + (type.equals("inventory_move") ? " → " + value(action, "targetSlot") : "");
        if (type.equals("collect") || type.equals("attack")) label += "  #" + value(action, "entityId");
        if (!value(action, "itemId").isEmpty()) label += "  " + value(action, "itemId");
        if (!value(action, "recipeId").isEmpty()) label += "  " + value(action, "recipeId");
        return label;
    }

    private static String coordinate(JsonObject source, String key) {
        return source.has(key) && source.get(key).isJsonPrimitive()
                ? String.format(java.util.Locale.ROOT, "%.1f", source.get(key).getAsDouble()) : "—";
    }

    private static String taskState(String state) {
        return switch (state) {
            case "planning", "replanning", "steering" -> tr("规划中", "Planning");
            case "script_scanning" -> tr("本地观察中", "Local observation");
            case "running" -> tr("执行中", "Running"); case "paused" -> tr("已暂停", "Paused");
            case "queued" -> tr("等待中", "Queued"); case "awaiting_confirmation" -> tr("等待确认", "Awaiting confirmation");
            case "awaiting_game" -> tr("等待游戏继续", "Waiting for gameplay");
            case "completed", "completed_unverified" -> tr("本轮已结束", "Turn finished"); case "cancelled" -> tr("已停止", "Stopped");
            case "failed", "rejected" -> tr("未完成", "Not completed");
            case "interrupted" -> tr("等待恢复", "Awaiting continuation"); case "continued" -> tr("已创建后续任务", "Continued as a new task");
            default -> state;
        };
    }

    private void freshModel() {
        model.clear();
        for (String key : List.of("id", "name", "endpoint", "model", "key", "profile", "userAgent", "xTitle", "httpReferer", "extraHeaderName", "extraHeaderValue", "protocol")) model.put(key, "");
        AIClientPresets.apply(AIClientPresets.find("basalt"), model);
        model.put("protocol", "chat_completions");
        updateClientPresetIndex();
        advanced = deleteModel = false; modelScroll = 0;
    }

    private void editModel(JsonObject option) {
        clearTextFocus(); freshModel();
        for (String key : model.keySet()) if (!key.equals("key") && option.has(key)) model.put(key, value(option, key));
        updateClientPresetIndex();
        notice = "";
    }

    private void updateClientPresetIndex() {
        String preset = AIClientPresets.detect(model);
        clientPresetIndex = AIClientPresets.all().size();
        for (int index = 0; index < AIClientPresets.all().size(); index++) {
            if (AIClientPresets.all().get(index).id().equals(preset)) { clientPresetIndex = index; break; }
        }
    }

    private JsonObject modelDraft() {
        JsonObject draft = new JsonObject(); model.forEach(draft::addProperty); return draft;
    }

    private void models() {
        float listWidth = Math.min(205, body.width() * 0.31f);
        modelList = new UiPanelLayout.Box(body.x(), body.y(), listWidth, body.height());
        editor = new UiPanelLayout.Box(body.x() + listWidth + 17, body.y(), body.width() - listWidth - 17, body.height());
        button("ai-model-new", tr("＋ 添加模型", "+ Add model"), modelList.x(), modelList.y(), listWidth, 29, false,
                () -> { clearTextFocus(); freshModel(); notice = ""; });
        float listTop = modelList.y() + 40, listHeight = modelList.height() - 40;
        JsonArray options = array(state, "models");
        modelsScroll = clamp(modelsScroll, options.size() * 91, listHeight);
        canvas.clip(modelList.x(), listTop, listWidth, listHeight);
        float y = listTop - modelsScroll;
        for (JsonElement entry : options) {
            JsonObject option = entry.getAsJsonObject();
            String id = value(option, "id");
            boolean active = id.equals(value(state, "activeModelId"));
            canvas.rect(modelList.x(), y, listWidth, 83, 6, PANEL);
            if (id.equals(value(model, "id"))) canvas.border(modelList.x(), y, listWidth, 83, 6, 1, accent());
            fit(value(option, "name"), modelList.x() + 10, y + 7, listWidth - 20, 12, TEXT);
            fit(value(option, "model"), modelList.x() + 10, y + 28, listWidth - 20, 10, QUIET);
            button("ai-model-select:" + id, active ? tr("使用中", "Active") : tr("使用", "Use"), modelList.x() + 8, y + 50,
                    (listWidth - 24) / 2, 25, active, () -> feedback(workspace.selectModel(true, id), tr("已切换模型", "Model selected")));
            button("ai-model-edit:" + id, tr("编辑", "Edit"), modelList.x() + listWidth / 2 + 2, y + 50,
                    (listWidth - 24) / 2, 25, false, () -> editModel(option));
            y += 91;
        }
        canvas.unclip();
        if (options.isEmpty()) paragraph(tr("还没有模型。\n在右侧填写连接信息。", "No models yet.\nAdd a connection on the right."), modelList.x() + 6, listTop + 8, listWidth - 12, 11, MUTED, true);
        float editorHeight = editor.height() - 43;
        float contentHeight = advanced ? 790 : 418;
        modelScroll = clamp(modelScroll, contentHeight, editorHeight);
        canvas.clip(editor.x(), editor.y(), editor.width(), editorHeight);
        y = editor.y() - modelScroll;
        text(value(model, "id").isEmpty() ? tr("添加连接", "Add connection") : tr("编辑连接", "Edit connection"), editor.x(), y, 17, TEXT);
        y += 37;
        y = modelField("name", tr("显示名称", "Display name"), tr("例如：常用模型", "e.g. Everyday model"), y, 80, false);
        y = modelField("endpoint", tr("API 地址", "API endpoint"), "https://api.example.com/v1", y, 512, false);
        y = modelField("model", tr("模型名称", "Model ID"), "model-name", y, 128, false);
        y = modelField("key", tr("API 密钥", "API key"), value(model, "id").isEmpty() ? tr("输入密钥", "Enter API key") : tr("留空保留已存密钥", "Leave blank to keep saved key"), y, 4096, true);
        text(tr("API 协议", "API protocol"), editor.x(), y, 11, MUTED);
        button("ai-model-protocol", protocolName(value(model, "protocol")), editor.x(), y + 21, editor.width(), 29, false, () -> {
            String current = value(model, "protocol");
            model.put("protocol", current.equals("chat_completions") ? "responses" : current.equals("responses") ? "anthropic_messages" : "chat_completions");
        });
        y += 64;
        button("ai-model-advanced", (advanced ? "− " : "+ ") + tr("客户端请求标识与额外请求头", "Request identity & headers"), editor.x(), y, editor.width(), 27, false,
                () -> { clearTextFocus(); advanced = !advanced; });
        y += 40;
        if (advanced) {
            String presetName = clientPresetIndex >= AIClientPresets.all().size() ? tr("自定义", "Custom")
                    : AIClientPresets.all().get(clientPresetIndex).name();
            button("ai-model-client-preset", tr("请求标识模板：", "Request preset: ") + presetName,
                    editor.x(), y, editor.width(), 29, false, () -> {
                        clientPresetIndex = (clientPresetIndex + 1) % AIClientPresets.all().size();
                        AIClientPresets.apply(AIClientPresets.all().get(clientPresetIndex), model);
                    });
            fit(tr("模板仅填写请求头，不保证服务商准入；403 client_not_allowed 需使用获准端点。",
                    "Templates only fill headers; client_not_allowed requires a provider-authorized endpoint."),
                    editor.x(), y + 32, editor.width(), 9, QUIET);
            y += 52;
            y = modelField("profile", tr("客户端配置标识", "Client profile"), tr("可选", "Optional"), y, 64, false);
            y = modelField("userAgent", "User-Agent", "BasaltClient", y, 512, false);
            y = modelField("xTitle", "X-Title", tr("可选", "Optional"), y, 512, false);
            y = modelField("httpReferer", "HTTP-Referer", tr("可选", "Optional"), y, 512, false);
            modelField("extraHeaderValue", "X-OpenRouter-Title", tr("可选", "Optional"), y, 512, false);
        }
        canvas.unclip();
        scrollMark(new UiPanelLayout.Box(editor.x(), editor.y(), editor.width(), editorHeight), contentHeight, modelScroll);
        float bottom = editor.y() + editor.height() - 31, unit = (editor.width() - 14) / 3;
        button("ai-model-save", tr("保存并使用", "Save & use"), editor.x(), bottom, unit, 30, true, () -> {
            model.put("extraHeaderName", value(model, "extraHeaderValue").isEmpty() ? "" : "X-OpenRouter-Title");
            JsonObject result = workspace.saveModel(modelDraft());
            feedback(result, tr("模型已保存", "Model saved"));
            if (!result.has("error")) {
                String savedId = value(workspace.status(false), "activeModelId");
                workspace.selectModel(true, savedId);
                refresh(); model.put("id", savedId); model.put("key", ""); clearTextFocus();
            }
        });
        button("ai-model-test", testing != null ? tr("测试中…", "Testing…") : tr("测试连接", "Test connection"), editor.x() + unit + 7, bottom, unit, 30, false, () -> {
            if (testing != null) return;
            model.put("extraHeaderName", value(model, "extraHeaderValue").isEmpty() ? "" : "X-OpenRouter-Title");
            testedId = value(model, "id"); testing = workspace.testModel(modelDraft()); notice = tr("正在测试连接…", "Testing connection…"); error = false;
        });
        if (!value(model, "id").isEmpty()) button("ai-model-delete", deleteModel ? tr("确认删除", "Confirm delete") : tr("删除", "Delete"),
                editor.x() + (unit + 7) * 2, bottom, unit, 30, false, () -> {
                    if (!deleteModel) { deleteModel = true; notice = tr("再次点击删除此连接", "Click again to delete this connection"); return; }
                    JsonObject result = workspace.removeModel(value(model, "id")); feedback(result, tr("模型已删除", "Model deleted"));
                    if (!result.has("error")) { freshModel(); clearTextFocus(); }
                });
    }

    private float modelField(String key, String label, String placeholder, float y, int max, boolean secret) {
        fit(label, editor.x(), y, editor.width(), 11, MUTED);
        textField("ai-model:" + key, value(model, key), placeholder, editor.x(), y + 21, editor.width(), 31, max, secret, text -> {
            model.put(key, text);
            if (List.of("profile", "userAgent", "xTitle", "httpReferer", "extraHeaderName", "extraHeaderValue").contains(key)) updateClientPresetIndex();
        });
        return y + 64;
    }

    private static String protocolName(String protocol) {
        return switch (protocol) {
            case "responses" -> "OpenAI Responses"; case "anthropic_messages" -> "Anthropic Messages";
            default -> "OpenAI Chat Completions";
        };
    }

    private void sessions() {
        JsonArray entries = array(state, "sessions");
        boolean multiplayer = AIAccounts.available() && !minecraft.hasSingleplayerServer();
        List<AIAccounts.ManagedEntry> accounts = multiplayer ? AIAccounts.managedAccounts() : List.of();
        float total = 122 + entries.size() * 78 + (multiplayer ? (addingBackground ? 44 : 0) + Math.max(35, accounts.size() * 53) : 0);
        sessionsScroll = clamp(sessionsScroll, total, body.height());
        canvas.clip(body.x(), body.y(), body.width(), body.height());
        float x = body.x(), y = body.y() - sessionsScroll, w = body.width();
        text(tr("账号会话", "Account sessions"), x, y + 3, 18, TEXT);
        if (multiplayer) {
            button("ai-background-add", addingBackground ? tr("收起添加选项", "Hide options") : tr("添加后台账号", "Add background account"),
                    x + w - 190, y, 190, 28, !addingBackground, () -> { clearTextFocus(); addingBackground = !addingBackground; });
        }
        y += 38;
        if (multiplayer && addingBackground) {
            float size = (w - 16) / 3;
            button("ai-background-microsoft", tr("Microsoft 登录", "Microsoft sign-in"), x, y, size, 29, true,
                    () -> AIAccounts.openAddAccount(this, AIAccounts.AddMode.MICROSOFT));
            button("ai-background-offline", tr("添加离线账号", "Add offline account"), x + size + 8, y, size, 29, false,
                    () -> AIAccounts.openAddAccount(this, AIAccounts.AddMode.OFFLINE));
            button("ai-background-token", tr("导入临时令牌", "Import temporary token"), x + (size + 8) * 2, y, size, 29, false,
                    () -> AIAccounts.openAddAccount(this, AIAccounts.AddMode.TOKEN));
            y += 44;
        }
        for (JsonElement value : entries) {
            JsonObject entry = value.getAsJsonObject(); String id = value(entry, "id");
            boolean active = id.equals(value(state, "sessionId"));
            canvas.rect(x, y, w, 69, 6, PANEL);
            String kind = flag(entry, "foreground") ? tr("当前画面账号", "On-screen account") : "account".equals(value(entry, "kind")) ? tr("账号会话", "Account session")
                    : minecraft.hasSingleplayerServer() ? tr("单人角色", "Singleplayer character") : tr("离线名称", "Offline name");
            fit(value(entry, "name") + "  ·  " + kind, x + 11, y + 7, w - 22, 12, active ? accent() : TEXT);
            String message = value(entry, "message");
            fit(message, x + 11, y + 33, w - 328, 10, MUTED);
            hoverHint(message, x + 8, y + 25, w - 322, 36);
            button("ai-session-select:" + id, active ? tr("当前", "Selected") : tr("选择", "Select"), x + w - 310, y + 32, 92, 26, active,
                    () -> { clearTextFocus(); workspace.selectSession(id); refresh(); });
            boolean running = flag(entry, "enabled") || flag(entry, "connecting");
            String action = flag(entry, "connecting") ? tr("取消连接", "Cancel") : running ? tr("关闭", "Stop") : tr("启动", "Start");
            button("ai-session-enabled:" + id, action, x + w - 210, y + 32, 92, 26, !running,
                    () -> sessionAction(() -> { workspace.selectSession(id); workspace.setEnabled(true, !running); }));
            button("ai-session-remove:" + id, id.equals(removingSession) ? tr("确认删除", "Confirm") : tr("删除", "Delete"), x + w - 110, y + 32, 98, 26, false,
                    () -> { if (!id.equals(removingSession)) { removingSession = id; return; } sessionAction(() -> workspace.removeSession(id)); removingSession = ""; });
            y += 78;
        }
        if (sessionName == null) sessionName = value(state, "nextPlayerName");
        textField("ai-session-name", sessionName, tr("新角色名称", "New character name"), x, y + 5, w - 263, 30, 16, false, text -> sessionName = text);
        textField("ai-session-radius", sessionRadius, "4–64", x + w - 254, y + 5, 84, 30, 2, false, text -> sessionRadius = text);
        hoverHint(tr("新会话的任务活动半径，单位为格，范围 4–64。", "New session task radius in blocks, from 4 to 64."), x + w - 254, y + 5, 84, 30);
        button("ai-session-create", tr("新建 AI 玩家会话", "New AI player session"), x + w - 160, y + 5, 160, 30, true,
                () -> sessionAction(() -> {
                    workspace.addSession(sessionName, "", newSessionRadius());
                    sessionName = null;
                }));
        y += 48;
        if (multiplayer) {
            fit(tr("后台账号  ·  连接期间可关闭面板继续游戏", "Background accounts  ·  You can keep playing while they connect"), x, y, w, 12, TEXT);
            y += 27;
            if (accounts.isEmpty()) fit(tr("点击上方「添加后台账号」，或新建会话并启动以离线名称加入。",
                    "Add a background account above or start a new session to join with an offline name."), x, y, w, 11, MUTED);
            for (AIAccounts.ManagedEntry account : accounts) {
                backgroundAccount(account, x, y, w);
                y += 53;
            }
        } else fit(tr("每个会话独立保留对话、任务、模型与开关。", "Each session has its own conversation, tasks, model and switches."), x, y, w, 10, MUTED);
        canvas.unclip(); scrollMark(body, total, sessionsScroll);
    }

    private void backgroundAccount(AIAccounts.ManagedEntry account, float x, float y, float w) {
        String status = account.ready() ? account.controlled() ? tr("AI 已就绪", "AI ready") : tr("已连接", "Online")
                : account.connected() ? tr("正在加入服务器", "Joining server") : account.canConnect() ? tr("未连接", "Offline") : account.connectionHint();
        fit(account.name() + "  ·  " + accountSource(account.source()), x + 5, y + 2, w - 190, 12, TEXT);
        fit(status, x + 5, y + 22, w - 190, 10, MUTED);
        hoverHint(status, x + 5, y + 19, w - 190, 20);
        if (!account.ready() && !account.canConnect()) return;
        String label = !account.ready() ? tr("后台连接并启动", "Connect & start AI")
                : account.controlled() ? tr("打开 AI", "Open AI") : tr("交给 AI", "Give to AI");
        button("ai-account-bind:" + account.id(), label, x + w - 180, y + 5, 180, 29, !account.ready(),
                () -> sessionAction(() -> {
                    workspace.startAccountSession(account.id(), newSessionRadius());
                    addingBackground = false;
                    sessionsScroll = 0;
                    if (AIAccounts.controlled(account.id())) view = View.CHAT;
                }));
    }

    private void sessionAction(Runnable action) {
        try { action.run(); notice = tr("会话已更新", "Session updated"); error = false; }
        catch (RuntimeException failure) { notice = failure.getMessage() == null ? tr("会话操作失败", "Session action failed") : failure.getMessage(); error = true; }
        refresh();
    }

    private double newSessionRadius() {
        try {
            double radius = Double.parseDouble(sessionRadius);
            if (radius >= 4 && radius <= 64 && Double.isFinite(radius)) return radius;
        } catch (NumberFormatException invalid) { }
        throw new IllegalArgumentException(tr("活动半径须为 4–64 格。", "Task radius must be from 4 to 64 blocks."));
    }

    private void memory() {
        float total = memoryContent(0, false);
        memoryScroll = clamp(memoryScroll, total, body.height());
        canvas.clip(body.x(), body.y(), body.width(), body.height());
        memoryContent(body.y() - memoryScroll, true);
        canvas.unclip(); scrollMark(body, total, memoryScroll);
    }

    private float memoryContent(float top, boolean draw) {
        float x = body.x(), w = body.width(), y = top;
        JsonObject memory = object(state, "memory"), compression = object(memory, "compaction"), settings = object(compression, "settings");
        JsonObject storage = object(memory, "storage");
        y = paragraph(tr("会话记忆与任务", "Session memory & tasks"), x, y, w, 18, TEXT, draw) + 10;
        String storageText = flag(storage, "writeBlocked") || "io_error".equals(value(storage, "state"))
                ? tr("记忆文件暂时无法保存，请检查数据目录。", "Memory cannot be saved. Check the data directory.")
                : tr("目标、指导和进度自动保存；重启后需手动继续任务。", "Goals, guidance and progress save automatically. Continue tasks explicitly after restarting.");
        y = paragraph(storageText, x, y, w, 11, flag(storage, "writeBlocked") ? ERROR : MUTED, draw) + 15;
        if (draw) {
            button("ai-memory-mode", compactionName(value(settings, "mode")), x, y, Math.min(210, w * .42f), 29, false, () -> {
                String mode = value(settings, "mode");
                String next = switch (mode) {
                    case "both" -> "context";
                    case "context" -> "tokens";
                    case "tokens" -> "tokens_or_turns";
                    case "tokens_or_turns" -> "turns";
                    case "turns" -> "off";
                    default -> "both";
                };
                saveCompaction(next);
            });
            fit(tr("已压缩 ", "Compactions: ") + value(compression, "compactions") + tr(" 次  ·  当前约 ", "  ·  Context: ")
                    + value(compression, "contextCharacters") + tr(" 字符", " chars"), x + Math.min(210, w * .42f) + 12, y + 8, w - Math.min(210, w * .42f) - 12, 10, QUIET);
        }
        y += 44;
        if (draw) {
            fit(tr("上下文字符阈值", "Context characters"), x, y, w * .35f, 10, MUTED);
            fit(tr("模型对话次数", "Model turns"), x + w * .36f, y, w * .27f, 10, MUTED);
            textField("ai-memory-context", contextThreshold, "4000–128000", x, y + 19, w * .34f, 30, 6, false, text -> contextThreshold = text);
            textField("ai-memory-turns", turnThreshold, "1–1000", x + w * .36f, y + 19, w * .25f, 30, 4, false, text -> turnThreshold = text);
            button("ai-memory-settings", tr("保存阈值", "Save"), x + w * .63f, y + 19, w * .17f, 30, true, () -> saveCompaction(value(settings, "mode")));
            button("ai-memory-compact", tr("立即压缩", "Compact"), x + w * .82f, y + 19, w * .18f, 30, false,
                    () -> feedback(workspace.compactNow(true), tr("历史上下文已整理，目标和清单已保留", "Context compacted; goals and tasks retained")));
        }
        y += 65;
        if (draw) {
            fit(tr("输入 Token 阈值", "Input token threshold"), x, y, w * .35f, 10, MUTED);
            textField("ai-memory-tokens", tokenThreshold, "512–2000000", x, y + 19, w * .34f, 30, 7, false, text -> tokenThreshold = text);
            fit(flag(compression, "hasReportedUsage") ? tr("上次规划输入 ", "Last planning input ") + value(compression, "lastInputTokens") + " tokens"
                    : tr("暂无服务商上报的用量", "No reported input usage"), x + w * .36f, y + 28, w * .64f, 10, QUIET);
        }
        y += 65;
        y = paragraph(tr("Token 模式在规划响应后按服务商报告的输入量触发，未上报时不估算。压缩保留目标、指导和清单。",
                "Token modes use reported input after planning. Missing counts are never estimated. Goals, guidance and checklists are retained."), x, y, w, 10, QUIET, draw) + 22;
        y = paragraph(tr("持久记忆", "Persistent notes"), x, y, w, 16, TEXT, draw) + 10;
        for (JsonElement value : array(memory, "notes")) {
            JsonObject note = value.getAsJsonObject();
            float end = paragraph(value(note, "text"), x + 2, y, w - 155, 12, MUTED, draw);
            if (draw) {
                button("ai-memory-edit:" + value(note, "id"), tr("编辑", "Edit"), x + w - 144, y, 67, 26, false,
                        () -> { clearTextFocus(); noteId = value(note, "id"); noteText = value(note, "text"); });
                button("ai-memory-remove:" + value(note, "id"), tr("删除", "Delete"), x + w - 70, y, 70, 26, false,
                        () -> { feedback(workspace.removeNote(true, value(note, "id")), tr("记忆已删除", "Note removed")); if (noteId.equals(value(note, "id"))) noteId = noteText = ""; });
            }
            y = Math.max(end, y + 28) + 12;
        }
        if (draw) {
            textField("ai-memory-note", noteText, tr("添加需要长期记住的事实或偏好…", "Add a lasting fact or preference…"), x, y, w - 159, 33, 1000, false, text -> noteText = text);
            button("ai-memory-note-save", noteId.isEmpty() ? tr("添加", "Add") : tr("保存", "Save"), x + w - 151, y, 73, 33, true, () -> {
                JsonObject result = workspace.saveNote(true, noteId, noteText); feedback(result, tr("记忆已保存", "Note saved"));
                if (!result.has("error")) { noteId = noteText = ""; clearTextFocus(); }
            });
            button("ai-memory-note-new", tr("新建", "New"), x + w - 70, y, 70, 33, false, () -> { noteId = noteText = ""; clearTextFocus(); });
        }
        y += 57;
        y = paragraph(tr("任务清单", "Task checklist"), x, y, w, 16, TEXT, draw) + 12;
        JsonArray tasks = array(memory, "tasks");
        if (tasks.isEmpty()) y = paragraph(tr("发送目标后，会在这里保存目标、执行进度与清单。", "Send a goal to save its progress and checklist here."), x, y, w, 12, QUIET, draw) + 10;
        for (int index = tasks.size() - 1; index >= 0; index--) {
            JsonObject task = tasks.get(index).getAsJsonObject(); String taskId = value(task, "id");
            y = paragraph(value(task, "goal"), x, y, w - 211, 13, TEXT, draw);
            if (draw) {
                button("ai-memory-continue:" + taskId, tr("继续此目标", "Continue goal"), x + w - 204, y - 23, 120, 28, false,
                        () -> feedback(workspace.continueTask(true, taskId, autonomous), tr("已保留清单，正在重新观察并规划", "Checklist retained; observing and replanning")));
                button("ai-memory-archive:" + taskId, tr("归档", "Archive"), x + w - 76, y - 23, 76, 28, false,
                        () -> feedback(workspace.archiveTask(true, taskId), tr("任务已归档，记录保留至历史容量上限", "Task archived; kept within the history limit")));
            }
            y = paragraph(taskState(value(task, "state")) + tr("  ·  已执行 ", "  ·  Actions: ") + value(task, "stepsExecuted"), x, y + 4, w, 10, QUIET, draw) + 7;
            if (!value(task, "publicSummary").isEmpty()) y = paragraph(value(task, "publicSummary"), x, y, w, 11, MUTED, draw) + 6;
            for (JsonElement stepValue : array(task, "checklist")) {
                JsonObject step = stepValue.getAsJsonObject(); boolean checked = flag(step, "completed");
                if (draw) button("ai-memory-step:" + taskId + ":" + value(step, "id"), checked ? "✓" : "+", x + 2, y, 27, 25, checked,
                        () -> feedback(workspace.checkStep(true, taskId, value(step, "id"), !checked), tr("清单已更新", "Checklist updated")));
                float end = paragraph(value(step, "text"), x + 39, y + 3, w - 39, 11, checked ? QUIET : MUTED, draw);
                y = Math.max(end, y + 27) + 7;
            }
            if (taskId.equals(checklistTask)) {
                if (draw) {
                    textField("ai-memory-step-text", checklistText, tr("下一步要做什么…", "What needs doing next…"), x + 2, y, w - 85, 31, 280, false, text -> checklistText = text);
                    button("ai-memory-step-save", tr("添加", "Add"), x + w - 76, y, 76, 31, true, () -> {
                        JsonObject result = workspace.saveChecklistStep(true, taskId, "", checklistText); feedback(result, tr("清单项目已添加", "Checklist step added"));
                        if (!result.has("error")) { checklistText = ""; clearTextFocus(); }
                    });
                }
                y += 41;
            } else {
                if (draw) button("ai-memory-step-new:" + taskId, tr("＋ 添加清单项目", "+ Add checklist step"), x + 2, y, Math.min(w, 210), 26, false,
                        () -> { checklistTask = taskId; checklistText = ""; clearTextFocus(); });
                y += 36;
            }
            y += 23;
        }
        if (draw) {
            String path = "basalt/ai/sessions/" + value(memory, "sessionId") + "/";
            fit(tr("数据目录：", "Data directory: ") + path, x, y, w, 10, QUIET);
            hoverHint(path, x, y, w, 22);
        }
        return y - top + 32;
    }

    private void saveCompaction(String mode) {
        try { feedback(workspace.compaction(true, mode, Integer.parseInt(contextThreshold), Integer.parseInt(turnThreshold), Integer.parseInt(tokenThreshold)), tr("压缩设置已保存", "Compression settings saved")); }
        catch (NumberFormatException invalid) { notice = tr("请输入有效的整数阈值", "Enter valid integer thresholds"); error = true; }
    }

    private static String compactionName(String mode) {
        return switch (mode) {
            case "tokens" -> tr("按输入 Token 压缩", "Input tokens");
            case "tokens_or_turns" -> tr("Token 或次数触发", "Tokens or turns");
            case "context" -> tr("按上下文数量压缩", "Compress by context"); case "turns" -> tr("按对话次数压缩", "Compress by turns");
            case "off" -> tr("自动压缩已关闭", "Automatic compression off"); default -> tr("上下文或次数触发", "Context or turns");
        };
    }

    private void scope() {
        JsonObject access = object(state, "apiAccess");
        boolean all = "all".equals(value(access, "scope"));
        String description = tr("这会影响所有账号会话的观察与辅助网页 API；消息和所选观察会发送给配置的模型服务。", "Applies to every account session and the web API. Messages and selected observations are sent to your configured model service.");
        float total = 106 + typeface.wrap(description, 12, body.width() - 8).size() * 21 + array(access, "availableFieldKeys").size() * 48;
        scopeScroll = clamp(scopeScroll, total, body.height());
        canvas.clip(body.x(), body.y(), body.width(), body.height());
        float x = body.x(), y = body.y() - scopeScroll, w = body.width();
        text(tr("模型可以读取什么", "What the model can read"), x, y, 18, TEXT);
        y = paragraph(description, x, y + 35, w, 12, MUTED, true) + 14;
        button("ai-scope-limited", tr("自选范围", "Selected fields"), x, y, 145, 29, !all,
                () -> feedback(workspace.scope("limited", List.of("world", "player", "inventory", "equipment", "crosshair", "entities", "weather")), tr("读取范围已更新", "Context updated")));
        button("ai-scope-all", tr("完全读取", "All fields"), x + 152, y, 145, 29, all,
                () -> feedback(workspace.scope("all", List.of()), tr("读取范围已更新", "Context updated")));
        y += 47;
        List<String> selected = strings(array(access, "fieldKeys"));
        for (JsonElement field : array(access, "availableFieldKeys")) {
            String key = field.getAsString(); boolean checked = selected.contains(key);
            canvas.rect(x, y, w, 42, 5, PANEL);
            fit(scopeLabel(key), x + 13, y + 10, w - 70, 12, TEXT);
            button("ai-scope:" + key, checked ? "✓" : "+", x + w - 46, y + 7, 33, 28, checked, () -> {
                List<String> fields = new ArrayList<>(selected);
                if (checked) fields.remove(key); else fields.add(key);
                feedback(workspace.scope("limited", fields), tr("读取范围已更新", "Context updated"));
            });
            y += 48;
        }
        canvas.unclip(); scrollMark(body, total, scopeScroll);
    }

    private static String scopeLabel(String key) {
        return switch (key) {
            case "metadata" -> tr("游戏版本、加载器与 MOD", "Game version, loader & mods");
            case "world" -> tr("维度、群系与时间", "Dimension, biome & time");
            case "player" -> tr("位置、生命、饥饿与角色状态", "Position, health, food & player state");
            case "inventory" -> tr("快捷栏与背包", "Hotbar & inventory");
            case "equipment" -> tr("护甲与手持物品", "Armor & held items");
            case "crosshair" -> tr("准星目标", "Crosshair target");
            case "entities" -> tr("附近生物与掉落物", "Nearby entities & dropped items");
            case "weather" -> tr("天气", "Weather"); case "recipes" -> tr("已解锁背包配方", "Known inventory recipes"); default -> key;
        };
    }

    private static List<String> strings(JsonArray array) {
        List<String> values = new ArrayList<>(); array.forEach(item -> values.add(item.getAsString())); return values;
    }

    private float paragraph(String content, float x, float y, float w, float size, int color, boolean draw) {
        for (String line : typeface.wrap(content, size, w - 8)) {
            if (draw) text(line, x + 2, y, size, color);
            y += size * 1.5f + 3;
        }
        return y;
    }

    private void feedback(JsonObject result, String success) {
        error = result.has("error"); notice = error ? value(result, "error") : success; refresh();
    }

    private void card(UiPanelLayout.Box box) {
        canvas.rect(box.x(), box.y(), box.width(), box.height(), 6, 0xFF101117);
        canvas.border(box.x(), box.y(), box.width(), box.height(), 6, 1, BORDER);
    }

    private static float clamp(float scroll, float total, float height) { return Math.max(0, Math.min(scroll, Math.max(0, total - height))); }
    private void scrollMark(UiPanelLayout.Box box, float total, float scroll) {
        if (total <= box.height()) return;
        float height = Math.max(20, box.height() * box.height() / total);
        float y = box.y() + (box.height() - height) * scroll / (total - box.height());
        canvas.rect(box.x() + box.width() - 3, y, 2, height, 1, 0xFF494858);
    }

    @Override protected boolean scrollAi(float x, float y, double amount) {
        if (choosingSession) {
            if (accountChoices != null && accountChoices.contains(x, y)) accountScroll = Math.max(0, accountScroll - (float) amount * 32);
            return true;
        }
        if (body == null || !body.contains(x, y)) return false;
        float delta = (float) amount * 42;
        switch (view) {
            case CHAT -> { if (chatBox != null && chatBox.contains(x, y)) chatScroll = Math.max(0, chatScroll + delta); }
            case STATE -> stateScroll = Math.max(0, stateScroll - delta);
            case MODELS -> {
                if (modelList != null && modelList.contains(x, y)) modelsScroll = Math.max(0, modelsScroll - delta);
                else modelScroll = Math.max(0, modelScroll - delta);
            }
            case SCOPE -> scopeScroll = Math.max(0, scopeScroll - delta);
            case SESSIONS -> sessionsScroll = Math.max(0, sessionsScroll - delta);
            case MEMORY -> memoryScroll = Math.max(0, memoryScroll - delta);
            case SCRIPTS -> scriptScroll = Math.max(0, scriptScroll - delta);
        }
        return true;
    }

    @Override protected boolean keyAi(int key, int modifiers) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && focusedField("ai-message")) { send(); return true; }
        return false;
    }

    @Override public void removed() {
        super.removed();
        model.put("key", "");
        if (testing != null) { testing.cancel(true); testing = null; }
        if (workspace != null) { workspace.close(); workspace = null; }
    }
}
