package mc.basalt.client.system.modules.ai;

import com.mojang.blaze3d.platform.InputConstants;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.config.MacroManager;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.config.AICredentialStore;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.system.settings.BooleanSetting;
import com.google.gson.JsonObject;
import mc.basalt.client.ui.renderer.UiCanvas;
import mc.basalt.client.ui.renderer.UiFont;
import mc.basalt.client.ui.renderer.UiResources;
import mc.basalt.client.ui.renderer.UiViewport;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.lwjgl.glfw.GLFW;

/** Controls the local character; the native workspace and optional web panel share its service. */
public final class AIControl extends Module {
    private static final float OVERLAY_TOP = 12;
    private static final float OVERLAY_HEIGHT = 42;
    private static final float OVERLAY_WIDTH = 280;
    private static final float OVERLAY_RADIUS = 9;
    private static final float PAUSE_LEFT = 164;
    private static final float PAUSE_WIDTH = 64;
    private static final float STOP_LEFT = 236;
    private static final float STOP_WIDTH = 32;
    private static final float BUTTON_TOP = OVERLAY_TOP + 8;
    private static final float BUTTON_HEIGHT = 26;
    private static volatile AIControl active;
    private final KeybindSetting pauseKey = new KeybindSetting("暂停/继续快捷键", GLFW.GLFW_KEY_F7);
    private final KeybindSetting stopKey = new KeybindSetting("急停快捷键", GLFW.GLFW_KEY_F8);
    private volatile AIControlService service;
    private AIControlServer server;
    private boolean announceWebUi;
    private AIControlService.ModelState modelState = new AIControlService.ModelState();
    private final Map<UUID, String> accountModels = new LinkedHashMap<>();
    private boolean releasedMouse;
    private boolean managedReleasedMouse;
    private AICommunication communication;
    private final Map<UUID, AIControlConversation> conversations = new LinkedHashMap<>();
    private final Map<UUID, AISessionMemory> sessionMemories = new LinkedHashMap<>();
    private final UUID legacyControlAccount;
    private AIControlConversation conversation;
    private UUID conversationAccount;
    private final Set<UUID> memoryBoundAccounts = new java.util.HashSet<>();
    final BooleanSetting progressReports = new BooleanSetting("本机工作汇报 / Local progress reports", true);
    final BooleanSetting chatEnabled = new BooleanSetting("AI 聊天 / AI chat", false, null, value -> {
        if (communication != null) communication.settingsChanged();
    });

    public AIControl() {
        super("AIControl", "AI 操控", "在 GUI 的 AI 页面下达目标，自主操控当前角色，支持暂停与急停。", Category.Misc);
        legacyControlAccount = mc == null || mc.getUser() == null ? null : mc.getUser().getProfileId();
        addSetting(pauseKey);
        addSetting(stopKey);
        addSetting(progressReports);
        addSetting(chatEnabled);
    }

    @Override
    public void onEnable() {
        if (AIPlayer.foregroundService() != null) throw new IllegalStateException("当前账号已由 AI 会话管理，请使用 AI 页面。");
        memory();
        service = new AIControlService(mc, modelState, conversation);
        String selectedModel = accountModels.get(conversationAccount);
        if (selectedModel != null) service.useSessionModel(selectedModel);
        if (mc != null) communication = new AICommunication(mc, service, null, progressReports::get, chatEnabled::get);
        active = this;
        server = new AIControlServer(service);
        try {
            server.start();
        } catch (IOException failure) {
            server.close();
            server = null;
            BasaltClient.LOG.warn("Unable to start the local AI panel on port 8765", failure);
        }
        announceWebUi = true;
        announceWebUi();
    }

    private void announceWebUi() {
        if (!announceWebUi || mc.player == null) return;
        Component link = Component.literal("GUI → AI  ·  .ai control").withStyle(ChatFormatting.AQUA);
        mc.player.displayClientMessage(Component.literal("[Basalt AI] 任务面板：")
                .withStyle(ChatFormatting.GRAY).append(link), false);
        announceWebUi = false;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (service != null) {
            if (isMouseDetached() && mc.mouseHandler.isMouseGrabbed()) {
                mc.mouseHandler.releaseMouse();
                releasedMouse = true;
            } else if (!service.isTakingInput() && AIControlInputPolicy.restoreMouse(true,
                    mc.player != null && mc.level != null, mc.screen != null, mc.isWindowActive())
                    && !mc.mouseHandler.isMouseGrabbed()) {
                mc.mouseHandler.grabMouse();
                releasedMouse = false;
            }
            announceWebUi();
            service.tick();
            if (communication != null) communication.tick();
        }
    }

