package mc.basalt.client.system.config;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.Event;
import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 无游戏窗口、无额外测试依赖的共享回归检查，由两个加载器的 check 任务执行。 */
public final class RegressionTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        settings();
        theme();
        events();
        hud();
        Path directory = Files.createTempDirectory("basalt-regression-");
        try {
            files(directory);
            modulesAndPresets(directory);
        } finally {
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
        System.out.println("Basalt regression checks passed: " + checks);
    }

    private static void settings() throws Exception {
        AtomicInteger changes = new AtomicInteger();
        BooleanSetting bool = new BooleanSetting("flag", false, null, value -> changes.incrementAndGet());
        AtomicInteger observed = new AtomicInteger();
        bool.onChange(observed::incrementAndGet);
        bool.set(false);
        bool.toggle();
        bool.set(true);
        check(changes.get() == 1 && observed.get() == 1, "Only actual changes notify observers");
        expect(NullPointerException.class, () -> bool.set(null));
        check(bool.get(), "A null value cannot replace a boolean");

        DoubleSetting number = new DoubleSetting("number", 2.0, 1, 5, 0.5);
        number.set(100.0);
        check(number.get() == 5, "Numbers clamp to the maximum");
        number.set(-100.0);
        check(number.get() == 1, "Numbers clamp to the minimum");
        number.set(2.26);
        check(number.get() == 2.5, "Numbers snap to the increment");
        expect(IllegalArgumentException.class, () -> number.set(Double.NaN));
        expect(IllegalArgumentException.class, () -> number.set(Double.POSITIVE_INFINITY));
        expect(IllegalArgumentException.class, () -> number.set(null));
        check(number.get() == 2.5, "Invalid numbers preserve the current value");

        String[] modes = {"one", "two"};
        ModeSetting mode = new ModeSetting("mode", "one", modes);
        modes[1] = "modified";
        mode.cycle();
        check(mode.get().equals("two"), "Mode options are copied defensively");
        expect(IllegalArgumentException.class, () -> mode.set("unknown"));
        check(mode.get().equals("two"), "Invalid modes preserve the current value");
        mode.cycle();
        check(mode.get().equals("one"), "Mode cycling wraps after a failed update");
        expect(IllegalArgumentException.class, () -> new ModeSetting("empty", "one"));
    }

    private static void theme() throws Exception {
        ThemeManager theme = ThemeManager.get();
        expect(IllegalArgumentException.class, () -> theme.setRainbowSpeed(Float.NaN));
        expect(IllegalArgumentException.class, () -> theme.setHudBackgroundAlpha(Float.POSITIVE_INFINITY));
        expect(IllegalArgumentException.class, () -> theme.setLanguage("unsupported"));
        theme.setListMode(999);
        check(theme.getListMode() == ThemeManager.LIST_RAINBOW, "Theme list mode stays in range");
        theme.setListMode(ThemeManager.LIST_ACCENT);
    }

    private static void events() throws Exception {
        List<String> calls = new ArrayList<>();
        Object high = new Object() {
            @EventHandler(priority = 10)
            private void event(ProbeEvent event) { calls.add("high"); }
        };
        Object low = new Object() {
            @EventHandler(priority = -10)
            private void event(ProbeEvent event) { calls.add("low"); }
        };
        EventBus.subscribe(low);
        EventBus.subscribe(high);
        EventBus.subscribe(high);
        EventBus.post(new ProbeEvent());
        check(calls.equals(List.of("high", "low")), "Subscriptions are unique and respect priority");
        EventBus.unsubscribe(high);
        EventBus.unsubscribe(low);
        calls.clear();
        EventBus.post(new ProbeEvent());
        check(calls.isEmpty(), "Unsubscribed listeners no longer receive events");

        AtomicInteger count = new AtomicInteger();
        Object concurrent = new Object() {
            @EventHandler
            private void event(ProbeEvent event) { count.incrementAndGet(); }
        };
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 32; i++) {
                executor.submit(() -> EventBus.subscribe(concurrent));
            }
        }
        EventBus.post(new ProbeEvent());
        EventBus.unsubscribe(concurrent);
        check(count.get() == 1, "Concurrent subscriptions do not duplicate handlers");
    }

    private static void hud() {
        TestHud hud = new TestHud();
        int[][] positions = {{0, 0}, {150, 0}, {300, 0}, {0, 90}, {300, 90}, {0, 180}, {150, 180}, {300, 180}};
        HudElement.Anchor[] anchors = HudElement.Anchor.values();
        for (int i = 0; i < anchors.length; i++) {
            hud.dragTo(positions[i][0], positions[i][1], 320, 200);
            check(hud.getAnchor() == anchors[i], "HUD selects anchor " + anchors[i]);
        }
        hud.dragTo(300, 180, 320, 200);
        hud.updatePosition(640, 400);
        check(hud.getX() == 620 && hud.getY() == 380, "Bottom-right HUD follows window resizing");
        hud.setOffsetX(Integer.MAX_VALUE);
        hud.setOffsetY(Integer.MAX_VALUE);
        hud.updatePosition(320, 200);
        check(hud.getX() == 300 && hud.getY() == 180, "HUD stays entirely visible without integer overflow");
        hud.updatePosition(10, 10);
        check(hud.getX() == 0 && hud.getY() == 0, "Oversized HUD elements stay reachable");
    }

    private static void files(Path directory) throws Exception {
        Path file = directory.resolve("配置/config.json");
        JsonObject json = object("{\"中文参数\":\"挖矿预设\",\"value\":1}");
        JsonFileStore.write(file, json);
        check(JsonFileStore.read(file).equals(json), "UTF-8 configuration round-trips");
        json.addProperty("value", 2);
        JsonFileStore.write(file, json);
        check(JsonFileStore.read(file).get("value").getAsInt() == 2, "Existing files are replaced after writing");
        JsonObject invalid = new JsonObject();
        invalid.addProperty("value", Double.NaN);
        expect(IllegalArgumentException.class, () -> JsonFileStore.write(file, invalid));
        check(JsonFileStore.read(file).equals(json), "Failed serialization preserves the last complete file");
        try (var files = Files.list(file.getParent())) {
            check(files.noneMatch(path -> path.toString().endsWith(".tmp")), "Successful saves leave no temporary files");
        }
        for (String damaged : List.of("", "null", "[]", "{\"broken\":")) {
            Files.writeString(file, damaged, StandardCharsets.UTF_8);
            expect(IOException.class, () -> JsonFileStore.read(file));
        }
        expect(IllegalArgumentException.class, () -> ConfigValues.bool(object("{\"x\":\"false\"}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.number(object("{\"x\":1e999}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.integer(object("{\"x\":1.5}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.integer(object("{\"x\":2147483648}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.string(JsonNull.INSTANCE));
    }

    private static void modulesAndPresets(Path directory) throws Exception {
        Platform previousPlatform = BasaltClient.PLATFORM;
        List<Module> registry = Modules.get().getAll();
        List<Module> previousModules = new ArrayList<>(registry);
        TestModule first = new TestModule("First");
        TestModule second = new TestModule("Second");
        registry.clear();
        registry.add(first);
        registry.add(second);
        BasaltClient.PLATFORM = new TestPlatform(directory);
        try {
            Modules.get().onKey(new KeyEvent(GLFW.GLFW_KEY_UNKNOWN, 0, GLFW.GLFW_PRESS, 0));
            check(!first.isEnabled() && !second.isEnabled(), "Fn/unknown keys cannot toggle unbound modules");
            Modules.get().onKey(new KeyEvent(-104, 0, GLFW.GLFW_PRESS, 0));
            Modules.get().onMouse(new MouseEvent(-1, GLFW.GLFW_PRESS, 0));
            check(!first.isEnabled() && !second.isEnabled(), "Invalid input does not reach key or mouse bindings");
            ModuleConfig.applyPreset(object("{\"First\":{\"enabled\":true,\"key\":-104,\"settings\":{\"number\":4,\"mode\":\"two\"}}}"));
            check(first.isEnabled() && !second.isEnabled(), "Presets enable included modules and disable missing ones");
            check(first.numberAtEnable == 4 && first.getKey() == -104, "Settings and mouse bindings load before onEnable");
            JsonObject snapshot = ModuleConfig.capture();
            expect(IllegalArgumentException.class, () -> ModuleConfig.applyPreset(object(
                    "{\"First\":{\"enabled\":false},\"Second\":{\"enabled\":\"broken\"}}")));
            check(ModuleConfig.capture().equals(snapshot), "Invalid presets leave every module unchanged");

            ModuleConfig.loadConfig(object("{\"First\":{\"enabled\":true,\"settings\":{\"number\":\"NaN\",\"mode\":\"one\"}},\"Second\":false}"));
            check(first.number.get() == 4 && first.mode.get().equals("one"), "Configuration skips invalid fields and keeps valid settings");
            ModuleConfig.applyPreset(object("{\"First\":{\"enabled\":true}}"));
            check(first.getKey() == -104, "Old presets without key bindings keep existing bindings");
            Module.batchApplying = true;
            ModuleConfig.applyPreset(snapshot);
            check(Module.batchApplying, "Nested batch application restores the previous flag");
            Module.batchApplying = false;

            for (String invalid : List.of("../escape", "", "a/b", "NUL", "con", "COM1", "a".repeat(33))) {
                check(!PresetManager.isValidName(invalid) && !PresetManager.save(invalid)
                        && !PresetManager.apply(invalid) && !PresetManager.delete(invalid), "Reject invalid preset name: " + invalid);
            }
            check(PresetManager.save("挖矿"), "Save a Chinese preset name");
            check("挖矿".equals(PresetManager.getActivePreset()), "Successful saves mark the active preset");
            first.number.set(3.0);
            check(PresetManager.getActivePreset() == null, "Setting edits invalidate the active preset");
            check(PresetManager.apply("挖矿") && first.number.get() == 4, "Presets restore saved settings");
            first.setKey(65);
            check(PresetManager.getActivePreset() == null, "Key binding edits invalidate the active preset");
            check(PresetManager.apply("挖矿") && first.getKey() == -104, "Presets restore saved key bindings");

            Path presets = directory.resolve("basalt/presets");
            Files.createDirectory(presets.resolve("directory.json"));
            Files.writeString(presets.resolve(".json"), "{}");
            check(PresetManager.list().equals(List.of("挖矿")), "Lists exclude directories and invalid names");
            check(!PresetManager.save("directory"), "A file-system save failure is reported");
            check("挖矿".equals(PresetManager.getActivePreset()), "Failed saves preserve the previous active preset");
            Files.writeString(presets.resolve("bad.json"), "{\"modules\":[]}");
            check(!PresetManager.apply("bad") && "挖矿".equals(PresetManager.getActivePreset()), "Failed loads preserve the active preset");
            JsonObject beforeFailure = ModuleConfig.capture();
            Files.writeString(presets.resolve("failure.json"), "{\"modules\":{\"Second\":{\"enabled\":true}}}");
            second.failOnEnable = true;
            check(!PresetManager.apply("failure"), "Module activation failures are reported");
            check(!second.isEnabled() && second.cleanedUp, "A failed activation disables and cleans up the module");
            check(ModuleConfig.capture().equals(beforeFailure) && "挖矿".equals(PresetManager.getActivePreset()),
                    "Activation failures restore module state and the active preset marker");
            second.failOnEnable = false;
            check(PresetManager.delete("挖矿") && PresetManager.getActivePreset() == null, "Deleting the active preset clears its marker");
            check(!PresetManager.delete("挖矿"), "Deleting a missing preset reports failure");

            Path config = directory.resolve("basalt/config.json");
            JsonFileStore.write(config, object("{\"modules\":{\"First\":{\"enabled\":false,\"settings\":{\"number\":2}}},"
                    + "\"theme\":{\"rainbowSpeed\":\"invalid\",\"rainbow\":true,\"language\":\"en\"}}"));
            ConfigManager.load(config);
            check(!first.isEnabled() && first.number.get() == 2, "Configuration restores module state and parameters");
            check(ThemeManager.get().isRainbow() && ThemeManager.get().getLanguage().equals("en"),
                    "An invalid theme field does not prevent other fields from loading");
            check(!Module.batchApplying, "Configuration loading restores the batch flag");
            String damaged = "{\"modules\":";
            Files.writeString(config, damaged, StandardCharsets.UTF_8);
            ConfigManager.load(config);
            try (var backups = Files.list(config.getParent())) {
                List<Path> preserved = backups.filter(path -> path.getFileName().toString().startsWith("config.json.broken-")).toList();
                check(preserved.size() == 1 && Files.readString(preserved.getFirst()).equals(damaged),
                        "Damaged configuration is preserved before future saves");
            }
        } finally {
            Module.batchApplying = true;
            first.setEnabled(false);
            second.setEnabled(false);
            Module.batchApplying = false;
            registry.clear();
            registry.addAll(previousModules);
            BasaltClient.PLATFORM = previousPlatform;
            PresetManager.invalidateActive();
            ThemeManager.get().setRainbow(false);
            ThemeManager.get().setLanguage("zh");
        }
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }

    private static void expect(Class<? extends Throwable> type, ThrowingRunnable action) throws Exception {
        try {
            action.run();
        } catch (Throwable failure) {
            if (!type.isInstance(failure)) {
                throw new AssertionError("Expected " + type.getSimpleName() + " but got " + failure, failure);
            }
            checks++;
            return;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class ProbeEvent extends Event {
    }

    private static final class TestModule extends Module {
        final DoubleSetting number = new DoubleSetting("number", 1.0, 0, 10, 1);
        final ModeSetting mode = new ModeSetting("mode", "one", "one", "two");
        double numberAtEnable;
        boolean failOnEnable;
        boolean cleanedUp;

        TestModule(String name) {
            super(name, name, "Regression probe", Category.Misc);
            addSetting(number);
            addSetting(mode);
        }

        @Override
        public void onEnable() {
            numberAtEnable = number.get();
            if (failOnEnable) {
                throw new IllegalStateException("Expected activation failure");
            }
        }

        @Override
        public void onDisable() {
            cleanedUp = true;
        }
    }

    private static final class TestHud extends HudElement {
        TestHud() { super("probe", Anchor.TOP_LEFT, 0, 0); }
        @Override public void render(GuiGraphics context, float tickDelta) { }
        @Override public int getWidth() { return 20; }
        @Override public int getHeight() { return 20; }
    }

    private record TestPlatform(Path directory) implements Platform {
        @Override public String getLoaderName() { return "test"; }
        @Override public String getModVersion() { return "test"; }
        @Override public Path getGameDir() { return directory; }
        @Override public void registerKeyMapping(KeyMapping mapping) { }
    }
}
