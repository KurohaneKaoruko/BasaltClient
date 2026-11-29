package mc.basalt.client.system.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

public class ConfigManager {
    private static boolean savingBlocked;

    /** 通过 Platform 抽象获取游戏目录（Fabric / NeoForge 通用）。 */
    private static Path configFile() {
        return BasaltClient.PLATFORM.getGameDir().resolve("basalt/config.json");
    }

    public static void save() {
        if (BasaltClient.PLATFORM == null || !Modules.initialized() || Module.batchApplying || savingBlocked) {
            return;
        }
        JsonObject json = new JsonObject();
        json.add("modules", ModuleConfig.capture());

        ThemeManager theme = ThemeManager.get();
        JsonObject themeJson = new JsonObject();
        themeJson.addProperty("accentColor", Integer.toHexString(theme.getAccentColor()));
        themeJson.addProperty("rainbow", theme.isRainbow());
        themeJson.addProperty("rainbowSpeed", theme.getRainbowSpeed());
        themeJson.addProperty("listMode", theme.getListMode());
        themeJson.addProperty("hudBackground", theme.isHudBackgroundEnabled());
        themeJson.addProperty("hudBackgroundAlpha", theme.getHudBackgroundAlpha());
        themeJson.addProperty("language", theme.getLanguage());
        json.add("theme", themeJson);

        JsonObject hudJson = new JsonObject();
        for (HudElement element : HudManager.get().getElements()) {
            JsonObject elementJson = new JsonObject();
            elementJson.addProperty("anchor", element.getAnchor().name());
            elementJson.addProperty("offsetX", element.getOffsetX());
            elementJson.addProperty("offsetY", element.getOffsetY());
            elementJson.addProperty("enabled", element.isEnabled());
            hudJson.add(element.getName(), elementJson);
        }
        json.add("hud", hudJson);

        try {
            JsonFileStore.write(configFile(), json);
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to save configuration to {}", configFile(), e);
        }
    }

    public static void load() {
        if (BasaltClient.PLATFORM == null || !Modules.initialized()) {
            return;
        }
        load(configFile());
    }

    static void load(Path file) {
        savingBlocked = false;
        if (Files.notExists(file)) {
            return;
        }

        JsonObject json;
        try {
            json = JsonFileStore.read(file);
        } catch (IOException e) {
            BasaltClient.LOG.error("Failed to load configuration from {}", file, e);
            preserveInvalidConfig(file);
            return;
        }

        boolean wasBatchApplying = Module.batchApplying;
        Module.batchApplying = true;
        try {
            read(json, "modules", value -> ModuleConfig.loadConfig(ConfigValues.object(value)));
            read(json, "theme", value -> loadTheme(ConfigValues.object(value)));
            read(json, "hud", value -> loadHud(ConfigValues.object(value)));
        } finally {
            Module.batchApplying = wasBatchApplying;
        }
    }

    private static void preserveInvalidConfig(Path file) {
        Path backup = file.resolveSibling("config.json.broken-" + System.currentTimeMillis());
        try {
            Files.copy(file, backup);
            BasaltClient.LOG.warn("Preserved unreadable configuration at {}", backup);
        } catch (IOException e) {
            // 无法保留原件时，不能让自动保存覆盖它。
            savingBlocked = true;
            BasaltClient.LOG.error("Cannot back up configuration; automatic saving is disabled for this session", e);
        }
    }

    private static void loadTheme(JsonObject json) {
        ThemeManager theme = ThemeManager.get();
        read(json, "accentColor", value -> theme.setAccentColor((int) Long.parseUnsignedLong(ConfigValues.string(value), 16)));
        read(json, "rainbow", value -> theme.setRainbow(ConfigValues.bool(value)));
        read(json, "rainbowSpeed", value -> theme.setRainbowSpeed((float) ConfigValues.number(value)));
        read(json, "listMode", value -> theme.setListMode(ConfigValues.integer(value)));
        read(json, "hudBackground", value -> theme.setHudBackgroundEnabled(ConfigValues.bool(value)));
        read(json, "hudBackgroundAlpha", value -> theme.setHudBackgroundAlpha((float) ConfigValues.number(value)));
        read(json, "language", value -> theme.setLanguage(ConfigValues.string(value)));
    }

    private static void loadHud(JsonObject json) {
        for (HudElement element : HudManager.get().getElements()) {
            read(json, element.getName(), value -> {
                JsonObject state = ConfigValues.object(value);
                read(state, "anchor", anchor -> element.setAnchor(HudElement.Anchor.valueOf(ConfigValues.string(anchor))));
                read(state, "offsetX", offset -> element.setOffsetX(ConfigValues.integer(offset)));
                read(state, "offsetY", offset -> element.setOffsetY(ConfigValues.integer(offset)));
                read(state, "enabled", enabled -> element.setEnabled(ConfigValues.bool(enabled)));
            });
        }
    }

    private static void read(JsonObject json, String name, Consumer<JsonElement> apply) {
        if (!json.has(name)) {
            return;
        }
        try {
            apply.accept(json.get(name));
        } catch (RuntimeException e) {
            BasaltClient.LOG.warn("Ignoring invalid configuration entry: {}", name, e);
        }
    }
}
