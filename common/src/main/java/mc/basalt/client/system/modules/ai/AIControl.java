package mc.basalt.client.system.modules.ai;

import com.mojang.blaze3d.platform.InputConstants;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.gui.ModuleSettingsScreen;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.config.MacroManager;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.config.AICredentialStore;
import mc.basalt.client.system.settings.KeybindSetting;
import com.google.gson.JsonObject;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import mc.basalt.client.utils.GuiUtil;

import java.io.IOException;
import java.nio.file.Path;
import org.lwjgl.glfw.GLFW;

/** Starts the loopback-only AI task UI while this module is enabled. */
public final class AIControl extends Module {
    private static final int OVERLAY_TOP = 8;
    private static final int OVERLAY_HEIGHT = 28;
    private static final int OVERLAY_WIDTH = 192;
    private static final int PAUSE_LEFT = 108;
    private static final int PAUSE_WIDTH = 45;
    private static final int STOP_LEFT = 158;
    private static final int STOP_WIDTH = 29;
    private static volatile AIControl active;
    private final KeybindSetting pauseKey = new KeybindSetting("暂停/继续快捷键", GLFW.GLFW_KEY_F7);
    private final KeybindSetting stopKey = new KeybindSetting("急停快捷键", GLFW.GLFW_KEY_F8);
    private volatile AIControlService service;
    private AIControlServer server;
    private boolean announceWebUi;
    private AIControlService.ModelState modelState = new AIControlService.ModelState();
    private boolean releasedMouse;

    public AIControl() {
        super("AIControl", "AI 操控", "启动本地 AI 任务面板，按目标自主执行受限动作，支持急停快捷键。", Category.Misc);
        addSetting(pauseKey);
        addSetting(stopKey);
    }

    @Override
    public void onEnable() {
        service = new AIControlService(mc, modelState);
        server = new AIControlServer(service);
        try {
            server.start();
            active = this;
        } catch (IOException failure) {
            disable();
            String message = "无法启动 AI 面板：本地端口 8765 不可用，请检查是否已有另一个客户端启用 AIControl。";
            NotificationManager.show("AI 操控", message, NotificationManager.Type.ERROR, 6000);
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal("[Basalt AI] " + message)
                        .withStyle(ChatFormatting.RED), false);
            }
            BasaltClient.LOG.warn("Unable to start the local AI panel on port 8765", failure);
            return;
        }
        announceWebUi = true;
        announceWebUi();
    }

    private void announceWebUi() {
        if (!announceWebUi || mc.player == null) return;
        Component link = Component.literal(AIControlServer.UI_URI.toString()).withStyle(style -> style
                .withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, AIControlServer.UI_URI.toString()))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("在浏览器中打开 AI 任务面板"))));
        mc.player.displayClientMessage(Component.literal("[Basalt AI] 面板已启动，点击打开：")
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
        AIControl current = active;
        return current != null && current.isEnabled() && current.service != null
                && current.shortcut(key, action) == AIControlInputPolicy.Shortcut.EMERGENCY_STOP && emergencyStop();
    }

    public static boolean emergencyStop() {
        AIControl current = active;
        AIControlService currentService = current == null ? null : current.service;
        if (currentService != null) {
            currentService.requestEmergencyStop();
            return true;
        }
        return false;
    }

    public static boolean isMouseDetached() {
        AIControl current = active;
        return current != null && AIControlInputPolicy.detachMouse(current.service != null,
                current.service != null && current.service.isTakingInput(), current.mc.player != null && current.mc.level != null);
    }

    public static boolean isMiningActive() {
        AIControl current = active;
        return current != null && current.service != null && current.service.isMiningActive();
    }

    public static boolean isMovementActive() {
        AIControl current = active;
        return current != null && current.isEnabled() && current.service != null
                && current.service.isMovementActive();
    }

    public static boolean handleMouseButton(long window, int button, int action) {
        if (!isMouseDetached()) return false;
        AIControl current = active;
        if (current.mc.screen != null || current.mc.getWindow().getWindow() != window) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS) {
            Minecraft client = current.mc;
            double x = client.mouseHandler.xpos() * client.getWindow().getGuiScaledWidth() / client.getWindow().getScreenWidth();
            double y = client.mouseHandler.ypos() * client.getWindow().getGuiScaledHeight() / client.getWindow().getScreenHeight();
            int left = client.getWindow().getGuiScaledWidth() / 2 - OVERLAY_WIDTH / 2;
            if (x >= left + STOP_LEFT && x < left + STOP_LEFT + STOP_WIDTH
                    && y >= OVERLAY_TOP && y < OVERLAY_TOP + OVERLAY_HEIGHT) {
                current.disable();
            } else if (x >= left + PAUSE_LEFT && x < left + PAUSE_LEFT + PAUSE_WIDTH
                    && y >= OVERLAY_TOP && y < OVERLAY_TOP + OVERLAY_HEIGHT) {
                current.service.requestPause(!current.service.isPaused());
            }
        }
        return true;
    }

    public static void renderOverlay(GuiGraphics graphics) {
        AIControl current = active;
        if (current == null || !AIControlInputPolicy.showOverlay(current.service != null,
                current.mc.player != null && current.mc.level != null, current.mc.screen != null)) return;
        Minecraft client = current.mc;
        int left = client.getWindow().getGuiScaledWidth() / 2 - OVERLAY_WIDTH / 2;
        boolean paused = current.service.isPaused();
        double x = client.mouseHandler.xpos() * client.getWindow().getGuiScaledWidth() / client.getWindow().getScreenWidth();
        double y = client.mouseHandler.ypos() * client.getWindow().getGuiScaledHeight() / client.getWindow().getScreenHeight();
        boolean pauseHovered = !paused && x >= left + PAUSE_LEFT && x < left + PAUSE_LEFT + PAUSE_WIDTH
                && y >= OVERLAY_TOP && y < OVERLAY_TOP + OVERLAY_HEIGHT;
        boolean stopHovered = !paused && x >= left + STOP_LEFT && x < left + STOP_LEFT + STOP_WIDTH
                && y >= OVERLAY_TOP && y < OVERLAY_TOP + OVERLAY_HEIGHT;
        graphics.fill(left, OVERLAY_TOP, left + OVERLAY_WIDTH, OVERLAY_TOP + OVERLAY_HEIGHT, 0xE6241B32);
        GuiUtil.border(graphics, left, OVERLAY_TOP, OVERLAY_WIDTH, OVERLAY_HEIGHT, 0xFF775293);
        UiKit.drawText(graphics, paused ? "AI 暂停·手动" : "AI 操控中", left + 10, 17, 0xFFE5D5F7);
        graphics.fill(left + PAUSE_LEFT, 12, left + PAUSE_LEFT + PAUSE_WIDTH, 32,
                pauseHovered ? 0xFF9166BD : paused ? 0xFF805AAC : 0xFF49335F);
        String pauseLabel = paused ? "继续" : "暂停";
        UiKit.drawCenteredText(graphics, pauseLabel, left + PAUSE_LEFT + PAUSE_WIDTH / 2, 17, 0xFFF2E8FF);
        graphics.fill(left + STOP_LEFT, 12, left + STOP_LEFT + STOP_WIDTH, 32,
                stopHovered ? 0xFFC94A5B : 0xFF8F2638);
        UiKit.drawCenteredText(graphics, "■", left + STOP_LEFT + STOP_WIDTH / 2, 17, 0xFFFFE7EA);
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
    }

    public JsonObject captureModelConfiguration() {
        return modelState.capture();
    }

    @Override
    public void onDisable() {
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
    }
}
