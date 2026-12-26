package mc.basalt.client.system.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Exercises the real config and preset paths with an isolated registry and game directory. */
public final class AIControlConfigTests {
    private static int checks;
    private AIControlConfigTests() { }

    public static void run(Path directory, AIControl ai, String inventedKey) throws Exception {
        var registry = Modules.get().getAll();
        var previousModules = new ArrayList<>(registry);
        Platform previousPlatform = BasaltClient.PLATFORM;
        var initialized = Modules.class.getDeclaredField("initialized");
        initialized.setAccessible(true);
        boolean wasInitialized = initialized.getBoolean(Modules.get());
        boolean previousBatch = Module.batchApplying;
        boolean rainbow = ThemeManager.get().isRainbow();
        var captured = ai.captureModelConfiguration();
        var bindings = ai.getSettings().stream().filter(KeybindSetting.class::isInstance).map(KeybindSetting.class::cast).toList();
        require(bindings.size() == 2, "AIControl exposes two editable keyboard settings");
        KeybindSetting pause = bindings.get(0);
        KeybindSetting stop = bindings.get(1);
        int previousPause = pause.get();
        int previousStop = stop.get();
        require(pause.getDefaultValue() == GLFW.GLFW_KEY_F7 && stop.getDefaultValue() == GLFW.GLFW_KEY_F8,
                "Existing F7/F8 behavior remains the default");
        final boolean[] readyAtEnable = {false};
        Module probe = new Module("AIConfigProbe", "test", "test", Category.Misc) {
            @Override public void onEnable() {
                readyAtEnable[0] = ai.captureModelConfiguration().equals(captured);
            }
        };
        try {
            registry.clear();
            registry.add(ai);
            registry.add(probe);
            initialized.setBoolean(Modules.get(), true);
            BasaltClient.PLATFORM = new TestPlatform(directory);
            Module.batchApplying = false;
            boolean previouslyEnabled = ai.isEnabled();
            JsonObject legacyToggle = JsonParser.parseString("{\"AIControl\":{\"enabled\":" + !previouslyEnabled
                    + ",\"key\":297,\"settings\":{}}}").getAsJsonObject();
            ModuleConfig.loadConfig(legacyToggle);
            require(ai.isEnabled() == previouslyEnabled && ai.getKey() == -1,
                    "Legacy generic enabled/key fields cannot start or stop the workspace controller");
            ModuleConfig.applyPreset(legacyToggle);
            require(ai.isEnabled() == previouslyEnabled && ai.getKey() == -1,
                    "A module preset cannot acquire AI input or restore an obsolete toggle binding");
            pause.set(GLFW.GLFW_KEY_F9);
            stop.set(KeybindSetting.NONE);
            ConfigManager.save();
            Path file = directory.resolve("basalt/config.json");
            JsonObject saved = JsonFileStore.read(file);
            JsonObject savedSettings = saved.getAsJsonObject("modules").getAsJsonObject("AIControl").getAsJsonObject("settings");
            require(savedSettings.get(pause.getName()).getAsInt() == GLFW.GLFW_KEY_F9
                            && savedSettings.get(stop.getName()).getAsInt() == KeybindSetting.NONE,
                    "ConfigManager saves custom and cleared AI shortcuts in the existing module settings");
            require(saved.getAsJsonObject("aiControl").equals(captured), "ConfigManager captures AI metadata even while disabled");
            require(!Files.readString(file).contains(inventedKey) && !Files.readString(file).contains("apiKey")
                    && !Files.readString(file).contains("Authorization"), "ConfigManager never writes AI credentials to its ordinary config");
            require(!ModuleConfig.capture().toString().contains(inventedKey), "Generic module captures exclude stored credentials");
            require(PresetManager.save("ai-isolation"), "An isolated preset can be saved");
            JsonObject preset = JsonFileStore.read(directory.resolve("basalt/presets/ai-isolation.json"));
            require(!preset.toString().contains(inventedKey) && !preset.has("aiControl")
                    && !preset.toString().contains("apiKey"), "Presets export module settings without models or credentials");
            pause.set(KeybindSetting.NONE);
            stop.set(GLFW.GLFW_KEY_F10);
            require(PresetManager.getActivePreset() == null, "Editing AI shortcuts invalidates the active preset");
            require(PresetManager.apply("ai-isolation") && pause.get() == GLFW.GLFW_KEY_F9 && stop.get() == KeybindSetting.NONE,
                    "Saved presets restore both custom and NONE shortcuts");

            saved.getAsJsonObject("modules").getAsJsonObject("AIConfigProbe").addProperty("enabled", true);
            JsonFileStore.write(file, saved);
            pause.reset();
            stop.reset();
            ConfigManager.load(file);
            require(readyAtEnable[0], "AI models restore before configuration can enable any module");
            require(pause.get() == GLFW.GLFW_KEY_F9 && stop.get() == KeybindSetting.NONE,
                    "ConfigManager restores custom and cleared AI shortcuts");
            pause.set(KeybindSetting.NONE);
            JsonObject cleared = ModuleConfig.capture();
            require(PresetManager.save("ai-cleared"), "A preset with both shortcuts cleared can be saved");
            pause.reset();
            stop.reset();
            require(PresetManager.apply("ai-cleared") && pause.get() == KeybindSetting.NONE && stop.get() == KeybindSetting.NONE,
                    "A persisted preset round-trips NONE for both shortcuts");
            pause.reset();
            stop.reset();
            ModuleConfig.loadConfig(cleared);
            require(pause.get() == KeybindSetting.NONE && stop.get() == KeybindSetting.NONE,
                    "Both shortcuts can remain cleared through module configuration round-trip");
            pause.reset();
            stop.reset();
            JsonObject oldModules = JsonParser.parseString("{\"AIControl\":{\"settings\":{}}}").getAsJsonObject();
            ModuleConfig.loadConfig(oldModules);
            require(pause.get() == GLFW.GLFW_KEY_F7 && stop.get() == GLFW.GLFW_KEY_F8,
                    "Old configuration without shortcut fields retains defaults");
            pause.set(GLFW.GLFW_KEY_F9);
            stop.set(KeybindSetting.NONE);
            ModuleConfig.applyPreset(oldModules);
            require(pause.get() == GLFW.GLFW_KEY_F9 && stop.get() == KeybindSetting.NONE,
                    "Old presets without shortcut fields preserve existing bindings");
            for (String invalid : List.of("null", "true", "\"297\"", "297.5", "-100", "0", "270", "349", "2147483648")) {
                stop.set(GLFW.GLFW_KEY_F10);
                JsonObject settings = new JsonObject();
                settings.addProperty(pause.getName(), GLFW.GLFW_KEY_F11);
                settings.add(stop.getName(), JsonParser.parseString(invalid));
                JsonObject state = new JsonObject();
                state.add("settings", settings);
                JsonObject modules = new JsonObject();
                modules.add("AIControl", state);
                ModuleConfig.loadConfig(modules);
                require(pause.get() == GLFW.GLFW_KEY_F11 && stop.get() == GLFW.GLFW_KEY_F10,
                        "Invalid shortcut config is ignored while other valid settings load: " + invalid);
                pause.set(GLFW.GLFW_KEY_F9);
                JsonObject before = ModuleConfig.capture();
                boolean rejected = false;
                try {
                    ModuleConfig.applyPreset(modules);
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                require(rejected && ModuleConfig.capture().equals(before),
                        "Invalid preset shortcut rejects the whole preset before any change: " + invalid);
            }
            JsonObject legacy = new JsonObject();
            JsonObject theme = new JsonObject();
            theme.addProperty("rainbow", !rainbow);
            legacy.add("theme", theme);
            JsonFileStore.write(file, legacy);
            ConfigManager.load(file);
            require(ThemeManager.get().isRainbow() != rainbow && ai.captureModelConfiguration().equals(captured),
                    "A missing legacy AI field leaves unrelated theme and existing models intact");
        } finally {
            Module.batchApplying = true;
            probe.disable();
            registry.clear();
            registry.addAll(previousModules);
            initialized.setBoolean(Modules.get(), wasInitialized);
            BasaltClient.PLATFORM = previousPlatform;
            ThemeManager.get().setRainbow(rainbow);
            Module.batchApplying = previousBatch;
            pause.set(previousPause);
            stop.set(previousStop);
            PresetManager.invalidateActive();
        }
        System.out.println("AIControl config integration checks passed: " + checks);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }

    private record TestPlatform(Path directory) implements Platform {
        @Override public String getLoaderName() { return "test"; }
        @Override public String getModVersion() { return "test"; }
        @Override public Path getGameDir() { return directory; }
        @Override public void registerKeyMapping(KeyMapping mapping) { }
    }
}