    @EventHandler
    public void onKey(KeyEvent event) {
        if (!isEnabled() || service == null) return;
        AIControlInputPolicy.Shortcut shortcut = shortcut(event.getKey(), event.getAction());
        if (shortcut == AIControlInputPolicy.Shortcut.EMERGENCY_STOP) {
            emergencyStop();
            event.cancel();
        } else if (shortcut == AIControlInputPolicy.Shortcut.PAUSE
                && AIControlInputPolicy.allowPause(mc.screen != null, mc.isWindowActive(), pauseShortcutAvailable())) {
            service.requestPause(!service.isPaused());
            event.cancel();
        } else if (AIControlInputPolicy.suppressGameplayKey(service.isTakingInput(), mc.screen != null,
                event.getAction(), isGameplayKey(event))) {
            // Screen input and client shortcuts must reach vanilla. Physical gameplay
            // input is still sampled by the service's safety checks during AI control.
            event.cancel();
        }
    }

    private boolean isGameplayKey(KeyEvent event) {
        int key = event.getKey();
        int scanCode = event.getScanCode();
        if (key == GLFW.GLFW_KEY_ESCAPE || mc.options == null
                || BasaltClient.CLICK_GUI_KEY != null && BasaltClient.CLICK_GUI_KEY.matches(key, scanCode)) {
            return false;
        }
        var options = mc.options;
        var gameplayKeys = new net.minecraft.client.KeyMapping[] {options.keyUp, options.keyDown,
                options.keyLeft, options.keyRight, options.keyJump, options.keyShift, options.keySprint,
                options.keyAttack, options.keyUse, options.keyPickItem, options.keyDrop, options.keySwapOffhand};
        for (var mapping : gameplayKeys) if (mapping.matches(key, scanCode)) return true;
        for (var mapping : options.keyHotbarSlots) if (mapping.matches(key, scanCode)) return true;
        return false;
    }

    private boolean pauseShortcutAvailable() {
        int key = pauseKey.get();
        if (key == KeybindSetting.NONE) return false;
        if (MacroManager.get().isKeyBound(key)) return false;
        for (Module module : Modules.get().getAll()) if (module.getKey() == key) return false;
        String keyName = InputConstants.getKey(key, -1).getName();
        if (mc.options != null) for (var mapping : mc.options.keyMappings) {
            if (keyName.equals(mapping.saveString())) return false;
        }
        return true;
    }

    public static boolean hasShortcutBinding(int key) {
        Module module = Modules.get().getByName("AIControl");
        return module instanceof AIControl ai && (ai.pauseKey.get() == key || ai.stopKey.get() == key);
    }

    private AIControlInputPolicy.Shortcut shortcut(int key, int action) {
        boolean capturingBinding = mc.screen instanceof mc.basalt.client.gui.IndependentUiScreen settings && settings.isCapturingBinding();
        return AIControlInputPolicy.shortcut(key, action, pauseKey.get(), stopKey.get(), capturingBinding);
    }

    /** Runs before module bindings and vanilla screens, except while a settings screen captures a binding. */
    public static boolean handleEmergencyStopKey(int key, int action) {
        AIControl current = inputOwner();
        if (current != null && AILocalControl.active()
                && current.shortcut(key, action) == AIControlInputPolicy.Shortcut.EMERGENCY_STOP) {
            AILocalControl.release();
            return true;
        }
        AIControlService target = inputService();
        if (current == null || target == null) return false;
        var shortcut = current.shortcut(key, action);
        if (shortcut == AIControlInputPolicy.Shortcut.EMERGENCY_STOP) return emergencyStop();
        if (AIPlayer.foregroundService() == target && shortcut == AIControlInputPolicy.Shortcut.PAUSE
                && AIControlInputPolicy.allowPause(current.mc.screen != null, current.mc.isWindowActive(), current.pauseShortcutAvailable())) {
            target.requestPause(!target.isPaused()); return true;
        }
        return false;
    }

    private static AIControl inputOwner() {
        if (active != null) return active;
        return Modules.initialized() && Modules.get().getByName("AIControl") instanceof AIControl control ? control : null;
    }

    private static AIControlService inputService() {
        AIControlService managed = AIPlayer.foregroundService();
        return managed != null ? managed : active == null ? null : active.service;
    }

