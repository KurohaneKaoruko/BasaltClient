package mc.basalt.client.system.settings;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A keyboard-only binding; NONE explicitly disables the shortcut. */
public class KeybindSetting extends Setting<Integer> {
    public static final int NONE = -1;

    public KeybindSetting(String name, int defaultValue, Supplier<Boolean> visible, Consumer<Integer> onChanged) {
        super(name, validate(defaultValue), visible, onChanged);
    }

    public KeybindSetting(String name, int defaultValue) {
        this(name, defaultValue, null, null);
    }

    public static boolean isValidKey(int key) {
        return key == NONE || key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_APOSTROPHE
                || key >= GLFW.GLFW_KEY_COMMA && key <= GLFW.GLFW_KEY_9
                || key == GLFW.GLFW_KEY_SEMICOLON || key == GLFW.GLFW_KEY_EQUAL
                || key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_RIGHT_BRACKET
                || key == GLFW.GLFW_KEY_GRAVE_ACCENT
                || key >= GLFW.GLFW_KEY_WORLD_1 && key <= GLFW.GLFW_KEY_WORLD_2
                || key >= GLFW.GLFW_KEY_ESCAPE && key <= GLFW.GLFW_KEY_END
                || key >= GLFW.GLFW_KEY_CAPS_LOCK && key <= GLFW.GLFW_KEY_PAUSE
                || key >= GLFW.GLFW_KEY_F1 && key <= GLFW.GLFW_KEY_F25
                || key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_EQUAL
                || key >= GLFW.GLFW_KEY_LEFT_SHIFT && key <= GLFW.GLFW_KEY_MENU;
    }

    private static int validate(Integer key) {
        if (key == null || !isValidKey(key)) {
            throw new IllegalArgumentException("Invalid keyboard binding: " + key);
        }
        return key;
    }

    @Override
    public void set(Integer newValue) {
        super.set(validate(newValue));
    }

    public String getKeyName() {
        int key = get();
        if (key == NONE) return "NONE";
        try {
            String localized = InputConstants.getKey(key, -1).getDisplayName().getString();
            if (localized != null && !localized.isBlank()) return localized.toUpperCase(Locale.ROOT);
        } catch (Exception ignored) {
        }
        return "KEY_" + key;
    }
}
