package mc.basalt.client.system.config;

import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** 配置预设：模块开关、按键与参数保存于 basalt/presets/<名称>.json。 */
public final class PresetManager {
    private static String activePreset;

    private PresetManager() {
    }

    /** 当前激活的预设名（null = 未加载，或加载后配置已被修改）。 */
    public static String getActivePreset() {
        return activePreset;
    }

    public static void invalidateActive() {
        activePreset = null;
    }

    private static Path presetsDir() {
        return BasaltClient.PLATFORM.getGameDir().resolve("basalt/presets");
    }

    private static Path presetFile(String name) {
        return presetsDir().resolve(name + ".json");
    }

    /** 名称限制同时应用于 GUI、命令和直接调用，兼容 Windows 保留设备名。 */
    public static boolean isValidName(String name) {
        return name != null && name.matches("[\\w\\-\\u4e00-\\u9fa5]{1,32}")
                && !name.matches("(?i:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])");
    }

    public static List<String> list() {
        Path directory = presetsDir();
        if (Files.notExists(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .map(name -> name.substring(0, name.length() - 5))
                    .filter(PresetManager::isValidName)
                    .sorted()
                    .toList();
        } catch (IOException e) {
            BasaltClient.LOG.error("Failed to list presets in {}", directory, e);
            return List.of();
        }
    }

    public static boolean save(String name) {
        if (!isValidName(name)) {
            return false;
        }
        JsonObject root = new JsonObject();
        root.addProperty("name", name);
        root.add("modules", ModuleConfig.capture());
        try {
            JsonFileStore.write(presetFile(name), root);
            activePreset = name;
            return true;
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to save preset {}", name, e);
            return false;
        }
    }

    /** 预设中未包含的模块关闭；旧预设未保存按键时保留现有按键。 */
    public static boolean apply(String name) {
        if (!isValidName(name) || !Files.isRegularFile(presetFile(name))) {
            return false;
        }
        JsonObject previous = ModuleConfig.capture();
        String previousActive = activePreset;
        try {
            JsonObject root = JsonFileStore.read(presetFile(name));
            ModuleConfig.applyPreset(ConfigValues.object(root.get("modules")));
            activePreset = name;
            ConfigManager.save();
            return true;
        } catch (IOException | RuntimeException e) {
            activePreset = previous.equals(ModuleConfig.capture()) ? previousActive : null;
            BasaltClient.LOG.error("Failed to apply preset {}", name, e);
            return false;
        }
    }

    public static boolean delete(String name) {
        if (!isValidName(name) || !Files.isRegularFile(presetFile(name))) {
            return false;
        }
        try {
            boolean deletingActive = activePreset != null && presetFile(name).equals(presetFile(activePreset));
            Files.delete(presetFile(name));
            if (deletingActive) {
                activePreset = null;
            }
            return true;
        } catch (IOException e) {
            BasaltClient.LOG.error("Failed to delete preset {}", name, e);
            return false;
        }
    }
}