    static void pauseHost() {
        AIControlService service = inputService();
        if (service != null && !service.isPaused()) service.requestPause(true);
    }

    static void syncAccountMouse() {
        AIControl owner = inputOwner();
        if (owner == null || owner.mc == null) return;
        AIControlService service = AIPlayer.foregroundService();
        if (service != null && service.isTakingInput()) {
            if (owner.mc.mouseHandler.isMouseGrabbed()) owner.mc.mouseHandler.releaseMouse();
            owner.managedReleasedMouse = true;
        } else if (owner.managedReleasedMouse && owner.mc.player != null && owner.mc.level != null
                && owner.mc.screen == null && owner.mc.isWindowActive()) {
            owner.mc.mouseHandler.grabMouse(); owner.managedReleasedMouse = false;
        }
    }

    public static boolean emergencyStop() {
        AIControlService currentService = inputService();
        if (currentService != null) {
            currentService.requestEmergencyStop();
            return true;
        }
        return false;
    }

    public static boolean isMouseDetached() {
        AIControl current = inputOwner();
        AIControlService target = inputService();
        return current != null && AIControlInputPolicy.detachMouse(target != null,
                target != null && target.isTakingInput(), current.mc.player != null && current.mc.level != null);
    }

    public static boolean isMiningActive() {
        AIControlService target = inputService();
        return target != null && target.isMiningActive();
    }

    public static boolean isMovementActive() {
        AIControlService target = inputService();
        return target != null && target.isMovementActive();
    }

