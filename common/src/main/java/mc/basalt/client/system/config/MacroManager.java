package mc.basalt.client.system.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.KeybindSetting;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Key-bound chat macros persisted separately from module settings. */
public final class MacroManager {
    public record Macro(String name, int key, String message) {
    }

    private static final MacroManager INSTANCE = new MacroManager();
    private final Map<String, Macro> macros = new LinkedHashMap<>();

    private MacroManager() {
    }

    public static MacroManager get() {
        return INSTANCE;
    }

    private static Path file() {
        return BasaltClient.PLATFORM.getGameDir().resolve("basalt/macros.json");
    }

    public synchronized void load() {
        if (BasaltClient.PLATFORM == null) return;
        load(file());
    }

    synchronized void load(Path path) {
        macros.clear();
        if (Files.notExists(path)) return;
        try {
            JsonObject root = JsonFileStore.read(path);
            if (!root.has("macros") || !root.get("macros").isJsonArray()) return;
            JsonArray entries = root.getAsJsonArray("macros");
            for (var element : entries) {
                if (!element.isJsonObject()) continue;
                JsonObject entry = element.getAsJsonObject();
                try {
                    String name = entry.get("name").getAsString();
                    int key = ConfigValues.integer(entry.get("key"));
                    String message = entry.get("message").getAsString();
                    if (isValidName(name) && KeybindSetting.isValidKey(key) && key >= 0
                            && !message.isBlank() && message.length() <= 256
                            && !macros.containsKey(normalize(name)) && !isKeyBound(key)
                            && !isKeyUsedByModule(key)) {
                        macros.put(normalize(name), new Macro(name, key, message));
                    }
                } catch (RuntimeException ignored) {
                    // Ignore malformed entries without discarding valid macros.
                }
            }
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to load macros from {}", path, e);
        }
    }

    public synchronized boolean add(String name, int key, String message) {
        if (!isValidName(name) || !KeybindSetting.isValidKey(key) || key < 0
                || message == null || message.isBlank() || message.length() > 256
                || macros.containsKey(normalize(name)) || isKeyInUse(key)) return false;
        String normalizedName = normalize(name);
        Macro added = new Macro(name, key, message);
        macros.put(normalizedName, added);
        if (!save()) {
            macros.remove(normalizedName);
            return false;
        }
        return true;
    }

    public synchronized boolean remove(String name) {
        if (name == null) return false;
        String normalizedName = normalize(name);
        Macro removed = macros.remove(normalizedName);
        if (removed == null) return false;
        if (!save()) {
            macros.put(normalizedName, removed);
            return false;
        }
        return true;
    }

    public synchronized List<Macro> list() {
        List<Macro> result = new ArrayList<>(macros.values());
        result.sort(Comparator.comparing(Macro::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }

    public static boolean isValidName(String name) {
        return name != null && name.matches("[\\w\\-]{1,24}");
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public synchronized boolean isKeyBound(int key) {
        return macros.values().stream().anyMatch(macro -> macro.key() == key);
    }

    private boolean isKeyInUse(int key) {
        return isKeyBound(key) || isKeyUsedByModule(key);
    }

    private boolean isKeyUsedByModule(int key) {
        return AIControl.hasShortcutBinding(key)
                || Modules.get().getAll().stream().anyMatch(module -> module.getKey() == key);
    }

    public boolean onKey(int key) {
        Macro matched;
        synchronized (this) {
            matched = macros.values().stream().filter(macro -> macro.key() == key).findFirst().orElse(null);
        }
        if (matched == null) return false;
        if (AIControl.hasShortcutBinding(key)) return true;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.getConnection() == null) return true;
        String message = expand(matched.message(), client.player.getGameProfile().getName(),
                (int) Math.floor(client.player.getX()), (int) Math.floor(client.player.getY()),
                (int) Math.floor(client.player.getZ()), client.level.dimension().location().toString());
        if (!message.isBlank()) client.getConnection().sendChat(message);
        return true;
    }

    static String expand(String message, String player, int x, int y, int z, String dimension) {
        return message.replace("%player%", player)
                .replace("%x%", Integer.toString(x))
                .replace("%y%", Integer.toString(y))
                .replace("%z%", Integer.toString(z))
                .replace("%dimension%", dimension);
    }

    private boolean save() {
        return BasaltClient.PLATFORM == null || save(file());
    }

    synchronized boolean save(Path path) {
        JsonArray entries = new JsonArray();
        for (Macro macro : list()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", macro.name());
            entry.addProperty("key", macro.key());
            entry.addProperty("message", macro.message());
            entries.add(entry);
        }
        JsonObject root = new JsonObject();
        root.add("macros", entries);
        try {
            JsonFileStore.write(path, root);
            return true;
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to save macros to {}", path, e);
            return false;
        }
    }
}
