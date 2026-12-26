package mc.basalt.client.system.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.tweaks.TweakGroups;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.system.settings.Setting;
import mc.basalt.client.system.settings.StringSetting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 配置与预设共用模块序列化和应用顺序，保持现有 JSON 格式。 */
final class ModuleConfig {
    private ModuleConfig() {
    }

    static JsonObject capture() {
        JsonObject result = new JsonObject();
        for (Module module : Modules.get().getStored()) {
            JsonObject state = new JsonObject();
            state.addProperty("enabled", module.isEnabled());
            state.addProperty("key", module.getKey());
            JsonObject settings = new JsonObject();
            for (Setting<?> setting : module.getSettings()) {
                if (setting instanceof BooleanSetting bool) {
                    settings.addProperty(setting.getName(), bool.get());
                } else if (setting instanceof DoubleSetting number) {
                    settings.addProperty(setting.getName(), number.get());
                } else if (setting instanceof ModeSetting mode) {
                    settings.addProperty(setting.getName(), mode.get());
                } else if (setting instanceof KeybindSetting keybind) {
                    settings.addProperty(setting.getName(), keybind.get());
                } else if (setting instanceof StringSetting text) {
                    settings.addProperty(setting.getName(), text.get());
                }
            }
            state.add("settings", settings);
            result.add(module.getName(), state);
        }
        return result;
    }

    static void loadConfig(JsonObject modules) {
        apply(read(modules, false));
    }

    static void loadConfig(JsonObject modules, List<Module> selected) {
        apply(read(modules, false, selected));
    }

    static void applyPreset(JsonObject modules) {
        // 完成全部校验后才修改状态，坏预设不能只应用一半。
        List<State> states = read(modules, true);
        List<State> previous = read(capture(), true);
        try {
            apply(states);
        } catch (RuntimeException failure) {
            try {
                apply(previous);
            } catch (RuntimeException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    private static List<State> read(JsonObject modules, boolean preset) {
        return read(modules, preset, Modules.get().getStored());
    }

    private static List<State> read(JsonObject modules, boolean preset, List<Module> selected) {
        modules = migrateGroups(modules);
        List<State> states = new ArrayList<>();
        for (Module module : selected) {
            if (!modules.has(module.getName())) {
                if (preset && !workspaceController(module)) {
                    states.add(new State(module, false, module.getKey(), List.of()));
                }
                continue;
            }
            try {
                states.add(readState(module, ConfigValues.object(modules.get(module.getName())), preset));
            } catch (IllegalArgumentException e) {
                if (preset) {
                    throw e;
                }
                BasaltClient.LOG.warn("Skipping invalid configuration for module {}", module.getName(), e);
            }
        }
        return states;
    }

    private static JsonObject migrateGroups(JsonObject source) {
        JsonObject migrated = source.deepCopy();
        for (var group : TweakGroups.groups()) {
            if (migrated.has(group.getName())) continue;
            boolean enabled = group.options().stream().anyMatch(option -> {
                JsonElement entry = source.get(option.getName());
                if (entry == null || !entry.isJsonObject()) return false;
                JsonElement state = entry.getAsJsonObject().get("enabled");
                return state != null && state.isJsonPrimitive() && state.getAsJsonPrimitive().isBoolean() && state.getAsBoolean();
            });
            JsonObject state = new JsonObject();
            state.addProperty("enabled", enabled);
            state.addProperty("key", group.getKey());
            migrated.add(group.getName(), state);
        }
        return migrated;
    }

    private static State readState(Module module, JsonObject json, boolean strict) {
        boolean enabled = readValue(json, "enabled", false, ConfigValues::bool, strict);
        if (workspaceController(module)) enabled = module.isEnabled();
        int key = readValue(json, "key", module.getKey(), value -> {
            int code = ConfigValues.integer(value);
            if (code != -1 && (code < 0 || code > 348) && (code < -107 || code > -100)) {
                throw new IllegalArgumentException("Invalid key binding: " + code);
            }
            return code;
        }, strict);
        JsonObject settings = readValue(json, "settings", new JsonObject(), ConfigValues::object, strict);
        List<Runnable> changes = new ArrayList<>();
        for (Setting<?> setting : module.getSettings()) {
            Runnable change = readValue(settings, setting.getName(), null, value -> readSetting(setting, value), strict);
            if (change != null) {
                changes.add(change);
            }
        }
        return new State(module, enabled, workspaceController(module) ? -1 : key, changes);
    }

    private static boolean workspaceController(Module module) {
        return module instanceof mc.basalt.client.system.modules.ai.AIControl || module instanceof mc.basalt.client.system.modules.ai.AIPlayer;
    }

    private static Runnable readSetting(Setting<?> setting, JsonElement value) {
        if (setting instanceof BooleanSetting bool) {
            boolean parsed = ConfigValues.bool(value);
            return () -> bool.set(parsed);
        }
        if (setting instanceof DoubleSetting number) {
            double parsed = ConfigValues.number(value);
            return () -> number.set(parsed);
        }
        if (setting instanceof ModeSetting mode) {
            String parsed = ConfigValues.string(value);
            if (!mode.isValid(parsed)) {
                throw new IllegalArgumentException("Unknown mode: " + parsed);
            }
            return () -> mode.set(parsed);
        }
        if (setting instanceof KeybindSetting keybind) {
            int parsed = ConfigValues.integer(value);
            if (!KeybindSetting.isValidKey(parsed)) {
                throw new IllegalArgumentException("Invalid keyboard binding: " + parsed);
            }
            return () -> keybind.set(parsed);
        }
        if (setting instanceof StringSetting text) {
            String parsed = ConfigValues.string(value);
            if (parsed.length() > StringSetting.MAX_LENGTH || parsed.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Invalid setting text");
            }
            return () -> text.set(parsed);
        }
        return null;
    }

    private static <T> T readValue(JsonObject json, String name, T fallback, Function<JsonElement, T> reader, boolean strict) {
        if (!json.has(name)) {
            return fallback;
        }
        try {
            return reader.apply(json.get(name));
        } catch (IllegalArgumentException e) {
            if (strict) {
                throw new IllegalArgumentException("Invalid value for " + name, e);
            }
            BasaltClient.LOG.warn("Ignoring invalid configuration value: {}", name, e);
            return fallback;
        }
    }

    private static void apply(List<State> states) {
        boolean wasBatchApplying = Module.batchApplying;
        Module.batchApplying = true;
        try {
            for (State state : states) {
                if (!state.enabled) {
                    state.module.setEnabled(false);
                }
            }
            for (State state : states) {
                state.module.setKey(state.key);
                state.settings.forEach(Runnable::run);
            }
            for (State state : states) {
                if (state.enabled) {
                    state.module.setEnabled(true);
                }
            }
        } finally {
            Module.batchApplying = wasBatchApplying;
        }
    }

    private record State(Module module, boolean enabled, int key, List<Runnable> settings) {
    }
}
