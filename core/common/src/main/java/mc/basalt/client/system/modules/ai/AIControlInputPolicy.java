package mc.basalt.client.system.modules.ai;

import mc.basalt.client.system.settings.KeybindSetting;
import org.lwjgl.glfw.GLFW;

/** Separates the module's status display from ownership of game input. */
final class AIControlInputPolicy {
    private AIControlInputPolicy() { }

    enum Shortcut { NONE, PAUSE, EMERGENCY_STOP }

    static Shortcut shortcut(int key, int action, int pauseKey, int stopKey, boolean capturingBinding) {
        if (capturingBinding || action != GLFW.GLFW_PRESS || key == KeybindSetting.NONE
                || !KeybindSetting.isValidKey(key)) return Shortcut.NONE;
        if (key == stopKey) return Shortcut.EMERGENCY_STOP;
        return key == pauseKey ? Shortcut.PAUSE : Shortcut.NONE;
    }

    static boolean allowPause(boolean screenOpen, boolean focused, boolean shortcutAvailable) {
        return !screenOpen && focused && shortcutAvailable;
    }

    static boolean suppressGameplayKey(boolean takingInput, boolean screenOpen, int action, boolean gameplayKey) {
        return takingInput && !screenOpen && gameplayKey
                && (action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT);
    }

    static boolean showOverlay(boolean running, boolean inWorld, boolean screenOpen) {
        return running && inWorld && !screenOpen;
    }

    static boolean detachMouse(boolean running, boolean takingInput, boolean inWorld) {
        return running && takingInput && inWorld;
    }

    static boolean restoreMouse(boolean releasedByAi, boolean inWorld, boolean screenOpen, boolean focused) {
        return releasedByAi && inWorld && !screenOpen && focused;
    }
}