    public static boolean handleMouseButton(long window, int button, int action) {
        if (!isMouseDetached()) return false;
        AIControl current = inputOwner();
        AIControlService target = inputService();
        if (current == null || target == null) return false;
        if (current.mc.screen != null || current.mc.getWindow().getWindow() != window) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS) {
            UiViewport viewport = current.overlayViewport();
            float x = current.overlayPointerX(viewport);
            float y = current.overlayPointerY(viewport);
            float left = (viewport.width() - OVERLAY_WIDTH) / 2;
            if (x >= left + STOP_LEFT && x < left + STOP_LEFT + STOP_WIDTH
                    && y >= BUTTON_TOP && y < BUTTON_TOP + BUTTON_HEIGHT) {
                target.requestEmergencyStop();
            } else if (x >= left + PAUSE_LEFT && x < left + PAUSE_LEFT + PAUSE_WIDTH
                    && y >= BUTTON_TOP && y < BUTTON_TOP + BUTTON_HEIGHT) {
                target.requestPause(!target.isPaused());
            }
        }
        return true;
    }

    public static void renderOverlay(GuiGraphics graphics) {
        if (AILocalControl.active()) { AILocalControl.overlay(graphics); return; }
        AIControl current = inputOwner();
        AIControlService target = inputService();
        if (current == null || !AIControlInputPolicy.showOverlay(target != null && (target.isTakingInput() || target.isPaused()),
                current.mc.player != null && current.mc.level != null, current.mc.screen != null)) return;
        UiViewport viewport = current.overlayViewport();
        float left = (viewport.width() - OVERLAY_WIDTH) / 2;
        boolean paused = target.isPaused();
        float x = current.overlayPointerX(viewport);
        float y = current.overlayPointerY(viewport);
        boolean pointerFree = isMouseDetached();
        boolean pauseHovered = pointerFree && x >= left + PAUSE_LEFT && x < left + PAUSE_LEFT + PAUSE_WIDTH
                && y >= BUTTON_TOP && y < BUTTON_TOP + BUTTON_HEIGHT;
        boolean stopHovered = pointerFree && x >= left + STOP_LEFT && x < left + STOP_LEFT + STOP_WIDTH
                && y >= BUTTON_TOP && y < BUTTON_TOP + BUTTON_HEIGHT;
        graphics.flush();
        UiCanvas canvas = UiResources.canvas();
        var font = UiResources.font();
        canvas.begin(viewport);
        try {
            int accent = ThemeManager.get().accent();
            canvas.shadow(left, OVERLAY_TOP + 3, OVERLAY_WIDTH, OVERLAY_HEIGHT, OVERLAY_RADIUS, 7, 0x40000000);
            canvas.rect(left, OVERLAY_TOP, OVERLAY_WIDTH, OVERLAY_HEIGHT, OVERLAY_RADIUS, 0xF2191B25);
            canvas.border(left, OVERLAY_TOP, OVERLAY_WIDTH, OVERLAY_HEIGHT, OVERLAY_RADIUS, 1, 0x996F647A);
            canvas.rect(left + 12, OVERLAY_TOP + 12, 4, OVERLAY_HEIGHT - 24, 2, accent);
            font.draw(canvas, paused ? Lang.get("AI 已暂停", "AI paused") : Lang.get("AI 操控中", "AI control"),
                    left + 26, OVERLAY_TOP + 5, 14, 0xFFF1ECF5);
            font.draw(canvas, font.fit(paused ? Lang.get("可继续发送指导", "Guidance remains available")
                    : Lang.get("本机角色控制", "Local character control"), 9, PAUSE_LEFT - 38),
                    left + 26, OVERLAY_TOP + 24, 9, 0xFF9B95A5);

            float pauseY = BUTTON_TOP, buttonHeight = BUTTON_HEIGHT;
            canvas.rect(left + PAUSE_LEFT, pauseY, PAUSE_WIDTH, buttonHeight, 6,
                    pauseHovered ? 0xFF63477C : paused ? 0xFF523667 : 0xFF302A38);
            canvas.border(left + PAUSE_LEFT, pauseY, PAUSE_WIDTH, buttonHeight, 6, 1,
                    paused || pauseHovered ? 0xFF9F78C4 : 0x665A5063);
            drawOverlayCentered(canvas, font, paused ? Lang.get("继续", "Resume") : Lang.get("暂停", "Pause"),
                    left + PAUSE_LEFT + PAUSE_WIDTH / 2, pauseY + 7, 11, 0xFFF1E8F7);

            canvas.rect(left + STOP_LEFT, pauseY, STOP_WIDTH, buttonHeight, 6,
                    stopHovered ? 0xFFA53D50 : 0xFF6E2939);
            canvas.border(left + STOP_LEFT, pauseY, STOP_WIDTH, buttonHeight, 6, 1,
                    stopHovered ? 0xFFE47A87 : 0x995B2636);
            canvas.rect(left + STOP_LEFT + 12, pauseY + 9, 8, 8, 2, 0xFFFFDDE1);
        } finally {
            canvas.end();
        }
    }

    private UiViewport overlayViewport() {
        var window = mc.getWindow();
        return UiViewport.of(window.getWidth(), window.getHeight(), window.getScreenWidth(), 1);
    }

    private float overlayPointerX(UiViewport viewport) {
        var window = mc.getWindow();
        double guiX = mc.mouseHandler.xpos() * window.getGuiScaledWidth() / Math.max(1, window.getScreenWidth());
        return viewport.pointerX(guiX, window.getGuiScaledWidth());
    }

    private float overlayPointerY(UiViewport viewport) {
        var window = mc.getWindow();
        double guiY = mc.mouseHandler.ypos() * window.getGuiScaledHeight() / Math.max(1, window.getScreenHeight());
        return viewport.pointerY(guiY, window.getGuiScaledHeight());
    }

    private static void drawOverlayCentered(UiCanvas canvas, UiFont font,
                                            String text, float center, float y, float size, int color) {
        font.draw(canvas, text, center - font.width(text, size) / 2, y, size, color);
    }

    public static void shutdownActive() {
        Module module = Modules.get().getByName("AIControl");
        AIControl current = module instanceof AIControl ? (AIControl) module : active;
        if (current != null) {
            current.onDisable();
            current.modelState.clearMemoryKeys();
        }
    }

    /** Called before ModuleConfig can enable this module. Never part of module presets. */
    public void restoreModelConfiguration(JsonObject json, Path credentialsFile) {
        if (service != null) return;
        if (json == null && !modelState.capture().getAsJsonArray("models").isEmpty()) return;
        modelState.destroy();
        modelState = new AIControlService.ModelState(mc == null ? null : new AICredentialStore(credentialsFile), () -> {
            if (mc != null) mc.execute(ConfigManager::save);
        });
        modelState.restore(json);
        accountModels.clear();
        if (json != null && json.has("accountModels") && json.get("accountModels").isJsonObject()) {
            JsonObject selections = json.getAsJsonObject("accountModels");
            selections.entrySet().forEach(entry -> {
                try {
                    if (entry.getValue().isJsonPrimitive()) {
                        String modelId = entry.getValue().getAsString();
                        if (modelId.isEmpty() || modelId.matches("[0-9a-fA-F-]{36}")) {
                            accountModels.put(UUID.fromString(entry.getKey()), modelId);
                        }
                    }
                } catch (RuntimeException ignored) { }
            });
        }
    }

    public JsonObject captureModelConfiguration() {
        if (service != null && conversationAccount != null) accountModelId();
        JsonObject result = modelState.capture();
        JsonObject selections = new JsonObject();
        accountModels.forEach((account, model) -> selections.addProperty(account.toString(), model));
        result.add("accountModels", selections);
        return result;
    }

    AIControlService.ModelState sharedModels() { return modelState; }
    AIControlService workspaceService() { return service; }
    String accountSessionId() {
        memory();
        return conversationAccount == null ? AISessionMemory.LOCAL_CONTROL_SESSION_ID.toString() : conversationAccount.toString();
    }
    String accountModelId() {
        if (mc == null) return "";
        memory();
        if (service != null) {
            String selected = service.status().get("activeModelId").getAsString();
            if (selected.isEmpty()) accountModels.remove(conversationAccount); else accountModels.put(conversationAccount, selected);
        }
        return accountModels.getOrDefault(conversationAccount, "");
    }
    void accountModelId(String modelId) {
        if (mc == null) return;
        memory();
        if (modelId == null || modelId.isEmpty()) accountModels.remove(conversationAccount);
        else accountModels.put(conversationAccount, modelId);
    }
    AISessionMemory memory() {
        if (mc == null) {
            if (conversation == null) conversation = new AIControlConversation();
            return conversation.memory();
        }
        UUID account = mc.getUser().getProfileId();
        if (conversation == null || !account.equals(conversationAccount)) {
            if (conversation != null) conversation.memory().flushAsync();
            conversationAccount = account;
            conversation = conversations.computeIfAbsent(account, ignored -> new AIControlConversation());
        }
        if (!memoryBoundAccounts.contains(account) && BasaltClient.PLATFORM != null) {
            UUID memoryId = account.equals(legacyControlAccount) ? AISessionMemory.LOCAL_CONTROL_SESSION_ID
                    : UUID.nameUUIDFromBytes(("basalt:ai:control:" + account).getBytes(StandardCharsets.UTF_8));
            conversation.bindMemory(sessionMemory(memoryId));
            memoryBoundAccounts.add(account);
        }
        modelState.protectMemory(conversation.memory());
        return conversation.memory();
    }

    /** Legacy control and restored account sessions share one writer for the same directory. */
    AISessionMemory sessionMemory(UUID id) {
        return sessionMemories.computeIfAbsent(id,
                key -> AISessionMemory.open(BasaltClient.PLATFORM.getGameDir().resolve("basalt"), key));
    }
    com.google.gson.JsonArray conversation() { memory(); return conversation.snapshot(); }
    public static java.util.concurrent.CompletableFuture<?> flushMemory() {
        if (Modules.initialized() && Modules.get().getByName("AIControl") instanceof AIControl ai) {
            ai.memory();
            return java.util.concurrent.CompletableFuture.allOf(ai.conversations.values().stream()
                    .map(value -> requireSaved(value.memory())).toArray(java.util.concurrent.CompletableFuture<?>[]::new));
        }
        return java.util.concurrent.CompletableFuture.completedFuture(true);
    }
    static java.util.concurrent.CompletableFuture<Boolean> requireSaved(AISessionMemory memory) {
        return memory.flushAsync().thenApply(saved -> {
            if (!saved) throw new java.util.concurrent.CompletionException(new IOException("AI session memory could not be saved"));
            return true;
        });
    }

    public static void receiveChat(java.util.UUID sender, String text) { AICommunication.receive(sender, text); }

    @Override
    public void onDisable() {
        if (service != null && conversationAccount != null) accountModelId();
        if (communication != null) { communication.close(); communication = null; }
        boolean restoreMouse = releasedMouse;
        announceWebUi = false;
        if (active == this) {
            active = null;
        }
        if (server != null) {
            server.close();
            server = null;
        }
        if (service != null) {
            service.close();
            service = null;
        }
        if (mc != null && AIControlInputPolicy.restoreMouse(restoreMouse,
                mc.player != null && mc.level != null, mc.screen != null, mc.isWindowActive()) && mc.mouseHandler != null) {
            mc.mouseHandler.grabMouse();
        }
        releasedMouse = false;
        for (AIControlConversation value : conversations.values()) value.memory().flushAsync();
        if (conversation != null) conversation.memory().flushAsync();
    }
}
