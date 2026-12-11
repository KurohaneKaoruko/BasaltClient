package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.system.settings.Setting;
import mc.basalt.client.system.settings.StringSetting;

/** Individually bindable, persisted tweaks using the normal Basalt module lifecycle. */
public class TweakModule extends Module {
    private static final java.util.Map<String, Module> LOOKUP = new java.util.concurrent.ConcurrentHashMap<>();
    private final String englishDescription;

    public TweakModule(String name, String displayName, String description, String englishDescription, Category category) {
        super(name, displayName, description, category);
        this.englishDescription = englishDescription;
    }

    public String englishDescription() {
        return englishDescription;
    }

    public TweakModule bool(String name, boolean value) {
        addSetting(new BooleanSetting(name, value));
        return this;
    }

    public TweakModule number(String name, double value, double min, double max, double step) {
        addSetting(new DoubleSetting(name, value, min, max, step));
        return this;
    }

    public TweakModule mode(String name, String value, String... choices) {
        addSetting(new ModeSetting(name, value, choices));
        return this;
    }

    public TweakModule text(String name, String value) {
        addSetting(new StringSetting(name, value));
        return this;
    }

    public TweakModule key(String name, int value) {
        addSetting(new KeybindSetting(name, value));
        return this;
    }

    public static boolean enabled(String name) {
        Module module = find(name);
        TweakGroup group = TweakGroups.parent(name);
        return module != null && module.isEnabled() && (group == null || group.isEnabled()) && !SessionIsolation.isBackgroundContext();
    }

    private static Module find(String name) {
        return Modules.initialized() ? LOOKUP.computeIfAbsent(name, key -> Modules.get().getByName(key)) : null;
    }

    private static Object value(String moduleName, String key, Object fallback) {
        Module module = find(moduleName);
        if (module == null) return fallback;
        for (Setting<?> setting : module.getSettings()) {
            String name = setting.getName();
            if (name.equals(key) || name.endsWith(" / " + key)) return setting.get();
        }
        return fallback;
    }

    public static boolean bool(String module, String key) {
        return (Boolean) value(module, key, false);
    }

    public static double number(String module, String key) {
        return ((Number) value(module, key, 0.0)).doubleValue();
    }

    public static int integer(String module, String key) {
        return ((Number) value(module, key, 0)).intValue();
    }

    public static String string(String module, String key) {
        return (String) value(module, key, "");
    }
}
