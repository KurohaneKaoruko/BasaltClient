package mc.basalt.client.system.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.ai.AIPlayer;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.ui.hud.elements.InfoElement;
import mc.basalt.client.ui.renderer.UiViewport;
import mc.basalt.client.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

public class ConfigManager {
    private static boolean savingBlocked;
    // Optional addons can be absent for a whole session or register after the first save.
    private static final JsonObject absentModules = new JsonObject();

    /** 通过 Platform 抽象获取游戏目录（Fabric / NeoForge 通用）。 */
    private static Path configFile() {
        return BasaltClient.PLATFORM.getGameDir().resolve("basalt/config.json");
    }

    public static void save() {
        if (BasaltClient.PLATFORM == null || !Modules.initialized() || Module.batchApplying || savingBlocked) {
            return;
        }
        JsonObject json = new JsonObject();
        json.add("modules", captureModules());

        ThemeManager theme = ThemeManager.get();
        JsonObject themeJson = new JsonObject();
        themeJson.addProperty("accentColor", Integer.toHexString(theme.getAccentColor()));
        themeJson.addProperty("rainbow", theme.isRainbow());
        themeJson.addProperty("rainbowSpeed", theme.getRainbowSpeed());
        themeJson.addProperty("listMode", theme.getListMode());
        themeJson.addProperty("hudBackground", theme.isHudBackgroundEnabled());
        themeJson.addProperty("hudBackgroundAlpha", theme.getHudBackgroundAlpha());
        themeJson.addProperty("onlyEnabledModules", theme.isOnlyEnabledModules());
        themeJson.addProperty("moduleTooltips", theme.isModuleTooltipsEnabled());
        themeJson.addProperty("categoryCounts", theme.isCategoryCountsEnabled());
        themeJson.addProperty("clickGuiBackdropAlpha", theme.getClickGuiBackdropAlpha());
        themeJson.addProperty("clickGuiPanelAlpha", theme.getClickGuiPanelAlpha());
        themeJson.addProperty("language", theme.getLanguage());
        themeJson.addProperty("interfaceScale", theme.getInterfaceScale());
        themeJson.addProperty("interfaceScaleVersion", 2);
        themeJson.addProperty("moduleListScale", theme.getModuleListScale());
        json.add("theme", themeJson);

        JsonObject hudJson = new JsonObject();
        hudJson.addProperty("visible", HudManager.get().isVisible());
        hudJson.addProperty("notifications", HudManager.get().isNotificationsVisible());
        for (HudElement element : HudManager.get().getElements()) {
            JsonObject elementJson = new JsonObject();
            elementJson.addProperty("anchor", element.getAnchor().name());
            elementJson.addProperty("offsetX", element.getOffsetX());
            elementJson.addProperty("offsetY", element.getOffsetY());
            elementJson.addProperty("enabled", element.isEnabled());
            if (element instanceof InfoElement info) {
                elementJson.addProperty("coordinates", info.isCoordinatesVisible());
                elementJson.addProperty("fps", info.isFpsVisible());
            }
            hudJson.add(element.getName(), elementJson);
        }
        json.add("hud", hudJson);
        Module aiModule = Modules.get().getByName("AIControl");
        if (aiModule instanceof AIControl ai) json.add("aiControl", ai.captureModelConfiguration());
        if (Modules.get().getByName("AIPlayer") instanceof AIPlayer players) json.add("aiPlayers", players.captureSessions());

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

    /** Restore only newly registered addon modules; never reload AI, HUD or already live modules. */
    public static void loadModules(java.util.List<Module> modules) {
        if (BasaltClient.PLATFORM == null || !Modules.initialized() || Files.notExists(configFile())) return;
        try {
            JsonObject json = JsonFileStore.read(configFile());
            if (json.has("modules")) ModuleConfig.loadConfig(ConfigValues.object(json.get("modules")), modules);
        } catch (IOException | RuntimeException failure) {
            BasaltClient.LOG.warn("Could not restore addon module settings", failure);
        }
    }

    static JsonObject captureModules() {
        JsonObject current = ModuleConfig.capture();
        absentModules.entrySet().forEach(entry -> {
            if (!current.has(entry.getKey())) current.add(entry.getKey(), entry.getValue().deepCopy());
        });
        return current;
    }

    private static void loadModuleStates(JsonObject states) {
        states.entrySet().forEach(entry -> {
            String name = entry.getKey();
            if (!name.isBlank() && entry.getValue().isJsonObject() && !name.equals("DisableDeadMobTargeting")
                    && Modules.get().getByName(name) == null) {
                absentModules.add(name, entry.getValue());
            }
        });
        ModuleConfig.loadConfig(states);
    }

    static void load(Path file) {
        savingBlocked = false;
        absentModules.entrySet().clear();
        if (Files.notExists(file)) {
            restoreAiModels(new JsonObject(), file);
            return;
        }

        JsonObject json;
        try {
            json = JsonFileStore.read(file);
        } catch (IOException e) {
            BasaltClient.LOG.error("Failed to load configuration from {}", file, e);
            preserveInvalidConfig(file);
            restoreAiModels(new JsonObject(), file);
            return;
        }

        boolean wasBatchApplying = Module.batchApplying;
        Module.batchApplying = true;
        try {
            restoreAiModels(json, file);
            read(json, "aiPlayers", value -> ((AIPlayer) Modules.get().getByName("AIPlayer")).restoreSessions(ConfigValues.object(value)));
            read(json, "modules", value -> loadModuleStates(ConfigValues.object(value)));
            read(json, "theme", value -> loadTheme(ConfigValues.object(value)));
            read(json, "hud", value -> loadHud(ConfigValues.object(value)));
        } finally {
            Module.batchApplying = wasBatchApplying;
        }
    }

    private static void restoreAiModels(JsonObject root, Path file) {
        Module module = Modules.get().getByName("AIControl");
        if (module instanceof AIControl ai) {
            JsonElement value = root.get("aiControl");
            ai.restoreModelConfiguration(value != null && value.isJsonObject() ? value.getAsJsonObject() : null,
                    file.resolveSibling("ai-credentials.json"));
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
        read(json, "onlyEnabledModules", value -> theme.setOnlyEnabledModules(ConfigValues.bool(value)));
        read(json, "moduleTooltips", value -> theme.setModuleTooltipsEnabled(ConfigValues.bool(value)));
        read(json, "categoryCounts", value -> theme.setCategoryCountsEnabled(ConfigValues.bool(value)));
        read(json, "clickGuiBackdropAlpha", value -> theme.setClickGuiBackdropAlpha((float) ConfigValues.number(value)));
        read(json, "clickGuiPanelAlpha", value -> theme.setClickGuiPanelAlpha((float) ConfigValues.number(value)));
        read(json, "language", value -> theme.setLanguage(ConfigValues.string(value)));
        read(json, "interfaceScale", value -> {
            float scale = (float) ConfigValues.number(value);
            boolean relativeScale = json.has("interfaceScaleVersion") && ConfigValues.integer(json.get("interfaceScaleVersion")) >= 2;
            if (!relativeScale) {
                scale = scale == 1f ? 1f : scale / UiViewport.INTERFACE_BASE_SCALE;
            }
            theme.setInterfaceScale(scale);
        });
        read(json, "moduleListScale", value -> theme.setModuleListScale((float) ConfigValues.number(value)));
    }

    private static void loadHud(JsonObject json) {
        read(json, "visible", value -> HudManager.get().setVisible(ConfigValues.bool(value)));
        read(json, "notifications", value -> HudManager.get().setNotificationsVisible(ConfigValues.bool(value)));
        for (HudElement element : HudManager.get().getElements()) {
            read(json, element.getName(), value -> {
                JsonObject state = ConfigValues.object(value);
                read(state, "anchor", anchor -> element.setAnchor(HudElement.Anchor.valueOf(ConfigValues.string(anchor))));
                read(state, "offsetX", offset -> element.setOffsetX(ConfigValues.integer(offset)));
                read(state, "offsetY", offset -> element.setOffsetY(ConfigValues.integer(offset)));
                read(state, "enabled", enabled -> element.setEnabled(ConfigValues.bool(enabled)));
                if (element instanceof InfoElement info) {
                    read(state, "coordinates", enabled -> info.setCoordinatesVisible(ConfigValues.bool(enabled)));
                    read(state, "fps", enabled -> info.setFpsVisible(ConfigValues.bool(enabled)));
                }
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
